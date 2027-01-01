package com.xaytag.app.core

import kotlin.math.abs
import kotlin.math.tan

/** Graues Bild, 0 schwarz bis 255 weiß. */
class Gray(val w: Int, val h: Int, val px: ByteArray) {
    fun at(x: Int, y: Int) = px[y * w + x].toInt() and 255
}

/** Bereitet ein Foto fürs Lesen vor: Zettel suchen, Schatten weg, gerade drehen. Ohne Android, damit sich das prüfen lässt. */
object Scan {
    fun prepare(g: Gray): Gray = straighten(flatten(crops(g).first()))

    fun shrink(g: Gray, max: Int): Gray {
        val f = maxOf(g.w, g.h).toFloat() / max
        if (f <= 1.2f) return g
        val w = (g.w / f).toInt(); val h = (g.h / f).toInt(); val out = ByteArray(w * h)
        for (y in 0 until h) { val y0 = (y * f).toInt(); val y1 = minOf(g.h, ((y + 1) * f).toInt().coerceAtLeast(y0 + 1))
            for (x in 0 until w) { val x0 = (x * f).toInt(); val x1 = minOf(g.w, ((x + 1) * f).toInt().coerceAtLeast(x0 + 1)); var s = 0; for (b in y0 until y1) for (a in x0 until x1) s += g.at(a, b); out[y * w + x] = (s / ((y1 - y0) * (x1 - x0))).toByte() } }
        return Gray(w, h, out)
    }

    /**
     * Schneidet den Zettel aus. Papier ist hell und glatt, ein Teppich oder Holz ist gemustert. Was daneben liegt, wird 0 und zählt danach nicht mehr.
     * Findet sich nichts Klares, bleibt das ganze Bild.
     */
    fun crops(g: Gray): List<Gray> {
        // Kästchen: wie hell, und wie unruhig
        val c = maxOf(2, maxOf(g.w, g.h) / 130); val w = g.w / c; val h = g.h / c; val n = w * h; if (w < 8 || h < 8) return listOf(g)
        val mean = IntArray(n); val rough = FloatArray(n)
        for (y in 0 until h) for (x in 0 until w) {
            // Erst kleine Felder mitteln, dann vergleichen, sonst zählt Bildrauschen als Muster
            var s = 0.0; var q = 0.0; for (j in 0 until 4) for (i in 0 until 4) {
                var t = 0; var k = 0; for (v in y * c + j * c / 4 until y * c + maxOf((j + 1) * c / 4, j * c / 4 + 1)) for (u in x * c + i * c / 4 until x * c + maxOf((i + 1) * c / 4, i * c / 4 + 1)) { t += g.at(minOf(u, g.w - 1), minOf(v, g.h - 1)); k++ }
                val m = t.toDouble() / k; s += m; q += m * m
            }
            val m = s / 16; mean[y * w + x] = m.toInt(); rough[y * w + x] = (kotlin.math.sqrt(maxOf(0.0, q / 16 - m * m)) / maxOf(m, 20.0)).toFloat()
        }
        // Ein glatter Tisch, der Zettel im Schatten und der Zettel im Licht sind verschieden hell. Welche Stufe die Grenze ist, zeigt der Bildrand:
        // Der Tisch läuft bis dorthin, der Zettel kaum. Die anderen Lesarten kommen danach dran, falls die Rechnung nicht aufgeht.
        val fine = IntArray(256); for (i in 0 until n) if (rough[i] < 0.055f) fine[mean[i]]++
        val (low, high) = steps(fine)
        class Found(val area: Int, val alone: Boolean, val make: () -> Gray)
        val found = ArrayList<Found>()
        for (limit in listOf(0, low, high)) {
            val o = BooleanArray(n) { mean[it] > limit && rough[it] < 0.055f }
            // Dünne Brücken zwischen Zettel und Untergrund trennen
            val on = BooleanArray(n) { i -> val x = i % w; val y = i / w; o[i] && listOf(x > 0 && o[i - 1], x < w - 1 && o[i + 1], y > 0 && o[i - w], y < h - 1 && o[i + w]).count { it } >= 3 }
            val part = joined(on, w, h); val hull = hull(part, w) ?: continue
            val edge = part.count { it % w == 0 || it % w == w - 1 || it < w || it >= n - w } / (2f * (w + h))
            // Eine hellere Stelle auf dem Zettel ist noch kein Zettel, ringsum muss es deutlich dunkler sein
            val inside = BooleanArray(n); part.forEach { inside[it] = true }; val rest = (0 until n).filter { !inside[it] && rough[it] < 0.055f }.map { mean[it] }
            val clear = limit == 0 || rest.isEmpty() || part.sumOf { mean[it].toDouble() } / part.size > 1.35 * rest.average()
            val left = IntArray(h) { w }; val right = IntArray(h) { -1 }
            for (i in hull.indices) { val (x0, y0) = hull[i]; val (x1, y1) = hull[(i + 1) % hull.size]; for (y in minOf(y0, y1)..maxOf(y0, y1)) { val x = if (y1 == y0) x0 else x0 + (x1 - x0) * (y - y0) / (y1 - y0); left[y] = minOf(left[y], x, if (y1 == y0) x1 else x); right[y] = maxOf(right[y], x, if (y1 == y0) x1 else x) } }
            val area = (0 until h).sumOf { maxOf(0, right[it] - left[it] + 1) }
            if (area < n * 0.06 || found.any { kotlin.math.abs(it.area - area) < area * 0.04 }) continue
            found += Found(area, edge < 0.12f && clear && area > n * 0.12) { if (area > n * 0.93) g else cut(g, c, left, right) }
        }
        val best = found.firstOrNull { it.alone } ?: found.firstOrNull() ?: return listOf(g)
        return (listOf(best) + (found - best)).map { it.make() }
    }

    private fun cut(g: Gray, c: Int, left: IntArray, right: IntArray): Gray {
        val rows = left.indices.filter { right[it] >= left[it] }; val x0 = left.min() * c; val x1 = minOf(g.w, (right.max() + 1) * c); val y0 = rows.first() * c; val y1 = minOf(g.h, (rows.last() + 1) * c)
        val ow = x1 - x0; val oh = y1 - y0; val out = ByteArray(ow * oh)
        for (y in 0 until oh) {
            val p = ((y + y0).toFloat() / c - 0.5f).coerceIn(rows.first().toFloat(), rows.last().toFloat()); val a = p.toInt(); val b = minOf(rows.last(), a + 1); val t = p - a
            val from = ((left[a] * (1 - t) + left[b] * t + 0.3f) * c).toInt().coerceAtLeast(x0); val to = ((right[a] * (1 - t) + right[b] * t + 0.7f) * c).toInt().coerceAtMost(x1)
            for (x in from until to) out[y * ow + x - x0] = maxOf(1, g.at(x, y + y0)).toByte()
        }
        return Gray(ow, oh, out)
    }

    /** Die zwei Helligkeiten, die das Bild am besten in drei Stufen teilen. */
    private fun steps(hist: IntArray): Pair<Int, Int> {
        val k = LongArray(257); val s = LongArray(257); for (i in 0..255) { k[i + 1] = k[i] + hist[i]; s[i + 1] = s[i] + hist[i].toLong() * i }
        fun part(a: Int, b: Int): Double { val m = k[b] - k[a]; val v = (s[b] - s[a]).toDouble(); return if (m == 0L) 0.0 else v * v / m }
        var best = -1.0; var r = 0 to 0
        for (a in 1..254) { val one = part(0, a); for (b in a + 1..255) { val v = one + part(a, b) + part(b, 256); if (v > best) { best = v; r = a - 1 to b - 1 } } }
        return r
    }

    /** Zusammenhängende Kästchen, jedes Stück für sich. */
    private fun parts(on: BooleanArray, w: Int, h: Int): List<List<Int>> {
        val seen = BooleanArray(on.size); val out = ArrayList<List<Int>>()
        for (i in on.indices) if (on[i] && !seen[i]) {
            val l = ArrayList<Int>(); l += i; seen[i] = true; var k = 0
            while (k < l.size) { val p = l[k++]; val x = p % w; val y = p / w; for ((a, b) in listOf(x - 1 to y, x + 1 to y, x to y - 1, x to y + 1)) if (a in 0 until w && b in 0 until h) { val q = b * w + a; if (on[q] && !seen[q]) { seen[q] = true; l += q } } }
            out += l
        }
        return out
    }
    /** Das größte Stück. Eine Schattenkante teilt den Zettel, darum zählen große Stücke mit schmalem Spalt dazwischen als eins. */
    private fun joined(on: BooleanArray, w: Int, h: Int): List<Int> {
        val big = parts(on, w, h).filter { it.size > on.size * 0.03 }; if (big.size < 2) return big.firstOrNull() ?: emptyList()
        val wide = BooleanArray(on.size); big.forEach { l -> l.forEach { p -> val x = p % w; val y = p / w; for (b in maxOf(0, y - 2)..minOf(h - 1, y + 2)) for (a in maxOf(0, x - 2)..minOf(w - 1, x + 2)) wide[b * w + a] = true } }
        val keep = BooleanArray(on.size); big.forEach { l -> l.forEach { keep[it] = true } }
        return parts(wide, w, h).map { l -> l.filter { keep[it] } }.maxBy { it.size }
    }
    /** Umriss ohne Einbuchtungen. Schrift und Falten im Zettel reißen so keine Löcher. */
    private fun hull(cells: List<Int>, w: Int): List<Pair<Int, Int>>? {
        if (cells.size < 12) return null
        val p = cells.map { it % w to it / w }.sortedWith(compareBy({ it.first }, { it.second }))
        fun half(l: List<Pair<Int, Int>>): List<Pair<Int, Int>> { val o = ArrayList<Pair<Int, Int>>(); for (q in l) { while (o.size > 1) { val (ax, ay) = o[o.size - 2]; val (bx, by) = o.last(); if ((bx - ax) * (q.second - ay) - (by - ay) * (q.first - ax) > 0) break; o.removeAt(o.size - 1) }; o += q }; return o.dropLast(1) }
        return (half(p) + half(p.reversed())).takeIf { it.size >= 3 }
    }


    /** Teilt durch die Helligkeit der Umgebung, dann verschwinden Schatten und vergilbtes Papier. Was 0 ist, liegt neben dem Zettel und wird weiß. */
    fun flatten(g: Gray): Gray {
        val w = g.w; val h = g.h; val cell = maxOf(8, minOf(w, h) / 48); val cw = (w + cell - 1) / cell; val ch = (h + cell - 1) / cell; val light = FloatArray(cw * ch); val hist = IntArray(256)
        // Papierhelligkeit: im Kästchen die hellsten
        for (cy in 0 until ch) for (cx in 0 until cw) {
            hist.fill(0); var n = 0
            for (y in cy * cell until minOf(h, (cy + 1) * cell)) for (x in cx * cell until minOf(w, (cx + 1) * cell)) { val v = g.at(x, y); if (v > 0) { hist[v]++; n++ } }
            if (n < cell) { light[cy * cw + cx] = -1f; continue }
            var left = n / 5; var v = 255; while (v > 0 && left - hist[v] > 0) { left -= hist[v]; v-- }
            light[cy * cw + cx] = v.toFloat()
        }
        // Dicke Buchstaben dürfen das Papier nicht dunkler machen, danach weich
        fun near(a: FloatArray, r: Int, f: (List<Float>) -> Float) = FloatArray(cw * ch) { i -> val cx = i % cw; val cy = i / cw; val l = ArrayList<Float>(25); for (b in maxOf(0, cy - r)..minOf(ch - 1, cy + r)) for (x in maxOf(0, cx - r)..minOf(cw - 1, cx + r)) if (a[b * cw + x] >= 0) l += a[b * cw + x]; if (l.isEmpty()) -1f else f(l) }
        val soft = near(near(near(light, 1) { it.max() }, 1) { it.min() }, 1) { it.average().toFloat() }.also { a -> for (i in a.indices) if (a[i] < 20f) a[i] = if (a[i] < 0) 255f else 20f }
        val out = ByteArray(w * h)
        for (y in 0 until h) {
            val fy = ((y + 0.5f) / cell - 0.5f).coerceIn(0f, ch - 1f); val y0 = fy.toInt(); val y1 = minOf(ch - 1, y0 + 1); val ty = fy - y0
            for (x in 0 until w) {
                if (g.at(x, y) == 0) { out[y * w + x] = -1; continue }
                val fx = ((x + 0.5f) / cell - 0.5f).coerceIn(0f, cw - 1f); val x0 = fx.toInt(); val x1 = minOf(cw - 1, x0 + 1); val tx = fx - x0
                val l = (soft[y0 * cw + x0] * (1 - tx) + soft[y0 * cw + x1] * tx) * (1 - ty) + (soft[y1 * cw + x0] * (1 - tx) + soft[y1 * cw + x1] * tx) * ty
                // Etwas mehr Kontrast, blasser Thermodruck wird dunkler
                out[y * w + x] = ((g.at(x, y) / l - 0.35f) / 0.57f * 255f).coerceIn(0f, 255f).toInt().toByte()
            }
        }
        // Schatten am Papierrand hängen mit dem Untergrund zusammen, Schrift nicht
        val todo = ArrayDeque<Int>()
        fun edge(i: Int) { if ((out[i].toInt() and 255) < 170) { out[i] = -1; todo += i } }
        for (y in 0 until h) for (x in 0 until w) if (g.at(x, y) == 0) { if (x > 0 && g.at(x - 1, y) > 0) edge(y * w + x - 1); if (x < w - 1 && g.at(x + 1, y) > 0) edge(y * w + x + 1); if (y > 0 && g.at(x, y - 1) > 0) edge(y * w - w + x); if (y < h - 1 && g.at(x, y + 1) > 0) edge(y * w + w + x) }
        while (todo.isNotEmpty()) { val i = todo.removeFirst(); val x = i % w; if (x > 0) edge(i - 1); if (x < w - 1) edge(i + 1); if (i >= w) edge(i - w); if (i < w * h - w) edge(i + w) }
        return Gray(w, h, out)
    }

    /** Höhe einer üblichen Textzeile in Pixeln, von Oberkante zu Unterkante der Buchstaben. */
    fun lineHeight(g: Gray): Int? {
        val rows = IntArray(g.h) { y -> var n = 0; for (x in 0 until g.w) if (g.at(x, y) < 140) n++; n }
        val least = maxOf(3, rows.sorted()[g.h * 9 / 10] / 8); val runs = ArrayList<Int>(); var from = -1
        // Kleine Lücken gehören zur Zeile, Punktschrift hat davon viele
        var gap = 0; val most = maxOf(2, g.h / 500)
        for (y in 0..g.h) { if (y < g.h && rows[y] > least) { if (from < 0) from = y; gap = 0 } else if (from >= 0 && (++gap > most || y == g.h)) { runs += y - gap - from + 1; from = -1 } }
        val good = runs.filter { it in maxOf(8, g.h / 250)..g.h / 8 }.sorted(); return good.getOrNull(good.size / 2)
    }

    /** Verwischt ein wenig. Die Punkte eines Nadeldruckers wachsen dadurch zu Strichen zusammen, und schwacher Druck wird wieder kräftig. */
    fun blur(g: Gray, sigma: Float): Gray {
        if (sigma < 0.4f) return g
        val r = (sigma * 2.5f).toInt().coerceAtLeast(1); val k = FloatArray(r * 2 + 1) { kotlin.math.exp(-(it - r) * (it - r) / (2 * sigma * sigma)) }; val sum = k.sum(); val t = FloatArray(g.w * g.h); val o = FloatArray(g.w * g.h)
        for (y in 0 until g.h) for (x in 0 until g.w) { var s = 0f; for (i in -r..r) s += k[i + r] * g.at((x + i).coerceIn(0, g.w - 1), y); t[y * g.w + x] = s / sum }
        for (y in 0 until g.h) for (x in 0 until g.w) { var s = 0f; for (i in -r..r) s += k[i + r] * t[(y + i).coerceIn(0, g.h - 1) * g.w + x]; o[y * g.w + x] = s / sum }
        // Das dunkelste Hundertstel wird wieder schwarz
        val hist = IntArray(256); o.forEach { hist[it.toInt()]++ }; var n = o.size / 100; var low = 0; while (low < 200 && n - hist[low] > 0) { n -= hist[low]; low++ }
        return Gray(g.w, g.h, ByteArray(o.size) { ((o[it] - low) * 255f / (250 - low)).coerceIn(0f, 255f).toInt().toByte() })
    }

    /** Verschiedene Fassungen desselben Zettels, die beste zuerst. Gelesen wird nur so lange, bis die Rechnung aufgeht. */
    fun views(g: Gray): Sequence<Gray> = sequence {
        // Zeilenhöhe im Ergebnis und wie stark verwischt, im Verhältnis zur Zeile
        val all = crops(g).map { straighten(flatten(it)) }.map { it to (lineHeight(it) ?: 40) }; val kinds = listOf(30f to 0.05f, 44f to 0.03f, 26f to 0.035f, 36f to 0.06f, 52f to 0.055f)
        for ((v, tall, soft) in kinds.take(3).map { Triple(all[0], it.first, it.second) } + all.drop(1).flatMap { v -> kinds.take(2).map { Triple(v, it.first, it.second) } } + kinds.drop(3).map { Triple(all[0], it.first, it.second) }) {
            val (p, line) = v; val b = blur(p, soft * line); val f = tall / line
            yield(if (f < 0.84f) shrink(b, (maxOf(b.w, b.h) * f).toInt()) else if (f > 1.3f) grow(b, minOf(f, 2.5f)) else b)
        }
    }
    private fun grow(g: Gray, f: Float): Gray {
        val w = (g.w * f).toInt(); val h = (g.h * f).toInt(); val out = ByteArray(w * h)
        for (y in 0 until h) { val fy = (y / f).coerceAtMost(g.h - 1.001f); val y0 = fy.toInt(); val ty = fy - y0; for (x in 0 until w) { val fx = (x / f).coerceAtMost(g.w - 1.001f); val x0 = fx.toInt(); val tx = fx - x0; val x1 = minOf(x0 + 1, g.w - 1); val y1 = minOf(y0 + 1, g.h - 1)
            out[y * w + x] = ((g.at(x0, y0) * (1 - tx) + g.at(x1, y0) * tx) * (1 - ty) + (g.at(x0, y1) * (1 - tx) + g.at(x1, y1) * tx) * ty).toInt().toByte() } }
        return Gray(w, h, out)
    }

    /** Sucht den Winkel, bei dem Zeilen und Lücken am deutlichsten sind. */
    fun angle(g: Gray): Float {
        val s = shrink(g, 700)
        fun sharp(deg: Float): Double {
            val t = tan(Math.toRadians(deg.toDouble())); val rows = IntArray(s.h * 2 + s.w); val o = s.w / 2
            for (y in 0 until s.h) for (x in 0 until s.w) { val d = 255 - s.at(x, y); if (d > 90) { val r = (y - (x - s.w / 2) * t).toInt() + o; if (r in rows.indices) rows[r] += d } }
            var v = 0.0; for (i in 1 until rows.size) { val d = (rows[i] - rows[i - 1]).toDouble(); v += d * d }
            return v
        }
        var best = 0f; var top = sharp(0f)
        var d = -12f; while (d <= 12f) { val v = sharp(d); if (v > top * 1.02) { top = v; best = d }; d += 1f }
        val mid = best; d = mid - 0.8f; while (d <= mid + 0.8f) { val v = sharp(d); if (v > top) { top = v; best = d }; d += 0.2f }
        return best
    }
    fun straighten(g: Gray): Gray {
        val a = angle(g); if (abs(a) < 0.3f) return g
        val r = Math.toRadians(a.toDouble()); val cos = kotlin.math.cos(r).toFloat(); val sin = kotlin.math.sin(r).toFloat()
        val w = (g.w * cos + g.h * abs(sin)).toInt(); val h = (g.h * cos + g.w * abs(sin)).toInt(); val out = ByteArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val dx = x - w / 2f; val dy = y - h / 2f; val fx = dx * cos - dy * sin + g.w / 2f; val fy = dx * sin + dy * cos + g.h / 2f
            val x0 = kotlin.math.floor(fx).toInt(); val y0 = kotlin.math.floor(fy).toInt()
            out[y * w + x] = if (x0 < 0 || y0 < 0 || x0 >= g.w - 1 || y0 >= g.h - 1) -1 else { val tx = fx - x0; val ty = fy - y0; ((g.at(x0, y0) * (1 - tx) + g.at(x0 + 1, y0) * tx) * (1 - ty) + (g.at(x0, y0 + 1) * (1 - tx) + g.at(x0 + 1, y0 + 1) * tx) * ty).toInt().toByte() }
        }
        return Gray(w, h, out)
    }
}
