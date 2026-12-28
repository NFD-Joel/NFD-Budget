package com.xaytag.app.data

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import com.xaytag.app.App
import com.xaytag.app.AppActivity
import com.xaytag.app.R
import com.xaytag.app.core.*
import java.time.LocalDate
import kotlinx.coroutines.*

/** Was noch frei ist, dazu Knöpfe zum Eintragen. Mit Sperre stehen keine Beträge auf dem Startbildschirm. */
class BudgetWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = Widgets.draw(context.applicationContext as App)
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = Widgets.draw(context.applicationContext as App)
}

object Widgets {
    private val scope = CoroutineScope(Dispatchers.Main)
    private var waiting: Job? = null

    /** Nach Änderungen. Kurz warten, damit viele auf einmal nur einmal zeichnen. */
    fun later(app: App) { waiting?.cancel(); waiting = scope.launch { delay(300); draw(app) } }

    fun draw(app: App) {
        val manager = AppWidgetManager.getInstance(app) ?: return
        val ids = manager.getAppWidgetIds(ComponentName(app, BudgetWidget::class.java))
        ids.forEach { id -> runCatching { manager.updateAppWidget(id, sized(manager, id) { make(app, app.store.data, app.store.money, it) }) }.onFailure { android.util.Log.e("NFD", "Widget", it) } }
    }

    /** Eine Fassung für jede Größe, die das Widget gerade haben kann, meist hoch und quer. */
    private fun sized(manager: AppWidgetManager, id: Int, make: (SizeF) -> RemoteViews): RemoteViews {
        val o = manager.getAppWidgetOptions(id)
        fun n(key: String) = o.getInt(key).toFloat()
        val tall = SizeF(n(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH), n(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)).takeIf { it.width > 0 && it.height > 0 } ?: SizeF(340f, 210f)
        if (Build.VERSION.SDK_INT < 31) return make(tall)
        @Suppress("DEPRECATION") val sizes = o.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES).orEmpty().filter { it.width > 0 && it.height > 0 }.distinct().take(4)
        return if (sizes.isEmpty()) make(tall) else RemoteViews(sizes.associateWith(make))
    }

    fun make(c: Context, d: Data, money: Money, size: SizeF): RemoteViews {
        val v = RemoteViews(c.packageName, R.layout.widget_budget)
        val today = LocalDate.now(); val p = d.period(today, today); val m = d.month(p, today)
        val hidden = d.settings.lock
        v.setTextViewText(R.id.free, if (hidden) "Budget" else money.show(m.free))
        v.setTextViewText(R.id.sub, if (hidden) "Locked" else "free, ${money.show(m.perDay(today))} a day")
        v.removeAllViews(R.id.rows)
        val rows = if (hidden) 0 else ((size.height - 74) / 40).toInt().coerceIn(0, 5)
        val by = d.byCategory(p)
        val list = d.categories.filter { it.parent == null }.map { it to d.spentIn(it, by) }.filter { (k, s) -> k.limit != null || s > 0 }.sortedByDescending { (k, s) -> (if (k.limit != null) 1e18 else 0.0) + s }.take(rows)
        v.setViewVisibility(R.id.rows, if (list.isEmpty()) View.GONE else View.VISIBLE)
        list.forEach { (k, s) -> v.addView(R.id.rows, RemoteViews(c.packageName, R.layout.widget_line).apply { setTextViewText(R.id.name, k.name); setTextViewText(R.id.left, if (k.limit != null) "${money.show(k.limit - s)} left" else money.show(s)) }) }
        fun open(action: String) = PendingIntent.getActivity(c, 0, Intent(c, AppActivity::class.java).setAction(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        v.setOnClickPendingIntent(R.id.add, open(AppActivity.ADD)); v.setOnClickPendingIntent(R.id.scan, open(AppActivity.SCAN)); v.setOnClickPendingIntent(android.R.id.background, open(AppActivity.MONTH))
        return v
    }
}
