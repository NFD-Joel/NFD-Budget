package com.xaytag.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xaytag.app.R
import com.xaytag.app.core.*
import com.xaytag.app.data.plural
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val SHORT = DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH)
private val LONG = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.ENGLISH)
private val FULL = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH)
fun Period.label() = "${start.format(SHORT)} – ${end.format(SHORT)}"
fun day(d: LocalDate, today: LocalDate = LocalDate.now()): String = when (d) { today -> "Today"; today.minusDays(1) -> "Yesterday"; today.plusDays(1) -> "Tomorrow"; else -> if (d.year == today.year) d.format(LONG) else d.format(FULL) }

/** Mitten im Satz. */
fun soon(d: LocalDate) = day(d).let { if (it.startsWith("To") || it.startsWith("Yes")) it.lowercase() else it }

@Composable
fun MonthTab(model: BudgetModel) {
    val d = model.store.data; val colors = MaterialTheme.colorScheme; val today = model.today
    val p = model.period; val m = d.month(p, today); val by = d.byCategory(p)
    val pickers = LocalPickers.current
    var amount by remember { mutableStateOf<Fixed?>(null) }
    val list = d.categories.filter { it.parent == null }.map { it to d.spentIn(it, by) }.filter { (c, s) -> c.limit != null || s != 0L || d.children(c.id).any { it.limit != null } }.sortedByDescending { it.second }
    Box(Modifier.fillMaxSize()) {
        Column {
            MainHeader(model, p.label(), if (p.open) "${plural(p.daysLeft(today), "day")} left" else "Past month") {
                IconButton({ model.shown = p.start.minusDays(1) }) { Icon(painterResource(R.drawable.left), "Previous month") }
                if (!p.open) IconButton({ model.shown = p.end.plusDays(1).takeIf { !d.period(it, today).open } }) { Icon(painterResource(R.drawable.right), "Next month") }
            }
            val state = rememberLazyListState()
            // Eine neue Frage oben soll nicht über dem Rand verschwinden
            LaunchedEffect(d.starts, d.fixed, p.start) { if (state.firstVisibleItemIndex <= 2) state.scrollToItem(0) }
            LazyColumn(Modifier.weight(1f), state, contentPadding = PaddingValues(12.dp, 0.dp, 12.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                if (d.settings.salary == null && d.starts.isEmpty()) item {
                    Card(Modifier.clickable { model.go(Screen.Salary) }) { Line(R.drawable.wallet, "Start with your salary", "Then the app knows how much you can spend this month") }
                }
                val due = d.salaryDue()
                if (p.open && d.settings.bySalary && due != null && today >= due.minusDays(5)) item("salary") { SalaryCard(model, m.free) }
                if (p.open) items(d.waiting(today), { "w${it.id}" }) { f ->
                    Card(Modifier.border(2.dp, colors.primary, RoundedCornerShape(22.dp))) {
                        Column(Modifier.padding(18.dp, 14.dp)) {
                            Text("${f.name}: how much was it?", style = MaterialTheme.typography.titleMedium)
                            Small("Due ${soon(f.next)}" + (if (f.last > 0) ", last time ${model.money(f.last)}" else "") + if (f.split != null) ", shared" else "")
                            Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(8.dp)) { Soft("Skip", Modifier.weight(1f)) { model.skip(f.id) }; Soft("Enter amount", Modifier.weight(1f), strong = true) { amount = f } }
                        }
                    }
                }
                item("free") {
                    Card {
                        Column(Modifier.padding(20.dp, 18.dp)) {
                            Small(if (p.open) "Free to spend" else "Left at the end")
                            Text(model.money(m.free), Modifier.semantics { contentDescription = "Free ${model.money(m.free)}" }, color = if (m.free < 0) colors.error else colors.onSurface, fontSize = 44.sp, fontWeight = FontWeight.Bold, style = DIGITS, maxLines = 1)
                            if (p.open) Row { Text(if (m.free < 0) "More spent than you have" else "${model.money(m.perDay(today))} a day", color = if (m.free < 0) colors.error else colors.primary, style = MaterialTheme.typography.titleSmall); if (m.free >= 0) Small(if (d.settings.bySalary) " until your next salary" else " until the month ends") }
                            HorizontalDivider(Modifier.padding(top = 14.dp, bottom = 12.dp), color = colors.outlineVariant)
                            val cells = listOf("Income" to m.income, "Fixed" to m.fixed, "Saving" to m.saved, "Spent" to m.spent)
                            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { cells.forEach { (n, v) -> Column { Small(n); Text(model.money(v), Modifier.semantics { contentDescription = "$n ${model.money(v)}" }, style = MaterialTheme.typography.titleSmall.merge(DIGITS), maxLines = 1) } } }
                            if (m.carried != 0L) Small("${model.money(m.carried)} from last month is included", Modifier.padding(top = 10.dp))
                            if (m.upcoming > 0) Small("${model.money(m.upcoming)} of the fixed costs is still to come", Modifier.padding(top = if (m.carried != 0L) 0.dp else 10.dp))
                        }
                    }
                }
                item("t") { Title("Categories") }
                if (list.isEmpty()) item("none") { Hint("Nothing spent yet. Tap the plus to add an expense, say it, or take a photo of a receipt.", Modifier.fillMaxWidth().padding(24.dp, 16.dp)) }
                items(list, { it.first.id }) { (c, s) -> CategoryCard(model, c, s, list.maxOf { it.second }) { model.go(Screen.OfCategory(c.id, p)) } }
                (by[null] ?: 0L).let { s -> if (s != 0L) item("no") { Card { Row(Modifier.padding(16.dp, 14.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Dot(colors.outline); Text("No category", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium); Text(model.money(s), style = MaterialTheme.typography.titleMedium.merge(DIGITS)) } } } }
            }
        }
        Row(Modifier.align(Alignment.BottomEnd).padding(16.dp), Arrangement.spacedBy(10.dp)) { Plus("Speak", icon = R.drawable.mic, soft = true) { pickers.speak() }; Plus("Scan receipt", icon = R.drawable.scan, soft = true) { pickers.camera() }; Plus("Add expense") { model.add() } }
    }
    amount?.let { f -> AmountDialog(model, f.name, f.last, onDismiss = { amount = null }) { model.enter(f.id, it) } }
}

@Composable
fun CategoryCard(model: BudgetModel, c: Category, spent: Long, most: Long, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme; val limit = c.limit
    val color = if (limit != null && spent > limit) colors.error else colorOf(model.store.data, c.id)
    Card(Modifier.clickable(onClick = onClick)) {
        Column(Modifier.padding(16.dp, 12.dp)) {
            Row(Modifier.padding(bottom = 9.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                if (c.parent == null) Dot(color)
                Text(c.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1)
                Text(model.money(if (limit != null) limit - spent else spent), color = if (limit != null && spent > limit) colors.error else colors.onSurface, style = MaterialTheme.typography.titleMedium.merge(DIGITS))
            }
            Bar(if (limit != null) spent.toFloat() / limit else if (most > 0) spent.toFloat() / most else 0f, color)
            if (limit != null) Row(Modifier.fillMaxWidth().padding(top = 5.dp), Arrangement.SpaceBetween) { Small("${model.money(spent)} of ${model.money(limit)}"); Small(if (spent > limit) "over" else "left") }
        }
    }
}

@Composable
private fun SalaryCard(model: BudgetModel, free: Long) {
    val d = model.store.data; val colors = MaterialTheme.colorScheme
    var ask by remember { mutableStateOf(false) }; var date by remember { mutableStateOf(false) }
    var on by remember { mutableStateOf(model.today) }
    var goal by remember { mutableStateOf<String?>(null) }
    val goals = d.goals
    Card(Modifier.border(2.dp, colors.primary, RoundedCornerShape(22.dp))) {
        Column(Modifier.padding(18.dp, 16.dp)) {
            Text("Did your salary arrive?", style = MaterialTheme.typography.titleLarge)
            Small("Your new month starts on the day it arrives. If it comes later, this month simply gets longer.", Modifier.padding(top = 4.dp))
            if (free > 0 && goals.isNotEmpty()) {
                Small("What happens to the ${model.money(free)} left over?", Modifier.padding(top = 12.dp, bottom = 6.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { Soft("Take it into the new month", active = goal == null) { goal = null }; goals.take(4).forEach { g -> Soft("Put it into ${g.name}", active = goal == g.id) { goal = g.id } } }
            }
            Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(8.dp)) { Soft("Another day", Modifier.weight(1f)) { date = true }; Soft("Yes, today", Modifier.weight(1f), strong = true) { on = model.today; ask = true } }
        }
    }
    if (date) PickDate(model.today, onDismiss = { date = false }) { if (it <= model.today && it > (d.starts.max())) { on = it; ask = true } else model.message = Message("Choose a day since the last salary, up to today") }
    if (ask) AmountDialog(model, "Salary", d.settings.salary, "Start new month", "Arrived ${soon(on)}", onDismiss = { ask = false }) { model.salary(on, it, goal) }
}

@Composable
fun CategoryScreen(model: BudgetModel, s: Screen.OfCategory) {
    val d = model.store.data; val c = d.category(s.id) ?: return LaunchedEffect(Unit) { model.back() }
    val colors = MaterialTheme.colorScheme; val today = model.today
    val p = s.period; val by = d.byCategory(p); val spent = d.spentIn(c, by); val kids = d.children(c.id)
    val inside = kids.map { it.id }.toSet() + c.id
    var all by remember { mutableStateOf(false) }; var name by remember { mutableStateOf(false) }; var limit by remember { mutableStateOf(false) }; var add by remember { mutableStateOf(false) }; var delete by remember { mutableStateOf(false) }; var color by remember { mutableStateOf(false) }
    val past = remember(d, p) { d.periods(6, today).reversed().map { it to d.spentIn(c, d.byCategory(it)) } }
    val entries = d.live.filter { e -> e.kind == Kind.EXPENSE && e.fixed == null && e.day in p && e.parts.any { it.category in inside && it.mine(e.payer) != 0L } }.sortedByDescending { it.day }
    Column(Modifier.fillMaxSize()) {
        BackHeader(c.name, listOfNotNull(d.category(c.parent)?.name, p.label()).joinToString(" · "), model::back)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(12.dp, 0.dp, 12.dp, 16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            item {
                Card {
                    Column(Modifier.padding(20.dp, 16.dp)) {
                        Small("Spent")
                        Text(model.money(spent), fontSize = 38.sp, fontWeight = FontWeight.Bold, style = DIGITS)
                        c.limit?.let { l -> Row { Text(if (spent > l) "${model.money(spent - l)} over" else "${model.money(l - spent)} left", color = if (spent > l) colors.error else colors.primary, style = MaterialTheme.typography.titleSmall); Small(" of ${model.money(l)}") } }
                    }
                }
            }
            if (c.parent == null) {
                item { Title("Subcategories") }
                val most = kids.maxOfOrNull { by[it.id] ?: 0 } ?: 0
                val (used, unused) = kids.sortedByDescending { by[it.id] ?: 0 }.partition { (by[it.id] ?: 0) != 0L || it.limit != null }
                items(if (all || used.isEmpty()) used + unused else used, { it.id }) { k -> CategoryCard(model, k, by[k.id] ?: 0, most) { model.go(Screen.OfCategory(k.id, p)) } }
                (by[c.id] ?: 0).let { if (it != 0L && kids.isNotEmpty()) item { Card { Row(Modifier.padding(16.dp, 14.dp)) { Text("Without subcategory", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium); Text(model.money(it), style = MaterialTheme.typography.titleMedium.merge(DIGITS)) } } } }
                if (!all && used.isNotEmpty() && unused.isNotEmpty()) item { Card { Line(R.drawable.entries, "${unused.size} more without entries", unused.joinToString { it.name }, onClick = { all = true }) } }
                item { Card { Line(R.drawable.plus, "Add subcategory", onClick = { add = true }) } }
            }
            item { Title("Last 6 months", "about ${model.money(past.dropLast(if (p.open) 1 else 0).map { it.second }.let { v -> val f = v.dropWhile { it == 0L }; if (f.isEmpty()) 0 else f.sum() / f.size })} a month") }
            item { Card { Columns(past.map { (x, v) -> Triple(x.start.format(SHORT), v, x.start == p.start) }, model) {} } }
            if (entries.isNotEmpty()) item { Title("Entries") }
            items(entries, { "e${it.id}" }) { e -> val part = e.parts.filter { it.category in inside }; Card(Modifier.clickable { model.edit(e) }) { Row(Modifier.padding(16.dp, 11.dp), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(part.map { it.name }.filter { it.isNotBlank() }.distinct().joinToString().ifEmpty { e.title.ifEmpty { d.label(part[0].category) } }, style = MaterialTheme.typography.titleMedium, maxLines = 2); Small(listOf(day(e.day), e.title.takeIf { e.parts.size > 1 }).filterNot { it.isNullOrEmpty() }.joinToString(" · ")) }; Text(model.money(part.sumOf { it.mine(e.payer) }), style = MaterialTheme.typography.titleMedium.merge(DIGITS)) } } }
        }
        Actions {
            Action(R.drawable.edit, "Rename") { name = true }; Action(R.drawable.plan, "Limit") { limit = true }
            if (c.parent == null) Action(R.drawable.tag, "Color") { color = true }
            Action(R.drawable.trash, "Delete", colors.error) { delete = true }
        }
    }
    if (name) NameDialog("Rename", c.name, "Save", onDismiss = { name = false }) { model.putCategory(c.copy(name = it)) }
    if (add) NameDialog("New in ${c.name}", "", "Add", onDismiss = { add = false }) { model.newCategory(it, c.id) }
    if (limit) AmountDialog(model, "Limit per month", c.limit, note = "For ${c.name}. Only your share of shared things counts.", zero = if (c.limit != null) "No limit" else null, onZero = { model.putCategory(c.copy(limit = null)) }, onDismiss = { limit = false }) { model.putCategory(c.copy(limit = it)) }
    if (delete) ConfirmDialog("Delete ${c.name}?", if (c.parent == null) "Its subcategories go too. The entries stay, without a category." else "The entries stay in ${d.category(c.parent)?.name}.", "Delete", true, { delete = false }) { model.deleteCategory(c.id) }
    if (color) AlertDialog({ color = false }, title = { Text("Color") }, text = { Swatches(c.color) { color = false; model.putCategory(c.copy(color = it)) } }, confirmButton = {}, dismissButton = { TextButton({ color = false }) { Text("Cancel") } })
}

/** Säulen für mehrere Monate, eine ist gewählt. */
@Composable
fun Columns(list: List<Triple<String, Long, Boolean>>, model: BudgetModel, onPick: (Int) -> Unit) {
    val most = maxOf(1, list.maxOf { it.second }); val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(14.dp, 14.dp, 14.dp, 12.dp), Arrangement.SpaceBetween, Alignment.Bottom) {
        list.forEachIndexed { n, (name, v, on) ->
            Column(Modifier.weight(1f).clickable { onPick(n) }.semantics { contentDescription = "$name: ${model.money(v)}" }, horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.width(if (list.size > 7) 16.dp else 34.dp).height((8 + 104f * maxOf(0, v) / most).dp).background(if (on) colors.primaryContainer else colors.outlineVariant, RoundedCornerShape(9.dp)))
                Text(if (list.size > 7) name.take(1) else name.substringBefore(' '), Modifier.padding(top = 6.dp), color = if (on) colors.primary else colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium, maxLines = 1)
            }
        }
    }
}
