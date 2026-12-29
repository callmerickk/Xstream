package com.example.streamnest

import android.app.Activity
import android.app.Application
import android.app.KeyguardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.findViewTreeOnBackPressedDispatcherOwner
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch

/**
 * Control inside Xstream only: a friend's taps go to this app's own windows, never to another app, so nothing has to be
 * installed and no Android setting is needed. The rules are XcControl's: only while the owner shares the screen in an
 * end-to-end encrypted call, only after they allowed this friend, with a red Stop sign on every page.
 * The call screen, the private space, passwords and the lock screen take no taps.
 */
internal object XcInside {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    /** "Home" on the friend's pill: Xstream's own Home. */
    val goHome = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private var front: Activity? = null
    private var on = false
    private var name = ""
    private var watch: Job? = null
    private var why = ""; private var keys = false

    fun init(app: Application) = app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
        override fun onActivityResumed(a: Activity) { front = a; if (on) dress(a) }
        override fun onActivityPaused(a: Activity) { if (front === a) { cancel(); front = null } }
        override fun onActivityCreated(a: Activity, b: Bundle?) {}
        override fun onActivityStarted(a: Activity) {}
        override fun onActivityStopped(a: Activity) {}
        override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
        override fun onActivityDestroyed(a: Activity) { undress(a) }
    })

    fun seen(a: Activity) { if (front == null) front = a }

    fun start(ctx: Context, who: String) {
        on = true; name = who; why = "?"; keys = false
        front?.let { dress(it) }
        // They answered on the call screen: Xstream itself comes to the front.
        if (front == null || front is XcCallActivity) open(ctx)
        watch?.cancel(); watch = scope.launch { while (on) { look(); delay(250) } }
    }
    fun end() { on = false; watch?.cancel(); watch = null; cancel(); dressed.keys.toList().forEach { undress(it) } }

    private fun open(ctx: Context) { runCatching { ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)) } }

    // ───────── what may not be touched ─────────
    private var emptySince = 0L
    private fun look() {
        val a = front
        val now = when {
            a == null -> { val t = SystemClock.uptimeMillis(); if (emptySince == 0L) emptySince = t; if (t - emptySince < 700) return; if ((XcControl.context()?.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager)?.isKeyguardLocked == true) "locked" else "out" }
            else -> { emptySince = 0L; when { a is XcPrivateActivity -> "private"; a is XcCallActivity -> "out"; keyboard(a) && secret(a) -> "secret"; else -> "" } }
        }
        if (now != why) { why = now; if (now.isNotEmpty()) cancel(); XcControl.covered(now) }
        val k = now.isEmpty() && a != null && keyboard(a)
        if (k != keys) { keys = k; XcControl.tellKeys(k) }
    }
    private fun keyboard(a: Activity) = tops(a).any { ViewCompat.getRootWindowInsets(it)?.isVisible(WindowInsetsCompat.Type.ime()) == true }
    /** A password box anywhere on the page while the keyboard is open. */
    private fun secret(a: Activity) = tops(a).any { hidden(it) }
    private fun hidden(v: View): Boolean {
        if (v is android.widget.EditText && v.isFocused) { val t = v.inputType; val k = t and EditorInfo.TYPE_MASK_VARIATION; val c = t and EditorInfo.TYPE_MASK_CLASS
            if (c == EditorInfo.TYPE_CLASS_TEXT && (k == EditorInfo.TYPE_TEXT_VARIATION_PASSWORD || k == EditorInfo.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD || k == EditorInfo.TYPE_TEXT_VARIATION_WEB_PASSWORD) || c == EditorInfo.TYPE_CLASS_NUMBER && k == EditorInfo.TYPE_NUMBER_VARIATION_PASSWORD) return true }
        if (v is android.webkit.WebView && v.hasFocus()) return true   // a page's own password box can't be told apart
        if (v is RootForTest && secretNode(v.semanticsOwner.unmergedRootSemanticsNode)) return true
        if (v is ViewGroup) for (i in 0 until v.childCount) if (hidden(v.getChildAt(i))) return true
        return false
    }
    private fun secretNode(n: SemanticsNode): Boolean = n.config.getOrNull(SemanticsProperties.Password) != null || n.children.any { secretNode(it) }

    // ───────── windows ─────────
    private fun owner(c: Context?): Activity? { var x = c; while (x is ContextWrapper) { if (x is Activity) return x; x = x.baseContext }; return null }
    private fun all(): List<View> = runCatching {
        if (Build.VERSION.SDK_INT >= 29) android.view.inspector.WindowInspector.getGlobalWindowViews()
        else { val k = Class.forName("android.view.WindowManagerGlobal"); val g = k.getMethod("getInstance").invoke(null); @Suppress("UNCHECKED_CAST") (k.getDeclaredField("mViews").apply { isAccessible = true }.get(g) as List<View>).toList() }
    }.getOrDefault(emptyList())
    /** This page and the sheets, menus and dialogs over it, the lowest first. */
    private fun tops(a: Activity): List<View> { val d = a.window.decorView; return listOf(d) + all().filter { it !== d && it.isAttachedToWindow && it.visibility == View.VISIBLE && owner(it.context) === a } }

    private fun spot(v: View) = IntArray(2).also { v.getLocationOnScreen(it) }
    private fun inside(v: View, x: Float, y: Float): Boolean { val p = spot(v); return x >= p[0] && y >= p[1] && x < p[0] + v.width && y < p[1] + v.height }
    /** The window Android itself would give this touch to. */
    private fun under(a: Activity, x: Float, y: Float): View? {
        for (v in tops(a).asReversed()) {
            val f = (v.layoutParams as? WindowManager.LayoutParams)?.flags ?: 0
            if (f and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE != 0) continue
            if (inside(v, x, y) || f and (WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL) == 0) return v
        }
        return null
    }

    // ───────── touches ─────────
    private var target: View? = null; private var down = 0L; private var lastX = 0f; private var lastY = 0f
    private var own = 0L; private var sending = false

    /** The picture's own place (0..1) to a place on this screen, also when the phone was turned since the share began. */
    private fun place(x: Float, y: Float): Pair<Float, Float>? {
        val c = XcControl.context() ?: return null; val w = c.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val (sw, sh) = if (Build.VERSION.SDK_INT >= 30) w.maximumWindowMetrics.bounds.let { it.width().toFloat() to it.height().toFloat() }
            else android.util.DisplayMetrics().also { @Suppress("DEPRECATION") w.defaultDisplay.getRealMetrics(it) }.let { it.widthPixels.toFloat() to it.heightPixels.toFloat() }
        return map(x, y, Call.screenSize.first.toFloat(), Call.screenSize.second.toFloat(), sw, sh)
    }
    fun map(x: Float, y: Float, pw: Float, ph: Float, sw: Float, sh: Float): Pair<Float, Float>? {
        if (pw <= 0f || ph <= 0f) return x * sw to y * sh
        val s = minOf(pw / sw, ph / sh); val px = (x * pw - (pw - sw * s) / 2f) / s; val py = (y * ph - (ph - sh * s) / 2f) / s
        return if (px < 0f || py < 0f || px >= sw || py >= sh) null else px to py
    }

    fun touch(k: String, x: Float, y: Float, at: Long) {
        if (!on) return
        if (k == "x") { cancel(); return }
        val a = front
        if (a == null || why.isNotEmpty() || SystemClock.uptimeMillis() - own < 900) { cancel(); return }
        val p = place(x, y) ?: run { cancel(); return }
        if (k == "d") {
            cancel(); down = SystemClock.uptimeMillis()
            if (dressed[a]?.sign?.let { inside(it, p.first, p.second) } == true) return   // the Stop sign is the owner's
            target = under(a, p.first, p.second)
        }
        val v = target ?: return
        if (!v.isAttachedToWindow) { target = null; return }
        lastX = p.first; lastY = p.second
        push(v, when (k) { "d" -> MotionEvent.ACTION_DOWN; "m" -> MotionEvent.ACTION_MOVE; else -> MotionEvent.ACTION_UP }, down + at.coerceIn(0, 120_000))
        if (k == "u") target = null
    }
    private fun push(v: View, what: Int, time: Long) {
        val p = spot(v); val e = MotionEvent.obtain(down, time, what, lastX - p[0], lastY - p[1], 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
        sending = true
        try { v.dispatchTouchEvent(e) } catch (t: Exception) { ActLog.add("XCALL", "control: a touch failed: ${t.javaClass.simpleName}") } finally { sending = false; e.recycle() }
    }
    private fun cancel() { val v = target ?: return; target = null; if (v.isAttachedToWindow) push(v, MotionEvent.ACTION_CANCEL, SystemClock.uptimeMillis()) }

    fun nav(k: String) {
        if (!on) return; cancel()
        val a = front
        if (k == "home") { if (a !is MainActivity) XcControl.context()?.let { open(it) }; goHome.tryEmit(Unit); return }
        if (k != "back" || a == null || why.isNotEmpty() && why != "secret") return
        if (keyboard(a)) { (a.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(a.window.decorView.windowToken, 0); return }
        val v = tops(a).last { (((it.layoutParams as? WindowManager.LayoutParams)?.flags ?: 0) and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) == 0 }
        // Pages and dialogs that know Android's newer way back are told directly; menus still take the key.
        val b = runCatching { v.findViewTreeOnBackPressedDispatcherOwner() }.getOrNull() ?: (a as? androidx.activity.ComponentActivity)?.takeIf { v === a.window.decorView }
        if (b != null) { runCatching { b.onBackPressedDispatcher.onBackPressed() }.onFailure { ActLog.add("XCALL", "control: back failed: ${it.javaClass.simpleName}") }; return }
        val t = SystemClock.uptimeMillis()
        runCatching { v.dispatchKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 0)); v.dispatchKeyEvent(KeyEvent(t, t + 20, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK, 0)) }
            .onFailure { ActLog.add("XCALL", "control: back failed: ${it.javaClass.simpleName}") }
    }

    // ───────── typing: the friend's own keyboard writes into the open box ─────────
    private fun box(): Pair<InputConnection, EditorInfo>? {
        val a = front ?: return null; if (why.isNotEmpty()) return null
        for (v in tops(a).asReversed()) { val f = v.findFocus() ?: continue; val i = EditorInfo(); runCatching { f.onCreateInputConnection(i) }.getOrNull()?.let { return it to i } }
        return null
    }
    fun type(del: Int, text: String) { if (!on) return; val (c, _) = box() ?: return; runCatching { c.finishComposingText(); if (del > 0) c.deleteSurroundingTextInCodePoints(del.coerceAtMost(500), 0); if (text.isNotEmpty()) c.commitText(text, 1) } }
    fun enter() { if (!on) return; val (c, i) = box() ?: return
        val act = i.imeOptions and EditorInfo.IME_MASK_ACTION
        runCatching { if (act == EditorInfo.IME_ACTION_NONE || act == EditorInfo.IME_ACTION_UNSPECIFIED || i.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) c.commitText("\n", 1) else c.performEditorAction(act) } }

    // ───────── the red sign, and the owner's own finger ─────────
    private class Dress(val sign: View, val before: Window.Callback?, val mine: Window.Callback?)
    private val dressed = HashMap<Activity, Dress>()
    private fun dress(a: Activity) {
        if (a is XcCallActivity || dressed.containsKey(a)) return   // the call screen has its own Stop
        val root = a.window.decorView as? ViewGroup ?: return; val d = a.resources.displayMetrics.density
        val s = TextView(a).apply {
            text = "●  $name is using your Xstream  ·  Stop"; textSize = 13f; setTextColor(Color.WHITE); typeface = android.graphics.Typeface.DEFAULT_BOLD
            setPadding((14 * d).toInt(), (8 * d).toInt(), (14 * d).toInt(), (8 * d).toInt()); maxLines = 1
            background = GradientDrawable().apply { setColor(0xF2C21E2B.toInt()); cornerRadius = 40 * d }; elevation = 30 * d
            contentDescription = "$name is using your Xstream. Stop"; setOnClickListener { XcControl.stop() }
        }
        val top = ViewCompat.getRootWindowInsets(root)?.getInsets(WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.displayCutout())?.top ?: (28 * d).toInt()
        root.addView(s, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = top + (4 * d).toInt() })
        val was = a.window.callback
        val mine = was?.let { Mine(it) }?.also { a.window.callback = it }
        dressed[a] = Dress(s, was, mine)
    }
    private fun undress(a: Activity) { val x = dressed.remove(a) ?: return; runCatching { (x.sign.parent as? ViewGroup)?.removeView(x.sign) }; if (x.mine != null && a.window.callback === x.mine) a.window.callback = x.before }
    /** A touch by the owner always wins: the friend's finger is lifted and waits a moment. */
    private class Mine(val c: Window.Callback) : Window.Callback by c {
        override fun dispatchTouchEvent(e: MotionEvent): Boolean { if (!sending) { own = SystemClock.uptimeMillis(); cancel() }; return c.dispatchTouchEvent(e) }
        override fun onProvideKeyboardShortcuts(d: MutableList<android.view.KeyboardShortcutGroup>?, m: android.view.Menu?, i: Int) = c.onProvideKeyboardShortcuts(d, m, i)
        override fun onPointerCaptureChanged(h: Boolean) { if (Build.VERSION.SDK_INT >= 26) c.onPointerCaptureChanged(h) }
    }
}
