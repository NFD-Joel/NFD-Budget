package com.xaytag.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.xaytag.app.R
import com.xaytag.app.core.*

/** Alle Kategorien mit ihren Unterkategorien. */
@Composable
fun CategoryPicker(model: BudgetModel, now: String?, onDismiss: () -> Unit, onPick: (String?) -> Unit) {
    val d = model.store.data
    var new by remember { mutableStateOf<String?>(null) }
    val parent = new
    if (parent != null) { NameDialog(if (parent.isEmpty()) "New category" else "New in ${d.category(parent)?.name}", "", "Add", onDismiss = onDismiss) { onPick(model.newCategory(it, parent.ifEmpty { null })) }; return }
    var open by remember { mutableStateOf(d.top(now)?.id) }
    AlertDialog(
        onDismiss, title = { Text("Category") }, confirmButton = {}, dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
        text = {
            LazyColumn {
                d.categories.filter { it.parent == null }.forEach { c ->
                    item(c.id) { Pick(c.name, colorOf(d, c.id), c.id == now, 0, c.id == open) { if (d.children(c.id).isEmpty()) { onDismiss(); onPick(c.id) } else open = if (open == c.id) null else c.id } }
                    if (open == c.id) {
                        item("${c.id}!") { Pick("Just ${c.name}", null, c.id == now, 1) { onDismiss(); onPick(c.id) } }
                        items(d.children(c.id), { it.id }) { x -> Pick(x.name, null, x.id == now, 1) { onDismiss(); onPick(x.id) } }
                        item("${c.id}+") { Pick("New…", null, false, 1) { new = c.id } }
                    }
                }
                item("+") { Pick("New category…", null, false, 0) { new = "" } }
            }
        },
    )
}

@Composable
private fun Pick(name: String, dot: androidx.compose.ui.graphics.Color?, on: Boolean, deep: Int, open: Boolean = false, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding((8 + deep * 22).dp, 12.dp, 8.dp, 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    if (dot != null) Dot(dot)
    Text(name, Modifier.weight(1f), color = if (on || open) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface, style = if (deep == 0) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge)
    if (on) Icon(painterResource(R.drawable.check), "Chosen", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
}

/** Fragt nach einem Betrag. Darunter steht, was verstanden wurde, damit 7.000 nie falsch gelesen wird. */
@Composable
fun AmountDialog(model: BudgetModel, title: String, start: Long?, action: String = "Save", note: String? = null, zero: String? = null, onZero: () -> Unit = {}, stay: Boolean = false, onDismiss: () -> Unit, onDone: (Long) -> Unit) {
    val s = model.store.settings; val m = model.store.money
    val first = start?.takeIf { it != 0L }?.let { m.plain(it).replace('.', if (s.comma) ',' else '.') }.orEmpty()
    var text by remember { mutableStateOf(TextFieldValue(first, TextRange(0, first.length))) }
    val value = read(model, text.text)
    val focus = remember { FocusRequester() }
    AlertDialog(
        onDismiss, title = { Text(title) },
        text = {
            Column {
                if (note != null) Small(note, Modifier.padding(bottom = 10.dp))
                OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true, suffix = { Text(s.currency) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), supportingText = { Text(if (value == null) "Enter an amount" else "${m.show(value)} ${s.currency}") })
            }
            LaunchedEffect(Unit) { focus.requestFocus() }
        },
        confirmButton = { TextButton({ if (!stay) onDismiss(); onDone(value!!) }, enabled = value != null && value > 0) { Text(action) } },
        dismissButton = { Row { if (zero != null) TextButton({ onDismiss(); onZero() }) { Text(zero) }; TextButton(onDismiss) { Text("Cancel") } } },
    )
}
fun read(model: BudgetModel, text: String): Long? = typed(text, model.store.settings.comma)?.let { runCatching { model.store.money.read(it) }.getOrNull() }

/** Wer mitzahlt und ob jemand einen festen Betrag hat. */
@Composable
fun SplitDialog(model: BudgetModel, total: Long?, now: Split?, onDismiss: () -> Unit, onDone: (Split?) -> Unit) {
    val d = model.store.data; val m = model.store.money
    val all = listOf(ME) + (d.flat.map { it.id } + now?.people.orEmpty().filter { it != ME }).distinct()
    var people by remember { mutableStateOf(now?.people ?: model.everyone().people) }
    val fixed = remember { mutableStateMapOf<String, String>().also { f -> now?.amounts?.forEach { (k, v) -> f[k] = m.plain(v).replace('.', if (m.comma) ',' else '.') } } }
    val split = Split(all.filter { it in people }, fixed.filterKeys { it in people }.mapNotNull { (k, v) -> read(model, v)?.let { k to it } }.toMap())
    val shares = total?.let { split.shares(it) }.orEmpty()
    AlertDialog(
        onDismiss, title = { Text("Who shares this?") },
        text = {
            LazyColumn {
                items(all, { it }) { p ->
                    val on = p in people
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                        Row(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).clickable { people = if (on) people - p else people + p }.semantics { contentDescription = "${d.person(p)} ${if (on) "takes part" else "does not take part"}" }.padding(4.dp, 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                            CheckBox(on)
                            Column { Text(d.person(p), style = MaterialTheme.typography.titleMedium); if (on && total != null) Small(m.show(shares[p] ?: 0)) }
                        }
                        if (on) OutlinedTextField(fixed[p].orEmpty(), { if (it.isBlank()) fixed.remove(p) else fixed[p] = it }, Modifier.width(128.dp).semantics { contentDescription = "Fixed amount for ${d.person(p)}" }, placeholder = { Text("equal") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    }
                }
                item {
                    val mine = shares[ME] ?: 0
                    Small(
                        when {
                            split.people.none { it != ME } -> "Choose at least one flatmate."
                            total != null && mine < 0 -> "The others pay ${m.show(-mine)} more than it costs."
                            split.amounts.isNotEmpty() -> "Fixed amounts stay the same, the rest is shared equally. What is left over is yours."
                            else -> "Shared equally. Enter an amount if someone pays something else."
                        }, Modifier.padding(4.dp, 12.dp, 4.dp, 0.dp),
                    )
                }
            }
        },
        confirmButton = { TextButton({ onDismiss(); onDone(split) }, enabled = split.people.any { it != ME }) { Text("Save") } },
        dismissButton = { Row { if (now != null) TextButton({ onDismiss(); onDone(null) }) { Text("Not shared") }; TextButton(onDismiss) { Text("Cancel") } } },
    )
}

/** Kurz, wer mitzahlt. */
fun Data.who(s: Split?, total: Long?, money: (Long) -> String): String = when {
    s == null -> "Only you"
    s.amounts.isNotEmpty() -> "${s.people.size} people, your share ${total?.let { money(Part("", it, split = s).mine()) } ?: "is the rest"}"
    total == null -> "${s.people.size} people, equally"
    else -> "${s.people.size} people, ${money(s.shares(total).values.min())} each"
}
