package com.xaytag.app.ui

import android.Manifest
import android.app.Activity
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.xaytag.app.BuildConfig
import com.xaytag.app.R
import com.xaytag.app.core.*
import com.xaytag.app.data.Currencies
import com.xaytag.app.data.Unlock
import com.xaytag.app.data.plural
import kotlinx.coroutines.launch

private enum class Pref { START, POINT, CURRENCY, LANGUAGE }

private fun ago(time: Long): String {
    val m = ((System.currentTimeMillis() - time) / 60_000).toInt()
    return when { m < 1 -> "just now"; m < 60 -> "${plural(m, "minute")} ago"; m < 1440 -> "${plural(m / 60, "hour")} ago"; else -> "${plural(m / 1440, "day")} ago" }
}

@Composable
private fun Toggle(icon: Int?, title: String, sub: String?, on: Boolean, change: (Boolean) -> Unit) = Line(icon, title, sub, Modifier.toggleable(on, role = Role.Switch, onValueChange = change)) { Switch(on, null, Modifier.padding(start = 12.dp)) }

@Composable
fun SettingsScreen(model: BudgetModel) {
    val store = model.store; val s = store.settings; val d = store.data; val context = LocalContext.current; val scope = rememberCoroutineScope()
    var pick by remember { mutableStateOf<Pref?>(null) }; var stop by remember { mutableStateOf(false) }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { if (it != null) store.chooseBackup(it) }
    val old = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { if (it != null) model.restore(it) }
    val notes = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (!ok) model.message = Message("Allow notifications in Android's settings to be reminded") }
    fun open(launch: () -> Unit) { model.outside = true; runCatching(launch).onFailure { model.message = Message("Android's file picker is not available") } }
    val points = listOf(false to "1,234.5", true to "1.234,5")
    Column(Modifier.fillMaxSize()) {
        BackHeader("Settings", null, model::back)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(12.dp, 0.dp, 12.dp, 80.dp)) {
            item { SectionTitle("Budget") }
            item {
                Card {
                    Line(R.drawable.wallet, "Salary and month", if (s.salary != null) "${model.money(s.salary)}, " + (if (s.bySalary) "month starts when it arrives" else "month starts on day ${s.payDay}") else "Not set yet", onClick = { model.go(Screen.Salary) })
                    Toggle(null, "Take the rest into the next month", null, s.carry) { on -> store.set { it.copy(carry = on) } }
                    Line(R.drawable.tag, "Categories", "Add, rename, limits, colors", onClick = { model.go(Screen.Categories) })
                    Line(null, "Currency", Currencies.of(s.currency).let { "${it.code}, ${it.name}" }, onClick = { pick = Pref.CURRENCY })
                    Line(null, "Numbers", points.first { it.first == s.comma }.second, onClick = { pick = Pref.POINT })
                }
            }
            item { SectionTitle("Flat") }
            item { Card { Toggle(R.drawable.house, "Share costs with flatmates", null, s.shared) { on -> store.set { it.copy(shared = on) } }; if (s.shared) Line(null, "Language of the lists for new flatmates", com.xaytag.app.core.LIST_LANGUAGES.firstOrNull { it.first == s.listLanguage }?.second, onClick = { pick = Pref.LANGUAGE }) } }
            item { SectionTitle("Appearance") }
            item {
                Card {
                    Line(null, "Start view", Tab.entries.firstOrNull { it.id == s.start }?.label, onClick = { pick = Pref.START })
                    val icon = rememberAppIcon("com.xaytag.app.MainActivity", "com.xaytag.app.Icon")
                    var now by remember { mutableStateOf(icon.current) }
                    IconPicker("App icon", R.drawable.ic_fg, icon, now) { now = it }
                    Toggle(null, "Color accents", "Small colors for categories", s.accents) { on -> store.set { it.copy(accents = on) } }
                    Toggle(null, "Vibrate on key press", null, s.vibrate) { on -> store.set { it.copy(vibrate = on) } }
                }
            }
            item { SectionTitle("Reminders and lock") }
            item {
                Card {
                    Toggle(R.drawable.bell, "Reminders", "Salary, and bills that are different every time", s.remind) { on -> store.set { it.copy(remind = on) }; if (on && Build.VERSION.SDK_INT >= 33) notes.launch(Manifest.permission.POST_NOTIFICATIONS) }
                    Toggle(R.drawable.lock, "Lock the app", "Fingerprint or phone code. The widget then shows no amounts.", s.lock) { on ->
                        // Auch zum Ausschalten muss man sich ausweisen
                        (context as? Activity)?.let { a -> Unlock.ask(a, if (on) "Lock NFD Budget" else "Turn off the lock") { ok, why -> if (ok) store.set { it.copy(lock = on) } else if (why != null) model.message = Message(why) } }
                    }
                }
            }
            item { SectionTitle("Quick settings tiles") }
            item { TileList { model.message = Message(it) } }
            item { SectionTitle("Backup") }
            item {
                Card {
                    val status = when {
                        store.backupFolder == null -> "Off. Your data is only on this phone."
                        store.backupError != null -> "Problem: ${store.backupError}"
                        store.backingUp -> "Saving…"
                        else -> "${store.backupFolder!!.lastPathSegment?.substringAfter(':').orEmpty().ifEmpty { "Chosen folder" }}. " + if (store.lastBackup > 0) "Last backup ${ago(store.lastBackup)}" else "Not saved yet"
                    }
                    Line(R.drawable.copy, if (store.backupFolder == null) "Choose backup folder" else "Backup folder", status, onClick = { open { folder.launch(null) } })
                    if (store.backupFolder != null) { Line(null, "Back up now", "Also happens every time you leave the app after a change", onClick = { store.backup(true) }); Line(null, "Turn off backup", onClick = { stop = true }) }
                    Line(R.drawable.restore, "Restore", "Choose the folder with the backup. Adds what is missing.", onClick = { open { old.launch(null) } })
                    Line(R.drawable.share, "Export as table", "CSV for Excel or LibreOffice", onClick = { scope.launch { runCatching { model.shareCsv() }.onSuccess { send(context, model, it, "Export") }.onFailure { model.message = Message("The table could not be written") } } })
                    Line(R.drawable.trash, "Trash", plural(d.entries.count { it.deleted != null }, "entry", "entries"), onClick = { model.go(Screen.Trash) })
                }
            }
            item { SectionTitle("About") }
            item { Card { Line(null, "NFD Budget ${BuildConfig.VERSION_NAME}", "No internet, no Google services. Receipts are read on this phone.") } }
        }
    }
    val done = { pick = null }
    when (pick) {
        Pref.START -> Choice("Start view", model.tabs().map { it.id to it.label }, s.start, done) { v -> store.set { it.copy(start = v) } }
        Pref.POINT -> Choice("Numbers", points, s.comma, done) { v -> store.set { it.copy(comma = v) } }
        Pref.LANGUAGE -> Choice("Language of the lists for new flatmates", com.xaytag.app.core.LIST_LANGUAGES, s.listLanguage, done) { v -> store.set { it.copy(listLanguage = v) } }
        Pref.CURRENCY -> if (d.entries.isNotEmpty()) ConfirmDialog("Change the currency?", "There are already entries. Their amounts are not converted, so this only fits before you start.", "Got it", onDismiss = done) {} else Choice("Currency", listOf("PYG", "USD", "EUR", "BRL", "ARS").let { a -> (a + Currencies.all.keys.sorted()).distinct() }.map { it to "$it, ${Currencies.of(it).name}" }, s.currency, done) { v -> store.set { it.copy(currency = v) } }
        null -> {}
    }
    if (stop) ConfirmDialog("Turn off backup?", "The files already in the folder stay there.", "Turn off", onDismiss = { stop = false }) { store.chooseBackup(null) }
}

@Composable
fun CategoriesScreen(model: BudgetModel) {
    val d = model.store.data; val p = d.period(model.today, model.today)
    var add by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        BackHeader("Categories", "Tap one to change it", model::back) { IconButton({ add = true }) { Icon(androidx.compose.ui.res.painterResource(R.drawable.plus), "New category") } }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(12.dp, 0.dp, 12.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            items(d.categories.filter { it.parent == null }, { it.id }) { c -> Card { Line(null, c.name, (d.children(c.id).joinToString { it.name } + c.limit?.let { "\nLimit ${model.money(it)}" }.orEmpty()).trim().ifEmpty { null }, stroke = colorOf(d, c.id), onClick = { model.go(Screen.OfCategory(c.id, p)) }) } }
        }
    }
    if (add) NameDialog("New category", "", "Add", onDismiss = { add = false }) { model.newCategory(it, null) }
}
