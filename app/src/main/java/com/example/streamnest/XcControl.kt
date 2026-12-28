package com.example.streamnest

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.provider.Settings
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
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
 * The touches themselves are made by the add-on "Xconnect phone control" (module control/), installed only by who needs it.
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
            val w = by.value ?: asked.value?.first ?: tryFor; if (w != null && (!s || w !in l || !e)) stop("the share or the call ended") } }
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
    /** 0 = the question, 1 = the add-on isn't here yet, 2 = Android's own switch is still off. */
    val setup = MutableStateFlow(0)
    /** The add-on's download, 0..1; null = none. */
    val loading = MutableStateFlow<Float?>(null)
    /** Who controls this phone now. */
    val by = MutableStateFlow<String?>(null)
    private var byName = ""

    fun allowed(uid: String) = sp()?.getBoolean("ok_$uid", false) == true
    fun takeBack(uid: String) { sp()?.edit()?.remove("ok_$uid")?.apply(); changed.value++; if (by.value == uid) stop("taken back") }
    fun yes() { val (u, n) = asked.value ?: return; sp()?.edit()?.putBoolean("ok_$u", true)?.apply(); changed.value++; ActLog.add("XCALL", "phone control: a friend was allowed"); begin(u, n) }
    fun no() { val (u, _) = asked.value ?: return; trying?.cancel(); tryFor = null; asked.value = null; setup.value = 0; Call.control(u, "no"); bell(null) }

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
            if (allowed(uid)) begin(uid, name) else { asked.value = uid to name; setup.value = 0; Call.control(uid, "wait"); show(name) }
            return
        }
        if (m == "end" && (by.value == uid || asked.value?.first == uid || tryFor == uid)) { stop("your friend ended it", tell = false); return }
        if (by.value != uid) return
        val p = m.split(' ')
        when (p[0]) {
            "d", "m", "u" -> XcHand.touch(p[0], p.getOrNull(1)?.toFloatOrNull() ?: return, p.getOrNull(2)?.toFloatOrNull() ?: return, p.getOrNull(3)?.toLongOrNull() ?: return)
            "x" -> XcHand.touch("x", 0f, 0f, 0)
            "back", "home", "recent" -> XcHand.nav(p[0])
        }
    }

    private var trying: Job? = null; private var tryFor: String? = null
    /** What is covered on this phone now ("" = nothing). */
    val covers = MutableStateFlow("")
    private fun begin(uid: String, name: String) {
        val c = app ?: return; trying?.cancel(); tryFor = uid
        trying = scope.launch {
            // Waits here, quietly, until the add-on is installed and switched on; then it goes on by itself.
            var told = false; var quick = if (XcHand.here(c)) 8 else 0   // the add-on needs a moment to answer: no question for that
            while (true) {
                if (!Call.screenOn.value) return@launch
                val need = when { !XcHand.here(c) -> 1; !XcHand.ready(c) -> 2; else -> 0 }
                if (need == 0) break
                if (quick-- > 0) { delay(150); continue }
                if (setup.value != need || asked.value == null) { asked.value = uid to name; setup.value = need }
                if (!told) { told = true; Call.control(uid, "setup"); show(name) }
                delay(700)
            }
            asked.value = null; setup.value = 0; tryFor = null; covers.value = ""; by.value = uid; byName = name
            Call.control(uid, "on"); XcHand.start(name); bell(null)
            ActLog.add("XCALL", "phone control: started")
        }
    }

    /** Gets the small add-on from Xstream's own releases and opens Android's installer. */
    fun getAddOn(ctx: Context) {
        if (loading.value != null) return
        loading.value = 0f
        scope.launch {
            val why = kotlinx.coroutines.withContext(Dispatchers.IO) { runCatching {
                val f = java.io.File(java.io.File(ctx.cacheDir, "updates").apply { mkdirs() }, "xconnect-control.apk")
                Api.http.newCall(okhttp3.Request.Builder().url("https://github.com/${BuildConfig.UPDATE_REPO}/releases/latest/download/Xconnect-control.apk").build()).execute().use { r ->
                    if (!r.isSuccessful) return@runCatching "It couldn't be downloaded (${r.code})"
                    val all = r.body!!.contentLength(); r.body!!.byteStream().use { i -> f.outputStream().use { o -> val b = ByteArray(32_768); var n = 0L; while (true) { val k = i.read(b); if (k < 0) break; o.write(b, 0, k); n += k; if (all > 0) loading.value = n.toFloat() / all } } }
                }
                // Only the real one: our add-on, signed like this app.
                val pm = ctx.packageManager
                @Suppress("DEPRECATION") val a = pm.getPackageArchiveInfo(f.path, android.content.pm.PackageManager.GET_SIGNATURES)
                @Suppress("DEPRECATION") val me = pm.getPackageInfo(ctx.packageName, android.content.pm.PackageManager.GET_SIGNATURES)
                @Suppress("DEPRECATION") if (a?.packageName != XcHand.PKG || a.signatures?.toSet() != me.signatures?.toSet()) { f.delete(); return@runCatching "The file wasn't right. Try again" }
                null
            }.getOrElse { "It couldn't be downloaded. Check your internet" } }
            loading.value = null
            if (why != null) { XcToast.show(why); return@launch }
            openInstaller(ctx)
        }
    }
    private fun openInstaller(ctx: Context) {
        if (Build.VERSION.SDK_INT >= 26 && !ctx.packageManager.canRequestPackageInstalls()) {
            XcToast.show("Allow Xstream to install, then tap Install again")
            runCatching { ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, android.net.Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }; return
        }
        val u = androidx.core.content.FileProvider.getUriForFile(ctx, "${ctx.packageName}.updates", java.io.File(java.io.File(ctx.cacheDir, "updates"), "xconnect-control.apk"))
        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(u, "application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { XcToast.show("Couldn't open the installer") }
    }

    fun stop(why: String = "Stop", tell: Boolean = true) {
        val u = by.value ?: asked.value?.first ?: tryFor; val was = by.value != null
        trying?.cancel(); tryFor = null; covers.value = ""; by.value = null; asked.value = null; setup.value = 0; bell(null)
        XcHand.end()
        Call.hideScreen(false)
        if (tell && u != null) Call.control(u, "off")
        if (was) { ActLog.add("XCALL", "phone control: ended ($why)"); XcToast.show("$byName no longer controls this phone") }
    }
    internal fun covered(why: String) { val u = by.value ?: return; covers.value = why; Call.hideScreen(why.isNotEmpty()); Call.control(u, if (why.isEmpty()) "cover" else "cover $why") }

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
        val me = "${XcHand.PKG}/com.example.xcontrol.Hand"
        val x = android.os.Bundle().apply { putString(":settings:fragment_args_key", me) }
        runCatching { ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).putExtra(":settings:fragment_args_key", me).putExtra(":settings:show_fragment_args", x).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
    fun openInfo(ctx: Context) { runCatching { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:${XcHand.PKG}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
}

/** The line to the add-on on this phone (module control/, Link.kt: the same numbers). */
internal object XcHand {
    const val PKG = "com.example.xstream.control"
    private var out: Messenger? = null; private var on = false; private var bound = false
    private val ear = Messenger(object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(m: Message) { when (m.what) {
            10 -> on = m.arg1 == 1
            11 -> XcControl.covered(m.data.getString("t").orEmpty())
            12 -> XcControl.stop()
        } }
    })
    private val line = object : android.content.ServiceConnection {
        override fun onServiceConnected(n: android.content.ComponentName?, b: android.os.IBinder?) { out = Messenger(b); say(1) }
        override fun onServiceDisconnected(n: android.content.ComponentName?) { out = null; on = false; if (XcControl.by.value != null) XcControl.stop("the add-on was closed") }
        override fun onBindingDied(n: android.content.ComponentName?) { drop() }
    }
    private var ctx: Context? = null
    private fun say(what: Int, a: Int = 0, b: Int = 0, put: android.os.Bundle.() -> Unit = {}) { runCatching { out?.send(Message.obtain(null, what, a, b).apply { replyTo = ear; data = android.os.Bundle().apply(put) }) } }
    fun here(c: Context) = runCatching { c.packageManager.getPackageInfo(PKG, 0) }.isSuccess
    /** true once the add-on answers and Android's switch is on (asked again and again until then). */
    fun ready(c: Context): Boolean {
        if (!bound) { ctx = c.applicationContext; bound = runCatching { c.applicationContext.bindService(Intent().setClassName(PKG, "com.example.xcontrol.Link"), line, Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT) }.getOrDefault(false); if (!bound) runCatching { c.applicationContext.unbindService(line) } }
        else if (out != null) say(1)
        return on && out != null
    }
    fun start(name: String) = say(2, Call.screenSize.first, Call.screenSize.second) { putString("t", name) }
    fun touch(k: String, x: Float, y: Float, at: Long) = say(3) { putString("t", k); putFloat("x", x); putFloat("y", y); putLong("at", at) }
    fun nav(k: String) = say(4) { putString("t", k) }
    fun end() { say(5); drop() }
    private fun drop() { if (bound) runCatching { ctx?.unbindService(line) }; bound = false; out = null; on = false }
}
