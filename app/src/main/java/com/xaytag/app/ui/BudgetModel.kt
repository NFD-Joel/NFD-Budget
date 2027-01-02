package com.xaytag.app.ui

import android.app.Application
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.xaytag.app.App
import com.xaytag.app.R
import com.xaytag.app.core.*
import com.xaytag.app.data.told
import com.xaytag.app.data.Pdf
import com.xaytag.app.data.Reader
import com.xaytag.app.data.plural
import java.io.File
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class Message(val text: String, val action: String = "Undo", val undo: (() -> Unit)? = null)

enum class Tab(val id: String, val label: String, val icon: Int) {
    MONTH("month", "Month", R.drawable.wallet), ENTRIES("entries", "Entries", R.drawable.entries), SHARED("shared", "Shared", R.drawable.house), PLAN("plan", "Plan", R.drawable.plan), REPORTS("reports", "Reports", R.drawable.reports)
}

sealed interface Screen {
    /** [at]: welcher Posten gerade offen ist, null ist die Übersicht eines Bons mit mehreren. */
    class Edit(val first: Entry, val new: Boolean, draft: Entry = first, at: Int? = if (draft.parts.size == 1) 0 else null, val receipt: Receipt? = null, val jpeg: ByteArray? = null) : Screen {
        var draft by mutableStateOf(draft); var at by mutableStateOf(at)
        /** Eingetippter Betrag des offenen Postens, auch als kleine Rechnung. */
        var typed by mutableStateOf(Input())
        /** Kategorien, die der Nutzer selbst gewählt hat. Die rät die App nicht mehr um. */
        val chosen = HashSet<Int>()
        /** Eingesprochen: jeder Posten wird ein eigener Eintrag. */
        var spoken = false
        /** Gehörte Wörter, bei denen die App nicht sicher ist. */
        var doubts by mutableStateOf<Set<Part>>(emptySet())
    }
    class OfCategory(val id: String, val period: Period) : Screen
    data object Categories : Screen
    class EditFixed(val first: Fixed, val new: Boolean) : Screen { var draft by mutableStateOf(first); var amount by mutableStateOf("") }
    class EditGoal(val first: Goal, val new: Boolean) : Screen { var draft by mutableStateOf(first) }
    class OfPerson(val id: String, month: YearMonth) : Screen { var month by mutableStateOf(month) }
    data object Salary : Screen
    data object Settings : Screen
    data object Trash : Screen
}

class BudgetModel(application: Application) : AndroidViewModel(application) {
    enum class Want { CAMERA, SPEAK }

    private val app = application as App
    val store = app.store
    var tab by mutableStateOf(tabs().firstOrNull { it.id == store.settings.start } ?: Tab.MONTH); private set
    val screens = mutableStateListOf<Screen>()
    val screen get() = screens.lastOrNull()
    var message by mutableStateOf<Message?>(null)
    var selected by mutableStateOf<Set<String>>(emptySet())
    var want by mutableStateOf<Want?>(null)
    /** NFD Voice fehlt noch. */
    var needVoice by mutableStateOf(false)
    var reading by mutableStateOf(false); private set
    var open by mutableStateOf(!store.settings.lock); private set
    /** Kamera oder Dateiauswahl ist offen, danach nicht gleich wieder sperren. */
    var outside = false
    /** Gezeigter Monat, null ist der laufende. */
    var shown by mutableStateOf<LocalDate?>(null)
    val today: LocalDate get() = LocalDate.now()
    val period get() = store.data.period(shown ?: today, today)
    fun money(v: Long) = store.money.show(v)

    fun tabs() = Tab.entries.filter { it != Tab.SHARED || store.settings.shared }
    fun show(t: Tab) { tab = t; selected = emptySet() }
    fun home() { if (screens.none { it is Screen.Edit }) { screens.clear(); shown = null; show(Tab.MONTH) } }
    /** Eine alte Meldung würde beim nächsten Eintrag die Tasten verdecken. */
    fun go(s: Screen) { if (s is Screen.Edit) message = null; screens += s; selected = emptySet() }
    fun returned(left: Long) { if (store.settings.lock && !outside && left > 0 && System.currentTimeMillis() - left > 30_000) open = false; outside = false }
    fun unlocked() { open = true }

    fun back() {
        val s = screens.lastOrNull()
        if (s == null) { if (selected.isNotEmpty()) selected = emptySet() else if (shown != null) shown = null else show(Tab.MONTH); return }
        if (s is Screen.Edit) {
            if (s.at != null && (s.draft.parts.size > 1 || s.spoken)) { s.at = null; return }
            screens.removeAt(screens.lastIndex)
            if ((s.draft != s.first || s.spoken) && (s.draft.total != 0L || s.jpeg != null)) message = Message("Not saved", "Continue") { screens += s }
            return
        }
        screens.removeAt(screens.lastIndex)
    }

    fun undoable(text: String, work: (Data) -> Data) {
        val b = store.data
        store.change(work)
        selected = emptySet()
        // Gelerntes und Einstellungen bleiben, nur die Daten gehen zurück
        message = Message(text) { store.change { it.copy(entries = b.entries, categories = b.categories, accounts = b.accounts, people = b.people, fixed = b.fixed, goals = b.goals, starts = b.starts) } }
    }

    // Buchungen

    private fun id() = UUID.randomUUID().toString()
    private fun blank(kind: Kind) = Entry(id(), kind, today, "", listOf(Part("", 0)), store.settings.lastAccount.takeIf { a -> store.data.accounts.any { it.id == a } } ?: store.data.accounts[0].id, made = System.currentTimeMillis())
    fun add(kind: Kind = Kind.EXPENSE, shared: Boolean = false) = go(Screen.Edit(blank(kind).let { if (shared) it.copy(parts = listOf(Part("", 0, split = everyone()))) else it }, true))
    fun edit(e: Entry) = go(Screen.Edit(e, false).also { s -> if (s.at == 0) s.typed = Input(store.money.plain(e.parts[0].amount), done = true) })
    fun everyone() = Split(listOf(ME) + store.data.flat.map { it.id })
    /** Die üblichen Leute für neue geteilte Posten. */
    fun set(s: Screen.Edit, work: (Entry) -> Entry) { s.draft = work(s.draft) }
    fun part(s: Screen.Edit, n: Int, work: (Part) -> Part) = set(s) { e -> e.copy(parts = e.parts.mapIndexed { i, p -> if (i == n) work(p) else p }) }
    fun openPart(s: Screen.Edit, n: Int) { s.doubts -= s.draft.parts[n]; s.at = n; s.typed = Input(store.money.plain(s.draft.parts[n].amount), done = true) }
    fun key(s: Screen.Edit, k: String) {
        val n = s.at ?: return
        s.typed = when (k) { "erase" -> s.typed.erase(); "clear" -> Input(); "000" -> if (s.typed.done || !s.typed.text.lastOrNull().let { it != null && it.isDigit() } || s.typed.text.takeLastWhile { it.isDigit() || it == '.' } == "0") s.typed else s.typed.type("000"); "." -> if (store.money.places == 0) s.typed else s.typed.type(k); else -> s.typed.type(k) }
        part(s, n) { it.copy(amount = store.money.input(s.typed.text) ?: 0, detail = "") }
    }
    fun name(s: Screen.Edit, n: Int, text: String) {
        val guess = if (n in s.chosen || s.draft.kind != Kind.EXPENSE || text.isBlank()) null else store.data.guess(text).category
        part(s, n) { it.copy(name = text, category = if (n in s.chosen) it.category else guess ?: it.category) }
    }
    fun category(s: Screen.Edit, n: Int, id: String?) { s.chosen += n; s.doubts -= s.draft.parts[n]; part(s, n) { it.copy(category = id) } }
    fun share(s: Screen.Edit, n: Int?) {
        if (store.data.flat.isEmpty()) { message = Message("Add your flatmates in Shared first"); return }
        val list = if (n == null) s.draft.parts.indices.toList() else listOf(n)
        val on = list.any { s.draft.parts[it].split == null }
        set(s) { e -> e.copy(parts = e.parts.mapIndexed { i, p -> if (i !in list) p else if (!on) p.copy(split = null) else p.copy(split = p.split ?: everyone()) }) }
    }
    fun addPart(s: Screen.Edit, amount: Long = 0) { set(s) { it.copy(parts = it.parts + Part("", amount)) }; openPart(s, s.draft.parts.lastIndex) }
    fun removePart(s: Screen.Edit, n: Int) { if (s.spoken && s.draft.parts.size > 1) { set(s) { it.copy(parts = it.parts.filterIndexed { i, _ -> i != n }) }; s.chosen.clear(); s.at = null } else if (s.draft.parts.size > 1) { set(s) { it.copy(parts = it.parts.filterIndexed { i, _ -> i != n }) }; s.chosen.clear(); s.chosen += s.draft.parts.indices; if (s.draft.parts.size == 1) openPart(s, 0) else s.at = null } }

    fun save(s: Screen.Edit) {
        val e = s.draft
        if ((e.parts.size > 1 || s.spoken) && s.at != null) { s.at = null; return }
        // Ein fehlender Betrag darf nicht still verschwinden
        if (s.spoken) e.parts.firstOrNull { it.amount == 0L }?.let { message = Message("Enter an amount for ${it.name.ifEmpty { "every item" }}, or remove it"); return }
        if (e.total == 0L && e.parts.size == 1) { message = Message("Enter an amount"); return }
        if (e.kind == Kind.TRANSFER && (e.to == null || e.to == e.account)) { message = Message("Choose two different accounts"); return }
        val parts = e.parts.filter { it.amount != 0L }.map { p -> if (e.kind != Kind.EXPENSE) p.copy(category = null, split = null) else if (e.payer != ME && p.split == null) p.copy(split = everyone()) else p }
        if (parts.isEmpty()) { message = Message("Enter an amount"); return }
        val title = e.title.trim().ifEmpty { if (parts.size == 1) parts[0].name.trim() else "" }
        var d = store.data
        // Aus Korrekturen lernen
        if (e.kind == Kind.EXPENSE) e.parts.forEachIndexed { n, p -> val word = p.raw.ifEmpty { p.name }; if (word.isNotBlank() && (n in s.chosen || p.raw.isNotEmpty())) d = d.learn(word, p.category, p.name.takeIf { p.raw.isNotEmpty() }) }
        val photo = if (s.jpeg != null) "${e.id.filter { it.isLetterOrDigit() }}.jpg" else e.photo
        val done = e.copy(title = title, parts = parts, photo = photo)
        if (s.spoken && parts.size > 1) {
            val each = parts.mapIndexed { n, p -> e.copy(id = id(), title = p.name.trim(), parts = listOf(p), made = e.made + n) }
            store.change { d.copy(settings = d.settings.copy(lastAccount = if (e.payer == ME) e.account else d.settings.lastAccount), entries = d.entries + each) }
            screens.remove(s); val ids = each.map { it.id }.toSet()
            message = Message("${each.size} saved, ${money(store.data.month(period, today).free)} free") { store.change { x -> x.copy(entries = x.entries.filter { it.id !in ids }) } }
            return
        }
        s.jpeg?.let { j -> viewModelScope.launch { store.keepPhoto(photo!!, j) } }
        store.change { d.copy(settings = d.settings.copy(lastAccount = if (e.kind == Kind.EXPENSE && e.payer == ME) e.account else d.settings.lastAccount), entries = if (d.entries.any { it.id == e.id }) d.entries.map { if (it.id == e.id) done else it } else d.entries + done) }
        screens.remove(s)
        if (s.new) message = Message(if (e.kind == Kind.INCOME) "Income saved" else if (e.kind == Kind.TRANSFER) "Transfer saved" else "Saved, ${money(store.data.month(period, today).free)} free") { store.change { x -> x.copy(entries = x.entries.filter { it.id != e.id }) } }
    }
    fun delete(ids: Set<String>) { screens.removeAll { it is Screen.Edit }; undoable(plural(ids.size, "entry", "entries") + " deleted") { d -> d.copy(entries = d.entries.map { if (it.id in ids) it.copy(deleted = System.currentTimeMillis()) else it }) } }
    fun recover(ids: Set<String>) = undoable(plural(ids.size, "entry", "entries") + " restored") { d -> d.copy(entries = d.entries.map { if (it.id in ids) it.copy(deleted = null) else it }) }
    fun emptyTrash() = store.change { d -> d.copy(entries = d.entries.filter { it.deleted == null }) }
    fun recategorize(ids: Set<String>, category: String?) = undoable("Category changed") { d -> d.copy(entries = d.entries.map { e -> if (e.id in ids && e.kind == Kind.EXPENSE) e.copy(parts = e.parts.map { it.copy(category = category) }) else e }) }
    fun shareAll(ids: Set<String>) {
        if (store.data.flat.isEmpty()) { message = Message("Add your flatmates in Shared first"); return }
        val on = store.data.entries.any { e -> e.id in ids && e.kind == Kind.EXPENSE && e.parts.any { it.split == null } }
        undoable(if (on) "Shared with your flat" else "No longer shared") { d -> d.copy(entries = d.entries.map { e -> if (e.id in ids && e.kind == Kind.EXPENSE && e.payer == ME) e.copy(parts = e.parts.map { p -> p.copy(split = if (on) p.split ?: everyone() else null) }) else e }) }
    }

    // Bons

    fun capture(): Uri { val f = File(app.cacheDir, "share/receipt.jpg").apply { parentFile!!.mkdirs(); delete() }; return FileProvider.getUriForFile(app, "${app.packageName}.files", f) }
    fun captured() = scan(FileProvider.getUriForFile(app, "${app.packageName}.files", File(app.cacheDir, "share/receipt.jpg")))
    fun scan(uri: Uri) {
        if (reading) return
        reading = true
        viewModelScope.launch {
            try { take(Reader.read(app, uri, store.money.places)) } catch (e: Exception) { android.util.Log.e("NFD", "Bon", e); message = Message(e.message ?: "This receipt can't be read") } catch (e: OutOfMemoryError) { message = Message("This picture is too large") }
            finally { reading = false; File(app.cacheDir, "share/receipt.jpg").delete() }
        }
    }
    fun take(r: com.xaytag.app.data.Scanned) {
        val x = r.receipt; val d = store.data
        val usual = d.usual(x.shop)
        val parts = x.items.map { i -> d.guess(i.raw).let { g -> Part(g.name, i.amount, g.category ?: usual, raw = i.raw, detail = i.detail(store.money.comma, store.money::show)) } }.ifEmpty { listOf(Part(if (x.shop == "Receipt") "" else x.shop, x.total ?: 0, d.guess(x.shop).category ?: usual)) }
        val e = blank(Kind.EXPENSE).copy(title = if (x.shop == "Receipt") "" else x.shop, day = x.day?.takeIf { it <= today && it > today.minusYears(2) } ?: today, parts = parts)
        // Schon einmal gelesen?
        val twin = d.live.firstOrNull { it.kind == Kind.EXPENSE && it.photo != null && it.day == e.day && it.total == e.total && it.title == e.title }
        // Kam er von einem offenen, leeren Eintrag, ersetzt er den
        screens.removeAll { it is Screen.Edit && it.new && it.draft.total == 0L }
        go(Screen.Edit(e, true, e, if (parts.size > 1) null else 0, x, r.jpeg).also { s -> s.doubts += parts.filterIndexed { n, _ -> x.items.getOrNull(n)?.unsure == true }; if (s.at == 0) s.typed = Input(store.money.plain(parts[0].amount), done = true) })
        message = when {
            twin != null -> Message("You may have saved this receipt already")
            x.items.isEmpty() -> Message(if (x.total != null) "Only the total could be read" else "Nothing could be read. Enter it yourself, the photo is kept.")
            else -> null
        }
    }

    // Einsprechen

    fun hints() = store.data.hints(store.money)
    /** Antwort von NFD Voice. Gespeichert wird erst, wenn der Nutzer die Liste gesehen hat. */
    fun heard(json: String) {
        val r = store.told(json)
        if (r.parts.isEmpty()) { message = Message("No amount was understood. Try “50.000 nafta”."); return }
        val new = r.parts; val doubts = r.doubts
        val old = screens.lastOrNull() as? Screen.Edit
        if (old != null && old.spoken) { old.draft = old.draft.copy(parts = old.draft.parts + new); old.doubts += doubts; old.at = null; return }
        val e = (if (old != null && old.new && old.draft.total == 0L) old.draft else blank(Kind.EXPENSE)).copy(kind = Kind.EXPENSE, title = "", parts = new).let { if (r.yesterday) it.copy(day = today.minusDays(1)) else it }
        screens.removeAll { it is Screen.Edit && it.new && it.draft.total == 0L }
        go(Screen.Edit(e, true, e, null).also { it.spoken = true; it.doubts = doubts })
    }

    /** Aus der Meldung von Klaus: ein Eintrag geht gleich auf, mehrere stehen oben in der Liste. */
    fun showEntries(ids: List<String>) {
        val list = store.data.entries.filter { it.id in ids && it.deleted == null }
        if (list.isEmpty()) { message = Message("This entry no longer exists"); return }
        if (list.size == 1 && screens.none { it is Screen.Edit }) { home(); edit(list[0]) } else { home(); if (screens.isEmpty()) show(Tab.ENTRIES) }
    }

    // Lohn

    fun salary(day: LocalDate, amount: Long, leftover: String?) {
        val before = store.data
        // Was ab heute ausgegeben wurde, gehört schon zum neuen Monat
        val split = before.copy(starts = (before.starts + day).distinct().sorted())
        val free = split.month(split.period(day.minusDays(1), today), today).free
        app.daily.clear("salary")
        undoable("New month started") { d ->
            val s = d.settings
            val e = Entry(id(), Kind.INCOME, day, "Salary", listOf(Part("Salary", amount)), d.accounts.firstOrNull { it.id == s.salaryAccount }?.id ?: d.accounts[0].id, salary = true, made = System.currentTimeMillis())
            d.copy(
                entries = if (amount > 0) d.entries + e else d.entries, starts = (d.starts + day).distinct().sorted(),
                goals = if (leftover != null && free > 0) d.goals.map { if (it.id == leftover) it.copy(deposits = it.deposits + Deposit(id(), day.minusDays(1), free)) else it } else d.goals,
            ).book(today, System.currentTimeMillis())
        }
        shown = null
    }
    /** Erste Einrichtung oder Änderung. */
    fun saveSalary(amount: Long?, payDay: Int, account: String, bySalary: Boolean, got: Boolean) {
        store.set { it.copy(salary = amount, payDay = payDay, salaryAccount = account, bySalary = bySalary) }
        screens.remove(Screen.Salary)
        if (store.data.starts.isEmpty()) {
            val start = Data(store.settings).period(today, today).start
            if (got && amount != null) salary(start, amount, null) else store.change { it.copy(starts = listOf(start)).book(today, System.currentTimeMillis()) }
        }
    }

    // Regelmäßiges und Ziele

    fun newFixed(count: Boolean = false, income: Boolean = false, shared: Boolean = false) = go(Screen.EditFixed(Fixed(id(), "", 0, today, account = store.settings.salaryAccount, count = if (count) 10 else null, left = if (count) 10 else null, income = income, split = if (shared && store.data.flat.isNotEmpty()) everyone() else null), true))
    fun saveFixed(s: Screen.EditFixed) {
        val f = s.draft
        if (f.name.isBlank()) { message = Message("Give it a name"); return }
        if (f.amount == 0L) { message = Message("Enter an amount, or choose that it changes every time"); return }
        val cat = f.category ?: if (f.income) null else store.data.guess(f.name).category
        val done = f.copy(name = f.name.trim(), category = cat, last = f.amount ?: f.last)
        undoable("${done.name} saved") { d -> d.copy(fixed = if (s.new) d.fixed + done else d.fixed.map { if (it.id == done.id) done else it }).book(today, System.currentTimeMillis()) }
        screens.remove(s)
    }
    fun deleteFixed(id: String) { screens.removeAll { it is Screen.EditFixed }; undoable("Deleted. What was already booked stays.") { d -> d.copy(fixed = d.fixed.filter { it.id != id }) } }
    fun enter(id: String, sum: Long) { app.daily.clear("f/$id"); undoable("${store.data.fixed.firstOrNull { it.id == id }?.name} saved") { it.enter(id, sum, System.currentTimeMillis()) } }
    fun skip(id: String) { app.daily.clear("f/$id"); undoable("Skipped this time") { d -> d.copy(fixed = d.fixed.map { if (it.id == id) it.copy(next = it.step(it.next)) else it }) } }

    fun newGoal() = go(Screen.EditGoal(Goal(id(), ""), true))
    fun saveGoal(s: Screen.EditGoal) {
        if (s.draft.name.isBlank()) { message = Message("Give it a name"); return }
        val g = s.draft.copy(name = s.draft.name.trim())
        undoable("${g.name} saved") { d -> d.copy(goals = if (s.new) d.goals + g else d.goals.map { if (it.id == g.id) g else it }).book(today, System.currentTimeMillis()) }
        screens.remove(s)
    }
    fun deposit(id: String, amount: Long) { if (amount == 0L) return; undoable(if (amount > 0) "Put aside" else "Taken out") { d -> d.copy(goals = d.goals.map { if (it.id == id) it.copy(deposits = it.deposits + Deposit(id(), today, amount)) else it }) }; screens.filterIsInstance<Screen.EditGoal>().forEach { s -> store.data.goals.firstOrNull { it.id == s.draft.id }?.let { s.draft = s.draft.copy(deposits = it.deposits) } } }
    fun deleteGoal(id: String) { screens.removeAll { it is Screen.EditGoal }; undoable("Goal deleted") { d -> d.copy(goals = d.goals.filter { it.id != id }, fixed = d.fixed.map { if (it.reserve == id) it.copy(reserve = null) else it }) } }

    // Kategorien und Konten

    fun putCategory(c: Category) = store.change { d -> d.copy(categories = if (d.categories.any { it.id == c.id }) d.categories.map { if (it.id == c.id) c else if (it.parent == c.id) it.copy(color = c.color) else it } else d.categories + c) }
    fun newCategory(name: String, parent: String?): String { val c = Category(id(), name, parent, store.data.category(parent)?.color ?: COLORS[store.data.categories.count { it.parent == null } % COLORS.size]); undoable("$name added") { it.copy(categories = it.categories + c) }; return c.id }
    /** Was darin war, kommt in die Oberkategorie oder hat keine mehr. */
    fun deleteCategory(id: String) {
        val c = store.data.category(id) ?: return
        val gone = store.data.children(id).map { it.id }.toSet() + id
        screens.removeAll { it is Screen.OfCategory && it.id in gone }
        fun m(x: String?) = if (x in gone) c.parent else x
        undoable("${c.name} deleted") { d -> d.copy(categories = d.categories.filter { it.id !in gone }, entries = d.entries.map { e -> e.copy(parts = e.parts.map { it.copy(category = m(it.category)) }) }, fixed = d.fixed.map { it.copy(category = m(it.category)) }) }
    }
    fun putAccount(a: Account) = store.change { d -> d.copy(accounts = if (d.accounts.any { it.id == a.id }) d.accounts.map { if (it.id == a.id) a else it } else d.accounts + a) }
    fun newAccount(name: String) = undoable("$name added") { it.copy(accounts = it.accounts + Account(id(), name)) }
    fun deleteAccount(id: String) {
        val d = store.data
        if (d.accounts.size < 2 || d.live.any { it.account == id || it.to == id } || d.fixed.any { it.account == id }) message = Message("This account still has entries")
        else undoable("Account deleted") { x -> x.copy(accounts = x.accounts.filter { it.id != id }) }
    }

    // WG

    fun addPerson(name: String) = undoable("$name added") { it.copy(people = it.people + Person(id(), name)) }
    fun speak(p: Person, language: String) = store.change { d -> d.copy(people = d.people.map { if (it.id == p.id) it.copy(language = language) else it }) }
    fun rename(p: Person, name: String) = store.change { d -> d.copy(people = d.people.map { if (it.id == p.id) it.copy(name = name) else it }) }
    /** Wer Buchungen hat, verschwindet nur aus der Auswahl, die Abrechnung bleibt. */
    fun removePerson(p: Person) {
        screens.removeAll { it is Screen.OfPerson }
        val used = store.data.entries.any { e -> e.payer == p.id || e.parts.any { it.split?.people?.contains(p.id) == true } }
        undoable("${p.name} moved out") { d -> d.copy(people = if (used) d.people.map { if (it.id == p.id) it.copy(active = false) else it } else d.people.filter { it.id != p.id }, fixed = d.fixed.map { f -> f.copy(split = f.split?.let { s -> Split(s.people - p.id, s.amounts - p.id) }?.takeIf { it.people.any { x -> x != ME } }) }) }
    }
    fun settle(person: String, amount: Long, account: String) {
        if (amount == 0L) return
        val name = store.data.person(person)
        undoable(if (amount > 0) "$name paid ${money(amount)}" else "You paid $name ${money(-amount)}") { it.copy(entries = it.entries + Entry(id(), Kind.SETTLE, today, if (amount > 0) "$name paid" else "Paid to $name", listOf(Part("", amount)), account, payer = person, made = System.currentTimeMillis())) }
    }
    fun sheet(p: Person, m: YearMonth) = store.data.statement(p, m).sheet(p.language ?: store.settings.listLanguage, ::money)
    /** Geteiltes, dessen Betrag für diesen Monat noch fehlt. */
    fun missing(m: YearMonth) = store.data.fixed.filter { it.split != null && it.amount == null && it.left != 0 && YearMonth.from(it.next) <= m }

    fun shareText(p: Person, m: YearMonth): Intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, sheet(p, m).text(store.settings.currency))
    suspend fun sharePdf(p: Person, m: YearMonth): Intent {
        val s = sheet(p, m); val f = File(app.cacheDir, "share/${s.title.replace(Regex("[^\\p{L}\\d]+"), " ").trim()}.pdf")
        withContext(Dispatchers.IO) { f.parentFile!!.mkdirs(); f.outputStream().use { Pdf.write(app, s, store.settings.currency, it) } }
        return file(f, "application/pdf")
    }
    suspend fun shareCsv(): Intent { val t = store.data.csv(store.money); val f = File(app.cacheDir, "share/NFD Budget $today.csv"); withContext(Dispatchers.IO) { f.parentFile!!.mkdirs(); f.writeText(t) }; return file(f, "text/csv") }
    private fun file(f: File, type: String): Intent { val u = FileProvider.getUriForFile(app, "${app.packageName}.files", f); return Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).also { it.clipData = ClipData.newRawUri(f.name, u) } }

    fun restore(uri: Uri) { viewModelScope.launch { message = runCatching { store.restore(uri) }.fold({ Message(it) }, { Message(it.message ?: "This folder can't be read") }) } }
}
