package com.example.streamnest

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.example.streamnest.xconnect.XcCallAction
import com.example.streamnest.xconnect.XcCallEffect
import com.example.streamnest.xconnect.XcCallEvent
import com.example.streamnest.xconnect.XcCallInfo
import com.example.streamnest.xconnect.XcCallMachine
import com.example.streamnest.xconnect.XcCallOutcome
import com.example.streamnest.xconnect.XcCallPhase
import com.example.streamnest.xconnect.XcCallRecord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request

/*
 * Xconnect calls v1 (claude/duet-xconnect-calls.md, 0.9.37). One-to-one voice and video calls between friends:
 * - the caller opens a private two-person room (Together.createCall, no video) and sends the friend a Social message of
 *   type `call` (from / fromName = who, code = the room, title = "video" or "voice", at = when, item = the call's id,
 *   plan = what: ring, accept, decline, busy, cancel, missed, end). No new Firebase paths: social/inbox and rooms.
 * - the friend's phone hears it at once (a live read of its inbox while the app runs; the 20 s inbox check also
 *   routes `call` here), rings with a full-screen page and a notification for 40 s; Accept joins the room and the
 *   existing Watch together WebRTC (Call.kt, own coturn relay) connects the phones.
 * - what the call is doing lives in [XcCallMachine] (xconnect/XcCallCore.kt, checked on the JVM); this file carries
 *   out its effects: messages, room, mic / camera, call sound, ringtone, notifications, foreground service, history.
 * Honest labels: the call's sound and picture are encrypted between the phones (WebRTC), but setting up the call goes
 * through Firebase, so the app says "Encrypted", never "end-to-end encrypted". No push yet: a phone rings only while
 * Xstream runs. Feature.xcCalls off (StreamX): nothing here starts.
 */
object XcCalls {
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val machine = XcCallMachine { System.currentTimeMillis() }
    private val effects = Channel<List<XcCallEffect>>(Channel.UNLIMITED)

    /** The call on screen (null = none). */
    val state = MutableStateFlow<XcCallInfo?>(null)
    /** Calls tab: newest first. */
    val history = MutableStateFlow<List<XcCallRecord>>(emptyList())
    /** Why the last call couldn't start (shown once by the call screen). */
    val notice = MutableStateFlow<String?>(null)

    @Volatile private var app: Context? = null
    private var ticker: Job? = null
    private var watcher: Job? = null
    private var inbox: Job? = null
    private val seenMsgs = java.util.Collections.synchronizedSet(LinkedHashSet<String>())

    fun init(ctx: Context) {
        if (!Feature.xcCalls) return
        synchronized(this) {
            if (app != null) return
            app = ctx.applicationContext
        }
        Call.init(ctx)
        (ctx.applicationContext as? android.app.Application)?.registerActivityLifecycleCallbacks(Front)
        loadHistory()
        io.launch { for (list in effects) list.forEach { e -> runCatching { run(e) }.onFailure { ActLog.add("XCALL", "step failed: ${it.javaClass.simpleName} ${it.message}") } } }
        inbox = io.launch { listen() }
        XcPush.register(ctx); XcWalls.resume(ctx)
        ConnectLocal.init(ctx); XcPriv.start(ctx)   // 0.9.45: alerts of the private space, when there is one
        io.launch { repeat(20) { if (Cloud.user.value != null) { Call.warmRelay(); return@launch }; delay(3000) } }   // 0.9.39: call servers ready before the first call
    }

    // ───────────── start / answer ─────────────

    /** Why a new call can't start now (null = it can). */
    fun cannotCall(): String? = when {
        !Feature.xcCalls -> "Calls aren't on in this app"
        Cloud.user.value == null -> "Sign in first"
        state.value?.phase?.over == false -> "You're already in a call"
        Together.code.value != null -> "Leave the watch party first"
        else -> null
    }

    /** Opens the call screen, which asks for the mic (and camera) and then dials [peer]. */
    fun call(ctx: Context, peer: String, name: String, video: Boolean) {
        init(ctx)
        cannotCall()?.let { Snack.show(it); XcToast.show(it); return }
        if (peer.isBlank() || peer == Together.me) return
        ctx.startActivity(Intent(ctx, XcCallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(XcCallActivity.DIAL_PEER, peer).putExtra(XcCallActivity.DIAL_NAME, name).putExtra(XcCallActivity.DIAL_VIDEO, video))
    }

    /** Called by the call screen once the permissions were answered. */
    internal fun dial(peer: String, name: String, video: Boolean) {
        cannotCall()?.let { notice.value = it; return }
        noCamera = false
        dispatch(XcCallEvent.Dial(java.util.UUID.randomUUID().toString().take(12), peer, name.ifBlank { "Friend" }, video))
    }

    /** 0.9.41: this video call is answered (or starts) with your camera off. */
    @Volatile private var noCamera = false
    fun accept(withCamera: Boolean = true) { noCamera = !withCamera; dispatch(XcCallEvent.Accept) }

    /** Brings the call screen back (from its small window, or from behind). */
    fun show(ctx: Context) { runCatching { ctx.startActivity(Intent(ctx, XcCallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }

    /** 0.9.41: your camera on or off during any call. Only your side changes: nobody is asked, and a friend can stay on
     *  audio. The call goes on when it's turned off. A video call's sound moves from the earpiece to the speaker. */
    fun camera(ctx: Context, on: Boolean) {
        if (state.value?.phase?.over != false) return
        shareEnd = null
        if (on) {
            Call.hdCamera = true
            Call.setCam(true)
            if (XcAudio.route.value == XcAudio.Route.Earpiece) XcAudio.set(ctx, XcAudio.Route.Speaker)
            XcCallService.start(ctx, true)
            XcSound.camOn(ctx)
        } else {
            Call.setCam(false)
            XcCallService.start(ctx, false)
            XcSound.camOff(ctx)
        }
        ActLog.add("XCALL", "camera ${if (on) "on" else "off"} during the call")
    }
    /** 0.9.53: your screen in the call. Android asked first; the call's service then has to say it shares the screen. */
    @Volatile internal var shareEnd: android.content.Intent? = null
    fun share(ctx: Context, data: android.content.Intent) {
        if (state.value?.phase?.over != false) return
        shareEnd = data
        XcCallService.start(ctx, false, screen = true)   // it starts the picture when Android has accepted it
    }
    fun stopShare(ctx: Context) { shareEnd = null; Call.stopScreen(); io.launch { delay(700); if (state.value?.phase?.over == false) XcCallService.start(ctx, Call.camOn.value) } }
    fun decline() = dispatch(XcCallEvent.Decline)
    /** 0.9.43: declines and sends [text] to your chat with the caller. */
    fun declineWith(text: String) {
        val c = state.value ?: return
        decline()
        io.launch {
            val ok = runCatching { Social.dm(Person(c.peer, c.peerName))?.let { Social.post(it, text) } }.getOrNull() == true
            if (!ok) XcToast.show("The message couldn't be sent")
        }
    }
    fun hangup() = dispatch(XcCallEvent.Hangup)
    internal fun refused(why: String) = dispatch(XcCallEvent.MediaRefused(why))

    fun dispatch(e: XcCallEvent) {
        val fx = synchronized(machine) { machine.handle(e).also { state.value = machine.call } }
        if (fx.isNotEmpty()) effects.trySend(fx)
        XcRingback.set(state.value?.takeIf { it.phase == XcCallPhase.Calling }?.let { if (it.remoteRinging) 2 else 1 } ?: 0)
        if (state.value != null) loops() else stopLoops()
    }

    // ───────────── effects ─────────────

    private suspend fun run(e: XcCallEffect) {
        val ctx = app ?: return
        when (e) {
            is XcCallEffect.Send -> {
                Social.sendRaw(e.to, SocialMsg(t = "call", item = e.id, plan = e.action, code = e.code, title = if (e.video) "video" else "voice", at = System.currentTimeMillis()))
                ActLog.add("XCALL", "sent ${e.action}")
            }
            XcCallEffect.OpenRoom -> {
                // 0.9.40: the friends list is read again only when this friend isn't known yet (it cost about a second per call).
                if (state.value?.peer?.let { Social.approved(it) } != true) runCatching { Social.refresh() }
                val code = Together.createCall()
                dispatch(if (code != null) XcCallEvent.RoomOpened(code) else XcCallEvent.RoomFailed("Couldn't start the call. Check your internet."))
            }
            is XcCallEffect.JoinRoom -> {
                if (!Social.approved(e.caller)) runCatching { Social.refresh() }
                val ok = e.code.length == 4 && Together.joinCall(e.code, e.caller, e.callerName)
                if (!ok) dispatch(XcCallEvent.RoomFailed("The call has ended"))
            }
            XcCallEffect.CloseRoom -> if (Together.callMode) Together.leave()
            is XcCallEffect.Media -> if (e.on) mediaOn(ctx, e.video) else mediaOff(ctx)
            is XcCallEffect.Ring -> if (e.on) XcRinger.start(ctx, state.value?.peer.orEmpty()) else { XcRinger.stop(state.value?.phase?.name?.lowercase() ?: "call over"); XcCallNotify.cancelIncoming(ctx); XcCallNotify.quiet = false }
            is XcCallEffect.ShowIncoming -> {
                // 0.9.81: the call showed twice (the full-screen page and the banner over it, also in Music or Xpress).
                // Inside Xconnect: only the full-screen page, its notification stays quiet. Anywhere else: only the banner
                // (Android still opens the full page by itself when the phone is locked).
                // 0.9.86: a locked or dark phone always gets the full-screen call (Android shows it over the lock screen),
                // also when Xconnect was open before the phone was locked.
                val locked = runCatching { (ctx.getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager).isKeyguardLocked || !(ctx.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager).isInteractive }.getOrDefault(false)
                val inside = Front.inXconnect() && !locked
                XcCallNotify.quiet = inside
                ActLog.add("XCALL", "incoming · ${if (inside) "full screen (inside Xconnect)" else if (locked) "over the lock screen" else "banner only (${Front.name()})"}")
                if (!XcRingService.start(ctx)) XcCallNotify.incoming(ctx, e.call)
                if (inside) runCatching { ctx.startActivity(Intent(ctx, XcCallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
            is XcCallEffect.Hold -> { Call.hold(e.on); ActLog.add("XCALL", if (e.on) "held (phone call)" else "resumed") }
            is XcCallEffect.Log -> {
                addHistory(e.record)
                XcCallNotify.cancelIncoming(ctx)
                if (e.record.incoming && e.record.outcome == XcCallOutcome.Missed) if (XcPriv.hiddenPeer(e.record.peer)) XcPrivNotes.show(ctx, XcFaces.dmOf(e.record.peer), e.record.name, "Missed call", call = false) else XcCallNotify.missed(ctx, e.record)
                ActLog.add("XCALL", "call over: ${e.record.outcome.name.lowercase()}${if (e.record.durationMs > 0) " · ${e.record.durationMs / 1000} s" else ""}")
            }
        }
    }

    /** Which of Xstream's pages is in front, so an incoming call knows where it is. */
    private object Front : android.app.Application.ActivityLifecycleCallbacks {
        @Volatile private var top: Class<*>? = null
        fun inXconnect() = top == XconnectActivity::class.java || top == XcPrivateActivity::class.java || top == XcCallActivity::class.java
        fun name() = top?.simpleName ?: "nothing in front"
        override fun onActivityResumed(a: android.app.Activity) { top = a.javaClass }
        override fun onActivityPaused(a: android.app.Activity) { if (top == a.javaClass) top = null }
        override fun onActivityCreated(a: android.app.Activity, b: android.os.Bundle?) {}
        override fun onActivityStarted(a: android.app.Activity) {}
        override fun onActivityStopped(a: android.app.Activity) {}
        override fun onActivitySaveInstanceState(a: android.app.Activity, b: android.os.Bundle) {}
        override fun onActivityDestroyed(a: android.app.Activity) {}
    }

    private fun granted(ctx: Context, p: String) = ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED

    private fun mediaOn(ctx: Context, video: Boolean) {
        if (!granted(ctx, android.Manifest.permission.RECORD_AUDIO)) { dispatch(XcCallEvent.MediaRefused("Microphone permission is off")); return }
        Call.init(ctx)
        Call.useCallAudio(true)
        Call.hdCamera = true
        Call.setMic(true)
        val cam = video && !noCamera && granted(ctx, android.Manifest.permission.CAMERA)
        if (cam) Call.setCam(true)   // a voice call never turns the camera on
        XcAudio.start(ctx, video)   // a video call uses the speaker, also with the camera off
        XcCallService.start(ctx, cam)
    }

    private fun mediaOff(ctx: Context) {
        Call.setCam(false)
        Call.setMic(false)
        Call.hdCamera = false
        Call.useCallAudio(false)
        XcAudio.stop(ctx)
        XcCallService.stop(ctx)
    }

    // ───────────── timers and the room ─────────────

    @Synchronized private fun loops() {
        if (ticker?.isActive != true) ticker = io.launch { while (isActive) { delay(1000); dispatch(XcCallEvent.Tick) } }
        if (watcher?.isActive != true) watcher = io.launch {
            launch {
                var had = false
                Together.members.collect { m ->
                    val peer = state.value?.peer ?: return@collect
                    val here = peer in m
                    if (here && !had) dispatch(XcCallEvent.PeerJoined(peer))
                    if (!here && had) dispatch(XcCallEvent.PeerLeft(peer))
                    had = here
                }
            }
            launch {
                var before = emptySet<String>()
                Call.linked.collect { now ->
                    (now - before).forEach { dispatch(XcCallEvent.Linked(it)) }
                    (before - now).forEach { dispatch(XcCallEvent.Unlinked(it)) }
                    before = now
                }
            }
            launch {
                var was: String? = null
                Together.callRoom.collect { c ->
                    if (c == null && was != null) dispatch(XcCallEvent.RoomClosed)
                    was = c
                }
            }
        }
    }

    @Synchronized private fun stopLoops() {
        ticker?.cancel(); ticker = null
        watcher?.cancel(); watcher = null
    }

    // ───────────── the inbox: live while the app runs ─────────────

    /** A `call` message from the inbox (the live read below, or Social.check every 20 s). */
    internal suspend fun onInbox(id: String, m: SocialMsg) {
        if (!Feature.xcCalls || m.t != "call" || !seenMsgs.add(id)) return
        if (seenMsgs.size > 300) synchronized(seenMsgs) { seenMsgs.remove(seenMsgs.first()) }
        if (app == null) return
        // 0.9.39: who is calling is checked first and the message is deleted after. When the friends list couldn't be read
        // (weak internet) the call is kept and looked at again by the next inbox check, instead of being lost.
        if (!Social.approved(m.from)) runCatching { Social.refresh() }
        if (!Social.approved(m.from) && Social.friends.value.isEmpty() && System.currentTimeMillis() - m.sent < 60_000) {
            seenMsgs.remove(id); ActLog.add("XCALL", "friends list not loaded yet: the call is checked again"); return
        }
        io.launch { runCatching { Social.send("DELETE", "inbox/${Together.me}/$id") } }
        if (!Social.approved(m.from)) { ActLog.add("XCALL", "a call from someone who isn't your friend was ignored"); return }
        val video = m.title == "video"
        if (m.plan == XcCallAction.RING) {
            val age = (System.currentTimeMillis() - m.sent).coerceAtLeast(0)
            dispatch(XcCallEvent.IncomingRing(m.item, m.from, m.fromName.ifBlank { "Friend" }, m.code, video, age, busyElsewhere = Together.code.value != null))
        } else dispatch(XcCallEvent.Remote(m.item, m.from, m.plan))
    }

    private val sse by lazy { Api.http.newBuilder().readTimeout(0, java.util.concurrent.TimeUnit.MILLISECONDS).build() }

    /** Follows social/inbox/<me> live (Firebase's streaming read), so a ring arrives in about a second. If streaming
     *  isn't allowed, reads it every 6 s. Runs while the app's process runs (no push yet). */
    private suspend fun listen() {
        var backoff = 2000L
        while (true) {
            val me = Cloud.user.value?.uid
            val t = if (me != null) Cloud.token() else null
            if (me == null || t == null) { delay(3000); continue }
            val ok = runCatching {
                sse.newCall(Request.Builder().url("${CloudConfig.DB_URL}/social/inbox/$me.json?auth=$t").header("Accept", "text/event-stream").build()).execute().use { r ->
                    if (!r.isSuccessful) { ActLog.add("XCALL", "live inbox: ${r.code}, checking every 6 s"); return@use false }
                    val src = r.body?.source() ?: return@use false
                    var event = ""
                    while (Cloud.user.value?.uid == me) {
                        val line = src.readUtf8Line() ?: break
                        if (line.startsWith("event:")) event = line.substringAfter(':').trim()
                        else if (line.startsWith("data:") && (event == "put" || event == "patch")) {
                            val d = runCatching { Api.json.parseToJsonElement(line.substringAfter(':').trim()).jsonObject }.getOrNull() ?: continue
                            val path = d["path"]?.jsonPrimitive?.contentOrNull ?: "/"
                            val data = d["data"] ?: JsonNull
                            val seg = path.trim('/')
                            val entries: Map<String, kotlinx.serialization.json.JsonElement> = when {
                                seg.isEmpty() -> (data as? JsonObject) ?: emptyMap()
                                !seg.contains('/') -> mapOf(seg to data)
                                else -> emptyMap()
                            }
                            take(entries)
                            backoff = 2000L
                        } else if (event == "cancel" || event == "auth_revoked") break
                    }
                    true
                }
            }.getOrDefault(false)
            if (!ok) {
                // Polling fallback for a while, then try streaming again.
                repeat(20) {
                    val box = runCatching { Social.get("inbox/$me") as? JsonObject }.getOrNull()
                    if (box != null) take(box)
                    delay(6000)
                }
            }
            delay(backoff); backoff = (backoff * 2).coerceAtMost(30_000)
        }
    }

    private suspend fun take(entries: Map<String, kotlinx.serialization.json.JsonElement>) {
        if (entries.values.any { (it as? JsonObject)?.get("t")?.jsonPrimitive?.contentOrNull == "msg" }) app?.let { c -> io.launch { runCatching { Social.checkNow(c) } }; entries.values.forEach { v -> (v as? JsonObject)?.let { o -> if (o["t"]?.jsonPrimitive?.contentOrNull == "msg") o["item"]?.jsonPrimitive?.contentOrNull?.let { SocialXcStore.poke(it) } } } }
        // 0.9.43: "typing…" and a friend's new picture.
        entries.forEach { (k, v) ->
            val o = v as? JsonObject ?: return@forEach
            val t = o["t"]?.jsonPrimitive?.contentOrNull
            if (t != "typing" && t != "pic" && t != "now") return@forEach
            val m = runCatching { Api.json.decodeFromJsonElement(SocialMsg.serializer(), o) }.getOrNull() ?: return@forEach
            io.launch { runCatching { Social.send("DELETE", "inbox/${Together.me}/$k", quiet = true) } }
            if (t == "typing") SocialXcStore.heardTyping(m) else if (t == "now") XcNow.heard(m) else app?.let { c -> io.launch { runCatching { XcFaces.heard(c, m) } } }
        }
        entries.mapNotNull { (k, v) ->
            val o = v as? JsonObject ?: return@mapNotNull null
            if (o["t"]?.jsonPrimitive?.contentOrNull != "call") return@mapNotNull null
            runCatching { k to Api.json.decodeFromJsonElement(SocialMsg.serializer(), o) }.getOrNull()
        }.sortedBy { it.second.sent }.forEach { (k, m) -> onInbox(k, m) }
    }

    // ───────────── history (Calls tab) ─────────────

    @Serializable private data class Rec(val id: String, val peer: String, val name: String, val incoming: Boolean, val video: Boolean, val at: Long, val ms: Long, val outcome: String)

    private fun prefs() = app?.getSharedPreferences("xcCalls", Context.MODE_PRIVATE)

    private fun loadHistory() {
        val raw = prefs()?.getString("history", null) ?: return
        history.value = runCatching { Api.json.decodeFromString<List<Rec>>(raw) }.getOrDefault(emptyList()).mapNotNull { r ->
            val o = runCatching { XcCallOutcome.valueOf(r.outcome) }.getOrNull() ?: return@mapNotNull null
            XcCallRecord(r.id, r.peer, r.name, r.incoming, r.video, r.at, r.ms, o)
        }
    }

    @Synchronized private fun addHistory(r: XcCallRecord) {
        val l = (listOf(r) + history.value.filter { it.id != r.id }).sortedByDescending { it.at }.take(100)
        history.value = l
        runCatching { prefs()?.edit()?.putString("history", Api.json.encodeToString(l.map { Rec(it.id, it.peer, it.name, it.incoming, it.video, it.at, it.durationMs, it.outcome.name) }))?.apply() }
    }

    fun clearHistory() { history.value = emptyList(); prefs()?.edit()?.remove("history")?.apply() }

    /** One line for the Calls tab and the history row. */
    fun label(r: XcCallRecord): String = when (r.outcome) {
        XcCallOutcome.Answered -> duration(r.durationMs)
        XcCallOutcome.Missed -> "Missed"
        XcCallOutcome.Declined -> if (r.incoming) "Declined" else "Declined by ${r.name}"
        XcCallOutcome.Busy -> "Busy"
        XcCallOutcome.NoAnswer -> "No answer"
        XcCallOutcome.Cancelled -> "Cancelled"
        XcCallOutcome.Failed -> "Couldn't connect"
    }

    fun duration(ms: Long): String {
        val s = ms / 1000
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
    }
}

/** Phone-call sound for an Xconnect call: earpiece, speaker, Bluetooth or a headset, and the hold when a normal phone
 *  call takes the sound (audio focus). */
object XcAudio {
    enum class Route(val label: String) { Earpiece("Phone"), Speaker("Speaker"), Bluetooth("Bluetooth"), Headset("Headset") }
    val route = MutableStateFlow(Route.Earpiece)
    val routes = MutableStateFlow(listOf(Route.Earpiece, Route.Speaker))
    private var focus: AudioFocusRequest? = null
    private var am: AudioManager? = null
    private var sco = false
    private var video = false
    private var app: Context? = null

    // 0.9.81: start() read the devices only once, so earbuds put in (or taken out) during a call changed nothing and the
    // button kept showing the old device. Android now tells us each time a device comes or goes.
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private val devices = object : android.media.AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = changed(added.map { it.type }, true)
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = changed(removed.map { it.type }, false)
    }
    private fun kind(t: Int): Route? = when (t) {
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> Route.Bluetooth
        AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET -> Route.Headset
        else -> if (Build.VERSION.SDK_INT >= 31 && t == AudioDeviceInfo.TYPE_BLE_HEADSET) Route.Bluetooth else null
    }
    private fun changed(types: List<Int>, came: Boolean) {
        val a = am ?: return; val c = app ?: return
        val k = types.mapNotNull { kind(it) }.distinct()
        if (k.isEmpty() && came) return
        val have = available(a); routes.value = have
        val now = route.value
        val to = when {
            came && Route.Bluetooth in k && Route.Bluetooth in have -> Route.Bluetooth
            came && Route.Headset in k && Route.Headset in have -> Route.Headset
            now !in have -> when { Route.Bluetooth in have -> Route.Bluetooth; Route.Headset in have -> Route.Headset; video -> Route.Speaker; else -> Route.Earpiece }
            else -> null
        }
        ActLog.add("XCALL", "sound devices ${if (came) "added" else "removed"}: ${k.joinToString { it.label }.ifEmpty { "other" }} · now ${(to ?: now).label}")
        if (to != null && to != now) set(c, to)
    }
    /** Android 12+: the device the call really uses, for the button (it can change by itself). */
    private val used: Any? = if (Build.VERSION.SDK_INT >= 31) AudioManager.OnCommunicationDeviceChangedListener { d -> kind(d?.type ?: -1)?.let { route.value = it } ?: d?.let { if (it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) route.value = Route.Speaker else if (it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE) route.value = Route.Earpiece } } else null

    private val onFocus = AudioManager.OnAudioFocusChangeListener { f ->
        when (f) {
            // 0.9.65: a film or song in another app also takes the "sound focus". That must not mute anyone: only a real phone
            // call holds this one (the loop below).
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, AudioManager.AUDIOFOCUS_LOSS -> ActLog.add("XCALL", "another app plays sound, the call goes on")
        }
    }
    private val bg = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)
    private var phone: kotlinx.coroutines.Job? = null
    private fun watchPhone(a: AudioManager) {
        phone?.cancel(); phone = bg.launch { var was = false
            while (true) { val now = runCatching { a.mode == AudioManager.MODE_IN_CALL }.getOrDefault(false); if (now != was) { was = now; XcCalls.dispatch(XcCallEvent.Interrupted(now)); if (!now) runCatching { a.mode = AudioManager.MODE_IN_COMMUNICATION } }; delay(700) } }
    }

    fun start(ctx: Context, video: Boolean) {
        val a = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am = a; app = ctx.applicationContext; this.video = video
        runCatching { a.mode = AudioManager.MODE_IN_COMMUNICATION }
        watchPhone(a)
        runCatching { a.unregisterAudioDeviceCallback(devices); a.registerAudioDeviceCallback(devices, main) }
        if (Build.VERSION.SDK_INT >= 31) runCatching { (used as AudioManager.OnCommunicationDeviceChangedListener).let { l -> a.removeOnCommunicationDeviceChangedListener(l); a.addOnCommunicationDeviceChangedListener(java.util.concurrent.Executor { main.post(it) }, l) } }
        runCatching {
            if (Build.VERSION.SDK_INT >= 26) {
                val r = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    .setOnAudioFocusChangeListener(onFocus).build()
                focus = r; a.requestAudioFocus(r)
            } else a.requestAudioFocus(onFocus, AudioManager.STREAM_VOICE_CALL, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        }
        val have = available(a)
        routes.value = have
        set(ctx, when {
            Route.Bluetooth in have -> Route.Bluetooth
            Route.Headset in have -> Route.Headset
            video -> Route.Speaker
            else -> Route.Earpiece
        })
    }

    private fun available(a: AudioManager): List<Route> {
        val out = mutableListOf<Route>()
        val types = runCatching {
            if (Build.VERSION.SDK_INT >= 31) a.availableCommunicationDevices.map { it.type }
            else a.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map { it.type }
        }.getOrDefault(emptyList())
        val wired = types.any { it == AudioDeviceInfo.TYPE_WIRED_HEADSET || it == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || it == AudioDeviceInfo.TYPE_USB_HEADSET }
        if (wired) out += Route.Headset else if (AudioDeviceInfo.TYPE_BUILTIN_EARPIECE in types || Build.VERSION.SDK_INT < 31) out += Route.Earpiece
        out += Route.Speaker
        if (types.any { it == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || (Build.VERSION.SDK_INT >= 31 && it == AudioDeviceInfo.TYPE_BLE_HEADSET) }) out += Route.Bluetooth
        return out
    }

    /** The next sound route (Phone → Speaker → Bluetooth …). */
    fun next(ctx: Context) {
        val l = routes.value
        if (l.isEmpty()) return
        set(ctx, l[(l.indexOf(route.value) + 1) % l.size])
    }

    fun set(ctx: Context, r: Route) {
        val a = am ?: (ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager).also { am = it }
        runCatching {
            if (Build.VERSION.SDK_INT >= 31) {
                val want = when (r) {
                    Route.Earpiece -> listOf(AudioDeviceInfo.TYPE_BUILTIN_EARPIECE)
                    Route.Speaker -> listOf(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
                    Route.Bluetooth -> listOf(AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET)
                    Route.Headset -> listOf(AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET)
                }
                val dev = a.availableCommunicationDevices.firstOrNull { it.type in want }
                if (dev != null) a.setCommunicationDevice(dev) else a.clearCommunicationDevice()
            } else {
                if (r == Route.Bluetooth) { a.startBluetoothSco(); a.isBluetoothScoOn = true; sco = true }
                else if (sco) { a.isBluetoothScoOn = false; a.stopBluetoothSco(); sco = false }
                a.isSpeakerphoneOn = r == Route.Speaker
            }
        }
        route.value = r
    }

    fun stop(ctx: Context) {
        phone?.cancel(); phone = null
        val a = am ?: return
        runCatching { a.unregisterAudioDeviceCallback(devices) }
        if (Build.VERSION.SDK_INT >= 31) runCatching { a.removeOnCommunicationDeviceChangedListener(used as AudioManager.OnCommunicationDeviceChangedListener) }
        runCatching {
            if (Build.VERSION.SDK_INT >= 31) a.clearCommunicationDevice()
            else { if (sco) { a.isBluetoothScoOn = false; a.stopBluetoothSco(); sco = false }; a.isSpeakerphoneOn = false }
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= 26) focus?.let { a.abandonAudioFocusRequest(it) } else a.abandonAudioFocus(onFocus)
        }
        focus = null
        runCatching { a.mode = AudioManager.MODE_NORMAL }
        route.value = Route.Earpiece
    }
}

/** What the caller hears. 1 = calling (their phone hasn't answered yet): two soft, short notes. 2 = it rings there: the
 *  long "tuut… tuut…" (0.9.40; the calling sound is 0.9.53). */
object XcRingback {
    private var tone: android.media.ToneGenerator? = null
    private var soft: android.media.AudioTrack? = null
    private var now = 0
    @Synchronized fun set(to: Int) {
        if (to == now) return
        now = to
        runCatching { tone?.stopTone(); tone?.release() }; tone = null
        runCatching { soft?.stop(); soft?.release() }; soft = null
        if (to == 2) tone = runCatching { android.media.ToneGenerator(AudioManager.STREAM_VOICE_CALL, 70).also { it.startTone(android.media.ToneGenerator.TONE_SUP_RINGTONE) } }.getOrNull()
        if (to == 1) soft = runCatching { pulse() }.getOrNull()
    }
    private fun pulse(): android.media.AudioTrack {
        val rate = 16_000; val pcm = ShortArray(rate * 17 / 10)
        fun note(at: Double, f: Double) { val from = (at * rate).toInt(); val n = rate * 13 / 100
            for (i in 0 until n) { val e = kotlin.math.sin(Math.PI * i / n); pcm[from + i] = (kotlin.math.sin(2 * Math.PI * f * i / rate) * e * 5200).toInt().toShort() } }
        note(0.05, 523.25); note(0.21, 659.25)
        val t = android.media.AudioTrack(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION_SIGNALLING).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
            android.media.AudioFormat.Builder().setEncoding(android.media.AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(android.media.AudioFormat.CHANNEL_OUT_MONO).build(),
            pcm.size * 2, android.media.AudioTrack.MODE_STATIC, AudioManager.AUDIO_SESSION_ID_GENERATE)
        t.write(pcm, 0, pcm.size); t.setLoopPoints(0, pcm.size, -1); t.play()
        return t
    }
}

/** The ringtone and vibration of an incoming call (the phone's own ringtone; silent mode = nothing, vibrate = only vibrate). */
object XcRinger {
    private var tone: android.media.Ringtone? = null
    private var vib: android.os.Vibrator? = null
    private var loop: Job? = null
    private var own: XcTonePlayer? = null
    private var since = 0L
    private var agains = 0
    /** 0.9.84 (A): the longest any ring goes on by itself, whatever happens to the call's own 40 s. */
    private const val CAP_MS = 60_000L
    private fun secs() = (System.currentTimeMillis() - since) / 1000
    private fun note(t: String) = ActLog.add("XCALL", "ring: $t")

    /** 0.9.43: [peer]'s own ringtone, else Xconnect's own, else the phone's (also when the picked sound can't be played).
     *  0.9.84 (A): it rang only once on some phones (they ignore Ringtone.isLooping; the check that starts it again ran only
     *  below Android 9). Now every 700 ms, on every version: still ringing and not sounding = play again. The same for
     *  Xconnect's own tones. Vibration goes on as well. It stops at once on answer, decline, hang-up or missed. */
    @Synchronized fun start(ctx: Context, peer: String = "") {
        stop("new ring")
        since = System.currentTimeMillis(); agains = 0
        val a = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val mode = a.ringerMode
        if (mode == AudioManager.RINGER_MODE_NORMAL) own = XcTones.ring(ctx, peer)
        if (mode == AudioManager.RINGER_MODE_NORMAL && own == null) runCatching {
            val uri = android.media.RingtoneManager.getActualDefaultRingtoneUri(ctx, android.media.RingtoneManager.TYPE_RINGTONE)
                ?: android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_RINGTONE)
            val r = android.media.RingtoneManager.getRingtone(ctx, uri) ?: return@runCatching
            r.audioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
            if (Build.VERSION.SDK_INT >= 28) r.isLooping = true
            r.play(); tone = r
        }
        if (mode != AudioManager.RINGER_MODE_SILENT) runCatching {
            val v = if (Build.VERSION.SDK_INT >= 31) (ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as android.os.VibratorManager).defaultVibrator
                else (ctx.getSystemService(Context.VIBRATOR_SERVICE) as android.os.Vibrator)
            val pattern = longArrayOf(0, 900, 700)
            // 0.9.86: as a ringtone. Without this Android 13+ ignores a vibration that starts while the phone is locked
            // or the app is behind ("ignored for background"); dumpsys vibrator_manager now shows usage RINGTONE.
            if (Build.VERSION.SDK_INT >= 33) v.vibrate(android.os.VibrationEffect.createWaveform(pattern, 0), android.os.VibrationAttributes.createForUsage(android.os.VibrationAttributes.USAGE_RINGTONE))
            else if (Build.VERSION.SDK_INT >= 26) v.vibrate(android.os.VibrationEffect.createWaveform(pattern, 0), AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            else @Suppress("DEPRECATION") v.vibrate(pattern, 0)
            vib = v
        }
        note("started (${when { own != null -> "own tone"; tone != null -> "phone's tone"; mode == AudioManager.RINGER_MODE_VIBRATE -> "vibrate only"; else -> "silent mode" }})")
        loop = CoroutineScope(Dispatchers.Main).launch {
            while (isActive) {
                delay(700)
                if (System.currentTimeMillis() - since > CAP_MS) { stop("60 s cap"); break }
                val t = tone; val o = own
                if (t != null && runCatching { t.isPlaying }.getOrDefault(true) == false) { runCatching { t.play() }; agains++; if (agains <= 20 || agains % 10 == 0) note("again (phone's tone) at ${secs()} s") }
                if (o != null && !o.sounding()) { o.again(); agains++; if (agains <= 20 || agains % 10 == 0) note("again (own tone) at ${secs()} s") }
            }
        }
    }

    @Synchronized fun stop(why: String = "call answered, declined or over") {
        val was = loop != null || own != null || tone != null || vib != null
        loop?.cancel(); loop = null
        own?.stop(); own = null
        runCatching { tone?.stop() }; tone = null
        runCatching { vib?.cancel() }; vib = null
        if (was && since > 0) note("stopped ($why) after ${secs()} s, started again $agains times")
        since = 0L
    }
}
