package com.example.streamnest

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * 0.9.60: some phones (realme / OPPO / OnePlus) ignore the music card's own link in the Island and start the app by its
 * package name instead, which always opened the main app. That start now comes here first: a song is loaded and the phone's
 * system asked = Xstream Music's player, anything else = the main app as before. Never drawn.
 */
class OpenRouter : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val to = if (MusicRoute.wanted(this, intent)) MusicOpen.playerIntent(this)
            else Intent(intent).setClass(this, MainActivity::class.java).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { startActivity(to) }
        finish()
        @Suppress("DEPRECATION") overridePendingTransition(0, 0)
    }
}

object MusicRoute {
    /** A plain "open the app" that came from the music card, not from the icon, an installer, settings or the app itself. */
    fun wanted(a: Activity, i: Intent?): Boolean {
        if (!Feature.music || BuildConfig.IS_TV || i == null || i.data != null) return false
        val who = runCatching { a.referrer?.host }.getOrNull().orEmpty()
        val song = MusicService.hasSong()
        val other = who == a.packageName || who == "com.android.vending" || listOf("installer", "settings", "launcher").any { who.contains(it, true) }
        val music = song && !other
        ActLog.add("APP", "opened by package · from ${who.ifBlank { "?" }} · song loaded $song · to ${if (music) "Music" else "the main app"}")
        return music
    }

    /** The same start aimed straight at the main app (a phone that picks the launcher entry): only when the system bar asked. */
    fun fromSystemBar(a: Activity, i: Intent?): Boolean {
        if (i?.action != Intent.ACTION_MAIN || i.sourceBounds != null) return false
        val who = runCatching { a.referrer?.host }.getOrNull().orEmpty()
        return who.contains("systemui", true) && wanted(a, i)
    }
}
