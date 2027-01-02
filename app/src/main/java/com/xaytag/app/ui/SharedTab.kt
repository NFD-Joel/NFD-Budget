package com.xaytag.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xaytag.app.R
import com.xaytag.app.core.*
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.launch

private val MONTH = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)

@Composable
fun SharedTab(model: BudgetModel) {
    val d = model.store.data; val colors = MaterialTheme.colorScheme
    var add by remember { mutableStateOf(false) }; var pay by remember { mutableStateOf<Person?>(null) }; var enter by remember { mutableStateOf<Fixed?>(null) }
    val owes = d.people.associate { it.id to d.owes(it.id) }
    // Ausgezogene bleiben sichtbar, solange etwas offen ist
    val people = d.people.filter { it.active || owes[it.id] != 0L }
    val sum = people.sumOf { owes[it.id] ?: 0 }
    val month = YearMonth.now(); val missing = model.missing(month)
    val fixed = d.fixed.filter { it.split != null && it.left != 0 }
    val recent = d.live.filter { e -> e.kind == Kind.SETTLE || e.kind == Kind.EXPENSE && e.parts.any { it.split != null } }.sortedWith(compareByDescending<Entry> { it.day }.thenByDescending { it.made }).take(30)
    Box(Modifier.fillMaxSize()) {
        Column {
            MainHeader(model, "Shared", if (d.flat.isEmpty()) "Costs with your flat" else "${d.flat.size + 1} people")
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 96.dp)) {
            item {
                Column(Modifier.padding(horizontal = 12.dp), Arrangement.spacedBy(7.dp)) {
                    if (d.people.isEmpty()) Hint("Add your flatmates. Then you can mark what you bought for the flat, and send everyone a list of what they owe and why.", Modifier.padding(20.dp, 16.dp))
                    else Card {
                        Column(Modifier.padding(20.dp, 16.dp)) {
                            Small(if (sum >= 0) "You get back" else "You owe")
                            Text(model.money(kotlin.math.abs(sum)), Modifier.semantics { contentDescription = "Open ${model.money(sum)}" }, fontSize = 40.sp, fontWeight = FontWeight.Bold, style = DIGITS)
                        }
                    }
                    missing.forEach { f -> Card { Line(R.drawable.bell, "${f.name} is still missing", "Due ${soon(f.next)}. Enter it before you send the lists.", onClick = { enter = f }) } }
                    people.forEach { p ->
                        val o = owes[p.id] ?: 0
                        Card(Modifier.clickable { model.go(Screen.OfPerson(p.id, month)) }) {
                            Column(Modifier.padding(16.dp, 13.dp, 16.dp, 13.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) { Text(p.name, style = MaterialTheme.typography.titleMedium); Small(if (!p.active) "Moved out" else if (o > 0) "owes you" else if (o < 0) "you owe" else "all paid") }
                                    Text(model.money(kotlin.math.abs(o)), Modifier.semantics { contentDescription = "${p.name} ${model.money(o)}" }, color = if (o > 0) colors.primary else colors.onSurface, style = MaterialTheme.typography.titleLarge.merge(DIGITS))
                                }
                                Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(8.dp)) { Soft("List", Modifier.weight(1f).semantics { contentDescription = "List for ${p.name}" }, icon = R.drawable.share) { model.go(Screen.OfPerson(p.id, month)) }; if (o != 0L) Soft("Paid", Modifier.weight(1f).semantics { contentDescription = "${p.name} paid" }, icon = R.drawable.check) { pay = p } }
                            }
                        }
                    }
                    Card { Line(R.drawable.plus, "Add flatmate", onClick = { add = true }) }
                    if (d.flat.isNotEmpty()) {
                        Title("Every month")
                        fixed.forEach { f -> Card { Line(null, f.name, listOf(if (f.amount == null) "different every time" else model.money(f.amount), d.who(f.split, f.amount, model::money)).joinToString(" · "), stroke = colorOf(d, f.category), onClick = { model.go(Screen.EditFixed(f, false)) }) } }
                        Card { Line(R.drawable.plus, "Add rent, electricity, internet…", onClick = { model.newFixed(shared = true) }) }
                        if (recent.isNotEmpty()) Title("Latest")
                    }
                }
            }
            items(recent, { it.id }) { e -> EntryRow(model, e, false, Modifier.padding(12.dp, 0.dp, 12.dp, 6.dp).clickable { model.edit(e) }) }
        }
        }
        if (d.flat.isNotEmpty()) Plus("Add shared expense", Modifier.align(Alignment.BottomEnd).padding(16.dp)) { model.add(shared = true) }
    }
    if (add) NameDialog("New flatmate", "", "Add", onDismiss = { add = false }) { model.addPerson(it) }
    enter?.let { f -> AmountDialog(model, f.name, f.last, onDismiss = { enter = null }) { model.enter(f.id, it) } }
    pay?.let { PayDialog(model, it) { pay = null } }
}

@Composable
private fun PayDialog(model: BudgetModel, p: Person, close: () -> Unit) {
    val d = model.store.data; val o = d.owes(p.id)
    var account by remember { mutableStateOf<Long?>(null) }
    val sum = account
    if (sum == null) AmountDialog(model, if (o >= 0) "${p.name} paid you" else "You paid ${p.name}", kotlin.math.abs(o), "Next", "Change the amount if it was only a part.", stay = true, onDismiss = close) { account = it }
    else Choice("Which account?", d.accounts.map { it.id to it.name }, d.settings.lastAccount, close) { close(); model.settle(p.id, if (o >= 0) sum else -sum, it) }
}

@Composable
fun PersonScreen(model: BudgetModel, s: Screen.OfPerson) {
    val d = model.store.data; val p = d.people.firstOrNull { it.id == s.id } ?: return LaunchedEffect(Unit) { model.back() }
    val colors = MaterialTheme.colorScheme; val context = LocalContext.current; val scope = rememberCoroutineScope()
    val sheet = remember(d, s.month) { model.sheet(p, s.month) }; val missing = model.missing(s.month)
    var pay by remember { mutableStateOf(false) }; var name by remember { mutableStateOf(false) }; var out by remember { mutableStateOf(false) }; var language by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        BackHeader(p.name, null, model::back) { IconButton({ name = true }) { Icon(painterResource(R.drawable.edit), "Rename") }; IconButton({ out = true }) { Icon(painterResource(R.drawable.trash), "Moved out") } }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ s.month = s.month.minusMonths(1) }) { Icon(painterResource(R.drawable.left), "Previous month") }
            Text(s.month.format(MONTH), Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center, style = MaterialTheme.typography.titleMedium)
            IconButton({ s.month = s.month.plusMonths(1) }, enabled = s.month < YearMonth.now().plusMonths(1)) { Icon(painterResource(R.drawable.right), "Next month") }
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(12.dp, 8.dp, 12.dp, 20.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            if (missing.isNotEmpty()) item { Card { Line(R.drawable.bell, missing.joinToString { it.name } + " is still missing", "The list is not complete yet") } }
            item {
                Card {
                    Column(Modifier.padding(18.dp, 16.dp)) {
                        Text(sheet.title, style = MaterialTheme.typography.titleLarge)
                        if (sheet.rows.isEmpty()) Small("Nothing in this month.", Modifier.padding(top = 10.dp))
                        sheet.rows.forEach { (n, how, a) -> Row(Modifier.padding(top = 11.dp)) { Column(Modifier.weight(1f)) { Text(n, style = MaterialTheme.typography.bodyLarge); if (how.isNotEmpty()) Small(how) }; Text(a, Modifier.semantics { contentDescription = "$n: $a" }, style = MaterialTheme.typography.titleMedium.merge(DIGITS)) } }
                        HorizontalDivider(Modifier.padding(vertical = 13.dp), color = colors.outlineVariant)
                        Row(verticalAlignment = Alignment.CenterVertically) { Text(sheet.totalName, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium); Text(sheet.total, Modifier.semantics { contentDescription = "${sheet.totalName}: ${sheet.total}" }, color = colors.primary, style = MaterialTheme.typography.titleLarge.merge(DIGITS)) }
                    }
                }
            }
            item { Card { Line(null, "Language for ${p.name}", LIST_LANGUAGES.firstOrNull { it.first == (p.language ?: d.settings.listLanguage) }?.second, onClick = { language = true }) } }
        }
        Actions {
            Action(R.drawable.share, "Send", colors.primary) { send(context, model, model.shareText(p, s.month), "Send list") }
            Action(R.drawable.file, "PDF") { scope.launch { runCatching { model.sharePdf(p, s.month) }.onSuccess { send(context, model, it, "Send PDF") }.onFailure { model.message = Message("The PDF could not be made") } } }
            if (d.owes(p.id) != 0L) Action(R.drawable.check, "Paid") { pay = true }
        }
    }
    if (pay) PayDialog(model, p) { pay = false }
    if (language) Choice("Language for ${p.name}", LIST_LANGUAGES, p.language ?: d.settings.listLanguage, { language = false }) { x -> model.speak(p, x) }
    if (name) NameDialog("Rename", p.name, "Save", onDismiss = { name = false }) { model.rename(p, it) }
    if (out) ConfirmDialog("${p.name} moved out?", "New costs are no longer shared with ${p.name}. What is still open stays visible.", "Moved out", onDismiss = { out = false }) { model.removePerson(p) }
}
