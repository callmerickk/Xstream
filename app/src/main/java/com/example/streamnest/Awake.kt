package com.example.streamnest

import android.app.Activity
import android.content.ContextWrapper
import android.view.Window
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext

/**
 * 0.9.79: the screen stays on while a video shows. The picture view alone asking for it was not enough on one phone
 * (RMX1851, Android 11), so the window itself holds it, counted, whatever player is on top.
 */
internal object Awake {
    private val held = java.util.WeakHashMap<Window, Int>()
    fun hold(w: Window) { val n = held[w] ?: 0; held[w] = n + 1; if (n == 0) w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    fun free(w: Window) { val n = (held[w] ?: return) - 1; if (n <= 0) { held.remove(w); w.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) } else held[w] = n }
}

@Composable
internal fun KeepScreenOn(on: Boolean = true) {
    val ctx = LocalContext.current
    DisposableEffect(on, ctx) {
        val w = if (on) generateSequence(ctx) { (it as? ContextWrapper)?.baseContext }.filterIsInstance<Activity>().firstOrNull()?.window else null
        w?.let { Awake.hold(it) }
        onDispose { w?.let { Awake.free(it) } }
    }
}
