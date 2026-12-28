package com.xaytag.app.core

import java.math.BigDecimal
import java.math.RoundingMode

/** Eine Lesart aus NFD Voice. 0 ist ganz sicher, je kleiner, desto unsicherer. */
data class Heard(val text: String, val score: Double)
/** Eine gesprochene Ausgabe. [amount] null: Der Betrag fehlt. [doubt]: Hier soll der Nutzer noch einmal hinsehen. */
data class Item(val amount: Long?, val name: String, val doubt: Boolean = false, val shared: Boolean = false)
data class Spoken(val items: List<Item>, val yesterday: Boolean = false)

/** Antwort von NFD Voice: Stücke zwischen den Sprechpausen, je mit Lesarten. */
fun readHeard(json: String): List<List<Heard>> = runCatching {
    ((Json.read(json) as Map<*, *>)["pieces"] as List<*>).map { p -> (p as List<*>).mapNotNull { h -> (h as Map<*, *>).let { m -> (m["text"] as? String)?.take(2000)?.let { Heard(it, (m["score"] as? Number)?.toDouble() ?: -1.0) } } } }.filter { it.isNotEmpty() }
}.getOrDefault(emptyList())

/** Beispiele für die Erkennung. Beträge am Ende bringen sie dazu, Zahlen als Ziffern zu schreiben. */
fun Data.hints(money: Money): String {
    val own = (names.values.toList().takeLast(12) + live.takeLast(40).flatMap { it.parts }.map { it.raw.ifEmpty { it.name } }.distinct().takeLast(12)).filter { it.length in 3..24 && it.none(Char::isDigit) }.distinct()
    val say = if (money.places == 0) listOf(10000L to "peaje", 25000L to "Brot und Milch", 60000L to "nafta", 12500L to "pan", 30000L to "almuerzo", 45000L to "Fleisch", 8000L to "Seife", 20000L to "papel higiénico")
    else listOf(350L to "Brot", 1250L to "pizza", 4500L to "Benzin", 899L to "Seife", 230L to "leche", 6000L to "Internet").map { (a, n) -> a * (if (money.places > 2) 10 else 1) to n }
    return (own + "Peaje, nafta, diesel, almuerzo, pan, leche, carne, pollo, queso, huevos, arroz, yerba, gaseosa, cerveza, jabón, papel higiénico, farmacia, alquiler, Milch, Brot, Butter, Käse, Eier, Fleisch, Gemüse, Obst, Kaffee, Bier, Seife, Toilettenpapier, Waschmittel, Mittagessen, Miete, Strom, Werkzeug".split(", ")).distinct().joinToString(", ") + ". " + say.joinToString(" ") { (a, n) -> "${money.show(a)} $n." }
}

// Zahlwörter

private val SMALL = mapOf(
    "null" to 0, "ein" to 1, "eins" to 1, "eine" to 1, "zwei" to 2, "zwo" to 2, "drei" to 3, "vier" to 4, "funf" to 5, "sechs" to 6, "sieben" to 7, "acht" to 8, "neun" to 9, "zehn" to 10, "elf" to 11, "zwolf" to 12, "dreizehn" to 13, "vierzehn" to 14, "funfzehn" to 15, "sechzehn" to 16, "siebzehn" to 17, "achtzehn" to 18, "neunzehn" to 19,
    "zwanzig" to 20, "dreisig" to 30, "dreissig" to 30, "vierzig" to 40, "funfzig" to 50, "sechzig" to 60, "siebzig" to 70, "achtzig" to 80, "neunzig" to 90,
    "un" to 1, "uno" to 1, "una" to 1, "dos" to 2, "tres" to 3, "cuatro" to 4, "cinco" to 5, "seis" to 6, "siete" to 7, "ocho" to 8, "nueve" to 9, "diez" to 10, "once" to 11, "doce" to 12, "trece" to 13, "catorce" to 14, "quince" to 15, "dieciseis" to 16, "diecisiete" to 17, "dieciocho" to 18, "diecinueve" to 19,
    "veinte" to 20, "veintiun" to 21, "veintiuno" to 21, "veintidos" to 22, "veintitres" to 23, "veinticuatro" to 24, "veinticinco" to 25, "veintiseis" to 26, "veintisiete" to 27, "veintiocho" to 28, "veintinueve" to 29, "treinta" to 30, "cuarenta" to 40, "cincuenta" to 50, "sesenta" to 60, "setenta" to 70, "ochenta" to 80, "noventa" to 90,
    "cien" to 100, "ciento" to 100, "doscientos" to 200, "trescientos" to 300, "cuatrocientos" to 400, "quinientos" to 500, "seiscientos" to 600, "setecientos" to 700, "ochocientos" to 800, "novecientos" to 900,
    "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10, "eleven" to 11, "twelve" to 12, "thirteen" to 13, "fourteen" to 14, "fifteen" to 15, "sixteen" to 16, "seventeen" to 17, "eighteen" to 18, "nineteen" to 19, "twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50, "sixty" to 60, "seventy" to 70, "eighty" to 80, "ninety" to 90,
)
private val TIMES = mapOf("hundert" to 100L, "hundred" to 100L, "mil" to 1000L, "tausend" to 1000L, "thousand" to 1000L, "millon" to 1_000_000L, "millones" to 1_000_000L, "million" to 1_000_000L, "millionen" to 1_000_000L)
/** Deutsche Zahlen stehen in einem Wort: zwölftausendfünfhundert. */
private fun german(w: String): Long? {
    if (w.isEmpty()) return null
    SMALL[w]?.let { return it.toLong() }
    for ((k, f) in listOf("tausend" to 1000L, "hundert" to 100L)) { val i = w.indexOf(k); if (i >= 0) { val a = w.take(i); val b = w.drop(i + k.length).removePrefix("und"); return ((if (a.isEmpty()) 1 else german(a) ?: return null) * f) + if (b.isEmpty()) 0 else german(b) ?: return null } }
    val i = w.indexOf("und"); if (i > 0) { val a = german(w.take(i)); val b = german(w.drop(i + 3)); if (a != null && b != null && a < 10 && b in 20..90) return a + b }
    return null
}

private sealed interface Bit { class Word(val text: String) : Bit; class Sum(val value: BigDecimal) : Bit }
private val TOKEN = Regex("\\d+(?:[.,]\\d+)*|[\\p{L}][\\p{L}'’-]*")
private val DROP = setOf("guarani", "guaranies", "guaraní", "gs", "pyg", "euro", "euros", "dollar", "dollars", "dolar", "dolares", "pesos", "reales", "ich", "habe", "hab", "ausgegeben", "bezahlt", "gezahlt", "gekauft", "gaste", "pague", "compre", "spent", "paid", "bought", "gestern", "ayer", "yesterday", "noch", "geteilt", "compartido", "wg", "heute", "hoy", "today")
private val EDGE = setOf("por", "fur", "de", "del", "en", "para", "von", "vom", "for", "of", "on", "und", "y", "and", "e", "el", "la", "los", "las", "the", "a", "der", "die", "das", "den", "un", "una", "ein", "eine", "einen", "con", "mit", "mas", "plus", "dann", "luego", "despues", "then", "in", "im", "beim", "am", "kosteten", "kostete", "kostet", "costo", "cost", "war", "waren")

class SpokenReader(private val data: Data, private val places: Int) {
    private fun number(s: String): BigDecimal {
        if (Regex("\\d{1,3}([.,]\\d{3})+").matches(s) && (places == 0 || s.count { it == '.' || it == ',' } > 1 || s.contains('.') == data.settings.comma)) return BigDecimal(s.filter(Char::isDigit))
        val i = s.indexOfLast { it == '.' || it == ',' }
        return if (i < 0) BigDecimal(s) else BigDecimal(s.take(i).filter(Char::isDigit) + "." + s.drop(i + 1))
    }

    private fun bits(text: String): List<Bit> {
        // "p.h." ist ein Wort
        val t = Regex("(?<!\\p{L})(\\p{L})\\.(\\p{L})\\.?(?!\\p{L})").replace(text, "$1$2")
        val raw = TOKEN.findAll(t).map { it.value }.toList(); val out = ArrayList<Bit>(); var i = 0
        while (i < raw.size) {
            // Alles einsammeln, was zusammen eine Zahl ist
            var sum = BigDecimal.ZERO; var part = BigDecimal.ZERO; var any = false; var digits = false; var j = i; var end = i
            while (j < raw.size) {
                val w = raw[j]; val n = norm(w); val f = TIMES[n]; val v = if (w[0].isDigit()) number(w) else if (f == null) german(n)?.let(BigDecimal::valueOf) else null
                if (f != null) {
                    // "12.500 mil" ist ein Hörfehler, die Zahl war schon ganz
                    if (part >= BigDecimal(1000) && f <= 1000) { end = ++j; continue }
                    if (f == 100L) part = maxOf(part, BigDecimal.ONE) * BigDecimal(100) else { sum += maxOf(part, BigDecimal.ONE) * BigDecimal(f); part = BigDecimal.ZERO }
                    any = true; j++; end = j; continue
                }
                if (v != null) {
                    val whole = sum + part; val tail = whole.remainder(BigDecimal(1000)).toInt()
                    val fits = !any || v < BigDecimal(1000) && whole.signum() > 0 && (tail == 0 || !w[0].isDigit() && (tail % 100 == 0 && v < BigDecimal(100) || tail % 100 in 20..90 && tail % 10 == 0 && v < BigDecimal.TEN))
                    if (!fits) break
                    part += v; any = true; if (w[0].isDigit()) digits = true; j++; end = j; continue
                }
                // treinta y ocho
                if (any && n in listOf("y", "und", "and") && j + 1 < raw.size && !raw[j + 1][0].isDigit() && (SMALL[norm(raw[j + 1])] ?: 99) < 10 && part.signum() > 0 && part.toInt() % 10 == 0) { j++; continue }
                break
            }
            val v = sum + part
            // "una pizza" ist keine Zahl, und "2 cervezas" kein Betrag in Guaraníes
            val sure = any && (digits || v > BigDecimal(12) || end - i > 1) && (places > 0 || v >= BigDecimal(100))
            if (sure) { out += Bit.Sum(v); i = end } else { if (!raw[i][0].isDigit() || i + 1 < raw.size && !raw[i + 1][0].isDigit() && norm(raw[i + 1]) !in TIMES) out += Bit.Word(raw[i]); i++ }
        }
        return out
    }

    private fun name(words: List<String>): String {
        val w = words.filter { norm(it) !in DROP }.toMutableList()
        while (w.isNotEmpty() && norm(w.first()) in EDGE) w.removeAt(0)
        while (w.isNotEmpty() && norm(w.last()) in EDGE) w.removeAt(w.lastIndex)
        return w.joinToString(" ").takeIf { it.any(Char::isLetter) }.orEmpty()
    }
    private fun amount(v: BigDecimal): Long? = runCatching { v.setScale(places, RoundingMode.HALF_UP).movePointRight(places).longValueExact() }.getOrNull()?.takeIf { it in 1..999_999_999_999 }

    fun items(text: String): List<Item> {
        val shared = Regex("\\b(wg|geteilt|compartido|shared)\\b").containsMatchIn(norm(text))
        val sums = ArrayList<BigDecimal>(); val words = arrayListOf(ArrayList<String>())
        for (b in bits(text)) when (b) { is Bit.Sum -> { sums += b.value; words += ArrayList<String>() }; is Bit.Word -> words.last() += b.text }
        val names = words.map(::name)
        if (sums.isEmpty()) return names[0].let { if (it.isEmpty()) emptyList() else listOf(Item(null, it, true, shared)) }
        // Betrag zuerst: Der Name steht dahinter. Sonst steht er davor.
        val own = if (names[0].isEmpty()) names.drop(1).toMutableList() else names.dropLast(1).toMutableList().also { l -> if (names.last().isNotEmpty()) { val n = l.indexOfLast { it.isEmpty() }; if (n >= 0) l[n] = names.last() else l[l.lastIndex] += " " + names.last() } }
        return sums.mapIndexedNotNull { n, v -> amount(v)?.let { Item(it, own[n], own[n].isEmpty(), shared) } }
    }

    private fun value(h: Heard, items: List<Item>) = h.score + items.sumOf { i -> (if (i.name.isEmpty()) 0.0 else data.recognize(i.name).let { if (it.second == null) 0.0 else if (it.third) 0.35 else 0.6 }) } / maxOf(1, items.size) + if (items.any { it.amount != null }) 0.3 else 0.0

    fun read(pieces: List<List<Heard>>): Spoken {
        val out = ArrayList<Item>()
        for (p in pieces) {
            val all = p.map { it to items(it.text) }.filter { it.second.isNotEmpty() }
            val (h, best) = all.maxByOrNull { (h, i) -> value(h, i) } ?: continue
            // Verstehen zwei Sprachen verschiedene Beträge, entscheidet der Nutzer
            val split = all.any { (o, i) -> o !== h && o.score > h.score - 0.5 && i.mapNotNull { it.amount } != best.mapNotNull { it.amount } }
            for (i in best) {
                val last = out.lastOrNull(); val now = i.copy(doubt = i.doubt || split || h.score < -0.7)
                // "38.000", Pause, "Toilettenpapier", oder umgekehrt
                if (best.size == 1 && last != null && last.amount != null && last.name.isEmpty() && now.amount == null) out[out.lastIndex] = now.copy(amount = last.amount, doubt = split || h.score < -0.7, shared = last.shared || now.shared)
                else if (best.size == 1 && last != null && last.amount == null && now.amount != null && now.name.isEmpty()) out[out.lastIndex] = last.copy(amount = now.amount, doubt = split || h.score < -0.7, shared = last.shared || now.shared)
                else out += now
            }
        }
        return Spoken(out.map { it.copy(doubt = it.doubt || it.name.isEmpty() || data.recognize(it.name).let { r -> r.second == null || r.third }) }, pieces.any { p -> Regex("\\b(gestern|ayer|yesterday)\\b").containsMatchIn(norm(p[0].text)) })
    }
}

/** So schreibt die Erkennung manche Wörter, die sie nicht kennt. */
private val SOUNDS = mapOf("ph" to "peaje", "p h" to "peaje", "peage" to "peaje", "piaje" to "peaje", "peache" to "peaje", "beaje" to "peaje", "nafter" to "nafta", "nasta" to "nafta")

/** Anzeigename, Kategorie und ob das nur ähnlich klingt. */
fun Data.recognize(raw: String): Triple<String, String?, Boolean> {
    val g = guess(raw); if (g.category != null) return Triple(g.name, g.category, false)
    val key = norm(raw); SOUNDS[key]?.let { s -> val x = guess(s); return Triple(x.name, x.category, false) }
    // Verhört: das ähnlichste bekannte Wort, auch wenn es auseinandergeschrieben ist
    val k = key.replace(" ", ""); if (k.length < 4) return Triple(g.name, null, false)
    val near = (DICTIONARY.flatMap { it.third } + learned.keys).filter { it.length >= 4 }.minByOrNull { w -> far(k, w.replace(" ", "")).toDouble() / maxOf(k.length, w.length) + if (w[0] == k[0]) 0.0 else 0.05 } ?: return Triple(g.name, null, false)
    val n = near.replace(" ", ""); val d = far(k, n)
    return if (d <= maxOf(k.length, n.length) * 0.25) guess(near).let { Triple(it.name, it.category, d > 0) } else Triple(g.name, null, false)
}

private fun far(a: String, b: String): Int {
    if (kotlin.math.abs(a.length - b.length) > 4) return 99
    var p = IntArray(b.length + 1) { it }
    for (i in a.indices) { val q = IntArray(b.length + 1); q[0] = i + 1; for (j in b.indices) q[j + 1] = minOf(q[j] + 1, p[j + 1] + 1, p[j] + if (a[i] == b[j]) 0 else 1); p = q }
    return p[b.length]
}
