package com.xaytag.app.core

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.util.Locale

/** Was der QR-Code einer elektronischen Factura verrät. */
data class Qr(val total: BigDecimal, val day: LocalDate?, val items: Int?, val ruc: String?)
/** Ein Posten. [amount] ist immer, was er zusammen kostet. Dazu, wenn lesbar, Menge und Preis für ein Stück oder ein Kilo. */
data class ReadItem(val raw: String, val amount: Long, val count: BigDecimal? = null, val each: Long? = null, val weight: Boolean = false, /** Beim Lesen gab es Zweifel. */ val unsure: Boolean = false) {
    /** Menge mal Preis ergibt den Betrag, bis auf das Runden beim Wiegen. */
    val adds get() = count != null && each != null && near(count, each, amount)
}
private fun near(count: BigDecimal, each: Long, amount: Long): Boolean { val p = count.multiply(BigDecimal(each)).setScale(0, RoundingMode.HALF_UP).toLong(); return if (count.stripTrailingZeros().scale() <= 0) p == amount else kotlin.math.abs(p - amount) <= maxOf(50, amount / 100) }
data class Receipt(val shop: String, val day: LocalDate?, val items: List<ReadItem>, val total: Long?, val ruc: String? = null) {
    val sum get() = items.sumOf { it.amount }
    val fits get() = total != null && total == sum
}

fun readQr(text: String): Qr? {
    if ("ekuatia" !in text) return null
    val m = text.substringAfter('?', "").split('&').associate { it.substringBefore('=') to it.substringAfter('=', "") }
    val total = m["dTotGralOpe"]?.toBigDecimalOrNull() ?: return null
    // Das Datum steht als Hexzahl der Zeichen darin
    val day = m["dFeEmiDE"]?.let { h -> runCatching { LocalDate.parse(h.chunked(2).map { it.toInt(16).toChar() }.joinToString("").take(10)) }.getOrNull() }
    return Qr(total, day, m["cItems"]?.toIntOrNull(), m["Id"]?.takeIf { it.length == 44 }?.substring(2, 10)?.trimStart('0'))
}

private val ACCENTS = mapOf('á' to 'a', 'é' to 'e', 'í' to 'i', 'ó' to 'o', 'ú' to 'u', 'ü' to 'u', 'ñ' to 'n', 'ä' to 'a', 'ö' to 'o', 'ß' to 's', 'ã' to 'a', 'ç' to 'c')
/** Zum Vergleichen: klein, ohne Akzente, nur Wörter. */
fun norm(s: String): String = s.lowercase(Locale.ROOT).map { ACCENTS[it] ?: if (it in 'a'..'z' || it in '0'..'9') it else ' ' }.joinToString("").split(' ').filter { it.isNotEmpty() }.joinToString(" ")

private val THOUSANDS = Regex("(?<![\\d.,])[-−]?[1-9]\\d{0,2}(?:[.,]\\d{3})+(?:[.,]\\d{2})?(?![\\d])")
private val BARE = Regex("(?<![\\d.,\\w])[-−]?[1-9]\\d{2,6}(?![\\w.,%])")
private val CENTS = Regex("(?<![\\d.,])[-−]?\\d+(?:[.,]\\d{3})*[.,]\\d{2}(?!\\d)")
private val UNITS = setOf("kg", "kgs", "un", "uni", "und", "unid", "unidad", "u", "lt", "gr", "g", "gs", "pyg", "x", "iva", "c", "ex", "exe", "exenta", "cant", "pza", "k")
private val LONG_MEASURES = setOf("kilo", "kilos", "litro", "litros", "docena", "docenas", "porcion", "porciones", "bocha", "bochas", "pote", "potes")
private val MEASURES = LONG_MEASURES + setOf("kg", "kgs", "lt", "lts")
private val TIMES = Regex("(\\d{1,3}(?:[.,]\\d{1,3})?)\\s*(\\p{L}{1,4}\\.?)?\\s*[xX*×]\\s*(?:gs\\.?\\s*)?(?=\\d)", RegexOption.IGNORE_CASE)
/** "1 Kilo", wenn Ziffer und Wort zusammenkleben: "31HKilo", "ZiKilo", "1filo" */
private val SMEARED = Regex("([\\dZz¿il|]{1,2})\\p{L}{0,2}?[KkYyf]ilo")
private val LEADING = Regex("^[^\\p{L}\\d]*(\\d{1,3}(?:[.,]\\d{1,3})?)(?:\\s|(?=\\p{L}))")
private val STOP = Regex("^(sub ?total|total|iva|liquidacion|gravad|exent|efectivo|vuelto|su vuelto|tarjeta|cambio|pago|importe|redondeo|donacion|ruc|timbrado|factura|ticket|caja|cajer|vendedor|fecha|hora|cliente|nombre|pedido|turno|mesa|mozo|moza|orden |comanda|can |razon|tel|telefono|direccion|avda|av |suc|sucursal|condicion|contado|credito|vigencia|valido|inicio|fin |cdc|consulte|gracias|nro|no |n o |cant |cantidad|codigo|cod |descrip|articulo|articulos|items|moneda|documento|original|duplicado|debito|puntos|recibido|entregado|gs |www|http|este |si su |5 |10 |ci )")
private val DATE = Regex("(?<!\\d)(\\d{1,2})\\s?[/.-]\\s?(\\d{1,2})\\s?[/.-]\\s?(20\\d{2}|\\d{2})(?!\\d)")
private val COMPANY = Regex("\\b(s ?a ?e ?c ?a|s ?a|s ?r ?l|e ?a ?s|ltda|super|supermercado|autoservice|autoservicio|despensa|farmacia|estacion|servicentro|cooperativa|ferreteria|panaderia|carniceria|market|shopping|minimercado)\\b")

/** Häufige Lesefehler in Zahlen: O statt 0, l statt 1, Leerzeichen um den Punkt. */
private fun fix(s: String) = s
    .replace(Regex("(?<=[\\d.,])[Oo](?=[\\dOo.,\\s]|$)"), "0").replace(Regex("(?<=[\\d.,])[Oo](?=[\\d.,\\s]|$)"), "0")
    .replace(Regex("(?<=\\d[.,]?)[lI|](?=\\d)"), "1").replace(Regex("(?<![\\p{L}\\d])(\\d{1,3})\\s*([.,])\\s*(?=\\d{3}(?!\\d))"), "$1$2").replace(Regex("(?<=\\d)[.,]{2,}(?=\\d{3})"), ".")
    // "1 Kilo" wird gern als "iKilo" gelesen, und Flecken am Rand als Buchstaben vor der Menge
    .replace(Regex("(?<!\\S)[iíl¡|]\\s?[KkY]i[l1]o\\b"), "1 Kilo").replace(Regex("\\b(\\d{1,2})\\s?[KkY]i[l1]o\\b"), "$1 Kilo").replace(Regex("^[^\\d\\s]{1,2}\\s(?=\\d{1,2}\\s+(\\d{1,2}\\s)?\\p{Lu}\\p{L}{2})"), "")

/** Macht aus gelesenem Text einzelne Posten. [places] sind die Nachkommastellen der Währung. */
class ReceiptReader(private val places: Int) {
    private fun amounts(line: String): List<MatchResult> = if (places > 0) CENTS.findAll(line).toList() else THOUSANDS.findAll(line).toList().ifEmpty { BARE.findAll(line).toList() }
    private fun value(s: String): Long {
        val neg = s[0] == '-' || s[0] == '−'
        val d = s.filter(Char::isDigit)
        // 53.500,00 kommt bei Guaraníes auch vor
        val cents = Regex("[.,]\\d{2}$").containsMatchIn(s)
        val v = if (places > 0) d.toLong() * (if (places > 2) 10 else 1) else if (cents) d.dropLast(2).toLong() else d.toLong()
        return if (neg) -v else v
    }

    private fun name(s: String): String {
        val words = s.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.toMutableList()
        // Vorne: laufende Nummer, Menge, Strichcode. Hinten: Menge und Einheit
        // Flecken, dann ein Strichcode oder eine Nummer: alles davor weg
        words.take(4).indexOfFirst { Regex("\\d{4,14}").matches(it) }.let { k -> if (k > 0 && words.take(k).all { w -> w.count(Char::isLetter) < 3 }) repeat(k) { words.removeAt(0) } }
        var gone = false
        while (words.isNotEmpty() && !(words.size > 1 && norm(words[1]) in MEASURES && Regex("\\d{1,3}").matches(words[0]) && (gone || words.size == 2)) && (Regex("[\\d.,*#|:;_=\"'~\\-–—/\\\\()\\[\\]{}%$]+[xX*]?").matches(words[0]) || words[0].length < 2 && !words[0][0].isDigit())) { gone = gone || words[0][0].isDigit(); words.removeAt(0) }
        // "1Kilo" klebt beim Lesen oft zusammen
        if (words.isNotEmpty()) Regex("(\\d{1,3})(\\p{L}+)").matchEntire(words[0])?.let { m -> if (norm(m.groupValues[2]) in LONG_MEASURES) { words[0] = m.groupValues[1]; words.add(1, m.groupValues[2]) } }
        while (words.isNotEmpty() && words.last().let { w -> !w.any(Char::isLetterOrDigit) || Regex("\\d+([.,]\\d+)?").matches(w) && words.size > 1 || words.size > 1 && (norm(w) in UNITS || w.length == 1) }) words.removeAt(words.size - 1)
        return words.joinToString(" ").trim(' ', '.', ',', '-', ':', '*', '|', '_', '=', '~')
    }
    private fun real(name: String) = Regex("[\\p{L}]{3,}").containsMatchIn(name)

    fun read(text: String, qr: Qr? = null): Receipt = settle(listOf(parse(text, qr)), qr != null)

    /** Menge und Einzelpreis in einer Zeile. [found] sind ihre Beträge, der letzte ist der Endpreis. */
    private fun figures(l: String, found: List<MatchResult>, amount: Long): Triple<BigDecimal?, Long?, Boolean> {
        fun count(t: String) = t.replace(',', '.').toBigDecimalOrNull()?.takeIf { it.signum() > 0 && it < BigDecimal(1000) }
        TIMES.find(l)?.let { m ->
            val n = count(m.groupValues[1]); val at = found.firstOrNull { it.range.first > m.groups[1]!!.range.last }; val unit = norm(m.groupValues[2])
            if (n != null && at != null) return Triple(n, value(at.value), unit.startsWith("k") || n.stripTrailingZeros().scale() > 0)
        }
        val m = LEADING.find(l); val n = m?.let { count(it.groupValues[1]) }
        // Der Einzelpreis steht gleich vor dem Endpreis. Ein Betrag ganz vorne ist die Menge.
        val each = found.dropLast(1).lastOrNull { it.range.first > (m?.range?.last ?: -1) }?.let { value(it.value) }?.takeIf { it > 0 && it <= amount * 1.01 + 50 || n != null && n < BigDecimal.ONE }
        if (each == null) return Triple(null, null, false)
        val scale = n != null && n.stripTrailingZeros().scale() > 0 || n != null && Regex("[.,]").containsMatchIn(m.groupValues[1])
        return Triple(n, each, scale)
    }

    /** Liest einen Durchgang der Texterkennung, ohne nachzurechnen. */
    fun parse(text: String, qr: Qr? = null): Receipt {
        val lines = text.lines().map { fix(it.trim()) }.filter { it.isNotEmpty() }
        var total: Long? = null
        val items = ArrayList<ReadItem>()
        var waiting: String? = null
        var over = false
        /** Ein Betrag allein in der Zeile, auf einfachen Bons ist das der Endpreis. */
        var alone: Long? = null
        for (whole in lines) {
            // Ein Datum ist nie ein Preis
            val dated = DATE.containsMatchIn(whole)
            val l = DATE.replace(whole, " ")
            // Flecken am Papierrand werden zu einzelnen Buchstaben vor dem Wort
            val n = norm(l).let { x -> x.split(' ').dropWhile { it.length < 3 && !it.any(Char::isDigit) }.joinToString(" ").takeIf { it.isNotEmpty() && (STOP.containsMatchIn("$it ") || it.startsWith("total")) && !STOP.containsMatchIn("$x ") } ?: x }
            val found = amounts(l)
            if (Regex("^(monto |importe )?t[o0]ta[l1i]\\b").containsMatchIn(n) && !Regex("(iva|items|articulos|unidades|gravad|exent|desc)").containsMatchIn(n)) {
                val v = found.lastOrNull()?.let { value(it.value) }
                if (v != null && (total == null || !over)) total = v
                if (v != null || items.isNotEmpty()) over = true
                waiting = null
                continue
            }
            if (over) continue
            val off = Regex("(descuento|desc |dto|rebaja|promo|bonif)").containsMatchIn("$n ")
            if (!off && STOP.containsMatchIn("$n ")) { waiting = null; continue }
            if (dated && (found.isEmpty() || STOP.containsMatchIn("${norm(whole)} "))) { waiting = null; continue }
            val v = found.lastOrNull()?.let { value(it.value) }
            // Vorne steht oft die Menge, 1,000 sieht dann aus wie tausend
            val first = if (found.size > 1 && found[0].range.first == 0) found[1] else found.firstOrNull()
            val own = name(if (first == null) l else l.substring(if (first === found[0]) 0 else found[0].range.last + 1, first.range.first).let { if (first === found[0]) it else "1 $it" })
            if (v == null) { waiting = own.takeIf { real(it) && l.count(Char::isLetter) >= 3 }; continue }
            val (count, each, weight) = figures(l, found, v)
            when {
                off -> if (items.isNotEmpty()) items += ReadItem(own.ifEmpty { "Descuento" }, -kotlin.math.abs(v))
                real(own) -> { items += ReadItem(own, v, count, each, weight); alone = null }
                // Name in der Zeile darüber, hier nur Menge und Preis
                waiting != null -> { items += ReadItem(waiting, v, count, each, weight); alone = null }
                // Menge und Einzelpreis in der Zeile darunter
                count != null && each != null && items.isNotEmpty() && near(count, each, items.last().amount) -> items[items.lastIndex] = items.last().copy(count = count, each = each, weight = weight)
                items.isNotEmpty() && found.size == 1 && l.count(Char::isLetter) < 3 -> { alone = v; if (v == items.sumOf { it.amount }) { total = v; over = true } }
            }
            waiting = null
        }
        if (total == null && alone != null && alone >= items.maxOf { it.amount }) total = alone
        val qrTotal = qr?.total?.setScale(places, RoundingMode.HALF_UP)?.movePointRight(places)?.toLong()
        val day = qr?.day ?: lines.firstNotNullOfOrNull { l -> if (norm(l).contains("vigencia") || norm(l).contains("timbrado") || norm(l).contains("valido")) null else date(l) }
        val ruc = qr?.ruc ?: Regex("RUC\\D{0,4}(\\d{6,8})\\s?-\\s?\\d", RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1)
        return Receipt(shop(lines), day, items, qrTotal ?: total, ruc)
    }

    /** Guaraní-Preise gehen in Fünfzigern. Eine 32.009 war fast sicher eine 32.000. */
    private fun round(x: Long) = if (places > 0) x else Math.floorDiv(x + 25, 50L) * 50

    /**
     * Macht aus mehreren Durchgängen einen Bon. Jede Zahl, die irgendwo gelesen wurde, ist ein Vorschlag, dazu Menge mal Einzelpreis.
     * Genommen wird die Auswahl, die zusammen den Endpreis ergibt. Geht nichts auf, gilt die Mehrheit, und die App sagt, dass etwas nicht stimmt.
     */
    fun settle(reads: List<Receipt>, sure: Boolean = false): Receipt {
        val some = reads.filter { it.items.isNotEmpty() }
        // Bei Gleichstand gewinnt der Name ohne fremde Zeichen und Bruchstücke
        fun clean(l: List<String>) = l.groupingBy { it }.eachCount().maxByOrNull { (k, v) -> v * 10 - k.split(' ').count { w -> w.length < 3 && !w.any(Char::isDigit) } * 4 - k.count { !it.isLetterOrDigit() && it !in " .%/" } * 3 }?.key
        fun <T : Any> most(l: List<T>): T? = l.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
        val shop = clean(reads.map { it.shop }.filter { it != "Receipt" }) ?: "Receipt"; val day = most(reads.mapNotNull { it.day }); val ruc = most(reads.mapNotNull { it.ruc })
        val totals = HashMap<Long, Double>(); for (t in reads.mapNotNull { it.total }) { totals.merge(t, 1.0, Double::plus); if (!sure && round(t) != t) totals.merge(round(t), 0.8, Double::plus) }
        val told = totals.maxByOrNull { it.value }?.key
        if (some.isEmpty()) return Receipt(shop, day, emptyList(), told, ruc)
        // Nicht jeder Durchgang findet gleich viele Posten. Es zählt die Anzahl, die am besten zusammenpasst.
        val group = some.groupBy { it.items.size }.maxByOrNull { (k, l) -> l.sumOf { r -> 1.0 + (if (r.fits) 3 else 0) + r.items.count { it.adds }.toDouble() / k } + k * 0.01 }!!.value
        val n = group[0].items.size
        val options = List(n) { i ->
            val l = group.map { it.items[i] }; val m = HashMap<Long, Double>()
            fun add(x: Long, w: Double) { m.merge(x, w, Double::plus) }
            for (x in l) { add(x.amount, if (x.adds) 1.5 else 1.0); if (round(x.amount) != x.amount) add(round(x.amount), 0.8) }
            val counts = l.mapNotNull { it.count }.filter { it.stripTrailingZeros().scale() <= 0 }; val prices = l.mapNotNull { it.each }.flatMap { listOf(it, round(it)) }
            for (c in counts.distinct()) for (p in prices.distinct()) if (l[0].amount > 0 && p > 0) add(c.toLong() * p, 0.25 * counts.count { it == c } * prices.count { it == p } / l.size)
            m
        }
        // Alle Summen, die sich aus den Vorschlägen bilden lassen, die wahrscheinlichsten zuerst
        class Way(val score: Double, val pick: Long, val before: Way?)
        var ways = hashMapOf(0L to Way(0.0, 0, null))
        for (o in options) {
            val next = HashMap<Long, Way>()
            for ((sum, w) in ways) for ((x, v) in o) { val s = w.score + v; val old = next[sum + x]; if (old == null || old.score < s) next[sum + x] = Way(s, x, w) }
            ways = if (next.size <= 2500) next else next.entries.sortedByDescending { it.value.score }.take(2500).associateTo(HashMap()) { it.key to it.value }
        }
        val hit = totals.filter { it.key in ways }.maxByOrNull { (t, v) -> v * 2 + ways.getValue(t).score / n }
        val amounts = if (hit != null) { var w: Way? = ways.getValue(hit.key); val l = ArrayList<Long>(); while (w?.before != null) { l += w.pick; w = w.before }; l.reversed() } else options.map { o -> o.maxByOrNull { it.value }!!.key }
        val items = amounts.mapIndexed { i, a ->
            val l = group.map { it.items[i] }
            val counts = l.mapNotNull { it.count }; val prices = l.mapNotNull { it.each }.flatMap { listOf(it, round(it)) }
            val exact = counts.distinct().flatMap { c -> prices.distinct().map { c to it } }.filter { (c, p) -> near(c, p, a) }.maxByOrNull { (c, p) -> counts.count { it == c } * 2 + prices.count { it == p } + (if (round(p) == p) 2 else 0) }
            // Die Menge fehlt oder wurde falsch gelesen, der Einzelpreis passt aber genau so oft hinein
            val made = exact ?: prices.filter { it in 1 until a && a % it == 0L && a / it in 2..9 && !a.toString().endsWith(it.toString()) }.let { most(it) }?.let { BigDecimal(a / it) to it }
            val weight = made != null && l.any { it.weight } && (made.first.stripTrailingZeros().scale() > 0 || l.any { it.weight && it.count == made.first })
            val lead = made?.first?.takeIf { it.stripTrailingZeros().scale() <= 0 }?.toLong()?.toString()
            // "21 Kilo" heißt zwei mal "1 Kilo"
            fun kilo(x: String) = SMEARED.matchEntire(x)?.let { m -> val d = m.groupValues[1].map { c -> when (c) { 'Z', 'z', '¿' -> '2'; 'i', 'l', '|' -> '1'; else -> c } }.joinToString(""); d.takeLast(1) + " Kilo" } ?: x
            val raw = clean(l.map { x -> if (lead != null && Regex("$lead\\d{1,2} \\p{L}+").matches(x.raw) && norm(x.raw).substringAfter(' ') in MEASURES) x.raw.drop(lead.length) else kilo(x.raw) })!!
            ReadItem(raw, a, made?.first, made?.second, weight, hit == null && (options[i].count { it.value >= 0.8 } > 1 || l.any { it.count != null && it.each != null } && made == null))
        }
        return Receipt(shop, day, items, hit?.key ?: told, ruc)
    }

    private fun date(l: String): LocalDate? = DATE.find(l)?.let { m -> val (d, mo, y) = m.destructured; runCatching { LocalDate.of(y.toInt().let { if (it < 100) 2000 + it else it }, mo.toInt(), d.toInt()) }.getOrNull() }

    private fun shop(lines: List<String>): String {
        val head = lines.take(8).filter { l -> real(l) && l.count(Char::isLetter) > l.count(Char::isDigit) * 2 && amounts(l).isEmpty() && !STOP.containsMatchIn(norm(l) + " ") }
        val s = (head.firstOrNull { COMPANY.containsMatchIn(norm(it)) } ?: head.firstOrNull { l -> norm(l).split(' ').any { w -> w.length >= 4 && w.toSet().size > 2 } } ?: head.firstOrNull() ?: "Receipt").trim { !it.isLetterOrDigit() && it != '.' }
        // Einzelne Zeichen am Rand sind Flecken
        return title(s.split(Regex("\\s+")).let { w -> w.dropLastWhile { it.length == 1 && w.size > 1 }.dropWhile { it.length == 1 } }.joinToString(" ")).take(40)
    }
}

/** COCA COLA 2L wird Coca Cola 2L. */
fun title(s: String): String = s.split(' ').joinToString(" ") { w -> if (w.any(Char::isDigit) || w.contains('.') || w.length < 3 || w != w.uppercase()) w else w[0] + w.drop(1).lowercase() }

/** Wörter auf Spanisch, Deutsch und Englisch: Kategorie | Anzeigename | Stichworte. */
internal val DICTIONARY: List<Triple<String, String, List<String>>> = """
food/vegetables|Cucumber|pepino,gurke,cucumber
food/vegetables|Tomatoes|tomate,tomaten,tomato
food/vegetables|Potatoes|papa,papas,kartoffel,kartoffeln,potato
food/vegetables|Onions|cebolla,cebollita,zwiebel,zwiebeln,onion
food/vegetables|Garlic|ajo,knoblauch,garlic
food/vegetables|Bell pepper|locote,paprika,morron
food/vegetables|Carrots|zanahoria,karotte,karotten,mohren,carrot
food/vegetables|Lettuce|lechuga,salat,lettuce
food/vegetables|Cassava|mandioca,maniok
food/vegetables|Vegetables|repollo,zapallo,calabaza,brocoli,acelga,espinaca,verdura,verduras,choclo,remolacha,berenjena,gemuse,kohl,vegetable
food/fruit|Bananas|banana,bananen,platano
food/fruit|Apples|manzana,apfel,apple
food/fruit|Oranges|naranja,orange,mandarina,mandarine,pomelo
food/fruit|Lemons|limon,zitrone,lemon
food/fruit|Fruit|fruta,frutas,frutilla,pera,uva,sandia,melon,anana,pina,mango,aguacate,palta,durazno,kiwi,obst,fruit
food/meat|Chicken|pollo,pechuga,muslo,hahnchen,huhn,chicken
food/meat|Ground meat|carne molida,molida,hackfleisch
food/meat|Sausages|chorizo,salchicha,butifarra,panchos,wurst,wurstchen,sausage
food/meat|Cold cuts|jamon,mortadela,salame,salami,fiambre,panceta,schinken,speck,ham
food/meat|Fish|pescado,atun,tilapia,surubi,sardina,fisch,thunfisch,fish,tuna
food/meat|Meat|carne,costilla,vacio,lomo,lomito,cerdo,bife,asado,milanesa,puchero,carnaza,tapa cuadril,cuadril,fleisch,rindfleisch,schweinefleisch,steak,meat
food/bread|Bread|pan,galleta,coquito,pancito,brot,brotchen,toast,bread
food/bread|Chipa|chipa,chipas
food/dairy|Milk|leche,milch,milk
food/dairy|Cheese|queso,muzzarella,mozzarella,kase,cheese
food/dairy|Eggs|huevo,huevos,ei,eier,egg,eggs
food/dairy|Yogurt|yogur,yogurt,joghurt
food/dairy|Butter|manteca,margarina,mantequilla,butter
food/dairy|Cream|crema de leche,sahne
food/basics|Rice|arroz,reis,rice
food/basics|Pasta|fideo,fideos,spaghetti,espagueti,tallarin,nudeln,pasta,noquis
food/basics|Flour|harina,mehl,flour
food/basics|Sugar|azucar,zucker,sugar
food/basics|Oil|aceite,ol,sonnenblumenol
food/basics|Salt and spices|sal,sal fina,sal gruesa,salz,pfeffer,pimienta,oregano,comino,condimento,caldo,gewurz
food/basics|Beans|poroto,lenteja,arveja,garbanzo,bohnen,linsen,beans
food/basics|Sauces|mayonesa,ketchup,mostaza,salsa,extracto de tomate,pure de tomate,senf,vinagre,essig
food/basics|Cereal|avena,cereal,granola,haferflocken,musli
food/basics|Jam and honey|mermelada,dulce de leche,miel,honig,marmelade
food/drinks|Coffee|cafe,nescafe,kaffee,coffee
food/drinks|Mate and tea|yerba,yerba mate,terere,te,tee,cocido,kurupi,pajarito,campesino
food/drinks|Water|agua,agua mineral,wasser,mineralwasser
food/drinks|Juice|jugo,watts,frugos,saft,juice,ades
food/drinks|Beer|cerveza,brahma,pilsen,skol,heineken,budweiser,bier,beer
food/drinks|Wine and spirits|vino,cana,whisky,ron,vodka,fernet,wein
food/snacks|Coca Cola|coca cola,coca,cola
food/snacks|Soft drink|gaseosa,pepsi,sprite,fanta,guarana,pulp,refresco,limo,limonade,soda,energizante,monster,red bull
food/snacks|Chips|papas fritas,chips,doritos,cheetos,pringles,lays,mani,nachitos,palitos
food/snacks|Chocolate|chocolate,schokolade,bombon,alfajor,kinder,snickers
food/snacks|Cookies|galletita,galletitas,oreo,kekse,keks,cookies
food/snacks|Sweets|caramelo,chicle,gomita,mentos,halls,sussigkeiten,bonbon
food/snacks|Ice cream|helado,helados,eis,ice cream
hygiene/paper|Toilet paper|papel higienico,papel hig,pap hig,p higienico,higienico,toilettenpapier,klopapier,toilet paper
hygiene/wash|Shampoo|shampoo,champu,acondicionador,shampo
hygiene/wash|Soap|jabon de tocador,jabon tocador,jabon liquido manos,gel de ducha,seife,duschgel,soap,dove
hygiene/wash|Deodorant|desodorante,deodorant,deo,rexona,axe
hygiene/teeth|Toothpaste|pasta dental,crema dental,dentifrico,colgate,zahnpasta,toothpaste
hygiene/teeth|Toothbrush|cepillo dental,cepillo de dientes,zahnburste,hilo dental,enjuague bucal
hygiene/cotton|Cotton swabs|hisopo,hisopos,cotonete,cotonetes,wattestabchen,algodon,watte
hygiene|Shaving|afeitar,gillette,prestobarba,rasierer,rasierklingen
hygiene|Hygiene|toalla femenina,toallitas,panal,panuelo,taschentucher
household/cleaning|Detergent|detergente,lavavajilla,spulmittel
household/cleaning|Laundry soap|jabon en polvo,jabon polvo,jabon coco,jabon de lavar,jabon,omo,ariel,suavizante,waschmittel
household/cleaning|Bleach|lavandina,cloro,ayudin
household/cleaning|Cleaning|limpiador,desinfectante,desodorante de ambiente,desodorante ambiente,esponja,trapo,escoba,rejilla,lysoform,insecticida,raid,putzmittel,reiniger,schwamm
household/cleaning|Trash bags|bolsa de basura,bolsa basura,bolsas p basura,mullsacke,mullbeutel
household/kitchen|Paper towels|papel toalla,rollo de cocina,servilleta,servilletas,kuchenrolle
household/kitchen|Kitchen things|papel aluminio,film,fosforo,encendedor,vela,pilas,pila,foco,bolsa,carbon,holzkohle
transport/fuel|Diesel|diesel,gasoil
transport/fuel|Gasoline|nafta,benzin,gasolina,sprit,tanken,combustible,alconafta
transport/toll|Toll|peaje,maut,mautgebuhr,toll
transport/repair|Repair|gomeria,cubierta,aceite motor,aceite de motor,repuesto,taller,reifen,olwechsel
transport/bus|Bus and taxi|bus,colectivo,pasaje,uber,bolt,taxi,muv
out/restaurant|Lunch|almuerzo,mittagessen,lunch
out/restaurant|Dinner|cena,abendessen
out/restaurant|Restaurant|restaurante,restaurant,pizza,pizzeria,hamburguesa,burger,lomitos,empanada,empanadas,comida,doner,buffet
out/coffee|Coffee and bakery|cafeteria,panaderia,confiteria,torta,kuchen,backerei,medialuna
home/rent|Rent|alquiler,miete,rent
home/power|Electricity|ande,energia electrica,strom,stromrechnung,luz
home/water|Water bill|essap,junta de saneamiento,wasserrechnung
home/trash|Trash|recoleccion,mullabfuhr,mull,basura
home/internet|Internet|internet,starlink,wifi
home/phone|Phone|tigo,personal,claro,saldo,recarga,minicarga,handy,guthaben
home/gas|Gas|garrafa,gas,gasflasche
health/pharmacy|Medicine|farmacia,ibuprofeno,paracetamol,aspirina,medicamento,medikament,apotheke,pastilla,curita
health/doctor|Doctor|medico,consulta,odontologo,arzt,zahnarzt,dentista
work/tools|Tools|herramienta,destornillador,tornillo,cable,cinta aisladora,disco de corte,electrodo,broca,pinza,werkzeug,schrauben,ferreteria
work/study|Study|cuaderno,boligrafo,lapiz,fotocopia,libro,cuota,matricula,heft,buch,schule
fun/sport|Sport|gym,gimnasio,fitness,cancha
fun/subs|Subscription|netflix,spotify,youtube premium,abo
fun/going|Going out|cine,entrada,kino,fiesta,party
clothes|Clothes|remera,pantalon,zapato,zapatilla,media,medias,campera,camisa,hose,schuhe,shirt,socken,jacke
""".trim().lines().map { l -> l.split('|').let { Triple(it[0], it[1], it[2].split(',')) } }

class Guess(val category: String?, val name: String)

/** Rät die Kategorie. Was der Nutzer einmal geändert hat, geht immer vor. */
fun Data.guess(raw: String): Guess {
    val key = norm(raw).split(' ').filter { w -> !(w.any(Char::isDigit)) }.joinToString(" ").ifEmpty { norm(raw) }
    val own = learned[key]
    val word = lookup(key)
    val cat = (own ?: word?.first)?.takeIf { category(it) != null }
    return Guess(cat ?: own?.takeIf { category(it) != null } ?: word?.first?.substringBefore('/')?.takeIf { category(it) != null }, names[key] ?: word?.second ?: title(raw))
}
private val SHOPS = listOf(
    "grido|helad|freddo|cremolatti|amandau" to "food/snacks", "farmacia|farma|botica" to "health/pharmacy", "ferreter" to "work/tools", "panader|confiter|cafeter" to "out/coffee", "restauran|pizzer|hamburgues|burger|parrilla|lomiter|comedor|copetin" to "out/restaurant",
    "carnicer" to "food/meat", "verduler|fruter" to "food/vegetables", "librer" to "work/study", "gomer|lubricent|repuesto" to "transport/repair",
).map { Regex("\\b(${it.first})") to it.second }
/** Was man in diesem Laden meistens kauft, für Posten, deren Name nichts verrät. Eigene frühere Einkäufe dort zählen zuerst. */
fun Data.usual(shop: String): String? {
    val key = norm(shop); if (key.isEmpty() || shop == "Receipt") return null
    val before = live.filter { norm(it.title) == key }.flatMap { e -> e.parts.mapNotNull { it.category } }.groupingBy { it }.eachCount()
    before.maxByOrNull { it.value }?.let { if (it.value >= 2 && it.value * 10 >= before.values.sum() * 7) return it.key }
    return SHOPS.firstOrNull { it.first.containsMatchIn(key) }?.second?.takeIf { category(it) != null }
}
/** "2 × 44.500" oder "0,535 kg × 100.000 per kg". Bei einem Stück steht nichts da. */
fun ReadItem.detail(comma: Boolean, show: (Long) -> String): String {
    if (!adds || count!!.compareTo(BigDecimal.ONE) == 0 && !weight) return ""
    val n = count.stripTrailingZeros().toPlainString().replace('.', if (comma) ',' else '.')
    return if (weight) "$n kg × ${show(each!!)} per kg" else "$n × ${show(each!!)}"
}
/** Merkt sich die Auswahl für dieses Wort. */
fun Data.learn(raw: String, category: String?, name: String? = null): Data {
    val key = norm(raw).split(' ').filter { w -> !(w.any(Char::isDigit)) }.joinToString(" ").ifEmpty { norm(raw) }
    if (key.isEmpty()) return this
    val now = guess(raw)
    val l = if (category != null && category != now.category) learned + (key to category) else learned
    val n = if (name != null && name.isNotBlank() && name != now.name) names + (key to name) else names
    return copy(learned = if (l.size > 3000) l.entries.drop(500).associate { it.key to it.value } else l, names = if (n.size > 3000) n.entries.drop(500).associate { it.key to it.value } else n)
}

private fun lookup(key: String): Pair<String, String>? {
    val w = key.split(' ').filter { it.isNotEmpty() }
    var best: Pair<String, String>? = null; var score = 0
    for ((cat, name, list) in DICTIONARY) for (k in list) {
        val kw = k.split(' ')
        for (i in w.indices) {
            if (i + kw.size > w.size) break
            // Bons kürzen ab: "PAP HIGIEN" ist "papel higienico". Kurze Wörter müssen genau stimmen.
            val ok = kw.indices.all { j -> val a = w[i + j]; val b = kw[j]; a == b || (kw.size > 1 && a.length >= 3 && b.startsWith(a)) || (kw.size == 1 && a.length >= 5 && b.length > a.length && b.startsWith(a)) || (b.length >= 4 && (a == b + "s" || a == b + "es")) }
            // Längere Treffer gewinnen, bei Gleichstand das vordere Wort: "Pan de queso" ist Brot
            val s = if (!ok) 0 else (0 until kw.size).fold(0) { t, j -> t + if (w[i + j] == kw[j]) 12 else 9 } + minOf(k.length, 9) - i * 4
            if (s > score) { score = s; best = cat to name }
        }
    }
    return best
}
