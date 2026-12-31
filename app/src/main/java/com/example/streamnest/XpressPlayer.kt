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

    private val sounds get() = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build()
    val player: ExoPlayer = ExoPlayer.Builder(ctx)
        .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(20_000, 50_000, 1_000, 2_000).build())
        .setAudioAttributes(sounds, true)
        .setHandleAudioBecomingNoisy(true)
        .setWakeMode(C.WAKE_MODE_NETWORK)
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
    /** The picture without black bars that are part of the file: its shape, and the share cut off each side. */
    var shape by mutableFloatStateOf(16f / 9f); private set
    var cutX by mutableFloatStateOf(0f); private set
    var cutY by mutableFloatStateOf(0f); private set
    private val bars = XpressBars()
    private var view: TextureView? = null
    private var look: android.graphics.Bitmap? = null
    private var looked = 0
    private fun reshape() { cutX = bars.x; cutY = bars.y; shape = (ratio * (1f - 2f * cutX) / (1f - 2f * cutY)).coerceIn(0.3f, 3.5f) }
    private fun lookForBars() {
        val v = view ?: return
        if (web != null || back || !playing || !firstFrame || item?.kind != XpKind.VIDEO || !v.isAvailable) return
        // Every 1.5 s for the first minute; after that only to notice a film that fills the frame for some scenes.
        looked++
        if (looked % (if (looked < 5) 1 else if (looked < 120) 3 else 8) != 0 || (looked > 120 && cutX == 0f && cutY == 0f)) return
        runCatching {
            val b = look ?: android.graphics.Bitmap.createBitmap(96, 180, android.graphics.Bitmap.Config.ARGB_8888).also { look = it }
            v.getBitmap(b)
            if (bars.look(b)) { reshape(); ActLog.add("XPRESS", "${item?.id} · black bars in the file · sides ${(cutX * 100).roundToInt()} % · top ${(cutY * 100).roundToInt()} %") }
        }
    }

    /** 0.9.81: a trailer on a film's page: it always starts at the beginning and is not written into Xpress' own list. */
    var quiet = false
    var muted by mutableStateOf(false); private set
    private var loud = 1f
    fun mute(on: Boolean) { muted = on; vol(loud) }

    // ── for the page around it: these work with the screen off too ──
    var onOpen: (XpItem) -> Unit = {}
    var onEnd: () -> Unit = {}
    var onPlaying: () -> Unit = {}
    var onClose: () -> Unit = {}
    /** Only the sound is wanted: nobody sees the picture. After 20 s its data is saved too. */
    var back = false; private set
    private var backJob: Job? = null
    fun away(on: Boolean) {
        if (back == on) return
        back = on; backJob?.cancel()
        fun video(off: Boolean) { player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, off).build() }
        if (on) { ActLog.add("XPRESS", "${item?.id} · goes on in the background"); backJob = scope.launch { delay(20_000); video(true) } } else video(false)
    }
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

    // ── extras of the video on screen ──
    var captions by mutableStateOf<List<YtDirect.Caption>>(emptyList()); private set
    var caption by mutableStateOf<YtDirect.Caption?>(null); private set
    var cues by mutableStateOf<List<XpCue>>(emptyList()); private set
    var board by mutableStateOf<XpressBoard?>(null); private set
    /** Speed while the picture is held (null = not held). */
    var held by mutableStateOf<Float?>(null); private set
    var boost by mutableStateOf(false); private set
    var night by mutableStateOf(false); private set
    var repeat by mutableStateOf(false); private set
    /** Sleep timer: minutes chosen (0 = off, -1 = at the end of this video). */
    var sleep by mutableIntStateOf(0); private set
    private var sleepJob: Job? = null
    private var subJob: Job? = null

    private var job: Job? = null
    private var from = ""
    private var how = ""
    private val failed = HashSet<String>()
    private var tries = 0
    private var loop = false
    private var openedAt = 0L
    /** Biggest size worth starting with on this screen: 1080 on a normal phone, 1440 when its short side has that many dots. */
    private val screenMax: Int = ctx.resources.displayMetrics.let { max(1080, label(min(it.widthPixels, it.heightPixels), 0)) }

    /** Errors of a slow connection (not of the source). */
    private val netCodes = setOf(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT, PlaybackException.ERROR_CODE_IO_UNSPECIFIED, PlaybackException.ERROR_CODE_TIMEOUT)

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) { if (web == null) { playing = isPlaying; if (isPlaying) onPlaying() } }
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            // We asked to play and Android refused the sound at once: play without asking for it.
            if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS && polite && System.currentTimeMillis() - askedAt < 1_200) {
                ActLog.add("XPRESS", "sound refused by Android (mode ${audio.mode}) · playing anyway")
                scope.launch { polite = false; player.setAudioAttributes(sounds, false); player.play() }
            }
        }
        override fun onPlaybackStateChanged(state: Int) {
            if (web != null) return
            loading = state == Player.STATE_BUFFERING
            ended = state == Player.STATE_ENDED
            if (state == Player.STATE_READY) sound()
            if (state == Player.STATE_READY) { durMs = player.duration.coerceAtLeast(0); loadSkips() }
            if (state == Player.STATE_ENDED) { savePlace(); onEnd() }
        }
        override fun onRenderedFirstFrame() {
            if (!firstFrame) ActLog.add("XPRESS", "${item?.id} · first picture after ${System.currentTimeMillis() - openedAt} ms · ${size}p · $from $how")
            firstFrame = true; error = null; weakLine = null; weakTries = 0
        }
        override fun onVideoSizeChanged(v: VideoSize) {
            if (v.width <= 0 || v.height <= 0) return
            ratio = v.width * v.pixelWidthHeightRatio / v.height; reshape()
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
            if (offline && waitForWeak(v, player.currentPosition, e.errorCodeName)) return
            if (offline) { loading = false; weakLine = null; error = if (online()) "The internet is too slow for this video right now." else "No internet connection."; return }
            failed += if (code != 401 && code != 403 && how == "file") "$from $how" else from
            if (tries++ < 4) load(v, player.currentPosition, keepPicture = true) else if (code == null && e.errorCode in netCodes && waitForWeak(v, player.currentPosition, e.errorCodeName)) Unit else startWeb(v, player.currentPosition)
        }
    }

    // ── weak internet (0.9.81) ──
    // A slow connection made the direct source time out, and YouTube's own player then opened and showed nothing.
    // Now the picture gets smaller and the same source is tried again, with a line that says so; the web player only
    // comes when the internet is gone for good or the source itself is refused.
    /** "Weak internet, still trying" while it waits, else null. */
    var weakLine by mutableStateOf<String?>(null); private set
    private var weakTries = 0
    /** Biggest picture while the internet is weak (0 = no limit). */
    private var cap = 0
    private fun kbps(): Long = runCatching { androidx.media3.exoplayer.upstream.DefaultBandwidthMeter.getSingletonInstance(ctx).bitrateEstimate / 1000 }.getOrDefault(0L)
    /** The internet is there but too slow: wait for it with a smaller picture, before any other player. */
    private fun waitForWeak(v: XpItem, at: Long, why: String): Boolean {
        if (!online() || weakTries >= 3 || XpressSource.gone(v.id) || XpressSource.limited(v.id)) return false
        weakTries++; cap = if (weakTries == 1) 480 else 360
        weakLine = "Weak internet, still trying"
        ActLog.add("XPRESS", "${v.id} · weak internet ($why · about ${kbps()} kbit/s) · picture up to ${cap}p · try $weakTries of 3 before YouTube's player")
        job?.cancel()
        job = scope.launch { loading = true; error = null; delay(2_500L * weakTries); if (item?.id == v.id) load(v, at, keepPicture = true) }
        return true
    }

    // ── the backup: YouTube's own player ──
    var web by mutableStateOf<XpressWeb?>(null); private set
    private var webJob: Job? = null
    /** The way out of [error] is signing in. */
    var needsSignIn by mutableStateOf(false); private set
    /** Where the video is, whoever plays it. */
    fun nowMs(): Long = web?.posMs ?: player.currentPosition
    private fun longMs(): Long = web?.durMs ?: player.duration.coerceAtLeast(0)
    private fun dropWeb() { webJob?.cancel(); web?.close(); web = null }
    private fun startWeb(v: XpItem, at: Long) {
        dropWeb(); player.stop(); player.clearMediaItems()
        ActLog.add("XPRESS", "${v.id} · direct source got nothing · YouTube's own player instead (${if (MusicAccount.activeCookie() != null) "signed in" else "not signed in"})")
        needsSignIn = false
        loading = true; error = null; ended = false; firstFrame = false; from = "YouTube player"; how = ""; autoWorks = false
        lateinit var w: XpressWeb
        w = XpressWeb(ctx, v.id, at, MusicAccount.activeCookie(), object : XpressWeb.Events {
            override fun playing() {
                if (web !== w) return
                if (!firstFrame) ActLog.add("XPRESS", "${v.id} · YouTube's own player · playing after ${System.currentTimeMillis() - openedAt} ms")
                webJob?.cancel(); firstFrame = true; playing = true; loading = false; ended = false; error = null; weakLine = null
                if (speed != 1f) w.speed(speed)
                if (muted) w.volume(0f)
            }
            override fun paused() { if (web === w) { playing = false; loading = false } }
            // 0.9.81: buffering is not a picture yet (on weak internet the page then showed black): the poster stays.
            override fun buffering() { if (web === w) loading = true }
            override fun ended() { if (web !== w) return; if (loop || repeat) { w.seekTo(0); w.play() } else { playing = false; this@XpressPlayer.ended = true; savePlace(); onEnd() } }
            override fun failed(code: Int) {
                if (web !== w) return
                ActLog.add("XPRESS", "${v.id} · YouTube's own player · error $code")
                dropWeb(); playing = false; loading = false; weakLine = null
                // 150 also means "sign in to confirm you're not a bot" on a limited connection.
                val limited = XpressSource.limited(v.id)
                needsSignIn = limited && !w.signedIn
                error = if (needsSignIn) "YouTube wants to see a signed-in person on this connection. Sign in with Google and it plays." else if (limited) XpressSource.why(v.id) else if (code == 101 || code == 150) "The owner of this video lets it play only on YouTube." else XpressSource.why(v.id)
            }
        })
        web = w
        // It stays if it shows something (an advert, a question); only a page that never came is given up.
        webJob = scope.launch {
            delay(20_000)
            if (web === w && w.durMs <= 0) { ActLog.add("XPRESS", "${v.id} · YouTube's own player didn't answer"); dropWeb(); loading = false; error = XpressSource.why(v.id); return@launch }
            // The page came but no picture yet: the poster and the line stay, up to 25 s more.
            if (web === w && !firstFrame) { if (online()) weakLine = "Weak internet, still trying"; delay(25_000) }
            if (web === w && !firstFrame) { ActLog.add("XPRESS", "${v.id} · YouTube's own player · no picture after 45 s"); dropWeb(); loading = false; weakLine = null; error = if (online()) "The internet is too slow for this video right now." else "No internet connection." }
        }
    }

    init {
        player.addListener(listener)
        scope.launch {
            var n = 0
            while (isActive) {
                delay(250); skipNow(); delay(250)
                if (item == null) continue
                watchWait(); lookForBars()
                skipNow()
                if (besideCall && !onCall()) askSound()   // the call is over
                posMs = nowMs(); bufMs = if (web != null) 0 else player.bufferedPosition
                web?.let { w -> if (w.durMs > 0 && w.durMs != durMs) { durMs = w.durMs; loadSkips() } }
                if (playing && ++n % 20 == 0) savePlace()
            }
        }
    }

    // ── sound during a call ──
    // While someone is on a call many phones (Motorola and other plain Androids) refuse the sound to any app that asks for
    // it, and a player that asks then never starts. During a call Xpress plays beside it without asking.
    private val audio = ctx.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
    private var polite = true
    private var askedAt = 0L
    /** Not asking because of a call (not because Android refused): the usual way returns when the call ends. */
    private var besideCall = false
    private fun onCall() = audio.mode.let { it == android.media.AudioManager.MODE_IN_CALL || it == android.media.AudioManager.MODE_IN_COMMUNICATION }
    private fun askSound() {
        val want = !onCall(); besideCall = !want
        if (want != polite) { polite = want; player.setAudioAttributes(sounds, want); ActLog.add("XPRESS", if (want) "call over · sound shared as usual" else "on a call · playing beside it") }
    }
    // ── a picture that stands still ──
    // After a jump far into a long film YouTube's server sometimes just stops sending, without an error. Then the player
    // would wait for ever: Xpress takes another way to the same video and goes on from the same second.
    private var waitFrom = 0L
    private var waitMoved = 0L
    private var waitBuf = 0L
    private var rescues = 0
    private fun watchWait() {
        val v = item ?: return
        val now = System.currentTimeMillis()
        if (web != null || player.playbackState != Player.STATE_BUFFERING || !player.playWhenReady || job?.isActive == true) { waitFrom = 0L; return }
        val buf = player.bufferedPosition
        if (waitFrom == 0L || buf < waitBuf) { if (waitFrom == 0L) waitFrom = now; waitMoved = now; waitBuf = buf; return }
        if (buf > waitBuf + 200) { waitBuf = buf; waitMoved = now }
        if (now - waitMoved > 7_000 && rescues < 4 && online()) {
            rescues++; waitFrom = 0L
            ActLog.add("XPRESS", "${v.id} · stood still at ${player.currentPosition / 1000} s for 7 s · $from $how · another way")
            failed += if (how == "file" || how == "playlist") "$from $how" else from
            load(v, player.currentPosition, keepPicture = true)
        } else if (now - waitFrom > 12_000 && quality != AUTO && autoWorks) {
            // It does come, only too slowly for this size.
            waitFrom = now
            ActLog.add("XPRESS", "${v.id} · too slow for ${size}p · Auto for this video")
            quality = AUTO; apply()
        }
    }
    private fun online() = runCatching { (ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager).activeNetwork != null }.getOrDefault(true)

    private fun go() { web?.let { it.play(); return }; askSound(); askedAt = System.currentTimeMillis(); player.play() }

    // ── skipping marked parts ──
    var skips by mutableStateOf<List<XpSkip>>(emptyList()); private set
    /** Kinds that are skipped by themselves. */
    var skipKinds by mutableStateOf(store.skips); private set
    /** What was skipped just now, for "Undo". */
    var skipped by mutableStateOf<XpSkip?>(null); private set
    private val kept = HashSet<XpSkip>()
    private var skipJob: Job? = null
    fun chooseSkip(kind: String) { skipKinds = if (kind in skipKinds) skipKinds - kind else skipKinds + kind; store.skips = skipKinds; loadSkips() }
    fun undoSkip() { val s = skipped ?: return; kept += s; skipped = null; seekTo(s.from) }
    private fun loadSkips() {
        val v = item ?: return
        if (skips.isNotEmpty() || skipKinds.isEmpty() || v.kind != XpKind.VIDEO || v.live || durMs <= 0 || skipJob?.isActive == true) return
        skipJob = scope.launch { val l = XpressSkips.of(v.id, durMs); if (item?.id == v.id) skips = l }
    }
    private fun skipNow() {
        if (!playing || skipKinds.isEmpty()) return
        val at = nowMs()
        val s = skips.firstOrNull { it.kind in skipKinds && it !in kept && at >= it.from && at < it.to - 700 } ?: return
        skipped = s; seekTo(if (durMs > 0) s.to.coerceAtMost(durMs - 100) else s.to)
        scope.launch { delay(5_000); if (skipped === s) skipped = null }
    }

    fun open(v: XpItem, repeat: Boolean = false) {
        if (item?.id == v.id && error == null) { loop = repeat; player.repeatMode = if (repeat) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF; if (ended) seekTo(0); go(); return }
        savePlace()
        item = v; loop = repeat; this.repeat = false; failed.clear(); tries = 0; rescues = 0; waitFrom = 0L; weakTries = 0; cap = 0; weakLine = null; quality = store.quality; speed = 1f; lang = ""; held = null
        skipJob?.cancel(); skips = emptyList(); skipped = null; kept.clear()
        subJob?.cancel(); captions = emptyList(); caption = null; cues = emptyList(); board = null; ratio = if (v.kind == XpKind.SHORT) 9f / 16f else 16f / 9f; bars.reset(); looked = 0; reshape()
        MusicPlayer.pauseForVideo(); onOpen(v)
        load(v, if (repeat || quiet) 0L else store.place(v.id), keepPicture = false)
    }

    fun again() { val v = item ?: return; failed.clear(); tries = 0; rescues = 0; weakTries = 0; weakLine = null; load(v, posMs, keepPicture = false) }

    private fun load(v: XpItem, at: Long, keepPicture: Boolean) {
        job?.cancel(); dropWeb()
        // In the background the old video stays loaded (silent) until the next one is found: an empty player would end the service.
        if (!keepPicture) { if (back) player.pause() else { player.stop(); player.clearMediaItems() }; firstFrame = false; sizes = emptyList(); size = 0; langs = emptyList(); posMs = at; durMs = 0; bufMs = 0; openedAt = System.currentTimeMillis() }
        loading = true; error = null; ended = false; needsSignIn = false
        job = scope.launch {
            // 0.9.85 (Learn offline, an extra): a saved video plays from the phone, with or without internet.
            XpOffline.source(ctx, v.id)?.let { src ->
                from = "offline"; how = "saved"
                player.setMediaSource(src, at.coerceAtLeast(0)); player.repeatMode = if (loop || repeat) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
                player.setPlaybackSpeed(speed); player.prepare(); go(); ActLog.add("XPRESS", "${v.id} · from the phone (saved for offline)"); return@launch
            }
            val t0 = System.currentTimeMillis()
            val f = XpressSource.find(v.id, failed.toSet())
            if (item?.id != v.id) return@launch
            // Nothing came back in the whole lookup time and nothing says why: the internet is slow, not the video.
            val slow = YtDirect.playReason[v.id].isNullOrEmpty() && (System.currentTimeMillis() - t0 >= YtDirect.LOOKUP_MS - 1_000 || kbps() in 1..700)
            if (f == null && slow && waitForWeak(v, at, "no answer in ${(System.currentTimeMillis() - t0) / 1000} s")) return@launch
            if (f == null) { if (XpressSource.gone(v.id)) { loading = false; weakLine = null; error = XpressSource.why(v.id) } else startWeb(v, at); return@launch }
            from = f.from; how = f.how; autoWorks = f.adaptive; langs = f.langs.map { (l, n) -> norm(l) to n }
            YtDirect.extrasOf[v.id]?.let { x -> captions = x.captions; if (board == null) board = XpressBoard.of(x.storyboard) }
            // The language stays what it was: the chosen one, else the video's original (never a dub picked by itself).
            if (lang.isEmpty()) lang = norm(f.lang)
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                .setForceHighestSupportedBitrate(quality != AUTO)
                .setPreferredAudioLanguage(lang.ifEmpty { null }).build()
            // What the phone's media card shows.
            runCatching {
                f.source.updateMediaItem(f.source.mediaItem.buildUpon().setMediaId(v.id).setMediaMetadata(androidx.media3.common.MediaMetadata.Builder().setTitle(v.title).setArtist(v.channel).setDisplayTitle(v.title)
                    .setArtworkUri(android.net.Uri.parse(v.thumb.ifEmpty { "https://i.ytimg.com/vi/${v.id}/hqdefault.jpg" })).build()).build())
            }
            player.setMediaSource(f.source, at.coerceAtLeast(0))
            player.repeatMode = if (loop || repeat) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            player.setPlaybackSpeed(speed)
            player.prepare(); go()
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
            val ok = g.value.filter { cap == 0 || it.size <= cap }.ifEmpty { listOf(g.value.minBy { it.size }) }
            TrackSelectionOverride(g.key.first.mediaTrackGroup, ok.map { it.i })
        } else {
            val top = if (quality == MAX) screenMax else quality
            val want = sizes.firstOrNull { it <= (if (cap > 0) min(cap, top) else top) } ?: sizes.last()
            val p = pics.filter { it.size == want }.sortedWith(compareBy<Pic> { it.kind }.thenByDescending { it.fps }.thenByDescending { it.rate }).first()
            TrackSelectionOverride(p.group.mediaTrackGroup, listOf(p.i))
        }
        val now = player.trackSelectionParameters
        if (now.overrides[o.mediaTrackGroup] == o && now.forceHighestSupportedBitrate == (quality != AUTO)) return
        player.trackSelectionParameters = now.buildUpon().setOverrideForType(o).setForceHighestSupportedBitrate(quality != AUTO).build()
    }

    /** The quality videos open in from now on; the one playing follows too. */
    var opensIn by mutableIntStateOf(store.quality); private set
    fun chooseDefault(q: Int) { opensIn = q; store.quality = q; if (item != null) chooseQuality(q) }
    fun chooseQuality(q: Int) { quality = q; ActLog.add("XPRESS", "${item?.id} · quality ${when (q) { AUTO -> "Auto"; MAX -> "highest"; else -> "${q}p" }}"); apply() }
    private fun rate(s: Float) { web?.speed(s) ?: player.setPlaybackSpeed(s) }
    fun chooseSpeed(s: Float) { speed = s; rate(s) }
    /** Hold the picture for 2x; null = let go, the chosen speed comes back. */
    fun hold(s: Float?) { held = s; rate(s ?: speed) }
    private var heldAt = 0L
    /** The number follows the finger at once, the video at most every 120 ms (faster made it stutter). */
    fun holdTo(s: Float) { held = s; val t = System.currentTimeMillis(); if (t - heldAt > 120) { heldAt = t; rate(s) } }
    fun chooseCaption(c: YtDirect.Caption?) {
        subJob?.cancel(); caption = c; cues = emptyList()
        if (c != null) subJob = scope.launch {
            val l = XpressSubs.load(c.url)
            if (caption != c) return@launch
            if (l == null) { caption = null; Snack.show("These subtitles didn't load") } else cues = l
        }
    }
    fun chooseSound(boost: Boolean = this.boost, night: Boolean = this.night) { this.boost = boost; this.night = night; sound() }
    private fun sound() { if (boost || night || fxOn) { fxOn = boost || night; SoundFx.apply(player.audioSessionId, boost, night) } }
    private var fxOn = false
    fun chooseRepeat(on: Boolean) { repeat = on; player.repeatMode = if (on || loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF }
    private fun vol(v: Float) { loud = v; val x = if (muted) 0f else v; player.volume = x; web?.volume(x) }
    fun chooseSleep(min: Int) {
        sleep = min; sleepJob?.cancel(); vol(1f)
        if (min == 0) return
        val at = android.os.SystemClock.elapsedRealtime() + min * 60_000L
        val id = item?.id
        sleepJob = scope.launch {
            while (isActive) {
                val left = if (min < 0) { if (item?.id != id) break; if (durMs > 0) ((durMs - nowMs()) / speed).toLong() else Long.MAX_VALUE } else at - android.os.SystemClock.elapsedRealtime()
                if (left <= 30_000) vol((left / 30_000f).coerceIn(0f, 1f))
                if (left <= 400) { pause(); Snack.show("Sleep timer: paused. Sleep well!"); break }
                delay(if (left > 40_000) 5_000 else 250)
            }
            vol(1f); sleep = 0
        }
    }
    /** What is really playing, for Info. */
    fun facts(): List<Pair<String, String>> = buildList {
        if (web != null) { add("Player" to "YouTube's own (backup)"); add("Quality" to "chosen by YouTube"); return@buildList }
        val v = player.videoFormat; val a = player.audioFormat
        if (v != null && v.width > 0) add("Picture" to "${v.width} × ${v.height}" + if (v.frameRate > 0) " · ${v.frameRate.roundToInt()} fps" else "")
        if (size > 0) add("Quality" to "${size}p" + if (quality == AUTO) " (Auto)" else "")
        v?.codecs?.let { add("Video" to (if (it.startsWith("avc")) "H.264" else if (it.startsWith("vp9") || it.startsWith("vp09")) "VP9" else it)) }
        if (v != null && v.bitrate > 0) add("Data" to "%.1f Mbps".format(v.bitrate / 1_000_000f))
        a?.let { add("Sound" to listOf(if (it.sampleRate > 0) "${it.sampleRate / 1000} kHz" else "", if (it.channelCount == 2) "Stereo" else if (it.channelCount > 2) "Surround" else "").filter { s -> s.isNotEmpty() }.joinToString(" · ")) }
        add("Loaded ahead" to "${((bufMs - posMs) / 1000).coerceAtLeast(0)} s")
    }
    fun chooseLang(l: String) { lang = l; player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setPreferredAudioLanguage(l).build() }

    // ───────────── controls ─────────────

    fun toggle() {
        if (web != null) { if (playing) web?.pause() else { if (ended) web?.seekTo(0); ended = false; web?.play() }; return }
        if (ended) { player.seekTo(0); go() }
        // Held back by another app's sound (a call that just started): the tap means "play".
        else if (player.playWhenReady && player.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE) { polite = false; player.setAudioAttributes(sounds, false); player.play() }
        else if (player.playWhenReady) player.pause() else go()
    }
    fun seekTo(ms: Long) { posMs = ms; if (web == null) { waitFrom = 0L; ActLog.add("XPRESS", "${item?.id} · jump to ${ms / 1000} s") }; web?.seekTo(ms) ?: player.seekTo(ms) }
    fun jump(ms: Long) = seekTo((nowMs() + ms).coerceIn(0, if (durMs > 0) durMs else Long.MAX_VALUE))
    fun pause() { savePlace(); web?.pause(); player.pause() }
    fun attach(v: TextureView) { view = v; player.setVideoTextureView(v) }
    fun detach(v: TextureView) { if (view === v) view = null; player.clearVideoTextureView(v) }
    fun close() { onClose(); savePlace(); job?.cancel(); dropWeb(); playing = false; item = null; held = null; player.stop(); player.clearMediaItems(); firstFrame = false; error = null; loading = false; weakLine = null }
    fun release() { savePlace(); dropWeb(); job?.cancel(); sleepJob?.cancel(); subJob?.cancel(); if (fxOn) SoundFx.release(); player.removeListener(listener); player.release() }

    private fun savePlace() {
        val v = item ?: return
        if (quiet || !firstFrame && !back) return
        store.seen(v, if (v.kind == XpKind.SHORT) 0 else nowMs(), longMs())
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
