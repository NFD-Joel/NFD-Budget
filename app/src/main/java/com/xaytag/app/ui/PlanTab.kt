package com.xaytag.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xaytag.app.R
import com.xaytag.app.core.*
import com.xaytag.app.data.plural

private val EVERY = listOf(1 to "Every month", 2 to "Every 2 months", 3 to "Every 3 months", 6 to "Every 6 months", 12 to "Every year")

@Composable
fun PlanTab(model: BudgetModel) {
    val d = model.store.data; val today = model.today
    var add by remember { mutableStateOf(false) }; var account by remember { mutableStateOf<Account?>(null) }; var newAccount by remember { mutableStateOf(false) }
    val regular = d.fixed.filter { it.count == null && !it.income }.sortedBy { it.next }; val rates = d.fixed.filter { it.count != null }; val income = d.fixed.filter { it.income && it.count == null }
    val monthly = regular.sumOf { it.part().mine(it.payer) / it.months }
    Box(Modifier.fillMaxSize()) {
        Column {
            MainHeader(model, "Plan", "Fixed costs, goals and accounts")
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(12.dp, 0.dp, 12.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                item { Title("Fixed costs", if (monthly > 0) "${model.money(monthly)} a month" else "") }
                if (regular.isEmpty()) item { Hint("Rent, internet, phone: they are booked by themselves, and the app sets the money aside.", Modifier.fillMaxWidth().padding(20.dp, 8.dp)) }
                items(regular, { it.id }) { f -> FixedRow(model, f) }
                if (income.isNotEmpty()) { item { Title("Regular income") }; items(income, { it.id }) { f -> FixedRow(model, f) } }
                item { Title("Saving goals") }
                if (d.goals.isEmpty()) item { Hint("Put something aside every month, or whenever you like.", Modifier.fillMaxWidth().padding(20.dp, 8.dp)) }
                items(d.goals, { it.id }) { g ->
                    val s = d.saved(g)
                    Card(Modifier.clickable { model.go(Screen.EditGoal(g, false)) }) {
                        Column(Modifier.padding(16.dp, 12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(g.name, style = MaterialTheme.typography.titleMedium); Small(goalText(g, s, model::money)) }; Text(model.money(s), style = MaterialTheme.typography.titleMedium.merge(DIGITS)) }
                            g.target?.let { Bar(s.toFloat() / it, MaterialTheme.colorScheme.primary, Modifier.padding(top = 10.dp)) }
                        }
                    }
                }
                if (rates.isNotEmpty()) {
                    item { Title("Installments") }
                    items(rates, { it.id }) { f ->
                        val left = f.left ?: 0; val count = f.count ?: 1
                        Card(Modifier.clickable { model.go(Screen.EditFixed(f, false)) }) {
                            Column(Modifier.padding(16.dp, 12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(f.name, style = MaterialTheme.typography.titleMedium); Small("${count - left} of $count paid" + if (left > 0) ", next ${soon(f.next)}" else "") }; Text(if (left == 0) "Done" else "${model.money((f.amount ?: f.last) * left)} left", style = MaterialTheme.typography.titleMedium.merge(DIGITS)) }
                                Bar((count - left).toFloat() / count, MaterialTheme.colorScheme.primary, Modifier.padding(top = 10.dp))
                            }
                        }
                    }
                }
                item { Title("Accounts", model.money(d.accounts.sumOf { d.balance(it, today) })) }
                items(d.accounts, { "a${it.id}" }) { a -> Card { Line(R.drawable.wallet, a.name, onClick = { account = a }) { Text(model.money(d.balance(a, today)), Modifier.semantics { contentDescription = "${a.name} ${model.money(d.balance(a, today))}" }, style = MaterialTheme.typography.titleMedium.merge(DIGITS)) } } }
            }
        }
        Plus("Add to plan", Modifier.align(Alignment.BottomEnd).padding(16.dp)) { add = true }
    }
    if (add) Choice("What do you want to add?", listOf(0 to "Fixed cost", 1 to "Saving goal", 2 to "Installments", 3 to "Regular income", 4 to "Account"), null, { add = false }) { when (it) { 0 -> model.newFixed(); 1 -> model.newGoal(); 2 -> model.newFixed(count = true); 3 -> model.newFixed(income = true); else -> newAccount = true } }
    if (newAccount) NameDialog("New account", "", "Add", onDismiss = { newAccount = false }) { model.newAccount(it) }
    account?.let { AccountDialog(model, it) { account = null } }
}

@Composable
private fun FixedRow(model: BudgetModel, f: Fixed) {
    val d = model.store.data; val mine = f.part().mine(f.payer)
    Card { Line(null, f.name, listOfNotNull(day(f.next), if (f.amount == null) "different every time" else null, if (f.months != 1) EVERY.firstOrNull { it.first == f.months }?.second?.lowercase() else null, if (f.split != null) "shared" else null).joinToString(" · "), stroke = colorOf(d, f.category), onClick = { model.go(Screen.EditFixed(f, false)) }) {
        Column(horizontalAlignment = Alignment.End) { Text((if (f.amount == null && f.last > 0) "~" else "") + if (f.amount == null && f.last == 0L) "?" else model.money(f.amount ?: f.last), style = MaterialTheme.typography.titleMedium.merge(DIGITS)); if (f.split != null) Small("yours ${model.money(mine)}") }
    } }
}

private fun goalText(g: Goal, saved: Long, money: (Long) -> String): String {
    val t = g.target ?: return if (g.monthly > 0) "${money(g.monthly)} a month" else "Reserve"
    val left = t - saved
    return if (left <= 0) "Reached" else if (g.monthly > 0) "of ${money(t)}, ready in about ${plural(((left + g.monthly - 1) / g.monthly).toInt(), "month")}" else "of ${money(t)}"
}

@Composable
private fun AccountDialog(model: BudgetModel, a: Account, close: () -> Unit) {
    var name by remember { mutableStateOf(false) }; var set by remember { mutableStateOf(false) }
    val now = model.store.data.balance(a, model.today)
    if (name) NameDialog("Rename", a.name, "Save", onDismiss = close) { model.putAccount(a.copy(name = it)) }
    else if (set) AmountDialog(model, "How much is in ${a.name}?", now, note = "Count it or look it up. The app goes on from there.", zero = "Nothing", onZero = { model.putAccount(a.copy(start = a.start - now)) }, onDismiss = close) { model.putAccount(a.copy(start = a.start + it - now)) }
    else AlertDialog(close, title = { Text(a.name) }, text = {
        Column { Line(R.drawable.check, "Correct the balance", "Now ${model.money(now)}", onClick = { set = true }); Line(R.drawable.swap, "Move money", "From here to another account", onClick = { close(); model.add(Kind.TRANSFER); (model.screen as? Screen.Edit)?.let { s -> model.set(s) { it.copy(account = a.id) } } }); Line(R.drawable.edit, "Rename", onClick = { name = true }); Line(R.drawable.trash, "Delete", onClick = { close(); model.deleteAccount(a.id) }) }
    }, confirmButton = {}, dismissButton = { TextButton(close) { Text("Close") } })
}

@Composable
fun FixedScreen(model: BudgetModel, s: Screen.EditFixed) {
    val d = model.store.data; val f = s.draft; val m = model.store.money
    fun set(work: (Fixed) -> Fixed) { s.draft = work(s.draft) }
    var amount by remember { mutableStateOf(false) }; var date by remember { mutableStateOf(false) }; var every by remember { mutableStateOf(false) }; var cat by remember { mutableStateOf(false) }; var account by remember { mutableStateOf(false) }
    var share by remember { mutableStateOf(false) }; var people by remember { mutableStateOf(false) }; var each by remember { mutableStateOf(false) }; var reserve by remember { mutableStateOf(false) }; var delete by remember { mutableStateOf(false) }; var count by remember { mutableStateOf(false) }
    val guessed = f.category ?: if (f.income) null else d.guess(f.name).category
    val rates = f.count != null
    Column(Modifier.fillMaxSize().imePadding()) {
        BackHeader(if (!s.new) f.name.ifEmpty { "Edit" } else if (rates) "Installments" else if (f.income) "Regular income" else "Fixed cost", null, model::back) { if (!s.new) IconButton({ delete = true }) { Icon(painterResource(R.drawable.trash), "Delete") }; TextButton({ model.saveFixed(s) }) { Text("Save") } }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(12.dp, 0.dp, 12.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Card { TextField(f.name, { t -> set { it.copy(name = t.take(60)) } }, Modifier.fillMaxWidth(), label = { Text("Name") }, placeholder = { Text(if (f.income) "Side job" else if (rates) "Washing machine" else "Rent, electricity, internet…") }, singleLine = true, keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences), colors = plainField()) } }
            item {
                Card {
                    Line(R.drawable.wallet, if (rates) "Each installment" else "Amount", if (f.amount == null) "Different every time, the app asks you" else if (f.amount == 0L) "Tap to enter" else "${m.show(f.amount)} ${d.settings.currency}", onClick = { amount = true })
                    if (rates) Line(null, "How many", "${f.left} of ${f.count} still to pay", onClick = { count = true })
                    Line(R.drawable.calendar, "Next time", day(f.next), onClick = { date = true })
                    Line(null, "Repeats", EVERY.firstOrNull { it.first == f.months }?.second, onClick = { every = true })
                    if (!f.income) Line(R.drawable.tag, "Category", d.label(guessed), onClick = { cat = true })
                    Line(null, if (f.income) "Goes to" else "Paid from", d.accounts.firstOrNull { it.id == f.account }?.name, onClick = { account = true })
                }
            }
            if (!f.income && d.settings.shared) item {
                Card {
                    if (d.flat.isEmpty()) Line(R.drawable.house, "Shared", "Add your flatmates in Shared first")
                    else Line(R.drawable.house, "Shared", if (f.split == null) "Only you" else if (f.split.amounts.isNotEmpty()) f.split.amounts.values.distinct().let { v -> if (v.size == 1 && ME !in f.split.amounts && f.split.amounts.size == f.split.people.count { it != ME }) "The others pay ${m.show(v[0])} each" else d.who(f.split, f.amount, m::show) } else d.who(f.split, f.amount ?: f.last.takeIf { it > 0 }, m::show), onClick = { share = true })
                    if (f.split != null && f.split.amounts.isNotEmpty() && f.amount != null) {
                        val part = f.part(); val more = part.surplus()
                        Small(if (more > 0) "They pay ${m.show(more)} more than it costs." else "Your part is ${m.show(part.mine())}.", Modifier.padding(56.dp, 0.dp, 16.dp, 12.dp))
                        Line(R.drawable.plan, "What is more goes into", d.goals.firstOrNull { it.id == f.reserve }?.name ?: "Nothing chosen", onClick = { reserve = true })
                    }
                }
            }
            if (f.split != null && f.split.amounts.isNotEmpty()) item { Hint("Fixed prices show up in the list without the bill behind them. Give it an honest name, like “Internet incl. equipment”.", Modifier.padding(16.dp, 4.dp)) }
            if (!s.new && f.left != 0) item { Card { Line(null, "Skip ${day(f.next)}", "This time it is not booked", onClick = { model.screens.remove(s); model.skip(f.id) }) } }
        }
    }
    if (amount) AmountDialog(model, "Amount", f.amount, zero = if (rates || f.income) null else "Changes", onZero = { set { it.copy(amount = null) } }, onDismiss = { amount = false }) { v -> set { it.copy(amount = v) } }
    if (date) PickDate(f.next, onDismiss = { date = false }) { x -> set { it.copy(next = x, day = x.dayOfMonth) } }
    if (every) Choice("Repeats", EVERY, f.months, { every = false }) { x -> set { it.copy(months = x) } }
    if (cat) CategoryPicker(model, guessed, { cat = false }) { x -> set { it.copy(category = x) } }
    if (account) Choice("Account", d.accounts.map { it.id to it.name }, f.account, { account = false }) { x -> set { it.copy(account = x) } }
    if (count) NumberDialog("Installments still to pay", f.left ?: 1, 1..600, { count = false }) { n -> set { val paid = (it.count ?: 0) - (it.left ?: 0); it.copy(left = n, count = n + if (s.new) 0 else paid) } }
    if (share) Choice("Shared", listOf(0 to "Only you", 1 to "Equally with everyone", 2 to "Fixed price per person", 3 to "Choose people and amounts"), null, { share = false }) { when (it) { 0 -> set { x -> x.copy(split = null, reserve = null) }; 1 -> set { x -> x.copy(split = model.everyone(), reserve = null) }; 2 -> each = true; else -> people = true } }
    if (each) AmountDialog(model, "Each flatmate pays", f.split?.amounts?.values?.firstOrNull(), note = "No matter what the bill says. What is left over is yours.", onDismiss = { each = false }) { v -> set { it.copy(split = Split(model.everyone().people, d.flat.associate { p -> p.id to v })) } }
    if (people) SplitDialog(model, f.amount, f.split, { people = false }) { x -> set { it.copy(split = x) } }
    if (reserve) Choice("What is more goes into", listOf("" to "Nothing", "+" to "New reserve") + d.goals.map { it.id to it.name }, f.reserve ?: "", { reserve = false }) { x ->
        if (x == "+") { val g = Goal(java.util.UUID.randomUUID().toString(), "${f.name.ifEmpty { "New" }} reserve"); model.store.change { it.copy(goals = it.goals + g) }; set { it.copy(reserve = g.id) } } else set { it.copy(reserve = x.ifEmpty { null }) }
    }
    if (delete) ConfirmDialog("Delete ${f.name}?", "What was already booked stays.", "Delete", true, { delete = false }) { model.deleteFixed(f.id) }
}

@Composable
fun NumberDialog(title: String, start: Int, range: IntRange, onDismiss: () -> Unit, onDone: (Int) -> Unit) {
    var text by remember { mutableStateOf("$start") }
    val n = text.trim().toIntOrNull()?.takeIf { it in range }
    AlertDialog(onDismiss, title = { Text(title) }, text = { OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), supportingText = { Text("${range.first} to ${range.last}") }) },
        confirmButton = { TextButton({ onDismiss(); onDone(n!!) }, enabled = n != null) { Text("Save") } }, dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}

@Composable
fun GoalScreen(model: BudgetModel, s: Screen.EditGoal) {
    val d = model.store.data; val g = s.draft; val m = model.store.money; val saved = d.saved(g)
    var target by remember { mutableStateOf(false) }; var monthly by remember { mutableStateOf(false) }; var put by remember { mutableStateOf(0) }; var delete by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().imePadding()) {
        BackHeader(if (s.new) "Saving goal" else g.name, null, model::back) { if (!s.new) IconButton({ delete = true }) { Icon(painterResource(R.drawable.trash), "Delete") }; TextButton({ model.saveGoal(s) }) { Text("Save") } }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(12.dp, 0.dp, 12.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!s.new) item {
                Card {
                    Column(Modifier.padding(20.dp, 16.dp)) {
                        Small("Saved"); Text(m.show(saved), Modifier.semantics { contentDescription = "Saved ${m.show(saved)}" }, fontSize = 38.sp, fontWeight = FontWeight.Bold, style = DIGITS); Small(goalText(g, saved, m::show))
                        g.target?.let { Bar(saved.toFloat() / it, MaterialTheme.colorScheme.primary, Modifier.padding(top = 12.dp)) }
                        Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(8.dp)) { Soft("Take out", Modifier.weight(1f)) { put = -1 }; Soft("Put aside", Modifier.weight(1f), strong = true) { put = 1 } }
                    }
                }
            }
            item { Card { TextField(g.name, { t -> s.draft = s.draft.copy(name = t.take(60)) }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true, keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences), colors = plainField()) } }
            item { Card { Line(R.drawable.plan, "Goal", g.target?.let(m::show) ?: "No fixed goal, just a reserve", onClick = { target = true }); Line(R.drawable.calendar, "Every month", if (g.monthly > 0) "${m.show(g.monthly)}, set aside when your month starts" else "Only when you put something aside", onClick = { monthly = true }) } }
            if (g.deposits.isNotEmpty()) item { Title("Set aside") }
            items(g.deposits.sortedByDescending { it.day }, { it.id }) { x -> Card { Line(null, m.show(x.amount), day(x.day)) { IconButton({ s.draft = s.draft.copy(deposits = s.draft.deposits - x); model.undoable("Removed") { v -> v.copy(goals = v.goals.map { if (it.id == g.id) it.copy(deposits = it.deposits - x) else it }) } }) { Icon(painterResource(R.drawable.close), "Remove ${m.show(x.amount)}") } } } }
        }
    }
    if (target) AmountDialog(model, "Goal", g.target, zero = "No goal", onZero = { s.draft = s.draft.copy(target = null) }, onDismiss = { target = false }) { s.draft = s.draft.copy(target = it) }
    if (monthly) AmountDialog(model, "Every month", g.monthly, zero = "Nothing", onZero = { s.draft = s.draft.copy(monthly = 0) }, onDismiss = { monthly = false }) { s.draft = s.draft.copy(monthly = it) }
    if (put != 0) AmountDialog(model, if (put > 0) "Put aside" else "Take out", null, stay = true, onDismiss = { put = 0 }) { val sum = it * put; put = 0; model.deposit(g.id, sum) }
    if (delete) ConfirmDialog("Delete ${g.name}?", "What was set aside is free to spend again.", "Delete", true, { delete = false }) { model.deleteGoal(g.id) }
}

@Composable
fun SalaryScreen(model: BudgetModel) {
    val d = model.store.data; val st = d.settings; val m = model.store.money; val first = d.starts.isEmpty()
    var sum by remember { mutableStateOf(st.salary) }; var pay by remember { mutableStateOf(st.payDay) }; var acc by remember { mutableStateOf(st.salaryAccount) }; var by by remember { mutableStateOf(st.bySalary) }; var got by remember { mutableStateOf(true) }
    var amount by remember { mutableStateOf(false) }; var dayPick by remember { mutableStateOf(false) }; var account by remember { mutableStateOf(false) }
    val start = Data(Settings(payDay = pay)).period(model.today, model.today).start
    Column(Modifier.fillMaxSize()) {
        BackHeader("Salary", null, model::back) { TextButton({ model.saveSalary(sum, pay, acc, by, got) }) { Text("Save") } }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(12.dp, 0.dp, 12.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Card { Line(R.drawable.wallet, "Salary", sum?.let { "${m.show(it)} ${st.currency}" } ?: "Tap to enter", onClick = { amount = true }); Line(R.drawable.calendar, "Usually arrives", "Around day $pay of the month", onClick = { dayPick = true }); Line(null, "Goes to", d.accounts.firstOrNull { it.id == acc }?.name, onClick = { account = true }) } }
            item { Title("Your month starts") }
            item { Column(verticalArrangement = Arrangement.spacedBy(7.dp)) { Soft("When the salary arrives", active = by) { by = true }; Soft("Always on day $pay", active = !by) { by = false } } }
            if (first && sum != null) { item { Title("Did you get it already, around ${soon(start)}?") }; item { Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) { Soft("Yes", active = got) { got = true }; Soft("Not yet", active = !got) { got = false } } } }
            item { Hint("Money you earn on top is added with the plus, as income. It raises what you can spend right away.", Modifier.padding(16.dp, 8.dp)) }
        }
    }
    if (amount) AmountDialog(model, "Salary", sum, onDismiss = { amount = false }) { sum = it }
    if (dayPick) NumberDialog("Day of the month", pay, 1..31, { dayPick = false }) { pay = it }
    if (account) Choice("Account", d.accounts.map { it.id to it.name }, acc, { account = false }) { acc = it }
}
