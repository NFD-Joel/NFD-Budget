package com.xaytag.app.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.telephony.TelephonyManager
import android.util.AtomicFile
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import com.xaytag.app.App
import com.xaytag.app.core.*
import java.io.File
import java.io.IOException
import java.text.DecimalFormatSymbols
import java.time.LocalDate
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val READ_WRITE = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
private val BACKUP = Regex("NFD Budget \\d{4}-\\d\\d-\\d\\d\\.json")
private const val KEEP = 14
private const val PHOTOS = "Receipts"
private const val TRASH_DAYS = 30L

/** Alles in einer Datei, Fotos der Belege daneben. Nur vom Hauptthread benutzen. */
class Store(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val disk = Dispatchers.IO.limitedParallelism(1)
    private val file = AtomicFile(File(context.filesDir, "budget.json"))
    private val photos = File(context.filesDir, "receipts").apply { mkdirs() }
    /** Gehört zu diesem Handy und nicht in die Sicherung. */
    private val state = context.getSharedPreferences("state", Context.MODE_PRIVATE)

    var data by mutableStateOf(load()); private set
    val settings get() = data.settings
    val money get() = Money(Currencies.of(settings.currency).places, settings.comma)
    var backupFolder by mutableStateOf(state.getString("backup", null)?.let(Uri::parse)); private set
    var lastBackup by mutableStateOf(state.getLong("lastBackup", 0)); private set
    var backupError by mutableStateOf<String?>(null); private set
    var backingUp by mutableStateOf(false); private set

    private fun load(): Data {
        val text = try { String(file.readFully(), Charsets.UTF_8) } catch (_: IOException) { return first() }
        return try { readData(Json.read(text)) } catch (e: Exception) {
            // Lieber neu anfangen als abstürzen, aber die kaputte Datei aufheben.
            Log.e("NFD", "Datei unlesbar", e)
            runCatching { File(context.filesDir, "budget.broken.json").writeText(text) }
            first()
        }
    }

    /** Beim ersten Start: Währung aus Mobilfunknetz, SIM oder Region. Dafür braucht es keine Berechtigung. */
    private fun first(): Data {
        val phone = context.getSystemService(TelephonyManager::class.java)
        val country = listOf(runCatching { phone?.networkCountryIso }.getOrNull(), runCatching { phone?.simCountryIso }.getOrNull(), Locale.getDefault().country).firstOrNull { !it.isNullOrBlank() }.orEmpty().uppercase(Locale.ROOT)
        return Data(Settings(currency = Currencies.of(Locale("", country)) ?: "USD", comma = DecimalFormatSymbols.getInstance().decimalSeparator == ','))
    }

    fun change(work: (Data) -> Data) {
        val new = work(data)
        if (new == data) return
        data = new
        state.edit { putLong("changed", System.currentTimeMillis()) }
        scope.launch(disk) { if (data === new) save(Json.write(new.map())) }
        (context as App).let { Widgets.later(it) }
    }
    fun set(work: (Settings) -> Settings) = change { it.copy(settings = work(it.settings)) }

    private fun save(text: String) {
        val out = file.startWrite()
        try { out.write(text.toByteArray()); file.finishWrite(out) } catch (e: IOException) { file.failWrite(out); Log.e("NFD", "Speichern", e) }
    }
    /** Wartet, bis alles auf dem Speicher ist. */
    suspend fun flush() = withContext(disk) {}

    /** Bucht Fälliges und leert alten Papierkorb. */
    fun catchUp() {
        val now = System.currentTimeMillis()
        change { d -> d.copy(entries = d.entries.filter { it.deleted == null || now - it.deleted < TRASH_DAYS * 86_400_000L }).book(LocalDate.now(), now) }
        val used = data.entries.mapNotNullTo(HashSet()) { it.photo }
        scope.launch(disk) { photos.listFiles().orEmpty().filter { it.name !in used && now - it.lastModified() > 86_400_000L }.forEach { it.delete() } }
    }

    fun photo(name: String) = File(photos, name)
    suspend fun keepPhoto(name: String, jpeg: ByteArray) = withContext(disk) { photo(name).writeBytes(jpeg) }

    // Sicherung

    fun chooseBackup(uri: Uri?) {
        val resolver = context.contentResolver
        backupFolder?.takeIf { it != uri }?.let { runCatching { resolver.releasePersistableUriPermission(it, READ_WRITE) } }
        if (uri != null) runCatching { resolver.takePersistableUriPermission(uri, READ_WRITE) }
        backupFolder = uri; backupError = null; lastBackup = 0
        state.edit { putString("backup", uri?.toString()); remove("lastBackup") }
        if (uri != null) backup(true)
    }

    fun backup(force: Boolean = false) {
        val folder = backupFolder ?: return
        if (backingUp || !force && backupError == null && lastBackup >= state.getLong("changed", 0)) return
        backingUp = true
        val time = System.currentTimeMillis()
        val now = data
        scope.launch {
            backupError = withContext(disk) {
                try {
                    val tree = SafTree(context, folder)
                    tree.write(listOf("NFD Budget ${LocalDate.now()}.json"), Json.write(now.map()).toByteArray())
                    val there = tree.list(listOf(PHOTOS)).mapTo(HashSet()) { it.name }
                    now.entries.mapNotNull { it.photo }.filter { it !in there }.forEach { n -> photo(n).takeIf { it.exists() }?.let { tree.write(listOf(PHOTOS, n), it.readBytes()) } }
                    tree.list(emptyList()).filter { !it.dir && BACKUP.matches(it.name) }.map { it.name }.sortedDescending().drop(KEEP).forEach { tree.delete(listOf(it)) }
                    null
                } catch (e: Exception) { e.message ?: "The backup folder can't be written" }
            }
            backingUp = false
            if (backupError == null) { lastBackup = time; state.edit { putLong("lastBackup", time) } }
        }
    }

    /** Aus einem Ordner die neueste Sicherung samt Fotos. Fügt hinzu, was fehlt. */
    suspend fun restore(folder: Uri): String {
        val (text, tree) = withContext(disk) {
            val t = SafTree(context, folder)
            val name = t.list(emptyList()).filter { !it.dir && BACKUP.matches(it.name) }.maxByOrNull { it.name }?.name ?: throw IOException("No backup of NFD Budget in this folder")
            String(t.read(listOf(name)), Charsets.UTF_8) to t
        }
        val map = runCatching { Json.read(text) as Map<*, *> }.getOrNull()?.takeIf { it["app"] == "NFD Budget" } ?: throw IOException("This is not a backup of NFD Budget")
        val old = data
        change { it.merge(readData(map)) }
        withContext(disk) {
            val there = tree.list(listOf(PHOTOS)).mapTo(HashSet()) { it.name }
            data.entries.mapNotNull { it.photo }.filter { it in there && !photo(it).exists() }.forEach { n -> runCatching { photo(n).writeBytes(tree.read(listOf(PHOTOS, n))) } }
        }
        return if (data == old) "Everything was already here" else "Restored ${plural(data.entries.size - old.entries.size, "entry", "entries")}"
    }
}

fun plural(n: Int, one: String, many: String = one + "s") = "$n ${if (n == 1) one else many}"
