package com.xaytag.app

import android.app.Activity
import android.app.Application
import android.os.Bundle
import com.xaytag.app.data.Daily
import com.xaytag.app.data.Store

class App : Application(), Application.ActivityLifecycleCallbacks {
    lateinit var store: Store private set
    lateinit var daily: Daily private set
    var visible = 0; private set
    /** Wann die App zuletzt zu sehen war, für die Sperre. */
    var left = 0L; private set

    override fun onCreate() {
        super.onCreate()
        store = Store(this)
        daily = Daily(this, store)
        store.catchUp()
        daily.plan()
        registerActivityLifecycleCallbacks(this)
    }

    override fun onActivityStarted(activity: Activity) { visible++ }
    override fun onActivityStopped(activity: Activity) {
        visible--
        if (visible <= 0 && !activity.isChangingConfigurations) { left = System.currentTimeMillis(); store.backup() }
    }

    override fun onActivityCreated(activity: Activity, state: Bundle?) {}
    override fun onActivityResumed(activity: Activity) {}
    override fun onActivityPaused(activity: Activity) {}
    override fun onActivitySaveInstanceState(activity: Activity, out: Bundle) {}
    override fun onActivityDestroyed(activity: Activity) {}
}
