package com.example.xcontrol

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.accessibilityservice.GestureDescription
import android.app.KeyguardManager
import android.content.Intent
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.LinearLayout
import android.widget.TextView

/** Android's side of it: puts the friend's touches on the screen. It does nothing at all (no events are read) while nobody
 *  controls the phone. */
class Hand : AccessibilityService() {
    companion object { @Volatile var live: Hand? = null }
    private val main = Handler(Looper.getMainLooper())
    private var on = false
    private var why = ""
    private var bar: View? = null

    override fun onServiceConnected() { live = this; quiet(true); Link.tell(Link.READY, 1) }
    override fun onUnbind(intent: Intent?): Boolean { val was = on; live = null; Link.tell(Link.READY, 0); if (was) Link.tell(Link.STOP); end(); return super.onUnbind(intent) }
    override fun onDestroy() { live = null; end(); super.onDestroy() }
    override fun onInterrupt() {}
    override fun onAccessibilityEvent(e: AccessibilityEvent?) { if (on) { main.removeCallbacks(look); main.postDelayed(look, 30) } }

    private fun quiet(q: Boolean) { runCatching { serviceInfo = serviceInfo.apply {
        eventTypes = if (q) 0 else AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or AccessibilityEvent.TYPE_WINDOWS_CHANGED or AccessibilityEvent.TYPE_VIEW_FOCUSED
        flags = if (q) 0 else AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        notificationTimeout = 0 } } }

    private var pic = 0 to 0
    fun start(name: String, w: Int, h: Int) { if (on) end(); pic = w to h; on = true; why = ""; quiet(false); showBar(name); look.run() }
    fun end() { on = false; main.removeCallbacksAndMessages(null); reset(); runCatching { bar?.let { (getSystemService(WINDOW_SERVICE) as WindowManager).removeView(it) } }; bar = null; why = ""; quiet(true) }

    // ── what must stay covered ──
    private val look = object : Runnable { override fun run() {
        if (!on) return
        main.removeCallbacks(this); main.postDelayed(this, 350)
        val w = runCatching { reason() }.getOrDefault(why)
        if (w != why) { why = w; if (w.isNotEmpty()) letGo(); Link.tell(Link.COVER, text = w) }
    } }
    private val names = HashMap<String, Boolean>()
    private fun money(pkg: String) = names.getOrPut(pkg) { Money.covers(pkg, runCatching { packageManager.run { getApplicationLabel(getApplicationInfo(pkg, 0)).toString() } }.getOrDefault("")) }
    private fun reason(): String {
        if ((getSystemService(KEYGUARD_SERVICE) as KeyguardManager).isKeyguardLocked) return "locked"
        val roots = windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }.mapNotNull { it.root } + listOfNotNull(rootInActiveWindow)
        if (roots.mapNotNull { it.packageName?.toString() }.distinct().any { it != Link.APP && money(it) }) return "money"
        if ((roots.mapNotNull { it.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) } + listOfNotNull(findFocus(AccessibilityNodeInfo.FOCUS_INPUT))).any(::secret)) return "secret"
        // Newer apps (Compose) don't say which field has the focus when asked: while the keyboard is open it is looked for.
        if (windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD } && roots.distinct().any(::hunt)) return "secret"
        return ""
    }

    private fun hunt(root: AccessibilityNodeInfo): Boolean {
        val q = ArrayDeque<AccessibilityNodeInfo>().apply { add(root) }; var seen = 0
        while (q.isNotEmpty() && seen++ < 500) { val n = q.removeFirst(); if (n.isFocused && secret(n)) return true; for (i in 0 until n.childCount) n.getChild(i)?.let(q::addLast) }
        return false
    }
    private fun secret(n: AccessibilityNodeInfo): Boolean {
        if (n.isPassword) return true
        val c = n.inputType and android.text.InputType.TYPE_MASK_CLASS; val v = n.inputType and android.text.InputType.TYPE_MASK_VARIATION
        return c == android.text.InputType.TYPE_CLASS_TEXT && v in setOf(android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD, android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, android.text.InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD) ||
            c == android.text.InputType.TYPE_CLASS_NUMBER && v == android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
    }

    // ── touches ──
    // The friend's finger is followed while it moves: short pieces of one stroke, each going on where the last one ended.
    private class P(val x: Float, val y: Float, val t: Long)
    private val todo = ArrayDeque<P>()
    private var stroke: GestureDescription.StrokeDescription? = null
    private var last: P? = null
    private var down = false; private var up = false; private var busy = false; private var turn = 0

    private fun size(): Pair<Int, Int> { val w = getSystemService(WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= 30) w.maximumWindowMetrics.bounds.let { it.width() to it.height() } else android.util.DisplayMetrics().also { @Suppress("DEPRECATION") w.defaultDisplay.getRealMetrics(it) }.let { it.widthPixels to it.heightPixels } }

    fun touch(kind: String, x: Float, y: Float, t: Long) {
        if (!on) return
        if (kind == "x") { letGo(); return }
        if (why.isNotEmpty()) return
        val (w, h) = size(); val at = Aim.at(x, y, pic.first, pic.second, w, h)
        when (kind) {
            "d" -> { reset(); if (at == null) return; down = true; up = false; last = P(at.first, at.second, t); piece() }
            "m" -> if (down && !up && at != null) { todo.addLast(P(at.first, at.second, t)); if (!busy) piece() }
            "u" -> if (down) { if (at != null) todo.addLast(P(at.first, at.second, t)); up = true; if (!busy) piece() }
        }
    }
    /** The finger is taken off without an end (the control stopped, a covered app came up). */
    fun letGo() { if (down) { todo.clear(); up = true; if (!busy) piece() } }
    private fun reset() { turn++; todo.clear(); stroke = null; last = null; down = false; up = false; busy = false }

    private fun piece() {
        val from = last ?: return; val my = turn
        val path = Path().apply { moveTo(from.x, from.y) }
        var to = from; while (todo.isNotEmpty()) { val p = todo.removeFirst(); if (p.x != to.x || p.y != to.y) path.lineTo(p.x, p.y); to = p }
        val more = !up
        // A finger that rests: Android takes no empty piece (it would drop the touch), the stroke simply waits for the next move.
        if (more && stroke != null && to === from) return
        if (more && stroke != null && to.x == from.x && to.y == from.y) { last = to; return }
        // As long as the finger really took, but never so long that it falls behind.
        val ms = if (to === from) 10L else (to.t - from.t).coerceIn(12L, 60L)
        val s = runCatching { stroke?.continueStroke(path, 0, ms, more) ?: GestureDescription.StrokeDescription(path, 0, ms, more) }.getOrNull() ?: return reset()
        last = to; stroke = s; busy = true
        val ok = dispatchGesture(GestureDescription.Builder().addStroke(s).build(), object : GestureResultCallback() {
            override fun onCompleted(g: GestureDescription?) { if (my != turn) return; busy = false; if (!more) reset() else piece() }
            // The owner touched the screen: their finger wins, the friend starts again with a new touch.
            override fun onCancelled(g: GestureDescription?) { if (my == turn) reset() }
        }, main)
        if (!ok) reset()
    }

    fun nav(k: String) { if (!on || why == "locked") return; letGo(); performGlobalAction(when (k) { "back" -> GLOBAL_ACTION_BACK; "home" -> GLOBAL_ACTION_HOME; else -> GLOBAL_ACTION_RECENTS }) }

    // ── the red sign ──
    private fun showBar(name: String) {
        val d = resources.displayMetrics.density; fun dp(v: Int) = (v * d).toInt()
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), 0, dp(5), 0); elevation = 6 * d
            background = GradientDrawable().apply { setColor(0xFFE8323F.toInt()); cornerRadius = 20 * d }
            addView(TextView(context).apply { text = "${name.take(18)} controls this phone"; setTextColor(-1); textSize = 13f; maxLines = 1; typeface = android.graphics.Typeface.DEFAULT_BOLD })
            addView(TextView(context).apply { text = "Stop"; setTextColor(0xFF9C1020.toInt()); textSize = 13f; typeface = android.graphics.Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER; setPadding(dp(14), 0, dp(14), 0)
                background = GradientDrawable().apply { setColor(-1); cornerRadius = 16 * d }; contentDescription = "Stop the phone control"
                setOnClickListener { Link.tell(Link.STOP); end() } }, LinearLayout.LayoutParams(-2, dp(30)).apply { marginStart = dp(12) })
        }
        val lp = WindowManager.LayoutParams(-2, dp(40), WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT)
            .apply { gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL; y = dp(38); title = "Xconnect phone control" }
        // It can be moved out of the way, but not off the screen.
        var sx = 0f; var sy = 0f; var ox = 0; var oy = 0
        row.setOnTouchListener { v, e -> when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; ox = lp.x; oy = lp.y; true }
            MotionEvent.ACTION_MOVE -> { val (w, h) = size(); val lim = ((w - v.width) / 2).coerceAtLeast(0); lp.x = (ox + (e.rawX - sx).toInt()).coerceIn(-lim, lim); lp.y = (oy + (e.rawY - sy).toInt()).coerceIn(0, h - dp(90)); runCatching { wm.updateViewLayout(v, lp) }; true }
            else -> false } }
        // No sign, no control.
        if (runCatching { wm.addView(row, lp) }.isSuccess) bar = row else main.post { Link.tell(Link.STOP); end() }
    }
}
