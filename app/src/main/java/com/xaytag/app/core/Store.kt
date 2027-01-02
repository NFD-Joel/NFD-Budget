package com.xaytag.app.core

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import kotlin.math.abs

/** Beträge schreiben und lesen. */
class Money(val places: Int, val comma: Boolean) {
    private val f = Format(comma)
    fun show(v: Long): String = (if (v < 0) "−" else "") + f.dress(BigDecimal.valueOf(abs(v), places).toPlainString())
    /** Zum Weitertippen, mit Punkt und ohne unnötige Nullen. */
    fun plain(v: Long): String = if (v == 0L) "" else BigDecimal.valueOf(v, places).stripTrailingZeros().toPlainString()
    fun read(v: BigDecimal): Long = v.setScale(places, RoundingMode.HALF_UP).movePointRight(places).let { if (it.abs() > LIMIT) throw CalcError("Too large") else it.toLong() }
    fun input(text: String): Long? = (Input(text).preview(true) ?: runCatching { Parser(text).all().eval() }.getOrNull())?.let { runCatching { read(it) }.getOrNull() }
    private companion object { val LIMIT = BigDecimal("999999999999999") }
}

private fun Split.map() = linkedMapOf("people" to people, "amounts" to amounts)
fun Data.map() = linkedMapOf<String, Any?>(
    "app" to "NFD Budget", "format" to 2,
    "settings" to settings.run { linkedMapOf("currency" to currency, "comma" to comma, "start" to start, "salary" to salary, "payDay" to payDay, "salaryAccount" to salaryAccount, "bySalary" to bySalary, "carry" to carry, "shared" to shared, "listLanguage" to listLanguage, "accents" to accents, "vibrate" to vibrate, "lock" to lock, "remind" to remind, "lastAccount" to lastAccount, "rates" to rates) },
    "categories" to categories.map { linkedMapOf("id" to it.id, "name" to it.name, "parent" to it.parent, "color" to it.color, "limit" to it.limit) },
    "accounts" to accounts.map { linkedMapOf("id" to it.id, "name" to it.name, "start" to it.start) }, "people" to people.map { linkedMapOf("id" to it.id, "name" to it.name, "active" to it.active, "language" to it.language) },
    "salaryDays" to starts.map { "$it" },
    "fixed" to fixed.map { f -> linkedMapOf("id" to f.id, "name" to f.name, "amount" to f.amount, "next" to "${f.next}", "day" to f.day, "months" to f.months, "category" to f.category, "account" to f.account, "split" to f.split?.map(), "last" to f.last, "left" to f.left, "count" to f.count, "reserve" to f.reserve, "payer" to f.payer, "income" to f.income) },
    "goals" to goals.map { g -> linkedMapOf("id" to g.id, "name" to g.name, "target" to g.target, "monthly" to g.monthly, "deposits" to g.deposits.map { linkedMapOf("id" to it.id, "day" to "${it.day}", "amount" to it.amount) }) },
    "learned" to learned, "names" to names,
    "entries" to entries.map { e ->
        linkedMapOf<String, Any?>("id" to e.id, "kind" to e.kind.name, "day" to "${e.day}", "title" to e.title, "account" to e.account, "to" to e.to, "payer" to e.payer, "note" to e.note, "photo" to e.photo, "fixed" to e.fixed, "salary" to e.salary, "made" to e.made, "deleted" to e.deleted, "foreign" to e.foreign).filterValues { it != null && it != "" && it != false } +
            ("parts" to e.parts.map { p -> linkedMapOf<String, Any?>("name" to p.name, "amount" to p.amount, "category" to p.category, "split" to p.split?.map(), "raw" to p.raw, "detail" to p.detail).filterValues { it != null && it != "" } })
    },
)

private class Get(any: Any?) {
    val m = any as? Map<*, *> ?: emptyMap<Any, Any>()
    fun text(k: String, or: String = "", max: Int = 300) = (m[k] as? String)?.take(max) ?: or
    fun or(k: String) = (m[k] as? String)?.takeIf { it.isNotEmpty() }
    fun flag(k: String, or: Boolean) = m[k] as? Boolean ?: or
    fun num(k: String) = (m[k] as? Number)?.toLong()
    fun day(k: String) = runCatching { LocalDate.parse(m[k] as String) }.getOrNull()
    fun list(k: String) = (m[k] as? List<*> ?: emptyList<Any>()).map(::Get)
    fun strings(k: String) = (m[k] as? List<*>).orEmpty().filterIsInstance<String>()
    fun map(k: String) = (m[k] as? Map<*, *>).orEmpty().entries.mapNotNull { (a, b) -> if (a is String && b is String) a to b else null }.toMap()
    fun split(k: String) = (m[k] as? Map<*, *>)?.let { Get(it) }?.let { s -> Split(s.strings("people").distinct(), (s.m["amounts"] as? Map<*, *>).orEmpty().entries.mapNotNull { (a, b) -> if (a is String && b is Number) a to b.toLong() else null }.toMap()) }?.takeIf { it.people.isNotEmpty() }
}

/** Liest auch Dateien, in denen etwas fehlt oder nicht stimmt. Ein kaputter Eintrag kostet nie die anderen. */
fun readData(any: Any?): Data {
    val g = Get(any); val s = Get(g.m["settings"]); val d = Settings()
    val accounts = g.list("accounts").mapNotNull { a -> a.or("id")?.let { Account(it, a.text("name", it, 60), a.num("start") ?: 0) } }.distinctBy { it.id }.ifEmpty { Data().accounts }
    var cats = g.list("categories").mapNotNull { c -> c.or("id")?.let { Category(it, c.text("name", it, 60), c.or("parent"), c.text("color").takeIf { x -> x in COLORS } ?: "green", c.num("limit")?.takeIf { x -> x > 0 }) } }.distinctBy { it.id }.ifEmpty { DEFAULT_CATEGORIES }
    // Neu in Format 2
    if ((g.num("format") ?: 1) < 2 && cats.any { it.id == "transport" } && cats.none { it.id == "transport/toll" }) cats = cats.toMutableList().also { l -> val at = l.indexOfLast { it.id == "transport/fuel" || it.id == "transport" }; l.add(at + 1, Category("transport/toll", "Tolls", "transport", l.first { it.id == "transport" }.color)) }
    val tops = cats.filter { it.parent == null }.map { it.id }.toSet()
    return Data(
        Settings(
            s.text("currency", d.currency).takeIf { Regex("[A-Z]{3}").matches(it) } ?: d.currency, s.flag("comma", d.comma), s.text("start", d.start), s.num("salary"), (s.num("payDay") ?: 25).toInt().coerceIn(1, 31), s.text("salaryAccount", d.salaryAccount),
            s.flag("bySalary", d.bySalary), s.flag("carry", d.carry), s.flag("shared", d.shared), s.text("listLanguage", d.listLanguage), s.flag("accents", d.accents), s.flag("vibrate", d.vibrate), s.flag("lock", d.lock), s.flag("remind", d.remind), s.text("lastAccount", d.lastAccount), s.map("rates"),
        ),
        g.list("entries").mapNotNull { e ->
            val parts = e.list("parts").mapNotNull { p -> p.num("amount")?.let { Part(p.text("name"), it, p.or("category"), p.split("split"), p.text("raw"), p.text("detail")) } }
            val kind = Kind.entries.firstOrNull { it.name == e.text("kind") }
            if (e.or("id") == null || e.day("day") == null || kind == null || parts.isEmpty()) null
            else Entry(e.text("id"), kind, e.day("day")!!, e.text("title"), parts, e.text("account").ifEmpty { accounts[0].id }, e.or("to"), e.text("payer").ifEmpty { ME }, e.text("note", max = 5000), e.or("photo")?.takeIf { Regex("[\\w-]+\\.jpg").matches(it) }, e.or("fixed"), e.flag("salary", false), e.num("made") ?: 0, e.num("deleted"), e.text("foreign"))
        }.distinctBy { it.id },
        cats.map { if (it.parent != null && it.parent !in tops) it.copy(parent = null) else it }, accounts,
        g.list("people").mapNotNull { p -> p.or("id")?.takeIf { it != ME }?.let { Person(it, p.text("name", "?", 60), p.flag("active", true), p.or("language")?.takeIf { l -> LIST_LANGUAGES.any { it.first == l } }) } }.distinctBy { it.id },
        g.list("fixed").mapNotNull { f -> val n = f.day("next"); if (f.or("id") == null || n == null) null else Fixed(f.text("id"), f.text("name"), f.num("amount"), n, (f.num("day") ?: n.dayOfMonth.toLong()).toInt().coerceIn(1, 31), (f.num("months") ?: 1).toInt().coerceIn(1, 120), f.or("category"), f.text("account").ifEmpty { accounts[0].id }, f.split("split"), f.num("last") ?: 0, f.num("left")?.toInt(), f.num("count")?.toInt(), f.or("reserve"), f.text("payer").ifEmpty { ME }, f.flag("income", false)) }.distinctBy { it.id },
        g.list("goals").mapNotNull { x -> x.or("id")?.let { id -> Goal(id, x.text("name"), x.num("target")?.takeIf { it > 0 }, maxOf(0, x.num("monthly") ?: 0), x.list("deposits").mapNotNull { p -> p.day("day")?.let { Deposit(p.text("id"), it, p.num("amount") ?: 0) } }.distinctBy { it.id }) } }.distinctBy { it.id },
        g.strings("salaryDays").mapNotNull { runCatching { LocalDate.parse(it) }.getOrNull() }.distinct().sorted(), g.map("learned"), g.map("names"),
    )
}

/** Aus der Sicherung kommt dazu, was fehlt. Auf einem leeren Handy gelten auch ihre Einstellungen. */
fun Data.merge(b: Data): Data {
    if (entries.isEmpty() && fixed.isEmpty() && people.isEmpty() && goals.isEmpty()) return b
    fun <T> add(a: List<T>, x: List<T>, id: (T) -> String) = a + x.filter { n -> a.none { id(it) == id(n) } }
    return copy(
        entries = add(entries, b.entries) { it.id }, categories = add(categories, b.categories) { it.id }, accounts = add(accounts, b.accounts) { it.id }, people = add(people, b.people) { it.id },
        fixed = add(fixed, b.fixed) { it.id }, goals = add(goals, b.goals) { it.id }, starts = (starts + b.starts).distinct().sorted(), learned = b.learned + learned, names = b.names + names,
    )
}

/** Tabelle für Excel und Co. Texte, die wie eine Formel aussehen, werden entschärft. */
fun Data.csv(money: Money): String = buildString {
    fun cell(s: String) = (if (s.firstOrNull() in listOf('=', '+', '-', '@', '\t')) "'$s" else s).let { if (it.any { c -> c in ";\"\n\r" }) "\"" + it.replace("\"", "\"\"") + "\"" else it }
    fun num(v: Long) = BigDecimal.valueOf(v, money.places).toPlainString().let { if (money.comma) it.replace('.', ',') else it }
    append("\uFEFFDate;Type;Title;Item;Category;Subcategory;Amount;My share;Account;Paid by;Shared with;Note\r\n")
    for (e in live.sortedBy { it.day }) for (p in e.parts) {
        val c = category(p.category); val t = top(p.category)
        append(listOf("${e.day}", e.kind.name.lowercase(), e.title, p.name, t?.name.orEmpty(), if (c?.parent != null) c.name else "").joinToString(";", transform = ::cell)); append(';')
        append(num(p.amount)).append(';').append(num(if (e.kind == Kind.EXPENSE) p.mine(e.payer) else 0)).append(';')
        append(listOf(accounts.firstOrNull { it.id == e.account }?.name.orEmpty(), person(e.payer), p.split?.people?.filter { it != ME }?.joinToString { person(it) }.orEmpty(), e.note).joinToString(";", transform = ::cell)).append("\r\n")
    }
}
