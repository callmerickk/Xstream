package com.example.streamnest

import android.app.Activity
import android.app.Application
import android.os.Bundle
import com.lagradost.cloudstream3.CommonActivity

/**
 * 0.9.38: a plugin can also ask Android itself to tell it about every screen that opens (AllOtt does, and opened its
 * "NetMirror verification" page on the title page that way). Plugins now hear about a screen only while you're in a
 * plugin's settings or in Source Test, the same rule as [CommonActivity.activity]. Everyone else (the app, WebView,
 * libraries) registers as usual.
 */
class XstreamApplication : Application() {
    private val wrapped = java.util.concurrent.ConcurrentHashMap<ActivityLifecycleCallbacks, ActivityLifecycleCallbacks>()

    override fun onCreate() { super.onCreate(); if (!BuildConfig.IS_TV) {
        runCatching { XcSurf.init(this) }
        // 0.9.81: also when the app was only woken for a message. Without this the notification couldn't open an encrypted
        // message, and an answer from the notification didn't know that its chat is encrypted.
        runCatching { XcE2e.init(this) }
    } }

    override fun registerActivityLifecycleCallbacks(callback: ActivityLifecycleCallbacks) {
        val loader = callback.javaClass.classLoader
        if (loader == null || loader !in PluginShield.loaders) { super.registerActivityLifecycleCallbacks(callback); return }
        val w = Quiet(callback)
        wrapped.put(callback, w)?.let { super.unregisterActivityLifecycleCallbacks(it) }
        super.registerActivityLifecycleCallbacks(w)
    }

    override fun unregisterActivityLifecycleCallbacks(callback: ActivityLifecycleCallbacks) =
        super.unregisterActivityLifecycleCallbacks(wrapped.remove(callback) ?: callback)

    private class Quiet(val c: ActivityLifecycleCallbacks) : ActivityLifecycleCallbacks {
        private fun ok() = CommonActivity.allowScreens > 0
        private inline fun safe(f: () -> Unit) { runCatching(f) }
        override fun onActivityCreated(a: Activity, b: Bundle?) { if (ok()) safe { c.onActivityCreated(a, b) } }
        override fun onActivityStarted(a: Activity) { if (ok()) safe { c.onActivityStarted(a) } }
        override fun onActivityResumed(a: Activity) { if (ok()) safe { c.onActivityResumed(a) } }
        // Always passed on: "this screen is gone" makes the plugin let go of it.
        override fun onActivityPaused(a: Activity) = safe { c.onActivityPaused(a) }
        override fun onActivityStopped(a: Activity) = safe { c.onActivityStopped(a) }
        override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
        override fun onActivityDestroyed(a: Activity) = safe { c.onActivityDestroyed(a) }
    }

    companion object {
        /** Leaving Source Test or a plugin's settings: plugins forget the screen they were lent. */
        fun takeBack(a: Activity?) {
            if (a == null || CommonActivity.allowScreens > 0) return
            (a.application as? XstreamApplication)?.wrapped?.values?.forEach { runCatching { it.onActivityPaused(a) } }
        }
    }
}
