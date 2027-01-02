package com.xaytag.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.content.IntentCompat
import com.xaytag.app.ui.BudgetModel
import com.xaytag.app.ui.Root

/** Im Manifest starten die Icons über activity-alias. Der erste heißt .MainActivity und darf nie umbenannt werden. */
class AppActivity : ComponentActivity() {
    private val model: BudgetModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Sonst legt Android einen weißen Streifen hinter die drei Knöpfe.
        window.isNavigationBarContrastEnforced = false
        if (savedInstanceState == null) take(intent)
        setContent { AppTheme { Root(model) } }
    }

    private val visit = Visit(this)
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); visit.end(); take(intent) }

    private fun take(i: Intent) {
        // Aus der Liste der letzten Apps kommt derselbe Auftrag noch einmal
        if (i.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        when (i.action) {
            ADD -> model.add()
            SCAN -> model.want = BudgetModel.Want.CAMERA
            SPEAK -> model.want = BudgetModel.Want.SPEAK
            HEARD -> i.getStringExtra("result")?.take(20_000)?.let(model::heard)
            com.xaytag.app.data.Door.SHOW -> i.data?.schemeSpecificPart?.split(',')?.let(model::showEntries)
            MONTH -> model.home()
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(i, Intent.EXTRA_STREAM, Uri::class.java)?.takeIf { it.scheme == "content" && it.authority != "$packageName.files" }?.let { u ->
                val before = model.screens.toList()
                model.scan(u)
                visit.start({ model.message?.let { android.widget.Toast.makeText(this, it.text, android.widget.Toast.LENGTH_LONG).show() } }) { model.screens.any { it is com.xaytag.app.ui.Screen.Edit && it !in before } }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val app = application as App
        app.store.catchUp()
        model.returned(app.left)
        // Mit Sperre zeigt auch die Übersicht der letzten Apps nichts
        if (app.store.settings.lock) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    companion object { const val HEARD = "com.xaytag.budget.HEARD"; const val ADD = "com.xaytag.app.ADD"; const val SCAN = "com.xaytag.app.SCAN"; const val SPEAK = "com.xaytag.app.SPEAK"; const val MONTH = "com.xaytag.app.MONTH" }
}
