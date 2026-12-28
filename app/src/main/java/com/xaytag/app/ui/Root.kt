package com.xaytag.app.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.xaytag.app.LocalAccents
import com.xaytag.app.R
import com.xaytag.app.core.Data
import com.xaytag.app.data.Unlock

/** Soll das Handy beim Tippen kurz antworten? */
val LocalTouch = staticCompositionLocalOf { true }
val LocalColorful = staticCompositionLocalOf { true }

/** Kamera und Dateiauswahl, von überall erreichbar. */
class Pickers(val camera: () -> Unit, val gallery: () -> Unit, val file: () -> Unit, val speak: () -> Unit)
val LocalPickers = staticCompositionLocalOf<Pickers> { error("Pickers") }

@Composable
fun Root(model: BudgetModel) {
    val snack = remember { SnackbarHostState() }
    val message = model.message
    LaunchedEffect(message) {
        if (message == null) return@LaunchedEffect
        val result = snack.showSnackbar(message.text, message.action.takeIf { message.undo != null }, duration = SnackbarDuration.Short)
        if (result == SnackbarResult.ActionPerformed) message.undo?.invoke()
        if (model.message === message) model.message = null
    }
    val pickers = rememberPickers(model)
    LaunchedEffect(model.want, model.open) { val want = model.want; if (want != null && model.open) { model.want = null; if (want == BudgetModel.Want.SPEAK) pickers.speak() else pickers.camera() } }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground, LocalTouch provides model.store.settings.vibrate, LocalColorful provides model.store.settings.accents, LocalPickers provides pickers) {
            if (!model.open) Locked(model)
            else when (val s = model.screen) {
                is Screen.Edit -> key(s) { EditScreen(model, s) }
                is Screen.OfCategory -> CategoryScreen(model, s)
                Screen.Categories -> CategoriesScreen(model)
                is Screen.EditFixed -> key(s) { FixedScreen(model, s) }
                is Screen.EditGoal -> key(s) { GoalScreen(model, s) }
                is Screen.OfPerson -> PersonScreen(model, s)
                Screen.Salary -> SalaryScreen(model)
                Screen.Settings -> SettingsScreen(model)
                Screen.Trash -> TrashScreen(model)
                null -> Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f)) { when (model.tab) { Tab.MONTH -> MonthTab(model); Tab.ENTRIES -> EntriesTab(model); Tab.SHARED -> SharedTab(model); Tab.PLAN -> PlanTab(model); Tab.REPORTS -> ReportsTab(model) } }
                    // Beide Leisten sind gleich hoch, damit beim Auswählen nichts verrutscht.
                    if (model.selected.isEmpty()) Actions { model.tabs().forEach { t -> Action(t.icon, t.label, if (t == model.tab) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, t == model.tab) { model.show(t) } } }
                    else Selection(model)
                }
            }
        }
        BackHandler(model.open && (model.screens.isNotEmpty() || model.selected.isNotEmpty() || model.shown != null || model.tab != Tab.MONTH), model::back)
        // Beim Eintragen oben, damit die Tasten frei bleiben
        if ((model.screen as? Screen.Edit)?.at != null) SnackbarHost(snack, Modifier.align(Alignment.TopCenter).statusBarsPadding()) else SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding().padding(bottom = 76.dp))
        if (model.needVoice) {
            val context = LocalContext.current
            AlertDialog({ model.needVoice = false }, title = { Text("NFD Voice is missing") }, text = { Text("It turns speech into text on this phone, without internet. Add it in Obtainium like the other NFD apps. Everything else here works without it.") },
                confirmButton = { TextButton({ model.needVoice = false; context.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("NFD Voice", "https://github.com/NFD-Joel/NFD-Voice")); model.message = Message("Address copied, paste it in Obtainium") }) { Text("Copy address") } },
                dismissButton = { TextButton({ model.needVoice = false }) { Text("Not now") } })
        }
        if (model.reading) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)).clickable(enabled = false) {}, Alignment.Center) {
            Column(Modifier.clip(RoundedCornerShape(26.dp)).background(MaterialTheme.colorScheme.surfaceContainerLow).padding(34.dp, 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(); Text("Reading the receipt…", Modifier.padding(top = 16.dp), style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

@Composable
private fun rememberPickers(model: BudgetModel): Pickers {
    val photo = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { if (it.resultCode == Activity.RESULT_OK) model.captured() }
    val picture = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { if (it != null) model.scan(it) }
    val file = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) model.scan(it) }
    fun open(what: String, work: () -> Unit) { model.outside = true; runCatching(work).onFailure { model.outside = false; model.message = Message("No $what app found") } }
    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r -> if (r.resultCode == Activity.RESULT_OK) r.data?.getStringExtra("result")?.let(model::heard) }
    return remember(model) {
        Pickers(
            { open("camera") { photo.launch(Intent(MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT, model.capture()).addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)) } },
            { open("gallery") { picture.launch("image/*") } }, { open("file") { file.launch(arrayOf("application/pdf", "image/*")) } },
            {
                model.outside = true
                runCatching { voice.launch(Intent("com.xaytag.voice.LISTEN").setPackage("com.xaytag.voice").putExtra("title", "What did you spend?").putExtra("words", model.hints())) }.onFailure { model.outside = false; model.needVoice = true }
            },
        )
    }
}

@Composable
private fun Locked(model: BudgetModel) {
    val context = LocalContext.current
    var asked by remember { mutableStateOf(false) }
    fun ask() { asked = true; (context as? Activity)?.let { a -> Unlock.ask(a, "Unlock NFD Budget") { ok, why -> if (ok) model.unlocked() else if (why != null) model.message = Message(why) } } }
    // Fragt einmal von selbst. Nach einem Abbruch nur noch über den Knopf, sonst käme die Abfrage endlos wieder.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { if (!asked) ask() }
    Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
        Icon(painterResource(R.drawable.lock), null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
        Text("NFD Budget is locked", Modifier.padding(20.dp), style = MaterialTheme.typography.titleLarge)
        Button(::ask, colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)) { Text("Unlock") }
    }
}

@Composable
private fun Selection(model: BudgetModel) = Actions {
    val ids = model.selected
    var pick by remember { mutableStateOf(false) }
    Action(R.drawable.close, "${ids.size} selected", MaterialTheme.colorScheme.primary) { model.selected = emptySet() }
    Action(R.drawable.tag, "Category") { pick = true }
    if (model.store.settings.shared) Action(R.drawable.house, "Shared") { model.shareAll(ids) }
    Action(R.drawable.trash, "Delete", MaterialTheme.colorScheme.error) { model.delete(ids) }
    if (pick) CategoryPicker(model, null, { pick = false }) { model.recategorize(ids, it) }
}

// Kleine Bausteine


@Composable
fun MainHeader(model: BudgetModel, title: String, sub: String, onTitle: (() -> Unit)? = null, more: @Composable RowScope.() -> Unit = {}) = Header(title, sub, onTitle) { more(); IconButton({ model.go(Screen.Settings) }) { Icon(painterResource(R.drawable.settings), "Settings") } }

@Composable
fun colorOf(d: Data, id: String?): Color = if (!LocalColorful.current) MaterialTheme.colorScheme.outline else d.top(id)?.let { LocalAccents.current.line(it.color) } ?: MaterialTheme.colorScheme.outline

@Composable
fun Dot(color: Color, modifier: Modifier = Modifier) = Box(modifier.size(10.dp).background(color, CircleShape))

@Composable
fun Bar(part: Float, color: Color, modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().height(5.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)) { Box(Modifier.fillMaxWidth(part.coerceIn(if (part > 0) 0.015f else 0f, 1f)).fillMaxHeight().background(color, CircleShape)) }

@Composable
fun Plus(name: String, modifier: Modifier = Modifier, icon: Int = R.drawable.plus, soft: Boolean = false, onClick: () -> Unit) = Box(
    modifier.size(60.dp).clip(RoundedCornerShape(21.dp)).background(if (soft) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.primaryContainer).clickable(onClick = onClick).semantics { contentDescription = name }, Alignment.Center,
) { Icon(painterResource(icon), null, Modifier.size(28.dp), tint = if (soft) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onPrimaryContainer) }

/** Fläche einer Zeile, gewählt mit etwas Blau. */
@Composable
fun rowColor(on: Boolean) = MaterialTheme.colorScheme.run { if (on) primary.copy(alpha = 0.18f).compositeOver(surfaceContainerLow) else surfaceContainerLow }

@Composable
fun Hint(text: String, modifier: Modifier = Modifier) = Text(text, modifier, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
@Composable
fun Small(text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) = Text(text, modifier, color = color, style = MaterialTheme.typography.bodyMedium)

/** Kleiner Knopf, grau, aktiv zartblau. */
@Composable
fun Soft(name: String, modifier: Modifier = Modifier, active: Boolean = false, strong: Boolean = false, dot: Color? = null, icon: Int? = null, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        modifier.heightIn(min = 42.dp).clip(RoundedCornerShape(14.dp)).background(if (strong) c.primaryContainer else if (active) c.primary.copy(alpha = 0.22f).compositeOver(c.surfaceContainerLow) else c.surfaceVariant).clickable(onClick = onClick).semantics { selected = active }.padding(13.dp, 8.dp),
        Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
    ) {
        val ink = if (strong) c.onPrimaryContainer else c.onSurface
        if (dot != null) Dot(dot); if (icon != null) Icon(painterResource(icon), null, Modifier.size(18.dp), tint = if (active) c.primary else ink)
        Text(name, color = ink, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}

@Composable
fun plainField() = Color.Transparent.let { TextFieldDefaults.colors(focusedContainerColor = it, unfocusedContainerColor = it, disabledContainerColor = it, focusedIndicatorColor = it, unfocusedIndicatorColor = it, disabledIndicatorColor = it) }

/** Überschrift mit einem Wert rechts. */
@Composable
fun Title(text: String, end: String = "") = Row(Modifier.fillMaxWidth().padding(8.dp, 14.dp, 8.dp, 8.dp), Arrangement.SpaceBetween) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.titleSmall)
    if (end.isNotEmpty()) Text(end, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium.merge(DIGITS))
}

fun send(context: android.content.Context, model: BudgetModel, intent: Intent, title: String) { model.outside = true; runCatching { context.startActivity(Intent.createChooser(intent, title)) }.onFailure { model.outside = false; model.message = Message("No app found for this") } }
