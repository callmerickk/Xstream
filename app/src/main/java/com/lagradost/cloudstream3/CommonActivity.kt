package com.lagradost.cloudstream3

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast

object CommonActivity {
    /** The app's screen in front (for our own use). */
    @Volatile var host: Activity? = null
    /** 0.9.36: more than 0 while a plugin's settings or Source Test are open. */
    @Volatile var allowScreens = 0
    /**
     * The screen plugins may open their own windows on. 0.9.36: only while you're in a plugin's settings or in Source
     * Test, never while browsing or watching (AllOtt opened its "NetMirror verification" page over the player).
     */
    val activity: Activity? get() = if (allowScreens > 0) host else null
    fun showToast(message: String?, duration: Int? = null) {
        val ctx: Context = CloudStreamApp.context ?: return
        if (message.isNullOrBlank()) return
        Handler(Looper.getMainLooper()).post { runCatching { Toast.makeText(ctx, message, duration ?: Toast.LENGTH_SHORT).show() } }
        CsBridge.note("toast: $message")
    }
    fun showToast(act: Activity?, message: String?, duration: Int? = null) = showToast(message, duration)
}

class CloudStreamApp {
    companion object {
        @Volatile var context: Context? = null
        fun getKey(path: String): String? = context?.getSharedPreferences("cs_keys", Context.MODE_PRIVATE)?.getString(path, null)
        /** Stored as text: strings as they are, anything else as JSON (like CloudStream). */
        fun <T> setKey(path: String, value: T) {
            val s: String? = when (value) { null -> null; is String -> value; else -> runCatching { mapper.writeValueAsString(value) }.getOrNull() }
            context?.getSharedPreferences("cs_keys", Context.MODE_PRIVATE)?.edit()?.putString(path, s)?.apply()
        }
        fun <T> setKey(folder: String, path: String, value: T) = setKey("$folder/$path", value)
        fun getKey(folder: String, path: String): String? = getKey("$folder/$path")
        fun removeKey(path: String) { context?.getSharedPreferences("cs_keys", Context.MODE_PRIVATE)?.edit()?.remove(path)?.apply() }
    }
}
