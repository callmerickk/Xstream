package com.example.streamnest

import android.content.Context
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Xpress' player: one ExoPlayer for the whole app (watch page, mini player, Shorts).
 * Quality ([quality]): MAX = starts at the best this screen can show; AUTO = follows the internet speed; or a fixed size.
 * All of it happens inside the same video ([XpressSource] puts every size in one manifest): no reload, no layout change.
 */
@OptIn(UnstableApi::class)
class XpressPlayer(private val ctx: Context, private val scope: CoroutineScope, private val store: XpressStore) {
    companion object { const val MAX = -1; const val AUTO = 0 }

    val player: ExoPlayer = ExoPlayer.Builder(ctx)
        .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(20_000, 50_000, 1_000, 2_000).build())
        .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
        .setHandleAudioBecomingNoisy(true)
        .setSeekBackIncrementMs(10_000).setSeekForwardIncrementMs(10_000)
        .build()

    var item by mutableStateOf<XpItem?>(null); private set
    var error by mutableStateOf<String?>(null); private set
    var loading by mutableStateOf(false); private set
    var playing by mutableStateOf(false); private set
    var ended by mutableStateOf(false); private set
    var firstFrame by mutableStateOf(false); private set
    var ratio by mutableFloatStateOf(16f / 9f); private set
    var posMs by mutableStateOf(0L); private set
    var durMs by mutableStateOf(0L); private set
    var bufMs by mutableStateOf(0L); private set
    /** Sizes this video has and this phone can play, biggest first (1080, 720…). */
    var sizes by mutableStateOf<List<Int>>(emptyList()); private set
    var autoWorks by mutableStateOf(false); private set
    var quality by mutableIntStateOf(MAX); private set
    /** The size on screen now. */
    var size by mutableIntStateOf(0); private set
    var speed by mutableFloatStateOf(1f); private set
    var langs by mutableStateOf<List<Pair<String, String>>>(emptyList()); private set
    var lang by mutableStateOf(""); private set

    private var job: Job? = null
    private var from = ""
    private var how = ""
    private val failed = HashSet<String>()
    private var tries = 0
    private var loop = false
    private var openedAt = 0L
    /** Biggest size worth starting with on this screen: 1080 on a normal phone, 1440 when its short side has that many dots. */
    private val screenMax: Int = ctx.resources.displayMetrics.let { max(1080, label(min(it.widthPixels, it.heightPixels), 0)) }

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
        override fun onPlaybackStateChanged(state: Int) {
            loading = state == Player.STATE_BUFFERING
            ended = state == Player.STATE_ENDED
            if (state == Player.STATE_READY) durMs = player.duration.coerceAtLeast(0)
            if (state == Player.STATE_ENDED) savePlace()
        }
        override fun onRenderedFirstFrame() {
            if (!firstFrame) ActLog.add("XPRESS", "${item?.id} · first picture after ${System.currentTimeMillis() - openedAt} ms · ${size}p · $from $how")
            firstFrame = true; error = null
        }
        override fun onVideoSizeChanged(v: VideoSize) {
            if (v.width <= 0 || v.height <= 0) return
            ratio = v.width * v.pixelWidthHeightRatio / v.height
            val n = label(v.width, v.height)
            if (n != size && size != 0) ActLog.add("XPRESS", "${item?.id} · picture ${size}p → ${n}p (${if (quality == AUTO) "Auto" else "chosen"})")
            size = n
        }
        override fun onTracksChanged(tracks: Tracks) { if (!tracks.isEmpty) { readSizes(tracks); apply() } }
        override fun onPlayerError(e: PlaybackException) {
            val v = item ?: return
            val code = generateSequence<Throwable>(e) { it.cause }.filterIsInstance<androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.responseCode
            ActLog.add("XPRESS", "${v.id} · stopped at ${player.currentPosition / 1000} s · ${e.errorCodeName}${code?.let { " (HTTP $it)" } ?: ""} · $from $how")
            if (code == 401 || code == 403) XpressSource.refused(from)
            // No internet: the same source is kept and "Try again" continues from here.
            val offline = code == null && (e.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED || e.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT)
            if (offline) { loading = false; error = "No internet connection."; return }
            failed += from
            if (tries++ < 4) load(v, player.currentPosition, keepPicture = true) else { loading = false; error = XpressSource.why(v.id) }
        }
    }

    init {
        player.addListener(listener)
        scope.launch {
            var n = 0
            while (isActive) {
                delay(500)
                if (item == null) continue
                posMs = player.currentPosition; bufMs = player.bufferedPosition
                if (playing && ++n % 20 == 0) savePlace()
            }
        }
    }

    fun open(v: XpItem, repeat: Boolean = false) {
        if (item?.id == v.id && error == null) { loop = repeat; player.repeatMode = if (repeat) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF; if (ended) player.seekTo(0); player.play(); return }
        savePlace()
        item = v; loop = repeat; failed.clear(); tries = 0; quality = MAX; speed = 1f; lang = ""; ratio = if (v.kind == XpKind.SHORT) 9f / 16f else 16f / 9f
        MusicPlayer.pauseForVideo()
        load(v, if (repeat) 0L else store.place(v.id), keepPicture = false)
    }

    fun again() { val v = item ?: return; failed.clear(); tries = 0; load(v, player.currentPosition, keepPicture = false) }

    private fun load(v: XpItem, at: Long, keepPicture: Boolean) {
        job?.cancel()
        if (!keepPicture) { player.stop(); player.clearMediaItems(); firstFrame = false; sizes = emptyList(); size = 0; langs = emptyList(); posMs = at; durMs = 0; bufMs = 0; openedAt = System.currentTimeMillis() }
        loading = true; error = null; ended = false
        job = scope.launch {
            val f = XpressSource.find(v.id, failed.toSet())
            if (item?.id != v.id) return@launch
            if (f == null) { loading = false; error = XpressSource.why(v.id); return@launch }
            from = f.from; how = f.how; autoWorks = f.adaptive; langs = f.langs.map { (l, n) -> norm(l) to n }
            // The language stays what it was: the chosen one, else the video's original (never a dub picked by itself).
            if (lang.isEmpty()) lang = norm(f.lang)
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                .setForceHighestSupportedBitrate(quality != AUTO)
                .setPreferredAudioLanguage(lang.ifEmpty { null }).build()
            player.setMediaSource(f.source, at.coerceAtLeast(0))
            player.repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            player.setPlaybackSpeed(speed)
            player.prepare(); player.play()
        }
    }

    // ───────────── quality ─────────────

    /** [kind]: 0 = H.264, 1 = plain VP9, 2 = the rest (HDR, AV1). */
    private class Pic(val group: Tracks.Group, val i: Int, val size: Int, val fps: Float, val kind: Int, val rate: Int)
    private var pics: List<Pic> = emptyList()

    private fun readSizes(t: Tracks) {
        pics = t.groups.filter { it.type == C.TRACK_TYPE_VIDEO }.flatMap { g ->
            (0 until g.length).filter { g.isTrackSupported(it) }.mapNotNull { i ->
                val f = g.getTrackFormat(i)
                if (f.width <= 0 || f.height <= 0) null else Pic(g, i, label(f.width, f.height), f.frameRate, f.codecs.orEmpty().let { c -> if (c.contains("avc")) 0 else if (c.contains("vp9") || c.contains("vp09.00")) 1 else 2 }, f.bitrate)
            }
        }
        sizes = pics.map { it.size }.distinct().sortedDescending()
        // Soundtracks of a playlist are only known now.
        val l = t.groups.filter { it.type == C.TRACK_TYPE_AUDIO && it.length > 0 }.map { it.getTrackFormat(0) }.filter { !it.language.isNullOrBlank() }.distinctBy { it.language }
        if (langs.isEmpty() && l.size > 1) langs = l.map { f -> f.language!! to (f.label ?: YtDirect.langName(f.language!!.substringBefore('-'))) }
    }

    private fun apply() {
        if (pics.isEmpty()) return
        val o = if (quality == AUTO) {
            // One kind of picture only (switching between kinds can stutter): the one with the most sizes.
            val g = pics.groupBy { it.group to it.kind }.entries.sortedBy { it.key.second }.maxByOrNull { e -> e.value.map { it.size }.distinct().size }!!
            TrackSelectionOverride(g.key.first.mediaTrackGroup, g.value.map { it.i })
        } else {
            val want = if (quality == MAX) (sizes.firstOrNull { it <= screenMax } ?: sizes.last()) else (sizes.firstOrNull { it <= quality } ?: sizes.last())
            val p = pics.filter { it.size == want }.sortedWith(compareBy<Pic> { it.kind }.thenByDescending { it.fps }.thenByDescending { it.rate }).first()
            TrackSelectionOverride(p.group.mediaTrackGroup, listOf(p.i))
        }
        val now = player.trackSelectionParameters
        if (now.overrides[o.mediaTrackGroup] == o && now.forceHighestSupportedBitrate == (quality != AUTO)) return
        player.trackSelectionParameters = now.buildUpon().setOverrideForType(o).setForceHighestSupportedBitrate(quality != AUTO).build()
    }

    fun chooseQuality(q: Int) { quality = q; ActLog.add("XPRESS", "${item?.id} · quality ${when (q) { AUTO -> "Auto"; MAX -> "highest"; else -> "${q}p" }}"); apply() }
    fun chooseSpeed(s: Float) { speed = s; player.setPlaybackSpeed(s) }
    fun chooseLang(l: String) { lang = l; player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setPreferredAudioLanguage(l).build() }

    // ───────────── controls ─────────────

    fun toggle() { if (ended) { player.seekTo(0); player.play() } else if (player.playWhenReady) player.pause() else player.play() }
    fun seekTo(ms: Long) { posMs = ms; player.seekTo(ms) }
    fun jump(ms: Long) = seekTo((player.currentPosition + ms).coerceIn(0, if (durMs > 0) durMs else Long.MAX_VALUE))
    fun pause() { savePlace(); player.pause() }
    fun attach(v: TextureView) = player.setVideoTextureView(v)
    fun detach(v: TextureView) = player.clearVideoTextureView(v)
    fun close() { savePlace(); job?.cancel(); item = null; player.stop(); player.clearMediaItems(); firstFrame = false; error = null; loading = false }
    fun release() { savePlace(); job?.cancel(); player.removeListener(listener); player.release() }

    private fun savePlace() {
        val v = item ?: return
        if (!firstFrame) return
        store.seen(v, if (v.kind == XpKind.SHORT) 0 else player.currentPosition, player.duration.coerceAtLeast(0))
    }
}

@OptIn(UnstableApi::class)
private fun norm(l: String) = if (l.isEmpty()) "" else androidx.media3.common.util.Util.normalizeLanguageCode(l) ?: l
private val Steps = listOf(144, 240, 360, 480, 720, 1080, 1440, 2160, 4320)
/** YouTube's name for a picture size: 1920×800 and 1080×1920 are both "1080". */
private fun label(w: Int, h: Int): Int {
    val q = max(min(w, h).takeIf { h > 0 } ?: w, (max(w, h) * 9f / 16f).roundToInt().takeIf { h > 0 } ?: 0)
    return Steps.minByOrNull { abs(it - q) }!!
}
