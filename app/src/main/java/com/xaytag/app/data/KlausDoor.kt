package com.xaytag.app.data

import android.content.Intent
import com.xaytag.app.core.*
import java.time.LocalDate
import java.util.UUID

class Told(val parts: List<Part>, /** Hier soll der Nutzer noch einmal hinsehen. */ val doubts: Set<Part>, val yesterday: Boolean)

/** Macht aus dem Gehörten Posten mit Kategorie. */
fun Store.told(json: String): Told {
    val r = SpokenReader(data, money.places).read(readHeard(json))
    val parts = r.items.map { i -> data.recognize(i.name).let { (n, c, _) -> Part(if (c != null) n else i.name, i.amount ?: 0, c, if (i.shared && settings.shared && data.flat.isNotEmpty()) Split(listOf(ME) + data.flat.map { it.id }) else null, i.name) } }
    return Told(parts, parts.filterIndexed { n, p -> r.items[n].doubt || p.amount == 0L }.toSet(), r.yesterday)
}

class KlausDoor : Door() {
    override suspend fun add(i: Intent): Done? {
        val store = app.store; val told = store.told(i.getStringExtra("result").orEmpty().take(20_000))
        // Ohne Betrag kann nichts gespeichert werden
        if (told.parts.isEmpty() || told.parts.any { it.amount == 0L }) return null
        val now = System.currentTimeMillis(); val account = store.settings.lastAccount.takeIf { a -> store.data.accounts.any { it.id == a } } ?: store.data.accounts[0].id
        val new = told.parts.mapIndexed { n, p -> Entry(UUID.randomUUID().toString(), Kind.EXPENSE, LocalDate.now().minusDays(if (told.yesterday) 1 else 0), p.name.trim(), listOf(p), account, made = now + n) }
        store.change { d -> d.copy(entries = d.entries + new) }; store.flush(); store.backup()
        val cur = store.settings.currency
        fun line(p: Part) = "${store.money.show(p.amount)} ${p.name.ifEmpty { "Expense" }}"
        val cats = store.data.categories.associateBy { it.id }
        val check = told.doubts.map { it.name.ifEmpty { "one item" } }.distinct()
        val where = if (new.size > 1) told.parts.joinToString { line(it) } else (told.parts[0].category?.let { cats[it]?.name } ?: "No category") + if (told.yesterday) ", yesterday" else ""
        return Done(new.joinToString(",") { it.id }, if (new.size == 1) "$cur ${line(told.parts[0])}" else "${new.size} expenses, $cur ${store.money.show(told.parts.sumOf { it.amount })}", where + if (check.isEmpty()) "" else ". Please check: ${check.joinToString()}", new.joinToString(",") { it.id })
    }
    override suspend fun undo(what: String) { val ids = what.split(',').toSet(); app.store.change { d -> d.copy(entries = d.entries.filter { it.id !in ids }) }; app.store.flush() }
}
