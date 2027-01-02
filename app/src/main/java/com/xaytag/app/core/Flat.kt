package com.xaytag.app.core

import java.time.LocalDate
import java.time.YearMonth

/** Eine Zeile der Abrechnung. [amount] ist, was die Person dafür schuldet, bei Gutschriften negativ. */
data class ListLine(val day: LocalDate, val name: String, val total: Long?, val people: Int?, val amount: Long, val payment: Boolean = false)
data class Statement(val person: Person, val month: YearMonth, val before: Long, val lines: List<ListLine>) { val sum get() = before + lines.sumOf { it.amount } }

private fun Data.lines(person: String): List<ListLine> = live.sortedWith(compareBy({ it.day }, { it.made })).flatMap { e ->
    when {
        e.kind == Kind.SETTLE && e.payer == person -> listOf(ListLine(e.day, "", null, null, -e.total, true))
        e.kind != Kind.EXPENSE || e.payer != ME && e.payer != person -> emptyList()
        else -> e.parts.mapNotNull { p ->
            val sh = p.split?.shares(p.amount) ?: return@mapNotNull null
            val a = if (e.payer == ME) sh[person] ?: 0 else -(sh[ME] ?: 0)
            // Feste Beträge ohne Gesamtsumme zeigen, die Rechnung dahinter wäre sonst verwirrend
            val equal = p.split.amounts.isEmpty()
            if (a == 0L) null else ListLine(e.day, p.name.ifBlank { e.title }, if (equal) p.amount else null, if (equal) p.split.people.size else null, a)
        }
    }
}

/** Was die Person dir gerade schuldet. Negativ: du schuldest ihr. */
fun Data.owes(person: String): Long = lines(person).sumOf { it.amount }
/** Abrechnung eines Kalendermonats. Was vorher offen blieb, steht als eigene Zeile oben. */
fun Data.statement(person: Person, month: YearMonth): Statement {
    val all = lines(person.id)
    return Statement(person, month, all.filter { it.day < month.atDay(1) }.sumOf { it.amount }, all.filter { YearMonth.from(it.day) == month })
}

private class Words(val months: List<String>, val before: String, val payment: String, val paidBack: String, val from: String, val total: String, val zero: String, val back: String, val title: String)
private val WORDS = mapOf(
    "de" to Words("Januar,Februar,März,April,Mai,Juni,Juli,August,September,Oktober,November,Dezember".split(','), "Noch offen von vorher", "Schon bezahlt", "Zurückgezahlt", "bezahlt von", "Zu zahlen", "Alles bezahlt", "Du bekommst zurück", "WG"),
    "es" to Words("enero,febrero,marzo,abril,mayo,junio,julio,agosto,septiembre,octubre,noviembre,diciembre".split(','), "Pendiente de antes", "Ya pagado", "Devuelto", "pagado por", "A pagar", "Todo pagado", "A tu favor", "Casa"),
    "en" to Words("January,February,March,April,May,June,July,August,September,October,November,December".split(','), "Still open from before", "Already paid", "Paid back", "paid by", "To pay", "All paid", "You get back", "Flat"),
)
/** Die Namen, die die App selbst vergibt, auch in der Sprache der Mitbewohner. */
private val NAMES = """
Toll|Maut|Peaje
Cucumber|Gurke|Pepino
Tomatoes|Tomaten|Tomates
Potatoes|Kartoffeln|Papas
Onions|Zwiebeln|Cebollas
Garlic|Knoblauch|Ajo
Bell pepper|Paprika|Locote
Carrots|Karotten|Zanahorias
Lettuce|Salat|Lechuga
Cassava|Maniok|Mandioca
Vegetables|Gemüse|Verduras
Bananas|Bananen|Bananas
Apples|Äpfel|Manzanas
Oranges|Orangen|Naranjas
Lemons|Zitronen|Limones
Fruit|Obst|Frutas
Chicken|Hähnchen|Pollo
Ground meat|Hackfleisch|Carne molida
Sausages|Würstchen|Chorizos
Cold cuts|Aufschnitt|Fiambres
Fish|Fisch|Pescado
Meat|Fleisch|Carne
Bread|Brot|Pan
Milk|Milch|Leche
Cheese|Käse|Queso
Eggs|Eier|Huevos
Yogurt|Joghurt|Yogur
Butter|Butter|Manteca
Cream|Sahne|Crema de leche
Rice|Reis|Arroz
Pasta|Nudeln|Fideos
Flour|Mehl|Harina
Sugar|Zucker|Azúcar
Oil|Öl|Aceite
Salt and spices|Salz und Gewürze|Sal y condimentos
Beans|Bohnen|Porotos
Sauces|Soßen|Salsas
Cereal|Müsli|Cereales
Jam and honey|Marmelade und Honig|Mermelada y miel
Coffee|Kaffee|Café
Mate and tea|Mate und Tee|Yerba y té
Water|Wasser|Agua
Juice|Saft|Jugo
Beer|Bier|Cerveza
Wine and spirits|Wein und Schnaps|Vino y licores
Soft drink|Limonade|Gaseosa
Chocolate|Schokolade|Chocolate
Cookies|Kekse|Galletitas
Sweets|Süßigkeiten|Dulces
Ice cream|Eis|Helado
Toilet paper|Toilettenpapier|Papel higiénico
Soap|Seife|Jabón
Deodorant|Deo|Desodorante
Toothpaste|Zahnpasta|Pasta dental
Toothbrush|Zahnbürste|Cepillo dental
Cotton swabs|Wattestäbchen|Hisopos
Shaving|Rasur|Afeitado
Detergent|Spülmittel|Detergente
Laundry soap|Waschmittel|Jabón en polvo
Bleach|Chlorreiniger|Lavandina
Cleaning|Putzmittel|Limpieza
Trash bags|Müllbeutel|Bolsas de basura
Paper towels|Küchenrolle|Papel toalla
Kitchen things|Küchensachen|Cosas de cocina
Gasoline|Benzin|Nafta
Repair|Reparatur|Reparación
Lunch|Mittagessen|Almuerzo
Dinner|Abendessen|Cena
Restaurant|Restaurant|Restaurante
Rent|Miete|Alquiler
Electricity|Strom|Luz
Water bill|Wasserrechnung|Agua
Trash|Müll|Basura
Phone|Telefon|Teléfono
Gas|Gas|Gas
Medicine|Medizin|Medicamentos
Tools|Werkzeug|Herramientas
Other items|Sonstiges|Otros
Discount|Rabatt|Descuento
Security deposit|Kaution|Garantía
Deposit|Kaution|Garantía
Advance payment|Anzahlung|Seña
Groceries|Einkauf|Compras
Supermarket|Supermarkt|Supermercado
Furniture|Möbel|Muebles
Fridge|Kühlschrank|Heladera
Washing machine|Waschmaschine|Lavarropas
Air conditioner|Klimaanlage|Aire acondicionado
Cleaning lady|Putzhilfe|Limpiadora
Gardener|Gärtner|Jardinero
Garden|Garten|Jardín
Insurance|Versicherung|Seguro
Firewood|Brennholz|Leña
Charcoal|Holzkohle|Carbón
Barbecue|Grillen|Asado
Pharmacy|Apotheke|Farmacia
Taxes|Steuern|Impuestos
Parking|Parken|Estacionamiento
Cable TV|Kabelfernsehen|TV cable
Internet|Internet|Internet
""".trim().lines().map { it.split('|') }.associate { it[0] to (it[1] to it[2]) }
/** Derselbe Name in allen drei Sprachen, gefunden über jede davon und egal wie groß geschrieben. */
private val WORDBOOK: Map<String, Triple<String, String, String>> = HashMap<String, Triple<String, String, String>>().apply {
    val rows = NAMES.map { (en, x) -> Triple(en, x.first, x.second) }
    for (part in listOf<(Triple<String, String, String>) -> String>({ it.first }, { it.second }, { it.third })) rows.forEach { r -> putIfAbsent(norm(part(r)), r) }
}
fun translate(name: String, language: String): String = WORDBOOK[norm(name)]?.let { r ->
    val word = when (language) { "de" -> r.second; "es" -> r.third; else -> r.first }
    if (norm(word) == norm(name)) name else word
} ?: name
val LIST_LANGUAGES = listOf("de" to "German", "es" to "Spanish", "en" to "English")

/** Abrechnung in Zeilen aus Text, Rechenweg und Betrag, für Nachricht und PDF. */
class Sheet(val title: String, val rows: List<Triple<String, String, String>>, val totalName: String, val total: String)
fun Statement.sheet(language: String, money: (Long) -> String): Sheet {
    val w = WORDS[language] ?: WORDS.getValue("en")
    val rows = ArrayList<Triple<String, String, String>>()
    if (before != 0L) rows += Triple(w.before, "", money(before))
    lines.forEach { l ->
        val day = "%d.%d.".format(l.day.dayOfMonth, l.day.monthValue)
        rows += when {
            l.payment -> Triple("${if (l.amount < 0) w.payment else w.paidBack} ($day)", "", money(l.amount))
            l.amount < 0 && l.total != null && l.total > 0 -> Triple(translate(l.name, language), "${w.from} ${person.name}, ${money(l.total)} ÷ ${l.people}", money(l.amount))
            else -> Triple(translate(l.name, language), if (l.total != null) "${money(l.total)} ÷ ${l.people}" else "", money(l.amount))
        }
    }
    val s = sum
    return Sheet("${w.title} · ${w.months[month.monthValue - 1]} ${month.year} · ${person.name}", rows, if (s > 0) w.total else if (s < 0) w.back else w.zero, money(kotlin.math.abs(s)))
}
/** Als Nachricht. Ohne Spalten, denn die Schrift in WhatsApp ist nicht gleich breit. */
fun Sheet.text(currency: String) = buildString {
    append("*$title*\n\n")
    rows.forEach { (n, how, a) -> append("• $n: $a"); if (how.isNotEmpty()) append(" ($how)"); append('\n') }
    append("\n*$totalName: $total $currency*")
}
