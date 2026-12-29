package com.example.streamnest

import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.SentimentVerySatisfied
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** What everyone in a watch party should be seeing. [rev] grows with every change; [by] = who changed it;
 *  [sat] = the cloud server's time when it was written (one clock for every phone). */
@Serializable
data class RoomState(
    val rev: Long = 0, val by: String = "", val url: String = "", val key: String = "", val title: String = "",
    val image: String? = null, val type: String = "", val pos: Long = 0, val playing: Boolean = false, val host: String = "",
    val sat: Long = 0,
    /** 0.9.9: the host's audio language (short code, "" = unknown). Guests select it; older apps ignore it. */
    val lang: String = "",
    /** 0.9.15: which audio track (its place among the file's audio tracks), for copies whose tracks have no language. */
    val aidx: Int = -1,
    /** 0.9.48: the page address and browser name the link wants (never cookies or sign-ins). */
    val hdr: Map<String, String> = emptyMap(),
    @Transient val receivedAt: Long = 0,
)

/** Someone in the room: [seen] in server time; [mic]/[cam] on; [rtc] = their StreamX can do voice/video. */
/** [by]: who brought this person into the room (their inviter), used to show "+N" on that person for the others. */
@Serializable data class RoomMember(val name: String = "", val seen: Long = 0, val mic: Boolean = false, val cam: Boolean = false, val rtc: Boolean = false, val by: String = "",
    /** 0.9.8 (wt2): the frame this person chose for their own bubble, and when they raised a hand (server time). */
    val frame: FrameMsg? = null, val hand: Long = 0)
/** 0.9.8 (wt2): members/<uid>/frame, published by the owner of the camera ([at] = server time). */
@Serializable data class FrameMsg(val fx: Float = 0.5f, val fy: Float = 0.42f, val r: Float = 0.9f, val at: Long = 0)
@Serializable data class RoomReact(val k: String = "", val by: String = "", val at: Long = 0)
@Serializable data class ChatMsg(val by: String = "", val name: String = "", val text: String = "", val at: Long = 0)

/**
 * Watch together: a room (4-letter code) in the StreamX cloud, followed live (a streaming connection, ~0.2 s).
 * Play, pause and seeking by anyone happen for everyone; the host's player is the clock (its position goes out every
 * 2 s, stamped with the server's time). Pause stops everyone on the same frame; small gaps are closed by playing a
 * little faster / slower; someone buffering makes everyone wait. Voice / video signalling (Call) goes through the room.
 */
object Together {
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = "application/json".toMediaType()
    private var poll: Job? = null
    private var ticker: Job? = null
    private var beat: Job? = null
    private val seenReacts = HashSet<String>()
    private val seenSig = HashSet<String>()
    private var joinedAt = 0L
    private var tree: JsonElement = JsonNull
    private val sse by lazy { Api.http.newBuilder().readTimeout(0, java.util.concurrent.TimeUnit.MILLISECONDS).build() }

    /** The watch party this phone is in (null = none, also during an Xconnect call). */
    val code = MutableStateFlow<String?>(null)
    /** 0.9.37 (Xconnect calls v1): every room this phone is in, a watch party or a private two-person call room. */
    private val roomCode = MutableStateFlow<String?>(null)
    /** 0.9.37: the call room's code while this phone is in an Xconnect call (null = no call). */
    val callRoom = MutableStateFlow<String?>(null)
    /** 0.9.37: the current room is a call room: no video is shared, nothing about watch parties shows. */
    @Volatile var callMode = false
        private set
    private fun setRoom(c: String?) {
        roomCode.value = c
        code.value = if (callMode) null else c
        callRoom.value = if (callMode) c else null
        if (c == null) callMode = false
    }
    val remote = MutableStateFlow<RoomState?>(null)
    val members = MutableStateFlow<Map<String, RoomMember>>(emptyMap())
    val reacts = MutableSharedFlow<RoomReact>(extraBufferCapacity = 16)
    /** Who is buffering right now (uid → server time it started). */
    val buf = MutableStateFlow<Map<String, Long>>(emptyMap())
    /** Someone else has been buffering for over 1.5 s: everyone waits (their name). */
    val waitingFor = MutableStateFlow<String?>(null)
    /** Live link to the room is up. */
    val live = MutableStateFlow(false)
    /** Chat in the room (oldest first), new messages from others, and how many are unread. */
    val chat = MutableStateFlow<List<ChatMsg>>(emptyList())
    val chatIn = MutableSharedFlow<ChatMsg>(extraBufferCapacity = 16)
    val unread = MutableStateFlow(0)
    @Volatile var chatOpen = false
    private val seenChat = HashSet<String>()
    // 0.9.8 (wt2)
    /** Someone raised a hand: (uid, server time). Clears itself after 6 s. */
    val handFrom = MutableStateFlow<Pair<String, Long>?>(null)
    /** Someone new came in (their name), for the "Riya joined" line. */
    val joined = MutableSharedFlow<String>(extraBufferCapacity = 8)
    /** A room made on the title page just got its video: the app opens the player (same as after a join). */
    val videoReady = MutableSharedFlow<RoomState>(extraBufferCapacity = 2)
    /** The room panel asks the player to open the chat panel. */
    val chatShown = MutableStateFlow(false)
    @Volatile private var myFrame: FrameMsg? = null
    @Volatile private var myHand = 0L
    @Volatile private var titleHost: String? = null
    @Volatile private var waitingTitle = false
    @Volatile private var joinedSome = false
    @Volatile private var firstTree = true
    @Volatile private var extrasBadUntil = 0L
    private var idleJob: Job? = null
    private var frameJob: Job? = null
    private val seenHand = java.util.concurrent.ConcurrentHashMap<String, Long>()
    /** The room ended (who ended it / why): the player closes. */
    val ended = MutableSharedFlow<String>(extraBufferCapacity = 4)
    /** Voice / video signalling for this phone: (from, message). */
    val sig = MutableSharedFlow<Pair<String, JsonObject>>(extraBufferCapacity = 64)
    @Volatile var isHost = false
    /** True while the player applies a state that came from the room (so it isn't sent back). */
    @Volatile var applying = false
    @Volatile var myName = ""
    /** The open player: (position, playing, url, key, title, image, type). */
    @Volatile var provider: (() -> RoomState)? = null
    /** Server time − this phone's time (learned from our own writes). */
    @Volatile var offset = 0L
    private var bestRtt = Long.MAX_VALUE
    private var bestAt = 0L

    val me: String get() = Cloud.user.value?.uid ?: ""
    /** 0.9.8 (wt2): join() answer for a title-page room without a video yet (in the room, not an error). */
    const val WAITING_HOST = "You're in — waiting for the host to pick the video"

    // 0.9.1 (roomRejoin, Xstream 0.8.17): the host's room is remembered for 2 minutes, so an app restart (crash, Android
    // closing it) rejoins it. Off = nothing saved, nothing rejoined.
    @Volatile var appCtx: android.content.Context? = null
    private fun roomPrefs() = appCtx?.getSharedPreferences("together", android.content.Context.MODE_PRIVATE)
    fun saveRoom(c: String?) { if (!Feature.roomRejoin) return; runCatching { roomPrefs()?.edit()?.apply { if (c == null) clear() else putString("code", c).putLong("at", System.currentTimeMillis()) }?.apply() } }
    /** At app start: back into your own room if you were its host less than 2 minutes ago. */
    fun resumeIfRecent(ctx: android.content.Context) {
        if (!Feature.roomRejoin) return
        appCtx = ctx.applicationContext
        val p = roomPrefs() ?: return
        val c = p.getString("code", null) ?: return
        if (System.currentTimeMillis() - p.getLong("at", 0L) > 120_000) { saveRoom(null); return }
        io.launch {
            var w = 0; while (Cloud.user.value == null && w < 40) { delay(500); w++ }
            val body = call("GET", "${base(c)}/state")
            val st = body?.takeIf { it != "null" }?.let { runCatching { Api.json.decodeFromString<RoomState>(it) }.getOrNull() }
            if (st == null || st.host != me || roomCode.value != null) { saveRoom(null); return@launch }
            isHost = true
            start(c)
            ActLog.add("TOGETHER", "back in your room $c after a restart")
            withContext(Dispatchers.Main) { Snack.show("You're back in your watch party ($c) — open the video to carry on") }
        }
    }
    /** 0.9.1 (roomRejoin): TOGETHER lines in the activity log (created / joined / left / ended). */
    private fun tlog(msg: String) { if (Feature.roomRejoin) ActLog.add("TOGETHER", msg) }
    fun active() = code.value != null
    fun serverNow() = System.currentTimeMillis() + offset

    /** 0.9.15: how far ahead to jump so a phone that needs time to load lands where the room is (learned, 0–1.5 s). */
    @Volatile var seekLead = 250L
    @Volatile var leadCheckAt = 0L
    /** [gap] = how far this phone was from the room 1.2 s after a jump (negative = behind): adjust the lead. */
    fun learnLead(gap: Long) {
        if (kotlin.math.abs(gap) > 3000) return
        seekLead = (seekLead - gap / 2).coerceIn(0, 1500)
        ActLog.add("TOGETHER", "jump landed ${gap} ms off · next lead ${seekLead} ms")
    }

    /** Where the room's video is right now. */
    fun expected(st: RoomState): Long =
        if (!st.playing) st.pos
        else if (st.sat > 0) st.pos + (serverNow() - st.sat).coerceIn(0, 120_000)
        else st.pos + (System.currentTimeMillis() - st.receivedAt + 300)

    internal fun base(c: String) = "${CloudConfig.DB_URL}/rooms/$c"

    internal suspend fun call(method: String, path: String, body: String? = null): String? = withContext(Dispatchers.IO) {
        if (FakeCloud.db != null) { val p = path.removePrefix(CloudConfig.DB_URL + "/"); val b = body?.replace("{\".sv\":\"timestamp\"}", System.currentTimeMillis().toString()); return@withContext synchronized(FakeCloud) { if (method == "GET") FakeCloud.get(p).toString() else { FakeCloud.send(method, p, b?.let { Api.json.parseToJsonElement(it) }); b ?: "null" } } }
        val t = Cloud.token() ?: return@withContext null
        runCatching {
            val b = Request.Builder().url("$path.json?auth=$t")
            when (method) {
                "PUT" -> b.put(body!!.toRequestBody(json))
                "POST" -> b.post(body!!.toRequestBody(json))
                "PATCH" -> b.patch(body!!.toRequestBody(json))
                "DELETE" -> b.delete()
                else -> b.get()
            }
            Api.http.newCall(b.build()).execute().use { r -> if (r.isSuccessful) r.body?.string() else null }
        }.getOrNull()
    }

    /** A write stamped with the server's time: also teaches this phone the server clock. Returns that time. */
    private suspend fun stamped(path: String, obj: JsonObject, field: String): Long? {
        val body = JsonObject(obj + (field to buildJsonObject { put(".sv", "timestamp") }))
        val t0 = System.currentTimeMillis()
        val r = call("PUT", path, body.toString()) ?: return null
        val t1 = System.currentTimeMillis()
        val sat = runCatching { Api.json.parseToJsonElement(r).jsonObject[field]?.jsonPrimitive?.longOrNull }.getOrNull() ?: return null
        val rtt = t1 - t0
        // Keep the sample from the fastest round trip (the most exact one); refresh it every 2 minutes.
        if (rtt <= bestRtt * 3 / 2 || t1 - bestAt > 120_000) { offset = sat - (t0 + t1) / 2; bestRtt = minOf(bestRtt, rtt); bestAt = t1 }
        return sat
    }

    /** Who invited this phone into the current room (the host when it was a plain code). */
    @Volatile var invitedBy = ""
    private fun memberJson(): JsonObject {
        val full = Api.json.encodeToJsonElement(RoomMember.serializer(),
            RoomMember(myName.ifBlank { "Guest" }, 0, Call.micOn.value, Call.camOn.value, rtc = true, by = invitedBy)).jsonObject
        // 0.9.8: with wt2 off the node is exactly as before (no frame / hand keys).
        val plain = JsonObject(full.filterKeys { it != "frame" && it != "hand" })
        if (!Feature.wt2 || System.currentTimeMillis() < extrasBadUntil) return plain
        val extra = HashMap<String, JsonElement>()
        myFrame?.let { extra["frame"] = Api.json.encodeToJsonElement(FrameMsg.serializer(), it) }
        if (myHand > 0 && serverNow() - myHand < 10_000) extra["hand"] = JsonPrimitive(myHand)
        return JsonObject(plain + extra)
    }

    /** 0.9.8: the beat writes the whole member node, so it carries my frame / hand (else they'd be wiped). If the cloud
     *  rules refuse the new keys, the plain node goes (and no extras for 5 min) so nobody drops out of the room. */
    private suspend fun putMember(c: String): Long? {
        val r = stamped("${base(c)}/members/$me", memberJson(), "seen")
        if (r == null && Feature.wt2 && (myFrame != null || myHand > 0) && System.currentTimeMillis() >= extrasBadUntil) {
            extrasBadUntil = System.currentTimeMillis() + 5 * 60_000
            ActLog.add("TOGETHER", "wt2: member write failed with frame/hand, sending the plain node for 5 min")
            return stamped("${base(c)}/members/$me", memberJson(), "seen")
        }
        return r
    }

    /** Tell the room this phone is here (and its mic / camera). */
    fun announce() { val c = roomCode.value ?: return; io.launch { if (Feature.wt2) putMember(c) else stamped("${base(c)}/members/$me", memberJson(), "seen") } }

    /** Starts a room with what is playing now. Null = done, else why not. */
    suspend fun create(state: RoomState, fromTitle: Boolean = false, want: String? = null): String? {
        if (Cloud.user.value == null) return "Sign in first (Settings › Account & Cloud Sync)."
        if (callMode) return IN_CALL
        // 0.9.8 (wt2): a room made on the title page has no video yet (url = ""); the host picks a stream afterwards.
        // Listen together: a music room's song is "ytm://<id>", not a web address.
        val musicRoom = Feature.listenTogether && state.type == "music" && ListenTogether.idOf(state.url) != null
        if (!(Feature.wt2 && fromTitle) && !musicRoom && !state.url.startsWith("http")) return "Downloaded videos can't be shared — play it from a source."
        val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        repeat(5) {
            val c = want ?: (1..4).map { alphabet.random() }.joinToString("")
            if (call("GET", "${base(c)}/state") == "null") {
                val st = state.copy(rev = System.currentTimeMillis(), by = me, host = me)
                stamped("${base(c)}/state", Api.json.encodeToJsonElement(RoomState.serializer(), st).jsonObject, "sat")
                    ?: return "Couldn't create the room. Check the Firebase rules (rooms) and your connection."
                isHost = true
                start(c)
                tlog("room created: $c")
                if (Feature.wt2 && fromTitle) { ActLog.add("TOGETHER", "room $c made from the title page (closes in 15 min if nobody joins)"); idleClose(c) }
                return null
            }
        }
        return "Couldn't create a room, try again."
    }

    /** 0.9.65: a code nobody uses now (null = the cloud can't be reached), and whether a room is there. */
    suspend fun freeCode(): String? { repeat(5) { val c = (1..4).map { "ABCDEFGHJKLMNPQRSTUVWXYZ23456789".random() }.joinToString(""); if (call("GET", "${base(c)}/state") == "null") return c }; return null }
    suspend fun exists(c: String) = call("GET", "${base(c)}/state").let { it != null && it != "null" }

    const val IN_CALL = "You're in an Xconnect call — hang up first."

    /** 0.9.37 (Xconnect calls v1): a private two-person call room (no video, no title). Returns its code, null = couldn't. */
    suspend fun createCall(): String? {
        if (Cloud.user.value == null || roomCode.value != null) return null
        val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        repeat(5) {
            val c = (1..4).map { alphabet.random() }.joinToString("")
            if (call("GET", "${base(c)}/state") == "null") {
                val st = RoomState(rev = System.currentTimeMillis(), by = me, host = me, type = "call")
                stamped("${base(c)}/state", Api.json.encodeToJsonElement(RoomState.serializer(), st).jsonObject, "sat") ?: return null
                isHost = true; invitedBy = ""
                callMode = true
                start(c)
                ActLog.add("TOGETHER", "call room made")
                return c
            }
        }
        return null
    }

    /** 0.9.37: joins the caller's call room. False = the room is gone (the call ended) or couldn't be reached. */
    suspend fun joinCall(c: String, caller: String, callerName: String): Boolean {
        if (Cloud.user.value == null || roomCode.value != null || c.length != 4) return false
        val body = call("GET", "${base(c)}/state") ?: return false
        if (body == "null") return false
        val st = runCatching { Api.json.decodeFromString<RoomState>(body) }.getOrNull() ?: return false
        if (st.type != "call" || st.host != caller) return false
        isHost = false; invitedBy = caller
        Social.befriend(caller, callerName)
        stamped("${base(c)}/members/$me", memberJson(), "seen")
        callMode = true
        start(c)
        ActLog.add("TOGETHER", "joined a call room")
        return true
    }

    /** Joins a room. Returns its state (to open its video), or an error message. */
    suspend fun join(c0: String): Pair<RoomState?, String?> {
        if (Cloud.user.value == null) return null to "Sign in first (Settings › Account & Cloud Sync)."
        if (callMode) return null to IN_CALL
        val c = c0.trim().uppercase()
        if (c.length != 4) return null to "Room codes have 4 letters."
        val body = call("GET", "${base(c)}/state") ?: return null to "Couldn't reach the room."
        if (body == "null") return null to (if (Feature.roomRejoin) "This room has ended — ask your friend to start a new one." else "No room with code $c.")
        val st = runCatching { Api.json.decodeFromString<RoomState>(body) }.getOrNull() ?: return null to "That room looks broken."
        isHost = st.host == me
        // You and whoever invited you (the link / ring sender, else the room's host) become watch friends.
        invitedBy = JoinIntent.by.takeIf { it.isNotBlank() && it != me } ?: st.host.takeIf { it != me }.orEmpty()
        JoinIntent.by = ""
        if (invitedBy.isNotBlank()) Social.befriend(invitedBy, JoinIntent.from.value.takeIf { st.host == invitedBy || JoinIntent.from.value.isNotBlank() }.orEmpty())
        // Learn the server clock before the video opens (so it starts at the right second).
        stamped("${base(c)}/members/$me", memberJson(), "seen")
        start(c)
        tlog("joined room $c${if (isHost) " (as its host, back again)" else ""}")
        // Music prompt 6 (listenTogether): a music room opens Music (not the video player) and starts the sync there.
        if (Feature.listenTogether && ListenTogether.isMusic(st)) {
            val ctx = Public.vm?.appContext
            if (ctx != null) {
                ListenSync.init(ctx); MusicPlayer.openNow.value = true
                runCatching { ctx.startActivity(android.content.Intent(ctx, MusicActivity::class.java).apply {
                    action = android.content.Intent.ACTION_VIEW; putExtra("musicHome", true)
                    flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP }) }
                ActLog.add("TOGETHER", "joined music room $c, opening Music")
                return null to null
            }
        }
        // 0.9.8 (wt2): a title-page room with no video yet: in the room, the player opens when the host's video starts.
        if (Feature.wt2 && st.url.isBlank()) {
            titleHost = st.host.ifBlank { null }; waitingTitle = true
            ActLog.add("TOGETHER", "joined title room $c (no video yet)")
            return null to WAITING_HOST
        }
        return st.copy(receivedAt = System.currentTimeMillis()) to null
    }

    // ── The room, followed live: a local copy of rooms/<code>, updated by the stream's put / patch events ──

    private fun putAt(root: JsonElement, segs: List<String>, v: JsonElement): JsonElement {
        if (segs.isEmpty()) return v
        val o = ((root as? JsonObject) ?: JsonObject(emptyMap())).toMutableMap()
        val child = putAt(o[segs[0]] ?: JsonNull, segs.drop(1), v)
        if (child is JsonNull) o.remove(segs[0]) else o[segs[0]] = child
        return JsonObject(o)
    }

    private suspend fun onTree(c: String) {
        val o = tree as? JsonObject
        if (o == null || o["end"] != null) {
            val who = o?.get("end")?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }
            val msg = if (who.isNullOrBlank()) "The watch party ended" else "$who ended the watch party"
            tlog("room $c ended: ${if (o == null) "the room is gone" else "${who ?: "the host"} ended it"}")
            if (!callMode) {   // 0.9.37: a call room ending is the call's news (XcCalls), not a watch party's
                withContext(Dispatchers.Main) { Snack.show(msg) }
                if (!isHost) ended.tryEmit(msg)
            }
            leave(); return
        }
        if (Feature.listenTogether && !callMode) ListenRoom.onTree(c, o)   // Listen together: queue + "everyone controls"
        runCatching {
            o["state"]?.let { e ->
                val st = Api.json.decodeFromJsonElement(RoomState.serializer(), e)
                if (Feature.wt2 && st.url.isBlank()) {
                    // 0.9.8: title-page room, no video yet: players must not see it as a new video.
                    titleHost = st.host.ifBlank { null }; waitingTitle = true
                } else if (st.rev > (remote.value?.rev ?: 0)) {
                    val rs = st.copy(receivedAt = System.currentTimeMillis())
                    remote.value = rs
                    if (Feature.wt2 && waitingTitle) {
                        waitingTitle = false
                        if (!isHost && provider == null) { ActLog.add("TOGETHER", "title room got its video"); videoReady.tryEmit(rs) }
                    }
                }
            }
        }
        val m = (o["members"] as? JsonObject)?.mapValues { (_, v) -> runCatching { Api.json.decodeFromJsonElement(RoomMember.serializer(), v) }.getOrDefault(RoomMember()) } ?: emptyMap()
        val wasFirst = firstTree; firstTree = false
        if (m != members.value) {
            if (Feature.wt2) {
                // 0.9.8: "Riya joined" only for people who come in after us, and only people we may see.
                if (!wasFirst) (m.keys - members.value.keys).filter { it != me && Social.visible(it) }
                    .forEach { u -> joined.tryEmit(m[u]?.name?.ifBlank { null } ?: "A friend") }
                if (m.keys.any { it != me }) joinedSome = true
            }
            if (Feature.roomRejoin) {
                val before = members.value
                (m.keys - before.keys).filter { it != me }.forEach { u -> tlog("room $c: ${m[u]?.name?.ifBlank { null } ?: "a friend"} joined") }
                (before.keys - m.keys).filter { it != me }.forEach { u -> tlog("room $c: ${before[u]?.name?.ifBlank { null } ?: "a friend"} left") }
            }
            members.value = m
            // People who came in through you become your watch friends (both ways).
            m.forEach { (uid, mm) -> if (uid != me && mm.by == me) Social.befriend(uid, mm.name) }
            // Voice / video only with people who approved each other.
            Call.onMembers(m.filterKeys { Social.approved(it) })
        }
        // 0.9.8 (wt2): a raised hand shows for 6 s on every screen (only fresh ones, each once).
        if (Feature.wt2) m.forEach { (uid, mm) ->
            val h = mm.hand
            if (h > 0 && seenHand[uid] != h) {
                seenHand[uid] = h
                if (serverNow() - h in -3000..8000) {
                    handFrom.value = uid to h
                    io.launch { delay(6000); if (handFrom.value?.second == h) handFrom.value = null }
                }
            }
        }
        (o["reacts"] as? JsonObject)?.forEach { (k, v) ->
            if (seenReacts.add(k)) {
                val r = runCatching { Api.json.decodeFromJsonElement(RoomReact.serializer(), v) }.getOrNull()
                if (r != null && r.by != me && r.at >= joinedAt - 2000) reacts.tryEmit(r)
            }
        }
        (o["chat"] as? JsonObject)?.let { c ->
            val all = c.entries.mapNotNull { (k, v) -> runCatching { k to Api.json.decodeFromJsonElement(ChatMsg.serializer(), v) }.getOrNull() }.sortedBy { it.second.at }
            chat.value = all.map { it.second }.takeLast(200)
            all.forEach { (k, m) -> if (seenChat.add(k) && m.by != me && m.at >= joinedAt - 60_000 && Social.approved(m.by)) { chatIn.tryEmit(m); if (!chatOpen) unread.value = unread.value + 1 } }
        }
        if (isHost) (o["bad"] as? JsonObject)?.forEach { (uid, v) ->
            val x = runCatching { v.jsonPrimitive.content }.getOrNull() ?: return@forEach
            val at = x.substringAfter(':').toLongOrNull() ?: 0L
            if (uid != me && serverNow() - at < 60_000 && seenRefuse.add("$uid|$x")) refused.tryEmit(x.substringBefore(':'))
        }
        buf.value = (o["buf"] as? JsonObject)?.mapNotNull { (k, v) -> v.jsonPrimitive.longOrNull?.let { k to it } }?.toMap() ?: emptyMap()
        ((o["sig"] as? JsonObject)?.get(me) as? JsonObject)?.forEach { (k, v) ->
            if (seenSig.add(k)) {
                val msg = v as? JsonObject ?: return@forEach
                val from = msg["from"]?.jsonPrimitive?.contentOrNull ?: return@forEach
                sig.tryEmit(from to msg)
                io.launch { call("DELETE", "${base(c)}/sig/$me/$k") }
            }
        }
    }

    private suspend fun follow(c: String) {
        var backoff = 1000L
        while (roomCode.value == c) {
            val t = Cloud.token()
            if (t == null) { delay(backoff); backoff = (backoff * 2).coerceAtMost(15_000); continue }
            val ok = runCatching {
                sse.newCall(Request.Builder().url("${base(c)}.json?auth=$t").header("Accept", "text/event-stream").build()).execute().use { r ->
                    if (!r.isSuccessful) return@use false
                    val src = r.body?.source() ?: return@use false
                    live.value = true
                    var event = ""
                    while (roomCode.value == c) {
                        val line = src.readUtf8Line() ?: break
                        if (line.startsWith("event:")) event = line.substringAfter(':').trim()
                        else if (line.startsWith("data:") && (event == "put" || event == "patch")) {
                            val d = runCatching { Api.json.parseToJsonElement(line.substringAfter(':').trim()).jsonObject }.getOrNull() ?: continue
                            val segs = (d["path"]?.jsonPrimitive?.contentOrNull ?: "/").split("/").filter { it.isNotEmpty() }
                            val data = d["data"] ?: JsonNull
                            tree = if (event == "patch" && data is JsonObject) data.entries.fold(tree) { acc, (k, v) -> putAt(acc, segs + k.split("/").filter { it.isNotEmpty() }, v) }
                                else putAt(tree, segs, data)
                            onTree(c)
                            backoff = 1000L
                        } else if (event == "cancel" || event == "auth_revoked") break
                    }
                    true
                }
            }.getOrDefault(false)
            live.value = false
            if (roomCode.value != c) break
            // Couldn't stream (old rules / network): one plain read so nothing is missed, then try again.
            if (!ok) call("GET", base(c))?.let { b -> tree = runCatching { Api.json.parseToJsonElement(b) }.getOrDefault(JsonNull); onTree(c) }
            delay(backoff); backoff = (backoff * 2).coerceAtMost(15_000)
        }
    }

    private fun start(c: String) {
        leaveQuietly()
        setRoom(c)
        joinedAt = System.currentTimeMillis()
        seenReacts.clear(); seenSig.clear(); seenChat.clear(); tree = JsonNull; unread.value = 0
        resetWt2()
        poll = io.launch { follow(c) }
        beat = io.launch {
            while (isActive) {
                if (Feature.wt2) putMember(c) else stamped("${base(c)}/members/$me", memberJson(), "seen")
                if (isHost && !callMode) saveRoom(c)   // 0.9.1 (roomRejoin): nothing when off
                // Someone else buffering for over 1.5 s (and still here): everyone waits for them.
                repeat(20) {
                    val now = serverNow()
                    val here = members.value
                    val w = buf.value.entries.firstOrNull { (uid, at) -> uid != me && now - at in 1_500..60_000 && here[uid]?.let { now - it.seen < 40_000 } == true }
                    waitingFor.value = w?.let { here[it.key]?.name?.ifBlank { "a friend" } }
                    // The room's creator went silent for 45 s (phone off, app closed, no internet): the room is over.
                    val host = remote.value?.host ?: titleHost   // 0.9.8: titleHost is null unless wt2
                    if (!isHost && host != null && joinedAt > 0 && System.currentTimeMillis() - joinedAt > 50_000) {
                        val hm = here[host]
                        // 0.9.1 (roomRejoin): the host gets 2 minutes to come back (an app restart, a phone call); off = 45 s.
                        val gone = if (Feature.roomRejoin) 120_000 else 45_000
                        if (Feature.roomRejoin && hm != null && now - hm.seen in 20_000..120_000 && waitingFor.value == null)
                            waitingFor.value = "${hm.name.ifBlank { null } ?: "The host"} (reconnecting)"
                        if (hm == null || now - hm.seen > gone) {
                            val n = hm?.name?.ifBlank { null } ?: "The host"
                            tlog("room $c ended: the host was gone for 2 minutes")
                            if (!callMode) { withContext(Dispatchers.Main) { Snack.show("$n left — the watch party ended") }; ended.tryEmit("$n left") }
                            leave(); return@launch
                        }
                    }
                    delay(500)
                }
            }
        }
        // The host's player is the clock: its position goes out every 2 s while it plays.
        ticker = io.launch {
            while (isActive) {
                delay(2000)
                if (!isHost || callMode) continue
                // The player may only be read on the main thread (reading it from here crashed the app).
                val p = withContext(Dispatchers.Main) { runCatching { provider?.invoke()?.copy(sat = serverNow()) }.getOrNull() } ?: continue
                if (!p.playing || waitingFor.value != null) continue
                // Someone else just changed something: let it settle first.
                val r = remote.value
                if (r != null && r.by != me && System.currentTimeMillis() - r.receivedAt < 2500) continue
                send(p)
            }
        }
        Call.onRoom(c)
    }

    /** This player changed something (play / pause / seek / new video): tell the room. */
    fun local(p: RoomState) {
        if (applying || !active()) return
        val at = p.sat.takeIf { it > 0 } ?: serverNow()
        io.launch { send(p.copy(sat = at)) }
    }

    private suspend fun send(p: RoomState) {
        val c = roomCode.value ?: return
        if (!p.url.startsWith("http") && !(Feature.listenTogether && ListenTogether.idOf(p.url) != null)) return
        // 0.9.15: [sat] is the (server-clock) moment the position was READ here. It used to be replaced by the server's
        // write time, which comes one upload later (0.15–0.5 s on mobile data), so every guest ran that much behind.
        val at = p.sat.takeIf { it > 0 } ?: serverNow()
        val st = p.copy(rev = maxOf(System.currentTimeMillis(), (remote.value?.rev ?: 0) + 1), by = me, host = remote.value?.host?.ifBlank { null } ?: titleHost ?: me, sat = at)
        remote.value = st.copy(receivedAt = System.currentTimeMillis())
        stamped("${base(c)}/state", Api.json.encodeToJsonElement(RoomState.serializer(), st).jsonObject, "wat")
    }

    /** 0.9.48: links a friend's phone was refused (their short id), for the host. */
    val refused = MutableSharedFlow<String>(extraBufferCapacity = 8)
    private val seenRefuse = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    fun linkId(url: String): String = Integer.toHexString(url.hashCode())
    fun shareable(h: Map<String, String>): Map<String, String> = h.filterKeys { it.lowercase() in setOf("referer", "origin", "user-agent") }
    fun refuse(url: String) {
        val c = roomCode.value ?: return
        io.launch { call("PUT", "${base(c)}/bad/$me", Api.json.encodeToString(linkId(url) + ":" + serverNow())) }
    }
    private var bufNow = false
    /** This player is buffering (or not): the others wait for it after 1.5 s. */
    fun setBuffering(b: Boolean) {
        if (callMode) return
        val c = roomCode.value ?: return
        if (b == bufNow) return
        bufNow = b
        io.launch {
            if (b) call("PUT", "${base(c)}/buf/$me", buildJsonObject { put(".sv", "timestamp") }.toString())
            else {
                call("DELETE", "${base(c)}/buf/$me")
                // The host was the one everyone waited for: share where it is right away.
                if (isHost) withContext(Dispatchers.Main) { runCatching { provider?.invoke()?.copy(sat = serverNow()) }.getOrNull() }?.takeIf { it.playing }?.let { send(it) }
            }
        }
    }

    /** Voice / video signalling to one person in the room. */
    fun signal(to: String, msg: JsonObject) {
        val c = roomCode.value ?: return
        // 0.9.54: a call between friends is set up with their chat's key, so nobody in the middle can swap the call's own keys.
        io.launch { val m = msg["sdp"]?.jsonPrimitive?.contentOrNull?.takeIf { callMode }?.let { s -> JsonObject(msg + ("sdp" to JsonPrimitive(XcE2e.sealCall(to, s)))) } ?: msg
            call("POST", "${base(c)}/sig/$to", JsonObject(m + ("from" to JsonPrimitive(me))).toString()) }
    }

    fun say(text: String) {
        val c = roomCode.value ?: return
        val t = text.trim().take(500)
        if (t.isEmpty()) return
        val m = ChatMsg(me, myName.ifBlank { "Guest" }, t, serverNow())
        chat.value = chat.value + m
        io.launch { call("POST", "${base(c)}/chat", Api.json.encodeToString(m)) }
    }

    /** The player closed: if this phone made the room and no video opens again in a few seconds, the room ends. */
    fun playerGone() {
        if (!isHost || !active()) return
        io.launch { delay(4000); if (provider == null && isHost && active()) endRoom() }
    }

    /** The creator ends the room: everyone sees who ended it, and their video closes. */
    fun endRoom() {
        val c = roomCode.value ?: return
        io.launch { call("PUT", "${base(c)}/end", Api.json.encodeToString(myName.ifBlank { "The host" })); delay(1500); call("DELETE", base(c)) }
        leaveQuietly(); Call.stop()
        setRoom(null); remote.value = null; members.value = emptyMap(); buf.value = emptyMap(); isHost = false; chat.value = emptyList(); unread.value = 0
        resetWt2()
    }

    fun react(kind: String) {
        val c = roomCode.value ?: return
        val r = RoomReact(kind, me, System.currentTimeMillis())
        reacts.tryEmit(r)
        io.launch { call("POST", "${base(c)}/reacts", Api.json.encodeToString(r)) }
    }

    private fun resetWt2() {
        if (!Feature.wt2) return
        myFrame = null; myHand = 0; titleHost = null; waitingTitle = false; joinedSome = false; firstTree = true
        seenHand.clear(); handFrom.value = null; chatShown.value = false
        idleJob?.cancel(); idleJob = null; frameJob?.cancel(); frameJob = null
    }

    /** 0.9.8 (wt2): a title-page room closes by itself when nobody joined within 15 min — never while the host plays. */
    private fun idleClose(c: String) {
        idleJob?.cancel()
        idleJob = io.launch {
            delay(15 * 60_000L)
            if (roomCode.value == c && isHost && !joinedSome && provider == null) {
                ActLog.add("TOGETHER", "room $c closed: nobody joined in 15 min")
                withContext(Dispatchers.Main) { Snack.show("Your watch party closed — nobody joined") }
                endRoom()
            } else if (roomCode.value == c && provider != null) ActLog.add("TOGETHER", "room $c: 15 min without anyone, kept (you're playing)")
        }
    }

    /** 0.9.8 (wt2): my own frame (members/<me>/frame, server time). The beat carries it too; the write waits 250 ms. */
    fun publishFrame(f: Frame) {
        if (!Feature.wt2) return
        val c = roomCode.value ?: return
        val m = FrameMsg(f.fx, f.fy, f.r, serverNow())
        myFrame = m
        frameJob?.cancel()
        frameJob = io.launch { delay(250); call("PUT", "${base(c)}/members/$me/frame", Api.json.encodeToString(FrameMsg.serializer(), m)) }
    }

    /** 0.9.8 (wt2): "✋ wants to pause": a 6 s banner on every screen; nobody is paused by it. */
    fun raiseHand() {
        if (!Feature.wt2) return
        val c = roomCode.value ?: return
        val at = serverNow()
        if (at - myHand < 3000) return
        myHand = at; seenHand[me] = at
        handFrom.value = me to at
        ActLog.add("TOGETHER", "raised a hand")
        io.launch { delay(6000); if (handFrom.value?.second == at) handFrom.value = null }
        io.launch { call("PUT", "${base(c)}/members/$me/hand", at.toString()) }
    }

    private fun leaveQuietly() { poll?.cancel(); ticker?.cancel(); beat?.cancel(); poll = null; ticker = null; beat = null; live.value = false; waitingFor.value = null; bufNow = false
        if (Feature.listenTogether) ListenRoom.reset() }

    fun leave() {
        val c = roomCode.value
        val host = isHost
        if (c != null) tlog(if (host) "room $c ended by you" else "left room $c")
        saveRoom(null)
        resetWt2()
        leaveQuietly()
        Call.stop()
        setRoom(null); remote.value = null; members.value = emptyMap(); buf.value = emptyMap(); isHost = false; chat.value = emptyList(); unread.value = 0
        if (c != null) io.launch { if (host) { call("PUT", "${base(c)}/end", Api.json.encodeToString(myName.ifBlank { "The host" })); delay(1500); call("DELETE", base(c)) } else { call("DELETE", "${base(c)}/members/$me"); call("DELETE", "${base(c)}/buf/$me") } }
    }
}

private val ReactIcons: Map<String, Pair<ImageVector, Color>> = mapOf(
    "love" to (Icons.Default.Favorite to Color(0xFFFF5A7A)),
    "star" to (Icons.Default.Star to Color(0xFFF5B942)),
    "laugh" to (Icons.Default.SentimentVerySatisfied to Color(0xFF7DE2B8)),
    "fire" to (Icons.Default.LocalFireDepartment to Color(0xFFFF8A3D)),
)

/** Reactions floating up the right side of the player. */
@Composable
fun ReactionsOverlay(modifier: Modifier = Modifier) {
    val live = remember { mutableStateListOf<Pair<Long, RoomReact>>() }
    LaunchedEffect(Unit) {
        var n = 0L
        Together.reacts.collect { r -> val id = n++; live.add(id to r); launch { delay(2200); live.removeAll { it.first == id } } }
    }
    Box(modifier) {
        live.forEach { (id, r) ->
            key(id) {
                val y = remember { Animatable(0f) }
                val x = remember { (id * 37 % 60).toFloat() }
                LaunchedEffect(Unit) { y.animateTo(1f, tween(2000)) }
                val mod = Modifier.align(Alignment.BottomEnd).padding(end = (24 + x).dp, bottom = 40.dp)
                    .graphicsLayer { translationY = -y.value * 260.dp.toPx(); alpha = 1f - y.value * y.value; val s = 0.7f + 0.5f * minOf(1f, y.value * 4); scaleX = s; scaleY = s }
                val icon = ReactIcons[r.k]
                if (icon != null) Icon(icon.first, null, mod.size(34.dp), tint = icon.second)
                else Column(mod, horizontalAlignment = Alignment.CenterHorizontally) {
                    // Emoji reactions (0.8) with who sent them.
                    Text(r.k, fontSize = 32.sp)
                    val who = if (r.by == Together.me) "You" else Together.members.value[r.by]?.name?.ifBlank { null } ?: ""
                    if (who.isNotEmpty()) Text(who, Modifier.clip(RoundedCornerShape(8.dp)).background(Color(0x99000000)).padding(horizontal = 6.dp, vertical = 1.dp),
                        fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
            }
        }
    }
}

/** Player panel: start / join a room, the code, who's watching, reactions, leave. */
@Composable
fun TogetherPanel(current: () -> RoomState, onJoined: (RoomState) -> Unit) {
    val scope = rememberCoroutineScope()
    val code by Together.code.collectAsState()
    val mem by Together.members.collectAsState()
    var input by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().verticalScroll(androidx.compose.foundation.rememberScrollState())) {
        val c = code
        if (c == null) {
            Text("Watch with friends, in sync: pause, seek or skip — it happens for everyone.", fontSize = 13.sp, color = Color(0xFF9AA3B5))
            TextButton({
                busy = true
                scope.launch { msg = Together.create(current()); busy = false; msg?.let { Snack.show(it) } }
            }, enabled = !busy, modifier = Modifier.padding(top = 8.dp)) { Text("Start a room with this video") }
            OutlinedTextField(input, { input = it.uppercase().filter { ch -> ch.isLetterOrDigit() }.take(4) }, Modifier.fillMaxWidth().padding(top = 8.dp).tvOkKeyboard(top = 8.dp),
                singleLine = true, label = { Text("Room code") }, shape = RoundedCornerShape(12.dp), keyboardOptions = tvKeyboard())
            TextButton({
                busy = true
                scope.launch {
                    val (st, err) = Together.join(input)
                    busy = false
                    msg = err
                    if (st != null) onJoined(st)
                }
            }, enabled = !busy && input.length == 4) { Text("Join") }
        } else {
            TogetherRoomControls(c, mem)
        }
        TogetherInvite(code, current().title.ifBlank { "a video" }) {
            busy = true
            val err = Together.create(current())
            busy = false
            if (err != null) { msg = err; null } else Together.code.value
        }
        msg?.let { Text(it, Modifier.padding(top = 6.dp), fontSize = 13.sp, color = Color(0xFFFFB4A8)) }
        if (c != null) TextButton({ Together.leave() }, Modifier.padding(top = 6.dp)) { Text(if (Together.isHost) "End the room" else "Leave the room", color = Color(0xFFFF8A80)) }
    }
}

/** New chat messages pop up briefly on the video (Watch together › Chat › "Show messages on the video"). */
@Composable
fun ChatToasts(modifier: Modifier) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val live = remember { mutableStateListOf<Pair<Long, ChatMsg>>() }
    LaunchedEffect(Unit) {
        var n = 0L
        Together.chatIn.collect { m ->
            if (!ctx.getSharedPreferences("call", android.content.Context.MODE_PRIVATE).getBoolean("chatPop", true) || Together.chatOpen) return@collect
            val id = n++; live.add(id to m); if (live.size > (if (Feature.wt2) 2 else 3)) live.removeAt(0)
            launch { delay(if (Feature.wt2) 3000 else 5000); live.removeAll { it.first == id } }   // 0.9.8: 3 s on the video
        }
    }
    Column(modifier.widthIn(max = 300.dp), verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.End) {
        live.forEach { (id, m) ->
            key(id) {
                val a = remember { Animatable(0f) }
                LaunchedEffect(Unit) { a.animateTo(1f, tween(220)) }
                Row(Modifier.graphicsLayer { alpha = a.value; translationX = (1f - a.value) * 40.dp.toPx() }
                    .clip(RoundedCornerShape(16.dp)).background(Color(0xCC111216)).border(1.dp, Color(0x40E50914), RoundedCornerShape(16.dp)).padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Text(m.name.ifBlank { "Friend" } + "  ", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color(0xFFFF9AA1))
                    Text(m.text, fontSize = 13.sp, maxLines = 3)
                }
            }
        }
    }
}

/** Watch together › Chat: the messages and a box to write. */
@Composable
private fun ChatSection() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val msgs by Together.chat.collectAsState()
    var text by remember { mutableStateOf("") }
    var pop by remember { mutableStateOf(ctx.getSharedPreferences("call", android.content.Context.MODE_PRIVATE).getBoolean("chatPop", true)) }
    DisposableEffect(Unit) { Together.chatOpen = true; Together.unread.value = 0; onDispose { Together.chatOpen = false } }
    Column(Modifier.fillMaxWidth().heightIn(max = 220.dp).clip(RoundedCornerShape(14.dp)).background(glassy(Color(0xFF15161C))).verticalScroll(rememberScrollState(Int.MAX_VALUE)).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (msgs.isEmpty()) Text("No messages yet. Say hi 👋", fontSize = 12.5.sp, color = Color(0xFF9AA3B5))
        // Only messages from people you approved (and who approved you) show.
        msgs.filter { Social.approved(it.by) }.forEach { m ->
            val mine = m.by == Together.me
            Column(Modifier.fillMaxWidth(), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
                if (!mine) Text(m.name.ifBlank { "Friend" }, fontSize = 11.sp, color = Color(0xFFFF9AA1), fontWeight = FontWeight.Bold)
                Text(m.text, Modifier.clip(RoundedCornerShape(12.dp)).background(if (mine) Color(0x33E50914) else Color(0x14FFFFFF)).padding(horizontal = 10.dp, vertical = 6.dp), fontSize = 13.sp)
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(text, { text = it.take(500) }, Modifier.weight(1f).tvOkKeyboard(), singleLine = true, placeholder = { Text("Message") }, shape = RoundedCornerShape(14.dp),
            keyboardOptions = tvKeyboard(androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Send)),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSend = { Together.say(text); text = "" }))
        Text("Send", Modifier.padding(start = 8.dp).clip(RoundedCornerShape(50)).background(Color(0xFFE50914)).clickable { Together.say(text); text = "" }
            .padding(horizontal = 14.dp, vertical = 9.dp), fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Show new messages on the video", Modifier.weight(1f), fontSize = 12.5.sp, color = Color(0xFF9AA3B5))
        androidx.compose.material3.Switch(pop, { pop = it; ctx.getSharedPreferences("call", android.content.Context.MODE_PRIVATE).edit().putBoolean("chatPop", it).apply() },
            colors = androidx.compose.material3.SwitchDefaults.colors(checkedTrackColor = Color(0xFFE50914), checkedThumbColor = Color.White))
    }
}

/** In a room: code + sync, who's watching (mic / camera / talking), Audio, Video, reactions. */
@Composable
private fun TogetherRoomControls(c: String, mem: Map<String, RoomMember>) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val live by Together.live.collectAsState()
    val waiting by Together.waitingFor.collectAsState()
    val mic by Call.micOn.collectAsState()
    val cam by Call.camOn.collectAsState()
    val hear by Call.hearOn.collectAsState()
    val duck by Call.duckOn.collectAsState()
    val bubbles by Call.bubblesOn.collectAsState()
    val front by Call.frontCam.collectAsState()
    val size by Call.bubbleDp.collectAsState()
    val talking by Call.talking.collectAsState()
    val videos by Call.videos.collectAsState()
    var askFor by remember { mutableStateOf<String?>(null) }
    fun granted(p: String) = androidx.core.content.ContextCompat.checkSelfPermission(ctx, p) == android.content.pm.PackageManager.PERMISSION_GRANTED
    val ask = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok ->
        val what = askFor; askFor = null
        ActLog.add("ROOM", "call · ${if (what == "mic") "microphone" else "camera"} permission ${if (ok) "allowed" else "refused"}")
        if (ok) { if (what == "mic") Call.setMic(true) else if (what == "cam") Call.setCam(true) }
        else {
            // 0.9.76: say exactly what to do, then open StreamX's settings page.
            Snack.show("${if (what == "mic") "Microphone" else "Camera"} is off for ${Brand.NAME} — in the page that opens tap Permissions › ${if (what == "mic") "Microphone" else "Camera"} › \"Allow only while using the app\"", millis = 6000)
            runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:${ctx.packageName}")).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }
    fun want(kind: String, on: Boolean) {
        val perm = if (kind == "mic") android.Manifest.permission.RECORD_AUDIO else android.Manifest.permission.CAMERA
        if (on && !granted(perm)) {
            // 0.9.76: "Only this time" closes the app when Android takes the permission back — ask for "While using the app".
            Snack.show("Choose \"While using the app\" — \"Only this time\" closes ${Brand.NAME} later", millis = 4500)
            askFor = kind; ask.launch(perm); return
        }
        if (kind == "mic") Call.setMic(on) else Call.setCam(on)
    }
    LaunchedEffect(Unit) { Call.init(ctx) }
    val grey = Color(0xFF9AA3B5)

    // Room code + sync state
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(glassy(Color(0xFF191A20))).padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column {
            Text("Room code", fontSize = 11.sp, color = grey)
            Text(c, fontSize = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = 5.sp)
        }
        Text("Copy", Modifier.padding(start = 10.dp).clip(RoundedCornerShape(50)).background(glassy(Color(0xFF23242B))).clickable {
            runCatching { (ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("Room code", c)) }
            Snack.show("Room code copied")
        }.padding(horizontal = 11.dp, vertical = 6.dp), fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.weight(1f))
        val (dot, label) = when { waiting != null -> Color(0xFFFFB547) to "Waiting for $waiting"; live -> Color(0xFF3CCF7A) to "In sync"; else -> Color(0xFFFFB547) to "Connecting…" }
        Box(Modifier.size(7.dp).clip(CircleShape).background(dot))
        Text(label, Modifier.padding(start = 5.dp), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = dot, maxLines = 1)
    }
    // 0.9.76: the voice / video call's own state, and why the camera couldn't start.
    val callState by Call.status.collectAsState()
    val camErr by Call.camError.collectAsState()
    // 0.9.6 (webrtcOnDemand): while Watch together's part downloads (first call only), the same line shows its progress.
    val rtcDl by WebRtcLib.progress.collectAsState()
    val callLine = rtcDl?.let { "Getting Watch together ready… $it %" } ?: camErr?.let { "Camera couldn't start — $it" } ?: callState.takeIf { it.isNotEmpty() && (mic || cam || mem.size > 1) }
    if (callLine != null) {
        val good = camErr == null && callState == "Connected"
        Text(callLine, Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(10.dp)).background(glassy(Color(0xFF191A20))).padding(horizontal = 12.dp, vertical = 8.dp),
            fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (good) Color(0xFF3CCF7A) else Color(0xFFFFB547))
    }

    // Who's watching
    val now = Together.serverNow()
    val everyone = mem.filterValues { now - it.seen < 40_000 }
    // You see your friends and the people who chose to be visible to you; everyone else shows as "+N" on the person
    // who brought them (tap to see their names only).
    val here = everyone.filterKeys { Social.visible(it) }
    val hidden = everyone.filterKeys { !Social.visible(it) }
    val hiddenBy = hidden.entries.groupBy { (_, m) -> m.by.takeIf { it in here } ?: here.keys.firstOrNull { it != Together.me } ?: Together.me }
    var namesFor by remember { mutableStateOf<String?>(null) }
    Text("Watching now · ${everyone.size}", Modifier.padding(top = 14.dp, bottom = 6.dp), fontSize = 12.sp, color = grey, fontWeight = FontWeight.SemiBold)
    namesFor?.let { k -> hiddenBy[k]?.let { l ->
        Text("Also here with ${here[k]?.name?.ifBlank { "your friend" } ?: "your friend"}: " + l.joinToString(", ") { it.value.name.ifBlank { "Guest" } },
            Modifier.fillMaxWidth().padding(bottom = 6.dp).clip(RoundedCornerShape(10.dp)).background(glassy(Color(0xFF191A20))).clickable { namesFor = null }.padding(10.dp), fontSize = 12.sp, color = grey)
    } }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        here.entries.sortedBy { if (it.key == Together.me) 0 else 1 }.forEach { (uid, m) ->
            val extra = hiddenBy[uid]?.size ?: 0
            val mine = uid == Together.me
            val mOn = if (mine) mic else m.mic
            val cOn = if (mine) cam else m.cam
            val speaking = uid in talking
            Column(Modifier.width(58.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box {
                    Box(Modifier.size(46.dp).clip(CircleShape).background(if (mine) Color(0xFF3A3B44) else Color(0xFF4A4F78))
                        .then(if (speaking) Modifier.border(2.5.dp, Color(0xFF3CCF7A), CircleShape) else Modifier), Alignment.Center) {
                        Text(m.name.take(1).uppercase().ifBlank { "?" }, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    }
                    Text((if (mOn) "🎙" else "🔇") + if (cOn) " 📷" else "", Modifier.align(Alignment.BottomEnd).offset(x = 6.dp, y = 3.dp)
                        .clip(RoundedCornerShape(50)).background(Color.Black).border(1.dp, Color(0xFF333333), RoundedCornerShape(50)).padding(horizontal = 3.dp), fontSize = 8.sp)
                    if (extra > 0) Text("+$extra", Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = (-4).dp).clip(RoundedCornerShape(50)).background(Color(0xFFE50914))
                        .clickable { namesFor = if (namesFor == uid) null else uid }.padding(horizontal = 5.dp, vertical = 1.dp), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
                Text(if (mine) "You" else m.name.ifBlank { "Guest" }, Modifier.padding(top = 4.dp), fontSize = 11.sp, maxLines = 1)
            }
        }
    }

    @Composable fun section(t: String) = Text(t, Modifier.padding(top = 16.dp, bottom = 2.dp), fontSize = 12.sp, color = grey, fontWeight = FontWeight.SemiBold)
    @Composable fun row(icon: String, title: String, sub: String, end: @Composable () -> Unit) =
        Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(32.dp).clip(CircleShape).background(Color(0xFF1F2027)), Alignment.Center) { Text(icon, fontSize = 14.sp) }
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(title, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                Text(sub, fontSize = 11.5.sp, color = grey)
            }
            end()
        }
    @Composable fun sw(on: Boolean, set: (Boolean) -> Unit) {
        // TV: a switch the remote can land on and toggle with OK (with the TV focus box).
        if (BuildConfig.IS_TV) TxButton(shape = RoundedCornerShape(16.dp), idle = Color.Transparent, onClick = { set(!on) }) { _ -> TxSwitch(on, Modifier.padding(6.dp)) }
        else androidx.compose.material3.Switch(on, set,
            colors = androidx.compose.material3.SwitchDefaults.colors(checkedTrackColor = Color(0xFFE50914), checkedThumbColor = Color.White))
    }
    @Composable fun chip(t: String, act: () -> Unit) = Text(t, Modifier.clip(RoundedCornerShape(50)).background(glassy(Color(0xFF23242B))).border(1.dp, Color(0x1AFFFFFF), RoundedCornerShape(50))
        .clickable { act() }.padding(horizontal = 11.dp, vertical = 6.dp), fontSize = 12.sp, fontWeight = FontWeight.Bold)

    section("Chat")
    if (Feature.wt2) WtChatEntry() else ChatSection()

    section("Audio")
    row("🎙", "My mic", if (mic) "Friends hear you" else "Off — friends can't hear you") { sw(mic) { want("mic", it) } }
    row("🔊", "Hear friends", if (hear) "Their voices play over the movie" else "Muted for you") { sw(hear) { Call.setHear(it) } }
    row("🎚", "Lower the movie while someone talks", "Comes back up when they stop") { sw(duck) { Call.setDuck(it) } }

    section("Video")
    row("📷", "My camera", if (cam) "Friends see you in their bubble" else "Off — friends see your initial") { sw(cam) { want("cam", it) } }
    row("◐", "Show friends' bubbles", if (bubbles) "Round frames on your screen" else "Hidden (you still hear them)") { sw(bubbles) { Call.setBubbles(it) } }
    if (Feature.wt2) {
        val selfV by Call.selfView.collectAsState()
        row("🙂", "Show my own bubble", if (selfV) "You see yourself too" else "Hidden — only friends see you") { sw(selfV) { Call.setSelfView(it) } }
    }
    row("◯", "Bubble size", "${size} dp · drag a bubble to move it, double-tap it to resize") {}
    if (BuildConfig.IS_TV) TvSlider(size.toFloat(), { Call.setSize(it.roundToInt()) }, 64f..170f, 6f, accent = Color.White)
    else androidx.compose.material3.Slider(size.toFloat(), { Call.setSize(it.roundToInt()) }, valueRange = 64f..170f,
        colors = androidx.compose.material3.SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color(0xFFE50914)))
    if (cam) row("🔄", "Camera", if (front) "Front camera" else "Back camera") { chip("Flip") { Call.flip() } }
    val withVideo = here.filter { (uid, m) -> uid != Together.me && m.cam && videos[uid] != null }
    row("⌖", "Frame a friend", if (withVideo.isEmpty()) "When a friend's camera is on" else "Choose what part of their camera fills the circle") {
        withVideo.entries.firstOrNull()?.let { (uid, m) -> chip("${m.name.ifBlank { "Friend" }} ▾") { Call.framing.value = if (withVideo.size == 1) uid else uid } }
    }
    if (withVideo.size > 1) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        withVideo.forEach { (uid, m) -> chip(m.name.ifBlank { "Friend" }) { Call.framing.value = uid } }
    }

    if (Feature.wt2) {
        section("Raise hand")
        row("✋", "Ask to pause", "Everyone sees it for 6 seconds — nobody is paused automatically") { chip("Raise") { Together.raiseHand() } }
    }
    section("React")
    Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        ReactIcons.forEach { (k, v) ->
            Box(Modifier.size(46.dp).clip(CircleShape).background(Color(0x1FFFFFFF)).border(1.dp, Color(0x22FFFFFF), CircleShape).clickable { Together.react(k) }, Alignment.Center) {
                Icon(v.first, k, Modifier.size(23.dp), tint = v.second)
            }
        }
    }
    val fr by Call.framing.collectAsState()
    fr?.let { FrameDialog(it) { Call.framing.value = null } }
}

/** On "Who's watching?" while joining from a ring or a link: who invited you, to what. */
@Composable
fun InviteBanner() {
    val from by JoinIntent.from.collectAsState()
    val title by JoinIntent.title.collectAsState()
    Box(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 14.dp), Alignment.TopCenter) {
        Text((if (from.isNotBlank()) "$from invited you" else "You're invited") + (if (title.isNotBlank()) " to watch $title" else " to a watch party") + " · pick your profile",
            Modifier.clip(RoundedCornerShape(50)).background(Color(0xE6111216)).border(1.dp, Color(0x80E50914), RoundedCornerShape(50)).padding(horizontal = 16.dp, vertical = 8.dp),
            fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
    }
}

/** My Space › Watch together: join a room by its code and open its video. */
@Composable
fun JoinRoomDialog(onJoined: (RoomState) -> Unit, onDismiss: () -> Unit) {
    // Offline: friends on the same Wi-Fi / hotspot, no internet needed.
    var nearby by remember { mutableStateOf(false) }
    if (nearby) { OfflineJoinSheet(onClose = { nearby = false }, onJoined = { url, title -> nearby = false; onJoined(RoomState(url = url, title = title)) }); return }
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    PremiumAlert(
        onDismissRequest = onDismiss,
        title = { Text("Watch together") },
        text = {
            Column {
                Text("Enter the 4-letter room code your friend sees in their player (More › Together).", fontSize = 13.sp, color = Color(0xFF9AA3B5))
                OutlinedTextField(input, { input = it.uppercase().filter { ch -> ch.isLetterOrDigit() }.take(4) }, Modifier.fillMaxWidth().padding(top = 12.dp).tvOkKeyboard(top = 8.dp),
                    singleLine = true, label = { Text("Room code") }, shape = RoundedCornerShape(12.dp), keyboardOptions = tvKeyboard())
                msg?.let { Text(it, Modifier.padding(top = 8.dp), fontSize = 13.sp, color = Color(0xFFFFB4A8)) }
            }
        },
        confirmButton = {
            TextButton({
                busy = true
                scope.launch {
                    val (st, err) = Together.join(input)
                    busy = false; msg = err
                    if (st != null) onJoined(st)
                }
            }, enabled = !busy && input.length == 4) { Text("Join") }
        },
        dismissButton = {
            Row {
                TextButton({ nearby = true }) { Text("Nearby · no internet") }
                TextButton(onDismiss) { Text("Cancel") }
            }
        },
    )
}

// ───────────── Share / invite, watch buddies and the 🔔 ring ─────────────

/** Someone who joined one of your rooms (kept on this phone, so you can ring them next time). */
@Serializable data class Buddy(val uid: String, val name: String, val seen: Long = 0)
@Serializable data class Invite(val from: String = "", val fromName: String = "", val title: String = "", val code: String = "", val at: Long = 0)

/** A room code to join (from an invite notification or a streamx://join/CODE link). */
object JoinIntent {
    val code = MutableStateFlow<String?>(null)
    /** Who invited and to what (shown on "Who's watching?" before joining). */
    val from = MutableStateFlow("")
    val title = MutableStateFlow("")
    /** "Who's watching?" was already shown for this invite. */
    @Volatile var asked = false
    /** Who sent the invite (link ?by=…, a ring or a "waiting for you"): you two become watch friends. */
    @Volatile var by = ""
    fun take(intent: android.content.Intent?) {
        // streamx://join/CODE (old invites) or https://streamx-watch.pages.dev/join/CODE (WhatsApp links)
        val c = intent?.getStringExtra("joinCode") ?: intent?.data?.let { u ->
            when {
                u.scheme == Brand.INVITE_SCHEME -> u.lastPathSegment ?: u.host
                u.host?.endsWith(Brand.INVITE_HOST) == true -> u.getQueryParameter("c") ?: u.pathSegments.getOrNull(1)
                // 0.9.1 (inviteBoth): the other app's invite links work too, as in Xstream 0.8.x.
                Feature.inviteBoth && (u.scheme == "streamx" || u.scheme == "xstream") -> u.lastPathSegment ?: u.host
                Feature.inviteBoth && (u.host?.endsWith("streamx-watch.pages.dev") == true || u.host?.endsWith("workers.dev") == true) ->
                    u.getQueryParameter("c") ?: u.pathSegments.getOrNull(1)
                else -> null
            }
        }
        val code = c?.trim()?.uppercase()?.filter { it.isLetterOrDigit() }?.takeIf { it.length == 4 } ?: return
        from.value = intent?.getStringExtra("joinFrom").orEmpty(); title.value = intent?.getStringExtra("joinTitle").orEmpty(); asked = false
        by = intent?.getStringExtra("joinBy") ?: intent?.data?.getQueryParameter("by").orEmpty()
        ActLog.add("TOGETHER", "invite opened: $code")
        JoinIntent.code.value = code
        // Used once: a recreated screen must not ask "Who's watching?" again for the same invite.
        intent?.removeExtra("joinCode")
        intent?.data = null
    }
}

object Buddies {
    private var prefs: android.content.SharedPreferences? = null
    val list = MutableStateFlow<List<Buddy>>(emptyList())
    fun init(ctx: android.content.Context) {
        if (prefs != null) return
        prefs = ctx.applicationContext.getSharedPreferences("buddies", android.content.Context.MODE_PRIVATE)
        list.value = runCatching { Api.json.decodeFromString<List<Buddy>>(prefs?.getString("all", null) ?: "[]") }.getOrDefault(emptyList())
    }
    /** Everyone seen in your room is remembered (newest first). */
    fun note(members: Map<String, RoomMember>, me: String) {
        val now = System.currentTimeMillis()
        val add = members.filter { (uid, m) -> uid != me && uid.isNotBlank() && now - m.seen < 120_000 }.map { (uid, m) -> Buddy(uid, m.name.ifBlank { "Friend" }, now) }
        if (add.isEmpty()) return
        val merged = (add + list.value).distinctBy { it.uid }.take(30)
        if (merged == list.value) return
        list.value = merged
        prefs?.edit()?.putString("all", Api.json.encodeToString(merged))?.apply()
    }
    fun remove(uid: String) { list.value = list.value.filter { it.uid != uid }; prefs?.edit()?.putString("all", Api.json.encodeToString(list.value))?.apply() }
}

object Invites {
    private const val CHANNEL = "together"

    /** The text shared by "Share / Invite" (also copied to the clipboard). */
    /** 0.9.8 (wt2): copy the invite and open the share sheet at once (title page). */
    fun shareNow(ctx: android.content.Context, code: String, title: String) {
        val text = shareText(code, title)
        runCatching { (ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("${Brand.NAME} invite", text)) }
        runCatching {
            ctx.startActivity(android.content.Intent.createChooser(
                android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, text), "Invite to watch together",
            ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
    fun shareText(code: String, title: String): String =
        "🎬 Watch \"$title\" with me on ${Brand.NAME}!\n${Brand.INVITE_URL}/$code" + (Together.me.takeIf { it.isNotBlank() }?.let { "?by=$it" } ?: "") + "\nRoom code: $code"

    /** Rings a buddy: their StreamX shows "<you> started watching <title> — tap to join". */
    suspend fun ring(b: Buddy, code: String, title: String): String? = withContext(Dispatchers.IO) {
        val t = Cloud.token() ?: return@withContext "Sign in first (Settings › Account & Cloud Sync)."
        val inv = Invite(Together.me, Together.myName.ifBlank { "A friend" }, title, code, System.currentTimeMillis())
        runCatching {
            val req = Request.Builder().url("${CloudConfig.DB_URL}/invites/${b.uid}.json?auth=$t").post(Api.json.encodeToString(inv).toRequestBody("application/json".toMediaType())).build()
            Api.http.newCall(req).execute().use { r -> if (r.isSuccessful) null else if (r.code == 401 || r.code == 403) "Not allowed — add the \"invites\" rule in Firebase" else "HTTP ${r.code}" }
                .also { if (it == null) runCatching { ConnectCalls.note(ConnectCalls.Entry(b.name, b.uid, title, code, inv.at, incoming = false)) } }
        }.getOrElse { "Couldn't reach the cloud" }
    }

    /** New invites for you: shown as notifications (tap = join), then removed. */
    suspend fun check(ctx: android.content.Context): Int = withContext(Dispatchers.IO) {
        Cloud.init(ctx)
        val uid = Cloud.user.value?.uid ?: return@withContext 0
        // Watch together: friend requests, introductions, plans, messages (phone only).
        if (!BuildConfig.IS_TV) runCatching { Social.check(ctx) }
        val t = Cloud.token() ?: return@withContext 0
        val body = runCatching { Api.get("${CloudConfig.DB_URL}/invites/$uid.json?auth=$t") }.getOrNull() ?: return@withContext 0
        if (body.trim() == "null") return@withContext 0
        val all = runCatching { Api.json.decodeFromString<Map<String, Invite>>(body) }.getOrDefault(emptyMap())
        val now = System.currentTimeMillis()
        var shown = 0
        all.forEach { (id, inv) ->
            if (now - inv.at < 2 * 3600_000L && inv.code.length == 4) {
                post(ctx, inv); shown++
                // 0.9.33 (batch 2 B2): rings show in Connect › Calls (missed until you join that room).
                runCatching { ConnectCalls.add(ctx, ConnectCalls.Entry(inv.fromName, inv.from, inv.title, inv.code, inv.at, incoming = true)) }
            }
            runCatching { Api.http.newCall(Request.Builder().url("${CloudConfig.DB_URL}/invites/$uid/$id.json?auth=$t").delete().build()).execute().close() }
        }
        shown
    }

    private fun post(ctx: android.content.Context, inv: Invite) = runCatching {
        val nm = ctx.getSystemService(android.content.Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        if (android.os.Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null)
            nm.createNotificationChannel(android.app.NotificationChannel(CHANNEL, "Watch together invites", android.app.NotificationManager.IMPORTANCE_HIGH))
        val open = android.content.Intent(ctx, MainActivity::class.java).putExtra("joinCode", inv.code).putExtra("joinFrom", inv.fromName).putExtra("joinTitle", inv.title).putExtra("joinBy", inv.from)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pi = android.app.PendingIntent.getActivity(ctx, inv.code.hashCode(), open, android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
        val n = androidx.core.app.NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_signal)
            .setContentTitle("${inv.fromName} started watching ${inv.title}")
            .setContentText("Waiting for you to join · tap to watch together")
            .setPriority(androidx.core.app.NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true).setContentIntent(pi).build()
        androidx.core.app.NotificationManagerCompat.from(ctx).notify(inv.code.hashCode(), n)
    }

    /** Checks while the app is open (every 20 s) and in the background (every 15 minutes). */
    fun start(ctx: android.content.Context) {
        val app = ctx.applicationContext
        runCatching {
            val req = androidx.work.PeriodicWorkRequestBuilder<InviteWorker>(15, java.util.concurrent.TimeUnit.MINUTES)
                .setConstraints(androidx.work.Constraints.Builder().setRequiredNetworkType(androidx.work.NetworkType.CONNECTED).build()).build()
            androidx.work.WorkManager.getInstance(app).enqueueUniquePeriodicWork("streamx-invites", androidx.work.ExistingPeriodicWorkPolicy.KEEP, req)
        }
        if (loop != null) return
        loop = CoroutineScope(SupervisorJob() + Dispatchers.IO).launch { while (isActive) { runCatching { check(app) }; delay(20_000) } }
    }
    private var loop: Job? = null
}

class InviteWorker(ctx: android.content.Context, params: androidx.work.WorkerParameters) : androidx.work.CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result { runCatching { Invites.check(applicationContext) }; return Result.success() }
}

/** Player › Watch together: Share / Invite (share sheet + link copied) and your buddies with a 🔔 to ring them. */
@Composable
fun TogetherInvite(code: String?, title: String, ensureRoom: suspend () -> String?) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val buddies by Buddies.list.collectAsState()
    var msg by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxWidth().padding(top = 14.dp)) {
        TextButton({
            scope.launch {
                val c = code ?: ensureRoom()
                // No room (not signed in / Firebase rule missing): still share an invite with the app link.
                if (c == null) Snack.show("Couldn't open a room (sign in, and add the \"rooms\" rule in Firebase) — sharing the app link")
                val text = if (c != null) Invites.shareText(c, title)
                    else "🎬 Let's watch \"$title\" together on ${Brand.NAME}!\nGet ${Brand.NAME}: ${Brand.REPO_URL}/releases/latest"
                runCatching {
                    val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("${Brand.NAME} invite", text))
                }
                Snack.show("Invite copied — paste it in any chat")
                runCatching {
                    ctx.startActivity(android.content.Intent.createChooser(
                        android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, text), "Invite to watch together",
                    ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
        }) { Icon(Icons.Default.Share, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Share / Invite") }
        if (buddies.isNotEmpty()) {
            Text("Your watch buddies", Modifier.padding(top = 10.dp, bottom = 4.dp), fontSize = 12.sp, color = Color(0xFF9AA3B5))
            buddies.take(8).forEach { b ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(30.dp).clip(CircleShape).background(Color(0x22FFFFFF)), Alignment.Center) {
                        Text(b.name.take(1).uppercase(), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                    Text(b.name, Modifier.weight(1f).padding(start = 10.dp), fontSize = 14.sp)
                    // 🔔 Ring: "<you> started watching <title> and is waiting for you".
                    Box(
                        Modifier.size(36.dp).clip(CircleShape).background(Color(0x1FE50914)).border(1.dp, Color(0x8CE50914), CircleShape)
                            .clickable {
                                scope.launch {
                                    val c = code ?: ensureRoom()
                                    if (c == null) { Snack.show("Couldn't open a room — sign in and check the Firebase \"rooms\" rule"); return@launch }
                                    val r = Invites.ring(b, c, title) ?: "Rang ${b.name} 🔔"
                                    msg = r; Snack.show(r)
                                }
                            },
                        Alignment.Center,
                    ) { Icon(Icons.Default.NotificationsActive, "Ring ${b.name}", Modifier.size(18.dp), tint = Color(0xFFFF8A80)) }
                }
            }
        }
        msg?.let { Text(it, Modifier.padding(top = 6.dp), fontSize = 12.sp, color = Color(0xFFB6BDCC)) }
    }
}


/** Quick reactions in the player while watching together: a smile button that opens six emoji. */
val QuickEmoji = listOf("😂", "😮", "🔥", "❤️", "😢", "👏")
@Composable
fun QuickReactBar(modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    // 0.9.31: drag it anywhere (it stays where you leave it while the room is open).
    var drag by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    Row(modifier.offset { androidx.compose.ui.unit.IntOffset(drag.x.toInt(), drag.y.toInt()) }
        .pointerInput(Unit) { detectDragGestures { ch, d -> ch.consume(); drag += d } }
        .clip(RoundedCornerShape(26.dp)).background(Color(0xCC14151B)).border(1.dp, Color(0x26FFFFFF), RoundedCornerShape(26.dp)).padding(4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(CircleShape).clickable { open = !open }, Alignment.Center) {
            Icon(if (open) Icons.Default.Close else Icons.Default.EmojiEmotions, "React", Modifier.size(22.dp), tint = Color(0xFFFFD0CC))
        }
        if (open) {
            Row {
                QuickEmoji.forEach { e ->
                    Box(Modifier.size(40.dp).clip(CircleShape).clickable { Together.react(e) }, Alignment.Center) { Text(e, fontSize = 22.sp) }
                }
            }
        }
    }
}
