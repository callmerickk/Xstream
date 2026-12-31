package com.example.streamnest

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * 0.9.60: songs fade into each other.
 *  - By itself: a second player ([make]) takes over the last seconds of the song and fades them out, while the main player
 *    already starts the next song and fades it in. If that player or the next song isn't ready, the end simply fades out.
 *  - Skipped: the song fades out quickly, the next one fades in.
 * Not in a shared room (everyone must stay on the same second), not for videos, not on repeat one. Main thread only.
 */
@OptIn(UnstableApi::class)
class MusicFade(private val ctx: Context, private val main: ExoPlayer, private val make: () -> ExoPlayer) : Player.Listener {
    companion object {
        /** Seconds the songs overlap; 0 = off. */
        val sec = MutableStateFlow(5)
        private var live: MusicFade? = null
        private fun prefs(c: Context) = c.getSharedPreferences("music", Context.MODE_PRIVATE)
        fun set(c: Context, v: Int) { sec.value = v; prefs(c).edit().putInt("fadeSec", v).apply(); MusicLog.add("fade between songs: ${if (v == 0) "off" else "$v s"}") }
        /** A skip: fades out first, then [go]. */
        fun skip(go: () -> Unit) { val f = live; if (f == null) go() else f.out(go) }
    }

    private val h = Handler(Looper.getMainLooper())
    private var tail: ExoPlayer? = null
    private var tailStart = 0L
    /** 0 nothing · 1 the second player is ready · 2 it has started, silent · 3 crossing · -1 only fade out at the end */
    private var phase = 0
    private var since = 0L
    /** 0.9.61: how long this phone's second player needs from "play" to sound (learned; ~0.7 s on the owner's phone). */
    private var lag = 650L
    private var mark = 0L
    private var aligned = false
    private var crossing = false
    private var needIn = false
    private var lastId: String? = null
    private var pending: (() -> Unit)? = null
    private var mainRamp: Runnable? = null
    private var tailRamp: Runnable? = null
    private val loop = object : Runnable {
        override fun run() { if (main.isPlaying) h.postDelayed(this, runCatching { step() }.getOrDefault(500L)) }
    }

    private val BLEND = 2_400L
    fun start() { SurfTune.load(ctx); sec.value = prefs(ctx).getInt("fadeSec", 5); lag = prefs(ctx).getLong("fadeLag", 650L).coerceIn(0L, 1_300L); live = this; main.addListener(this); h.post(object : Runnable { override fun run() { if (main.playWhenReady) android.util.Log.i("SURFT", "VOL ${main.currentMediaItem?.mediaId} v=${"%.2f".format(main.volume)} p=${main.currentPosition} ${main.isPlaying} | tail ${tail?.let { "v=${"%.2f".format(it.volume)} p=${it.currentPosition} ${it.isPlaying}" }}"); h.postDelayed(this, 100) } }) }
    fun stop() { if (live === this) live = null; main.removeListener(this); h.removeCallbacksAndMessages(null); dropTail() }

    private fun room() = Feature.listenTogether && ListenRoom.isMusicRoom.value
    private fun on() = sec.value > 0 && !room()

    private fun ramp(from: Float, to: Float, ms: Long, set: (Float) -> Unit, keep: (Runnable?) -> Unit, done: () -> Unit) {
        val t0 = SystemClock.elapsedRealtime()
        val r = object : Runnable {
            override fun run() {
                val k = ((SystemClock.elapsedRealtime() - t0).toFloat() / ms.coerceAtLeast(1)).coerceIn(0f, 1f)
                // Equal power: the two songs together stay equally loud.
                val e = if (to > from) sin(k * PI / 2).toFloat() else 1f - cos(k * PI / 2).toFloat()
                set(from + (to - from) * e)
                if (k < 1f) h.postDelayed(this, 16) else { keep(null); done() }
            }
        }
        keep(r); r.run()
    }
    private fun stopMainRamp() { mainRamp?.let(h::removeCallbacks); mainRamp = null }
    private fun rampMain(to: Float, ms: Long, done: () -> Unit = {}) { stopMainRamp(); ramp(main.volume, to, ms, { main.volume = it }, { mainRamp = it }, done) }

    private fun dropTail() {
        tailRamp?.let(h::removeCallbacks); tailRamp = null
        tail?.let { runCatching { it.release() } }; tail = null
    }

    private fun out(go: () -> Unit) {
        val before = pending
        if (before != null) {
            // Tapped again. Surf UI: one more song further, still in the same fade; else without waiting.
            if (SurfTune.on && tail != null) { pending = { before(); go() }; return }
            pending = null; stopMainRamp(); before(); go(); return
        }
        if (!on() || !main.isPlaying || phase == 3) { go(); return }
        if (SurfTune.on) { blend(go); return }
        pending = go
        rampMain(0f, 260) { pending?.let { pending = null; it() } }
    }

    /** The old song has been handed over and waits, a little softer, until the new one can really be heard. */
    private var holding = false
    /** From a tap on Next to the sound of the second player (learned, like [lag]). */
    private var skipLag = 700L

    /**
     * Surf UI: the song you leave plays on and fades slowly while the next one comes in under it. A second player takes the old
     * song over. 0.9.80: it says it plays long before it is heard (~0.7 s), so the old song stopped, and its end came back over
     * the new one. Now it is taken over only when it really sounds, at the same place in the song; the main player goes on until
     * then. And the end is held until the new song sounds, so there is no hole between them.
     */
    private fun blend(go: () -> Unit) {
        val item = main.currentMediaItem
        if (item == null || main.duration - main.currentPosition < 6_000L) { pending = go; rampMain(0f, 700) { pending?.let { pending = null; it() } }; return }
        dropTail(); phase = 0; holding = false
        var at = main.currentPosition + skipLag
        val t = runCatching { make().apply {
            audioSessionId = main.audioSessionId; playbackParameters = main.playbackParameters; volume = 0f
            setMediaItem(item, at); playWhenReady = true; prepare()
        } }.getOrNull()
        tail = t; pending = go
        // You hear at once that the tap counted.
        rampMain(0.62f, 900)
        val from = SystemClock.elapsedRealtime(); var moved = 0
        val r = object : Runnable { override fun run() {
            if (pending == null || tail !== t) return
            val took = SystemClock.elapsedRealtime() - from
            if (t != null && t.isPlaying && t.currentPosition > at + 40L) {
                val behind = main.currentPosition - t.currentPosition
                if (moved == 0) skipLag = (skipLag + behind).coerceIn(200L, 1_600L)
                if (abs(behind) > 45L && moved < 2 && took < 1_500L) { moved++; at = main.currentPosition + 140L; t.seekTo(at); h.postDelayed(this, 12); return }
                val act = pending; pending = null; phase = 3; crossing = true; holding = true
                val v = main.volume; stopMainRamp(); t.volume = v; main.volume = 0f
                MusicLog.add("fade: next, handed over after $took ms, $behind ms apart")
                act?.invoke()
                ramp(v, v * 0.7f, 3_500L, { x -> tail?.volume = x }, { tailRamp = it }) {}
                // The new song doesn't come (no internet): the old one goes out by itself.
                h.postDelayed({ if (holding && tail === t) { holding = false; letGo(1_500L) } }, 6_000L)
                // There was no next song after all: the old one stays.
                h.postDelayed({ if (crossing) { crossing = false; holding = false; dropTail(); phase = 0; rampMain(1f, 300) } }, 1_800L)
            } else if (took > 2_200L || t == null) { dropTail(); rampMain(0f, 700) { pending?.let { pending = null; it() } } }
            else h.postDelayed(this, 12)
        } }
        r.run()
    }
    private fun letGo(ms: Long) { val t = tail ?: return; tailRamp?.let(h::removeCallbacks); ramp(t.volume, 0f, ms, { v -> tail?.volume = v }, { tailRamp = it }) { dropTail(); if (phase == 3) phase = 0 } }

    private fun startIn() { needIn = false; if (holding) { holding = false; letGo(BLEND) }; rampMain(1f, if (phase == 3) (if (SurfTune.on) BLEND else sec.value * 600L) else if (SurfTune.on) 1_600L else 750L) }

    /** Looks where the song is; returns when to look again. */
    private fun step(): Long {
        val now = SystemClock.elapsedRealtime()
        val dur = main.duration
        val rem = dur - main.currentPosition
        val len = sec.value * 1000L
        val next = main.nextMediaItemIndex
        val ok = on() && dur != C.TIME_UNSET && dur > 30_000L && next != C.INDEX_UNSET && next != main.currentMediaItemIndex &&
            main.repeatMode != Player.REPEAT_MODE_ONE && main.currentMediaItem?.localConfiguration?.uri?.scheme in setOf("ytm", "xlive")
        if (needIn && mainRamp == null) startIn()
        val ending = ok && phase == -1 && rem <= 1_800L
        // Never left quiet by accident.
        if (!ending && !needIn && !crossing && !holding && pending == null && mainRamp == null && main.volume < 1f) rampMain(1f, 300)
        if (!ok) { if (phase in 1..2) { dropTail(); phase = 0 }; return 500L }
        if (phase == 3) return 500L
        when {
            rem > len + 15_000L -> if (phase != 0) { dropTail(); phase = 0 }
            phase == 0 && rem > len + 2_500L -> prepareTail(dur - len)
            phase == 0 -> phase = -1
            phase == 1 && rem <= len + lag + 60L ->
                if (tail?.playbackState == Player.STATE_READY && nextReady(next)) { tail?.play(); phase = 2; since = now; mark = tailStart; aligned = false }
                else if (rem < len - 1_000L) { MusicLog.add("fade: the next song wasn't ready, only fading out"); dropTail(); phase = -1 }
            phase == 2 -> {
                val t = tail
                if (t != null && t.isPlaying && t.currentPosition > mark + 30L) {
                    // Both play the same song now, the second one silent. It must be at the same place, or a bit of the song
                    // is heard twice.
                    val behind = main.currentPosition - t.currentPosition
                    if (!aligned) { aligned = true; lag = (lag + behind).coerceIn(0L, 1_300L); prefs(ctx).edit().putLong("fadeLag", lag).apply()
                        if (abs(behind) > 60L) { mark = main.currentPosition + 120L; since = now; t.seekTo(mark); return 12L } }
                    cross(t)
                } else if (now - since > 2_500L) { MusicLog.add("fade: the second player didn't start in time, only fading out"); dropTail(); phase = -1 }
            }
        }
        if (ending) { stopMainRamp(); main.volume = (rem / 1_800f).coerceIn(0f, 1f) }
        return if (phase == 2) 12L else if (rem < len + 2_500L || ending || rem < 2_500L) 25L else 500L
    }

    private fun nextReady(i: Int): Boolean {
        val u = main.getMediaItemAt(i).localConfiguration?.uri ?: return false
        val id = u.lastPathSegment.orEmpty()
        return u.scheme == "xlive" || u.scheme == "ytm" && (YtDirect.cached(id) || YtDirect.playlistReady(id) || MusicDownloads.saved(id) != null)
    }

    private fun prepareTail(at: Long) {
        val item = main.currentMediaItem ?: return
        phase = 1; tailStart = at
        tail = runCatching {
            make().apply {
                audioSessionId = main.audioSessionId   // the same equaliser, bass and loudness
                playbackParameters = main.playbackParameters
                volume = 0f
                setMediaItem(item, at)
                playWhenReady = false
                prepare()
            }
        }.getOrNull()
        if (tail == null) phase = -1
    }

    private fun cross(t: ExoPlayer) {
        val ms = (t.duration - t.currentPosition).coerceIn(800L, sec.value * 1000L)
        MusicLog.add("fade: into the next song over ${"%.1f".format(ms / 1000f)} s · handed over ${t.currentPosition - main.currentPosition} ms apart")
        stopMainRamp()
        t.volume = 1f; main.volume = 0f
        phase = 3; crossing = true
        main.seekToNextMediaItem()
        ramp(1f, 0f, ms, { v -> tail?.volume = v }, { tailRamp = it }) { dropTail(); if (phase == 3) phase = 0 }
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        // The same song with a better cover is not a new song.
        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED && mediaItem?.mediaId == lastId) return
        lastId = mediaItem?.mediaId
        if (crossing) crossing = false
        else { dropTail(); phase = 0 }
        stopMainRamp()
        if (!on()) { needIn = false; main.volume = 1f; return }
        main.volume = 0f
        if (main.isPlaying) startIn() else needIn = true
    }
    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (!isPlaying) return
        if (needIn) startIn()
        h.removeCallbacks(loop); h.post(loop)
    }
    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        if (playWhenReady || pending != null) return
        dropTail(); phase = 0; crossing = false; holding = false
        if (!needIn) { stopMainRamp(); main.volume = 1f }
    }
    override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
        // Moved inside the same song: the end isn't near any more, or is somewhere else.
        if (reason == Player.DISCONTINUITY_REASON_SEEK && old.mediaItemIndex == new.mediaItemIndex && phase != 3) { dropTail(); phase = 0 }
    }
}
