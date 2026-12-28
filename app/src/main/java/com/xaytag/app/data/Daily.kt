package com.xaytag.app.data

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.xaytag.app.App
import com.xaytag.app.AppActivity
import com.xaytag.app.R
import com.xaytag.app.core.*
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Einmal am Morgen: Fälliges buchen und an das erinnern, was nur der Nutzer weiß. Auf die Minute kommt es nicht an. */
class Daily(private val context: Context, private val store: Store) {
    private val center = context.getSystemService(NotificationManager::class.java)
    private val state = context.getSharedPreferences("state", Context.MODE_PRIVATE)
    init { center.createNotificationChannel(NotificationChannel(CHANNEL, "Reminders", NotificationManager.IMPORTANCE_DEFAULT)) }

    fun plan() {
        val now = LocalDateTime.now(); var at = now.toLocalDate().atTime(9, 0); if (at <= now) at = at.plusDays(1)
        val intent = PendingIntent.getBroadcast(context, 0, Intent(context, DailyReceiver::class.java).setAction(CHECK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        context.getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(AlarmManager.RTC, at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), intent)
    }

    fun check(today: LocalDate = LocalDate.now()) {
        store.catchUp()
        val d = store.data
        if (d.settings.remind) {
            // Jede Sache höchstens einmal am Tag, nach einem Neustart also nicht noch einmal
            d.waiting(today).forEach { f -> once("f/${f.id}", today) { note("f/${f.id}", "${f.name}: how much was it?", if (f.split != null) "Then your flatmates' list is complete." else "Due on ${f.next}. The amount is different every time.") } }
            val due = d.salaryDue()
            if (d.settings.bySalary && due != null && today >= due) once("salary", today) { note("salary", "Did your salary arrive?", "Your new month starts on the day it arrives.") }
        }
        plan()
    }
    private fun once(key: String, today: LocalDate, show: () -> Unit) { if (state.getString("said/$key", null) != "$today") { state.edit().putString("said/$key", "$today").apply(); show() } }

    private fun note(tag: String, title: String, text: String) {
        val open = PendingIntent.getActivity(context, 0, Intent(context, AppActivity::class.java).setAction(AppActivity.MONTH).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val public = Notification.Builder(context, CHANNEL).setSmallIcon(R.drawable.wallet).setContentTitle("NFD Budget").build()
        runCatching { center.notify(tag, 1, Notification.Builder(context, CHANNEL).setSmallIcon(R.drawable.wallet).setContentTitle(title).setContentText(text).setContentIntent(open).setAutoCancel(true).setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(public).build()) }
    }
    fun clear(tag: String) = center.cancel(tag, 1)

    companion object { const val CHANNEL = "reminders"; const val CHECK = "com.xaytag.app.CHECK" }
}

/** Vom Wecker, nach einem Neustart, nach einem Update der App und wenn sich Uhr oder Zeitzone ändern. */
class DailyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as App
        val pending = goAsync()
        CoroutineScope(Dispatchers.Main).launch { try { app.daily.check(); app.store.flush(); Widgets.draw(app) } finally { pending.finish() } }
    }
}
