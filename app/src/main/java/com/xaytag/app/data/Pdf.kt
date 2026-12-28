package com.xaytag.app.data

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.xaytag.app.R
import com.xaytag.app.core.Sheet
import java.io.OutputStream

/** Die WG-Abrechnung als A4-Seite. */
object Pdf {
    fun write(context: Context, sheet: Sheet, currency: String, out: OutputStream) {
        val normal = context.resources.getFont(R.font.figtree_regular); val bold = context.resources.getFont(R.font.figtree_bold)
        fun paint(size: Float, face: Typeface, c: Int = Color.rgb(32, 33, 36), right: Boolean = false) = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; typeface = face; color = c; if (right) textAlign = Paint.Align.RIGHT }
        val grey = Color.rgb(92, 94, 99); val left = 56f; val right = 539f
        val doc = PdfDocument(); var number = 0; var y = 0f; var page: PdfDocument.Page? = null
        fun fresh() { page?.let(doc::finishPage); number++; page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, number).create()); y = 84f }
        fresh()
        page!!.canvas.drawText(sheet.title, left, y, paint(22f, bold)); y += 40
        val name = paint(13f, normal); val how = paint(10.5f, normal, grey); val sum = paint(13f, normal, right = true); val rule = Paint().apply { color = Color.rgb(218, 218, 221); strokeWidth = 0.8f }
        fun cut(t: String, p: Paint, w: Float) = if (p.measureText(t) <= w) t else t.take(p.breakText(t, true, w - 12, null)) + "…"
        sheet.rows.forEach { (n, h, a) ->
            if (y > 740) fresh()
            page!!.canvas.apply { drawText(cut(n, name, 340f), left, y, name); drawText(a, right, y, sum); if (h.isNotEmpty()) drawText(cut(h, how, 340f), left, y + 14, how) }
            y += if (h.isEmpty()) 22f else 36f
            page!!.canvas.drawLine(left, y - 14, right, y - 14, rule); y += 8
        }
        y += 14
        page!!.canvas.apply { drawText(sheet.totalName, left, y, paint(17f, bold)); drawText("${sheet.total} $currency", right, y, paint(17f, bold, right = true)) }
        doc.finishPage(page); doc.writeTo(out); doc.close()
    }
}
