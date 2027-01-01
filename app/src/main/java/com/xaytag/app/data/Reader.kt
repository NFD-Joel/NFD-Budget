package com.xaytag.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Log
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.googlecode.tesseract.android.TessBaseAPI
import com.xaytag.app.core.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class Scanned(val receipt: Receipt, /** Verkleinertes Bild zum Aufheben. */ val jpeg: ByteArray, val text: String)

/** Liest Bons ganz auf dem Handy. Es geht nichts ins Internet, die App hat dafür nicht einmal die Erlaubnis. */
object Reader {
    private const val SIZE = 3000

    suspend fun read(context: Context, uri: Uri, places: Int): Scanned = withContext(Dispatchers.IO) {
        val type = context.contentResolver.getType(uri).orEmpty()
        val pages = if (type == "application/pdf" || uri.path.orEmpty().endsWith(".pdf", true)) pdf(context, uri) else listOf(picture(context, uri))
        val g = pages.map(::gray)
        val qr = g.firstNotNullOfOrNull(::code)?.let(::readQr)
        val start = System.currentTimeMillis(); val reader = ReceiptReader(places); val texts = ArrayList<String>(); val reads = ArrayList<Receipt>()
        var receipt = reader.settle(emptyList())
        // Mehrmals lesen, jedes Mal anders aufbereitet. Geht die Rechnung auf, reichen ein paar Durchgänge für die Namen.
        recognize(context, g) { text ->
            texts += text; reads += reader.parse(text, qr); receipt = reader.settle(reads, qr != null)
            val time = System.currentTimeMillis() - start
            !(receipt.fits && (texts.size >= 3 || time > 2500) || time > 25_000)
        }
        val text = texts.joinToString("\n\n")
        Log.i("NFD", "Bon gelesen, ${texts.size} Durchgänge, ${System.currentTimeMillis() - start} ms, QR ${qr != null}, passt ${receipt.fits}")
        val out = ByteArrayOutputStream()
        fit(pages[0], 1600).compress(Bitmap.CompressFormat.JPEG, 78, out)
        Scanned(receipt, out.toByteArray(), text)
    }

    private fun picture(context: Context, uri: Uri): Bitmap = try {
        // Dreht nach den Angaben der Kamera gleich mit
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val f = maxOf(info.size.width, info.size.height).toFloat() / SIZE
            if (f > 1) d.setTargetSize((info.size.width / f).toInt().coerceAtLeast(1), (info.size.height / f).toInt().coerceAtLeast(1))
        }
    } catch (e: IOException) { throw IOException("This picture can't be opened") }

    private fun pdf(context: Context, uri: Uri): List<Bitmap> {
        // Der Renderer braucht eine richtige Datei
        val copy = File.createTempFile("bill", ".pdf", context.cacheDir)
        try {
            context.contentResolver.openInputStream(uri)?.use { i -> copy.outputStream().use { i.copyTo(it) } } ?: throw IOException("This file can't be opened")
            ParcelFileDescriptor.open(copy, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                PdfRenderer(fd).use { r ->
                    return (0 until minOf(r.pageCount, 4)).map { n -> r.openPage(n).use { p ->
                        val f = 2400f / maxOf(p.width, p.height)
                        Bitmap.createBitmap((p.width * f).toInt(), (p.height * f).toInt(), Bitmap.Config.ARGB_8888).also { b -> b.eraseColor(Color.WHITE); p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT) }
                    } }
                }
            }
        } catch (e: SecurityException) { throw IOException("This PDF is locked with a password") } finally { copy.delete() }
    }

    private fun fit(b: Bitmap, max: Int): Bitmap { val f = maxOf(b.width, b.height).toFloat() / max; return if (f <= 1) b else Bitmap.createScaledBitmap(b, (b.width / f).toInt(), (b.height / f).toInt(), true) }

    private fun gray(b: Bitmap): Gray {
        val w = b.width; val h = b.height; val px = ByteArray(w * h); val row = IntArray(w)
        for (y in 0 until h) { b.getPixels(row, 0, w, 0, y, w, 1); for (x in 0 until w) { val c = row[x]; px[y * w + x] = (((c shr 16 and 255) * 3 + (c shr 8 and 255) * 6 + (c and 255)) / 10).toByte() } }
        return Gray(w, h, px)
    }

    fun code(g: Gray): String? {
        for (max in listOf(2400, 1200)) {
            val s = Scan.shrink(g, max)
            val source = PlanarYUVLuminanceSource(s.px, s.w, s.h, 0, 0, s.w, s.h, false)
            runCatching { return QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source)), mapOf(DecodeHintType.TRY_HARDER to true, DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE))).text }
        }
        return null
    }

    /** Die Sprachdatei muss als Datei vorliegen. */
    private fun language(context: Context): File {
        val dir = File(context.noBackupFilesDir, "tessdata").apply { mkdirs() }
        val f = File(dir, "spa.traineddata")
        val size = context.assets.openFd("tessdata/spa.traineddata").use { it.length }
        if (f.length() != size) { val t = File(dir, "part"); context.assets.open("tessdata/spa.traineddata").use { i -> t.outputStream().use { i.copyTo(it) } }; if (!t.renameTo(f)) throw IOException("No space left to read receipts") }
        return dir.parentFile!!
    }

    /** Gibt jeden Durchgang an [more]. Gelesen wird, solange das true sagt. */
    private fun recognize(context: Context, pages: List<Gray>, more: (String) -> Boolean) {
        val t = TessBaseAPI()
        if (!t.init(language(context).path, "spa")) throw IOException("The text recognition could not start")
        try {
            t.pageSegMode = TessBaseAPI.PageSegMode.PSM_SINGLE_BLOCK
            val views = pages.map { Scan.views(Scan.shrink(it, 2600)).iterator() }
            while (views.all { it.hasNext() }) {
                val text = views.joinToString("\n") { v ->
                    val g = v.next(); val b = Bitmap.createBitmap(g.w, g.h, Bitmap.Config.ARGB_8888); val row = IntArray(g.w)
                    for (y in 0 until g.h) { for (x in 0 until g.w) { val c = g.at(x, y); row[x] = Color.rgb(c, c, c) }; b.setPixels(row, 0, g.w, 0, y, g.w, 1) }
                    t.setImage(b); t.utF8Text.orEmpty().also { b.recycle() }
                }
                if (!more(text)) return
            }
        } finally { t.recycle() }
    }
}
