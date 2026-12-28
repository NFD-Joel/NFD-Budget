package com.xaytag.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xaytag.app.R
import com.xaytag.app.core.*
import java.time.format.DateTimeFormatter
import java.util.Locale

private val MON = DateTimeFormatter.ofPattern("MMM", Locale.ENGLISH)

@Composable
fun ReportsTab(model: BudgetModel) {
    val d = model.store.data; val colors = MaterialTheme.colorScheme; val today = model.today
    var many by remember { mutableIntStateOf(6) }; var at by remember { mutableIntStateOf(0) }
    val months = remember(d, many, today) { d.periods(many, today).map { d.month(it, today) }.reversed() }
    val n = (months.lastIndex - at).coerceIn(0, months.lastIndex); val m = months[n]; val p = m.period
    // Ein Monat vom 25. an heißt nach dem Monat, in dem die meisten Tage liegen
    fun name(x: Period) = x.start.plusDays(15).format(MON)
    // Nur was wirklich schon bezahlt ist, nicht was noch kommt
    fun paid(x: Month) = x.spent + x.fixed - x.upcoming
    val total = paid(m)
    val by = remember(d, p) { d.byCategory(p) }
    val list = d.categories.filter { it.parent == null }.map { it to d.spentIn(it, by) }.filter { it.second != 0L }.sortedByDescending { it.second }
    val before = months.getOrNull(n - 1)?.let(::paid)
    val done = months.dropLast(1).map(::paid).dropWhile { it == 0L }
    Column(Modifier.fillMaxSize()) {
        MainHeader(model, "Reports", p.label())
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(12.dp, 0.dp, 12.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            item { Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) { Soft("6 months", active = many == 6) { many = 6; at = 0 }; Soft("1 year", active = many == 12) { many = 12; at = 0 } } }
            item {
                Card {
                    Column(Modifier.padding(20.dp, 16.dp, 20.dp, 0.dp)) {
                        Small(if (p.open) "Spent so far" else "Spent in ${name(p)}")
                        Text(model.money(total), fontSize = 36.sp, fontWeight = FontWeight.Bold, style = DIGITS)
                        if (!p.open && before != null && before > 0) Row { Text("${model.money(kotlin.math.abs(total - before))} ${if (total <= before) "less" else "more"}", color = if (total <= before) colors.primary else colors.error, style = MaterialTheme.typography.titleSmall); Small(" than the month before") }
                    }
                    Columns(months.mapIndexed { i, x -> Triple(name(x.period), paid(x), i == n) }, model) { at = months.lastIndex - it }
                }
            }
            item { Card { Row(Modifier.fillMaxWidth().padding(20.dp, 14.dp), Arrangement.SpaceBetween) { listOf("Income" to m.income, "Saved" to m.saved, "Left" to m.free).forEach { (t, v) -> Column { Small(t); Text(model.money(v), color = if (v < 0) colors.error else colors.onSurface, style = MaterialTheme.typography.titleSmall.merge(DIGITS)) } } } } }
            if (done.size > 1) item { Hint("On average you spend ${model.money(done.sum() / done.size)} a month, fixed costs included.", Modifier.padding(16.dp, 4.dp)) }
            item { Title("Where it went", name(p)) }
            if (m.fixed > m.upcoming) item { Share(model, "Fixed costs", m.fixed - m.upcoming, total, colors.primary) { model.show(Tab.PLAN) } }
            items(list, { it.first.id }) { (c, v) -> Share(model, c.name, v, total, colorOf(d, c.id)) { model.go(Screen.OfCategory(c.id, p)) } }
            (by[null] ?: 0L).let { if (it != 0L) item { Share(model, "No category", it, total, colors.outline) {} } }
            if (total == 0L) item { Hint("Nothing spent in this month.", Modifier.fillMaxWidth().padding(24.dp)) }
        }
    }
}

@Composable
private fun Share(model: BudgetModel, name: String, v: Long, total: Long, color: androidx.compose.ui.graphics.Color, onClick: () -> Unit) = Card(Modifier.clickable(onClick = onClick)) {
    Column(Modifier.padding(16.dp, 12.dp)) {
        Row(Modifier.padding(bottom = 9.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Dot(color); Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium); Small("${if (total > 0) v * 100 / total else 0} %"); Text(model.money(v), style = MaterialTheme.typography.titleMedium.merge(DIGITS)) }
        Bar(if (total > 0) v.toFloat() / total else 0f, color)
    }
}
