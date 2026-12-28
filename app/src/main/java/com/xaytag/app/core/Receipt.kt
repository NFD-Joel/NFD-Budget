package com.xaytag.app.core

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.util.Locale

/** Was der QR-Code einer elektronischen Factura verrät. */
data class Qr(val total: BigDecimal, val day: LocalDate?, val items: Int?, val ruc: String?)
data class ReadItem(val raw: String, val amount: Long)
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
private val STOP = Regex("^(sub ?total|total|iva|liquidacion|gravad|exent|efectivo|vuelto|su vuelto|tarjeta|cambio|pago|importe|redondeo|donacion|ruc|timbrado|factura|ticket|caja|cajer|vendedor|fecha|hora|cliente|nombre|razon|tel|telefono|direccion|avda|av |suc|sucursal|condicion|contado|credito|vigencia|valido|inicio|fin |cdc|consulte|gracias|nro|no |n o |cant |cantidad|codigo|cod |descrip|articulo|articulos|items|moneda|documento|original|duplicado|debito|puntos|recibido|entregado|gs |www|http|este |si su |5 |10 |ci )")
private val DATE = Regex("(?<!\\d)(\\d{1,2})\\s?[/.-]\\s?(\\d{1,2})\\s?[/.-]\\s?(20\\d{2}|\\d{2})(?!\\d)")
private val COMPANY = Regex("\\b(s ?a ?e ?c ?a|s ?a|s ?r ?l|e ?a ?s|ltda|super|supermercado|autoservice|autoservicio|despensa|farmacia|estacion|servicentro|cooperativa|ferreteria|panaderia|carniceria|market|shopping|minimercado)\\b")

/** Häufige Lesefehler in Zahlen: O statt 0, l statt 1, Leerzeichen um den Punkt. */
private fun fix(s: String) = s
    .replace(Regex("(?<=[\\d.,])[Oo](?=[\\dOo.,\\s]|$)"), "0").replace(Regex("(?<=[\\d.,])[Oo](?=[\\d.,\\s]|$)"), "0")
    .replace(Regex("(?<=\\d[.,]?)[lI|](?=\\d)"), "1").replace(Regex("(?<![\\p{L}\\d])(\\d{1,3})\\s*([.,])\\s*(?=\\d{3}(?!\\d))"), "$1$2").replace(Regex("(?<=\\d)[.,]{2,}(?=\\d{3})"), ".")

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
        while (words.isNotEmpty() && (Regex("[\\d.,*#|:;_=\"'~\\-–—/\\\\()\\[\\]{}%$]+[xX*]?").matches(words[0]) || words[0].length < 2 && !words[0][0].isDigit())) words.removeAt(0)
        while (words.isNotEmpty() && words.last().let { w -> !w.any(Char::isLetterOrDigit) || Regex("\\d+([.,]\\d+)?").matches(w) && words.size > 1 || words.size > 1 && (norm(w) in UNITS || w.length == 1) }) words.removeAt(words.size - 1)
        return words.joinToString(" ").trim(' ', '.', ',', '-', ':', '*', '|', '_', '=', '~')
    }
    private fun real(name: String) = Regex("[\\p{L}]{3,}").containsMatchIn(name)

    fun read(text: String, qr: Qr? = null): Receipt {
        val lines = text.lines().map { fix(it.trim()) }.filter { it.isNotEmpty() }
        var total: Long? = null
        val items = ArrayList<ReadItem>()
        var waiting: String? = null
        var over = false
        for (whole in lines) {
            // Ein Datum ist nie ein Preis
            val dated = DATE.containsMatchIn(whole)
            val l = DATE.replace(whole, " ")
            val n = norm(l)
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
            val own = name(if (first == null) l else l.substring(if (first === found[0]) 0 else found[0].range.last + 1, first.range.first))
            if (v == null) { waiting = own.takeIf { real(it) && l.count(Char::isLetter) >= 3 }; continue }
            when {
                off -> if (items.isNotEmpty()) items += ReadItem(own.ifEmpty { "Descuento" }, -kotlin.math.abs(v))
                real(own) -> items += ReadItem(own, v)
                // Name in der Zeile darüber, hier nur Menge und Preis
                waiting != null -> items += ReadItem(waiting, v)
            }
            waiting = null
        }
        val qrTotal = qr?.total?.setScale(places, RoundingMode.HALF_UP)?.movePointRight(places)?.toLong()
        val day = qr?.day ?: lines.firstNotNullOfOrNull { l -> if (norm(l).contains("vigencia") || norm(l).contains("timbrado") || norm(l).contains("valido")) null else date(l) }
        val ruc = qr?.ruc ?: Regex("RUC\\D{0,4}(\\d{6,8})\\s?-\\s?\\d", RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1)
        return Receipt(shop(lines), day, mend(items, qrTotal ?: total), qrTotal ?: total, ruc)
    }

    /** Guaraní-Preise enden auf 0. Steht am Ende eine 6 oder 8 und stimmt die Summe erst mit 0, war es ein Lesefehler. */
    private fun mend(items: List<ReadItem>, total: Long?): List<ReadItem> {
        if (places > 0 || total == null || items.sumOf { it.amount } == total) return items
        val better = items.map { if (it.amount % 10 in listOf(3L, 6L, 8L, 9L)) it.copy(amount = it.amount - it.amount % 10) else it }
        return if (better.sumOf { it.amount } == total) better else items
    }

    private fun date(l: String): LocalDate? = DATE.find(l)?.let { m -> val (d, mo, y) = m.destructured; runCatching { LocalDate.of(y.toInt().let { if (it < 100) 2000 + it else it }, mo.toInt(), d.toInt()) }.getOrNull() }

    private fun shop(lines: List<String>): String {
        val head = lines.take(8).filter { l -> real(l) && l.count(Char::isLetter) > l.count(Char::isDigit) * 2 && amounts(l).isEmpty() && !STOP.containsMatchIn(norm(l) + " ") }
        val s = (head.firstOrNull { COMPANY.containsMatchIn(norm(it)) } ?: head.firstOrNull() ?: "Receipt").trim { !it.isLetterOrDigit() && it != '.' }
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
