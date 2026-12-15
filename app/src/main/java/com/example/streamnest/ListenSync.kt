package com.example.streamnest
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlin.math.abs

/**
 * Listen together, the driver. While this phone is in a music room it watches MusicPlayer every 250 ms:
 *  - a newer room state from someone else is applied (song, play / pause, position);
 *  - a change made on this phone is sent to the room if the person may control it, else put back;
 *  - someone buffering for over 1.5 s (Together.waitingFor) pauses everyone, and they carry on together;
 *  - this phone's queue is kept equal to the room's shared queue (ListenRoom.queue).
 * The host's phone is the clock (Together's 2 s ticker sends [snapshot]). Nothing here switches to another copy.
 */
object ListenSync {
    private val main = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var appCtx: Context? = null
    private var watcher: Job? = null
    private var loop: Job? = null
    private var providerSet = false

    private class Pending(val st: RoomState, val since: Long)
    @Volatile private var pending: Pending? = null
    private var appliedRev = 0L
    private var baseId: String? = null        // the song the room and this phone last agreed on
    private var basePlaying = false           // play / pause the room and this phone last agreed on
    private var ignoreUntil = 0L
    private var held = false                  // paused here only because a friend is buffering
    private var lastSeenId: String? = null
    private var lastPos = 0L
    private var lastDur = 0L
    private var lastRecon = 0L
    private var reconTries = 0
    private var lastSnap = 0L
    private var lastSnack = 0L
    private var lastErr = 0L
    private val fails = HashMap<String, Pair<Int, Long>>()

    private fun log(m: String) = ActLog.add("TOGETHER", "listen: $m")
    private fun idOf(t: LiveServer.Track?): String? =
        t?.id?.takeIf { it.startsWith("yt:") }?.removePrefix("yt:")?.takeIf { it.isNotBlank() }
    /** Index of [key] in [ids]; with doubles, the one closest to [cur]. -1 = not there. */
    private fun nearest(ids: List<String>, key: String?, cur: Int): Int {
        if (key == null) return -1
        var best = -1
        ids.forEachIndexed { i, s -> if (s == key && (best < 0 || abs(i - cur) < abs(best - cur))) best = i }
        return best
    }
    private fun hostName(): String =
        Together.remote.value?.host?.let { Together.members.value[it]?.name }?.ifBlank { null } ?: "the host"

    /** Call once (idempotent). Starts and stops the driver by itself as this phone enters / leaves a music room. */
    fun init(ctx: Context) {
        if (!Feature.listenTogether || watcher != null) return
        appCtx = ctx.applicationContext
        watcher = main.launch { ListenRoom.isMusicRoom.collect { on -> if (on) begin() else end() } }
    }

    /** What this phone is playing, as the room's state (the host's ticker sends this every 2 s). */
    private fun snapshot(): RoomState {
        val n = MusicPlayer.now.value
        val t = n.track
        val id = idOf(t)
        if (t == null || id == null || pending != null) return RoomState(type = "music")
        return RoomState(url = ListenTogether.marker(id), key = id, title = t.title, image = t.artworkURL, type = "music",
            pos = MusicPlayer.positionMs().toLong(), playing = n.playing || held)
    }

    private fun begin() {
        end()
        val n = MusicPlayer.now.value
        appliedRev = 0; baseId = idOf(n.track); basePlaying = n.playing; ignoreUntil = 0; pending = null; held = false
        reconTries = 0; lastRecon = 0; fails.clear(); lastSeenId = baseId
        Together.provider = { snapshot() }; providerSet = true
        log("this phone is in a music room (${if (Together.isHost) "host" else "guest"})")
        if (n.shuffle) log("shuffle is on: the order on this phone may differ from the room's")
        loop = main.launch {
            while (isActive) {
                runCatching { tick() }.onFailure {
                    if (System.currentTimeMillis() - lastErr > 20_000) { lastErr = System.currentTimeMillis(); log("sync step failed: ${it.message}") }
                }
                delay(250)
            }
        }
    }

    private fun end() {
        loop?.cancel(); loop = null
        rate(1f)
        if (providerSet) { Together.provider = null; providerSet = false }
        pending = null; held = false
    }

    // ── one step ──
    private fun tick() {
        if (!Together.active()) return
        val n = MusicPlayer.now.value
        val id = idOf(n.track)
        val pos = MusicPlayer.positionMs().toLong()
        val dur = n.durMs.toLong()
        try { step(id, pos, System.currentTimeMillis()) } finally { lastSeenId = id; lastPos = pos; lastDur = dur }
    }

    private fun step(id: String?, pos: Long, now: Long) {
        val n = MusicPlayer.now.value
        // The others wait for this phone when it buffers for over 1.5 s (Together does the counting).
        Together.setBuffering(n.buffering && !held)
        val r = Together.remote.value?.takeIf { it.type == "music" && ListenTogether.idOf(it.url) != null }

        // A song switch is under way: wait until it is ready, then jump to where the room is.
        pending?.let { p ->
            if (now - p.since > 15_000) {
                pending = null; baseId = id; basePlaying = n.playing
                log("couldn't start '${p.st.title}' on this phone in 15 s, carrying on")
            } else if (id == p.st.key && !n.buffering && n.durMs.toLong() > 0) {
                settle(p.st, 400)
                pending = null; baseId = id; basePlaying = p.st.playing && Together.waitingFor.value == null; ignoreUntil = now + 1500
            }
            return
        }

        // Something new from someone else.
        if (r != null && r.rev > appliedRev) {
            appliedRev = r.rev
            if (r.by != Together.me) { apply(r); return }
        }

        // A friend is buffering: pause here until they are ready, then carry on from where the room is.
        if (Together.waitingFor.value != null) {
            if (!held && n.playing && id != null && r?.playing != false) {
                held = true; MusicPlayer.toggle(); ignoreUntil = now + 1000
                log("paused: waiting for ${Together.waitingFor.value}")
            }
            return
        }
        if (held) {
            held = false; ignoreUntil = now + 1500
            if (r != null) apply(r) else if (!n.playing) MusicPlayer.toggle()
            log("carrying on together")
            return
        }

        // Queue: keep this phone's list equal to the room's (once a second).
        if (now - lastRecon > 1000) { lastRecon = now; reconcile() }

        if (now < ignoreUntil || r == null) return

        // Did something change on this phone?
        // 1. Another song.
        if (id != baseId) {
            val natural = lastSeenId == baseId && lastDur > 0 && lastPos >= lastDur - 3000   // the song simply ended
            when {
                natural -> { baseId = id; basePlaying = n.playing; if (Together.isHost) sendNow(true) }
                id != null && ListenRoom.canControl() -> { baseId = id; basePlaying = n.playing; sendNow(true) }
                else -> revert(r)
            }
            ignoreUntil = now + 1200
            return
        }
        // Buffering makes "playing" unreliable: look again when it is over.
        if (n.buffering) return
        val dur = n.durMs.toLong()
        // 2. Play / pause.
        if (n.playing != basePlaying) {
            if (!n.playing && dur > 0 && pos >= dur - 3000) { basePlaying = false; if (Together.isHost) sendNow(false) }
            else if (ListenRoom.canControl()) { basePlaying = n.playing; sendNow(false) }
            else revert(r)
            ignoreUntil = now + 1200
            return
        }
        // 3. Position.
        val want = (if (r.playing) Together.expected(r) else r.pos).coerceAtLeast(0)
        val gap = pos - want
        val diff = abs(gap)
        // 0.9.15: small gaps close by playing up to 12 % faster / slower (was: nothing below 1.2 s); a jump lands
        // ahead by this phone's loading time.
        when {
            Together.isHost -> { rate(1f); if (diff > 2000) sendNow(false) }         // the host's seek goes out at once
            ListenRoom.canControl() && diff > 2500 -> { rate(1f); sendNow(false) }   // a guest's seek (everyone controls)
            diff > 1000 && now - lastSnap > 1500 -> {                                // a seek by someone who may not, or drift
                lastSnap = now; rate(1f)
                MusicPlayer.seekTo(cap(want + if (r.playing) Together.seekLead else 0)); ignoreUntil = now + 800
                if (r.playing) leadAt = now
            }
            r.playing && n.playing && diff > 60 -> rate(1f + (if (gap > 0) -1 else 1) * (diff / 1000f * 0.12f).coerceIn(0.03f, 0.12f))
            else -> rate(1f)
        }
        if (leadAt > 0 && now - leadAt > 1500 && r.playing) { Together.learnLead(gap); leadAt = 0 }
    }

    private var leadAt = 0L
    private var rateNow = 1f
    private fun rate(f: Float) { if (abs(f - rateNow) < 0.005f) return; rateNow = f; MusicPlayer.syncSpeed(f) }

    private fun cap(ms: Long): Long { val d = MusicPlayer.now.value.durMs.toLong(); return if (d > 0) ms.coerceIn(0, d) else ms.coerceAtLeast(0) }

    /** Send what this phone is doing now to the room. */
    private fun sendNow(songChanged: Boolean) {
        val s = snapshot().let { if (songChanged) it.copy(pos = 0) else it }
        if (s.url.isNotEmpty()) Together.local(s)
        ignoreUntil = System.currentTimeMillis() + 1200
    }

    /** Make this phone's player match [st] (position and play / pause) when it is already on that song. */
    private fun settle(st: RoomState, thr: Long) {
        val n = MusicPlayer.now.value
        val pos = MusicPlayer.positionMs().toLong()
        val wantPlay = st.playing && Together.waitingFor.value == null
        val want = if (st.playing) Together.expected(st) else st.pos
        if (abs(pos - want) > thr) MusicPlayer.seekTo(cap(want + if (st.playing) Together.seekLead else 0))
        if (!n.buffering && n.playing != wantPlay) MusicPlayer.toggle()
    }

    /** Follow a state that came from the room. */
    private fun apply(r: RoomState) {
        val n = MusicPlayer.now.value
        val id = idOf(n.track)
        val waiting = Together.waitingFor.value != null
        held = r.playing && waiting
        val now = System.currentTimeMillis()
        ignoreUntil = now + 1200
        if (id == r.key) {
            settle(r, if (r.playing) 1000 else 80)
            baseId = id; basePlaying = r.playing && !waiting
            return
        }
        log("following the room to '${r.title}'")
        val local = MusicPlayer.queue.value.map { it.id.removePrefix("yt:") }
        val i = nearest(local, r.key, n.index)
        if (i >= 0) MusicPlayer.jumpTo(i)
        else {
            val ctx = appCtx ?: return
            val list = ListenRoom.queue.value
            val ids = list.map { it.entry.id }
            val j = nearest(ids, r.key, n.index)
            if (j >= 0) MusicPlayer.play(ctx, list.map { ListenTogether.toTrack(it.entry) }, j, fromRoom = true)
            else MusicPlayer.play(ctx, listOf(ListenTogether.toTrack(MqEntry(id = r.key, title = r.title, thumb = r.image))), 0, fromRoom = true)
        }
        pending = Pending(r, now)
    }

    /** Someone who may not control tried to: put the room's state back. A song this phone can't play isn't fought over. */
    private fun revert(r: RoomState) {
        val now = System.currentTimeMillis()
        val k = baseId ?: "?"
        val f = fails[k]
        val c = if (f != null && now - f.second < 20_000) f.first + 1 else 1
        fails[k] = c to now
        if (c > 3) {
            baseId = idOf(MusicPlayer.now.value.track); basePlaying = MusicPlayer.now.value.playing
            log("this phone keeps leaving the room's song (can't play it?), no longer pulling it back")
            if (now - lastSnack > 4000) { lastSnack = now; Snack.show("This phone can't stay on the room's song") }
            return
        }
        if (now - lastSnack > 4000) { lastSnack = now; Snack.show("Only ${hostName()} can control the music — the host can allow everyone") }
        apply(r)
    }

    // ── the shared queue ──
    private fun reconcile() {
        val ctx = appCtx ?: return
        if (!ListenRoom.isMusicRoom.value || (appliedRev == 0L && !Together.isHost)) return
        val items = ListenRoom.queue.value
        val want = items.map { it.entry.id }
        if (want.isEmpty()) return
        val local = MusicPlayer.queue.value.map { it.id.removePrefix("yt:") }
        if (local == want) { reconTries = 0; return }
        val n = MusicPlayer.now.value
        val cur = n.index
        // 1. Songs removed from the room leave this phone's list (never the one playing).
        val left = HashMap<String, Int>()
        want.forEach { left[it] = (left[it] ?: 0) + 1 }
        val extra = ArrayList<Int>()
        local.forEachIndexed { i, s -> val c = left[s] ?: 0; if (c > 0) left[s] = c - 1 else extra.add(i) }
        val toRemove = extra.filter { it != cur }.sortedDescending()
        if (toRemove.isNotEmpty()) { toRemove.forEach { MusicPlayer.removeAt(it) }; return }
        if (extra == listOf(cur) && local.filterIndexed { i, _ -> i != cur } == want) return   // only the playing song was removed
        // 2. Songs added (or any other difference): rebuild the list around the song that is playing.
        val id = idOf(n.track) ?: return
        val idx = nearest(want, id, cur)
        if (idx < 0) return
        if (++reconTries > 4) { if (reconTries == 5) log("this phone's queue won't match the room's, giving up for now"); return }
        log("updating this phone's queue (${local.size} → ${want.size} songs)")
        val st = RoomState(key = id, type = "music", pos = MusicPlayer.positionMs().toLong(), playing = n.playing, receivedAt = System.currentTimeMillis())
        pending = Pending(st, System.currentTimeMillis())
        MusicPlayer.play(ctx, items.map { ListenTogether.toTrack(it.entry) }, idx, fromRoom = true)
    }

    // ── the host starts a room ──
    /** 0.9.31: whatever the host (or anyone allowed to control) plays becomes the room's queue: the song and its radio. */
    suspend fun shareQueue(list: List<LiveServer.Track>) {
        val c = Together.code.value ?: return
        if (!ListenRoom.canControl() || list.isEmpty()) return
        val now = Together.serverNow()
        val seed = LinkedHashMap<String, JsonElement>()
        list.take(100).forEachIndexed { i, tr ->
            ListenTogether.fromTrack(tr, Together.me, Together.myName, now)?.let { e -> seed[ListenTogether.newKey(now + i, Together.me)] = ListenTogether.toJson(e) }
        }
        if (seed.isEmpty()) return
        val ok = Together.call("PUT", "${Together.base(c)}/mq", JsonObject(seed).toString()) != null
        log(if (ok) "room $c: new song and its radio shared (${seed.size} songs)" else "room $c: couldn't share the new queue")
    }

    /** Starts a music room from the song playing now and its queue. Null = done (the code is in Together.code), else why not. */
    suspend fun startRoom(ctx: Context): String? {
        if (!Feature.listenTogether) return "Listen together is off"
        init(ctx)
        val n = MusicPlayer.now.value
        val t = n.track ?: return "Play a song first"
        val id = idOf(t) ?: return "Only YouTube Music songs can be shared in a room"
        val st = RoomState(key = id, url = ListenTogether.marker(id), title = t.title, image = t.artworkURL, type = "music",
            pos = MusicPlayer.positionMs().toLong(), playing = n.playing)
        val queueNow = MusicPlayer.queue.value
        val err = Together.create(st)
        if (err != null) return err
        val c = Together.code.value ?: return "Couldn't open the room"
        // The host's queue becomes the room's (one write; keys one millisecond apart keep the order).
        val serverNow = Together.serverNow()
        val seed = LinkedHashMap<String, JsonElement>()
        queueNow.take(100).forEachIndexed { i, tr ->
            ListenTogether.fromTrack(tr, Together.me, Together.myName, serverNow)?.let { e -> seed[ListenTogether.newKey(serverNow + i, Together.me)] = ListenTogether.toJson(e) }
        }
        if (seed.isEmpty()) ListenTogether.fromTrack(t, Together.me, Together.myName, serverNow)?.let { seed[ListenTogether.newKey(serverNow, Together.me)] = ListenTogether.toJson(it) }
        if (seed.isNotEmpty()) {
            val ok = Together.call("PATCH", "${Together.base(c)}/mq", JsonObject(seed).toString()) != null
            log(if (ok) "room $c: queue shared (${seed.size} songs)" else "room $c: couldn't share the queue (check the Firebase rules for mq)")
        }
        return null
    }
}
