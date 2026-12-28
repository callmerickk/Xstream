package com.example.streamnest

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.Window
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext

/**
 * 0.9.58: while a page with its own place above the keyboard is on the screen, Android must not push the window up as well.
 * Each page used to remember the old setting and put it back when it left. When two of them overlapped for a moment (a tab
 * opened again quickly), the one leaving put the wrong setting back, and the message box was lifted twice, to the top of the
 * screen. Now they are counted: the setting stays until the last one has left.
 */
object KeyFit {
    private class Held(val before: Int) { var n = 0 }
    private val held = java.util.WeakHashMap<Window, Held>()
    fun hold(w: Window) { held.getOrPut(w) { Held(w.attributes.softInputMode) }.n++; w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE) }
    fun free(w: Window) { val h = held[w] ?: return; if (--h.n <= 0) { held.remove(w); w.setSoftInputMode(h.before) } }
    fun window(c: Context): Window? = generateSequence(c) { (it as? ContextWrapper)?.baseContext }.filterIsInstance<Activity>().firstOrNull()?.window
}

@Composable
fun KeepKeyboardFit() {
    val ctx = LocalContext.current
    DisposableEffect(Unit) { val w = KeyFit.window(ctx); w?.let { KeyFit.hold(it) }; onDispose { w?.let { KeyFit.free(it) } } }
}
