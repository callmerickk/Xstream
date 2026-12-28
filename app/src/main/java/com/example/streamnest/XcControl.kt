package com.example.streamnest

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.accessibilityservice.GestureDescription
import android.app.KeyguardManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 0.9.58 Phone control: a friend taps and scrolls on your phone while you share your screen with them in a call.
 *
 * Its rules (the owner's, 28 Dec 2026):
 *  - Only in a call that is end-to-end encrypted, only while this phone shares its screen, only the friend in that call.
 *  - The phone's owner allows a friend once (kept here, taken back in the chat's info). Nothing in the app can switch it on
 *    from the other side, and Android itself asks for the "Xconnect phone control" switch and for every screen share.
 *  - A red sign with Stop is on the owner's screen the whole time. Stop, ending the share or the call ends it at once.
 *  - Bank and payment apps, password fields and the lock screen are covered: no touches go in and no picture goes out.
 *  - The owner's own finger always wins.
 * Everything goes through the call's own data channel, from phone to phone; no server sees or carries it.
 */
object XcControl {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var app: Context? = null
    private fun sp() = app?.getSharedPreferences("xcControl", Context.MODE_PRIVATE)
    val changed = MutableStateFlow(0)
    val can get() = Build.VERSION.SDK_INT >= 26

    fun init(ctx: Context) {
        if (app != null) return
        app = ctx.applicationContext
        // The share or the call ended, or the link is gone: so is the control, on both sides.
        scope.launch { combine(Call.screenOn, Call.linked, Call.endToEnd) { s, l, e -> Triple(s, l, e) }.collect { (s, l, e) ->
            val w = by.value ?: asked.value?.first; if (w != null && (!s || w !in l || !e)) stop("the share or the call ended") } }
        scope.launch { combine(Call.friendScreens, Call.linked) { s, l -> s to l }.collect { (s, l) ->
            val f = friend; if (f != null && (f !in s || f !in l)) { friend = null; helper.value = Helper.Off } } }
    }

    // ───────── the friend's side: controlling ─────────
    enum class Helper { Off, Asking, Setup, On }
    val helper = MutableStateFlow(Helper.Off)
    /** Why the friend's screen is covered now: "" (it isn't), "money", "secret" or "locked". */
    val cover = MutableStateFlow("")
    private var friend: String? = null
    private var waiting: Job? = null

    fun take(uid: String, name: String) {
        if (helper.value != Helper.Off) return
        if (!Call.endToEnd.value) { XcToast.show("This works only in an encrypted call. Both of you need the newest Xstream"); return }
        friend = uid; heard = false; helper.value = Helper.Asking; cover.value = ""
        Call.control(uid, "ask")
        waiting?.cancel(); waiting = scope.launch { delay(5_000); if (helper.value == Helper.Asking && friend == uid && !heard) { leave(false); XcToast.show("$name needs the newest Xstream for this") } }
    }
    @Volatile private var heard = false
    fun send(m: String) { if (helper.value == Helper.On) friend?.let { Call.control(it, m) } }
    fun leave(tell: Boolean = true) { val f = friend; friend = null; helper.value = Helper.Off; cover.value = ""; if (tell && f != null) Call.control(f, "end") }

    // ───────── the owner's side: being controlled ─────────
    /** A friend asks (uid, name): the question is on the call screen. */
    val asked = MutableStateFlow<Pair<String, String>?>(null)
    /** Allowed, but Android's own switch is still off. */
    val setup = MutableStateFlow(false)
    /** Who controls this phone now. */
    val by = MutableStateFlow<String?>(null)
    private var byName = ""

    fun allowed(uid: String) = sp()?.getBoolean("ok_$uid", false) == true
    fun takeBack(uid: String) { sp()?.edit()?.remove("ok_$uid")?.apply(); changed.value++; if (by.value == uid) stop("taken back") }
    fun yes() { val (u, n) = asked.value ?: return; sp()?.edit()?.putBoolean("ok_$u", true)?.apply(); changed.value++; ActLog.add("XCALL", "phone control: a friend was allowed"); begin(u, n) }
    fun no() { val (u, _) = asked.value ?: return; asked.value = null; setup.value = false; Call.control(u, "no"); bell(null) }

    /** Something came through the call's own channel from [uid]. */
    fun heard(uid: String, m: String) { if (m.length <= 64) scope.launch { runCatching { on(uid, m) }.onFailure { ActLog.add("XCALL", "phone control: ${it.javaClass.simpleName}") } } }
    private fun on(uid: String, m: String) {
        // From the phone I control.
        if (uid == friend) when {
            m == "on" -> { heard = true; cover.value = ""; helper.value = Helper.On; return }
            m == "wait" -> { heard = true; return }
            m == "setup" -> { heard = true; helper.value = Helper.Setup; return }
            m == "no" -> { leave(false); XcToast.show("Not allowed this time"); return }
            m == "off" -> { if (helper.value == Helper.On) XcToast.show("The control ended"); leave(false); return }
            m.startsWith("cover ") -> { cover.value = m.substring(6).takeIf { it in setOf("money", "secret", "locked") } ?: ""; return }
            m == "cover" -> { cover.value = ""; return }
        }
        // From the friend who asks for, or has, the control of this phone.
        if (m == "ask") {
            if (!can || !Call.screenOn.value || !Call.endToEnd.value || by.value != null && by.value != uid) { Call.control(uid, "no"); return }
            val name = XcCalls.state.value?.takeIf { it.peer == uid }?.peerName ?: return
            if (allowed(uid)) begin(uid, name) else { asked.value = uid to name; setup.value = false; Call.control(uid, "wait"); show(name) }
            return
        }
        if (m == "end" && (by.value == uid || asked.value?.first == uid)) { stop("your friend ended it", tell = false); return }
        if (by.value != uid) return
        val s = XcControlService.live ?: return
        val p = m.split(' ')
        when (p[0]) {
            "d", "m", "u" -> s.touch(p[0], p.getOrNull(1)?.toFloatOrNull() ?: return, p.getOrNull(2)?.toFloatOrNull() ?: return, p.getOrNull(3)?.toLongOrNull() ?: return)
            "x" -> s.letGo()
            "back", "home", "recent" -> s.nav(p[0])
        }
    }

    private fun begin(uid: String, name: String) {
        val s = XcControlService.live
        if (s == null) { asked.value = uid to name; setup.value = true; Call.control(uid, "setup"); show(name); return }
        asked.value = null; setup.value = false; by.value = uid; byName = name
        Call.control(uid, "on"); s.start(name); bell(null)
        ActLog.add("XCALL", "phone control: started")
    }
    /** Android's switch was just turned on: go on where it stopped. */
    internal fun ready() { val (u, n) = asked.value ?: return; if (setup.value && allowed(u) && Call.screenOn.value) begin(u, n) }

    fun stop(why: String = "Stop", tell: Boolean = true) {
        val u = by.value ?: asked.value?.first; val was = by.value != null
        by.value = null; asked.value = null; setup.value = false; bell(null)
        XcControlService.live?.end()
        Call.hideScreen(false)
        if (tell && u != null) Call.control(u, "off")
        if (was) { ActLog.add("XCALL", "phone control: ended ($why)"); XcToast.show("$byName no longer controls this phone") }
    }
    internal fun covered(why: String) { val u = by.value ?: return; Call.hideScreen(why.isNotEmpty()); Call.control(u, if (why.isEmpty()) "cover" else "cover $why") }

    /** The owner is usually in another app while sharing: the call comes to the front, or a note asks. */
    private fun show(name: String) {
        val c = app ?: return
        val open = Intent(c, XcCallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        runCatching { c.startActivity(open) }
        bell(name, open)
    }
    private fun bell(name: String?, open: Intent? = null) {
        val c = app ?: return; val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (name == null || open == null) { nm.cancel(7741); return }
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(android.app.NotificationChannel("xc_control", "Xconnect phone control", NotificationManager.IMPORTANCE_HIGH))
        runCatching { nm.notify(7741, NotificationCompat.Builder(c, "xc_control").setSmallIcon(R.drawable.ic_stat_signal).setColor(0xFFE8323F.toInt())
            .setContentTitle("$name wants to control this phone").setContentText("Tap to answer").setPriority(NotificationCompat.PRIORITY_HIGH).setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(c, 7741, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)).build()) }
    }

    /** Android's page with the switch, with ours marked where the phone supports it. */
    fun openSwitch(ctx: Context) {
        val me = android.content.ComponentName(ctx, XcControlService::class.java).flattenToString()
        val x = android.os.Bundle().apply { putString(":settings:fragment_args_key", me) }
        runCatching { ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).putExtra(":settings:fragment_args_key", me).putExtra(":settings:show_fragment_args", x).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
    fun openInfo(ctx: Context) { runCatching { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
}

/** Android's side of it: puts the friend's touches on the screen. It does nothing at all (no events are read) while nobody
 *  controls the phone. */
class XcControlService : AccessibilityService() {
    companion object { @Volatile var live: XcControlService? = null }
    private val main = Handler(Looper.getMainLooper())
    private var on = false
    private var why = ""
    private var bar: View? = null

    override fun onServiceConnected() { live = this; quiet(true); XcControl.init(applicationContext); XcControl.ready() }
    override fun onUnbind(intent: Intent?): Boolean { val was = on; live = null; if (was) XcControl.stop("Android's switch was turned off"); end(); return super.onUnbind(intent) }
    override fun onDestroy() { live = null; end(); super.onDestroy() }
    override fun onInterrupt() {}
    override fun onAccessibilityEvent(e: AccessibilityEvent?) { if (on) { main.removeCallbacks(look); main.postDelayed(look, 30) } }

    private fun quiet(q: Boolean) { runCatching { serviceInfo = serviceInfo.apply {
        eventTypes = if (q) 0 else AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or AccessibilityEvent.TYPE_WINDOWS_CHANGED or AccessibilityEvent.TYPE_VIEW_FOCUSED
        flags = if (q) 0 else AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        notificationTimeout = 0 } } }

    fun start(name: String) { if (on) end(); on = true; why = ""; quiet(false); showBar(name); look.run() }
    fun end() { on = false; main.removeCallbacksAndMessages(null); if (Build.VERSION.SDK_INT >= 26) reset(); runCatching { bar?.let { (getSystemService(WINDOW_SERVICE) as WindowManager).removeView(it) } }; bar = null; why = ""; quiet(true) }

    // ── what must stay covered ──
    private val look = object : Runnable { override fun run() {
        if (!on) return
        main.removeCallbacks(this); main.postDelayed(this, 350)
        val w = runCatching { reason() }.getOrDefault(why)
        if (w != why) { why = w; if (w.isNotEmpty()) letGo(); XcControl.covered(w) }
    } }
    private val names = HashMap<String, Boolean>()
    private fun money(pkg: String) = names.getOrPut(pkg) { XcMoney.covers(pkg, runCatching { packageManager.run { getApplicationLabel(getApplicationInfo(pkg, 0)).toString() } }.getOrDefault("")) }
    private fun reason(): String {
        if ((getSystemService(KEYGUARD_SERVICE) as KeyguardManager).isKeyguardLocked) return "locked"
        val roots = windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }.mapNotNull { it.root } + listOfNotNull(rootInActiveWindow)
        if (roots.mapNotNull { it.packageName?.toString() }.distinct().any { it != packageName && money(it) }) return "money"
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
    private var stroke: Any? = null      // GestureDescription.StrokeDescription (Android 8+)
    private var last: P? = null
    private var down = false; private var up = false; private var busy = false; private var turn = 0

    private fun size(): Pair<Int, Int> { val w = getSystemService(WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= 30) w.maximumWindowMetrics.bounds.let { it.width() to it.height() } else android.util.DisplayMetrics().also { @Suppress("DEPRECATION") w.defaultDisplay.getRealMetrics(it) }.let { it.widthPixels to it.heightPixels } }

    fun touch(kind: String, x: Float, y: Float, t: Long) {
        if (!on || Build.VERSION.SDK_INT < 26) return
        if (why.isNotEmpty()) return
        val (w, h) = size(); val (pw, ph) = Call.screenSize
        val at = XcAim.at(x, y, pw, ph, w, h)
        when (kind) {
            "d" -> { reset(); if (at == null) return; down = true; up = false; last = P(at.first, at.second, t); piece() }
            "m" -> if (down && !up && at != null) { todo.addLast(P(at.first, at.second, t)); if (!busy) piece() }
            "u" -> if (down) { if (at != null) todo.addLast(P(at.first, at.second, t)); up = true; if (!busy) piece() }
        }
    }
    /** The finger is taken off without an end (the control stopped, a covered app came up). */
    fun letGo() { if (Build.VERSION.SDK_INT >= 26 && down) { todo.clear(); up = true; if (!busy) piece() } }
    @RequiresApi(26) private fun reset() { turn++; todo.clear(); stroke = null; last = null; down = false; up = false; busy = false }

    @RequiresApi(26)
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
        val s = runCatching { (stroke as? GestureDescription.StrokeDescription)?.continueStroke(path, 0, ms, more) ?: GestureDescription.StrokeDescription(path, 0, ms, more) }.getOrNull() ?: return reset()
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
                setOnClickListener { XcControl.stop() } }, LinearLayout.LayoutParams(-2, dp(30)).apply { marginStart = dp(12) })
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
        if (runCatching { wm.addView(row, lp) }.isSuccess) bar = row else main.post { XcControl.stop("the sign couldn't be shown") }
    }
}
