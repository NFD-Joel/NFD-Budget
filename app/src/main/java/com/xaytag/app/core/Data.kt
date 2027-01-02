package com.xaytag.app.core

import java.time.LocalDate

/** Farben der Kategorien, nur für kleine Punkte und Balken. */
val COLORS = listOf("yellow", "orange", "red", "green", "teal", "violet")
const val ME = "me"

/** Beträge sind ganze Zahlen in der kleinsten Einheit der Währung, bei Guaraní also Guaraníes, bei Dollar Cent. */
data class Category(val id: String, val name: String, val parent: String? = null, val color: String = "green", val limit: Long? = null)
data class Account(val id: String, val name: String, val start: Long = 0)
/** [language]: in welcher Sprache die Liste an diese Person geht, null heißt wie in den Einstellungen. */
data class Person(val id: String, val name: String, val active: Boolean = true, val language: String? = null)

/** Wer zahlt mit. Wer in [amounts] steht, zahlt genau das, die anderen teilen sich den Rest gleich. */
data class Split(val people: List<String>, val amounts: Map<String, Long> = emptyMap())
data class Part(val name: String, val amount: Long, val category: String? = null, val split: Split? = null, /** So stand es auf dem Bon. */ val raw: String = "", /** Menge mal Einzelpreis, nur zum Nachlesen. */ val detail: String = "")

enum class Kind { EXPENSE, INCOME, TRANSFER, /** Mitbewohner gleicht aus. Positiv: er zahlt mir, negativ: ich ihm. */ SETTLE }
data class Entry(
    val id: String, val kind: Kind, val day: LocalDate, val title: String, val parts: List<Part>, val account: String, val to: String? = null, val payer: String = ME, val note: String = "",
    val photo: String? = null, val fixed: String? = null, val salary: Boolean = false, val made: Long = 0, val deleted: Long? = null, /** Betrag in fremder Währung, nur zum Nachlesen. */ val foreign: String = "",
) { val total get() = parts.sumOf { it.amount } }

/** Was regelmäßig kommt. [amount] null: jedes Mal anders, dann fragt die App. [left] Raten, die noch offen sind. */
data class Fixed(
    val id: String, val name: String, val amount: Long?, val next: LocalDate, val day: Int = next.dayOfMonth, val months: Int = 1, val category: String? = null, val account: String = "", val split: Split? = null,
    val last: Long = 0, val left: Int? = null, val count: Int? = null, /** Sparziel, in das der Überschuss geht. */ val reserve: String? = null, val payer: String = ME, val income: Boolean = false,
)
data class Deposit(val id: String, val day: LocalDate, val amount: Long)
data class Goal(val id: String, val name: String, val target: Long? = null, val monthly: Long = 0, val deposits: List<Deposit> = emptyList())

data class Settings(
    val currency: String = "PYG", val comma: Boolean = true, val start: String = "month", val salary: Long? = null, val payDay: Int = 25, val salaryAccount: String = "bank",
    /** true: Der Monat beginnt, wenn der Lohn da ist. false: immer am Tag [payDay]. */ val bySalary: Boolean = true, val carry: Boolean = true, val shared: Boolean = true, val listLanguage: String = "de",
    val accents: Boolean = true, val vibrate: Boolean = true, val lock: Boolean = false, val remind: Boolean = true, val lastAccount: String = "cash", val rates: Map<String, String> = emptyMap(),
)

data class Data(
    val settings: Settings = Settings(), val entries: List<Entry> = emptyList(), val categories: List<Category> = DEFAULT_CATEGORIES, val accounts: List<Account> = listOf(Account("cash", "Cash"), Account("bank", "Bank")),
    val people: List<Person> = emptyList(), val fixed: List<Fixed> = emptyList(), val goals: List<Goal> = emptyList(), /** Tage, an denen Lohn kam. */ val starts: List<LocalDate> = emptyList(),
    /** Gelernt: Name auf dem Bon zu Kategorie und Anzeigename. */ val learned: Map<String, String> = emptyMap(), val names: Map<String, String> = emptyMap(),
) {
    val live get() = entries.filter { it.deleted == null }
    fun category(id: String?) = categories.firstOrNull { it.id == id }
    /** Oberkategorie. */
    fun top(id: String?): Category? = category(id)?.let { c -> category(c.parent) ?: c }
    fun children(id: String) = categories.filter { it.parent == id }
    fun person(id: String) = if (id == ME) "You" else people.firstOrNull { it.id == id }?.name ?: "?"
    val flat get() = people.filter { it.active }
    fun label(id: String?): String = category(id)?.let { c -> category(c.parent)?.let { "${it.name} › ${c.name}" } ?: c.name } ?: "No category"
}

private fun group(id: String, name: String, color: String, vararg sub: String) = listOf(Category(id, name, null, color)) + sub.map { s -> s.split('|').let { Category("$id/${it[0]}", it[1], id, color) } }
val DEFAULT_CATEGORIES: List<Category> =
    group("food", "Food", "green", "vegetables|Vegetables", "fruit|Fruit", "meat|Meat", "bread|Bread", "dairy|Milk, cheese, eggs", "basics|Rice, pasta and more", "drinks|Drinks", "snacks|Snacks") +
    group("hygiene", "Hygiene", "teal", "paper|Toilet paper", "wash|Shampoo and soap", "teeth|Teeth", "cotton|Cotton swabs") +
    group("household", "Household", "violet", "cleaning|Cleaning", "kitchen|Kitchen things") +
    group("transport", "Transport", "yellow", "fuel|Fuel", "toll|Tolls", "repair|Repairs", "bus|Bus and taxi") +
    group("out", "Eating out", "red", "restaurant|Restaurant", "coffee|Coffee and bakery") +
    group("home", "Home", "violet", "rent|Rent", "power|Electricity", "water|Water", "trash|Trash", "internet|Internet", "phone|Phone", "gas|Gas") +
    group("health", "Health", "red", "pharmacy|Pharmacy", "doctor|Doctor") +
    group("work", "Tools and study", "yellow", "tools|Tools", "study|Study") +
    group("fun", "Free time", "orange", "going|Going out", "sport|Sport", "subs|Subscriptions") +
    group("clothes", "Clothes", "teal") + group("other", "Other", "orange")

// Aufteilen

/** Anteil jeder Person. Den Rest beim Runden trägst du, sonst der Erste. Dein Anteil kann negativ sein, wenn andere feste Beträge über dem Preis zahlen. */
fun Split.shares(total: Long): Map<String, Long> {
    if (people.isEmpty()) return mapOf(ME to total)
    val rest = total - people.sumOf { amounts[it] ?: 0 }
    val open = people.filter { it !in amounts }
    if (open.isEmpty()) return people.associateWith { amounts.getValue(it) }.let { m -> if (rest != 0L) m + (ME to (m[ME] ?: 0) + rest) else m }
    val each = rest / open.size
    val odd = rest - each * open.size
    val first = if (ME in open) ME else open.first()
    return people.associateWith { amounts[it] ?: (each + if (it == first) odd else 0) }
}

/** Was davon in dein Budget zählt. */
fun Part.mine(payer: String = ME): Long = if (split == null) (if (payer == ME) amount else 0) else (split.shares(amount)[ME] ?: 0).let { if (amount >= 0) maxOf(0, it) else it }
/** Was andere mehr zahlen, als es kostet. */
fun Part.surplus(): Long = split?.shares(amount)?.get(ME)?.let { if (amount >= 0 && it < 0) -it else 0 } ?: 0
fun Entry.mine(): Long = if (kind == Kind.EXPENSE) parts.sumOf { it.mine(payer) } else 0

// Monate

data class Period(val start: LocalDate, /** Letzter Tag, beim laufenden Monat der erwartete. */ val end: LocalDate, val open: Boolean = false) {
    operator fun contains(d: LocalDate) = d in start..end
    fun daysLeft(today: LocalDate) = maxOf(1, end.toEpochDay() - today.toEpochDay() + 1).toInt()
}

fun LocalDate.onDay(day: Int): LocalDate = withDayOfMonth(minOf(day, lengthOfMonth()))
private fun nextPay(after: LocalDate, day: Int): LocalDate { var d = after.onDay(day); while (d <= after) d = d.plusMonths(1).onDay(day); return d }

fun Data.period(date: LocalDate, today: LocalDate): Period {
    val s = settings
    fun usual(d: LocalDate): Period { val a = d.onDay(s.payDay).let { if (it > d) d.minusMonths(1).onDay(s.payDay) else it }; return Period(a, nextPay(a, s.payDay).minusDays(1)) }
    val list = starts.sorted()
    if (!s.bySalary || list.isEmpty()) return usual(date).let { it.copy(open = today in it) }
    if (date < list.first()) return usual(date).let { p -> if (p.end >= list.first()) p.copy(end = list.first().minusDays(1)) else p }
    val n = list.indexOfLast { it <= date }
    if (n < list.lastIndex) return Period(list[n], list[n + 1].minusDays(1))
    // Kommt der Lohn früher oder später, zählt der erwartete Tag frühestens zwei Wochen nach dem letzten
    val due = nextPay(list[n].plusDays(14), s.payDay).minusDays(1)
    return Period(list[n], maxOf(due, today, date), true)
}
fun Data.salaryDue(): LocalDate? = starts.maxOrNull()?.let { nextPay(it.plusDays(14), settings.payDay) }

/** Der laufende und die [n] - 1 davor, neuester zuerst. */
fun Data.periods(n: Int, today: LocalDate): List<Period> = generateSequence(period(today, today)) { period(it.start.minusDays(1), today) }.take(n).toList()

data class Month(val period: Period, val carried: Long, val income: Long, val fixed: Long, /** Davon noch nicht gebucht. */ val upcoming: Long, val saved: Long, val spent: Long) {
    val free get() = carried + income - fixed - saved - spent
    fun perDay(today: LocalDate) = maxOf(0, free) / period.daysLeft(today)
}

/** Was von einem Fixkosten-Eintrag im Zeitraum noch kommt. */
private fun Fixed.coming(p: Period): Int { var n = 0; var d = next; while (d <= p.end && (left == null || n < left)) { n++; d = step(d) }; return n }
fun Fixed.step(d: LocalDate): LocalDate = d.withDayOfMonth(1).plusMonths(months.toLong().coerceAtLeast(1)).onDay(day)
fun Fixed.part(sum: Long = amount ?: last) = Part(name, sum, category, split)

fun Data.month(p: Period, today: LocalDate, deep: Int = 0): Month {
    val list = live.filter { it.day in p }
    // Übertrag erst ab dem ersten Monat mit Lohn, und nie endlos zurück
    val begin = starts.minOrNull() ?: live.minOfOrNull { it.day }
    val carried = if (settings.carry && begin != null && p.start > begin && deep < 120) month(period(p.start.minusDays(1), today), today, deep + 1).free else 0
    val coming = if (p.open) fixed.sumOf { f -> if (f.income) 0L else f.part().mine(f.payer) * f.coming(p) } else 0
    return Month(
        p, carried, list.filter { it.kind == Kind.INCOME }.sumOf { it.total }, list.filter { it.fixed != null }.sumOf { it.mine() } + coming, coming,
        goals.sumOf { g -> g.deposits.filter { it.day in p }.sumOf { it.amount } }, list.filter { it.fixed == null }.sumOf { it.mine() },
    )
}

/** Dein Anteil je Kategorie, ohne Fixkosten. */
fun Data.byCategory(p: Period, withFixed: Boolean = false): Map<String?, Long> {
    val m = HashMap<String?, Long>()
    for (e in live) if (e.kind == Kind.EXPENSE && e.day in p && (withFixed || e.fixed == null)) for (x in e.parts) x.mine(e.payer).let { if (it != 0L) m.merge(x.category?.takeIf { c -> category(c) != null }, it, Long::plus) }
    return m
}
fun Data.spentIn(c: Category, by: Map<String?, Long>): Long = (by[c.id] ?: 0) + children(c.id).sumOf { by[it.id] ?: 0 }

fun Data.balance(a: Account, until: LocalDate): Long = a.start + live.filter { it.day <= until }.sumOf { e ->
    when (e.kind) {
        Kind.EXPENSE -> if (e.payer == ME && e.account == a.id) -e.total else 0L
        Kind.INCOME, Kind.SETTLE -> if (e.account == a.id) e.total else 0L
        Kind.TRANSFER -> (if (e.account == a.id) -e.total else 0L) + (if (e.to == a.id) e.total else 0L)
    }
}
fun Data.saved(g: Goal): Long = g.deposits.sumOf { it.amount } + fixed.filter { it.reserve == g.id }.map { it.id }.toSet().let { ids -> live.filter { it.fixed in ids }.sumOf { e -> e.parts.sumOf { it.surplus() } } }

// Regelmäßiges

/** Bucht, was fällig ist. Was jedes Mal anders ist, wartet auf den Betrag. */
fun Data.book(today: LocalDate, now: Long): Data {
    val new = ArrayList<Entry>()
    val list = fixed.mapNotNull { f0 ->
        var f = f0
        while (f.amount != null && f.next <= today && (f.left == null || f.left!! > 0)) { new += f.entry(f.amount!!, now); f = f.advance() }
        if (f.left == 0 && f0.left != 0) f.copy(left = 0) else f
    }
    val p = period(today, today)
    val saving = goals.map { g ->
        val done = g.target != null && saved(g) >= g.target
        if (g.monthly > 0 && !done && starts.isNotEmpty() && g.deposits.none { it.id == "m/${p.start}" }) g.copy(deposits = g.deposits + Deposit("m/${p.start}", p.start, g.monthly)) else g
    }
    return if (new.isEmpty() && list == fixed && saving == goals) this else copy(entries = entries + new, fixed = list, goals = saving)
}
fun Fixed.entry(sum: Long, now: Long) = Entry("f/$id/$next", if (income) Kind.INCOME else Kind.EXPENSE, next, name, listOf(part(sum)), account, payer = payer, fixed = id, made = now)
fun Fixed.advance(sum: Long? = null) = copy(next = step(next), left = left?.minus(1), last = sum ?: amount ?: last)
fun Data.waiting(today: LocalDate): List<Fixed> = fixed.filter { it.amount == null && it.next <= today && it.left != 0 }
fun Data.enter(id: String, sum: Long, now: Long): Data {
    val f = fixed.firstOrNull { it.id == id } ?: return this
    return copy(entries = entries.filter { it.id != "f/$id/${f.next}" } + f.entry(sum, now), fixed = fixed.map { if (it.id == id) it.advance(sum) else it })
}
