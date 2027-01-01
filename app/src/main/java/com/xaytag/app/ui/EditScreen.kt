package com.xaytag.app.ui

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xaytag.app.R
import com.xaytag.app.core.*
import com.xaytag.app.data.plural
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun EditScreen(model: BudgetModel, s: Screen.Edit) {
    var photo by remember { mutableStateOf(false) }
    if (s.at == null) PartsView(model, s) { photo = true } else PartView(model, s, s.at!!) { photo = true }
    if (photo) { Photo(model, s) { photo = false }; BackHandler { photo = false } }
}

private fun Kind.word() = when (this) { Kind.EXPENSE -> "expense"; Kind.INCOME -> "income"; Kind.TRANSFER -> "transfer"; Kind.SETTLE -> "payment" }

/** Tag, Konto und wer bezahlt hat. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun About(model: BudgetModel, s: Screen.Edit, more: @Composable () -> Unit = {}) {
    val d = model.store.data; val e = s.draft
    var date by remember { mutableStateOf(false) }; var account by remember { mutableStateOf(false) }; var to by remember { mutableStateOf(false) }; var payer by remember { mutableStateOf(false) }
    fun name(id: String?) = d.accounts.firstOrNull { it.id == id }?.name ?: "Choose"
    FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Soft(day(e.day), Modifier.semantics { contentDescription = "Day: ${day(e.day)}" }, icon = R.drawable.calendar) { date = true }
        if (e.payer == ME || e.kind != Kind.EXPENSE) Soft(if (e.kind == Kind.TRANSFER) "From ${name(e.account)}" else name(e.account), icon = R.drawable.wallet) { account = true }
        if (e.kind == Kind.TRANSFER) Soft("To ${name(e.to)}", icon = R.drawable.swap) { to = true }
        if (e.kind == Kind.EXPENSE && d.settings.shared && d.flat.isNotEmpty()) Soft(if (e.payer == ME) "You paid" else "${d.person(e.payer)} paid", icon = R.drawable.person, active = e.payer != ME) { payer = true }
        more()
    }
    if (date) PickDate(e.day, onDismiss = { date = false }) { x -> model.set(s) { it.copy(day = x) } }
    if (account) Choice("Account", d.accounts.map { it.id to it.name }, e.account, { account = false }) { x -> model.set(s) { it.copy(account = x) } }
    if (to) Choice("To account", d.accounts.map { it.id to it.name }, e.to, { to = false }) { x -> model.set(s) { it.copy(to = x) } }
    if (payer) Choice("Who paid?", (listOf(ME) + d.flat.map { it.id }).map { it to d.person(it) }, e.payer, { payer = false }) { x -> model.set(s) { v -> v.copy(payer = x, parts = if (x != ME) v.parts.map { it.copy(split = it.split ?: model.everyone()) } else v.parts) } }
}

/** Ein Betrag mit Kategorie. Bei einem einfachen Eintrag ist das schon alles. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PartView(model: BudgetModel, s: Screen.Edit, n: Int, photo: () -> Unit) {
    val e = s.draft; val p = e.parts.getOrNull(n) ?: return LaunchedEffect(Unit) { s.at = null }
    val d = model.store.data; val colors = MaterialTheme.colorScheme; val m = model.store.money; val single = e.parts.size == 1 && !s.spoken
    val focus = LocalFocusManager.current; val pickers = LocalPickers.current
    val typing = WindowInsets.isImeVisible
    var pick by remember { mutableStateOf(false) }; var split by remember { mutableStateOf(false) }; var foreign by remember { mutableStateOf(false) }
    val f = Format(m.comma)
    val shown = if (s.typed.done || s.typed.text.isEmpty()) m.show(p.amount) else f.dress(s.typed.text)
    KeyLayout(4, 0, if (typing) 0.dp else 56.dp, Modifier.navigationBarsPadding().imePadding(), header = {
        BackHeader(if (!single) "Item" else if (s.new) "New ${e.kind.word()}" else "Edit ${e.kind.word()}", if (!single) e.title.ifEmpty { if (s.spoken) null else "Receipt" } else null, model::back) {
            if (single && !s.new) IconButton({ model.delete(setOf(e.id)) }) { Icon(painterResource(R.drawable.trash), "Delete") }
            if (e.parts.size > 1) IconButton({ model.removePart(s, n) }) { Icon(painterResource(R.drawable.trash), "Remove item") }
            TextButton({ focus.clearFocus(); model.save(s) }) { Text(if (single) "Save" else "Done") }
        }
    }, top = {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(12.dp, 0.dp, 12.dp, 10.dp), Arrangement.spacedBy(9.dp)) {
            if (single && s.new) Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) { listOf(Kind.EXPENSE to "Expense", Kind.INCOME to "Income", Kind.TRANSFER to "Transfer").forEach { (k, t) -> Soft(t, active = e.kind == k) { model.set(s) { it.copy(kind = k, payer = ME) } } } }
            Row(Modifier.fillMaxWidth().padding(8.dp, 0.dp), Arrangement.End, Alignment.Bottom) {
                Text(shown, Modifier.weight(1f).semantics { contentDescription = "Amount $shown" }, color = if (p.amount == 0L && s.typed.text.isEmpty()) colors.outline else if (s.typed.done) colors.primary else colors.onSurface, fontSize = if (shown.length > 12) 32.sp else 48.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, style = DIGITS, maxLines = 1)
                TextButton({ foreign = true }) { Text(d.settings.currency, Modifier.semantics { contentDescription = "Other currency" }) }
            }
            if (!s.typed.done && s.typed.text.any { it in "+−×" }) Small("= ${m.show(p.amount)}", Modifier.align(Alignment.End).padding(end = 12.dp))
            if (p.detail.isNotEmpty()) Small(p.detail, Modifier.align(Alignment.End).padding(end = 12.dp))
            if (e.foreign.isNotEmpty()) Small(e.foreign, Modifier.align(Alignment.End).padding(end = 12.dp))
            Card { TextField(if (e.kind == Kind.EXPENSE) p.name else e.title, { t -> if (e.kind == Kind.EXPENSE) model.name(s, n, t.take(100)) else model.set(s) { it.copy(title = t.take(100)) } }, Modifier.fillMaxWidth(), placeholder = { Text(if (e.kind == Kind.EXPENSE) "What was it?" else "Note") }, singleLine = true, keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }), colors = plainField(), textStyle = MaterialTheme.typography.titleMedium) }
            if (e.kind == Kind.EXPENSE) {
                val top = d.top(p.category)
                val often = remember(d.entries.size) { d.live.takeLast(200).flatMap { x -> x.parts.mapNotNull { d.top(it.category)?.id } }.groupingBy { it }.eachCount() }
                val tops = d.categories.filter { it.parent == null }.sortedByDescending { often[it.id] ?: 0 }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    // Gewählte Oberkategorie mit ihren Unterkategorien, sonst die häufigsten
                    if (top != null) {
                        Soft(top.name, active = p.category == top.id, dot = colorOf(d, top.id)) { model.category(s, n, top.id) }
                        d.children(top.id).forEach { c -> Soft(c.name, active = p.category == c.id) { model.category(s, n, c.id) } }
                        Soft("Other…") { pick = true }
                    } else { tops.take(8).forEach { c -> Soft(c.name, dot = colorOf(d, c.id)) { model.category(s, n, c.id) } }; Soft("More…") { pick = true } }
                }
            }
            About(model, s) { if (e.kind == Kind.EXPENSE && d.settings.shared && d.flat.isNotEmpty()) Soft("Shared", active = p.split != null, icon = R.drawable.house) { model.share(s, n) } }
            if (p.split != null) Card { Line(R.drawable.split, d.who(p.split, p.amount, m::show), "Tap to change who pays how much", onClick = { split = true }) }
            if (single && s.new && s.jpeg == null && e.kind == Kind.EXPENSE && p.amount == 0L) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(7.dp)) {
                Soft("Speak", Modifier.weight(1.25f), icon = R.drawable.mic) { pickers.speak() }; Soft("Photo", Modifier.weight(1.25f), icon = R.drawable.scan) { pickers.camera() }; Soft("Gallery", Modifier.weight(1f)) { pickers.gallery() }; Soft("PDF", Modifier.weight(0.7f)) { pickers.file() }
            }
            if (single && (s.jpeg != null || e.photo != null)) Card { Line(R.drawable.scan, "Receipt photo", onClick = photo) }
            if (single && e.kind == Kind.EXPENSE && p.amount != 0L) Card { Line(R.drawable.plus, "Split into several items", onClick = { model.addPart(s) }) }
            if (single) Card { TextField(e.note, { t -> model.set(s) { it.copy(note = t.take(5000)) } }, Modifier.fillMaxWidth(), placeholder = { Text("More notes") }, colors = plainField()) }
        }
    }) { big, _ -> if (!typing) NumberKeys(if (m.places == 0) null else f.point, big, Key(if (single) "Save" else "Done", Look.MAIN, name = "Save amount") { model.save(s) }) { model.key(s, it) } }
    if (pick) CategoryPicker(model, p.category, { pick = false }) { model.category(s, n, it) }
    if (split) SplitDialog(model, p.amount, p.split, { split = false }) { x -> model.part(s, n) { it.copy(split = x) } }
    if (foreign) ForeignDialog(model, { foreign = false }) { v, text -> model.part(s, n) { it.copy(amount = v) }; model.set(s) { it.copy(foreign = text) }; s.typed = Input(m.plain(v), done = true) }
}

/** Ein Bon mit mehreren Posten. */
@Composable
private fun PartsView(model: BudgetModel, s: Screen.Edit, photo: () -> Unit) {
    val e = s.draft; val d = model.store.data; val colors = MaterialTheme.colorScheme
    var pick by remember { mutableStateOf<Int?>(null) }; var name by remember { mutableStateOf(false) }
    val total = s.receipt?.total; val off = if (total != null) total - e.total else 0
    Column(Modifier.fillMaxSize()) {
        BackHeader(e.title.ifEmpty { if (s.spoken) "What I heard" else "Receipt" }, if (s.spoken && e.parts.size > 1) "${e.parts.size} entries" else plural(e.parts.size, "item"), model::back) {
            if (!s.new) IconButton({ model.delete(setOf(e.id)) }) { Icon(painterResource(R.drawable.trash), "Delete") }
            if (!s.spoken) IconButton({ name = true }) { Icon(painterResource(R.drawable.edit), "Rename") }
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(12.dp, 0.dp, 12.dp, 16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            item { About(model, s) { if (s.jpeg != null || e.photo != null) Soft("Photo", icon = R.drawable.scan, onClick = photo) } }
            if (total != null) item {
                Card {
                    if (off == 0L) Line(R.drawable.check, "${model.money(total)} matches the total", if (s.new) "Tap an item to change it. The app remembers." else null)
                    else Column(Modifier.padding(16.dp, 14.dp)) {
                        Text("The total says ${model.money(total)}, the items add up to ${model.money(e.total)}", color = colors.error, style = MaterialTheme.typography.titleMedium)
                        Small("Something was misread or is missing. Compare with the receipt.", Modifier.padding(top = 2.dp, bottom = 10.dp))
                        Soft("Add the missing ${model.money(off)}") { model.set(s) { it.copy(parts = it.parts + Part(if (off < 0) "Discount" else "Other items", off)) } }
                    }
                }
            }
            itemsIndexed(e.parts) { n, p ->
                Card(Modifier.clickable { model.openPart(s, n) }) {
                    Column(Modifier.padding(16.dp, 11.dp)) {
                        Row {
                            Column(Modifier.weight(1f)) { Text(p.name.ifEmpty { "Item ${n + 1}" }, style = MaterialTheme.typography.titleMedium); Small(if (p.split != null) d.who(p.split, p.amount, model::money) else if (s.spoken) "“${p.raw}”".takeIf { p.raw.isNotEmpty() }.orEmpty() else listOf(p.detail, p.raw).filter { it.isNotEmpty() }.joinToString("  ·  ").ifEmpty { "Only you" }) }
                            Text(model.money(p.amount), style = MaterialTheme.typography.titleMedium.merge(DIGITS))
                        }
                        if (p in s.doubts) Small(if (p.amount == 0L) "The amount is missing" else if (p.name.isEmpty()) "What was it?" else "Not sure, please check", Modifier.padding(top = 3.dp), colors.error)
                        Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(7.dp)) {
                            Soft(d.label(p.category), Modifier.weight(1f, false).semantics { contentDescription = "Category of ${p.name}: ${d.label(p.category)}" }, dot = colorOf(d, p.category)) { pick = n }
                            if (d.settings.shared && d.flat.isNotEmpty()) Soft("Shared", Modifier.semantics { contentDescription = "Share ${p.name}" }, active = p.split != null, icon = R.drawable.house) { model.share(s, n) }
                        }
                    }
                }
            }
            item {
                Card {
                    Row(Modifier.padding(16.dp, 12.dp, 16.dp, 2.dp)) { Text("Total", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium); Text(model.money(e.total), style = MaterialTheme.typography.titleMedium.merge(DIGITS)) }
                    if (e.mine() != e.total) Row(Modifier.padding(16.dp, 2.dp)) { Small("Counts in your budget", Modifier.weight(1f)); Text(model.money(e.mine()), color = colors.primary, style = MaterialTheme.typography.titleMedium.merge(DIGITS)) }
                    Spacer(Modifier.height(10.dp))
                }
            }
            item { Card { TextField(e.note, { t -> model.set(s) { it.copy(note = t.take(5000)) } }, Modifier.fillMaxWidth().imePadding(), placeholder = { Text("Note") }, colors = plainField()) } }
        }
        Actions {
            val pickers = LocalPickers.current
            if (s.new && s.jpeg != null) Action(R.drawable.camera, "Again") { model.screens.remove(s); pickers.camera() }
            if (s.spoken) Action(R.drawable.mic, "Say more") { pickers.speak() }
            Action(R.drawable.plus, "Add item") { model.addPart(s) }
            if (d.settings.shared && d.flat.isNotEmpty()) Action(R.drawable.house, "All shared") { model.share(s, null) }
            Action(R.drawable.check, "Save", colors.primary) { model.save(s) }
        }
    }
    pick?.let { n -> CategoryPicker(model, e.parts.getOrNull(n)?.category, { pick = null }) { model.category(s, n, it) } }
    if (name) NameDialog("Name", e.title, "Save", onDismiss = { name = false }) { t -> model.set(s) { it.copy(title = t.take(100)) } }
}

/** Das Foto des Belegs groß, mit Zoom. Runterwischen schließt. */
@Composable
private fun Photo(model: BudgetModel, s: Screen.Edit, close: () -> Unit) {
    val picture by produceState<android.graphics.Bitmap?>(null) { value = withContext(Dispatchers.IO) { runCatching { s.jpeg?.let { BitmapFactory.decodeByteArray(it, 0, it.size) } ?: BitmapFactory.decodeFile(model.store.photo(s.draft.photo!!).path) }.getOrNull() } }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box { ZoomBox(close, Modifier.fillMaxSize()) { picture?.let { Image(it.asImageBitmap(), "Receipt photo", Modifier.fillMaxSize(), contentScale = ContentScale.Fit) } }
            IconButton(close, Modifier.statusBarsPadding().padding(6.dp)) { Icon(painterResource(R.drawable.back), "Close photo") } }
    }
}

/** Betrag in einer anderen Währung. Den Kurs merkt sich die App, ins Internet geht sie dafür nicht. */
@Composable
private fun ForeignDialog(model: BudgetModel, onDismiss: () -> Unit, onDone: (Long, String) -> Unit) {
    val st = model.store.settings; val m = model.store.money
    val codes = (st.rates.keys + listOf("USD", "EUR", "BRL", "ARS", "PYG")).distinct().filter { it != st.currency }
    var code by remember { mutableStateOf(codes.first()) }
    fun start(c: String) = st.rates[c].orEmpty().replace('.', if (st.comma) ',' else '.')
    var amount by remember { mutableStateOf("") }; var rate by remember { mutableStateOf(start(code)) }
    val a = typed(amount, st.comma); val r = typed(rate, st.comma)?.takeIf { it.signum() > 0 }
    val sum = if (a != null && r != null) runCatching { m.read(a.multiply(r)) }.getOrNull() else null
    AlertDialog(
        onDismiss, title = { Text("Other currency") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { codes.take(4).forEach { c -> Soft(c, active = c == code) { code = c; rate = start(c) } } }
                OutlinedTextField(amount, { amount = it }, Modifier.fillMaxWidth(), label = { Text("Amount") }, suffix = { Text(code) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal))
                OutlinedTextField(rate, { rate = it }, Modifier.fillMaxWidth(), label = { Text("1 $code is") }, suffix = { Text(st.currency) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal))
                Small(if (sum == null) "NFD Calculator shows today's rate." else "= ${m.show(sum)} ${st.currency}")
            }
        },
        confirmButton = { TextButton({ onDismiss(); model.store.set { it.copy(rates = it.rates + (code to r!!.stripTrailingZeros().toPlainString())) }; onDone(sum!!, "${Format(st.comma).show(a!!)} $code at ${Format(st.comma).show(r!!)}") }, enabled = sum != null && sum > 0) { Text("Use") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}
