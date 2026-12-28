package com.xaytag.app.core

import kotlin.math.abs
import kotlin.math.tan

/** Graues Bild, 0 schwarz bis 255 weiß. */
class Gray(val w: Int, val h: Int, val px: ByteArray) {
    fun at(x: Int, y: Int) = px[y * w + x].toInt() and 255
}

/** Bereitet ein Foto fürs Lesen vor: Zettel suchen, Schatten weg, gerade drehen. Ohne Android, damit sich das prüfen lässt. */
object Scan {
    fun prepare(g: Gray): Gray = straighten(flatten(crop(g)))

    fun shrink(g: Gray, max: Int): Gray {
        val f = maxOf(g.w, g.h).toFloat() / max
        if (f <= 1.2f) return g
        val w = (g.w / f).toInt(); val h = (g.h / f).toInt(); val out = ByteArray(w * h)
        for (y in 0 until h) { val y0 = (y * f).toInt(); val y1 = minOf(g.h, ((y + 1) * f).toInt().coerceAtLeast(y0 + 1))
            for (x in 0 until w) { val x0 = (x * f).toInt(); val x1 = minOf(g.w, ((x + 1) * f).toInt().coerceAtLeast(x0 + 1)); var s = 0; for (b in y0 until y1) for (a in x0 until x1) s += g.at(a, b); out[y * w + x] = (s / ((y1 - y0) * (x1 - x0))).toByte() } }
        return Gray(w, h, out)
    }

    /** Größte helle Fläche ist der Zettel. Findet sich nichts Klares, bleibt das ganze Bild. */
    fun crop(g: Gray): Gray {
        val s = shrink(g, 160); val n = s.w * s.h
        val hist = IntArray(256); s.px.forEach { hist[it.toInt() and 255]++ }
        val limit = otsu(hist, n)
        val mark = IntArray(n); var best = 0; var bestSize = 0; var id = 0; val stack = IntArray(n)
        for (i in 0 until n) if (mark[i] == 0 && (s.px[i].toInt() and 255) > limit) {
            id++; var top = 0; stack[top++] = i; mark[i] = id; var size = 0
            while (top > 0) {
                val p = stack[--top]; size++; val x = p % s.w; val y = p / s.w
                fun go(a: Int, b: Int) { if (a in 0 until s.w && b in 0 until s.h) { val q = b * s.w + a; if (mark[q] == 0 && (s.px[q].toInt() and 255) > limit) { mark[q] = id; stack[top++] = q } } }
                go(x - 1, y); go(x + 1, y); go(x, y - 1); go(x, y + 1)
            }
            if (size > bestSize) { bestSize = size; best = id }
        }
        if (bestSize < n * 0.10) return g
        // Reihen und Spalten, in denen der Zettel wirklich liegt, einzelne helle Flecken zählen nicht
        val rows = IntArray(s.h); val cols = IntArray(s.w)
        for (i in 0 until n) if (mark[i] == best) { rows[i / s.w]++; cols[i % s.w]++ }
        fun span(a: IntArray): IntRange { val m = a.max() * 0.25; return a.indexOfFirst { it >= m }..a.indexOfLast { it >= m } }
        val r = span(rows); val c = span(cols)
        if (bestSize > n * 0.93) return g
        val fx = g.w.toFloat() / s.w; val fy = g.h.toFloat() / s.h
        val x0 = ((c.first - 1) * fx).toInt().coerceAtLeast(0); val x1 = ((c.last + 2) * fx).toInt().coerceAtMost(g.w); val y0 = ((r.first - 1) * fy).toInt().coerceAtLeast(0); val y1 = ((r.last + 2) * fy).toInt().coerceAtMost(g.h)
        val w = x1 - x0; val h = y1 - y0; val out = ByteArray(w * h)
        // Was neben dem Zettel liegt, wird weiß, sonst liest die Erkennung den Tisch mit
        val left = IntArray(s.h) { y -> (0 until s.w).firstOrNull { mark[y * s.w + it] == best } ?: s.w }
        val right = IntArray(s.h) { y -> (s.w - 1 downTo 0).firstOrNull { mark[y * s.w + it] == best } ?: -1 }
        out.fill(-1)
        for (y in 0 until h) {
            val p = ((y + y0) / fy - 0.5f).coerceIn(0f, s.h - 1f); val a = p.toInt(); val b = minOf(s.h - 1, a + 1); val t = p - a
            val from = ((left[a] * (1 - t) + left[b] * t + 1f) * fx).toInt().coerceAtLeast(x0); val to = ((right[a] * (1 - t) + right[b] * t) * fx).toInt().coerceAtMost(x1)
            if (to > from) System.arraycopy(g.px, (y + y0) * g.w + from, out, y * w + from - x0, to - from)
        }
        return Gray(w, h, out)
    }

    private fun otsu(hist: IntArray, n: Int): Int {
        var sum = 0.0; for (i in 0..255) sum += i.toDouble() * hist[i]
        var b = 0.0; var wb = 0; var best = 0.0; var at = 127
        for (i in 0..255) { wb += hist[i]; if (wb == 0) continue; val wf = n - wb; if (wf == 0) break; b += i.toDouble() * hist[i]; val d = b / wb - (sum - b) / wf; val v = wb.toDouble() * wf * d * d; if (v > best) { best = v; at = i } }
        return at
    }

    /** Teilt durch die Helligkeit der Umgebung, dann verschwinden Schatten und vergilbtes Papier. */
    fun flatten(g: Gray): Gray {
        val r = maxOf(12, minOf(g.w, g.h) / 24); val w = g.w; val h = g.h
        // Papierhelligkeit: im Kästchen die hellsten, dann weich
        val cell = maxOf(8, r / 2); val cw = (w + cell - 1) / cell; val ch = (h + cell - 1) / cell; val light = FloatArray(cw * ch)
        val hist = IntArray(256)
        for (cy in 0 until ch) for (cx in 0 until cw) {
            hist.fill(0); var n = 0
            for (y in cy * cell until minOf(h, (cy + 1) * cell)) for (x in cx * cell until minOf(w, (cx + 1) * cell)) { hist[g.at(x, y)]++; n++ }
            var left = n / 5; var v = 255; while (v > 0 && left - hist[v] > 0) { left -= hist[v]; v-- }
            light[cy * cw + cx] = v.toFloat()
        }
        val soft = FloatArray(cw * ch)
        for (cy in 0 until ch) for (cx in 0 until cw) { var s = 0f; var n = 0; for (b in maxOf(0, cy - 2)..minOf(ch - 1, cy + 2)) for (a in maxOf(0, cx - 2)..minOf(cw - 1, cx + 2)) { s += light[b * cw + a]; n++ }; soft[cy * cw + cx] = maxOf(s / n, 20f) }
        val out = ByteArray(w * h)
        for (y in 0 until h) {
            val fy = ((y + 0.5f) / cell - 0.5f).coerceIn(0f, ch - 1f); val y0 = fy.toInt(); val y1 = minOf(ch - 1, y0 + 1); val ty = fy - y0
            for (x in 0 until w) {
                val fx = ((x + 0.5f) / cell - 0.5f).coerceIn(0f, cw - 1f); val x0 = fx.toInt(); val x1 = minOf(cw - 1, x0 + 1); val tx = fx - x0
                val l = (soft[y0 * cw + x0] * (1 - tx) + soft[y0 * cw + x1] * tx) * (1 - ty) + (soft[y1 * cw + x0] * (1 - tx) + soft[y1 * cw + x1] * tx) * ty
                // Etwas mehr Kontrast, blasser Thermodruck wird dunkler
                val v = (g.at(x, y) / l - 0.35f) / 0.57f * 255f
                out[y * w + x] = v.coerceIn(0f, 255f).toInt().toByte()
            }
        }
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
