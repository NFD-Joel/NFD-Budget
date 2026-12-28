package com.xaytag.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xaytag.app.R
import com.xaytag.app.core.*
import com.xaytag.app.data.plural
import java.time.LocalDate

/** Eine Buchung als Zeile. */
@Composable
fun EntryRow(model: BudgetModel, e: Entry, on: Boolean, modifier: Modifier = Modifier) {
    val d = model.store.data; val colors = MaterialTheme.colorScheme
    fun account(id: String?) = d.accounts.firstOrNull { it.id == id }?.name.orEmpty()
    val name = e.title.ifEmpty { e.parts.map { it.name }.filter { it.isNotBlank() }.joinToString().ifEmpty { when (e.kind) { Kind.EXPENSE -> d.label(e.parts[0].category); Kind.INCOME -> "Income"; Kind.TRANSFER -> "Transfer"; Kind.SETTLE -> "Payment" } } }
    val sub = listOfNotNull(
        when (e.kind) { Kind.EXPENSE -> if (e.parts.size > 1) plural(e.parts.size, "item") else d.label(e.parts[0].category).takeIf { e.title.isNotEmpty() || e.parts[0].name.isNotEmpty() }; Kind.INCOME -> "Income"; Kind.TRANSFER -> "${account(e.account)} to ${account(e.to)}"; Kind.SETTLE -> "Flat" },
        when { e.kind == Kind.TRANSFER -> null; e.kind == Kind.EXPENSE && e.payer != ME -> "${d.person(e.payer)} paid"; else -> account(e.account) }, if (e.photo != null) "photo" else null,
    ).joinToString(" · ")
    val mine = e.mine()
    val blue = e.kind == Kind.INCOME || e.kind == Kind.SETTLE && e.total > 0
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(rowColor(on)).semantics { selected = on }.padding(16.dp, 11.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Dot(if (e.kind == Kind.EXPENSE) colorOf(d, e.parts.maxBy { it.amount }.category) else colors.primary)
        Column(Modifier.weight(1f)) { Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis); Small(sub) }
        Column(horizontalAlignment = Alignment.End) {
            Text((if (blue) "+" else "") + model.money(if (e.kind == Kind.EXPENSE) e.total else e.total), color = if (blue) colors.primary else colors.onSurface, style = MaterialTheme.typography.titleMedium.merge(DIGITS), maxLines = 1)
            if (e.kind == Kind.EXPENSE && mine != e.total) Small("yours ${model.money(mine)}")
        }
    }
}

@Composable
fun EntriesTab(model: BudgetModel) {
    val d = model.store.data; val today = model.today
    var query by remember { mutableStateOf<String?>(null) }; var filter by remember { mutableStateOf("all") }
    val pickers = LocalPickers.current
    val filters = listOf("all" to "All", "out" to "Expenses", "in" to "Income") + (if (d.settings.shared) listOf("wg" to "Shared") else emptyList()) + d.accounts.map { "a/${it.id}" to it.name }
    val list = remember(d, query, filter) {
        val words = norm(query.orEmpty()).split(' ').filter { it.isNotEmpty() }
        d.live.filter { e ->
            (when { filter == "out" -> e.kind == Kind.EXPENSE; filter == "in" -> e.kind == Kind.INCOME; filter == "wg" -> e.kind == Kind.SETTLE || e.parts.any { it.split != null }; filter.startsWith("a/") -> filter.drop(2).let { it == e.account && e.payer == ME || it == e.to }; else -> true }) &&
                (words.isEmpty() || norm(e.title + " " + e.note + " " + e.parts.joinToString(" ") { it.name + " " + it.raw + " " + d.label(it.category) } + " " + d.person(e.payer)).let { t -> words.all { it in t } } || e.total.toString().startsWith(words.joinToString("")))
        }.sortedWith(compareByDescending<Entry> { it.day }.thenByDescending { it.made })
    }
    val rows = remember(list) { buildList<Any> { var last: LocalDate? = null; list.forEach { if (it.day != last) { add(it.day); last = it.day }; add(it) } } }
    val ids = remember(list) { list.map { it.id } }
    val state = rememberLazyListState()
    LaunchedEffect(query, filter) { state.scrollToItem(0) }
    LaunchedEffect(d.entries.size) { if (state.firstVisibleItemIndex <= 3) state.scrollToItem(0) }
    Box(Modifier.fillMaxSize()) {
        Column {
            if (query == null) MainHeader(model, "Entries", if (filter.startsWith("a/")) d.accounts.firstOrNull { it.id == filter.drop(2) }?.let { "${model.money(d.balance(it, today))} in ${it.name}" }.orEmpty() else plural(list.size, "entry", "entries")) { IconButton({ query = "" }) { Icon(painterResource(R.drawable.search), "Search") } }
            else {
                val focus = remember { FocusRequester() }
                LaunchedEffect(Unit) { focus.requestFocus() }
                Box(Modifier.statusBarsPadding().padding(12.dp, 10.dp)) { Card { TextField(query!!, { query = it }, Modifier.fillMaxWidth().focusRequester(focus), placeholder = { Text("Name, category, amount") }, singleLine = true, colors = plainField(), leadingIcon = { Icon(painterResource(R.drawable.search), null) }, trailingIcon = { IconButton({ query = null }) { Icon(painterResource(R.drawable.close), "Close search") } }) } }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(12.dp, 0.dp, 12.dp, 4.dp), Arrangement.spacedBy(7.dp)) { filters.forEach { (k, t) -> Soft(t, active = k == filter) { filter = k } } }
            LazyColumn(Modifier.weight(1f).dragSelect(state, ids, model.selected, { at -> state.indexAt(at)?.let { (rows.getOrNull(it) as? Entry)?.id } }) { model.selected = it }, state, PaddingValues(12.dp, 0.dp, 12.dp, 96.dp)) {
                items(rows, { if (it is Entry) it.id else "d$it" }) { r ->
                    if (r is LocalDate) Title(day(r, today), list.filter { it.day == r }.sumOf { it.mine() }.let { if (it != 0L) model.money(it) else "" })
                    else { val e = r as Entry; val on = e.id in model.selected; EntryRow(model, e, on, Modifier.padding(bottom = 6.dp).clip(RoundedCornerShape(18.dp)).selectable({ if (model.selected.isNotEmpty()) model.selected = if (on) model.selected - e.id else model.selected + e.id else model.edit(e) }) { model.selected += e.id }) }
                }
                if (list.isEmpty()) item { Hint(if (query.isNullOrBlank()) "Nothing here yet." else "Nothing found.", Modifier.fillMaxWidth().padding(30.dp)) }
            }
        }
        if (model.selected.isEmpty()) Row(Modifier.align(Alignment.BottomEnd).padding(16.dp), Arrangement.spacedBy(10.dp)) { Plus("Speak", icon = R.drawable.mic, soft = true) { pickers.speak() }; Plus("Scan receipt", icon = R.drawable.scan, soft = true) { pickers.camera() }; Plus("Add expense") { model.add(if (filter == "in") Kind.INCOME else Kind.EXPENSE, filter == "wg" && d.flat.isNotEmpty()) } }
    }
}

@Composable
fun TrashScreen(model: BudgetModel) {
    val list = model.store.data.entries.filter { it.deleted != null }.sortedByDescending { it.deleted }
    var empty by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        BackHeader("Trash", "Emptied after 30 days", model::back) { if (list.isNotEmpty()) TextButton({ empty = true }) { Text("Empty") } }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(12.dp, 0.dp, 12.dp, 24.dp)) {
            items(list, { it.id }) { e -> Row(Modifier.padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) { EntryRow(model, e, false, Modifier.weight(1f)); IconButton({ model.recover(setOf(e.id)) }) { Icon(painterResource(R.drawable.restore), "Restore ${e.title}") } } }
            if (list.isEmpty()) item { Hint("The trash is empty.", Modifier.fillMaxWidth().padding(30.dp)) }
        }
    }
    if (empty) ConfirmDialog("Empty the trash?", "${plural(list.size, "entry", "entries")} will be gone for good.", "Empty", true, { empty = false }) { model.emptyTrash() }
}
