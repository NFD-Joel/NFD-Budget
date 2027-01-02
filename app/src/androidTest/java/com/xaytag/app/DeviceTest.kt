package com.xaytag.app

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import com.xaytag.app.core.*
import com.xaytag.app.data.Pdf
import com.xaytag.app.data.Reader
import com.xaytag.app.ui.BudgetModel
import java.io.File
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import org.junit.runner.RunWith

/** Bedient die App wie ein Nutzer, mit erfundenen Namen und Beträgen. Bilder landen auf dem Zweig "shots", bei Fehlern als FAIL-*.png. */
@RunWith(AndroidJUnit4::class)
class DeviceTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val context: Context = inst.targetContext
    private val app = context.applicationContext as App
    private val store = app.store
    private val device = UiDevice.getInstance(inst)
    private val shots = File(context.filesDir, "shots").apply { mkdirs() }
    private val today = LocalDate.now()
    private val start = today.minusDays(4)

    @get:Rule val onFailure = object : TestWatcher() {
        override fun failed(e: Throwable?, d: Description) { device.takeScreenshot(File(shots, "FAIL-${d.methodName}.png")) }
    }

    private fun <T> main(work: () -> T): T { var out: Result<T>? = null; inst.runOnMainSync { out = runCatching(work) }; return out!!.getOrThrow() }
    private val everyone = Split(listOf(ME, "l", "d", "a", "s"))
    private val people = listOf(Person("l", "Lukas"), Person("d", "Diego"), Person("a", "Ana"), Person("s", "Sofia"))
    private fun ex(ago: Long, title: String, sum: Long, cat: String, split: Split? = null, payer: String = ME) = Entry("$title-$ago", Kind.EXPENSE, today.minusDays(ago), title, listOf(Part(title, sum, cat, split)), "cash", payer = payer, made = 1000 - ago)
    private fun seed(): Data {
        val past = (1L..7L).flatMap { n -> listOf(ex(n * 30, "Groceries", 700000 + n * 37000 % 260000, "food/basics"), ex(n * 30 + 3, "Diesel", 380000 + n * 53000 % 150000, "transport/fuel"), ex(n * 30 + 5, "Toilet paper", 38000 + n * 9000 % 20000, "hygiene/paper"), Entry("s$n", Kind.INCOME, start.minusMonths(n), "Salary", listOf(Part("Salary", 4000000)), "bank", salary = true)) }
        val cats = DEFAULT_CATEGORIES.map { when (it.id) { "food" -> it.copy(limit = 1200000); "transport" -> it.copy(limit = 500000); "hygiene" -> it.copy(limit = 150000); else -> it } }
        val net = Split(everyone.people, listOf("l", "d", "a", "s").associateWith { 70000L })
        return Data(
            Settings(currency = "PYG", comma = true, salary = 4000000, payDay = start.dayOfMonth, listLanguage = "de"),
            past + listOf(
                Entry("sal", Kind.INCOME, start, "Salary", listOf(Part("Salary", 4000000)), "bank", salary = true), Entry("x", Kind.INCOME, today.minusDays(2), "Extra job", listOf(Part("Extra job", 250000)), "cash", made = 5),
                Entry("bon", Kind.EXPENSE, today, "Supermercado", listOf(Part("Cucumber", 53500, "food/vegetables", raw = "PEPINO"), Part("Coca Cola", 20300, "food/snacks", raw = "COCA COLA 2L"), Part("Toilet paper", 45000, "hygiene/paper", everyone, "PAPEL HIG. X12")), "cash", made = 2000),
                ex(1, "Diesel", 120000, "transport/fuel"), ex(2, "Meat", 98000, "food/meat"), ex(2, "Shampoo", 19700, "hygiene/wash"), ex(3, "Cleaning stuff", 60000, "household/cleaning", everyone, "d"), ex(3, "Lunch", 35000, "out/restaurant"),
            ),
            cats, listOf(Account("cash", "Cash", 9000000), Account("bank", "Bank")), people,
            listOf(
                Fixed("rent", "Miete", 2000000, today.plusDays(4), category = "home/rent", account = "bank", split = everyone), Fixed("ande", "Strom", null, today, category = "home/power", account = "bank", split = everyone, last = 310000), Fixed("trash", "Müll", 50000, today.plusDays(9), category = "home/trash", account = "bank", split = everyone),
                Fixed("net", "Internet inkl. Geräte", 250000, if (today.dayOfMonth == 1) today else today.minusDays(1), category = "home/internet", account = "bank", split = net, reserve = "res"), Fixed("tools", "Welding machine", 150000, today.plusDays(12), category = "work/tools", account = "bank", left = 6, count = 10),
            ),
            listOf(Goal("srv", "New server", 4000000, 500000, listOf(Deposit("a", today.minusDays(40), 1000000), Deposit("m/$start", start, 500000))), Goal("res", "Internet reserve")),
            listOf(start),
        )
    }

    @Before fun setUp() {
        device.wakeUp(); device.executeShellCommand("wm dismiss-keyguard"); device.executeShellCommand("cmd uimode night no"); device.setOrientationNatural()
        if (android.os.Build.VERSION.SDK_INT >= 33) device.executeShellCommand("pm grant ${context.packageName} android.permission.POST_NOTIFICATIONS")
        main { store.change { seed() }; store.catchUp() }
    }
    @After fun tidy() { device.executeShellCommand("cmd uimode night no"); device.setOrientationNatural(); device.unfreezeRotation() }

    private fun launch() {
        context.startActivity(Intent(context, AppActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        obj("Settings"); device.waitForIdle()
    }
    private fun shot(name: String) { device.waitForIdle(1500); Thread.sleep(700); device.takeScreenshot(File(shots, "$name.png")) }
    private fun find(t: String): UiObject2? = inst.uiAutomation.clearCache().let { device.findObject(By.desc(t).pkg(context.packageName)) ?: device.findObject(By.text(t).pkg(context.packageName)) }
    private fun obj(t: String): UiObject2 { repeat(40) { find(t)?.let { return it }; device.findObject(By.pkg("android").text("Wait"))?.click(); Thread.sleep(200) }; device.takeScreenshot(File(shots, "FAIL-at-${t.filter { it.isLetterOrDigit() }}.png")); throw AssertionError("'$t' nicht gefunden") }
    private fun tap(vararg t: String) = t.forEach { x -> var ok = false; repeat(4) { if (!ok) try { obj(x).click(); device.waitForIdle(1500); ok = true } catch (_: StaleObjectException) {} } }
    /** Die Leiste unten, denn „Shared“ steht auch woanders. */
    private fun tab(name: String) { obj("Reports"); device.findObjects(By.text(name).pkg(context.packageName)).maxBy { it.visibleBounds.top }.click(); device.waitForIdle(1500) }
    private fun gone(t: String) { repeat(40) { if (find(t) == null) return; Thread.sleep(200) }; throw AssertionError("'$t' noch da") }
    private fun reach(t: String) { repeat(14) { if (find(t) != null) return; device.findObjects(By.scrollable(true).pkg(context.packageName)).maxByOrNull { it.visibleBounds.height() }?.let { it.setGestureMargins(20, 20, 20, it.visibleBounds.height() / 4); it.scroll(Direction.DOWN, 0.5f) }; device.waitForIdle() }; obj(t) }
    private fun fields() = device.findObjects(By.clazz("android.widget.EditText").pkg(context.packageName))
    private fun type(text: String) { device.waitForIdle(); obj("Cancel"); fields()[0].text = text; device.waitForIdle() }
    private fun asset(name: String): Uri { val f = File(context.cacheDir, "share/$name").apply { parentFile!!.mkdirs() }; inst.context.assets.open(name).use { i -> f.outputStream().use { i.copyTo(it) } }; return FileProvider.getUriForFile(context, "${context.packageName}.files", f) }
    private val free get() = main { store.data.let { d -> d.month(d.period(today, today), today).free } }
    private fun money(v: Long) = store.money.show(v)
    private fun model() = main { ViewModelProvider(ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).first() as AppActivity)[BudgetModel::class.java] }

    @Test fun look() {
        for (mode in listOf("light", "dark")) {
            device.executeShellCommand("cmd uimode night ${if (mode == "dark") "yes" else "no"}"); Thread.sleep(800)
            launch(); obj("Free ${money(free)}"); shot("10-month-$mode")
            tab("Entries"); obj("Today"); shot("11-entries-$mode"); tab("Shared"); obj("Lukas"); shot("12-shared-$mode"); tab("Plan"); obj("Miete"); shot("13-plan-$mode"); tab("Reports"); obj("Where it went"); shot("14-reports-$mode")
            tap("Settings"); shot("15-settings-$mode"); device.pressBack(); tab("Month"); reach("Food"); tap("Food"); obj("Subcategories"); shot("16-food-$mode"); device.pressBack(); tap("Add expense"); obj("New expense"); shot("17-new-$mode"); device.pressBack()
        }
        device.executeShellCommand("cmd uimode night no"); launch(); device.setOrientationLeft(); Thread.sleep(1500); tap("Add expense"); obj("New expense"); shot("18-landscape")
    }

    @Test fun addExpense() {
        val before = free
        launch(); tap("Add expense", "5", "0", "000"); obj("Amount 50.000"); tap("Transport", "Fuel"); shot("20-fuel"); tap("Save amount"); obj("Settings")
        assertEquals(before - 50000, free); val e = store.data.entries.last(); assertEquals("transport/fuel", e.parts[0].category); assertEquals(50000L, e.total); assertEquals(today, e.day)
        obj("Free ${money(before - 50000)}"); tap("Undo"); obj("Free ${money(before)}")
        // Rechnen, raten, teilen
        tap("Add expense", "9", "0", "000", "Plus", "1", "0", "000"); obj("= 100.000"); fields()[0].text = "Klopapier"; obj("Toilet paper"); if (find("Save amount") == null) device.pressBack()
        tap("Shared"); reach("5 people, 20.000 each"); shot("21-shared"); tap("5 people, 20.000 each"); obj("Who shares this?"); tap("Diego takes part"); obj("25.000"); shot("22-people"); tap("Cancel", "5 people, 20.000 each", "Diego takes part"); device.findObjects(By.text("Save").pkg(context.packageName)).last().click(); reach("4 people, 25.000 each"); tap("Save amount"); obj("Free ${money(before - 25000)}")
        assertEquals("hygiene/paper", store.data.entries.last().parts[0].category)
        // Leer lässt sich nichts speichern, Angefangenes kommt zurück
        tap("Add expense", "Save amount"); obj("Enter an amount"); tap("7", "000"); device.pressBack(); obj("Not saved"); tap("Continue"); obj("Amount 7.000")
    }

    @Test fun incomeAndTransfer() {
        val before = free
        launch(); tap("Add expense", "Income", "1", "0", "0", "000", "Save amount"); obj("Free ${money(before + 100000)}")
        val bank = main { store.data.balance(store.data.accounts[1], today) }
        tap("Add expense", "Transfer", "2", "0", "0", "000", "To Choose", "Cash", "From Cash", "Bank", "Save amount"); obj("Transfer saved"); assertEquals(bank - 200000, main { store.data.balance(store.data.accounts[1], today) }); assertEquals(before + 100000, free)
    }

    /** Die echte Texterkennung an nachgemachten Fotos. */
    @Test fun readsReceipts() {
        fun read(n: String) = runBlocking { val t = System.currentTimeMillis(); Reader.read(context, asset(n), 0).also { android.util.Log.e("NFD", "$n ${System.currentTimeMillis() - t} ms: ${it.receipt}") } }.receipt
        val a = read("bon1.jpg"); assertTrue("$a", a.fits); assertEquals(5, a.items.size); assertEquals(144950L, a.total); assertEquals(LocalDate.of(2026, 12, 28), a.day)
        val b = read("bon2.jpg"); assertTrue("$b", b.fits); assertEquals(5, b.items.size)
        val c = read("bon3.jpg"); assertTrue("$c", c.fits); assertEquals("QR", LocalDate.of(2026, 12, 20), c.day); assertEquals("80012345", c.ruc)
        // Nadeldrucker, Schatten, unruhiger Untergrund, und beim Endpreis steht kein "Total"
        val d = read("bon4.jpg"); assertTrue("$d", d.fits); assertEquals(142500L, d.total); assertEquals(listOf(18000L, 124500L), d.items.map { it.amount }); assertEquals(41500L, d.items[1].each); assertEquals("1 Kilo", d.items[1].raw)
        val p = read("factura.pdf"); assertTrue("$p", p.fits); assertEquals(3, p.items.size)
    }

    @Test fun receiptToEntry() {
        val before = free
        launch(); val u = asset("bon1.jpg"); val m = model(); main { m.scan(u) }
        repeat(150) { if (find("Cucumber") == null) Thread.sleep(200) }
        obj("Cucumber"); obj("144.950 matches the total"); shot("30-receipt"); reach("Share Toilet paper"); obj("Category of Toilet paper: Hygiene › Toilet paper")
        tap("Share Toilet paper"); obj("5 people, 9.000 each")
        // Cola lieber als Getränk, das merkt sich die App
        tap("Category of Coca Cola: Food › Snacks"); obj("Just Food"); shot("31-category"); tap("Drinks"); obj("Category of Coca Cola: Food › Drinks"); tap("Save"); obj("Settings")
        val e = store.data.entries.last(); assertEquals(5, e.parts.size); assertEquals("food/drinks", main { store.data.guess("COCA COLA 500ML") }.category); runBlocking { store.flush() }; Thread.sleep(500); assertTrue(store.photo(e.photo!!).length() > 10000)
        assertEquals(before - (if (e.day >= start) 144950 - 36000 else 0), free)
        tap("Entries"); reach("Supermercado LA Familia S.A."); tap("Supermercado LA Familia S.A."); obj("5 items"); tap("Photo"); obj("Close photo"); shot("32-photo"); tap("Close photo"); obj("5 items")
    }

    @Test fun slipToEntry() {
        launch(); val u = asset("bon4.jpg"); val m = model(); main { m.scan(u) }
        repeat(150) { if (find("142.500 matches the total") == null) Thread.sleep(200) }
        obj("142.500 matches the total"); shot("33-slip"); tap("Save"); obj("Settings"); runBlocking { store.flush() }
        val e = store.data.entries.last(); assertEquals(2, e.parts.size); assertEquals("3 × 41.500", e.parts[1].detail)
    }

    /** Aus einer anderen App geteilt: Nach dem Speichern oder einmal Zurück ist wieder die andere App da. */
    @Test fun backToSender() {
        fun here(name: String) { repeat(50) { if (device.currentPackageName == name) return; Thread.sleep(200) }; throw AssertionError("$name fehlt, offen ist ${device.currentPackageName}") }
        val u = context.contentResolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, android.content.ContentValues().apply { put("_display_name", "beleg.jpg"); put("mime_type", "image/jpeg") })!!
        try {
            context.contentResolver.openOutputStream(u)!!.use { o -> inst.context.assets.open("bon4.jpg").use { it.copyTo(o) } }
            launch(); tab("Shared"); tap("List for Lukas")
            for (save in listOf(true, false)) {
                context.startActivity(android.content.Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)); here("com.android.settings")
                context.startActivity(android.content.Intent(android.content.Intent.ACTION_SEND).setType("image/jpeg").setClass(context, AppActivity::class.java).putExtra(android.content.Intent.EXTRA_STREAM, u).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)); here(context.packageName)
                repeat(150) { if (find("142.500 matches the total") == null) Thread.sleep(200) }
                obj("142.500 matches the total"); if (save) tap("Save") else device.pressBack()
                here("com.android.settings")
            }
            runBlocking { store.flush() }; assertEquals(142500L, store.data.entries.last().total)
        } finally { context.contentResolver.delete(u, null, null) }
    }

    @Test fun flat() {
        launch(); obj("Strom: how much was it?"); shot("40-ask"); tap("Enter amount"); type("340.000"); obj("340.000 PYG"); tap("Save"); gone("Strom: how much was it?")
        assertEquals(68000L, main { store.data.entries.last().parts[0].mine() }); tab("Shared")
        // Lukas: Strom 68.000, Internet fest 70.000, Klopapier 9.000
        obj("Lukas 147.000"); obj("Diego 135.000"); tap("List for Lukas"); shot("41-list"); obj("Internet inkl. Geräte: 70.000"); obj("Strom: 68.000")
        val total = main { store.data.statement(people[0], YearMonth.now()).sum }; reach("Zu zahlen: ${money(total)}")
        tap("Paid"); obj("Lukas paid you"); type("100.000"); tap("Next", "Cash"); device.pressBack(); obj("Lukas 47.000"); val f = free; tap("Undo"); obj("Lukas 147.000"); assertEquals(f, free)
        // Jeder bekommt seine eigene Sprache
        tap("List for Lukas"); reach("Language for Lukas"); tap("Language for Lukas", "Spanish"); reach("A pagar: ${money(total)}"); shot("43-spanish"); device.pressBack()
        tap("List for Diego"); reach("Zu zahlen: 135.000"); device.pressBack(); runBlocking { store.flush() }
        assertEquals(listOf("es", null), store.data.people.take(2).map { it.language })
        tap("List for Lukas", "Send"); Thread.sleep(2500); shot("42-send"); device.pressBack(); Thread.sleep(500)
        val out = File(shots, "liste.pdf"); main { out.outputStream().use { Pdf.write(context, store.data.statement(people[1], YearMonth.now()).sheet("es", store.money::show), "PYG", it) } }
        assertEquals(30000L, main { store.data.saved(store.data.goals[1]) })
    }

    @Test fun plan() {
        launch(); tap("Plan", "Add to plan", "Fixed cost"); obj("Repeats"); fields()[0].text = "Internet Test"; tap("Amount"); type("250.000"); tap("Save"); obj("250.000 PYG"); if (find("Shared") == null) device.pressBack()
        tap("Shared", "Fixed price per person"); type("80.000"); device.findObjects(By.text("Save").pkg(context.packageName)).last().click(); reach("They pay 70.000 more than it costs."); reach("What is more goes into"); tap("What is more goes into", "New reserve"); obj("Internet Test reserve"); shot("50-fixed"); tap("Save"); obj("Internet Test saved")
        val f = store.data.fixed.last(); assertEquals("home/internet", f.category); assertEquals(4, f.split!!.amounts.size); assertEquals(today.plusMonths(1), f.next); assertEquals(70000L, main { store.data.saved(store.data.goals.last()) }); assertEquals(0L, main { store.data.entries.last().mine() })
        reach("New server"); tap("New server"); obj("Saved 1.500.000"); shot("51-goal"); tap("Put aside"); type("100000"); device.findObjects(By.text("Save").pkg(context.packageName)).last().click(); obj("Saved 1.600.000"); device.pressBack(); reach("Bank ${money(main { store.data.balance(store.data.accounts[1], today) })}"); shot("52-plan")
    }

    @Test fun salary() {
        // Letzter Lohn vor einem Monat, heute ist er fällig
        main { store.change { d -> d.copy(settings = d.settings.copy(payDay = today.dayOfMonth), starts = listOf(today.minusMonths(1)), fixed = emptyList()) } }
        val left = free; assertTrue(left > 0)
        launch(); obj("Did your salary arrive?"); tap("Put it into New server"); shot("60-salary"); tap("Yes, today", "Start new month"); gone("Did your salary arrive?")
        assertEquals(listOf(today.minusMonths(1), today), store.data.starts); assertEquals(0L, main { store.data.let { d -> d.month(d.period(today, today), today).carried } }); obj("Income 4.000.000"); tap("Undo"); obj("Did your salary arrive?")
        // Erinnerung nur einmal am Tag
        context.getSharedPreferences("state", 0).edit().clear().commit(); val nm = context.getSystemService(NotificationManager::class.java); nm.cancelAll(); main { app.daily.check() }; Thread.sleep(800); assertEquals(1, nm.activeNotifications.count { it.tag == "salary" }); nm.cancelAll(); main { app.daily.check() }; Thread.sleep(500); assertEquals(0, nm.activeNotifications.size)
        // Ganz neu
        main { store.change { Data(Settings(currency = "PYG", comma = true)) } }; launch(); shot("61-empty"); tap("Start with your salary"); obj("Tap to enter"); tap("Tap to enter"); type("4.000.000"); device.findObjects(By.text("Save").pkg(context.packageName)).last().click(); obj("4.000.000 PYG"); shot("62-setup"); tap("Save"); obj("Income 4.000.000"); assertEquals(1, store.data.starts.size)
    }

    private fun door(action: String?, extras: android.os.Bundle, method: String = "add") = context.contentResolver.call(android.net.Uri.parse("content://${context.packageName}.klaus"), method, action, extras)!!
    private fun undoKlaus(r: android.os.Bundle) = door(null, android.os.Bundle().apply { putString("undo", r.getString("undo")) }, "undo")
    private fun showKlaus(r: android.os.Bundle) = context.startActivity(Intent("com.xaytag.app.SHOW", android.net.Uri.fromParts("klaus", r.getString("id"), null)).setClassName(context.packageName, "com.xaytag.app.AppActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    /** Jede andere App wird abgewiesen, hier die Shell. */
    private fun stranger(action: String): String = inst.uiAutomation.executeShellCommandRwe("content call --uri content://${context.packageName}.klaus --method add --arg $action --extra title:s:Fremd").let { p -> p[1].close(); android.os.ParcelFileDescriptor.AutoCloseInputStream(p[0]).use { it.readBytes() }; android.os.ParcelFileDescriptor.AutoCloseInputStream(p[2]).use { String(it.readBytes()) } }
    @Test fun klausEntersDirectly() {
        assertTrue("SecurityException" in stranger("com.xaytag.budget.HEARD")); val before = free; launch()
        fun b(s: String) = android.os.Bundle().apply { putString("result", s) }
        val r = door("com.xaytag.budget.HEARD", b("""{"pieces":[[{"text":"Gasté 30 mil en el almuerzo","score":-0.2}]]}""")); assertEquals(before - 30000, free); assertEquals("PYG 30.000 Lunch", r.getString("title")); showKlaus(r); obj("Lunch"); obj("30.000"); shot("85-klaus"); device.pressBack(); undoKlaus(r); assertEquals(before, free)
        val m = door("com.xaytag.budget.HEARD", b("""{"pieces":[[{"text":"20.000 nafta","score":-0.1}],[{"text":"9.000 Schnurps","score":-0.5}]]}""")); assertEquals("2 expenses, PYG 29.000", m.getString("title")); assertTrue(m.getString("text")!!, m.getString("text")!!.endsWith("Please check: Schnurps")); showKlaus(m); obj("Schnurps"); undoKlaus(m); assertEquals(before, free)
        // Ohne Betrag trägt er nichts ein
        assertNull(door("com.xaytag.budget.HEARD", b("""{"pieces":[[{"text":"Brot","score":-0.1}]]}""")).getString("id")); assertEquals(before, free)
    }


    /** NFD Voice selbst wird in seinem eigenen Repo getestet, hier kommt seine Antwort an. */
    @Test fun spoken() {
        val before = free; launch(); shot("80-start"); tap("Speak"); obj("NFD Voice is missing"); shot("81-voice-fehlt"); tap("Not now"); tap("Add expense"); obj("Speak"); shot("82-neu")
        val m = model()
        main { m.heard("""{"format":1,"pieces":[[{"text":"20.000 nafta.","language":"es","score":-0.1}],[{"text":"5.000 pH.","language":"de","score":-0.4}],[{"text":"12.500 Milch.","language":"de","score":-0.04}],[{"text":"38.000.","language":"es","score":-0.12}],[{"text":"Toilettenpapier.","language":"de","score":-0.09}],[{"text":"9.000 Schnurps","language":"de","score":-0.5}]]}""") }
        obj("What I heard"); obj("Gasoline"); obj("Toll"); shot("83-gehoert"); reach("Not sure, please check"); shot("84-unsicher")
        main { m.heard("""{"pieces":[[{"text":"Brot","score":-0.1}]]}""") }; tap("Save"); obj("Enter an amount for Bread, or remove it"); reach("Bread"); tap("Bread", "4", "000", "Save amount"); obj("What I heard"); tap("Save"); obj("Settings")
        assertEquals(before - 88500, free); val new = main { store.data.entries.takeLast(6) }; assertEquals(listOf("transport/fuel", "transport/toll", "food/dairy", "hygiene/paper", null, "food/bread"), new.map { it.parts.single().category })
        tap("Undo"); Thread.sleep(500); assertEquals(before, free)
        context.startActivity(Intent("com.xaytag.budget.HEARD").setPackage(context.packageName).putExtra("result", """{"pieces":[[{"text":"Gasté 30 mil en el almuerzo","score":-0.2}]]}""").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); obj("What I heard"); obj("Lunch"); obj("30.000"); device.pressBack(); obj("Settings")
        main { m.heard("""{"pieces":[]}""") }; obj("No amount was understood. Try “50.000 nafta”.")
    }

    @Test fun selectAndTrash() {
        launch(); tab("Entries"); obj("Meat").longClick(); obj("1 selected"); tap("Shampoo"); obj("2 selected"); shot("70-select"); tap("Delete"); gone("Meat"); tap("Settings"); reach("Trash"); tap("Trash", "Restore Meat"); gone("Restore Meat"); device.pressBack(); obj("Salary and month"); device.pressBack(); obj("Meat"); assertNull(find("Shampoo"))
        tap("Search"); device.waitForIdle(); fields()[0].text = "coca"; gone("Meat"); obj("Supermercado"); shot("71-search")
    }

    @Test fun keepsEverything() {
        runBlocking { store.flush() }; val again = main { com.xaytag.app.data.Store(app) }; assertEquals(store.data, again.data)
        main {
            val v = com.xaytag.app.data.Widgets.make(context, store.data, store.money, android.util.SizeF(374f, 225f)).apply(context, android.widget.FrameLayout(context)); fun e(n: Int) = android.view.View.MeasureSpec.makeMeasureSpec(n, android.view.View.MeasureSpec.EXACTLY)
            v.measure(e(982), e(590)); v.layout(0, 0, 982, 590); val b = android.graphics.Bitmap.createBitmap(982, 590, android.graphics.Bitmap.Config.ARGB_8888); v.draw(android.graphics.Canvas(b)); File(shots, "80-widget.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
