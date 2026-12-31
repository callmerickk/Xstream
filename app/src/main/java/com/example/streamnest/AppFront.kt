package com.example.streamnest

import android.app.Activity
import android.app.Application
import android.os.Bundle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first

/**
 * 0.9.42: whether one of the app's screens is showing. Look-ups that only make the next Play quicker wait for it: with the
 * phone locked they used to run again and again (Android closed the app for using too much CPU, 27 Dec 17:52).
 */
object AppFront {
    val on = MutableStateFlow(true)
    private var reg = false
    private var n = 0
    fun init(app: Application) {
        if (reg) return
        reg = true
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(a: Activity) { n++; on.value = true }
            override fun onActivityStopped(a: Activity) { n = (n - 1).coerceAtLeast(0); if (n == 0 && !a.isChangingConfigurations) { on.value = false; ActLog.sendSoon(300) } }
            override fun onActivityCreated(a: Activity, b: Bundle?) {}
            override fun onActivityResumed(a: Activity) {}
            override fun onActivityPaused(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
            override fun onActivityDestroyed(a: Activity) {}
        })
    }
    /** Waits until the app is on screen (TV: never waits). */
    suspend fun await() { if (BuildConfig.IS_TV) return; val away = !on.value; on.first { it }
        // Back on the screen with a song playing: the picture and the sound first, the looking-up a moment later.
        if (away && MusicPlayer.now.value.playing) kotlinx.coroutines.delay(1_500) }
}

/** 0.9.42: Continue watching links that were checked on Home and are gone; Play looks for a new one at once. */
object SavedLinks {
    private val gone = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    fun url(u: String): String = if (u in gone) "" else u
    suspend fun check(list: List<Progress>) = list.map { it.url }.filter { it.startsWith("http") && !it.startsWith("http://127.0.0.1") && it !in gone }.forEach { u ->
        val r = kotlinx.coroutines.withTimeoutOrNull(6_000) { runCatching { StreamCache.probe(u) }.getOrNull() }
        if (r != null && !r.ok && !r.busy && r.status in setOf(401, 403, 404, 410)) { gone += u; ActLog.add("PLAY", "Continue watching: a saved link is gone (${r.status}); Play will look for a new one") }
    }
}

/** 0.9.42: a chat asked for from outside (a notification): Xconnect opens it as soon as the chat list is in. */
object ConnectOpen { val chat = MutableStateFlow<String?>(null) }
