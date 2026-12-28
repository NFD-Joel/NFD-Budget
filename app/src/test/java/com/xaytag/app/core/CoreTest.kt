package com.xaytag.app.core

import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.*
import org.junit.Test

class CoreTest {
    private fun d(s: String) = LocalDate.parse(s)
    private val m = Money(0, true)
    private val five = Split(listOf(ME, "a", "b", "c", "e"))
    private val people = listOf(Person("a", "Ana"), Person("b", "Beto"), Person("c", "Carl"), Person("e", "Eva"))
    private var n = 0
    private fun ex(day: String, sum: Long, cat: String? = null, split: Split? = null, payer: String = ME, account: String = "cash") = Entry("e${n++}", Kind.EXPENSE, d(day), "x", listOf(Part("x", sum, cat, split)), account, payer = payer, made = n.toLong())
    private fun inc(day: String, sum: Long) = Entry("i${n++}", Kind.INCOME, d(day), "Salary", listOf(Part("Salary", sum)), "bank", salary = true)

    @Test fun sharing() {
        assertEquals(mapOf(ME to 9000L, "a" to 9000L, "b" to 9000L, "c" to 9000L, "e" to 9000L), five.shares(45000))
        assertEquals(listOf(33334L, 33333L, 33333L), Split(listOf(ME, "a", "b")).shares(100000).values.toList())
        assertEquals(100001L, Split(listOf("a", "b")).shares(100001).values.sum())
        // Rechnung 250.000, jeder andere zahlt fest 60.000: Rest 10.000
        val net = Split(five.people, mapOf("a" to 60000L, "b" to 60000L, "c" to 60000L, "e" to 60000L))
        assertEquals(10000L, Part("Internet", 250000, null, net).mine()); assertEquals(0L, Part("Internet", 250000, null, net).surplus())
        val more = net.copy(amounts = net.amounts.mapValues { 70000L })
        assertEquals(0L, Part("Internet", 250000, null, more).mine()); assertEquals(30000L, Part("Internet", 250000, null, more).surplus())
        // Alle fest: Unterschied trägst du
        assertEquals(mapOf("a" to 10L, ME to 90L), Split(listOf("a"), mapOf("a" to 10)).shares(100))
        assertEquals(0L, Part("x", 100, null, Split(listOf("a", "b"))).mine()); assertEquals(100L, Part("x", 100).mine()); assertEquals(0L, Part("x", 100).mine("a"))
        for (t in listOf(1L, 7L, 99999L, 45000L)) for (s in listOf(five, net, more, Split(listOf("a", "b", "c")))) assertEquals(t, s.shares(t).values.sum())
    }

    @Test fun salaryMonths() {
        val today = d("2026-12-28")
        val x = Data(Settings(payDay = 25), starts = listOf(d("2026-11-26"), d("2026-12-23")))
        assertEquals(Period(d("2026-12-23"), d("2027-01-24"), true), x.period(today, today)); assertEquals(28, x.period(today, today).daysLeft(today))
        assertEquals(Period(d("2026-11-26"), d("2026-12-22")), x.period(d("2026-12-01"), today))
        assertEquals(Period(d("2026-10-25"), d("2026-11-24")), x.period(d("2026-11-10"), today)); assertEquals(Period(d("2026-11-25"), d("2026-11-25")), x.period(d("2026-11-25"), today))
        // Lohn verspätet: der Monat wird länger
        val late = d("2027-01-27"); assertEquals(late, x.period(late, late).end); assertEquals(1, x.period(late, late).daysLeft(late)); assertEquals(d("2027-01-25"), x.salaryDue())
        val f = x.copy(settings = Settings(payDay = 31, bySalary = false)); assertEquals(Period(d("2027-01-31"), d("2027-02-27"), true), f.period(d("2027-02-10"), d("2027-02-10")))
        val p = x.periods(6, today); assertEquals(6, p.size); p.zipWithNext { a, b -> assertEquals(a.start.minusDays(1), b.end) }
        val g = f.periods(30, today); g.zipWithNext { a, b -> assertEquals(a.start.minusDays(1), b.end) }
        assertEquals(1, Data().periods(1, today).size)
    }

    @Test fun freeMoney() {
        val today = d("2026-12-28")
        val x = Data(
            Settings(), listOf(inc("2026-11-25", 4500000), ex("2026-12-01", 4000000), inc("2026-12-25", 4500000), Entry("x", Kind.INCOME, d("2026-12-26"), "Extra", listOf(Part("Extra", 250000)), "cash"), ex("2026-12-26", 131500, "food"), ex("2026-12-27", 120000, "transport/fuel"),
                Entry("r", Kind.EXPENSE, today, "Super", listOf(Part("Gurke", 53500, "food/vegetables"), Part("Cola", 20300, "food/snacks"), Part("Papier", 45000, "hygiene/paper", five)), "cash")),
            people = people, starts = listOf(d("2026-11-25"), d("2026-12-25")),
            fixed = listOf(Fixed("rent", "Rent", 2500000, d("2027-01-01"), split = five, account = "bank"), Fixed("ande", "Strom", null, d("2027-01-10"), split = five, last = 300000), Fixed("late", "Later", 99, d("2027-01-25"))),
            goals = listOf(Goal("g", "Server", 4000000, 500000, listOf(Deposit("m/2026-12-25", d("2026-12-25"), 500000)))),
        )
        val p = x.period(today, today); val r = x.month(p, today)
        assertEquals(500000L, r.carried); assertEquals(4750000L, r.income); assertEquals(560000L, r.fixed); assertEquals(500000L, r.saved); assertEquals(131500L + 120000 + 53500 + 20300 + 9000, r.spent)
        assertEquals(500000L + 4750000 - 560000 - 500000 - 334300, r.free); assertEquals(r.free / 28, r.perDay(today)); assertEquals(0L, x.copy(settings = Settings(carry = false)).month(p, today).carried)
        val by = x.byCategory(p); assertEquals(131500L + 53500 + 20300, x.spentIn(x.category("food")!!, by)); assertEquals(9000L, by["hygiene/paper"])
        // Buchen ändert den freien Betrag nicht
        val later = d("2027-01-02"); val b = x.book(later, 5); assertEquals(1, b.entries.size - x.entries.size); assertEquals(d("2027-02-01"), b.fixed[0].next)
        assertEquals(x.month(x.period(later, later), later).free, b.month(b.period(later, later), later).free); assertEquals(b, b.book(later, 9))
        // Bank: Lohn minus Miete. Geteiltes zählt voll, bis die anderen zahlen
        assertEquals(9000000L - 2500000, b.balance(x.accounts[1], later)); assertEquals(listOf("ande"), b.waiting(d("2027-01-10")).map { it.id })
        val e = b.enter("ande", 340000, 7); assertEquals(d("2027-02-10"), e.fixed[1].next); assertEquals(68000L, e.entries.last().mine()); assertEquals(340000L, e.fixed[1].last)
        // Neuer Lohn: Sparrate kommt einmal dazu
        val next = b.copy(starts = b.starts + d("2027-01-26")).book(d("2027-01-26"), 9); assertEquals(1000000L, next.saved(next.goals[0])); assertEquals(next, next.book(d("2027-01-26"), 10))
    }

    @Test fun installments() {
        var x = Data(fixed = listOf(Fixed("t", "Tools", 100000, d("2026-01-31"), left = 3, count = 10)))
        x = x.book(d("2026-12-31"), 1); assertEquals(listOf("2026-01-31", "2026-02-28", "2026-03-31"), x.entries.map { "${it.day}" }); assertEquals(0, x.fixed[0].left); assertEquals(x, x.book(d("2027-12-31"), 1))
        assertEquals(d("2027-01-31"), Fixed("y", "Y", 1, d("2026-01-31"), months = 12).advance().next)
    }

    @Test fun flat() {
        val net = Split(five.people, five.people.drop(1).associateWith { 60000L })
        val x = Data(people = people, entries = listOf(
            ex("2026-12-20", 50000, split = five), ex("2027-01-01", 2500000, split = five).let { it.copy(title = "Miete", parts = it.parts.map { p -> p.copy(name = "Miete") }) },
            ex("2027-01-04", 250000, split = net).let { it.copy(parts = it.parts.map { p -> p.copy(name = "Internet inkl. Geräte") }) }, ex("2027-01-06", 60000, split = five, payer = "a").let { it.copy(parts = it.parts.map { p -> p.copy(name = "Putzmittel") }) },
            ex("2027-01-07", 8000), Entry("s", Kind.SETTLE, d("2027-01-08"), "", listOf(Part("", 100000)), "cash", payer = "a"),
        ))
        assertEquals(10000L + 500000 + 60000 - 12000 - 100000, x.owes("a")); assertEquals(570000L, x.owes("b"))
        val s = x.statement(people[0], YearMonth.of(2027, 1)); assertEquals(10000L, s.before); assertEquals(4, s.lines.size); assertEquals(458000L, s.sum)
        val t = s.sheet("de", m::show).text("PYG"); println(t)
        for (w in listOf("*WG · Januar 2027 · Ana*", "Miete: 500.000 (2.500.000 ÷ 5)", "Internet inkl. Geräte: 60.000\n", "Putzmittel: −12.000 (bezahlt von Ana, 60.000 ÷ 5)", "Noch offen von vorher: 10.000", "Schon bezahlt (8.1.): −100.000", "*Zu zahlen: 458.000 PYG*")) assertTrue("$w fehlt in\n$t", w in t)
        assertFalse("250.000" in t); assertTrue("A pagar" in s.sheet("es", m::show).text("PYG")); assertEquals(0L, x.month(x.period(d("2027-01-08"), d("2027-01-08")), d("2027-01-08")).income)
        assertEquals("Toilettenpapier", translate("Toilet paper", "de")); assertEquals("Miete", translate("Miete", "es"))
        assertEquals("Alles bezahlt", Data(people = people).statement(people[0], YearMonth.of(2027, 1)).sheet("de", m::show).totalName)
    }

    private val rr = ReceiptReader(0)
    private fun items(t: String) = rr.read(t).items.map { it.raw to it.amount }
    @Test fun receipts() {
        val a = rr.read("""
            SUPERMERCADO LA FAMILIA S.A.
            RUC: 80012345-6
            Timbrado Nro: 12345678 Vigencia 01/01/2026
            AVDA. PRINCIPAL 123 ASUNCION
            Factura Contado 001-002-0012345
            Fecha: 28/12/2026 10:15
            Cajero: MARIA
            CANT DESCRIPCION PRECIO TOTAL
            PEPINO KG 53.500
            COCA COLA 2L 20.300
            PAPEL HIG. X12 45.000
            SUBTOTAL 118.800
            TOTAL A PAGAR Gs. 118.800
            EFECTIVO 120.000
            VUELTO 1.200
            LIQUIDACION IVA 10% 10.800
        """.trimIndent())
        assertEquals(listOf("PEPINO" to 53500L, "COCA COLA 2L" to 20300L, "PAPEL HIG. X12" to 45000L), a.items.map { it.raw to it.amount }); assertTrue(a.fits); assertEquals(d("2026-12-28"), a.day); assertEquals("Supermercado LA Familia S.A.", a.shop); assertEquals("80012345", a.ruc)
        // Zwei Zeilen je Artikel, mit Strichcode, Menge und Steuersatz
        assertEquals(listOf("COCA COLA 2L" to 20300L, "PEPINO" to 53500L, "LECHE TREBOL ENTERA 1L" to 21000L), items("7840001234567 COCA COLA 2L\n2 UN x 10.150 20.300 10%\n0002 PEPINO KG\n0,535 KG X 100.000 53.500 5%\n7840009876543 LECHE TREBOL ENTERA 1L\n3 x 7.000 21.000 5\nTOTAL 94.800"))
        assertEquals(listOf("PEPINO" to 53500L, "ARROZ 1KG" to 9000L), items("1 PEPINO 53.500 53.500 10\n2 x 4.500\n1,000 ARROZ 1KG 9.000 9.000\nTOTAL: 62.500"))
        // Lesefehler und Kommas
        assertEquals(listOf("PEPINO" to 53500L, "CARAMELO" to 500L, "ACEITE 900 CC" to 15000L), items("PEPINO 53 .5OO\nCARAMELO 500\nACEITE 900 CC 15,000 *\nT0TAL 69.000"))
        assertEquals(listOf("QUESO" to 40000L, "DESCUENTO QUESO" to -4000L), items("QUESO 40.000\nDESCUENTO QUESO 4.000\nTOTAL 36.000")); assertTrue(rr.read("QUESO 40.000\nDESCUENTO 4.000\nTOTAL 36.000").fits)
        assertEquals(listOf("PAN" to 5000L), items("PAN 5.000,00\nTOTAL 5.000,00")); assertFalse(rr.read("PAN 5.000\nTOTAL 9.000").fits); assertTrue(rr.read("").items.isEmpty())
        val star = rr.read("INTERNET DEL SUR S.R.L\nCodigo Descripcion Unidad\nnet-01 Internet mensual 0126 UNI 1 250.000 0 0 0 250.000\nTOTAL DE LA OPERACION 250.000\nLIQUIDACION IVA (5%) 0 (10%) 22.727"); assertTrue(star.fits); assertEquals("home/internet", Data().guess(star.items[0].raw).category)
        assertEquals(listOf("Milk" to 349L, "Bread" to 1250L), ReceiptReader(2).read("Milk 3.49\nBread 12,50\nTOTAL 15.99").items.map { it.raw to it.amount })
        val q = readQr("https://ekuatia.set.gov.py/consultas/qr?nVersion=150&Id=01800123456001001000000122026122010000000009&dFeEmiDE=323032362d31322d32305430303a30303a3030&dTotGralOpe=250000.00000000&cItems=1")!!
        assertEquals(d("2026-12-20"), q.day); assertEquals(1, q.items); assertEquals("80012345", q.ruc); assertEquals(250000L, rr.read("PAN 5.000", q).total); assertNull(readQr("https://example.com/?dTotGralOpe=5"))
    }

    @Test fun guessing() {
        val x = Data()
        for ((t, c) in listOf("PEPINO KG" to "food/vegetables", "COCA COLA 2L" to "food/snacks", "PAPEL HIG. X12" to "hygiene/paper", "PAP HIGIEN SUAVE" to "hygiene/paper", "Diesel" to "transport/fuel", "Mittagessen" to "out/restaurant", "almuerzo" to "out/restaurant", "LECHE TREBOL" to "food/dairy", "GALLETITAS OREO" to "food/snacks", "PAPAS FRITAS LAYS" to "food/snacks", "PAPA KG" to "food/vegetables",
            "CARNE MOLIDA" to "food/meat", "HISOPOS X100" to "hygiene/cotton", "Wattestäbchen" to "hygiene/cotton", "SHAMPOO SEDAL" to "hygiene/wash", "JABON EN POLVO OMO" to "household/cleaning", "Miete" to "home/rent", "Strom" to "home/power", "HUEVOS X30" to "food/dairy", "PAPEL TOALLA" to "household/kitchen", "ACEITE MOTOR 20W50" to "transport/repair", "ACEITE GIRASOL" to "food/basics", "DETERG LIMON" to "household/cleaning", "AGUA MINERAL" to "food/drinks", "Müll" to "home/trash", "TOMATES" to "food/vegetables", "Extracto de tomate" to "food/basics")) assertEquals(t, c, x.guess(t).category)
        assertNull(x.guess("XYZ 123").category); assertEquals("Toilet paper", x.guess("PAPEL HIG. X12").name); assertEquals("Xyz Abc 2L", x.guess("XYZ ABC 2L").name)
        val y = x.learn("COCA COLA 2L", "food/drinks", "Cola"); assertEquals("food/drinks", y.guess("COCA COLA 500ML").category); assertEquals("Cola", y.guess("COCA COLA 3L").name); assertEquals(x, x.learn("PEPINO", "food/vegetables", "Cucumber"))
        assertEquals("food", x.copy(categories = x.categories.filter { it.id != "food/meat" }).guess("CARNE").category)
    }

    @Test fun moneyAndFiles() {
        assertEquals("1.234.567", m.show(1234567)); assertEquals("−12.000", m.show(-12000)); assertEquals("12.50", Money(2, false).show(1250)); assertEquals("12.5", Money(2, false).plain(1250)); assertEquals(1250L, Money(2, false).input("12.5")); assertEquals(95000L, m.input("50000+45000")); assertNull(m.input("")); assertNull(m.input("9999999999999999999999"))
        val x = Data(Settings(currency = "USD", salary = 5, rates = mapOf("USD" to "7000")), listOf(ex("2026-12-20", 45000, "food", Split(listOf(ME, "a"), mapOf("a" to 5))).copy(photo = "ab-c.jpg", note = "Hi\n\"x\""), inc("2026-12-25", 9), ex("2026-12-20", 1).copy(deleted = 7)), people = people, fixed = listOf(Fixed("t", "Tools", null, d("2026-01-31"), split = five, account = "bank", left = 3, count = 10, reserve = "g", income = true)),
            goals = listOf(Goal("g", "Server", 5, 6, listOf(Deposit("1", d("2026-12-25"), 5)))), starts = listOf(d("2026-12-25")), learned = mapOf("a" to "food"), names = mapOf("a" to "B"))
        assertEquals(x, readData(Json.read(Json.write(x.map())))); assertEquals(Data(), readData(Json.read("{}")))
        val r = readData(Json.read("""{"settings":{"payDay":99,"currency":"x"},"entries":[4,{"id":"a"},{"id":"b","kind":"EXPENSE","day":"2026-01-01","parts":[{"amount":5}],"photo":"../x.jpg"}],"categories":[{"id":"q","parent":"zz"}],"accounts":[]}"""))
        assertEquals(31, r.settings.payDay); assertEquals("PYG", r.settings.currency); assertEquals(1, r.entries.size); assertNull(r.entries[0].photo); assertNull(r.categories[0].parent); assertEquals(2, r.accounts.size)
        assertEquals(x, Data().merge(x)); assertEquals(x.entries.size + 1, x.merge(Data(entries = listOf(ex("2026-01-01", 5)))).entries.size)
        val c = x.copy(entries = x.entries.map { it.copy(title = "=1+1") }).csv(Money(0, true)); assertTrue(c, "'=1+1" in c && "\"Hi\n\"\"x\"\"\"" in c && c.lines().size > 3)
    }

    @Test fun scan() {
        // Weißer Zettel mit Streifen, schräg auf dunklem Tisch, zur Seite hin dunkler
        val w = 600; val h = 900; val px = ByteArray(w * h)
        for (y in 0 until h) for (x in 0 until w) { val a = Math.toRadians(4.0); val u = (x - 300) * Math.cos(a) + (y - 450) * Math.sin(a); val v = -(x - 300) * Math.sin(a) + (y - 450) * Math.cos(a)
            val paper = u in -180.0..180.0 && v in -330.0..330.0; val ink = paper && u in -150.0..150.0 && Math.floorMod(v.toInt(), 30) < 10; val light = 0.55 + 0.45 * x / w; px[y * w + x] = ((if (!paper) 50 else if (ink) 90 else 235) * light).toInt().toByte() }
        val g = Scan.crop(Gray(w, h, px)); assertTrue("${g.w}x${g.h}", g.w in 340..460 && g.h in 600..740); val f = Scan.flatten(g); assertEquals(4f, Scan.angle(f), 0.6f); assertEquals(0f, Scan.angle(Scan.straighten(f)), 0.5f)
    }
}
