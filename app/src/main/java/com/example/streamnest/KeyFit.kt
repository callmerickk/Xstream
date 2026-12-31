package com.example.streamnest

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.Window
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.ui.composed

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

/**
 * 0.9.81: how much of the window Android itself took away for the keyboard. Some phones shrink the window for the
 * keyboard although the app draws behind it, and still report the keyboard's inset: counting both lifted Xconnect's
 * message box to the top. Its height without the keyboard is remembered (per width, so turning the phone starts again);
 * what is missing now is the shrink.
 */
@Composable
fun rememberWindowShrink(): androidx.compose.runtime.IntState {
    val view = androidx.compose.ui.platform.LocalView.current
    val shrink = androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(0) }
    DisposableEffect(view) {
        val root = view.rootView
        var full = 0; var width = -1
        val l = android.view.ViewTreeObserver.OnGlobalLayoutListener {
            val h = root.height; if (h <= 0) return@OnGlobalLayoutListener
            if (root.width != width) { width = root.width; full = 0 }
            val kb = androidx.core.view.ViewCompat.getRootWindowInsets(root)?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime()) == true
            if (!kb || full == 0) full = h
            val s = (full - h).coerceAtLeast(0)
            if (shrink.intValue != s) { shrink.intValue = s; if (s > 0) ActLog.add("KEYBOARD", "the window was made ${s}px shorter for the keyboard · its inset is not added again") }
        }
        root.viewTreeObserver.addOnGlobalLayoutListener(l); l.onGlobalLayout()
        onDispose { root.viewTreeObserver.removeOnGlobalLayoutListener(l) }
    }
    return shrink
}

/** Like imePadding, but only the part of the keyboard the window doesn't already make room for ([rememberWindowShrink]). */
fun androidx.compose.ui.Modifier.keyboardPad(): androidx.compose.ui.Modifier = composed {
    val shrink = rememberWindowShrink()
    val ime = WindowInsets.ime
    this.then(androidx.compose.ui.Modifier.layout { m, c ->
        val pad = (ime.getBottom(this) - shrink.intValue).coerceAtLeast(0)
        val p = m.measure(c.offset(vertical = -pad))
        layout(c.constrainWidth(p.width), c.constrainHeight(p.height + pad)) { p.place(0, 0) }
    })
}
