package com.example.streamnest

import androidx.compose.foundation.gestures.detectDragGestures
import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Typeface
import android.media.AudioManager
import android.net.Uri
import android.util.TypedValue
import android.view.View
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.ui.composed
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack

import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Slideshow
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.rounded.Pause as RoundedPause
import androidx.compose.material.icons.rounded.PlayArrow as RoundedPlay
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.animation.core.animateDp
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import coil.compose.AsyncImage
import kotlinx.coroutines.async
import kotlinx.coroutines.Job
import android.os.SystemClock
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Inter: the clean geometric sans used by the player (bundled, SIL Open Font License). */
val InterFont = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold),
)

private fun subMime(url: String) = when {
    url.contains(".vtt", true) -> MimeTypes.TEXT_VTT
    url.contains(".ass", true) || url.contains(".ssa", true) -> MimeTypes.TEXT_SSA
    else -> MimeTypes.APPLICATION_SUBRIP
}

/** Opens a stream in another installed player (VLC, MX Player…) through Android's app chooser. */
fun openExternal(ctx: android.content.Context, url: String, title: String) {
    try {
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(url), "video/*").putExtra("title", title)
        ctx.startActivity(Intent.createChooser(i, "Open with"))
    } catch (e: Exception) {
        Snack.show("No other video player found")
    }
}

const val PlayerUserAgent = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"

/** Builds the video player: fast-start buffering, the app's HTTP client (DNS setting), FFmpeg audio, remembered languages. */
@OptIn(UnstableApi::class)
/** A key press from a real remote, keyboard or game pad (not a virtual / injected one). */
/** Sound goes to wired / USB earphones, a Bluetooth headset or speaker, or a hearing aid (not the phone's speaker). */
fun externalAudio(am: AudioManager): Boolean = runCatching {
    val ext = setOfNotNull(
        android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET, android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
        android.media.AudioDeviceInfo.TYPE_USB_HEADSET, android.media.AudioDeviceInfo.TYPE_USB_DEVICE,
        if (android.os.Build.VERSION.SDK_INT >= 28) android.media.AudioDeviceInfo.TYPE_HEARING_AID else null,
        if (android.os.Build.VERSION.SDK_INT >= 31) android.media.AudioDeviceInfo.TYPE_BLE_HEADSET else null,
        if (android.os.Build.VERSION.SDK_INT >= 31) android.media.AudioDeviceInfo.TYPE_BLE_SPEAKER else null,
    )
    am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in ext }
}.getOrDefault(false)

/** "hi" → "hindi" (the names the links use). */
fun langName(code: String): String? = runCatching { java.util.Locale(code).getDisplayLanguage(java.util.Locale.ENGLISH).lowercase() }.getOrNull()?.takeIf { it.isNotBlank() && it != code }

private fun realKeys(e: androidx.compose.ui.input.key.KeyEvent): Boolean {
    val n = e.nativeKeyEvent
    if (n.deviceId == android.view.KeyCharacterMap.VIRTUAL_KEYBOARD || n.deviceId < 0) return false
    if (n.flags and android.view.KeyEvent.FLAG_FROM_SYSTEM == 0) return false
    val dev = n.device ?: return false
    if (dev.isVirtual) return false
    val src = n.source
    return (src and android.view.InputDevice.SOURCE_DPAD) == android.view.InputDevice.SOURCE_DPAD ||
        (src and android.view.InputDevice.SOURCE_GAMEPAD) == android.view.InputDevice.SOURCE_GAMEPAD ||
        ((src and android.view.InputDevice.SOURCE_KEYBOARD) == android.view.InputDevice.SOURCE_KEYBOARD && (android.os.Build.VERSION.SDK_INT < 29 || dev.isExternal))
}

/**
 * The video's own HTTP client: like the app's (DNS setting), but a request that stops sending for 6 s is dropped and
 * fetched again on a fresh connection (with the app's 20 s, one stuck MovieBox DASH piece froze the picture for 20–27 s).
 */
object PlayerHttp {
    @Volatile private var base: okhttp3.OkHttpClient? = null
    @Volatile private var c: okhttp3.OkHttpClient? = null
    fun client(): okhttp3.OkHttpClient {
        val b = Api.http
        c?.let { if (base === b) return it }
        return b.newBuilder().readTimeout(6, java.util.concurrent.TimeUnit.SECONDS).connectTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            // The app's own relay (127.0.0.1) first fetches from the far server itself: it keeps the longer wait.
            .addInterceptor { ch -> val h = ch.request().url.host
                if (h == "127.0.0.1" || h == "localhost") ch.withReadTimeout(20, java.util.concurrent.TimeUnit.SECONDS).proceed(ch.request()) else ch.proceed(ch.request()) }
            .build().also { c = it; base = b }
    }
}

fun buildPlayer(ctx: android.content.Context, vm: AppViewModel, fast: Boolean, cache: Boolean = !BuildConfig.IS_TV, meter: Boolean = !BuildConfig.IS_TV, hold: HeaderHold? = null, hidden: Boolean = false, softVideo: Boolean = false, lowStart: Boolean = false): ExoPlayer {
    // Smooth like Nuvio: start after ~1.5 s of video, then keep up to a minute ready (capped at ~200 MB so
    // big 4K files can't run the device out of memory), plus 20 s behind you so short rewinds don't reload.
    // TV sticks (Fire TV: 1 GB RAM) get a smaller budget: 64 MB, up to 40 s ahead and 10 s behind.
    val tv = BuildConfig.IS_TV
    // Memory budget by the phone's RAM (like Nuvio): small phones keep less video in memory, big ones more.
    val ramGb = runCatching {
        val mi = android.app.ActivityManager.MemoryInfo()
        (ctx.getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager).getMemoryInfo(mi)
        mi.totalMem / (1024.0 * 1024 * 1024)
    }.getOrDefault(4.0)
    // TV 0.7: a little more ahead (30–60 s, 96 MB on 2 GB sticks) — the log showed short stalls every ~30 s with only a
    // few seconds buffered.
    val byRam = when { tv -> if (ramGb >= 1.6) 96 else 72; ramGb < 3.2 -> 96; ramGb < 4.8 -> 160; ramGb < 6.8 -> 220; else -> 300 }
    // 0.9.76 (Xstream 0.8.7/0.8.12): the video buffer lives in the app's own memory (~384 MB on big phones), not the
    // phone's RAM. Phones: the playing player gets 22 % of it, a hidden one (swap / prepared title) 10 %. TV unchanged.
    val heapMb = (Runtime.getRuntime().maxMemory() / (1024 * 1024)).toInt()
    val others = PlayerCount.alive()
    // 0.9.5 (bigScreen): the top device tier (laptop / PC emulator / big tablet, DeviceTier) keeps more video ready:
    // up to 400 MB (32 % of the app's memory) and 2 minutes ahead. Off: exactly as before.
    val topTier = !tv && Feature.bigScreen && DeviceTier.top(ctx)
    // 0.9.7 (dataDiet): phones keep at most ~40 s / 60 MB ahead, whatever DeviceTier says (big-screen / TV keep theirs).
    val diet = Feature.dataDiet && DataDiet.phone()
    val budgetMb0 = if (tv) byRam else if (topTier) minOf(400, (heapMb * (if (others > 0) 0.14 else 0.32)).toInt()).coerceAtLeast(64)
        else minOf(byRam, (heapMb * (if (others > 0) 0.10 else 0.22)).toInt()).coerceAtLeast(32)
    val budgetMb = if (diet) minOf(budgetMb0, DataDiet.PHONE_MB) else budgetMb0
    if (diet && !hidden) ActLog.add("PLAY", "data · buffer target ${DataDiet.PHONE_MIN_MS / 1000}–${DataDiet.PHONE_MAX_MS / 1000} s ahead · ≤ $budgetMb MB (tier ${DeviceTier.get(ctx)})")
    // 0.9.77: a hidden player (the title page's ready paused one, the next episode's) loads only enough to start:
    // ~5 s / 6 MB while it waits (0.9.78; was 15 s / 16 MB). Its full budget opens up the moment it is handed to the player ([HiddenCap.lift]).
    // The 0.9.76 crashes: each title page's paused player kept loading up to 84 MB while the user browsed on.
    val capped = hidden && !tv
    if (!tv) ActLog.add("PLAY", "player made · buffer $budgetMb MB" + (if (topTier) " (top tier)" else "") + (if (capped) " (held to ${HiddenCap.CAP_MB} MB until Play)" else "") +
        " · memory ${PlayerCount.usedMb()} / $heapMb MB · $others other player(s)")
    val hold0 = if (capped) java.util.concurrent.atomic.AtomicBoolean(true) else null
    val load = object : DefaultLoadControl(
        androidx.media3.exoplayer.upstream.DefaultAllocator(true, androidx.media3.common.C.DEFAULT_BUFFER_SEGMENT_SIZE),
        // 0.9.7 (dataDiet): low-water 20 s / high-water 40 s on phones (loads in bursts between the two marks).
        if (tv) 30_000 else if (diet) DataDiet.PHONE_MIN_MS else 25_000,
        if (tv) 60_000 else if (diet) DataDiet.PHONE_MAX_MS else if (BuildConfig.HAS_LIVE || topTier) 120_000 else 60_000,
        if (fast) 1_500 else 2_500, if (fast) 3_000 else 5_000,
        budgetMb * 1024 * 1024, false, if (tv) 10_000 else 20_000, true) {
        // 0.9.52 (phone): a hidden player is ready with half a second loaded (it waited for 1.5 s); it goes on loading.
        override fun shouldStartPlayback(parameters: androidx.media3.exoplayer.LoadControl.Parameters): Boolean =
            (hold0?.get() == true && !tv && parameters.bufferedDurationUs >= 500_000L) || super.shouldStartPlayback(parameters)
        override fun shouldContinueLoading(parameters: androidx.media3.exoplayer.LoadControl.Parameters): Boolean {
            // 0.9.78: ~5 s / 6 MB. The byte cap waits until enough is loaded to start (3 s), so a big 4K file still
            // shows "ready" — never past the old 16 MB ceiling.
            if (hold0?.get() == true) {
                val b = allocator.totalBytesAllocated.toLong(); val d = parameters.bufferedDurationUs
                if (d >= HiddenCap.CAP_US || b >= HiddenCap.HARD_MB * 1048576L || (b >= HiddenCap.CAP_MB * 1048576L && d >= HiddenCap.START_US)) return false
            }
            return super.shouldContinueLoading(parameters)
        }
    }
    // Streams go through the app's HTTP client (DNS setting) with the addon's request headers.
    val http = OkHttpDataSource.Factory(PlayerHttp.client()).setUserAgent(PlayerUserAgent)
        // 0.9.7 (dataDiet): network bytes counted for the per-play data line (a held / hidden player counts as background).
        .also { if (Feature.dataDiet && !tv) it.setTransferListener(DataDiet.transfer { hidden && hold0?.get() != false }) }
    // Phones: read the saved video first (instant play), then the network. (Source Test measures without it.)
    val dataSource = DefaultDataSource.Factory(ctx, withStreamHeaders(http, hold)).let { if (cache) StreamCache.factory(ctx, it) else it }
    // The phone's own hardware decoders first (smoothest); FFmpeg only for audio the phone can't decode
    // (Dolby Digital / DD+ / DTS / TrueHD). Asynchronous decoder feeding = steadier frame pacing.
    // Dolby Vision on phones without a Dolby Vision decoder (like Nuvio): play the picture layer underneath with the
    // normal HEVC decoder (DV profiles 7 and 8 carry an HDR10 picture; profile 9 an H.264 one).
    val dvFallback = androidx.media3.exoplayer.mediacodec.MediaCodecSelector { mime, secure, tunneling ->
        val list = androidx.media3.exoplayer.mediacodec.MediaCodecUtil.getDecoderInfos(mime, secure, tunneling)
        if (mime == androidx.media3.common.MimeTypes.VIDEO_DOLBY_VISION && list.isEmpty())
            androidx.media3.exoplayer.mediacodec.MediaCodecUtil.getDecoderInfos(androidx.media3.common.MimeTypes.VIDEO_H265, secure, tunneling)
        else list
    }
    // Phones: the sound also passes a meter (subtitle auto sync), unchanged.
    // NextLib renderers (FFmpeg audio + video decoders as a fallback after the phone's own).
    val renderers = if (!meter) FfRenderers(ctx) else object : FfRenderers(ctx) {
        override fun buildAudioSink(context: android.content.Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): androidx.media3.exoplayer.audio.AudioSink? =
            androidx.media3.exoplayer.audio.DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(enableFloatOutput)
                .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                .setAudioProcessors(arrayOf(SpeechMeter()))
                .build()
    }
        .setMediaCodecSelector(dvFallback)
        // 0.9.6: ON = the phone's decoders first, FFmpeg only for what the phone lacks (audio and video); PREFER = FFmpeg
        // first, only for the "ExoPlayer + FFmpeg video" retry of the slim build (Feature.noVlc).
        .setExtensionRendererMode(if (Feature.noVlc && softVideo) DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER else DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
        .setEnableDecoderFallback(true)
        // Asynchronous decoder feeding is left off on phones where it made the video decoder refuse files (vivo / iQOO,
        // and any phone after its decoder once failed): the normal feeding plays everything there.
        .apply { if (!DecoderSafe.on(vm)) forceEnableMediaCodecAsynchronousQueueing() }
    // Adaptive streams step up after 3 s of good speed (default 10 s): a lower first quality is replaced quickly.
    val selector = androidx.media3.exoplayer.trackselection.DefaultTrackSelector(ctx,
        // TV 0.8.4: a streaming playlist climbs to its best quality as soon as 1.5 s are loaded (adding better pieces after
        // what is loaded — nothing thrown away, no pause); the phone keeps its 3 s.
        androidx.media3.exoplayer.trackselection.AdaptiveTrackSelection.Factory(if (tv) 1_500 else if (lowStart) 700 else 3_000, 25_000, 6_000, if (tv) 0.75f else 0.7f))
    return ExoPlayer.Builder(ctx, renderers)
        // 0.9.85 (owner): a quick playlist begins with its smallest picture and climbs as soon as the speed is known.
        .apply { if (lowStart) setBandwidthMeter(androidx.media3.exoplayer.upstream.DefaultBandwidthMeter.Builder(ctx).setInitialBitrateEstimate(300_000L).build()) }
        .setLoadControl(load).setTrackSelector(selector).setMediaSourceFactory(DefaultMediaSourceFactory(dataSource).setLoadErrorHandlingPolicy(RefusedFast()))
        // Seeking may land up to 0.3 s off the exact spot: much faster jumps on big files (as CloudStream does).
        .setSeekParameters(androidx.media3.exoplayer.SeekParameters(300_000L, 0L))
        .build().also { PlayerCount.add(it); if (hold0 != null) HiddenCap.track(it, hold0); if (Feature.noVlc) logDecoders(it) }.apply {
        val aLang = vm.playerPref("audio")
        val sLang = vm.playerPref("subs")
        trackSelectionParameters = trackSelectionParameters.buildUpon().apply {
            // Inside multi-audio files: your remembered language, else your Quick Start order (Hindi → English…).
            val codes = mapOf("hindi" to "hi", "english" to "en", "tamil" to "ta", "telugu" to "te", "malayalam" to "ml", "kannada" to "kn",
                "bengali" to "bn", "marathi" to "mr", "punjabi" to "pa", "japanese" to "ja", "korean" to "ko", "spanish" to "es", "french" to "fr",
                "german" to "de", "chinese" to "zh", "russian" to "ru", "italian" to "it", "portuguese" to "pt", "arabic" to "ar", "turkish" to "tr")
            // This title's own choice first (the language you last used for it), then your preferred order. The last
            // language of ANOTHER title no longer leaks in (The Flash played in Hindi after a Hindi film).
            val titleCode = LangPick.current?.lowercase()?.let { codes[it] ?: it.takeIf { c -> c.length == 2 } }
            val own = vm.titlePref("audio")
            val prefs = (listOfNotNull(titleCode, own) + vm.qsLangs().mapNotNull { codes[it] }).filter { it.isNotEmpty() && it != "off" }.distinct()
            if (prefs.isNotEmpty()) setPreferredAudioLanguages(*prefs.toTypedArray())
            // 0.9.76: subtitle files kept for the player = your languages only (sources send up to 171).
            SubCap.langs = (listOf(sLang).filter { it.isNotEmpty() && it != "off" } + prefs + "en").toSet()
            // TV (Fire TV sticks): never above Full HD.
            if (tv && !TvWeak.k4) setMaxVideoSize(1920, 1088)
            when {
                sLang == "off" -> setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                sLang.isNotEmpty() -> setPreferredTextLanguage(sLang)
            }
            // 0.9.52 (phone): no subtitle is loaded while a hidden player gets ready (a slow subtitle server could hold up the whole video).
            if (hidden && !tv) setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        }.build()
    }
}

/** 0.9.6 (noVlc): which decoder really runs (phone or FFmpeg), in the activity log — VLC is no longer behind it. */
private fun logDecoders(p: ExoPlayer) = p.addAnalyticsListener(object : androidx.media3.exoplayer.analytics.AnalyticsListener {
    override fun onAudioDecoderInitialized(eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
        ActLog.add("PLAY", "audio decoder · $decoderName" + (if (decoderName.contains("ffmpeg", true)) " (FFmpeg)" else ""))
    }
    override fun onVideoDecoderInitialized(eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
        ActLog.add("PLAY", "video decoder · $decoderName" + (if (decoderName.contains("ffmpeg", true)) " (FFmpeg)" else ""))
    }
})

/** 0.9.6: whether FFmpeg (nextlib, phone) can decode [mime]. Reflection on purpose: a missing class or method is simply
 *  "no", never a crash (the TV build has no nextlib). */
object FfmpegSupport {
    private val cls: Class<*>? = listOf("io.github.anilbeesetti.nextlib.media3ext.ffdecoder.FfmpegLibrary", "androidx.media3.decoder.ffmpeg.FfmpegLibrary")
        .firstNotNullOfOrNull { runCatching { Class.forName(it) }.getOrNull() }
    private fun call(name: String, vararg a: Any): Any? = runCatching {
        val c = cls ?: return null
        val m = c.declaredMethods.first { it.name == name && it.parameterTypes.size == a.size }
        m.isAccessible = true
        m.invoke(if (java.lang.reflect.Modifier.isStatic(m.modifiers)) null else runCatching { c.getField("INSTANCE").get(null) }.getOrNull(), *a)
    }.getOrNull()
    fun supports(mime: String?): Boolean = mime != null && call("isAvailable") == true && call("supportsFormat", mime) == true
}

/** 0.9.76 (Xstream 0.8.17): sources send 36–171 subtitle files and the player loaded them all (out-of-memory crashes).
 *  Only your languages are kept: 2 per language, 6 at most; none in your languages → the first 3. Phones only. */
object SubCap {
    @Volatile var langs: Set<String> = setOf("en")
    @Volatile var lastKept = 0
    @Volatile var lastDropped = 0
    private val names = mapOf("en" to "english eng", "hi" to "hindi hin", "ta" to "tamil tam", "te" to "telugu tel", "ml" to "malayalam mal",
        "kn" to "kannada kan", "bn" to "bengali ben", "mr" to "marathi mar", "pa" to "punjabi pan", "ja" to "japanese jpn", "ko" to "korean kor",
        "es" to "spanish spa", "fr" to "french fre fra", "de" to "german ger deu", "zh" to "chinese chi zho", "ru" to "russian rus",
        "it" to "italian ita", "pt" to "portuguese por", "ar" to "arabic ara", "tr" to "turkish tur")
    private fun key(l: String): String? {
        val x = l.lowercase().trim().substringBefore('-').substringBefore('_').substringBefore(' ')
        if (x.length == 2 && x in names) return x
        return names.entries.firstOrNull { (_, v) -> v.split(' ').any { w -> x == w || x.startsWith(w) } }?.key
    }
    fun pick(subs: List<Subtitle>): List<Subtitle> {
        val ok = subs.filter { it.url.isNotBlank() }
        if (BuildConfig.IS_TV || ok.size <= 6) { lastKept = ok.size; lastDropped = 0; return ok }
        val want = langs.mapNotNull { key(it) }.toSet()
        val per = HashMap<String, Int>()
        val out = ok.filter { s -> val k = key(s.lang) ?: return@filter false; if (k !in want) return@filter false
            val c = per[k] ?: 0; if (c >= 2) false else { per[k] = c + 1; true } }.take(6).ifEmpty { ok.take(3) }
        lastKept = out.size; lastDropped = ok.size - out.size
        return out
    }
}

/** 0.9.77: hidden players load only a little until they are handed to the player (then their full budget).
 *  0.9.78: ~5 s / 6 MB (was 15 s / 16 MB); 16 MB stays the ceiling for files that need more bytes to start. */
object HiddenCap {
    const val CAP_MB = 6
    const val HARD_MB = 16
    const val CAP_US = 5_000_000L
    const val START_US = 3_000_000L
    private val map = java.util.Collections.synchronizedMap(java.util.WeakHashMap<ExoPlayer, java.util.concurrent.atomic.AtomicBoolean>())
    fun track(p: ExoPlayer, f: java.util.concurrent.atomic.AtomicBoolean) { map[p] = f }
    /** The player is now the one playing: let it load its normal amount. */
    fun lift(p: ExoPlayer?) { p ?: return; map.remove(p)?.set(false) }
}

/** 0.9.76 (Xstream 0.8.12): players that are alive — a hidden player gets a smaller buffer, and no hidden one is made
 *  when the app's memory is above 70 %. */
object PlayerCount {
    private val set = java.util.Collections.newSetFromMap(java.util.WeakHashMap<ExoPlayer, Boolean>())
    fun add(p: ExoPlayer) { synchronized(set) { set += p } }
    fun alive(): Int = synchronized(set) { set.count { runCatching { it.playbackState != androidx.media3.common.Player.STATE_IDLE }.getOrDefault(false) } }
    fun usedMb(): Long { val rt = Runtime.getRuntime(); return (rt.totalMemory() - rt.freeMemory()) / 1048576 }
    fun heapFrac(): Double { val rt = Runtime.getRuntime(); return (rt.totalMemory() - rt.freeMemory()).toDouble() / rt.maxMemory() }
    fun room(): Boolean = alive() <= 1 && heapFrac() < 0.70
}

fun subtitleConfigs(subs: List<Subtitle>) = SubCap.pick(subs).map {
    MediaItem.SubtitleConfiguration.Builder(Uri.parse(it.url)).setId("side:" + it.url.hashCode()).setMimeType(subMime(it.url)).setLanguage(it.lang).setLabel(it.lang).build()
}

/** A subtitle sent along with the link or by a subtitle addon (not one inside the video file). */
fun androidx.media3.common.Format.isSidecar(): Boolean = id?.contains("side:") == true

/** A video prepared in the background on the title page, handed to the player when you press Play. */
class Preloaded(val key: String, val url: String, val subs: List<Subtitle>, val source: String?, val addon: String?, val quick: List<StreamItem>, val player: ExoPlayer)

object Preloader {
    private var cur: Preloaded? = null
    fun set(p: Preloaded) { cur?.let { if (it !== p) runCatching { it.player.release() } }; cur = p }
    fun has(key: String) = cur?.key == key
    fun take(key: String): Preloaded? = cur?.takeIf { it.key == key }?.also { cur = null }
    fun release(key: String? = null) { cur?.let { if (key == null || it.key == key) { runCatching { it.player.release() }; cur = null } } }
}

/** One way of playing a link. */
data class Way(val vlc: Boolean, val hw: Boolean, val relay: Boolean) {
    // 0.9.6: an ExoPlayer way with hw = false (only made with Feature.noVlc) = FFmpeg software video first.
    fun label() = if (!vlc) "ExoPlayer" + (if (!hw) " + FFmpeg video" else "") else "VLC " + (if (hw) "HW" else "SW") + (if (relay) " + relay" else "")
}

/**
 * The order in which a link is tried. Links that need more headers than VLC can send go through the relay straight away.
 * Big files ([big]) stay on hardware decoding: software decoding is only the very last resort for them.
 */
fun waysFor(url: String, engine: String, big: Boolean = false, manifest: Boolean = false, plugin: Boolean = false): List<Way> {
    val h = StreamHeaders.forUrl(url)
    // The app's own relay for token playlists (127.0.0.1): ExoPlayer only — VLC through it just times out (Friends: 40 s).
    if (url.startsWith("http://127.0.0.1") || url.startsWith("http://localhost")) return listOf(Way(false, true, false))
    // A plugin's playlist (Netflix / Prime Video / Hotstar / MovieBox): ExoPlayer only — when it times out the link has
    // expired, and the next link is tried at once (VLC can't revive it, and closing it froze the app).
    if (manifest && plugin) return listOf(Way(false, true, false))
    // 0.9.6 (noVlc): ExoPlayer with the phone's decoders → ExoPlayer with FFmpeg video first → the next link. No relay
    // needed: ExoPlayer sends every header on every request.
    if (Feature.noVlc) return listOf(Way(false, true, false), Way(false, false, false))
    // DASH / HLS: ExoPlayer first whatever the engine setting (it plays manifests best), and never through the relay
    // (a manifest's relative segment links can't be followed through it).
    if (manifest) return listOf(Way(false, true, false), Way(true, true, false), Way(true, false, false))
    val needsRelay = h.keys.any { !it.equals("User-Agent", true) && !it.equals("Referer", true) }
    val vlcWays = when {
        needsRelay -> listOf(Way(true, true, true), Way(true, false, true))
        h.isNotEmpty() -> listOf(Way(true, true, false), Way(true, false, false), Way(true, true, true))
        else -> listOf(Way(true, true, false), Way(true, false, false))
    }
    val exo = Way(false, true, false)
    val all = if (engine == "exo") listOf(exo) + vlcWays else vlcWays + exo
    if (!big) return all
    val software = all.filter { it.vlc && !it.hw }
    return all.filter { !(it.vlc && !it.hw) } + software
}

/** VLC network cache for a stream: small files start fast (1 s), big / heavy files get more room so they don't stutter. */
fun cachingFor(s: StreamItem?): Int {
    if (s == null) return 1000
    val size = s.stream.behaviorHints?.videoSize ?: 0L
    val t = s.tags()
    val hevc = "hevc" in t
    val gb = 1024L * 1024L * 1024L
    return when {
        size > 6L * gb || "4k" in t || "remux" in t || "10bit" in t || (hevc && s.resolution() > 1080) -> 4000
        size > 5L * gb / 2L || hevc -> 2500
        else -> 1000
    }
}

/**
 * The next episode's link, found while the current one is still playing (last quarter), so it starts at once.
 * Consumed by the next episode's "Finding stream source" step (also in Quick Start mode).
 */
object NextUp {
    var key: String? = null
    var url: String? = null
    var source: String? = null
    var addon: String? = null
    var subs: List<Subtitle> = emptyList()
    var at: Long = 0
    /** TV 0.9.11: the next episode's addon subtitles, fetched ahead too (the handoff no longer waits for them). */
    @Volatile var extra: Pair<String, List<Subtitle>>? = null

    fun set(k: String, u: String, src: String?, add: String?, s: List<Subtitle>) {
        key = k; url = u; source = src; addon = add; subs = s; at = System.currentTimeMillis()
    }
    fun fresh(k: String): Boolean = key == k && url != null && System.currentTimeMillis() - at < STREAM_CACHE_MS
    fun clear(k: String? = null) {
        if (k != null && key != k) return
        key = null; url = null; source = null; addon = null; subs = emptyList(); at = 0
    }
}

/** Opens the first megabyte of a link in the background, so the server (and DNS / TLS) is warm when it plays. */
fun warmUpLink(url: String) {
    if (!url.startsWith("http")) return
    runCatching {
        val b = okhttp3.Request.Builder().url(url).header("Range", "bytes=0-1048575").header("User-Agent", PlayerUserAgent)
        StreamHeaders.forUrl(url).forEach { (k, v) -> runCatching { b.header(k, v) } }
        Api.http.newCall(b.build()).execute().use { r ->
            r.body?.byteStream()?.use { input ->
                val buf = ByteArray(64 * 1024)
                var total = 0
                while (total < 1_048_576) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                }
            }
        }
    }
}

private val TRACK_LANGS = listOf("hindi", "english", "tamil", "telugu", "malayalam", "kannada", "bengali", "marathi", "punjabi", "gujarati",
    "japanese", "korean", "spanish", "french", "german", "chinese", "russian", "italian", "portuguese", "arabic", "turkish", "urdu")
/** The language an audio track's label names ("Hindi DD 5.1", "ENG - AAC"), else null. */
fun trackLabelLang(f: androidx.media3.common.Format): String? {
    val l = f.label?.lowercase() ?: return null
    TRACK_LANGS.firstOrNull { it in l }?.let { return it }
    return when { Regex("(^|[^a-z])hin([^a-z]|$)").containsMatchIn(l) -> "hindi"; Regex("(^|[^a-z])eng([^a-z]|$)").containsMatchIn(l) -> "english"
        Regex("(^|[^a-z])tam([^a-z]|$)").containsMatchIn(l) -> "tamil"; Regex("(^|[^a-z])tel([^a-z]|$)").containsMatchIn(l) -> "telugu"; else -> null }
}
fun langCodeOf(name: String): String? = mapOf("hindi" to "hi", "english" to "en", "tamil" to "ta", "telugu" to "te", "malayalam" to "ml", "kannada" to "kn",
    "bengali" to "bn", "marathi" to "mr", "punjabi" to "pa", "gujarati" to "gu", "japanese" to "ja", "korean" to "ko", "spanish" to "es", "french" to "fr",
    "german" to "de", "chinese" to "zh", "russian" to "ru", "italian" to "it", "portuguese" to "pt", "arabic" to "ar", "turkish" to "tr", "urdu" to "ur")[name.lowercase()]
/** An audio track's language: its label first, then its tag. */
fun trackLang(f: androidx.media3.common.Format): String? =
    trackLabelLang(f) ?: f.language?.takeIf { it.isNotBlank() && it != "und" }?.let { langName(it) ?: it.lowercase() }

/** 0.9.9: an audio track's language as a short code ("hi", "en", "te") for the Watch together room. */
@OptIn(UnstableApi::class)
fun roomLangCode(f: androidx.media3.common.Format): String? =
    (trackLabelLang(f)?.let { langCodeOf(it) } ?: f.language?.takeIf { it.isNotBlank() && it != "und" }
        ?.let { androidx.media3.common.util.Util.normalizeLanguageCode(it) })?.substringBefore('-')?.lowercase()?.takeIf { it.isNotBlank() }

/** "2h 32min" / "152 min" / "PT2H32M" → minutes. */
/** 0.9.42: a season's first episode is often a double one (Suits S1E1: 73 to 81 min, while the show's usual length is 43). */
fun longOpening(videoId: String, got: Double, usual: Int?): Boolean =
    usual != null && videoId.substringAfterLast(':', "") == "1" && got > usual && got <= usual * 2.3

fun runtimeMinutes(r: String?): Int? {
    if (r.isNullOrBlank()) return null
    val h = Regex("(\\d+)\\s*h", RegexOption.IGNORE_CASE).find(r)?.groupValues?.get(1)?.toIntOrNull() ?: 0
    val m = Regex("(\\d+)\\s*m", RegexOption.IGNORE_CASE).find(r)?.groupValues?.get(1)?.toIntOrNull()
        ?: if (h == 0) r.trim().toIntOrNull() else 0
    val t = h * 60 + (m ?: 0)
    return t.takeIf { it > 0 }
}

/** Whether this phone's video decoder can play [f] (its size at its frame rate) — checked before a silent fade. */
fun decoderCanPlay(f: androidx.media3.common.Format?): Boolean {
    if (f == null) return true
    val mime = f.sampleMimeType ?: return true
    return runCatching {
        android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS).codecInfos.filter { !it.isEncoder && it.supportedTypes.any { t -> t.equals(mime, true) } }.any { ci ->
            val vc = ci.getCapabilitiesForType(mime).videoCapabilities ?: return@any false
            if (f.width <= 0 || f.height <= 0) true
            else if (f.frameRate > 0) vc.areSizeAndRateSupported(f.width, f.height, f.frameRate.toDouble()) else vc.isSizeSupported(f.width, f.height)
        }
    }.getOrDefault(true)
}

/** Copies the frame on screen (VLC or ExoPlayer surface) so it can stay visible while another link loads. */
fun captureFrame(root: View, full: Boolean = false, onDone: (android.graphics.Bitmap?) -> Unit) {
    val d = if (full) 1 else 2
    fun find(v: View, pick: (View) -> Boolean): View? {
        if (pick(v)) return v
        if (v is android.view.ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i), pick)?.let { return it }
        return null
    }
    try {
        (find(root) { it is android.view.TextureView && it.isAvailable } as? android.view.TextureView)?.let { tv ->
            onDone(tv.getBitmap(tv.width / d, tv.height / d)); return
        }
        val sv = find(root) { it is android.view.SurfaceView && it.width > 0 && it.visibility == View.VISIBLE } as? android.view.SurfaceView
        if (sv == null || !sv.holder.surface.isValid || android.os.Build.VERSION.SDK_INT < 24) { onDone(null); return }
        val bmp = android.graphics.Bitmap.createBitmap((sv.width / d).coerceAtLeast(1), (sv.height / d).coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888)
        android.view.PixelCopy.request(sv, bmp, { r -> onDone(if (r == android.view.PixelCopy.SUCCESS) bmp else null) }, android.os.Handler(android.os.Looper.getMainLooper()))
    } catch (e: Throwable) { onDone(null) }
}

private data class TrackOpt(val label: String, val group: Tracks.Group, val index: Int, val selected: Boolean)

/** What is actually playing (the link can change: finding, fallbacks, switching source). */
private data class Now(val url: String, val subs: List<Subtitle>, val source: String?, val addon: String?)

private val noRipple = MutableInteractionSource()

@OptIn(UnstableApi::class)
@kotlin.OptIn(androidx.compose.animation.ExperimentalAnimationApi::class)
@Composable
fun PlayerScreen(
    vm: AppViewModel,
    p: Screen.Player,
    onBack: () -> Unit,
    onReplace: (Screen.Player) -> Unit,
    onProgress: (pos: Long, dur: Long, url: String, subs: List<Subtitle>) -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val texts by vm.texts.collectAsStateWithLifecycle()
    fun opt(k: String) = texts[k] ?: Defaults[k] ?: ""

    // The audio language you last chose for this title (or series) goes first while it plays.
    remember(p.key) { OrigLang.open(p.key); LangPick.current = vm.titleLang(p.key); 0 }
    if (!BuildConfig.IS_TV) LaunchedEffect(p.key) { OrigLang.load(vm, p.key) }
    // Music stops for the movie.
    LaunchedEffect(Unit) { MusicPlayer.pauseForVideo() }
    val type = p.type.ifBlank { if (p.key.contains(":")) "series" else "movie" }
    var meta by remember { mutableStateOf(p.meta) }
    // A video already prepared on the title page starts instantly.
    val pre = remember {
        Preloader.take(p.key)?.let { pl ->
            HiddenCap.lift(pl.player)  // 0.9.77: now the playing one — its full buffer opens up
            val bad = pl.player.playerError != null || pl.player.playbackState == androidx.media3.common.Player.STATE_IDLE
            // A link you picked yourself always wins over the one prepared in the background.
            val other = p.url.isNotBlank() && p.url != pl.url
            if (other) { runCatching { pl.player.release() }; PlayTiming.mark("paused player was for another link — opening the one you chose"); null }
            else if (bad) { runCatching { pl.player.release() }; PlayTiming.mark("paused player was broken — opening the link again"); null }
            else pl.also { StreamHeaders.use(it.url) }
        }
    }
    var now by remember {
        mutableStateOf(
            pre?.let { Now(it.url, it.subs, it.source, it.addon) } ?: if (p.url.isNotBlank()) Now(p.url, p.subs, p.source, p.addon) else null,
        )
    }
    var quickList by remember { mutableStateOf(pre?.quick ?: emptyList()) }
    var quality by remember { mutableStateOf(vm.playerPref("quality").ifEmpty { vm.texts.value["qsQuality"] ?: "auto" }) }
    var qualityMenu by remember { mutableStateOf(false) }
    /** TV 0.9.14: the other sources of this episode are fetched only when a sheet that lists them opens. */
    var tvNeedOthers by remember { mutableStateOf(false) }
    var candidates by remember { mutableStateOf(p.candidates) }
    // Every stream we know for this title (for language versions in the Audio panel).
    var known by remember { mutableStateOf(p.candidates) }
    var otherLangsOpen by remember { mutableStateOf(false) }
    /** 0.9.83: a language you tapped that no link has yet ("hindi"); it starts by itself when found. */
    var langWait by remember(p.key) { mutableStateOf<String?>(null) }
    /** 0.9.85: an HD copy offered at the right edge · its "preparing" line at the top. */
    var hdOffer by remember(p.key) { mutableStateOf<StreamItem?>(null) }
    var hdPrep by remember(p.key) { mutableStateOf(false) }
    /** 0.9.84: the language you tapped last, and "link|language" pairs that turned out wrong. */
    var langAsked by remember(p.key) { mutableStateOf<String?>(null) }
    val lacksLang = remember(p.key) { mutableStateListOf<String>() }
    var tracks by remember { mutableStateOf(Tracks.EMPTY) }
    var playing by remember { mutableStateOf(true) }
    var pos by remember { mutableLongStateOf(p.resumeMs) }
    var dur by remember { mutableLongStateOf(0L) }
    var buffered by remember { mutableLongStateOf(0L) }
    var buffering by remember { mutableStateOf(true) }
    /** After "Upgrade": the MovieBox link it came from (if the HD file fails, playback goes back to it) and the HD link. */
    var upgradedFrom by remember { mutableStateOf<StreamItem?>(null) }
    var upgradedUrl by remember { mutableStateOf<String?>(null) }
    // Plugin mode's quiet swap: the second player shown above the main picture (it fades in, then stays as the screen).
    var shadow by remember { mutableStateOf<ExoPlayer?>(null) }
    /** "Getting 4K ready" while an accepted upgrade opens in the background. */
    var upPrep by remember { mutableStateOf<String?>(null) }
    var shadowAlpha by remember { mutableFloatStateOf(0f) }
    var ottSwapping by remember { mutableStateOf(false) }
    /** When the viewer last jumped: a 4K file loading after a jump gets a full minute before any fallback. */
    var seekedAt by remember { mutableLongStateOf(0L) }
    /** HD files made ready during a quick play (start + index saved): "4k" → 1 file, "fhd" → up to 2. Quality menu + upgrade. */
    var hdReady by remember { mutableStateOf<Map<String, List<StreamItem>>>(emptyMap()) }
    /** Files whose start + index are saved for the top visual-tag groups in Sources (first file of the top 3 groups). */
    var tagReady by remember { mutableStateOf<Set<String>>(emptySet()) }
    /** The link each language last played from (switching back to a language reuses it). */
    val urlByLang = remember { HashMap<String, String>() }
    /** After a fallback to MovieBox, the next upgrade offer waits until then. */
    var upCooldownUntil by remember { mutableLongStateOf(0L) }
    var firstFrame by remember { mutableStateOf(false) }
    /** 0.9.69 (from Xstream 0.8.9, phone): a picture was on screen for this title — from now on no loading or error screen,
     *  only the held frame + ring. */
    var sawPicture by remember(p.key) { mutableStateOf(false) }
    LaunchedEffect(firstFrame) { if (firstFrame && !BuildConfig.IS_TV) sawPicture = true }
    /** TV 0.9.12: the next episode's link was ready ahead: a quiet ring over its picture instead of the loading screen. */
    var handoff by remember { mutableStateOf(false) }
    // Source health: which source is playing (a failure is counted against it) and that it played.
    LaunchedEffect(now?.addon) { PlayFailNote.addon = now?.addon }
    LaunchedEffect(firstFrame) { if (firstFrame) now?.addon?.let { SourceHealth.played(it) } }
    // 0.9.4 (cloudPrep): the link that really showed a picture, and how fast, goes to the Worker (hashes only).
    LaunchedEffect(firstFrame) { if (firstFrame && Feature.cloudPrep) now?.let { n -> CloudPrep.good(vm, type, p.key, n.url, n.addon, PlayTiming.sinceStartMs()) } }
    var status by remember { mutableStateOf(if (p.url.isBlank() && pre == null) "Finding stream source" else "Buffering…") }
    var failure by remember { mutableStateOf<String?>(null) }
    DisposableEffect(Unit) { TrailerHold.on.value = true; onDispose { } }   // AfterPlayer lets the trailers go on
    // 0.9.77: the title playing keeps its source searches when another title page opens.
    DisposableEffect(p.key) { PluginSources.playingKey = p.key; onDispose { if (PluginSources.playingKey == p.key) PluginSources.playingKey = null } }
    LaunchedEffect(Unit) { SourceHealth.init(ctx) }
    // Developer report when this title ends with no picture (what each plugin answered, from which phone).
    LaunchedEffect(failure) {
        val f = failure ?: return@LaunchedEffect
        if ("internet" in f.lowercase() || "offline" in f.lowercase()) return@LaunchedEffect
        val parts = p.key.split(":")
        val nk = NoStream.key(p.meta?.name ?: p.title.substringBefore("  S"), parts.getOrNull(1)?.toIntOrNull(), parts.getOrNull(2)?.toIntOrNull())
        NoStream.report(p.title, nk, f)
    }
    var findRequest by remember { mutableIntStateOf(if (p.url.isBlank() && pre == null) 1 else 0) }
    var controls by remember { mutableStateOf(false) }
    var poke by remember { mutableIntStateOf(0) }
    var scrubbing by remember { mutableStateOf(false) }
    /** 0.9.70 (from Xstream): the quality you chose in the phone menu ("auto", "1080p", "720p", "4K 60fps"…): the white frame. */
    var qChosen by remember { mutableStateOf("auto") }
    /** When the playing height last changed (the chip says "Auto" for 20 s after a change). */
    var qLastChange by remember { mutableLongStateOf(0L) }
    var qLastH by remember { mutableIntStateOf(0) }
    var locked by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    /** Intros / recaps already auto-skipped in this video (each only once, so you can seek back into them). */
    val autoSkipped = remember { mutableSetOf<String>() }
    /** A finger is on the controls (they stay up until it lifts). */
    var touchingControls by remember { mutableStateOf(false) }
    var panel by remember { mutableStateOf<String?>(null) }
    /** Where the Audio & Subtitles button is (the bubble grows out of it). */
    var avBtnCenter by remember { mutableStateOf<Offset?>(null) }
    /** Where each player button is: every pop-up grows out of the button that opened it. */
    val btnCenters = remember { mutableStateMapOf<String, Offset>() }
    // Surf UI: the whole button, not only its middle: panels grow out of it and fold back into it.
    val btnRects = remember { mutableStateMapOf<String, androidx.compose.ui.geometry.Rect>() }
    fun at(k: String): Modifier = Modifier.onGloballyPositioned { c -> btnCenters[k] = c.boundsInRoot().center; btnRects[k] = c.boundsInRoot(); android.util.Log.i("SURFBTN", "$k ${c.boundsInRoot().center.x.toInt()} ${c.boundsInRoot().center.y.toInt()}") }
    var lastPanel by remember { mutableStateOf("sources") }
    var showEpisodes by remember { mutableStateOf(false) }
    // Remembered per profile: aspect ratio, audio language, subtitle language (Help: auto-applied next time).
    var aspectIdx by remember { mutableIntStateOf(if (BuildConfig.IS_TV) 0 else vm.playerPref("aspect").toIntOrNull()?.coerceIn(0, AspectModes.lastIndex) ?: 0) }
    var resize by remember { mutableIntStateOf(AspectModes[aspectIdx].second) }
    var holdSpeed by remember { mutableStateOf<Float?>(null) }
    var tapJob by remember { mutableStateOf<Job?>(null) }
    val haptics = LocalHapticFeedback.current
    var speed by remember { mutableFloatStateOf(1f) }
    var advisory by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var showAdvisory by remember { mutableStateOf(false) }
    var segs by remember { mutableStateOf<Segments?>(null) }
    // 0.9.9: the times fitted to the copy that plays (speed of a 25 fps copy + a learned correction) — see IntroFix.
    var introFps by remember(p.key) { mutableStateOf(0f) }
    var introOff by remember(p.key) { mutableStateOf(0L) }
    var introKind by remember(p.key) { mutableStateOf("other") }
    val introLearn = remember { IntroFix.Learn() }
    var introSkips by remember { mutableIntStateOf(0) }
    /** A Skip (intro / recap) just happened: jumps in the next 15 s tell how far off it was. */
    fun introMark() {
        val t = SystemClock.elapsedRealtime()
        introLearn.sum = 0; introLearn.at = t; introLearn.ignoreUntil = t + 900; introSkips++
    }
    var showInfo by remember { mutableStateOf(false) }
    /** Info opened by hand (› More › Info): stays while the video plays, until you tap it away. */
    var infoManual by remember { mutableStateOf(false) }
    LaunchedEffect(showInfo) { if (!showInfo) infoManual = false }
    var seekHint by remember { mutableStateOf<String?>(null) }
    // Every tap restarts the hide timer (a repeated "+10s" did not, so the bubble could stay), and quick
    // repeated taps add up: +10s, +20s, +30s.
    var seekHintAt by remember { mutableLongStateOf(0L) }
    var seekAccum by remember { mutableIntStateOf(0) }
    fun hintSeek(sec: Int) {
        val now = SystemClock.uptimeMillis()
        seekAccum = if (now - seekHintAt < 900 && seekAccum != 0 && (seekAccum > 0) == (sec > 0)) seekAccum + sec else sec
        seekHint = if (seekAccum > 0) "+${seekAccum}s" else "${seekAccum}s"; seekHintAt = now
    }
    fun hintText(t: String) { seekHint = t; seekAccum = 0; seekHintAt = SystemClock.uptimeMillis() }
    var cues by remember { mutableStateOf<List<Cue>>(emptyList()) }
    /** An online subtitle drawn by the app (no reload), its timing shift, and the size preview while dragging Size. */
    var ext by remember { mutableStateOf<ExtActive?>(null) }
    var subOffsetMs by remember { mutableLongStateOf(0L) }
    /** Auto sync's frame-rate stretch for the online subtitle (1.0 = none; 25/23.976 etc. for a file made for another fps). */
    var subRatio by remember { mutableDoubleStateOf(1.0) }
    /** Follow the speaker (beta): where the talking person is across the picture (0.5 = centre). */
    var speakerAt by remember { mutableFloatStateOf(0.5f) }
    var subPreview by remember { mutableStateOf(false) }
    var manualSync by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { Speech.clear() }
    var aspectLabel by remember { mutableStateOf<String?>(null) }
    // Cinematic zoom (phones): a second pinch-out after "Zoomed to fill" zooms a little further (like YouTube), cutting
    // the black bars that are part of the picture in wide films. Pinch in steps back.
    var cinematic by remember { mutableStateOf(false) }
    val cineScale by animateFloatAsState(if (cinematic && !BuildConfig.IS_TV) 1.2f else 1f, tween(260), label = "cine")
    // Free zoom (phones, More › Free zoom): pinch to any size and drag the picture around, like a photo.
    var freeZoom by remember { mutableStateOf(vm.playerPref("freeZoom") == "yes") }
    var fz by remember { mutableFloatStateOf(1f) }
    var fzX by remember { mutableFloatStateOf(0f) }
    var fzY by remember { mutableFloatStateOf(0f) }
    val vScale = if (freeZoom && !BuildConfig.IS_TV) fz else cineScale
    var hud by remember { mutableStateOf<Pair<String, Float>?>(null) }
    // ───── Remote / keyboard (TV): a focusable root that reads the keys; D-pad seeking moves a pending target first ─────
    val rootFocus = remember { FocusRequester() }
    val rowFocus = remember { FocusRequester() }
    val panelFocus = remember { FocusRequester() }
    val tvFocusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val qualityFocus = remember { FocusRequester() }
    val failFocus = remember { FocusRequester() }
    var rootFocused by remember { mutableStateOf(false) }
    var rootHasFocus by remember { mutableStateOf(false) }
    var panelHasFocus by remember { mutableStateOf(false) }
    var menuHasFocus by remember { mutableStateOf(false) }
    var pendingSeek by remember { mutableStateOf<Long?>(null) }
    // TV controls: which row the remote is on (timeline / Quality+Audio / Watch Next+More) and which button.
    var tvZone by remember { mutableStateOf("bar") }
    var tvTop by remember { mutableIntStateOf(0) }
    var tvBot by remember { mutableIntStateOf(0) }
    // TV: the simple Quality bubble, the "better quality ready" pill and the last seek bubble (so it never flips sides).
    var tvQ by remember { mutableStateOf(false) }
    var tvUp by remember { mutableStateOf<StreamItem?>(null) }
    var tvUpFallback by remember { mutableStateOf(false) }
    var tvUpAt by remember { mutableLongStateOf(0L) }
    /** TV 0.9.4: the upgrade pill's own countdown (whole seconds), not tied to the controls or the clock. */
    var tvUpLeft by remember { mutableIntStateOf(0) }
    var tvUpHidden by remember { mutableStateOf(false) }
    var tvPlayTitle by remember { mutableStateOf<((Meta) -> Unit)?>(null) }
    // TV: the press that opened a bubble must not also pick its first row when OK is let go.
    var swallowOkUp by remember { mutableStateOf(false) }
    // TV: a panel opened from ❯ More goes back to More on Back.
    var panelFromMore by remember { mutableStateOf(false) }
    // TV: the pills at the bottom right (Skip Intro · Upgrade quality · Next episode) the remote can reach with ▲.
    var tvSkipOn by remember { mutableStateOf(false) }
    var tvNextOn by remember { mutableStateOf(false) }
    var tvPillMode by remember { mutableStateOf(false) }
    var tvLowStart by remember { mutableStateOf(false) }
    var tvPillIdx by remember { mutableIntStateOf(0) }
    /** TV 0.8.3: pills sent away with ▶ / ▼ (gone until that pill shows up again), and which way each went. */
    var tvPillGone by remember { mutableStateOf(setOf<String>()) }
    var tvPillGoneDir by remember { mutableStateOf(mapOf<String, String>()) }
    /** TV 0.8.3: a streaming playlist started at its lowest quality and moves to the best once the picture is on. */
    var tvHlsUp by remember { mutableStateOf(false) }
    /** TV 0.8.4: silent retries after a failed start. */
    var tvAutoFinds by remember { mutableIntStateOf(0) }
    /** TV 0.8.5: ◀ ▶ with the options hidden show only the seek bar and its preview. */
    var tvSeekOnly by remember { mutableStateOf(false) }
    /** TV 0.8.5: frames dropped since the current link started (the 60 fps check reads it). */
    var tvDrops by remember { mutableIntStateOf(0) }
    /** TV 0.9.14: when frames were last dropped (background work waits for calm playback). */
    var tvDropAt by remember { mutableLongStateOf(0L) }
    /** TV 0.8.5: the sound failed to start once on this link → it tried the other sound track. */
    var tvSoundRetried by remember { mutableStateOf(false) }
    var tvCamNote by remember { mutableStateOf(false) }
    // TV 0.8.7: is this film out at home, and on which services in India (for the cinema-copy rule)?
    LaunchedEffect(p.key) { if (BuildConfig.IS_TV && type == "movie") runCatching { TvCam.load(vm, p.key.substringBefore(':')) } }
    LaunchedEffect(tvCamNote, firstFrame) { if (tvCamNote && firstFrame) Snack.show("Cinema copy — still looking for a better one") }
    /** TV 0.8.3: "60fps available" (a small glass note at the top), shown once per title. */
    var tv60At by remember { mutableLongStateOf(0L) }
    var tvSkipAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var seekKeyTick by remember { mutableIntStateOf(0) }
    var focusRowTick by remember { mutableIntStateOf(0) }
    // Hotstar-style remote: ▲ shows the controls and pauses; ▼ (from the buttons) hides them and plays on.
    var pausedByUp by remember { mutableStateOf(false) }
    val seekFocus = remember { FocusRequester() }
    var seekFocused by remember { mutableStateOf(false) }
    var topHasFocus by remember { mutableStateOf(false) }
    var rowHasFocus by remember { mutableStateOf(false) }
    var watchNext by remember { mutableStateOf(false) }
    // Watch Next follows the finger while you swipe it up (-1 = not dragging), then settles open or closed.
    var wnDrag by remember { mutableFloatStateOf(-1f) }
    val wnAnim = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(watchNext) {
        if (wnDrag < 0f) wnAnim.animateTo(if (watchNext) 1f else 0f, if (watchNext) spring(dampingRatio = 0.86f, stiffness = 420f) else tween(240))
    }
    // Seek bubble while the controls are hidden: direction and seconds jumped so far (◀ ▶ = 30 s each).
    var bubble by remember { mutableStateOf<Pair<Boolean, Int>?>(null) }
    var bubbleTick by remember { mutableIntStateOf(0) }
    // Seek-bar preview frames for the link that is playing (made only while you seek).
    val nowUrl = now?.url
    val thumbsOn = isOn(opt("seekThumbs"))
    val thumbs = remember(nowUrl, thumbsOn) {
        if (thumbsOn && nowUrl != null) SeekThumbs(nowUrl, StreamHeaders.forUrl(nowUrl), p.key, ctx.cacheDir,
            // MovieBox DASH: previews from the same title's MovieBox MP4 (same cut).
            alt = known.firstOrNull { it.isMovieBox() && it.mbKind() == 2 && it.stream.url != nowUrl }?.stream?.url) else null
    }
    DisposableEffect(thumbs) { onDispose { thumbs?.close() } }
    // Open the file for previews a little after playback starts, so the first seek-bar frame shows quickly.
    LaunchedEffect(thumbs, firstFrame) { if (firstFrame && thumbs != null) { delay(1500); thumbs.warmUp() } }
    val audio = remember { ctx.getSystemService(android.content.Context.AUDIO_SERVICE) as AudioManager }
    val maxVol = remember { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    var autoNextDone by remember { mutableStateOf(false) }
    /** When the video really reached its end (the next episode starts then). */
    var videoEndedAt by remember { mutableLongStateOf(0L) }
    var linkSaved by remember { mutableStateOf(false) }
    // Loading scenes: how many addons answered the search, the best quality seen, and the "serving" progress.
    var answered by remember { mutableIntStateOf(0) }
    var sourceTotal by remember { mutableIntStateOf(0) }
    var bestRes by remember { mutableIntStateOf(0) }
    var bufProgress by remember { mutableFloatStateOf(0f) }
    var brightApplied by remember { mutableStateOf(false) }
    // Starting volume (Playback > Volume): the phone's own volume before we changed it (-1 = untouched), restored on leaving.
    var volApplied by remember { mutableStateOf(false) }
    var volBefore by remember { mutableIntStateOf(-1) }
    // Refused links: fresh links are looked up once per title; links that already failed are never tried again.
    var refreshedOnce by remember { mutableStateOf(false) }
    var extendedAll by remember { mutableStateOf(false) }
    var recovering by remember { mutableStateOf(false) }
    // Links the title page already found broken are never tried again here.
    val tried = remember { Prepare.failedFor(p.key).toMutableSet() }
    /** Files that failed to open (not a refusal): their other links are skipped. */
    val badFiles = remember { mutableSetOf<String>() }
    /** Sources that gave a wrong-length copy of this title: nothing more from them for it. */
    val wrongAddons = remember { mutableSetOf<String>() }
    /** You chose this stream yourself (Sources / Quality): it is never judged or swapped by the player. */
    var userPicked by remember { mutableStateOf(false) }
    /** Servers that refused once, or sent nothing twice, during this play: their other links go last. */
    val skipHosts = remember { mutableSetOf<String>() }
    val silentCount = remember { mutableMapOf<String, Int>() }
    var loadStartedAt by remember { mutableLongStateOf(0L) }
    /** Saving the backup link's first seconds (after a race), stopped when the player closes. */
    var backupJob by remember { mutableStateOf<Job?>(null) }
    DisposableEffect(Unit) { onDispose { backupJob?.cancel() } }
    /** The same file behind different links: name + size when the addon gives them, else server + path (no signature). */
    fun fileId(url: String): String {
        val s0 = known.firstOrNull { it.stream.url == url } ?: candidates.firstOrNull { it.stream.url == url }
        val f = s0?.stream?.behaviorHints?.filename?.lowercase(); val z = s0?.stream?.behaviorHints?.videoSize
        if (!f.isNullOrBlank() && z != null && z > 0) return "f:$f:$z"
        return runCatching { val u = Uri.parse(url); "u:${u.host}${u.path}" }.getOrDefault(url)
    }
    // Play timing log: start a record when the player opens without a Play press (next episode, Continue Watching…).
    val timingId = remember {
        if (!PlayTiming.active()) PlayTiming.begin(p.title, "player opened")
        PlayTiming.mark("player screen open" + (if (pre != null) " · using the ready paused player" else "") + (if (p.instant) " · prepared link" else ""))
        PlayTiming.session
    }
    val seenAddons = remember { mutableSetOf<String>() }
    fun streamAddonCount(only: Set<String>? = null): Int =
        vm.addons.value.count { vm.isAddonOn(it) && it.supports("stream", type, p.key) && (only == null || it.label() in only) }
    fun noteAnswer(list: List<StreamItem>, done: Boolean) {
        // Play timing log: which addons answered, and when.
        list.groupBy { it.addonName }.forEach { (a, l) -> if (seenAddons.add(a)) PlayTiming.mark("links from $a (${l.size})") }
        if (done) PlayTiming.mark("all addons answered (${list.size} links)", once = "allAnswered")
        answered = if (done) sourceTotal else (answered + 1).coerceAtMost(sourceTotal)
        val r = list.maxOfOrNull { it.resolution() } ?: 0
        if (r > bestRes) bestRes = r
    }

    // Faster start: begin playing after ~1 s of video instead of the default 2.5 s (Playback > Fast start).
    // A var: plugin mode's quiet swap (MovieBox → Netflix-type link) hands the screen over to a second player.
    remember(p.key) { vm.titleScope = p.key.substringBefore(':').takeIf { it.isNotBlank() }; 0 }
    var player by remember { mutableStateOf(pre?.player ?: buildPlayer(ctx, vm, isOn(texts["fastStart"] ?: Defaults["fastStart"] ?: "yes"))) }
    /** 0.9.6 (noVlc): the current player was made with FFmpeg video first (the software way). */
    var playerIsSoft by remember { mutableStateOf(false) }

    // ───── Sound (Audio boost / Night mode), Sleep timer, Picture-in-picture ─────
    var boost by remember { mutableStateOf(vm.playerPref("boost") == "yes") }
    var night by remember { mutableStateOf(vm.playerPref("night") == "yes") }
    LaunchedEffect(boost, night, player) { SoundFx.apply(player.audioSessionId, boost, night) }
    DisposableEffect(Unit) { onDispose { SoundFx.release() } }
    /** Sleep timer: stops at this time (elapsed realtime), or at the end of this video. */
    var sleepAt by remember { mutableStateOf<Long?>(null) }
    var sleepEnd by remember { mutableStateOf(false) }
    var inPip by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        PipState.playerOpen = true
        val act = ctx as? androidx.activity.ComponentActivity
        val l = androidx.core.util.Consumer<androidx.core.app.PictureInPictureModeChangedInfo> { inPip = it.isInPictureInPictureMode }
        act?.addOnPictureInPictureModeChangedListener(l)
        onDispose { PipState.playerOpen = false; PipState.playing = false; act?.removeOnPictureInPictureModeChangedListener(l); BigScreen.applyPending() /* 0.9.5 */ }
    }

    // ───── Engines: VLC (default) and ExoPlayer (Playback > Player engine). Same controls for both. ─────
    // Every link is tried several ways before giving up on it:
    //   VLC hardware decoding → VLC software decoding → VLC through the header relay → ExoPlayer
    // ("exo" setting: ExoPlayer first). Only then the next source is tried.
    // Instant play (saved video) needs ExoPlayer: only it reads the saved part.
    val engine = if (p.instant) "exo" else Feature.engine(opt("playerEngine")).let { if (it == "exo") "exo" else "vlc" }  // 0.9.6: Feature.engine
    val openedAt = remember { SystemClock.elapsedRealtime() }
    var vlc by remember { mutableStateOf<VlcEngine?>(null) }
    var usingVlc by remember { mutableStateOf(false) }
    // TV 0.7.4: if the sound is already playing but the first picture hasn't been reported (slow Fire TV decoders), the
    // loading screen still goes away, so it never covers a running video.
    if (BuildConfig.IS_TV) LaunchedEffect(firstFrame) {
        if (firstFrame) return@LaunchedEffect
        while (!firstFrame) {
            delay(300)
            if (!usingVlc && player.isPlaying && player.currentPosition > 700) { firstFrame = true; ActLog.add("PLAY", "picture assumed on (playing without a first-frame signal)") }
        }
    }
    var vlcTick by remember { mutableIntStateOf(0) } // bumps when VLC tracks may have changed
    var ways by remember { mutableStateOf<List<Way>>(emptyList()) }
    var wayIdx by remember { mutableIntStateOf(0) }
    var loadTick by remember { mutableIntStateOf(0) }
    var midRetries by remember { mutableIntStateOf(0) }
    // Where the video should start / continue (kept while a new link loads, so a switch never restarts at 0:00).
    var resumeAt by remember { mutableLongStateOf(p.resumeMs) }
    // Switching while playing: keep the last frame on screen (blurred) instead of the loading screen.
    var switching by remember { mutableStateOf(false) }
    /** 0.9.75 (from Xstream 0.8.11): the cap inside an HLS stream (0 = none), when the internet last looked weak, and the measured speed (bit/s). */
    var hlsCap by remember(p.key) { mutableIntStateOf(0) }
    var lastSlowAt by remember(p.key) { mutableLongStateOf(0L) }
    val bwNow = remember { longArrayOf(0L) }
    var switchLabel by remember { mutableStateOf<String?>(null) }
    var frozen by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var videoView by remember { mutableStateOf<View?>(null) }
    /** The main video view (a SurfaceView inside): after a fade the new player moves back onto it (smooth 60 fps). */
    val mainPv = remember { arrayOfNulls<PlayerView>(1) }
    /** 0.9.73 (from Xstream): VR headset mode on phones (side by side, one picture per lens). Off unless the user taps VR. */
    var vrOn by remember { mutableStateOf(!BuildConfig.IS_TV && VrState.resume.also { VrState.resume = false }) }
    var vrWas by remember { mutableStateOf(false) }
    LaunchedEffect(vrOn) { if (vrOn) vrWas = true else if (vrWas) { vrWas = false; delay(60); mainPv[0]?.let { pv -> if (pv.player === player) { pv.player = null; pv.player = player } } } }
    /** The picture turned out HDR while "no HDR" is set, after a switch the app made: go back (handled further down). */
    var hdrHit by remember { mutableStateOf(false) }
    /** Where an app-made switch came from (for going back if the new picture is HDR). */
    var hdrBackTo by remember { mutableStateOf<String?>(null) }
    val hdrBlocked = remember { HashSet<String>() }

    fun curPos(): Long = if (usingVlc) vlc?.time ?: 0L else player.currentPosition
    fun curDur(): Long = if (usingVlc) vlc?.length ?: 0L else player.duration.coerceAtLeast(0L)
    /** The streaming playlist this title started on (Netflix / Prime / MovieBox…) and its qualities: the quality menu's
     *  "This stream" keeps them even while an upgraded 4K file plays, so 1080p / 720p go straight back to it. */
    var basePl by remember { mutableStateOf<StreamItem?>(null) }
    var baseLadder by remember { mutableStateOf<List<Int>>(emptyList()) }
    var wantVariant by remember { mutableStateOf<Int?>(null) }
    /** The end credits were reached (IntroDB's credits mark): Continue Watching counts this as watched. */
    var creditsReached by remember { mutableStateOf(false) }
    /** Bumped after a jump: your place is saved a moment later. */
    var saveSoon by remember { mutableIntStateOf(0) }
    /** Where you are, for Continue Watching (the end once the credits are on). */
    fun reportPos(): Long { val d = curDur(); return if (creditsReached && d > 0) d else curPos() }
    // Seek previews for the whole video, made ahead in the background (phones; on mobile data a little later).
    LaunchedEffect(thumbs, firstFrame) {
        val th = thumbs ?: return@LaunchedEffect
        if (!firstFrame) return@LaunchedEffect
        // Soon after the start (coarse frames first), so seeking shows pictures almost at once.
        delay(2_500)
        val cm = ctx.getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        val metered = cm.isActiveNetworkMetered
        if (metered) delay(6_000)
        val d = curDur(); if (d > 0 && !Feature.dataDiet) th.prefetch(d, wifi = !metered)   // 0.9.7: no background frames on the diet
    }
    fun curBuffered(): Long = if (usingVlc) curPos() else player.bufferedPosition
    fun isPlayingNow(): Boolean = if (usingVlc) vlc?.isPlaying == true else player.isPlaying
    /** 0.9.9: the audio language playing now (short code), for Watch together. */
    fun audioLangNow(): String? = if (usingVlc) null else runCatching {
        player.currentTracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }
            ?.let { g -> (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let { roomLangCode(g.getTrackFormat(it)) } }
    }.getOrNull()
    /** What this player shows, for Watch together. 0.9.9: + the audio language: the host's own; a guest passes the room's
     *  on unchanged (the room carries the host's language). */
    /** 0.9.15: the selected audio track's place among this file's audio tracks (-1 = unknown / VLC). */
    fun audioIdxNow(): Int = if (usingVlc) -1 else runCatching {
        var n = 0; var hit = -1
        player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }.forEach { g -> for (i in 0 until g.length) { if (hit < 0 && g.isTrackSelected(i)) hit = n; n++ } }
        hit
    }.getOrDefault(-1)
    /** 0.9.40: the language heard for 3 s (short code), the link you chose by hand, and a room link this phone can't open. */
    var heardLang by remember(p.key) { mutableStateOf<String?>(null) }
    var handUrl by remember(p.key) { mutableStateOf<String?>(null) }
    var roomBad by remember(p.key) { mutableStateOf<String?>(null) }
    var roomAsks by remember(p.key) { mutableIntStateOf(0) }
    /** 0.9.40: a guest whose phone had to use another copy still names the room's own link: only a choice by hand moves everyone. */
    fun sharedLink(): String {
        val mine = now?.url.orEmpty()
        if (!Together.active() || Together.isHost || mine == handUrl) return mine
        return Together.remote.value?.takeIf { it.key == p.key && it.url.startsWith("http") }?.url ?: mine
    }
    fun roomState(play: Boolean, pos: Long = curPos()) =
        RoomState(url = sharedLink(), hdr = Together.shareable(StreamHeaders.forUrl(sharedLink())), key = p.key, title = p.title, image = p.image, type = type, pos = pos, playing = play,
            lang = (if (Together.isHost) audioLangNow() else Together.remote.value?.lang?.ifBlank { null } ?: audioLangNow()).orEmpty(),
            aidx = if (Together.isHost) audioIdxNow() else Together.remote.value?.aidx ?: -1,
            sat = Together.serverNow())
    /** Reopens what plays in VLC at [ms] (set up below, next to startWay). */
    var vlcJump: (Long) -> Unit = {}
    /** A link's file name (set below, once itemFor exists). */
    var nameOf: (String) -> String? = { null }
    /** 0.9.78 (phone): a jump in a file without a seek index moves quietly to a copy that can jump, at that second
     *  (set below, next to load). False = no such copy: VLC as before. */
    var seekableJump: (Long) -> Boolean = { false }
    fun seekAbs(ms: Long) {
        seekedAt = SystemClock.uptimeMillis()
        // A file our player can't jump in (an MKV whose index it can't find): VLC finds its own way through these files,
        // so it reopens there at the spot you picked (the file is labelled "Can't jump" and never auto-picked again).
        val nu = now?.url
        if (!usingVlc && nu != null && firstFrame && kotlin.math.abs(ms - curPos()) > 20_000 && StreamType.quick(nu).let { it != StreamType.HLS && it != StreamType.DASH } &&
            player.playbackState != Player.STATE_IDLE && player.duration > 0 && !player.isCurrentMediaItemSeekable) {
            Ranker.markUnseekable(nu, nameOf(nu))
            if (seekableJump(ms)) return
            PlayTiming.late("jump to ${fmtTime(ms)}: this file has no index our player can read — reopening in VLC there")
            vlcJump(ms); return
        }
        // 0.9.70 (from Xstream 0.8.8): ±10 s jumps sometimes did nothing — the keyframe rule snapped them back to where you
        // were (HLS keyframes can be 6–10 s apart). On phones short jumps land exactly; long jumps keep the fast rule.
        if (!usingVlc && !BuildConfig.IS_TV) player.setSeekParameters(
            if (kotlin.math.abs(ms - curPos()) <= 60_000) androidx.media3.exoplayer.SeekParameters.EXACT else androidx.media3.exoplayer.SeekParameters(300_000L, 0L))
        if (usingVlc) vlc?.seek(ms) else player.seekTo(ms)
        if (firstFrame) Together.local(roomState(isPlayingNow(), ms))
        // A jump that lands back at the start: this server can't seek — remembered, it becomes a last backup.
        val u0 = now?.url
        if (!usingVlc && u0 != null && ms > 90_000 && StreamType.quick(u0).let { it != StreamType.HLS && it != StreamType.DASH }) scope.launch {
            delay(6_000)
            if (now?.url == u0 && !buffering && curPos() < ms - 60_000 && curPos() < 60_000) {
                Ranker.markUnseekable(u0, nameOf(u0))
                if (seekableJump(ms)) return@launch
                PlayTiming.late("jump to ${fmtTime(ms)} landed at ${fmtTime(curPos())} — this file can't seek, reopening in VLC")
                vlcJump(ms)
            }
        }
    }
    fun setRate(f: Float) { if (usingVlc) vlc?.rate = f else player.setPlaybackSpeed(f) }
    fun rateNow(): Float = if (usingVlc) vlc?.rate ?: 1f else player.playbackParameters.speed
    fun pauseNow() { if (usingVlc) vlc?.pause() else player.pause(); if (firstFrame) Together.local(roomState(false)) }
    fun playNow() { if (usingVlc) vlc?.play() else player.play() }
    fun togglePlay() {
        if (isPlayingNow()) pauseNow() else { playNow(); if (firstFrame) Together.local(roomState(true)) }
        if (OfflineTogether.role.value != "off") OfflineTogether.local(isPlayingNow(), curPos(), user = true)
    }
    /** Position to keep when the link changes. */
    fun keepPos(): Long = if (firstFrame) curPos().takeIf { it > 0 } ?: resumeAt else resumeAt

    var onEngineError: (String) -> Unit = {}
    val probeSeq = remember { intArrayOf(0) }

    /** The stream entry behind a link, when we know it (for its size and tags). */
    fun itemFor(url: String): StreamItem? =
        known.firstOrNull { it.stream.url == url } ?: candidates.firstOrNull { it.stream.url == url } ?: quickList.firstOrNull { it.stream.url == url }
            // 0.9.69 (from Xstream 0.8.9): a resumed link (from Continue watching) matched to its fresh copy by source and name.
            ?: now?.takeIf { !BuildConfig.IS_TV && it.url == url && it.addon != null && it.source != null }?.let { n -> (known + quickList).firstOrNull { it.addonName == n.addon && (it.stream.name ?: it.addonName) == n.source } }
    /** 0.9.40: the language that must stay: the room's in a watch party (for guests), else the one you hear. */
    fun lockLang(): String? = (if (Together.active() && !Together.isHost) Together.remote.value?.lang?.ifBlank { null } else null) ?: heardLang
    fun langFit(c: StreamItem): LangLock.Fit = LangLock.fit(c.languages(), lockLang(), ::langCodeOf)
    /** For a switch nobody asked for: the language must be named (or several), or the copy named just like this one. */
    fun langKeeps(c: StreamItem): Boolean = lockLang() == null || langFit(c) == LangLock.Fit.YES || "multi" in c.languages() ||
        (langFit(c) == LangLock.Fit.UNKNOWN && now?.url?.let { itemFor(it) }?.languagesOrOriginal() == c.languagesOrOriginal())

    LaunchedEffect(now) { now?.let { n -> PlayingSrc.url = n.url; PlayingSrc.source = n.source; PlayingSrc.addon = n.addon } }
    DisposableEffect(Unit) { PlayingSrc.open++; PlayingSrc.count++; onDispose { PlayingSrc.open--; if (PlayingSrc.open == 0) AfterPlayer.left() } }
    // 0.9.7: per-play data line when the player closes; a hand-picked stream's head saving stops with it.
    DisposableEffect(Unit) {
        if (Feature.dataDiet && !BuildConfig.IS_TV) DataDiet.beginPlay(p.title)
        onDispose { if (Feature.dataDiet && !BuildConfig.IS_TV) DataDiet.endPlay(); if (Feature.fastManual) ManualFast.cancel() }
    }
    // 0.9.7 (smartCache): the start pieces of the last played link are never cleaned.
    LaunchedEffect(firstFrame, now?.url) { if (firstFrame && Feature.smartCache && !BuildConfig.IS_TV) now?.url?.let { CacheKeeper.notePlayed(it) } }

    fun startVlc(n: Now, startMs: Long, w: Way) {
        // 0.9.6 (noVlc): this build has no VLC engine. Nothing may touch LibVLC; if a VLC way still gets here, it fails the
        // way VLC's own error does (VlcListener.onError → onEngineError("VLC_ERROR")): the next way, else the next link.
        if (Feature.noVlc) {
            ActLog.add("PLAY", "VLC engine not in this build · next way")
            now = n
            scope.launch { onEngineError("VLC_ERROR") }
            return
        }
        runCatching { player.stop() }
        usingVlc = true
        firstFrame = false; failure = null; status = "Buffering…"; linkSaved = false
        val v = vlc ?: VlcEngine(ctx, object : VlcListener {
            override fun onPlaying(p0: Boolean) { playing = p0; if (p0) vlcTick++ }
            override fun onBuffering(b: Boolean) { buffering = b }
            override fun onFirstFrame() {
                firstFrame = true; buffering = false; vlcTick++
                if (!linkSaved) { linkSaved = true; now?.let { nn -> if (nn.url.startsWith("http")) vm.rememberLink(p.key, nn.url, nn.source, nn.addon) } }
            }
            override fun onError() { onEngineError("VLC_ERROR") }
            override fun onEnded() { playing = false }
        }).also { vlc = it }
        v.preferAudio = vm.qsLangs().filter { it != "original" } + listOfNotNull(vm.playerPref("audio").takeIf { BuildConfig.IS_TV && it.isNotBlank() && it != "off" }?.let { runCatching { java.util.Locale(it).displayLanguage.lowercase() }.getOrNull() })
        val url = if (w.relay) Relay.wrap(n.url) else n.url
        // Small files start after 1 s of cache; big / 4K / HEVC files get more so they don't stutter.
        v.load(url, if (w.relay) emptyMap() else StreamHeaders.forUrl(n.url), n.subs, startMs, hw = w.hw, cachingMs = cachingFor(itemFor(n.url)))
        now = n
    }

    fun startExo(n: Now, startMs: Long, soft: Boolean = false) {
        if (usingVlc) { vlc?.stop(); usingVlc = false }
        // 0.9.6 (noVlc): the renderer mode can't change on a built player: switching between the normal way and "FFmpeg
        // video first" makes a new player, attached like the swap's new player (main view; the listeners, media session
        // and the rest follow `player` by themselves). Off: soft is always false and playerIsSoft stays false.
        if (soft != playerIsSoft) {
            val old = player
            runCatching { old.stop() }
            val np = buildPlayer(ctx, vm, isOn(opt("fastStart")), softVideo = soft)
            playerIsSoft = soft
            player = np
            mainPv[0]?.let { pv -> pv.player = np; videoView = pv }
            runCatching { old.release() }
            ActLog.add("PLAY", if (soft) "new player · FFmpeg video first" else "new player · phone decoders first")
        }
        val subs = subtitleConfigs(n.subs)
        firstFrame = false; failure = null; status = "Buffering…"; linkSaved = false
        // Tell ExoPlayer what the link is (DASH / HLS / file) when the link itself doesn't say.
        val mime = StreamType.mimeFor(n.url, itemFor(n.url)?.fileName())
        Speech.anchorHintMs = startMs
        player.setMediaItem(MediaItem.Builder().setUri(n.url).apply { if (mime != null) setMimeType(mime) }.setSubtitleConfigurations(subs).build(), startMs)
        // TV: a streaming playlist (Netflix / Prime / Hotstar…) starts at its lowest quality (first picture at once) and
        // moves to the best once the picture is on; MovieBox (DASH or file) starts at its highest straight away.
        if (BuildConfig.IS_TV) runCatching {
            val it0 = itemFor(n.url)
            val mb = it0?.isMovieBox() == true
            val hls = !mb && (mime == androidx.media3.common.MimeTypes.APPLICATION_M3U8 || it0?.isOtt() == true || it0?.isPlaylist() == true)
            // TV 0.8.4: no forced jump for playlists (it made the player drop what it had loaded and pause) — the player
            // starts where the connection allows and climbs by itself. MovieBox still starts at its highest.
            // TV 0.8.8: every adaptive stream (streaming playlists and MovieBox's DASH) starts at its lowest quality, so the
            // picture is on in a moment; 1.5 s later the player is free to climb (it moves up between segments, no break).
            val adaptive = hls || (mb && mime == androidx.media3.common.MimeTypes.APPLICATION_MPD)
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setForceLowestBitrate(adaptive).setForceHighestSupportedBitrate(mb && !adaptive).build()
            tvHlsUp = false
            tvLowStart = adaptive
        }
        player.prepare(); player.playWhenReady = true
        now = n
    }

    fun startWay(n: Now, startMs: Long) {
        // 0.9.69 (from Xstream 0.8.9, phone): a reload mid-film (blip, another way) keeps the last frame on screen too.
        if (!BuildConfig.IS_TV && firstFrame && !switching) { switching = true; videoView?.let { vv -> captureFrame(vv, full = true) { bmp -> if (switching) frozen = bmp } } }
        loadTick++
        loadStartedAt = SystemClock.elapsedRealtime()
        val w = ways.getOrNull(wayIdx) ?: Way(vlc = engine == "vlc" && !Feature.noVlc, hw = true, relay = false)  // 0.9.6: && !noVlc
        PlayTiming.mark("opening link with ${w.label()} · ${runCatching { Uri.parse(n.url).host }.getOrNull() ?: "?"}" +
            (itemFor(n.url)?.let { " · ${Prepare.qualityName(it.resolution())}" } ?: "") + (if (startMs > 0) " · from ${fmtTime(startMs)}" else ""))
        if (w.vlc) startVlc(n, startMs, w) else startExo(n, startMs, soft = Feature.noVlc && !w.hw)  // 0.9.6: soft
    }

    fun load(n: Now, startMs: Long, label: String? = null) {
        // Mid-playback switch (audio language / source / quality): freeze the last frame and continue from the same second.
        if (firstFrame) {
            switching = true
            switchLabel = label
            videoView?.let { vv -> captureFrame(vv, full = !BuildConfig.IS_TV) { bmp -> if (switching) frozen = bmp; if (bmp == null && BuildConfig.IS_TV) PlayTiming.late("TV: couldn't copy the picture — the last frame stays on the screen instead") } }
        }
        StreamHeaders.active = StreamHeaders.forUrl(n.url)
        resumeAt = startMs
        // 0.9.40: the old file's audio tracks are forgotten now. Until the new ones came, the room's language was set on
        // the OLD tracks and counted as done, and the new file started in this phone's own language.
        if (firstFrame) tracks = Tracks.EMPTY
        ways = waysFor(n.url, engine, big = cachingFor(itemFor(n.url)) > 1000, manifest = StreamType.mimeFor(n.url, itemFor(n.url)?.fileName()) != null,
            plugin = itemFor(n.url)?.let { it.addonName.startsWith("CloudStream · ") || it.addonName.startsWith("Nuvio · ") } ?: vm.pluginMode())
        wayIdx = 0
        midRetries = 0
        // A link that doesn't show its type: one quick look first (DASH / HLS manifests behind proxy links).
        if (StreamType.needsProbe(n.url, itemFor(n.url)?.fileName())) {
            val seq = ++probeSeq[0]
            now = n
            scope.launch {
                val mime = withContext(Dispatchers.IO) { StreamType.probe(n.url) }
                if (seq != probeSeq[0]) return@launch // another link was picked meanwhile
                if (mime.isNotEmpty()) ways = waysFor(n.url, engine, big = cachingFor(itemFor(n.url)) > 1000, manifest = true, plugin = vm.pluginMode())
                startWay(n, startMs)
            }
        } else {
            probeSeq[0]++
            startWay(n, startMs)
        }
    }

    nameOf = { u -> itemFor(u)?.fileName() }
    vlcJump = { ms ->
        // 0.9.6 (noVlc): no VLC to reopen in: the player stays where it is (the copy is already marked "can't jump").
        if (Feature.noVlc) PlayTiming.late("jump to ${fmtTime(ms)}: no VLC in this build — staying on this copy")
        else now?.let { n ->
            ways = listOf(Way(true, true, StreamHeaders.forUrl(n.url).keys.any { !it.equals("User-Agent", true) && !it.equals("Referer", true) }), Way(true, false, false))
            wayIdx = 0
            if (firstFrame) { switching = true; videoView?.let { vv -> captureFrame(vv, full = true) { bmp -> if (switching) frozen = bmp } } }
            resumeAt = ms
            startWay(n, ms)
        }
    }
    seekableJump = jump@{ ms ->
        if (BuildConfig.IS_TV) return@jump false
        val n = now ?: return@jump false
        val cur = itemFor(n.url)
        val curRes = cur?.effectiveRes() ?: 0
        val curLang = cur?.let { vm.langRank(it) } ?: Int.MAX_VALUE
        // Same language or better; streaming playlists first (they always jump), then the closest quality, then rank.
        val pick = (candidates + known + quickList).distinctBy { it.stream.url }.filter { c ->
            val u = c.stream.url ?: return@filter false
            u != n.url && u !in tried && !Ranker.knownUnseekable(c) && !Ranker.isDead(c) && !c.unplayableHere() &&
                !(HdrRule.banned(vm) && (HdrRule.named(c) || u in hdrBlocked)) && (cur == null || vm.langRank(c) <= curLang) && langKeeps(c)
        }.sortedWith(compareBy<StreamItem>({ if (it.isPlaylist()) 0 else 1 }, { kotlin.math.abs(Ranker.tier(it.effectiveRes()) - Ranker.tier(curRes)) },
            { HostStats.penalty(it.stream.url.orEmpty()) }).thenByDescending { Ranker.score(it) }).firstOrNull() ?: return@jump false
        PlayTiming.late("jump to ${fmtTime(ms)}: this file has no index our player can read — moving quietly to ${Public.streamName(pick)} at that second")
        val addonSubs = n.subs.filter { sub -> pick.stream.subtitles.orEmpty().none { it.url == sub.url } }
        load(Now(pick.stream.url!!, pick.stream.subtitles.orEmpty() + addonSubs, pick.stream.name ?: pick.addonName, pick.addonName), ms)
        true
    }
    /** Subtitles of a new stream plus the ones already loaded (from the subtitle addons), without duplicates. */
    fun withSubs(st: StreamItem, old: List<Subtitle>): List<Subtitle> =
        st.stream.subtitles.orEmpty() + old.filter { s -> st.stream.subtitles.orEmpty().none { it.url == s.url } }

    // Remember per title: this title's own subtitle and audio choices apply while it plays.
    DisposableEffect(p.key) { vm.titleScope = p.key.substringBefore(':').takeIf { it.isNotBlank() }; onDispose { vm.titleScope = null } }
    // ───── Watch together: follow the room (play / pause / seek / video), share this player's state ─────
    DisposableEffect(Unit) {
        Together.provider = { roomState(isPlayingNow()) }
        Together.myName = vm.current.value?.name ?: Cloud.user.value?.email?.substringBefore('@') ?: ""
        onDispose { Together.provider = null; Together.playerGone() }
    }
    // The room ended (its creator left): this video closes too.
    LaunchedEffect(Unit) { Together.ended.collect { onBack() } }
    // Offline Watch Together (same Wi-Fi / hotspot): follow the other phone, and report our state every 2 s.
    LaunchedEffect(Unit) {
        OfflineTogether.remote.collect { c ->
            if (kotlin.math.abs(curPos() - c.posMs) > 1500) seekAbs(c.posMs)
            if (c.playing && !isPlayingNow()) playNow() else if (!c.playing && isPlayingNow()) pauseNow()
        }
    }
    LaunchedEffect(Unit) {
        while (true) { delay(2000); if (OfflineTogether.role.value != "off" && firstFrame) OfflineTogether.local(isPlayingNow(), curPos(), user = false) }
    }
    // A planned watch ("Watch now" or its reminder): once the picture is up, the room starts by itself and everyone in
    // the plan is told you're waiting.
    LaunchedEffect(firstFrame) {
        if (!firstFrame || BuildConfig.IS_TV || Social.hostPlan == null || Together.active()) return@LaunchedEffect
        delay(800)
        val err = Together.create(roomState(isPlayingNow()))
        if (err == null) Together.code.value?.let { Social.planRoomStarted(it); Snack.show("Room started · your friends are told you're waiting") }
        else { Social.hostPlan = null; Snack.show(err) }
    }
    // 0.9.65: a friend in a call opened this film on this phone: it becomes Watch together.
    val drivenBy by XcControl.by.collectAsState()
    LaunchedEffect(firstFrame, drivenBy) { if (firstFrame && drivenBy != null && !BuildConfig.IS_TV && !Together.active() && type != "music") XcControl.toWatch { roomState(isPlayingNow()) } }
    var appliedRev by remember { mutableLongStateOf(Together.remote.value?.rev ?: 0L) }
    /** 0.9.9: bumps when the room's state arrives (the room-language step below follows it). */
    var roomRev by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        Together.remote.collect { st ->
            if (st != null) roomRev = st.rev
            if (st == null || st.by == Together.me || st.rev <= appliedRev || !st.url.startsWith("http")) return@collect
            appliedRev = st.rev
            StreamHeaders.fromRoom(st.url, st.hdr)   // 0.9.48: the page address some servers want with their link
            val expected = Together.expected(st)
            when {
                // The room moved to another title: open it here too.
                st.key.isNotBlank() && st.key != p.key -> onReplace(Screen.Player(st.title, st.url, emptyList(), key = st.key, image = st.image, resumeMs = expected, type = st.type))
                // Same title, another link (source / quality changed): switch to it at the same second.
                // 0.9.40: …unless this phone just failed to open it (it was reloaded every 2 s): the same film goes on here
                // from another copy in the room's language.
                st.url != now?.url && st.url != roomBad -> load(Now(st.url, now?.subs.orEmpty(), "Watch together", null), expected, "Watch together")
                else -> {
                    Together.applying = true
                    try {
                        // Pause: everyone on the same frame. Play: small gaps are closed quietly (below), big ones jump.
                        if (!st.playing) { if (kotlin.math.abs(curPos() - expected) > 80) seekAbs(expected); pauseNow() }
                        // 0.9.15: a jump lands where the room WILL be once this phone has loaded there (learned lead).
                        else { if (kotlin.math.abs(curPos() - expected) > 1000) { seekAbs(expected + Together.seekLead); Together.leadCheckAt = SystemClock.elapsedRealtime() }; playNow() }
                    } finally { Together.applying = false }
                }
            }
        }
    }
    // 0.9.9: the room carries the host's audio language. A guest selects that track in whatever copy plays (once per
    // copy, so a language you pick by hand afterwards stays); the host's language change goes out at once.
    var langDoneFor by remember { mutableStateOf("") }
    LaunchedEffect(tracks, roomRev, firstFrame) {
        if (usingVlc || !firstFrame || !Together.active()) return@LaunchedEffect
        val st = Together.remote.value ?: return@LaunchedEffect
        val mine = audioLangNow()
        if (Together.isHost) {
            if (st.url != now?.url || (mine ?: "") == st.lang && audioIdxNow() == st.aidx) return@LaunchedEffect
            // Someone else just changed something: let it settle first (as the host's 2 s clock does).
            if (st.by != Together.me) delay(2600)
            val r = Together.remote.value
            if (r != null && r.url == now?.url && ((audioLangNow() ?: "") != r.lang || audioIdxNow() != r.aidx)) Together.local(roomState(isPlayingNow()))
            return@LaunchedEffect
        }
        val want = st.lang.ifBlank { null }
        if (want == null && st.aidx < 0) return@LaunchedEffect
        val u = now?.url ?: return@LaunchedEffect
        val key = "$u|$want|${st.aidx}"
        if (langDoneFor == key || tracks.isEmpty) return@LaunchedEffect
        val all = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }.flatMap { g -> (0 until g.length).map { g to it } }
        if (all.isEmpty()) return@LaunchedEffect   // audio tracks not known yet: try again when they are
        // Same file as the host: its track number is exact. Another copy: by language.
        val byIdx = if (st.url == u && st.aidx in all.indices) all[st.aidx].takeIf { (g, i) -> g.isTrackSupported(i) && (want == null || roomLangCode(g.getTrackFormat(i)).let { c -> c == null || c == want }) } else null
        val hit = byIdx ?: want?.let { w -> all.firstOrNull { (g, i) -> g.isTrackSupported(i) && roomLangCode(g.getTrackFormat(i)) == w } }
        langDoneFor = key
        if (hit == null) { ActLog.add("TOGETHER", "room language $want: not in this copy (playing ${mine ?: "?"}, ${all.size} audio tracks: ${all.joinToString { (g, i) -> roomLangCode(g.getTrackFormat(i)) ?: "?" }})"); return@LaunchedEffect }
        if (hit.first.isTrackSelected(hit.second)) return@LaunchedEffect
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false).setOverrideForType(TrackSelectionOverride(hit.first.mediaTrackGroup, hit.second))
            .setPreferredAudioLanguage(want).build()
        ActLog.add("TOGETHER", "room language: $want (track ${st.aidx}, was ${mine ?: "?"})")
    }
    // Watch together, while playing: closer than 0.15 s to the room = fine; up to 1.5 s off = play 5 % faster / slower
    // for a moment (not noticeable); more = jump. Someone buffering: everyone waits, then starts together.
    val roomNow by Together.code.collectAsState()
    val waitingFor by Together.waitingFor.collectAsState()
    var waitEnded by remember { mutableLongStateOf(0L) }
    LaunchedEffect(roomNow, firstFrame) {
        if (roomNow == null || !firstFrame) return@LaunchedEffect
        var nudged = false
        try {
            // 0.9.15: every 0.4 s (was 1 s); within 60 ms = fine; up to 1 s = up to 12 % faster / slower (more the
            // further off, unnoticeable for a few seconds); more = jump, landing ahead by the time this phone needs
            // to load (learned from the last jumps).
            while (isActive) {
                delay(400)
                val st = Together.remote.value
                val skip = st == null || Together.isHost || !st.playing || st.url != now?.url || !isPlayingNow() || buffering ||
                    Together.waitingFor.value != null || SystemClock.elapsedRealtime() - waitEnded < 1500 || Together.buf.value.isNotEmpty()
                if (skip) { if (nudged) { setRate(speed); nudged = false }; continue }
                val exp = Together.expected(st!!)
                val gap = curPos() - exp
                // After a jump: how far off it landed teaches the next jump's lead.
                if (Together.leadCheckAt > 0 && SystemClock.elapsedRealtime() - Together.leadCheckAt > 1200) { Together.learnLead(gap); Together.leadCheckAt = 0 }
                when {
                    kotlin.math.abs(gap) > 1000 -> { Together.applying = true; try { seekAbs(exp + Together.seekLead) } finally { Together.applying = false }
                        Together.leadCheckAt = SystemClock.elapsedRealtime(); if (nudged) { setRate(speed); nudged = false } }
                    kotlin.math.abs(gap) > 60 -> { val k = (kotlin.math.abs(gap) / 1000f * 0.12f).coerceIn(0.03f, 0.12f); setRate(speed * if (gap > 0) 1f - k else 1f + k); nudged = true }
                    nudged -> { setRate(speed); nudged = false }
                }
            }
        } finally { if (nudged) setRate(speed) }
    }
    // This phone buffering for a moment: the room is told (the others wait for it after 1.5 s).
    LaunchedEffect(buffering, firstFrame, roomNow) {
        if (roomNow == null) return@LaunchedEffect
        if (buffering && firstFrame) { delay(700); Together.setBuffering(true) } else Together.setBuffering(false)
    }
    var heldForWait by remember { mutableStateOf(false) }
    LaunchedEffect(waitingFor) {
        if (roomNow == null) return@LaunchedEffect
        if (waitingFor != null) {
            if (isPlayingNow() || player.playWhenReady) {
                heldForWait = true
                // The host pauses the room (everyone stops on its frame); the others only hold here.
                if (Together.isHost) pauseNow() else { Together.applying = true; try { pauseNow() } finally { Together.applying = false } }
            }
        } else if (heldForWait) {
            heldForWait = false; waitEnded = SystemClock.elapsedRealtime()
            if (Together.isHost) { playNow(); Together.local(roomState(true)) }
            else if (Together.remote.value?.playing != false) { Together.applying = true; try { playNow() } finally { Together.applying = false } }
        }
    }
    // A friend talks: the movie gets quieter for a moment (Watch together › Audio › Lower the movie…).
    val talkingNow by Call.talking.collectAsState()
    val duckOn by Call.duckOn.collectAsState()
    val hearOn by Call.hearOn.collectAsState()
    LaunchedEffect(talkingNow.isNotEmpty() && duckOn && hearOn && roomNow != null, usingVlc) {
        val target = duckTarget()
        if (!usingVlc) { val from = player.volume; repeat(6) { i -> player.volume = from + (target - from) * (i + 1) / 6f; delay(40) } }
        else vlc?.let { v -> runCatching { v.volumeScale(target) } }
    }

    // Booster (Settings › Playback › Parallel download): while a big file plays, the part 10–40 s ahead of what is
    // loaded is fetched in 3 pieces at once into the saved video, so the player finds it there (smoother 4K).
    LaunchedEffect(firstFrame, now?.url, usingVlc) {
        val u = now?.url ?: return@LaunchedEffect
        if (!firstFrame || usingVlc || BuildConfig.IS_TV || !StreamCache.parallel || !u.startsWith("http") || isPlaylistLink(itemFor(u), u)) return@LaunchedEffect
        val size = StreamCache.sizes[u] ?: withContext(Dispatchers.IO) { StreamCache.probe(u) }.size.takeIf { it > 0 } ?: return@LaunchedEffect
        if (size < 60L * 1024 * 1024) return@LaunchedEffect
        var boostedTo = 0L
        val began = SystemClock.elapsedRealtime()
        // 0.9.7 (dataDiet): background saving follows BgSaveGuard: stops when the copy / quality changes, never more than
        // ~3 min ahead of the play position, paced to ~2× the file's bitrate, one connection (parts only at a start).
        val qKey0 = runCatching { player.videoFormat?.height?.toString() }.getOrNull()
        val guard = if (Feature.dataDiet) BgSaveGuard(qKey0.orEmpty(), u) else null
        while (isActive) {
            delay(3_000)
            val d = curDur()
            if (d <= 0 || !isPlayingNow()) continue
            val perMs = size.toDouble() / d
            val aheadMs = curBuffered() - curPos()
            // 0.9.54: it can't keep up: the player's own loading takes many connections (MultiSource).
            if (aheadMs < 12_000 && SystemClock.elapsedRealtime() - began > 6_000 && curBuffered() < d - 20_000) { MultiSource.need(u, "${aheadMs / 1000} s loaded"); continue }
            if (size < 400L * 1024 * 1024) continue
            val from = ((curBuffered() + 10_000) * perMs).toLong().coerceAtLeast(boostedTo)
            if (from >= size) break
            // Only when the player is less than ~40 s from it (no point fetching far ahead).
            if (from - (curBuffered() * perMs).toLong() > (40_000 * perMs).toLong()) continue
            val len = minOf((30_000 * perMs).toLong(), 64L * 1024 * 1024, size - from)
            if (len < 1024 * 1024) continue
            if (guard != null) {
                val qNow = runCatching { player.videoFormat?.height?.toString() }.getOrNull() ?: qKey0
                if (guard.mustStop(qNow.orEmpty(), now?.url)) { ActLog.add("DATA", "background saving stopped (copy or quality changed)"); break }
                if (!guard.aheadAllowed(((from + len) / perMs).toLong(), curPos())) continue
            }
            val t1 = SystemClock.elapsedRealtime()
            StreamCache.saveParts(ctx, u, from, len, guard?.partsFor(false, 3) ?: 3, null) { }
            boostedTo = from + len
            if (guard != null) { DataDiet.addBackground(len); guard.pace(len, SystemClock.elapsedRealtime() - t1, (size * 8_000.0 / d).toLong()) }
        }
    }

    // A new link started here (you picked another source / quality): the room follows.
    var sharedUrl by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(firstFrame, now?.url) {
        val u = now?.url ?: return@LaunchedEffect
        // 0.9.40: a copy a guest's phone fell back to stays on that phone.
        if (Together.active() && !Together.isHost && u != handUrl) { sharedUrl = u; return@LaunchedEffect }
        if (firstFrame && u != sharedUrl) { val first = sharedUrl == null; sharedUrl = u; if (!first) Together.local(roomState(isPlayingNow())) }
    }

    /** Other links still to try for this title? */
    fun hasMoreLinks(): Boolean = candidates.any { it.stream.url != null && it.stream.url.orEmpty() !in tried && it.stream.url != now?.url && fileId(it.stream.url!!) !in badFiles }
    fun okNext(it: StreamItem) = it.stream.url != null && it.stream.url.orEmpty() !in tried && it.stream.url != now?.url && fileId(it.stream.url!!) !in badFiles && it.addonName !in wrongAddons
    fun hostOk(it: StreamItem) = Ranker.hostKey(it.stream.url.orEmpty()) !in skipHosts
    /** Other links on servers that haven't refused / stayed silent in this play? */
    fun hasOtherServers(): Boolean = candidates.any { okNext(it) && hostOk(it) }
    // Late links: the link being opened has shown nothing for 2.5 s and a better-ranked link has arrived since: if that one
    // delivers real video at once, it takes over (once per play).
    var lateRaced by remember { mutableStateOf(false) }
    LaunchedEffect(candidates.size, firstFrame) {
        if (firstFrame || lateRaced || usingVlc) return@LaunchedEffect
        val cur = now ?: return@LaunchedEffect
        val since = SystemClock.elapsedRealtime() - loadStartedAt
        if (loadStartedAt == 0L) return@LaunchedEffect
        if (since < 2_500) delay(2_500 - since)
        if (firstFrame || now?.url != cur.url || player.bufferedPosition > 0) return@LaunchedEffect
        val curItem = itemFor(cur.url)
        val ranked = vm.rankedCandidates(candidates + listOfNotNull(curItem), quality, quickOnly = false)
        val best = ranked.firstOrNull { okNext(it) && hostOk(it) } ?: return@LaunchedEffect
        if (curItem != null && ranked.indexOf(curItem) in 0 until ranked.indexOf(best)) return@LaunchedEffect
        // Never trade a 4K / 1080p link that's still loading for a lower-quality one just because it answered faster.
        if (curItem != null && best.effectiveRes() < curItem.effectiveRes()) return@LaunchedEffect
        lateRaced = true
        val ok = withContext(Dispatchers.IO) { StreamCache.firstBytes(best.stream.url!!, 128 * 1024) } || isPlaylistLink(best, best.stream.url!!)
        if (ok && !firstFrame && now?.url == cur.url) {
            PlayTiming.mark("a better link arrived and sent video first: switching")
            candidates = candidates.filter { it !== best }
            load(Now(best.stream.url!!, withSubs(best, cur.subs), best.stream.name ?: best.addonName, best.addonName), resumeAt)
        }
    }
    // ───── 0.9.69 (from Xstream 0.8.16, phone): links that arrive after the start (MovieBox can take 30–55 s) join Other streams
    // and the backups. Only adds to the lists — nothing switches here. ─────
    LaunchedEffect(firstFrame, p.key) {
        if (!firstFrame || BuildConfig.IS_TV) return@LaunchedEffect
        fun merge(l: List<StreamItem>, from: String) {
            val add = l.filter { it.stream.url != null && known.none { k -> k.stream.url == it.stream.url } }
            if (add.isEmpty()) return
            known = known + add
            ActLog.add("PLAY", "${add.size} late link(s) added from $from: " + add.map { it.addonName }.distinct().joinToString())
        }
        var t = 0
        while (isActive && t < 120) {
            delay(4_000); t += 4
            Prepare.state.value?.takeIf { it.key == p.key }?.list?.let { merge(it, "the title page") }
            if (t == 40) withTimeoutOrNull(25_000) { runCatching { vm.allStreams(type, p.key) }.getOrNull() }?.let { merge(it, "a fresh look") }
        }
    }

    // ───── 0.9.69 (from Xstream 0.8.12/0.8.13, phone): a start with a single link (resume, remembered, prepared) gets backups
    // after 6 s (sooner took speed from the link that was starting). ─────
    LaunchedEffect(p.key) {
        if (BuildConfig.IS_TV || p.find) return@LaunchedEffect
        delay(6_000)
        if (firstFrame || known.count { it.stream.url != null } > 1 || candidates.isNotEmpty()) return@LaunchedEffect
        PlayTiming.late("only one link — getting backups")
        val fresh = withTimeoutOrNull(20_000) { runCatching { vm.allStreams(type, p.key) }.getOrNull() }.orEmpty().filter { it.stream.url != null }
        if (fresh.isEmpty()) return@LaunchedEffect
        known = (known + fresh).distinctBy { it.stream.url }
        if (!firstFrame && candidates.isEmpty()) candidates = fresh.filter { it.stream.url != now?.url && it.stream.url !in tried }
        PlayTiming.late("backups ready: ${fresh.size} links")
    }

    // The next links' types (DASH / HLS / plain file) are looked up quietly ahead of time, so a switch never waits for it.
    LaunchedEffect(candidates) {
        delay(1_500)
        vm.rankedCandidates(candidates, quality, quickOnly = false).take(3).forEach { c ->
            val u = c.stream.url ?: return@forEach
            if (StreamType.needsProbe(u, c.fileName())) launch(Dispatchers.IO) { StreamType.probe(u) }
        }
    }

    /** 0.9.69 (from Xstream 0.8.9): set below — every link failed after the picture was shown: wait for the internet, then try them all again. */
    var keepTrying: (Now?, Long, String) -> Unit = { _, _, _ -> }
    /** 0.9.69 (from Xstream 0.8.10): quiet fresh look-ups before the picture (a resumed / remembered link that expired). */
    var autoFinds by remember(p.key) { mutableIntStateOf(0) }
    val secondTry = remember(p.key) { HashSet<String>() }
    /** No more ways for this link: the next source; in Quick Start, then every other addon's files; else the error. */
    fun tryNextSource(n: Now?, start: Long, code: String, quiet: Boolean = false) {
        // 0.9.83: a playlist from Vidly / BingeAPI (or any fast one that played before) gets a second try before the next source.
        if (!BuildConfig.IS_TV && n != null && !usingVlc && code != "WRONG_TITLE" && code != "NO_LANGUAGE" && itemFor(n.url)?.let { SrcOrder.fastHls(it) && (MultiAsk.isFav(it) || Ranker.score(it) > 0) } == true && secondTry.add(n.url)) {
            PlayTiming.mark("$code: the same playlist once more")
            scope.launch { delay(900); if (now?.url == n.url) load(n, start) }
            return
        }
        // This link failed every way: count it for its provider group (twice in a row = under observation).
        // 0.9.2: …but not pixeldrain's 403 (its "too fast" limit: the server is busy, the group isn't bad).
        n?.takeIf { !(code.contains("403") && isPixeldrain(it.url)) }?.let { nn -> val it0 = itemFor(nn.url); if (code != "NO_LANGUAGE") SrcMemo.note(it0, null); scope.launch { Ranker.recordFail(it0, code) } }
        // The best remaining link by the Source Test ranking (dead and keeps-failing groups last resort only):
        // links that already sent video in the race first, then servers that haven't failed in this play, then the rest.
        // …never the same file again through another link (e.g. a re-signed storage link) after it failed to open.
        val ranked0 = vm.rankedCandidates(candidates, quality, quickOnly = false)
        if (n != null && Together.active() && !Together.isHost && n.url == Together.remote.value?.url) {
            // 0.9.48: the host is told and shares a link that opens for everyone; this phone looks by itself only after 12 s.
            if (roomBad != n.url && roomAsks < 3) {
                roomBad = n.url; roomAsks++
                Together.refuse(n.url); status = "Asking the host for a link that works for everyone…"
                ActLog.add("TOGETHER", "the room's link doesn't open on this phone ($code) · asked the host for another")
                scope.launch { delay(12_000); if (isActive && now?.url == n.url) tryNextSource(n, start, code, quiet) }
                return
            }
            roomBad = n.url; ActLog.add("TOGETHER", "the room's link doesn't open on this phone ($code) · looking for the same language (${lockLang() ?: "?"})")
        }
        // 0.9.40: strictly the same language: copies that name it first, then copies that don't say; never another one.
        val ranked = ranked0.filter { langFit(it) != LangLock.Fit.NO }.sortedBy { if (langFit(it) == LangLock.Fit.YES) 0 else 1 }
        val next = ranked.firstOrNull { okNext(it) && hostOk(it) && it.stream.url in StreamCache.warm }
            ?: ranked.firstOrNull { okNext(it) && hostOk(it) }
            ?: ranked.firstOrNull { okNext(it) }
            ?: candidates.firstOrNull { okNext(it) && langFit(it) != LangLock.Fit.NO }
        when {
            next != null -> {
                candidates = candidates.filter { it !== next && it.stream.url.orEmpty() !in tried }
                // Before the first picture this happens quietly (only the loading screen shows); mid-film a short note.
                if (firstFrame && !quiet) Snack.show("That source stopped — continuing on another one")
                load(Now(next.stream.url!!, withSubs(next, n?.subs.orEmpty()), next.stream.name ?: next.addonName, next.addonName), start)
            }
            // Quick Start ran out of files: carry on with every other addon's files before giving up.
            p.quick && !extendedAll -> {
                extendedAll = true
                recovering = true
                // Turbo: plugin links expire (a few minutes); ask again instead of reusing the remembered ones.
                if (vm.pluginMode()) forgetStreams(p.key)
                scope.launch {
                    val more = withTimeoutOrNull(20_000) { runCatching { vm.allStreams(type, p.key) }.getOrNull() }.orEmpty()
                        .filter { it.stream.url != null && it.stream.url.orEmpty() !in tried && it.stream.url != n?.url }
                    recovering = false
                    if (!isActive || now?.url != n?.url) return@launch // left the player, or something else was chosen meanwhile
                    if (more.isNotEmpty()) {
                        known = (known + more).distinctBy { it.stream.url }
                        candidates = (candidates + more).distinctBy { it.stream.url }
                    }
                    tryNextSource(n, start, code)
                }
            }
            !BuildConfig.IS_TV && sawPicture -> keepTrying(n, start, code)
            // Before the picture (a resumed / remembered link that expired): fresh links are looked up quietly —
            // the loading screen stays, never "Find another source" at once.
            !BuildConfig.IS_TV && autoFinds < 3 -> {
                autoFinds++
                forgetStreams(p.key); vm.forgetLink(p.key); switching = false; frozen = null
                PlayTiming.mark("nothing played ($code) — looking for fresh links quietly ($autoFinds)")
                status = "Finding stream source"
                findRequest = if (findRequest < 1) 2 else findRequest + 1
            }
            else -> { forgetStreams(p.key); switching = false; frozen = null; failure = lockLang()?.let { l -> langName(l) }?.let { "No copy in ${langLabel(it)} plays right now. Try again, or pick another language in Sources." } ?: "Couldn't play this right now. Try again, or pick a source." ; PlayTiming.mark("nothing played ($code)")
                // 0.9.6 (noVlc): the very last resort — the VLC app, if installed, gets the best header-free link (never our
                // 127.0.0.1 relay). The "couldn't play" screen stays behind it.
                if (Feature.noVlc) {
                    val urls = (listOfNotNull(n?.url) + vm.rankedCandidates(known, quality, quickOnly = false).mapNotNull { it.stream.url }).distinct()
                    VlcApp.handOffFirst(ctx, urls, p.title, start)
                }
            }
        }
    }
    var retryRound by remember { mutableIntStateOf(0) }
    keepTrying = { n, start, code ->
        switching = true
        val round = ++retryRound
        PlayTiming.mark("every link failed after the picture ($code) — holding the frame, round $round")
        scope.launch {
            val cm = ctx.getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
            fun online(): Boolean = runCatching {
                val nw = cm?.activeNetwork ?: return@runCatching false
                val c = cm.getNetworkCapabilities(nw) ?: return@runCatching false
                c.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) && c.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            }.getOrDefault(true)
            var waited = 0L
            while (isActive && !online() && waited < 120_000) { delay(1_500); waited += 1_500 }
            if (waited > 0) { PlayTiming.mark("internet back after ${waited / 1000} s — continuing"); delay(800) }
            else delay((1_500L * round).coerceAtMost(12_000))
            if (!isActive || round != retryRound || (firstFrame && !switching)) return@launch
            if (round == 3) lockLang()?.let { l -> langName(l) }?.let { Snack.show("No other copy in ${langLabel(it)} yet. Trying again. You can pick another language in Sources") }
            tried.clear(); badFiles.clear(); skipHosts.clear(); silentCount.clear()
            refreshedOnce = false; midRetries = 0; extendedAll = false
            // Every third round (or nothing left): ask the sources again — links expire.
            if (round % 3 == 0 || known.isEmpty()) {
                forgetStreams(p.key)
                val fresh = withTimeoutOrNull(20_000) { runCatching { vm.allStreams(type, p.key) }.getOrNull() }.orEmpty().filter { it.stream.url != null }
                if (fresh.isNotEmpty()) known = (fresh + known).distinctBy { it.stream.url }
            }
            if (!isActive || round != retryRound) return@launch
            candidates = known.filter { it.stream.url != null && it.stream.url != n?.url }
            if (n != null && round % 2 == 1) load(n, start) else tryNextSource(n, start, code)
        }
    }

    /** Same link another way (software decoding, header relay, other engine) — quietly; then the next source. */
    fun tryOtherWays(n: Now?, start: Long, code: String) {
        // 0.9.6 (noVlc): a network failure (IO_*: HTTP error, timeout, dead host) can't be fixed by decoding differently:
        // the "FFmpeg video" way is skipped (it would only repeat the slow failure).
        var skip = 0
        if (Feature.noVlc && code.startsWith("IO_")) while (ways.getOrNull(wayIdx + 1 + skip)?.let { !it.vlc && !it.hw } == true) skip++
        if (skip > 0) PlayTiming.mark("network error ($code) — FFmpeg video way skipped")
        if (n != null && wayIdx + 1 + skip < ways.size) {
            wayIdx += 1 + skip
            if (wayIdx == 1 && firstFrame) Snack.show("Trying another way to play this file…")
            resumeAt = start
            startWay(n, start)
        } else tryNextSource(n, start, code)
    }

    /**
     * The server refused the link (e.g. HTTP 403 — provider links expire): look the title up again, without the cache,
     * and return the same file's fresh link (same addon and name; else same quality and language). Null if there is none.
     */
    suspend fun refreshedLink(n: Now, code: String): Now? {
        if (!code.contains("HTTP")) {
            // VLC doesn't say why it failed: ask the server.
            val probe = PlaybackLog.probe(n.url)
            if (!Regex("HTTP 4\\d\\d").containsMatchIn(probe)) return null
        }
        refreshedOnce = true
        val old = itemFor(n.url)
        val quickScope = p.quick && (old == null || vm.isQuick(old))
        forgetStreams(p.key); vm.forgetLink(p.key); NextUp.clear(p.key)
        val fresh = withTimeoutOrNull(15_000) {
            runCatching { if (quickScope) vm.quickStreams(type, p.key) else vm.allStreams(type, p.key) }.getOrNull()
        }.orEmpty().filter { it.stream.url != null && it.stream.url.orEmpty() !in tried }
        if (fresh.isEmpty()) return null
        fun txt(s: StreamItem) = listOfNotNull(s.stream.name, s.stream.title, s.stream.description, s.stream.behaviorHints?.filename).joinToString("\n")
        val match = old?.let { o -> fresh.firstOrNull { it.addonName == o.addonName && txt(it) == txt(o) } }
            ?: old?.let { o -> fresh.firstOrNull { it.addonName == o.addonName && it.resolution() == o.resolution() && vm.langRank(it) == vm.langRank(o) } }
            ?: old?.let { o -> fresh.firstOrNull { it.resolution() == o.resolution() && vm.langRank(it) == vm.langRank(o) } }
            ?: fresh.firstOrNull { it.addonName == n.addon && it.stream.name == n.source && langFit(it) != LangLock.Fit.NO }
            ?: return null
        known = (fresh + known).distinctBy { it.stream.url }
        if (quickScope) quickList = fresh
        val rest = fresh.filter { it !== match }
        candidates = if (quickScope) rest.filter { vm.isQuick(it) }.sortedBy { vm.langRank(it) } else rest
        return Now(match.stream.url!!, withSubs(match, n.subs), match.stream.name ?: match.addonName, match.addonName)
    }

    /** A link failed: reload it after a blip, refresh a refused link once, try it another way, then the next source, else show the error. */
    /** Set below (needs switchTo): the upgraded HD file failed → back to MovieBox. */
    var backToMovieBox: (String) -> Boolean = { false }
    onEngineError = { code ->
        PlayTiming.mark("error: $code")
        if (!backToMovieBox(code)) {
        val n = now
        val start = keepPos()
        if (n != null) {
            tried += n.url
            val w = ways.getOrNull(wayIdx)
            val title = p.title
            scope.launch { PlaybackLog.add(ctx, "$title · ${n.addon ?: "?"} · ${w?.label() ?: "?"} · $code · ${PlaybackLog.probe(n.url)}") }
        }
        if (n != null && vm.lastLink(p.key)?.url == n.url) vm.forgetLink(p.key)
        if (n != null && NextUp.url == n.url) NextUp.clear()
        val refused = code.contains("HTTP") || (code == "VLC_ERROR" && wayIdx == 0)
        // TV 0.9.14: a link the server refuses (403 — an expired saved link) is never tried again in this play, not even
        // with VLC; the other links found are raced at once (Ratatouille waited 147 s on an expired saved link).
        if (n != null && !firstFrame && code.contains("HTTP")) { // 0.9.68: phone too
             tried += n.url; badFiles += fileId(n.url); vm.forgetLink(p.key) }
        // Learn from it: a refusal, or a link that sent nothing at all, counts against its server; one refusal (or two
        // silent links) and the server's other links go last for the rest of this play.
        if (n != null && !firstFrame && n.url.startsWith("http")) {
            val silent = code == "TIMEOUT" && tracks.isEmpty && !usingVlc && player.bufferedPosition <= 0L
            // The Live server is slow to start, never "failing" for that (its links would get only 3.5 s next time).
            if ((code.contains("HTTP") || silent) && !n.url.startsWith("http://127.0.0.1")) HostStats.noteFail(n.url)
            val hk = Ranker.hostKey(n.url)
            if (code.contains("HTTP")) skipHosts += hk
            if (silent) { val c = (silentCount[hk] ?: 0) + 1; silentCount[hk] = c; if (c >= 2) skipHosts += hk }
        }
        when {
            // A fresh link is already being looked up.
            recovering -> Unit
            // Broke while playing (network blip): reload the same link at the same second, twice at most.
            firstFrame && n != null && midRetries < 2 -> {
                midRetries++
                resumeAt = start
                startWay(n, start)
            }
            // Refused by the server: get a fresh link for the same file once, and continue from the same second.
            // (Only when no other server is waiting: another server is faster than a fresh link from one that refused.)
            n != null && refused && !refreshedOnce && n.url.startsWith("http") && !hasOtherServers() && !(BuildConfig.IS_TV && !firstFrame && code.contains("HTTP")) -> {
                recovering = true
                scope.launch {
                    val fresh = refreshedLink(n, code)
                    recovering = false
                    if (!isActive || now?.url != n.url) return@launch
                    if (fresh != null) load(fresh, start) else if (code.contains("HTTP")) tryNextSource(n, start, code) else tryOtherWays(n, start, code)
                }
            }
            // The server refused (403 / 428 / 5xx…) or the link stalls while other links are waiting: VLC can't fix a
            // refused link and a stuck one wastes time — straight to the next source.
            // 0.9.69 (from Xstream 0.8.12/13, phone): before the picture a TIMEOUT always goes to the next source / a quiet fresh
            // look-up — a link that sent nothing isn't tried other ways (that cost 20 s).
            n != null && !firstFrame && (code.contains("HTTP") || (code == "TIMEOUT" && (hasMoreLinks() || !BuildConfig.IS_TV))) -> {
                if (code.contains("400") || code.contains("404")) Ranker.markDeadUrl(n.url)
                tryNextSource(n, start, code)
            }
            // "Not a video file": if the server sent a web page, it's a dead link (no VLC either).
            n != null && !firstFrame && code.contains("PARSING_CONTAINER") -> {
                scope.launch {
                    val pr = StreamCache.probe(n.url)
                    if (!isActive || now?.url != n.url) return@launch
                    badFiles += fileId(n.url)
                    if (!pr.ok || pr.type?.startsWith("text/html", true) == true) {
                        // TV 0.8.7: a server that sent a web page instead of the video does the same for its other links of
                        // this title — they're all skipped (Stranger Things tried five of them, one after another).
                        if (BuildConfig.IS_TV && pr.type?.startsWith("text/html", true) == true) {
                            val h = hostOf(n.url)
                            val same = known.mapNotNull { it.stream.url }.filter { it != n.url && hostOf(it) == h }
                            same.forEach { u -> tried += u; badFiles += fileId(u) }
                            if (same.isNotEmpty()) PlayTiming.late("$h sends web pages, not videos — its ${same.size} other link(s) skipped")
                        }
                        if (Ranker.isDeadReason(pr.status, pr.type, n.url) || pr.type?.startsWith("text/html", true) == true) Ranker.markDeadUrl(n.url)
                        tryNextSource(n, start, code)
                    }
                    // A real file ExoPlayer can't read: other links first (VLC on it is slow); VLC only as the last resort.
                    else if (hasMoreLinks()) tryNextSource(n, start, code)
                    else tryOtherWays(n, start, code)
                }
            }
            else -> tryOtherWays(n, start, code)
        }
        }
        Unit
    }

    // A link that never starts (no error, no picture) counts as failed. With other links waiting: switched when nothing
    // has arrived after 6 s — but a link that is sending video (file opened / data loaded) gets up to 14 s. VLC: 8 s.
    // Nothing better to try: 30 s.
    LaunchedEffect(loadTick) {
        if (loadTick == 0) return@LaunchedEffect
        if (usingVlc) delay(8_000L)
        else if (hasMoreLinks()) {
            // How long this server may stay silent: 3.5 s for servers that keep failing, up to 10–12 s for good servers
            // that are slow to answer the first time (pixeldrain), 6 s otherwise (learned from real plays).
            val budget = HostStats.startBudgetMs(now?.url.orEmpty())
            delay(budget)
            var waited = budget
            while (waited < maxOf(14_000L, budget) && !firstFrame && (tracks.groups.isNotEmpty() || player.bufferedPosition > 0)) { delay(500); waited += 500 }
        } else delay(if (now?.url.orEmpty().startsWith("http://127.0.0.1")) (if (BuildConfig.IS_TV) 10_000L else 8_000L)
            else if (hasMoreLinks()) 12_000L else if (BuildConfig.IS_TV) 30_000L else 20_000L) // 0.9.69 phone: last link 20 s (Xstream 0.8.12)
        if (!firstFrame && failure == null && now != null && !recovering) onEngineError("TIMEOUT")
    }
    // The right title? As soon as a link's length is known (before the picture shows when it can be), it is compared
    // with the title's runtime (films) or the show's episode length (series). A copy far off is another title with the
    // same name (Friends on Prime 31 min vs 22, Deva, Purstream's 22-min "film"): dropped quietly, and nothing more
    // from that source is used for this title.
    // 0.9.76 (Xstream 0.8.17): memory every 5 s for the first 30 s of each video (phones), and every minute after: above
    // 85 % the picture memory is let go.
    LaunchedEffect(now?.url) {
        if (now == null || BuildConfig.IS_TV) return@LaunchedEffect
        val rt = Runtime.getRuntime()
        for (k in 1..6) {
            delay(5_000)
            val used = (rt.totalMemory() - rt.freeMemory()) / 1048576; val max = rt.maxMemory() / 1048576
            val nat = android.os.Debug.getNativeHeapAllocatedSize() / 1048576
            val pics = runCatching { coil.Coil.imageLoader(ctx).memoryCache?.size?.div(1048576) }.getOrNull() ?: 0
            ActLog.add("PLAY", "memory +${k * 5} s · app $used / $max MB · native $nat MB · players ${PlayerCount.alive()} · subtitles ${SubCap.lastKept} (${SubCap.lastDropped} left out) · relay ${Relay.open.get()} · pictures $pics MB")
        }
    }
    LaunchedEffect(Unit) {
        if (BuildConfig.IS_TV) return@LaunchedEffect
        val rt = Runtime.getRuntime()
        while (isActive) {
            delay(60_000)
            val used = (rt.totalMemory() - rt.freeMemory()) / 1048576; val max = rt.maxMemory() / 1048576
            if (used > max * 0.85) {
                runCatching { coil.Coil.imageLoader(ctx).memoryCache?.clear() }; System.gc()
                ActLog.add("PLAY", "memory high ($used / $max MB) — let go of pictures")
            }
        }
    }
    // 0.9.68: lengths of copies that looked wrong, per source. When two different sources agree on a length, the
    // episode info is what's wrong (Dhindora S2E1: every source 35 min vs 24 expected — every copy was rejected).
    val offLens = remember { mutableListOf<Pair<String, Double>>() }
    val trustedLen = remember { mutableStateOf<Double?>(null) }
    LaunchedEffect(now?.url) {
        val n = now ?: return@LaunchedEffect
        if (p.manual || userPicked || (type != "movie" && type != "series")) return@LaunchedEffect
        // 0.9.69 (from Xstream 0.8.12, phone): fake videos. The expected length comes from your saved progress first (no
        // waiting on addons), a file under 20 MB is never a film or an episode, and with no known length a very short copy
        // (< 5 min episode / < 30 min film) is a placeholder. TV keeps its own rule.
        if (!BuildConfig.IS_TV) {
            fun rejectFake(why: String) {
                val addon = itemFor(n.url)?.addonName ?: n.addon.orEmpty()
                PlayTiming.late("not this title? $why — next link")
                ActLog.add("SWITCH", "auto · wrong video ($why) · $addon · ${n.source} — skipped")
                Ranker.markDeadUrl(n.url)
                badFiles += fileId(n.url); tried += n.url
                vm.forgetLink(p.key)
                tryNextSource(n, if (firstFrame) keepPos() else resumeAt, "WRONG_TITLE", quiet = true)
            }
            if (n.url.startsWith("http") && !n.url.startsWith("http://127.0.0.1") && itemFor(n.url)?.isPlaylist() != true &&
                StreamType.mimeFor(n.url, itemFor(n.url)?.fileName()) != androidx.media3.common.MimeTypes.APPLICATION_M3U8) {
                val size = withTimeoutOrNull(4_000) { runCatching { StreamCache.probe(n.url).size }.getOrNull() } ?: -1L
                if (now?.url != n.url) return@LaunchedEffect
                if (size in 1 until Rules.int(Rules.CHECK_FAKE_MB) * 1024L * 1024) { ClipWatch.clip(n.url, p.key, "${size / 1024} KB"); rejectFake("file only ${size / 1024} KB"); return@LaunchedEffect }
            }
        }
        // 0.9.3: the length check can be switched off in the rules (on by default).
        if (!Rules.bool(Rules.CHECK_LENGTH)) return@LaunchedEffect
        val savedMs = if (BuildConfig.IS_TV) 0L else (vm.epProgress.value[p.key] ?: vm.progress.value.firstOrNull { it.key == p.key })?.durationMs ?: 0L
        val expMin0 = (if (savedMs > 5 * 60_000) (savedMs / 60_000).toInt() else null)
            ?: runtimeMinutes(p.meta?.runtime)
            ?: (if (BuildConfig.IS_TV) runCatching { runtimeMinutes(PluginSources.metaFor(type, p.key)?.runtime) }.getOrNull()
                else withTimeoutOrNull(3_000) { runCatching { runtimeMinutes(PluginSources.metaFor(type, p.key)?.runtime) }.getOrNull() })
        if (expMin0 == null && BuildConfig.IS_TV) return@LaunchedEffect
        var d = 0L
        val t0 = SystemClock.elapsedRealtime()
        while (SystemClock.elapsedRealtime() - t0 < 15_000) { if (now?.url != n.url) return@LaunchedEffect; d = curDur(); if (d > 0) break; delay(250) }
        if (d <= 0) return@LaunchedEffect
        val got = d / 60_000.0
        if (expMin0 == null) {
            // Phone: length unknown — anything under 5 min (episode) / 30 min (film) is not the real thing.
            if (got < (if (type == "series") 5.0 else 30.0)) {
                val addon = itemFor(n.url)?.addonName ?: n.addon.orEmpty()
                PlayTiming.late("not this title? only ${"%.0f".format(got)} min long — next link")
                ActLog.add("SWITCH", "auto · wrong video (only ${"%.0f".format(got)} min) · $addon · ${n.source} — skipped")
                Ranker.markDeadUrl(n.url); badFiles += fileId(n.url); tried += n.url; vm.forgetLink(p.key)
                tryNextSource(n, if (firstFrame) keepPos() else resumeAt, "WRONG_TITLE", quiet = true)
            }
            return@LaunchedEffect
        }
        val expMin = expMin0
        if (type == "movie" && expMin < 40) return@LaunchedEffect
        if (type == "series" && expMin < 10) return@LaunchedEffect
        val (lo, hi) = if (type == "movie") Rules.num(Rules.CHECK_MOVIE_MIN) to Rules.num(Rules.CHECK_MOVIE_MAX) else Rules.num(Rules.CHECK_SERIES_MIN) to Rules.num(Rules.CHECK_SERIES_MAX)
        val addon0 = itemFor(n.url)?.addonName ?: n.addon.orEmpty()
        trustedLen.value?.let { t -> if (kotlin.math.abs(got - t) <= 3.0) return@LaunchedEffect }
        if ((got < expMin * lo || got > expMin * hi) && !(type == "series" && longOpening(p.key, got, expMin))) {
            val agree = offLens.firstOrNull { (a, m) -> a != addon0 && kotlin.math.abs(m - got) <= 3.0 }
            if (agree != null) {
                trustedLen.value = got
                wrongAddons -= agree.first
                ActLog.add("SWITCH", "length check: ${agree.first} and $addon0 both ${"%.0f".format(got)} min (expected $expMin) — trusting the copies, not the episode info")
                return@LaunchedEffect
            }
            offLens += addon0 to got
            val addon = addon0
            PlayTiming.late("wrong title? this copy is ${"%.0f".format(got)} min, expected about $expMin min — next link")
            ActLog.add("SWITCH", "auto · wrong title (length ${"%.0f".format(got)} min vs $expMin) · $addon · ${n.source} — nothing more from it for this title")
            if (addon.isNotBlank()) wrongAddons += addon
            badFiles += fileId(n.url); tried += n.url
            // TV 0.9.14: the rejected copy stops at once and is never the saved link again (The Office S1E6: nothing else
            // was found, so the rejected Prime copy kept loading and its "update the app" video showed).
            vm.forgetLink(p.key); NextUp.clear(p.key)
            runCatching { player.stop(); player.clearMediaItems() }
            tryNextSource(n, if (firstFrame) keepPos() else resumeAt, "WRONG_TITLE", quiet = true)
        }
    }
    // 0.9.10 (prepRescue): when the picture view was last attached (0 = not yet) and whether the rescue already ran.
    val surfaceAt = remember { LongArray(1) }
    val rescued = remember { BooleanArray(1) }
    /** 0.9.10 (prepRescue): take the main video view off the player and put it back on the next frame. */
    suspend fun reattachMain(why: String) {
        val pv = mainPv[0] ?: return
        val pl = player
        if (pv.player !== pl) return
        pv.player = null
        androidx.compose.runtime.withFrameNanos { }
        if (pv.player == null) { pv.player = player; surfaceAt[0] = SystemClock.elapsedRealtime(); ActLog.add("PLAY", why) }
    }
    fun surfaceOk(): Boolean {
        val sv = mainPv[0]?.videoSurfaceView ?: return false
        if (!sv.isAttachedToWindow) return false
        return when (sv) { is android.view.SurfaceView -> sv.holder.surface.isValid; is android.view.TextureView -> sv.isAvailable; else -> true }
    }
    // The paused player from the title page: if no picture 6 s after Play, it is treated like a stuck link.
    LaunchedEffect(Unit) {
        if (pre == null) return@LaunchedEffect
        val t0 = SystemClock.elapsedRealtime()
        delay(6_000L)
        val rescueOn = Feature.prepRescue && !BuildConfig.IS_TV
        // Play pressed during a rotation: count the 6 s from the moment the picture view was attached (at most 6 s more).
        if (rescueOn && surfaceAt[0] > t0 + 500) {
            PlayTiming.mark("paused player: waiting for the picture view (display changed)")
            while (!firstFrame && SystemClock.elapsedRealtime() < minOf(surfaceAt[0] + 6_000L, t0 + 12_000L)) delay(250)
        }
        if (!firstFrame && failure == null && !recovering && loadTick == 0) {
            if (rescueOn && !rescued[0] && player === pre.player) {
                rescued[0] = true
                val ok = prepRescue(
                    player = player,
                    hasSurface = { surfaceOk() },
                    reattach = { reattachMain("prepared player re-attached for the rescue") },
                    firstFrame = { firstFrame },
                    linkAgeMin = null,
                    startBackupSearch = {
                        // Backups are only collected (known / candidates); nothing switches until the 3 s are over.
                        launch {
                            vm.streamsFlow(type, p.key).collect { (l, _) ->
                                val cur = player.currentMediaItem?.localConfiguration?.uri?.toString()
                                val list = vm.filtered(l).list.filter { it.stream.url != null && it.stream.url != cur && it.stream.url !in tried }
                                known = (known + list).distinctBy { it.stream.url }
                                candidates = (candidates + list).distinctBy { it.stream.url }.sortedBy { vm.langRank(it) }
                            }
                        }
                    },
                    stopBackupSearch = { it.cancel() },
                )
                if (ok) return@LaunchedEffect
                if (firstFrame || failure != null || recovering || loadTick != 0) return@LaunchedEffect
            }
            PlayTiming.mark("paused player gave no picture in 6 s — next link"); onEngineError("TIMEOUT")
        }
    }
    // 0.9.10 (prepRescue): the phone turned or the window changed size before the first picture → give the video view its player again.
    val cfgNow = androidx.compose.ui.platform.LocalConfiguration.current
    val cfgSeen = remember { BooleanArray(1) }
    if (Feature.prepRescue && !BuildConfig.IS_TV && pre != null) LaunchedEffect(cfgNow.orientation, cfgNow.screenWidthDp, cfgNow.screenHeightDp) {
        if (!cfgSeen[0]) { cfgSeen[0] = true; return@LaunchedEffect }   // the first run is just the start
        if (firstFrame || player !== pre.player) return@LaunchedEffect
        reattachMain("prepared player re-attached after display change")
    }
    // Back on screen after a switch: say where we continued, with a quick way to start over.
    // Started: the provider group worked; instant play says how fast; phones save the other qualities' next minute.
    var instantShown by remember { mutableStateOf(false) }
    LaunchedEffect(firstFrame) {
        if (!firstFrame) return@LaunchedEffect
        Ranker.recordOk(now?.url?.let { itemFor(it) })
        if (loadStartedAt > 0) SrcMemo.note(now?.url?.let { itemFor(it) }, SystemClock.elapsedRealtime() - loadStartedAt)
        now?.url?.takeIf { it.startsWith("http") && loadStartedAt > 0 }?.let { HostStats.noteOk(it, SystemClock.elapsedRealtime() - loadStartedAt) }
        PlayTiming.finish("✓ first picture" + (now?.url?.let { u -> itemFor(u)?.let { " · ${Ranker.labelOf(Ranker.groupKey(it))}" } } ?: ""))
        // A video of this title is playing: slow addons (CNCVerse) stop refreshing it.
        SlowAddons.played(p.key)
        if (p.instant && !instantShown) {
            instantShown = true
            val secs = (SystemClock.elapsedRealtime() - openedAt) / 1000f
            Snack.show("⚡ Started in ${"%.1f".format(secs)} s from cached video")   // 0.9.1: wording "cached"
        }
    }
    LaunchedEffect(firstFrame, quickList.size) {
        if (!firstFrame || BuildConfig.IS_TV || quickList.isEmpty()) return@LaunchedEffect
        // Wait until the video playing has ~60 s loaded ahead (so the extra download never makes it stutter).
        var waited = 0
        while (waited < 180) {
            delay(2000); waited += 2
            if (!usingVlc && player.bufferedPosition - player.currentPosition >= 60_000) break
        }
        val u = now?.url ?: return@LaunchedEffect
        val d = curDur()
        if (d > 0) Prepare.saveOthers(vm, ctx, quickList, u, curPos(), d)
    }
    DisposableEffect(Unit) { onDispose { Prepare.stopOthers() } }
    LaunchedEffect(firstFrame) {
        if (firstFrame && switching) {
            switching = false
            frozen = null
            // Quiet: no "Resumed at" text after a switch (it just continues).
            switchLabel = null
        }
    }

    // Start straight away when a link was given; the player is preparing while the loading screen shows.
    LaunchedEffect(Unit) {
        if (pre != null) {
            ways = waysFor(pre.url, "exo"); wayIdx = 0
            buffering = player.playbackState == Player.STATE_BUFFERING
            // The paused player was made when the title page opened; if you watched on since (a jump, another device),
            // it starts from where you really are now.
            if (p.resumeMs > 0 && kotlin.math.abs(player.currentPosition - p.resumeMs) > 5_000) player.seekTo(p.resumeMs)
            // Prepared at the lowest quality (instant first picture): now up to the best the connection allows.
            if (player.trackSelectionParameters.forceLowestBitrate)
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setForceLowestBitrate(false).build()
            if (!BuildConfig.IS_TV && vm.playerPref("subs") != "off")
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).build()
            player.playWhenReady = true
        } else now?.let { load(it, p.resumeMs) }
    }

    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                if (usingVlc) return
                // TV 0.8.5: the sound couldn't start (the TV / soundbar stopped taking Dolby sound) → once, the same file
                // again with its plain (AAC) sound track, from the same second.
                if (BuildConfig.IS_TV && error.errorCode == PlaybackException.ERROR_CODE_FAILED_RUNTIME_CHECK && !tvSoundRetried) {
                    tvSoundRetried = true
                    PlayTiming.late("TV: sound didn't start — trying the plain sound track")
                    val at = player.currentPosition
                    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                        .setPreferredAudioMimeTypes(androidx.media3.common.MimeTypes.AUDIO_AAC, androidx.media3.common.MimeTypes.AUDIO_MPEG).build()
                    player.prepare(); player.seekTo(at); player.playWhenReady = true
                    return
                }
                DecoderSafe.noteError(vm, ctx, error, tracks)
                onEngineError(error.errorCodeName.removePrefix("ERROR_CODE_"))
            }
            override fun onTracksChanged(t: Tracks) {
                tracks = t
                // TV 0.8.5: a video this TV can't decode at all (VC-1…) or 4K on a TV that can't play it: not "sound with a
                // black screen" — it counts as a failed link and the player quietly races the others.
                if (BuildConfig.IS_TV && !firstFrame) {
                    val v = t.groups.filter { it.type == C.TRACK_TYPE_VIDEO }
                    val tooBig = !TvWeak.k4 && v.isNotEmpty() && v.all { g -> (0 until g.length).all { g.getTrackFormat(it).height > 1200 } }
                    if (v.isNotEmpty() && (v.none { g -> (0 until g.length).any { g.isTrackSupported(it) } } || tooBig)) {
                        PlayTiming.late("TV: this video can't play on this TV (${if (tooBig) "4K" else v.first().getTrackFormat(0).sampleMimeType?.substringAfter('/')}) — trying the others")
                        onEngineError(if (tooBig) "TOO_BIG_FOR_TV" else "VIDEO_NOT_SUPPORTED")
                        return
                    }
                }
                t.groups.firstOrNull { it.type == C.TRACK_TYPE_VIDEO && it.length > 1 }?.let { g ->
                    val lad = (0 until g.length).map { g.getTrackFormat(it).height }.filter { it > 0 }.distinct().sortedDescending()
                    if (lad.size > 1) { baseLadder = lad; now?.url?.let { u -> itemFor(u) }?.let { basePl = it } }
                }
                // Learn the real quality of this link (for links that don't name it).
                t.groups.firstOrNull { it.type == C.TRACK_TYPE_VIDEO }?.let { g -> (0 until g.length).maxOfOrNull { g.getTrackFormat(it).height } }
                    ?.let { h -> now?.url?.let { u -> ResMemory.put(u, h) } }
                if (!t.isEmpty) PlayTiming.mark("tracks found: " + t.groups.filter { it.type == C.TRACK_TYPE_VIDEO || it.type == C.TRACK_TYPE_AUDIO }
                    .joinToString(", ") { g -> g.getTrackFormat(0).let { f -> (f.sampleMimeType ?: "?").substringAfter('/') + if (g.isTrackSupported(0)) "" else " (not supported)" } }, once = "tracks")
            }
            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                Speech.anchorHintMs = newPosition.positionMs
                if (reason == Player.DISCONTINUITY_REASON_SEEK) saveSoon++
                // 0.9.9: a jump soon after Skip intro = the skip was off by that much (the skip's own jump ignored).
                val tNow = SystemClock.elapsedRealtime()
                if (reason == Player.DISCONTINUITY_REASON_SEEK && introLearn.at > 0 && tNow - introLearn.at < 15_000 && tNow > introLearn.ignoreUntil)
                    introLearn.sum += newPosition.positionMs - oldPosition.positionMs
            }
            override fun onCues(cueGroup: CueGroup) { if (ext == null && !subPreview) cues = stackCues(cueGroup.cues) }
            override fun onIsPlayingChanged(isPlaying: Boolean) { if (!usingVlc) playing = isPlaying }
            // TV 0.9.7: a pause nobody pressed (the TV re-syncing its picture and sound after a refresh-rate change:
            // audio focus / sound output) is logged, and during a switch the video simply carries on.
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (usingVlc || !BuildConfig.IS_TV || playWhenReady || reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) return
                val why = when (reason) {
                    Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS -> "sound taken by the TV"
                    Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY -> "sound output changed"
                    Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM -> return
                    else -> "reason $reason"
                }
                val inSwitch = SystemClock.elapsedRealtime() - TvBox.switchedAt < 12_000
                PlayTiming.late("TV: paused by itself ($why)" + if (inSwitch) " during the screen switch — playing on" else "")
                if (inSwitch) scope.launch { delay(400); player.play() }
            }
            override fun onPlaybackSuppressionReasonChanged(reason: Int) {
                if (usingVlc || !BuildConfig.IS_TV || reason == Player.PLAYBACK_SUPPRESSION_REASON_NONE) return
                PlayTiming.late("TV: playback held by the TV (reason $reason)")
                // Held while the TV re-syncs (a passing sound-focus loss): after 1.5 s the player stops waiting for the
                // sound focus for 10 s, so the video plays on.
                if (SystemClock.elapsedRealtime() - TvBox.switchedAt < 12_000) scope.launch {
                    delay(1500)
                    if (player.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE) {
                        val attrs = player.audioAttributes
                        player.setAudioAttributes(attrs, false)
                        PlayTiming.late("TV: playing on without waiting for the TV's sound")
                        delay(10_000); runCatching { player.setAudioAttributes(attrs, true) }
                    }
                }
            }
            override fun onRenderedFirstFrame() { if (!usingVlc) firstFrame = true }
            override fun onPlaybackStateChanged(state: Int) {
                if (usingVlc) return
                buffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_ENDED && firstFrame) videoEndedAt = SystemClock.elapsedRealtime()
                if (state == Player.STATE_READY) PlayTiming.mark("ready (enough loaded to start)", once = "ready")
                if (state == Player.STATE_READY && !linkSaved) {
                    linkSaved = true
                    now?.let { n -> if (n.url.startsWith("http")) vm.rememberLink(p.key, n.url, n.source, n.addon) }
                    // Audio-only or no video track: there is no "first frame", so don't wait for it.
                    if (player.videoSize.width == 0) scope.launch { delay(800); firstFrame = true }
                }
            }
        }
        player.addListener(l)
        // A player prepared on the title page already knows its tracks (no "tracks changed" will come): take them now.
        if (!player.currentTracks.isEmpty) tracks = player.currentTracks
        onDispose { player.removeListener(l) }
    }

    // Media session: earbuds / headset / Bluetooth remote play-pause buttons control the video (also with VLC playing).
    DisposableEffect(player) {
        val fp = object : androidx.media3.common.ForwardingPlayer(player) {
            override fun play() { if (usingVlc) vlc?.play() else super.play() }
            override fun pause() { if (usingVlc) vlc?.pause() else super.pause() }
            override fun getPlayWhenReady(): Boolean = if (usingVlc) vlc?.isPlaying == true else super.getPlayWhenReady()
            override fun getPlaybackState(): Int = if (usingVlc) Player.STATE_READY else super.getPlaybackState()
        }
        val session = runCatching { androidx.media3.session.MediaSession.Builder(ctx, fp).setId("streamx-${System.nanoTime()}").build() }.getOrNull()
        onDispose { runCatching { session?.release() } }
    }

    // TV 0.8.3: frame-rate matching — the TV is asked for the mode that fits the film (24 / 25 fps); back to its own mode
    // when the player closes.
    // TV 0.9.7: asked as soon as the video's frame rate is known — usually still behind the loading screen — so the TV's
    // 1–3 s black re-sync happens while loading, not over the first picture (next episode went black, then paused).
    // Only when the rate is known just from the picture does it switch after it, as before.
    LaunchedEffect(firstFrame, now?.url, tracks) {
        if (!BuildConfig.IS_TV || usingVlc) return@LaunchedEffect
        val early = !firstFrame
        val fpsEarly = tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_VIDEO }?.let { g ->
            (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let { g.getTrackFormat(it).frameRate } ?: g.getTrackFormat(0).frameRate
        }?.takeIf { it > 0f }
        if (early && fpsEarly == null) return@LaunchedEffect
        if (!early) delay(1_500)
        val act = ctx as? android.app.Activity ?: return@LaunchedEffect
        val fps = (if (early) fpsEarly else player.videoFormat?.frameRate)?.takeIf { it > 0f } ?: return@LaunchedEffect
        val r = runCatching { TvBox.matchFrameRate(act, fps, vm.texts.value["tvFps2"] ?: "off") }.getOrNull()
        if (r != null) PlayTiming.late("TV: screen switched to $r for a ${"%.3f".format(fps).trimEnd('0').trimEnd('.')} fps film" + if (early) " (before the picture)" else "")
    }
    DisposableEffect(Unit) { onDispose { if (BuildConfig.IS_TV) (ctx as? android.app.Activity)?.let { runCatching { TvBox.restore(it) } } } }
    // TV 0.8.3: the picture is on → a streaming playlist moves straight to its best quality (the next pieces load at the
    // best; what is already loaded plays on, so no pause). If it then buffers twice, back to automatic quality.
    // TV 0.8.5: a 60 fps file that drops more than 30 frames in its first 20 s → this box can't do 60 fps: remembered, and
    // the player goes to the best plain 1080p copy from the same second.
    var tv60Plain by remember { mutableStateOf<StreamItem?>(null) }
    LaunchedEffect(firstFrame, now?.url) {
        if (!BuildConfig.IS_TV || !firstFrame || usingVlc) return@LaunchedEffect
        tvDrops = 0; tvSoundRetried = false
        val it0 = itemFor(now?.url.orEmpty()) ?: return@LaunchedEffect
        if ("60 fps" !in VisualTags.video(it0) && (player.videoFormat?.frameRate ?: 0f) < 47f) return@LaunchedEffect
        delay(20_000)
        if (tvDrops <= 30) { PlayTiming.late("TV: 60 fps plays smoothly here ($tvDrops frames dropped in 20 s)"); return@LaunchedEffect }
        TvWeak.no60 = true; vm.storePut("tvNo60", "1")
        val plain = vm.tvGroups(vm.filtered((known + quickList).distinctBy { it.stream.url }).list)["1080p"].orEmpty().firstOrNull()
        PlayTiming.late("TV: 60 fps dropped $tvDrops frames in 20 s — this TV gets plain 1080p from now on")
        if (plain != null) tv60Plain = plain
    }
    // TV 0.8.4: remember the source that played (for a resume after an update) and, when a link fails before the
    // picture, race the other links quietly — no "didn't play" screen (three tries, then the screen shows).
    LaunchedEffect(firstFrame) {
        if (BuildConfig.IS_TV && firstFrame) itemFor(now?.url.orEmpty())?.addonName?.let { vm.storePut("tvLastSrc_" + p.key.substringBefore(":"), it) }
    }
    LaunchedEffect(failure) {
        if (!BuildConfig.IS_TV || failure == null || firstFrame || tvAutoFinds >= 3) return@LaunchedEffect
        tvAutoFinds++
        PlayTiming.late("TV: that link didn't start — racing the other links (try $tvAutoFinds)")
        findRequest = if (findRequest < 1) 2 else findRequest + 1
    }
    LaunchedEffect(firstFrame, tvLowStart) {
        if (!BuildConfig.IS_TV || !firstFrame || !tvLowStart) return@LaunchedEffect
        delay(1_500)
        tvLowStart = false
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setForceLowestBitrate(false).build()
        PlayTiming.late("TV: started at the lowest quality — now climbing to the best the connection allows")
    }
    LaunchedEffect(firstFrame, tvHlsUp) {
        if (!BuildConfig.IS_TV || !firstFrame || !tvHlsUp) return@LaunchedEffect
        tvHlsUp = false
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setForceLowestBitrate(false).setForceHighestSupportedBitrate(true).build()
        PlayTiming.late("TV: streaming playlist → best quality now")
    }
    // "Finding stream source": Auto Stream Selection inside the player (and for the next episode).
    /**
     * TV 0.8.3: only quick links start a title — streaming playlists (Netflix / Prime / Hotstar…) race first; with none,
     * MovieBox at its highest quality (up to 1080p, DASH or file). VegaMovies / HdHub files wait in Upgrade quality.
     */
    fun tvQuickOrder(l: List<StreamItem>): List<StreamItem> {
        // TV 0.8.4: the source this title last played from comes first (e.g. Prime Video after an update).
        val last = vm.store("tvLastSrc_" + p.key.substringBefore(":"))
        val ok = l.filter { it.effectiveRes() <= (if (TvWeak.k4) 2160 else 1080) }.ifEmpty { l }.let { x -> if (last == null) x else x.sortedBy { if (it.addonName == last) 0 else 1 } }
        val ott = ok.filter { !it.isMovieBox() && (it.isOtt() || it.isPlaylist()) }
        val mb = ok.filter { it.isMovieBox() }.sortedByDescending { it.effectiveRes() }
        return if (ott.isNotEmpty()) ott + mb else if (mb.isNotEmpty()) mb else ok
    }
    /**
     * Fast start (like Nuvio, but racing): the best three links of [list] (your quality, language, Source Test ranking)
     * are asked at once and the first server that answers with a video plays — no waiting for slow addons or slow
     * servers. False when none answered within 5 s.
     */
    /**
     * TV 0.8.7 cinema-copy rule: for a film already out at home, cam links are held back for 20 s (and until every source
     * has answered) while a WEB-DL / BluRay copy is looked for; after that a cam may play, but never ahead of a clean copy.
     */
    fun tvCamFilter(l: List<StreamItem>, elapsedMs: Long, allAnswered: Boolean): List<StreamItem> {
        if (!BuildConfig.IS_TV || type != "movie") return l
        val imdb = p.key.substringBefore(':')
        val (cam, clean) = l.partition { TvCam.suspect(imdb, it) }
        if (cam.isEmpty()) return l
        if (clean.isNotEmpty()) { PlayTiming.mark("cinema copy held back: ${cam.size} link(s) — a web / disc copy is there", once = "camHold"); return clean }
        if (elapsedMs < 20_000 && !allAnswered) { PlayTiming.mark("only a cinema copy so far — looking for a web / disc copy (up to 20 s)", once = "camWait"); return emptyList() }
        PlayTiming.mark("no web / disc copy found — playing the cinema copy", once = "camPlay")
        tvCamNote = true
        return cam
    }

    suspend fun raceStart(list: List<StreamItem>, subsJob: kotlinx.coroutines.Deferred<List<Subtitle>>): Boolean {
        // TV: ranking a few hundred links took seconds on the stick's main thread — done in the background there.
        val triedNow = tried.toSet(); val badNow = badFiles.toSet()
        val rankIt: () -> List<StreamItem> = {
            vm.rankedCandidates(list, quality, quickOnly = false)
                .filter { it.stream.url != null && it.stream.url.orEmpty() !in triedNow && fileId(it.stream.url!!) !in badNow && it.addonName !in wrongAddons && langFit(it) != LangLock.Fit.NO }
                .let { if (p.quick && quality == "auto" && !vm.pluginMode()) vm.movieBoxFirst(it) else it }
                .let { if (BuildConfig.IS_TV) tvQuickOrder(it) else it }
        }
        val ranked = if (BuildConfig.IS_TV) withContext(Dispatchers.Default) { rankIt() } else rankIt()
        if (ranked.isEmpty()) return false
        // Race the best three, but servers that keep failing only when nothing else is there.
        // Only links in a language as good as the best one race (a faster English file never beats the Hindi you chose).
        val bestLang = vm.langRank(ranked.first())
        val sameLang = ranked.filter { vm.langRank(it) <= bestLang }
        // One link per server: three links on one slow server (pixeldrain…) would all be slow together.
        val top0 = (sameLang.filter { HostStats.penalty(it.stream.url.orEmpty()) == 0 }.distinctBy { hostOf(it.stream.url) }.take(3)
            .ifEmpty { sameLang.distinctBy { hostOf(it.stream.url) }.take(3) })
        // A MovieBox streaming playlist (.mpd) starts like Netflix: it joins the race when it is in a language as good
        // as the best link's.
        val mbp = ranked.firstOrNull { it !in top0 && it.isMovieBox() && it.isPlaylist() && vm.langRank(it) <= vm.langRank(top0.first()) }
        val top = when {
            // Plugin mode: a Netflix / Prime Video / Hotstar / M Player link on top races only against its own kind
            // (a 4K file that answered later never beats it — the 4K comes through "Upgrade to 4K").
            vm.pluginMode() && ranked.first().isOtt() -> ranked.filter { it.isOtt() && vm.langRank(it) <= bestLang }.distinctBy { hostOf(it.stream.url) + it.addonName }.take(2)
            // Quick play with MovieBox's playlist on top: it alone (racing others only slows it down).
            p.quick && ranked.first().isMovieBox() && ranked.first().isPlaylist() -> listOf(ranked.first())
            mbp == null -> top0
            else -> top0.take(2) + mbp
        }
        PlayTiming.mark("racing ${top.size} link(s): " + top.joinToString(" / ") { Ranker.labelOf(Ranker.groupKey(it)).substringAfter(" · ") }, once = "race")
        val won = if (top.size == 1) null else StreamCache.race(top.mapNotNull { it.stream.url }, 8000) ?: return false
        var url = won?.first ?: top[0].stream.url!!
        var q = ranked.first { it.stream.url == url }
        // Jump test before a plain file is chosen (not MovieBox / VegaMovies / Rogmovies, which always can): a piece from
        // the middle must come back. A file that can't jump is a bad start (every jump lands at 0:00), so the next good
        // link is used instead and that server is remembered as a last backup.
        suspend fun canJump(u: String, size0: Long): Boolean {
            val size = if (size0 > 0) size0 else runCatching { StreamCache.probe(u).size }.getOrDefault(0L)
            if (size < 64L * 1024 * 1024) return true
            val mid = (size / 2) / (1024 * 1024) * (1024 * 1024)
            val r = withTimeoutOrNull(4_000) { Result.success(StreamCache.saveParts(ctx, u, mid, 128L * 1024, 1, null) { }) }
            return r != null && r.getOrNull() == null && StreamCache.savedBytes(ctx, u, mid, 128L * 1024) > 0
        }
        // The Live server always serves any part of a file (each jump is a ranged read on this phone): never tested.
        fun needsJumpTest(s0: StreamItem, u: String) = !isPlaylistLink(s0, u) && !s0.isMovieBox() && !s0.isVega() && !s0.isOtt() && s0.addonName != LiveServer.NAME
        if (needsJumpTest(q, url) && !canJump(url, won?.second?.size ?: 0L)) {
            Ranker.markUnseekable(url)
            PlayTiming.mark("${Ranker.labelOf(Ranker.groupKey(q)).substringAfter(" · ")} can't jump inside — trying the next link", once = "jumpfail")
            val alt = ranked.filter { it.stream.url != url && !Ranker.knownUnseekable(it) }.take(4).firstOrNull { c ->
                val cu = c.stream.url ?: return@firstOrNull false
                !needsJumpTest(c, cu) || canJump(cu, 0L)
            }
            if (alt != null) { url = alt.stream.url!!; q = alt }
        }
        // A big file: its index (end of the file) is fetched at the same time as the player opens it — it opens faster.
        won?.second?.takeIf { it.ok && it.size > 40L * 1024 * 1024 && !isPlaylistLink(q, url) }?.let { pr ->
            scope.launch(Dispatchers.IO) {
                val mp4 = url.contains(".mp4", true) || q.fileName()?.endsWith(".mp4", true) == true
                val t = if (mp4) minOf(24L * 1024 * 1024, pr.size / 60) else minOf(8L * 1024 * 1024, pr.size / 200)
                runCatching { StreamCache.saveParts(ctx, url, pr.size - t, t, 2, null) { } }
            }
        }
        known = (known + list).distinctBy { it.stream.url }
        candidates = ranked.filter { it !== q }
        // Backup: the next good link's first 2 MB are saved quietly, so a switch (if the winner stalls) starts at once.
        top.firstOrNull { it !== q && HostStats.penalty(it.stream.url.orEmpty()) == 0 }?.stream?.url?.let { b ->
            if (!isPlaylistLink(itemFor(b), b)) backupJob = scope.launch(Dispatchers.IO) { runCatching { StreamCache.saveParts(ctx, b, 0, 2L * 1024 * 1024, 1, null) { } } }
        }
        StreamCache.register(q)
        StreamHeaders.use(url)
        val extra = withTimeoutOrNull(600) { subsJob.await() }.orEmpty()
        load(Now(url, q.stream.subtitles.orEmpty() + extra, q.stream.name ?: q.addonName, q.addonName), resumeAt)
        return true
    }
    /**
     * 0.9.10 (firstGood): the first non-empty filtered answer of the search starts raceStart at once; later answers only
     * join known / candidates. true = a link started; false = the search ended and nothing could be raced.
     */
    suspend fun startOnFirstAnswer(subsJob: kotlinx.coroutines.Deferred<List<Subtitle>>, findT0: Long): Boolean {
        val req = findRequest
        val result = kotlinx.coroutines.CompletableDeferred<Boolean>()
        scope.launch {
            var seen = emptyList<StreamItem>(); var allDone = false; var won = false
            val raced = HashSet<String>()
            var raceJob: Job? = null
            fun mergeAll() {
                known = (known + seen).distinctBy { it.stream.url }
                candidates = (candidates + seen.filter { it.stream.url != now?.url && it.stream.url.orEmpty() !in tried }).distinctBy { it.stream.url }
            }
            fun tryRace() {
                if (won || raceJob?.isActive == true) return
                val fresh = seen.filter { it.stream.url.orEmpty() !in raced && it.stream.url.orEmpty() !in tried }
                    .let { tvCamFilter(it, SystemClock.elapsedRealtime() - findT0, allDone) }
                if (fresh.isEmpty()) return
                fresh.forEach { f -> f.stream.url?.let { raced += it } }
                raceJob = launch {
                    if (findRequest != req) return@launch
                    if (runCatching { raceStart(fresh, subsJob) }.getOrDefault(false)) { won = true; mergeAll(); result.complete(true) }
                    else { raceJob = null; tryRace() }   // the race failed: links that came meanwhile get their turn
                }
            }
            try {
                vm.streamsFlow(type, p.key).collect { (l, d) ->
                    if (findRequest != req) throw kotlinx.coroutines.CancellationException("new search")
                    allDone = d
                    seen = (seen + vm.filtered(l).list.filter { it.stream.url != null }).distinctBy { it.stream.url }
                    if (won) mergeAll() else tryRace()
                }
            } catch (e: kotlinx.coroutines.CancellationException) { result.complete(false); throw e
            } catch (e2: Throwable) { }
            allDone = true
            if (!won && raceJob?.isActive != true) tryRace()
            while (!won) { val j = raceJob ?: break; if (!j.isActive) break; j.join() }
            if (won) mergeAll()
            result.complete(won)
        }
        return result.await()
    }

    if (Feature.burstPlan && !BuildConfig.IS_TV) {
        DisposableEffect(p.key) { BurstPlan.reset(); onDispose { BurstPlan.reset() } }
        LaunchedEffect(firstFrame) { if (firstFrame) BurstPlan.onFirstFrame() }
    }

    LaunchedEffect(findRequest) {
        if (findRequest == 0) return@LaunchedEffect
        val findT0 = SystemClock.elapsedRealtime()
        failure = null; firstFrame = false; status = "Finding stream source"; handoff = false
        answered = 0; bestRes = 0; bufProgress = 0f; sourceTotal = streamAddonCount()
        val subsJob = async { runCatching { vm.subtitles(type, p.key) }.getOrDefault(emptyList()) }
        val forced = findRequest > 1 // asked again after a failure: never reuse the old link
        // Next episode handoff: its link was found while the last episode was still playing (also in Quick Start).
        if (!forced && NextUp.fresh(p.key)) {
            val hUrl = NextUp.url!!
            val hSubs = NextUp.subs
            val hSource = NextUp.source
            val hAddon = NextUp.addon
            NextUp.clear(p.key)
            if (BuildConfig.IS_TV) handoff = true
            // TV 0.9.11: subtitles fetched ahead are used at once instead of waiting up to 1.2 s for them.
            val ahead = NextUp.extra?.takeIf { it.first == p.key }?.second
            PlayTiming.mark("next episode: link found ahead · opening it" + if (ahead != null) " (subtitles ready)" else "")
            // TV 0.9.12: the picture doesn't wait for subtitles (at most 0.3 s).
            val extra = (ahead ?: withTimeoutOrNull(if (BuildConfig.IS_TV) 300L else 1200L) { subsJob.await() }.orEmpty()).filter { s -> hSubs.none { it.url == s.url } }

            load(Now(hUrl, hSubs + extra, hSource, hAddon), resumeAt)
            // The other files (quality menu, Audio panel, fallbacks) — already cached by the look-up ahead of time.
            // TV 0.9.14: not while you watch — only when you open Quality / Audio & Subtitles / Sources (every source asked
            // mid-episode dropped frames on the stick).
            if (BuildConfig.IS_TV) { tvNeedOthers = true; return@LaunchedEffect }
            scope.launch {
                if (p.quick) {
                    val l = runCatching { vm.quickStreams(type, p.key) }.getOrDefault(emptyList())
                    if (l.isEmpty()) return@launch
                    quickList = l
                    known = (known + l).distinctBy { it.stream.url }
                    candidates = l.filter { it.stream.url != hUrl && vm.isQuick(it) }.sortedBy { vm.langRank(it) }
                    vm.qualityMap(l).firstOrNull { it.first.id != "auto" && it.second?.stream?.url == hUrl }?.let { quality = it.first.id }
                } else {
                    val l = runCatching { vm.allStreams(type, p.key) }.getOrDefault(emptyList())
                    if (l.isEmpty()) return@launch
                    known = l
                    candidates = l.filter { it.stream.url != hUrl }
                }
            }
            return@LaunchedEffect
        }
        PlayTiming.mark("finding stream source (no prepared link)", once = "find")
        // Links the title page already found: race them straight away (no second search).
        if (!forced && p.candidates.isNotEmpty()) {
            if (p.quick) quickList = p.candidates
            if (raceStart(p.candidates.filter { !it.slowMp4() }.ifEmpty { p.candidates }, subsJob)) return@LaunchedEffect
        }
        val last = (if (!forced && !p.quick && isOn(opt("reuseLastLink"))) vm.lastLink(p.key) else null)?.takeIf { it.url !in tried && fileId(it.url) !in badFiles }
        if (last != null) {
            load(Now(last.url, withTimeoutOrNull(1200) { subsJob.await() }.orEmpty(), last.source, last.addon), resumeAt)
            // Also look up other sources in the background, in case the saved link has expired.
            scope.launch { vm.streamsFlow(type, p.key).first { it.second }.let { (l, _) -> val fl = vm.filtered(l).list; known = fl; candidates = fl.filter { it.stream.url != last.url } } }
            return@LaunchedEffect
        }
        // Quick Start: fast addons, chosen quality and your language order.
        // The first file in your top language (e.g. Hindi) starts at once; the other addons keep loading
        // in the background and fill the Audio panel / quality menu as they arrive.
        if (p.quick) {
            var started = false
            suspend fun startWith(list: List<StreamItem>, q: StreamItem) {
                started = true
                candidates = list.filter { it !== q && vm.isQuick(it) }.sortedBy { vm.langRank(it) }
                val extra = withTimeoutOrNull(800) { subsJob.await() }.orEmpty()
                load(Now(q.stream.url!!, q.stream.subtitles.orEmpty() + extra, q.stream.name ?: q.addonName, q.addonName), resumeAt)
            }
            val cached = if (forced) null else cachedQuick(p.key)
            if (cached != null) {
                sourceTotal = streamAddonCount(vm.qsAddons()); noteAnswer(cached, true)
                quickList = cached; known = (known + cached).distinctBy { it.stream.url }
                val okCached = cached.filter { it.stream.url !in tried }
                val q = vm.pickQuick(okCached, quality) ?: vm.pickQuick(okCached, "auto")
                if (q != null) { startWith(cached, q); return@LaunchedEffect }
            } else {
                val topLang = vm.qsLangs().firstOrNull()
                var last: List<StreamItem> = emptyList()
                sourceTotal = streamAddonCount(vm.qsAddons())
                // 6-second rule: no streaming playlist (MPD / HLS) from quick play within 6 s → race the backup servers'
                // links (CNCVerse, HdHub…; one per server) instead of waiting 15–25 s. MovieBox still wins if its playlist
                // answers meanwhile. MovieBox MP4s (they start late) only when nothing else exists.
                // Instant plays never reach this: they start long before 6 s.
                var rescueRacing = false
                var quickDone = false
                var allDone = false
                var nothingFound = false
                // The other addons are asked right away in the background — their links are only used if quick play has no
                // playlist at 6 s. (Quick play's own addons aren't asked twice: shared requests.)
                val pool = kotlinx.coroutines.flow.MutableStateFlow((cachedAll(p.key).orEmpty() + SlowAddons.links.value[p.key].orEmpty()).distinctBy { it.stream.url })
                fun add(l: List<StreamItem>) { if (l.isNotEmpty()) pool.value = (pool.value + l).distinctBy { it.stream.url } }
                val feeds = listOf(
                    launch { SlowAddons.links.collect { m -> add(m[p.key].orEmpty()) } },
                    // 0.9.3: a backup rule asks only its sources (Rules.backupOnly() is null without one: every source).
                    launch { runCatching { vm.streamsFlow(type, p.key, only = Rules.backupOnly()).collect { (l, d) -> add(l); if (d && BuildConfig.IS_TV) allDone = true } }; allDone = true },
                )
                val rescue = launch {
                    // TV: the backup links (CNCVerse / HdHub…) race after 1.5 s if they're there — waiting 6 s made a
                    // Fire TV start take 18 s even though 26 links had come back in under half a second.
                    // Phones too: a playable backup link starts as soon as it is there (Sumo Didi waited 6 s with MovieBox's
                    // link already in hand). A Netflix-type playlist that answers meanwhile still takes over at once.
                    // 0.9.3: both waits come from the rules (defaults 1.2 s and 3 s, as before).
                    delay(Rules.int(Rules.BACKUP_RACE_MS).toLong())
                    withTimeoutOrNull(4_800) {
                        while (true) {
                            val have = vm.filtered(pool.value).list.filter { s -> s.stream.url !in tried }
                            // Quick play (Netflix, Prime, Hotstar…) gets up to 3 s to answer with an instant playlist first.
                            val waited = SystemClock.elapsedRealtime() - findT0
                            if (!BuildConfig.IS_TV && SrcOrder.now(vm, have, waited, allDone).any { s -> !s.slowMp4() }) break
                            if ((quickDone || waited >= Rules.int(Rules.BACKUP_HEAD_MS)) && (have.any { s -> !s.slowMp4() } || (quickDone && (have.isNotEmpty() || last.isNotEmpty())))) break
                            delay(250)
                        }
                    }
                    if (started) return@launch
                    if (!vm.pluginMode()) PlayTiming.mark("no quick playlist in 6 s — racing backup servers (${vm.filtered(pool.value).list.size} known)", once = "rescue")
                    status = "Quick play is slow — trying backup servers"
                    add(known)
                    val raced = HashSet<String>()
                    var askedAgain = false
                    while (!started) {
                        val l = vm.filtered(pool.value).list.filter { it.stream.url !in tried && !it.slowMp4() }
                            .let { tvCamFilter(it, SystemClock.elapsedRealtime() - findT0, allDone) }
                            .also { if (!BuildConfig.IS_TV) ManifestPeek.ask(it) }
                            .let { if (BuildConfig.IS_TV) it else SrcOrder.now(vm, it.filter { x -> x.stream.url !in raced }, SystemClock.elapsedRealtime() - findT0, allDone) }
                        val fresh = l.filter { it.stream.url !in raced }
                        if (fresh.isNotEmpty()) {
                            l.forEach { it.stream.url?.let { u -> raced += u } }
                            rescueRacing = true
                            val ok = runCatching { raceStart(l, subsJob) }.getOrDefault(false)
                            rescueRacing = false
                            if (ok) { started = true; break }
                        }
                        val el = SystemClock.elapsedRealtime() - findT0
                        // Nothing playing 10 s after Play: CNCVerse is asked again (every 2 s until it returns links).
                        // Turbo has no slow server to ask again: "not available" can show as soon as everything answered.
                        if (!askedAgain && vm.pluginMode()) askedAgain = true
                        if (!askedAgain && el >= 10_000 && !vm.pluginMode() && !vm.liveMode()) {
                            askedAgain = true
                            PlayTiming.mark("nothing playing 10 s — CNCVerse asked again", once = "cnc10")
                            SlowAddons.poll(vm, type, p.key)
                        }
                        // Only MovieBox MP4s exist: play them (they take longer to start).
                        val mp4 = (last + pool.value).distinctBy { it.stream.url }.filter { it.slowMp4() && it.stream.url !in tried && it.stream.url !in raced }
                        if (l.isEmpty() && mp4.isNotEmpty() && (quickDone || el > 12_000)) {
                            mp4.forEach { it.stream.url?.let { u -> raced += u } }
                            PlayTiming.mark("only MovieBox MP4 files — playing one (starts slower)", once = "mp4")
                            rescueRacing = true
                            val ok = runCatching { raceStart(mp4, subsJob) }.getOrDefault(false)
                            rescueRacing = false
                            if (ok) { started = true; break }
                        }
                        // Every server answered and nothing can play: say so instead of spinning.
                        if (quickDone && allDone && askedAgain && !SlowAddons.watching(p.key) && fresh.isEmpty() && el > (if (vm.pluginMode()) 5_000 else 12_000)) {
                            if (l.isEmpty() && mp4.isEmpty() && raced.isEmpty()) {
                                nothingFound = true
                                PlayTiming.mark("no server has this title", once = "none")
                                failure = "Not available right now — no server has this title yet. Try again in a while."
                            }
                            break
                        }
                        if (el > 60_000) break
                        val n = pool.value.size
                        withTimeoutOrNull(2_000) { pool.first { it.size != n } }
                    }
                }
                vm.streamsFlow(type, p.key, only = vm.qsAddons()).collect { (l, done) ->
                    val list = vm.filtered(l).list
                    if (!started) noteAnswer(list, done)
                    last = list
                    quickList = list
                    known = (known + list).distinctBy { it.stream.url }
                    if (started) {
                        candidates = (candidates + list.filter { it.stream.url != now?.url && vm.isQuick(it) }).distinctBy { it.stream.url }.sortedBy { vm.langRank(it) }
                    } else {
                        // Only streaming playlists start from quick play (Hindi → English → Original): they open in ~0.5 s.
                        val okList = list.filter { it.stream.url !in tried && it.isPlaylist() }
                            .let { tvCamFilter(it, SystemClock.elapsedRealtime() - findT0, false) }
                            .let { if (BuildConfig.IS_TV) it else SrcOrder.now(vm, it, SystemClock.elapsedRealtime() - findT0, done && allDone) }
                        val q = vm.pickQuick(okList, quality) ?: vm.pickQuick(okList, "auto")
                        val instant = q != null && q.isPlaylist()
                        // A playlist arriving while the 6-second rule is racing other links: it takes over at once.
                        if (instant && rescueRacing) { rescue.cancel(); rescueRacing = false }
                        if (q != null && instant && !rescueRacing) {
                            if (raceStart(okList, subsJob)) started = true
                        }
                    }
                }
                quickDone = true
                putQuick(p.key, last)
                // Quick play finished without a playlist: the 6-second rule takes it from here (backups, then MP4s).
                if (!started) rescue.join()
                rescue.cancel(); feeds.forEach { it.cancel() }
                if (started || nothingFound) return@LaunchedEffect
            }
        }
        // 0.9.10 (firstGood): start on the first good answer; later answers join the backups.
        if (Feature.firstGood && !BuildConfig.IS_TV && !forced && startOnFirstAnswer(subsJob, findT0)) return@LaunchedEffect
        val mode = opt("autoPlayMode").let { if (it == "manual") "first" else it }
        val patterns = regexList(opt("autoRegex"))
        val prefer = p.source
        var picked: StreamItem? = null
        var pool: List<StreamItem> = emptyList()
        var hiddenAll = false
        val cachedList = if (forced) null else cachedAll(p.key)
        val flow = if (cachedList != null) kotlinx.coroutines.flow.flowOf(cachedList to true) else vm.streamsFlow(type, p.key)
        answered = 0; sourceTotal = streamAddonCount()
        flow.first { (l, done) ->
            val f = vm.filtered(l)
            noteAnswer(f.list, done)
            // Never links the title page already found broken; the most reliable providers (Source Test) first.
            // 0.9.39: nor a copy or source already rejected for this title (the same fake file came back 4 times).
            pool = f.list.filter { it.stream.url !in tried && it.addonName !in wrongAddons && it.stream.url?.let { u -> fileId(u) !in badFiles } != false && langFit(it) != LangLock.Fit.NO }.sortedByDescending { Ranker.score(it) }
            hiddenAll = f.forcedEmpty
            picked = when {
                pool.isEmpty() -> null
                prefer != null && !done -> pool.firstOrNull { it.stream.name == prefer } // same source as the last episode
                mode == "regex" && patterns.isNotEmpty() -> matchChain(pool, patterns.take(1))?.first ?: if (done) vm.autoPick(pool, "regex", opt("autoRegex")) else null
                else -> if (done || prefer == null) vm.autoPick(pool, "first", "", prefer) else null
            }
            picked != null || done
        }
        val s0 = picked ?: (if (pool.isNotEmpty()) vm.autoPick(pool, mode, opt("autoRegex"), prefer) else null)
        // Prefer your audio language (Hindi → Original…) among versions of the same file from the same addon.
        val s1 = s0?.let { a -> pool.filter { it.addonName == a.addonName && it.resolution() == a.resolution() }.minByOrNull { vm.langRank(it) }
            ?.takeIf { vm.langRank(it) < vm.langRank(a) } ?: a }
        // TV: above 1080p only when the same addon has no 1080p-or-lower copy in the same language.
        val s = if (BuildConfig.IS_TV && s1 != null) (tvQuickOrder(pool.filter { vm.langRank(it) <= vm.langRank(s1) }).firstOrNull()
            ?.takeIf { q -> q.isMovieBox() || q.isOtt() || q.isPlaylist() }
            ?: if (s1.resolution() > 1080) pool.filter { it.addonName == s1.addonName && it.resolution() in 1..1080 && vm.langRank(it) <= vm.langRank(s1) }.maxByOrNull { it.resolution() } ?: s1 else s1)
        else s1
        if (s == null) {
            failure = if (hiddenAll) "No streams match your forced stream filters." else "No stream found for this title."
            return@LaunchedEffect
        }
        known = pool
        candidates = pool.filter { it !== s }
        val extra = withTimeoutOrNull(1500) { subsJob.await() }.orEmpty()
        load(Now(s.stream.url!!, s.stream.subtitles.orEmpty() + extra, s.stream.name ?: s.addonName, s.addonName), resumeAt)
    }
    LaunchedEffect(firstFrame, buffering) { if (!firstFrame && now != null && failure == null) status = "Buffering…" }
    // "Serving" progress on the loading screen: eases to 90% over ~4 s (faster when ExoPlayer reports a real buffer),
    // creeps on slowly after that and jumps to 100% with the first frame. It never goes backwards.
    LaunchedEffect(status, loadTick, firstFrame) {
        if (firstFrame) { bufProgress = 1f; return@LaunchedEffect }
        if (!status.startsWith("Buffering")) return@LaunchedEffect
        val t0 = SystemClock.uptimeMillis()
        while (true) {
            val t = (SystemClock.uptimeMillis() - t0) / 4000f
            val eased = if (t < 1f) { val u = 1f - t; 0.9f * (1f - u * u * u) } else 0.9f + 0.08f * (1f - kotlin.math.exp(-(t - 1f)))
            val real = if (!usingVlc) ((player.bufferedPosition - resumeAt).toFloat() / 2500f).coerceIn(0f, 0.95f) else 0f
            bufProgress = maxOf(bufProgress, eased, real)
            delay(50)
        }
    }
    // Starting brightness (Playback > Brightness): applied once, when the video is first on screen.
    LaunchedEffect(firstFrame) {
        if (!firstFrame || brightApplied) return@LaunchedEffect
        brightApplied = true
        // TVs have their own picture settings: never touch the brightness there.
        if (BuildConfig.IS_TV || !isOn(opt("startBright"))) return@LaunchedEffect
        val act = ctx as? Activity ?: return@LaunchedEffect
        val saved = if (opt("startBrightMode") == "last") vm.playerPref("bright").toFloatOrNull() else null
        val level = (saved ?: ((opt("startBrightLevel").toFloatOrNull() ?: 50f) / 100f)).coerceIn(0.1f, 1f)
        act.window.attributes = act.window.attributes.apply { screenBrightness = level }
    }
    // Starting volume (Playback > Volume): applied once and quietly (no system slider); the phone's volume comes back on leaving.
    LaunchedEffect(firstFrame) {
        if (!firstFrame || volApplied) return@LaunchedEffect
        volApplied = true
        // TVs (and their sound bars) keep their own volume.
        if (BuildConfig.IS_TV || !isOn(opt("startVol"))) return@LaunchedEffect
        // Only for earphones / headphones / Bluetooth speakers; the phone's own speaker keeps the phone's volume.
        if (!externalAudio(audio)) return@LaunchedEffect
        val saved = if (opt("startVolMode") == "last") vm.playerPref("vol").toFloatOrNull() else null
        val level = (saved ?: ((opt("startVolLevel").toFloatOrNull() ?: 50f) / 100f)).coerceIn(0.1f, 1f)
        runCatching {
            val before = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, kotlin.math.round(level * maxVol).toInt().coerceIn(0, maxVol), 0)
            volBefore = before
        }
    }
    // 0.9.78 (phone): a quick look at the file once the picture is on — no seek index → labelled "Can't jump" (ranked
    // last, a jump moves to a copy that can); sound the phone can only decode in software → ranked after the others.
    LaunchedEffect(now?.url, firstFrame) {
        if (BuildConfig.IS_TV || !firstFrame || usingVlc) return@LaunchedEffect
        val u = now?.url ?: return@LaunchedEffect
        delay(2_000)
        if (now?.url != u || usingVlc) return@LaunchedEffect
        val progressive = StreamType.quick(u).let { it != StreamType.HLS && it != StreamType.DASH } && itemFor(u)?.isPlaylist() != true
        if (progressive && player.playbackState != Player.STATE_IDLE && player.duration > 0 && !player.isCurrentMediaItemSeekable && !Ranker.isUnseekableUrl(u, nameOf(u))) {
            Ranker.markUnseekable(u, nameOf(u))
            PlayTiming.late("this file has no seek index — a jump will move to a copy that can jump")
        }
        val am = runCatching { player.audioFormat?.sampleMimeType }.getOrNull()
        if (progressive && am != null && am in setOf(MimeTypes.AUDIO_TRUEHD, MimeTypes.AUDIO_DTS_HD, MimeTypes.AUDIO_DTS_X)) {
            val hw = withContext(Dispatchers.Default) { runCatching { androidx.media3.exoplayer.mediacodec.MediaCodecUtil.getDecoderInfos(am, false, false).isNotEmpty() }.getOrDefault(true) }
            if (!hw) Ranker.markAudioWeak(u, nameOf(u), am.substringAfter('/'))
        }
    }
    // 0.9.79: what really plays after you pick a quality (the button shows your pick).
    LaunchedEffect(qChosen) {
        if (BuildConfig.IS_TV || qChosen == "auto") return@LaunchedEffect
        delay(5_000)
        val vf = runCatching { player.videoFormat }.getOrNull()
        ActLog.add("PLAY", "quality picked: $qChosen · really plays: " + (vf?.let { "${it.width}×${it.height}" + (if (it.frameRate > 0) " ${"%.0f".format(it.frameRate)} fps" else "") } ?: "unknown"))
    }
    // 0.9.78 (phone, plugin mode): plugins that answer after the player started (Nuvio plugins, slow CloudStream
    // sites) join the backups and the ranking instead of waiting for a manual refresh. Plugin answers are shared, so
    // this asks nothing twice; it starts 4 s after the picture, so the start is exactly as fast as before.
    val lateAsked = remember { HashSet<String>() }
    LaunchedEffect(p.key, firstFrame) {
        if (BuildConfig.IS_TV || !firstFrame || !vm.pluginMode()) return@LaunchedEffect
        delay(4_000)
        if (!lateAsked.add(p.key)) return@LaunchedEffect
        var added = 0
        runCatching { withTimeoutOrNull(60_000) { vm.streamsFlow(type, p.key).first { (l, d) ->
            val have = (known + candidates).mapNotNullTo(HashSet()) { it.stream.url }
            val fresh = l.filter { s -> s.stream.url.let { it != null && it !in have && it !in tried && it != now?.url } }
            if (fresh.isNotEmpty()) {
                val add = withContext(Dispatchers.Default) { vm.filtered(fresh).list }.filter { !p.quick || vm.isQuick(it) }
                if (add.isNotEmpty()) {
                    known = (known + add).distinctBy { it.stream.url }
                    // Each one goes in at its rank; the order of the backups already there is kept.
                    val out = candidates.toMutableList()
                    add.sortedByDescending { Ranker.score(it) }.forEach { s ->
                        val sc = Ranker.score(s)
                        val at = out.indexOfFirst { Ranker.score(it) < sc }
                        if (at < 0) out += s else out.add(at, s)
                    }
                    candidates = out
                    added += add.size
                }
            }
            d
        } } }
        if (added > 0) ActLog.add("PLUGIN", "late answers: $added link(s) added to the backups · ${p.key}")
    }
    // The Full HD / Mid HD / Low menu is always there when Quick Start is on — also when playing from
    // Continue Watching, the sources list or a saved link: its streams are looked up in the background.
    LaunchedEffect(p.key) {
        if (!vm.qsActive()) return@LaunchedEffect
        delay(1500)
        if (quickList.isNotEmpty()) return@LaunchedEffect
        val l = cachedQuick(p.key) ?: runCatching { vm.quickStreams(type, p.key) }.getOrDefault(emptyList())
        if (quickList.isEmpty() && l.isNotEmpty()) {
            quickList = l
            known = (known + l).distinctBy { it.stream.url }
            // Show the level that matches what's playing.
            now?.url?.let { u -> vm.qualityMap(l).firstOrNull { it.first.id != "auto" && it.second?.stream?.url == u }?.let { quality = it.first.id } }
        }
    }

    // Episodes in order, for "Next episode".
    val episodes = remember(meta) {
        meta?.videos.orEmpty().filter { (it.season ?: 0) > 0 && it.episode != null }.sortedWith(compareBy({ it.season }, { it.episode }))
    }
    val nextEp = remember(episodes, p.key) {
        episodes.indexOfFirst { it.id == p.key }.let { i -> if (i >= 0) episodes.getOrNull(i + 1) else null }
            // TV 0.7.4: some addons name episodes differently from the key we play ("tt…:2:5"): find it by season and
            // episode number instead, so the Next episode pop-up still knows what comes next.
            ?: if (!BuildConfig.IS_TV) null else {
                val parts = p.key.split(":")
                val se = parts.getOrNull(parts.size - 2)?.toIntOrNull(); val ep = parts.lastOrNull()?.toIntOrNull()
                if (se == null || ep == null) null
                else episodes.firstOrNull { it.season == se && it.episode == ep + 1 } ?: episodes.firstOrNull { it.season == se + 1 && it.episode == 1 }
            }
    }
    val nextEpState = rememberUpdatedState(nextEp)

    LaunchedEffect(p.key) {
        if (meta == null || meta?.videos == null && type == "series") {
            vm.fullMeta(Meta(id = p.key.substringBefore(":"), type = type))?.let { meta = it }
        }
    }
    // Content advisory once the video is on screen.
    LaunchedEffect(p.key, firstFrame) {
        if (firstFrame && advisory.isEmpty() && isOn(opt("showAdvisory")) && p.key.startsWith("tt")) {
            val g = vm.parentalGuide(p.key.substringBefore(":"))
            if (g.isNotEmpty()) { advisory = g; showAdvisory = true; delay(9_000); showAdvisory = false }
        }
    }
    LaunchedEffect(p.key) { if (isOn(opt("skipIntro"))) segs = vm.segments(p.key) ?: (if (BuildConfig.IS_TV) Segments() else null) }
    // 0.9.7 (smartFinish): the credits start (as the player uses it) decides "watched" for Continue watching.
    LaunchedEffect(segs?.outro?.start_ms) { if (Feature.smartFinish) segs?.outro?.start_ms?.takeIf { it > 0 }?.let { SmartFinish.noteCredits(p.key, it) } }
    // 0.9.9: once the picture is on — the copy's speed, its kind and the correction learned for this show + kind.
    LaunchedEffect(firstFrame, now?.url, segs != null) {
        if (!firstFrame || segs == null) return@LaunchedEffect
        introFps = (if (usingVlc) 0f else player.videoFormat?.frameRate) ?: 0f
        introKind = IntroFix.kindOf(itemFor(now?.url.orEmpty()))
        introOff = IntroFix.offset(vm, p.key.substringBefore(":"), introKind)
        val k = IntroFix.speed(introFps)
        // TV 0.9.14: times for this copy's exact length from SkipDB (it shifts them to fit our file); introdb.app's stay
        // for whatever SkipDB doesn't have. Your learned correction is still added on top.
        val d = curDur()
        if (BuildConfig.IS_TV && d > 60_000) {
            val sk = runCatching { vm.skipDb(p.key, d) }.getOrNull()
            val base = segs
            if (sk != null && base != null && now?.url != null) {
                segs = base.copy(intro = sk.intro ?: base.intro, recap = sk.recap ?: base.recap, outro = sk.outro ?: base.outro)
                ActLog.add("PLAY", "Skip intro times: SkipDB for this copy's length (${fmtTime(d)})" + (sk.intro?.let { " · intro ${fmtTime(it.start_ms)}–${fmtTime(it.end_ms)}" } ?: ""))
            }
        }
        if (k != 1.0 || introOff != 0L) ActLog.add("PLAY", "Skip intro times fitted: " + listOfNotNull(
            if (k != 1.0) "25 fps copy (×%.3f)".format(k) else null, if (introOff != 0L) "learned %+.1f s (%s)".format(introOff / 1000.0, introKind) else null).joinToString(" · "))
    }
    LaunchedEffect(introSkips) {
        if (introSkips == 0) return@LaunchedEffect
        delay(15_500)
        val d = introLearn.sum; introLearn.at = 0
        if (d == 0L || kotlin.math.abs(d) > 30_000) return@LaunchedEffect
        introOff = IntroFix.learn(vm, p.key.substringBefore(":"), introKind, introOff, d)
        ActLog.add("PLAY", "Skip intro learned: off by %+.1f s for this show (%s) — next episodes use %+.1f s".format(d / 1000.0, introKind, introOff / 1000.0))
    }

    LaunchedEffect(player) {
        while (true) {
            pos = if (firstFrame) curPos() else resumeAt
            dur = curDur()
            buffered = curBuffered()
            delay(500)
        }
    }
    // Phones: keep a small copy of the picture every 10 s of playback, so seeking back always shows real frames.
    LaunchedEffect(thumbs, firstFrame) {
        val t = thumbs ?: return@LaunchedEffect
        if (BuildConfig.IS_TV || !firstFrame) return@LaunchedEffect
        while (true) {
            delay(2500)
            val at = curPos()
            val vv = videoView
            if (playing && at > 0 && vv != null && !t.has(at)) captureFrame(vv) { bmp -> if (bmp != null) t.put(at, bmp) }
        }
    }
    // Controls hide after 4 s — never while a finger is on the seek bar (scrubbing) or a remote seek is pending.
    // …and never while a finger is anywhere on the controls (choosing a button, sliding the button row): the 4 s start
    // again only after the finger lifts.
    LaunchedEffect(controls, poke, playing, panel, qualityMenu, pendingSeek, scrubbing, touchingControls, more, tvQ, tvPillMode) {
        if (controls && playing && panel == null && !more && !qualityMenu && !tvQ && !tvPillMode && pendingSeek == null && !scrubbing && !touchingControls) { delay(4000); controls = false; more = false }
    }
    LaunchedEffect(playing) { PipState.playing = playing }
    fun disableExoText() {
        if (!usingVlc) player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
    }
    // MovieBox: the other languages you rank highest get their start saved while this one plays; opening the audio list
    // saves the part at the current time too (switching language then starts at once).
    fun langOthers(): List<StreamItem> {
        val cur = now?.url ?: return emptyList()
        if (itemFor(cur)?.isMovieBox() != true) return emptyList()
        return vm.languageVersions((known + quickList).distinctBy { it.stream.url }, cur).filter { it.preferred && !it.current }.map { it.stream }
    }
    LaunchedEffect(firstFrame, now?.url) {
        if (!firstFrame || BuildConfig.IS_TV) return@LaunchedEffect
        if (itemFor(now?.url.orEmpty())?.isMovieBox() == true) otherLangsOpen = true
        delay(4_000)
        LangAhead.start(ctx, langOthers())
    }
    LaunchedEffect(panel) {
        if ((panel == "avsubs" || panel == "audio") && firstFrame && !BuildConfig.IS_TV) LangAhead.around(ctx, langOthers(), curPos(), curDur())
    }
    DisposableEffect(Unit) { onDispose { LangAhead.stop() } }
    // 0.9.83 (owner): after the picture the sources go on answering for 15 s; then the asking ends. Their links are kept for
    // other languages and as backup, and playlists are read for the languages inside.
    LaunchedEffect(firstFrame, p.key) {
        if (!firstFrame || BuildConfig.IS_TV || Together.active()) return@LaunchedEffect
        val t0 = SystemClock.elapsedRealtime()
        while (SystemClock.elapsedRealtime() - t0 < 45_000) {   // 0.9.85: the HD sources start 5 s into the film and get their time
            delay(1_500)
            val have = known.mapNotNullTo(HashSet()) { it.stream.url }
            val more = withContext(Dispatchers.Default) { vm.filtered(PluginSources.soFar(p.key)).list.filter { it.stream.url !in have } }
            if (more.isNotEmpty()) { known = (known + more).distinctBy { it.stream.url }; ManifestPeek.ask(more, 1_200) }
        }
        if (langWait == null) PluginSources.close(p.key)
    }
    // ───── Quick start + upgrade (phones) ─────
    // MovieBox starts at once; meanwhile a hidden, silent second player opens the best other file for your quality
    // (same language), from where you are. When ~12 s of it are saved — and it is the same cut (lengths within 2.5 s) —
    // "Upgrade to 4K" / "Upgrade quality" appears; tapping it switches using what is already saved.
    var upgrade by remember { mutableStateOf<UpgradeOffer?>(null) }
    /** The upgrade pop-up was shown for this video (it shows once; the file then waits in Quality). */
    var offeredOnce by remember(p.key) { mutableStateOf(false) }
    var upLeft by remember { mutableIntStateOf(0) }
    val upTried = remember { mutableSetOf<String>() }
    // Remember which link each language played from (switching back to a language plays that same link).
    LaunchedEffect(firstFrame, now?.url) {
        if (!firstFrame) return@LaunchedEffect
        val u = now?.url ?: return@LaunchedEffect
        itemFor(u)?.languagesOrOriginal()?.takeIf { it.size == 1 }?.forEach { urlByLang[it] = u }
    }
    // Every stop to buffer after the first picture is written to Play timing: when, which file / server, how much was
    // ready ahead, and whether anything else was downloading.
    LaunchedEffect(buffering, firstFrame) {
        if (!buffering || !firstFrame || usingVlc) return@LaunchedEffect
        val t0 = SystemClock.elapsedRealtime()
        val at = fmtTime(curPos())
        val it0 = now?.url?.let { itemFor(it) }
        val what = it0?.let { "${VisualTags.quality(it)} · ${VisualTags.primary(it)} · ${hostOf(it.stream.url)}" } ?: hostOf(now?.url)
        val br = runCatching { player.videoFormat?.bitrate?.takeIf { it > 0 }?.let { "%.1f Mbps file".format(it / 1e6) } }.getOrNull()
        val bg = if (it0?.isMovieBox() == true) "background saving may run" else "background saving: paused"
        PlayTiming.late(listOfNotNull("buffering at $at", what, br, bg).joinToString(" · "))
        try { snapshotFlow { buffering }.first { !it } } finally {
            PlayTiming.late("playing again after ${"%.1f".format((SystemClock.elapsedRealtime() - t0) / 1000f)} s (${runCatching { player.totalBufferedDuration / 1000 }.getOrDefault(0)} s ahead)")
        }
    }
    val ffNow by rememberUpdatedState(firstFrame)
    DisposableEffect(player) {
        val l = object : androidx.media3.exoplayer.analytics.AnalyticsListener {
            override fun onAudioInputFormatChanged(e: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, f: androidx.media3.common.Format, d: androidx.media3.exoplayer.DecoderReuseEvaluation?) {
                if (ffNow) PlayTiming.late("audio now: ${f.sampleMimeType?.substringAfter('/') ?: "?"} · ${f.channelCount} ch${if (f.bitrate > 0) " · ${f.bitrate / 1000} kbps" else ""}${f.language?.let { " · $it" } ?: ""}")
            }
            override fun onVideoInputFormatChanged(e: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, f: androidx.media3.common.Format, d: androidx.media3.exoplayer.DecoderReuseEvaluation?) {
                val hdr = HdrRule.isHdr(f)
                if (ffNow) PlayTiming.late("video now: ${f.width}×${f.height}${if (f.bitrate > 0) " · %.1f Mbps".format(f.bitrate / 1e6) else ""}${if (f.frameRate > 0) " · ${"%.0f".format(f.frameRate)} fps" else ""} · ${if (hdr) "HDR" else "SDR"} · ${f.sampleMimeType?.substringAfter('/') ?: "?"}")
                if (hdr && HdrRule.banned(vm)) {
                    ActLog.add("SWITCH", "HDR picture while \"no HDR\" is set (${now?.url?.let { itemFor(it) }?.let { Public.streamName(it) } ?: "?"})" + if (hdrBackTo != null) " — going back" else " — no earlier stream to go back to")
                    if (hdrBackTo != null) hdrHit = true
                }
            }
            override fun onVideoDecoderInitialized(e: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, name: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
                PlayTiming.late("video decoder: $name (${if (shadow === player) "texture view" else "surface view"})")
            }
            var dropped = 0; var dropT = SystemClock.elapsedRealtime()
            override fun onDroppedVideoFrames(e: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) {
                dropped += droppedFrames
                tvDrops += droppedFrames
                if (droppedFrames > 0) tvDropAt = SystemClock.elapsedRealtime()
                val t = SystemClock.elapsedRealtime()
                if (t - dropT >= 10_000) {
                    if (dropped >= 10) PlayTiming.late("frames dropped: $dropped in ${(t - dropT) / 1000} s (${player.videoFormat?.let { "${it.height}p ${"%.0f".format(it.frameRate)} fps ${it.sampleMimeType?.substringAfter('/')}" } ?: "?"}, ${if (shadow === player) "texture view" else "surface view"})")
                    dropped = 0; dropT = t
                }
            }
        }
        player.addAnalyticsListener(l)
        onDispose { runCatching { player.removeAnalyticsListener(l) } }
    }
    // The HD file that really played (first picture) is remembered for this title (2 days): next time it's made ready
    // on the title page.
    LaunchedEffect(firstFrame, now?.url) {
        if (!firstFrame || BuildConfig.IS_TV) return@LaunchedEffect
        val it0 = now?.url?.let { itemFor(it) } ?: return@LaunchedEffect
        if (!it0.isMovieBox() && !it0.isPlaylist() && it0.effectiveRes() >= 1080) HdMemo.put(ctx, p.key, it0)
    }
    // ── Quick play → HD: while MovieBox plays, 2 Full HD files and 1 4K file (best working servers, your language) are made
    //    ready in the background: the server is checked and only the file's start and its index (end of the file) are
    //    saved — then any of them opens in about a second from wherever you are. Links come from every addon; CNCVerse was
    //    already asked on the title page and is asked once more ~20 s after the start (its server has found them all by then).
    // Started once per video (a picture that drops and comes back must not start the search a second time).
    var everPictured by remember(p.key) { mutableStateOf(false) }
    LaunchedEffect(firstFrame) { if (firstFrame) everPictured = true }
    LaunchedEffect(everPictured, p.key) {
        if (!everPictured || BuildConfig.IS_TV || usingVlc || !isOn(opt("qsUpgrade")) || !vm.upgradeAllowed()) return@LaunchedEffect
        if (vm.pluginMode()) return@LaunchedEffect      // plugin mode: "Upgrade to 4K" below
        val nowUrl = now?.url ?: return@LaunchedEffect
        val cur = itemFor(nowUrl) ?: StreamItem(now?.addon ?: "", StreamInfo(url = nowUrl, name = now?.source))
        // Searched while what plays is a quick / lower-quality file (MovieBox, a playlist, or under Full HD).
        if (!cur.belowFullHd() || hdReady.isNotEmpty()) return@LaunchedEffect
        val pool = java.util.concurrent.ConcurrentHashMap<String, StreamItem>()
        fun add(l: List<StreamItem>) = l.forEach { s0 -> s0.stream.url?.let { u -> pool.putIfAbsent(u, s0) } }
        // From the first picture: CNCVerse every 2 s (only CNCVerse) until a Vegamovies file comes, at most 20 s. No
        // Vegamovies in 20 s (or none of its files works): HdHub. Elite on → only on Wi-Fi (checked above).
        val slowNames = vm.slowStreamAddons(type, p.key).map { it.label() }.toSet()
        add(SlowAddons.links.value[p.key].orEmpty())
        var hdHubOn = false
        var cncDone = false
        val needHd = kotlinx.coroutines.CompletableDeferred<Unit>()
        val smartCnc = AutoPlayRules.smart
        val cncMs = if (smartCnc) AutoPlayRules.current.value.giveUpSec * 1000L else 20_000L
        PlayTiming.late(if (smartCnc) "HD: CNCVerse on the smart schedule (up to ${cncMs / 1000} s) for a Vegamovies file" else "HD: asking CNCVerse every 2 s (up to 20 s) for a Vegamovies file")
        val gather = scope.launch {
            val got = askCncverse(vm, type, p.key, forMs = cncMs) { l -> add(vm.filtered(l).list); l.any { it.isVegamovies() } }
            add(vm.filtered(got).list)
            val vega = got.any { it.isVegamovies() }
            PlayTiming.late(if (vega) "HD: Vegamovies file found — CNCVerse no longer asked" else "HD: no Vegamovies in ${cncMs / 1000} s (${got.size} CNCVerse links) — HdHub next")
            cncDone = true
            if (vega) needHd.await()
            hdHubOn = true
            val hd = vm.addons.value.filter { it.label().contains("hdhub", true) || it.manifest.name.contains("hdhub", true) }.map { it.label() }.toSet()
            if (hd.isNotEmpty()) runCatching { vm.streamsFlow(type, p.key, only = hd).collect { (l, _) -> add(vm.filtered(l).list) } }
        }
        try {
            val curLang = vm.langRank(cur)
            val tried = HashSet<String>()
            fun eligible(tier: Int): List<StreamItem> = vm.rankedCandidates(
                pool.values.filter { !it.isMovieBox() && it.stream.url !in tried && it.stream.url?.startsWith("http") == true && Ranker.tier(it.effectiveRes()) == tier &&
                    (hdHubOn || it.addonName in slowNames) },
                if (tier >= 4) "4k" else "fhd", quickOnly = false,
            ).filter { !Ranker.isDead(it) && !Ranker.keepsFailing(it) && !it.unplayableHere() && !it.isHeavy() && HostStats.penalty(it.stream.url.orEmpty()) == 0 && !AutoPlayRules.blocked(it.stream.url) }
                // Only files you can jump inside: no streaming playlists from these servers (many can't seek) and no
                // groups the Source Test found unseekable.
                .filter { !it.isPlaylist() }
                .filter { vm.langRank(it) <= curLang || "multi" in it.languages() }
                // Vegamovies first, then your picture preference (SDR first by default).
                .sortedWith(compareBy<StreamItem>({ if (it.isVegamovies()) 0 else 1 }, { AutoPlayRules.hostRank(it.stream.url) }, { PicturePref.rank(vm, it) }))
            /** Server check + start and index saved. */
            suspend fun ready(c: StreamItem): Boolean {
                val url = c.stream.url!!
                tried += url
                val label = "${Prepare.qualityName(c.effectiveRes())} · ${Ranker.labelOf(Ranker.groupKey(c))}"
                StreamCache.register(c)
                val pr = StreamCache.probe(url)
                val playlist = isPlaylistLink(c, url)
                if (!pr.ok || playlist || !pr.seekable || pr.size <= 0) {
                    PlayTiming.late("HD: $label refused (${pr.error ?: "HTTP ${pr.status}"}${if (pr.ok && !pr.seekable) ", can't jump inside" else ""})")
                    if (Ranker.isDeadReason(pr.status, pr.type, url)) Ranker.markDeadUrl(url)
                    return false
                }
                // 0.9.79: only the tiny check above — nothing is saved before you tap Upgrade (the tap opens the file quietly
                // and fades it in at the same frame).
                PlayTiming.late("HD: $label answers — offered (nothing prepared until tapped)")
                return true
            }
            val t0 = SystemClock.elapsedRealtime()
            while (SystemClock.elapsedRealtime() - t0 < 150_000) {
                // Saving in the background only while the quick playlist plays and nothing is buffering (the file you
                // watch gets the whole connection).
                if (now?.url?.let { itemFor(it) }?.belowFullHd() != true) break
                if (buffering) { delay(1_000); continue }
                val fhd = hdReady["fhd"].orEmpty(); val uhd = hdReady["4k"].orEmpty()
                if (fhd.size >= 2 && uhd.isNotEmpty()) break
                val next = (if (fhd.size < 2) eligible(3).firstOrNull()?.let { "fhd" to it } else null)
                    ?: (if (uhd.isEmpty()) eligible(4).firstOrNull()?.let { "4k" to it } else null)
                if (next == null) { if (cncDone && !needHd.isCompleted) needHd.complete(Unit); delay(1_500); continue }
                // Smart logic: the next three candidates get their one-byte check at the same time; the ones that refuse
                // are skipped at once, so the first working server is saved without waiting for each failure in turn.
                if (smartCnc) {
                    val group = eligible(if (next.first == "4k") 4 else 3).take(3)
                    if (group.size > 1) {
                        val bad = kotlinx.coroutines.coroutineScope {
                            group.map { c -> async { c to StreamCache.probe(c.stream.url!!) } }.map { it.await() }
                        }.filter { (c, pr) -> !pr.ok || (!isPlaylistLink(c, c.stream.url!!) && (!pr.seekable || pr.size <= 0)) }
                        bad.forEach { (c, pr) ->
                            val u = c.stream.url!!
                            tried += u
                            if (Ranker.isDeadReason(pr.status, pr.type, u)) Ranker.markDeadUrl(u)
                            PlayTiming.late("HD: ${Ranker.labelOf(Ranker.groupKey(c))} refused in the quick check (${pr.error ?: "HTTP ${pr.status}"})")
                        }
                        if (bad.any { it.first.stream.url == next.second.stream.url }) continue
                    }
                }
                if (ready(next.second)) hdReady = hdReady + (next.first to (hdReady[next.first].orEmpty() + next.second))
            }
            if (hdReady.isEmpty()) PlayTiming.late("HD: nothing ready (${pool.size} links seen)")
        } finally { gather.cancel() }
    }
    // ── Plugin mode: "Upgrade to 4K". The 4K links of the plugins picked in Quick Start › Upgrade to 4K are ranked with
    //    your filters (quality, audio, picture tags), the best is checked and its start + index saved (playlists need
    //    nothing saved), then the button pops up; one tap plays it from the same second.
    LaunchedEffect(everPictured, p.key) {
        if (!everPictured || BuildConfig.IS_TV || usingVlc || !vm.pluginMode()) return@LaunchedEffect
        val names = vm.qs4kNames().ifEmpty { return@LaunchedEffect }
        // The Netflix-type swap comes first (three downloads at once would slow all of them).
        delay(300); withTimeoutOrNull(20_000) { while (ottSwapping) delay(500) }
        // Not while the film is starting: after a minute of playing, with 30 s loaded ahead (the 4K search and its saving
        // used to take the connection from the film — buffering in 0.8.2).
        run { var ok = 0L; while (ok < 60_000) { delay(1_000); if (isPlayingNow() && !buffering && curBuffered() - curPos() >= 30_000) ok += 1_000 } }
        val cur0 = now?.url?.let { itemFor(it) }
        if (cur0 != null && cur0.effectiveRes() >= 2160) return@LaunchedEffect
        PlayTiming.late("4K: asking ${names.size} plugin(s) for a 4K link")
        val pool = java.util.concurrent.ConcurrentHashMap<String, StreamItem>()
        var done = false
        fun ask() = scope.launch {
            runCatching { vm.streamsFlow(type, p.key, only = names).collect { (l, d) -> l.forEach { s0 -> s0.stream.url?.let { u -> pool.putIfAbsent(u, s0) } }; done = d } }
            done = true
        }
        var gather = ask()
        var asks = 1; var lastAsk = SystemClock.elapsedRealtime(); var candsLogged = false
        try {
            val tried = HashSet<String>()
            val t0 = SystemClock.elapsedRealtime()
            while (SystemClock.elapsedRealtime() - t0 < 180_000 && hdReady["4k"].isNullOrEmpty()) {
                if (buffering) { delay(1_000); continue }
                val cands = vm.rankedCandidates(vm.filtered(pool.values.toList()).list.filter { it.effectiveRes() >= 2160 && it.stream.url !in tried }, "4k", quickOnly = false)
                    .filter { !Ranker.isDead(it) && !Ranker.keepsFailing(it) && !it.unplayableHere() && !(HdrRule.banned(vm) && (HdrRule.named(it) || it.stream.url in hdrBlocked)) }
                    .sortedWith(compareBy<StreamItem>({ if (it.isVega() && vm.langRank(it) < vm.qsLangs().size) 0 else 1 }, { vm.langRank(it) }, { PicturePref.rank(vm, it) }))
                if (cands.isNotEmpty() && tried.isEmpty() && !candsLogged) candsLogged = true
                if (cands.isNotEmpty() && tried.isEmpty() && candsLogged && SystemClock.elapsedRealtime() - t0 < 1_600) PlayTiming.late("4K: ${cands.size} candidate(s), best first: " + cands.take(3).joinToString(" / ") { "${Public.streamName(it)} (${it.languagesOrOriginal().joinToString("+")})" })
                // VegaMovies / RogMovies get the first 25 s; only then 4KHDHub, HDHub4U and the rest.
                val vegaOnly = SystemClock.elapsedRealtime() - t0 < 25_000
                val c = (if (vegaOnly) cands.filter { it.isVega() } else cands).firstOrNull { !Ranker.knownUnseekable(it) }
                if (c == null) {
                    // Nothing yet: the plugins are asked again every 30 s for the full 3 minutes (slow sites answer late,
                    // and links that expired — 403 — come back fresh), instead of giving up after the first answer.
                    if (done && asks < 2 && SystemClock.elapsedRealtime() - t0 >= 120_000) {
                        gather.cancel(); PluginSources.forget(p.key); done = false; asks++; lastAsk = SystemClock.elapsedRealtime()
                        PlayTiming.late("4K: asking the plugins again (round $asks, ${pool.size} links so far)")
                        gather = ask()
                    }
                    delay(1_500); continue
                }
                val url = c.stream.url!!
                tried += url
                val label = "${Prepare.qualityName(c.effectiveRes())} · ${c.addonName.removePrefix("CloudStream · ")}"
                StreamCache.register(c)
                if (isPlaylistLink(c, url)) { hdReady = hdReady + ("4k" to listOf(c)); PlayTiming.late("4K: $label ready (playlist)"); break }
                val pr = StreamCache.probe(url)
                if (!pr.ok || !pr.seekable || pr.size <= 0) {
                    if (pr.ok && !pr.seekable) Ranker.markUnseekable(url)
                    PlayTiming.late("4K: $label refused (${pr.error ?: "HTTP ${pr.status}"}${if (pr.ok && !pr.seekable) ", can't jump inside" else ""})")
                    // An expired link (403/410): asked again soon, so a fresh one can come back.
                    if (pr.status == 403 || pr.status == 410) pool.remove(url)
                    continue
                }
                // 0.9.79: the tiny check above (the server answers, the file can jump, its size) is all that runs before the
                // button shows — nothing is saved until you tap it; the tap opens it quietly and freeze-fades it in at the
                // same frame (a file that can't really jump is caught there and the usual switch is used).
                hdReady = hdReady + ("4k" to listOf(c)); PlayTiming.late("4K: $label answers — button shown (nothing prepared until tapped)")
            }
            if (hdReady["4k"].isNullOrEmpty()) PlayTiming.late("4K: nothing ready (${pool.size} plugin links seen)")
        } finally { gather.cancel() }
    }
    // ── TV: better quality, no background saving. Quick play starts; CNCVerse (asked on the title page) is asked again if
    //    it hasn't answered with a Vegamovies file yet. When one comes it goes first in 4K / Full HD / Mid HD and the green
    //    pill pops up (OK = play it from the same second). Nothing from Vegamovies in 90 s: the top HdHub file instead.
    LaunchedEffect(everPictured, p.key) {
        if (!BuildConfig.IS_TV || !everPictured || usingVlc) return@LaunchedEffect
        val t0 = SystemClock.elapsedRealtime()
        fun cur() = now?.url?.let { itemFor(it) }
        val startItem = cur()
        if (startItem == null || !(startItem.isPlaylist() || startItem.isMovieBox()) || startItem.isVegaRog()) return@LaunchedEffect
        // TV 0.8.7: on a 1 GB stick the better-quality search waits until the film has played 20 s — starting it with the
        // film (dozens of file-site connections at once) got the app closed for memory.
        if (TvWeak.on) delay(20_000)
        if (SlowAddons.links.value[p.key].orEmpty().none { it.isVegamovies() }) launch {
            PlayTiming.late("TV: asking CNCVerse again for a Vegamovies file")
            val got = runCatching { askCncverse(vm, type, p.key, forMs = 60_000) { l -> l.any { it.isVegamovies() } } }.getOrDefault(emptyList())
            if (got.isNotEmpty()) known = (known + vm.filtered(got).list).distinctBy { it.stream.url }
        }
        var offered: String? = null
        while (SystemClock.elapsedRealtime() - t0 < 10 * 60_000L) {
            val c = cur()
            if (c == null || !(c.isPlaylist() || c.isMovieBox())) { tvUp = null; break }
            // TV 0.9.14: also every HD file the plugins already found for this title (4K HDHUB, UHDMovies, HDHub4u…), not
            // only CNCVerse's VegaMovies — nothing is asked again for it.
            val pool = (known + quickList + SlowAddons.links.value[p.key].orEmpty() + PluginSources.answered(p.key)).distinctBy { it.stream.url }
            val g = withContext(Dispatchers.Default) { runCatching { vm.tvGroups(vm.filtered(pool).list) }.getOrDefault(emptyMap()) }
            // Fire TV sticks: Full HD first (4K only when no Full HD copy exists).
            // Only something at least as sharp as what plays, and Full HD or better (0.7 offered a 720p over a 1080p stream).
            val curRes = c.effectiveRes()
            if (tv60At == 0L && g["1080p 60fps"].orEmpty().isNotEmpty()) { tv60At = SystemClock.elapsedRealtime(); PlayTiming.late("TV: 60fps copy found (Quality › 1080p 60fps)") }
            // TV 0.8.5: VegaMovies / RogMovies first; a TV that plays 4K is offered 4K ("Upgrade to 4K"), else 1080p.
            val target = if (TvWeak.k4 && g["4K"].orEmpty().isNotEmpty()) "4K" else "1080p"
            // Your audio language is kept: only copies in a language as good as the one playing (or with several tracks).
            fun langOk(x: StreamItem) = vm.langRank(x) <= vm.langRank(c) || "multi" in x.languages()
            val vega = g[target].orEmpty().firstOrNull { it.isVegaRog() && it.effectiveRes() >= maxOf(curRes, 1080) && langOk(it) }
            if (vega != null) {
                if (offered != vega.stream.url) {
                    offered = vega.stream.url
                    tvUp = vega; tvUpFallback = false; tvUpHidden = false; tvUpAt = SystemClock.elapsedRealtime()
                    PlayTiming.late("TV: ${vega.addonName.removePrefix("CloudStream · ")} ${VisualTags.quality(vega)} ready — upgrade offered")
                }
                break
            }
            // TV 0.9.14: 4K HDHUB / UHDMovies / HDHub4u files are offered as well (after 25 s without VegaMovies / RogMovies).
            if (offered == null && SystemClock.elapsedRealtime() - t0 > 25_000) {
                fun hdFile(x: StreamItem) = Regex("(?i)hdhub|uhd ?movies|4k ?hd").containsMatchIn(x.addonName + " " + (x.stream.name ?: ""))
                val hd = g[target].orEmpty().firstOrNull { hdFile(it) && !it.isPlaylist() && it.effectiveRes() >= maxOf(curRes, 1080) && langOk(it) }
                    ?: g[target].orEmpty().firstOrNull { !it.isMovieBox() && !it.isPlaylist() && !it.isOtt() && it.effectiveRes() >= maxOf(curRes, 1080) && langOk(it) }
                if (hd != null) {
                    offered = hd.stream.url
                    tvUp = hd; tvUpFallback = true; tvUpHidden = false; tvUpAt = SystemClock.elapsedRealtime()
                    PlayTiming.late("TV: no VegaMovies / RogMovies in 25 s — ${VisualTags.quality(hd)} offered")
                }
            }
            delay(3_000)
        }
    }
    // TV: no internet → say so at once (it used to spin through every server for 30 s), and start again when it's back.
    LaunchedEffect(Unit) {
        if (!BuildConfig.IS_TV) return@LaunchedEffect
        val cm = ctx.getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager ?: return@LaunchedEffect
        fun online(): Boolean = runCatching {
            val n = cm.activeNetwork ?: return@runCatching false
            cm.getNetworkCapabilities(n)?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        }.getOrDefault(true)
        val offlineMsg = "Your TV is offline. It will start again by itself when the internet is back."
        while (true) {
            delay(2_000)
            val on = online()
            if (!on && !firstFrame && failure == null) { PlayTiming.mark("TV offline — waiting for the internet", once = "offline"); failure = offlineMsg }
            else if (on && failure == offlineMsg) { failure = null; findRequest = if (findRequest < 1) 2 else findRequest + 1 }
        }
    }
    // TV: "Watch together" was chosen on the title page — open its panel once the picture is on.
    LaunchedEffect(firstFrame) {
        if (BuildConfig.IS_TV && firstFrame && TvFlags.openTogether) { TvFlags.openTogether = false; delay(600); panel = "together" }
    }
    // TV: the pill hides itself after 30 s (it comes back with the controls); the keys go back to the video when the
    // Quality bubble closes.
    LaunchedEffect(tvUp, tvUpLeft == 0) { if (tvUp != null && tvUpLeft == 0) { tvZone = if (tvZone == "upg") "bar" else tvZone } }
    LaunchedEffect(tvQ) { if (BuildConfig.IS_TV && !tvQ) { delay(40); runCatching { rootFocus.requestFocus() } } }
    // Sources by visual tag: the first file of the top three groups gets its start + index saved (opens in about a second
    // when picked). At most 5 files are saved ahead in all (with the HD ones); a file already saved isn't saved twice.
    LaunchedEffect(firstFrame, p.key) {
        if (!firstFrame || BuildConfig.IS_TV || usingVlc) return@LaunchedEffect
        // After 90 s of smooth playing with 30 s loaded ahead (never while the film itself needs the connection).
        run { var ok = 0L; while (ok < 90_000) { delay(1_000); if (isPlayingNow() && !buffering && curBuffered() - curPos() >= 30_000) ok += 1_000 } }
        val all = withTimeoutOrNull(30_000) { runCatching { vm.allStreams(type, p.key) }.getOrNull() }.orEmpty()
        val list = vm.filtered((known + all + SlowAddons.links.value[p.key].orEmpty()).distinctBy { it.stream.url }
            .filter { !Ranker.isDead(it) && !Ranker.keepsFailing(it) && HostStats.penalty(it.stream.url.orEmpty()) == 0 && !it.unplayableHere() && !it.isMovieBox() }).list
            .sortedWith(compareByDescending<StreamItem> { Ranker.score(it) }.thenByDescending { it.effectiveRes() })
        if (!vm.upgradeAllowed()) return@LaunchedEffect
        for ((tagName, files) in tagGroups(list, PicturePref.order(vm)).take(3)) {
            // Only while the quick playlist plays and nothing is buffering.
            while (buffering) delay(1_000)
            if (now?.url?.let { itemFor(it) }?.isPlaylist() != true) break
            val c = files.first()
            val url = c.stream.url ?: continue
            val hd = hdReady.values.flatten().mapNotNull { it.stream.url }.toSet()
            if (url in hd || url in tagReady) continue
            if (hd.size + tagReady.size >= 5) break
            StreamCache.register(c)
            val pr = StreamCache.probe(url)
            val playlist = isPlaylistLink(c, url)
            if (!pr.ok || (!playlist && (!pr.seekable || pr.size <= 0))) { PlayTiming.late("Sources: $tagName first file refused (or can't jump inside)"); continue }
            val ok = playlist || withTimeoutOrNull(45_000) {
                kotlinx.coroutines.coroutineScope {
                    val head = async { StreamCache.saveParts(ctx, url, 0, minOf(3L * 1024 * 1024, pr.size), 1, null) { } }
                    val mp4 = url.contains(".mp4", true) || c.fileName()?.endsWith(".mp4", true) == true
                    val t = if (mp4) minOf(24L * 1024 * 1024, pr.size / 60) else minOf(8L * 1024 * 1024, pr.size / 200)
                    val tail = async { if (pr.size > 40L * 1024 * 1024) StreamCache.saveParts(ctx, url, pr.size - t, t, 2, null) { } else null }
                    head.await() == null && tail.await() == null
                }
            } == true
            if (ok) { tagReady = tagReady + url; PlayTiming.late("Sources: $tagName · ${VisualTags.quality(c)} ready") }
        }
    }
    // The offer: as soon as a Full HD (or, with 4K chosen, a 4K) file is ready — 30 s count down; after any jump, 5 s of
    // playing at the new place, then 30 s again. One tap switches to it (its start and index are already saved).
    // Keyed on the picture too: an HD file that got ready while the picture was briefly away still gets its offer.
    LaunchedEffect(hdReady.isNotEmpty(), now?.url, firstFrame) {
        upgrade = null
        if (hdReady.isEmpty() || !firstFrame) return@LaunchedEffect
        // Shown once per video: afterwards the ready file waits in Quality (a "4K READY" badge), so nothing is
        // downloaded again around every jump (it was re-offered — and re-saved — after each buffer or seek).
        if (offeredOnce) return@LaunchedEffect
        val cur = now?.url?.let { itemFor(it) } ?: StreamItem(now?.addon ?: "", StreamInfo(url = now?.url))
        // Offered whenever what plays is lower quality than the ready file (it used to need a MovieBox file playing,
        // so after other quick sources started first, the pill never came).
        val best = (hdReady["4k"].orEmpty() + hdReady["fhd"].orEmpty()).maxOfOrNull { it.effectiveRes() } ?: 0
        if (!cur.belowFullHd() && cur.effectiveRes() >= best) { PlayTiming.late("HD: offer skipped — already playing ${cur.effectiveRes()}p"); return@LaunchedEffect }
        (upCooldownUntil - SystemClock.elapsedRealtime()).takeIf { it > 0 }?.let { delay(it) }
        suspend fun playedInARow(ms: Long) {
            var acc = 0L; var last = curPos(); var lastT = SystemClock.elapsedRealtime()
            while (acc < ms) {
                delay(250)
                val p0 = curPos(); val t0 = SystemClock.elapsedRealtime(); val dt = t0 - lastT
                acc = if (isPlayingNow() && (p0 - last) in 0..(dt * 3 + 1_500)) acc + dt else 0L
                last = p0; lastT = t0
            }
        }
        var round = 0
        while (true) {
            val pick = (if (quality == "4k") hdReady["4k"]?.firstOrNull { it.stream.url !in upTried } else null)
                ?: hdReady["fhd"]?.firstOrNull { it.stream.url !in upTried } ?: hdReady["4k"]?.firstOrNull { it.stream.url !in upTried } ?: return@LaunchedEffect
            // After a jump: a few MB of the HD file saved at the new spot first, so the tap is instant there too.
            if (round++ > 0) pick.stream.url?.let { u -> saveAround(ctx, u, curPos(), dur) }
            upgrade = UpgradeOffer(pick, pick.effectiveRes() >= 2160)
            offeredOnce = true
            PlayTiming.late("HD: Upgrade quality shown (${Prepare.qualityName(pick.effectiveRes())}) — once; then it waits in Quality")
            var left = 30
            var jumped = false
            while (left > 0) {
                upLeft = left
                val before = curPos()
                delay(1_000)
                if (upgrade == null) return@LaunchedEffect
                val here = curPos()
                if (here < before - 1_500 || here > before + 4_000) { jumped = true; break }
                if (isPlayingNow()) left--
            }
            upgrade = null
            if (!jumped || round > 0) return@LaunchedEffect
            // Jumped while it was showing: one more short showing after 5 s of playing at the new place.
            playedInARow(5_000)
        }
    }
    // The upgraded HD file stalls (buffering 8 s while playing): back to MovieBox too.
    LaunchedEffect(buffering, now?.url, firstFrame) {
        if (!buffering || !firstFrame || upgradedUrl == null || now?.url != upgradedUrl) return@LaunchedEffect
        delay(8_000)
        // Right after a jump the 4K file needs time to load from the new point: give it a full minute.
        val sinceJump = SystemClock.uptimeMillis() - seekedAt
        if (sinceJump < 60_000) delay(60_000 - sinceJump)
        if (buffering && now?.url == upgradedUrl) backToMovieBox("stalled after waiting")
    }
    // Online subtitles drawn by the app, in step with the video (moved by "Adjust timing"); while Size is dragged, two
    // sample lines (one line, then two) show at the real size and place.
    LaunchedEffect(ext, subOffsetMs, subRatio, subPreview) {
        if (subPreview) {
            var i = 0
            while (true) {
                cues = listOf(Cue.Builder().setText(if (i % 2 == 0) "Where did you put the keys?" else "I left them on the table,\nright next to your phone.").build())
                i++; delay(1400)
            }
        }
        val e = ext
        if (e == null) { cues = emptyList(); return@LaunchedEffect }
        while (true) {
            val t = ((curPos() - subOffsetMs) / subRatio).toLong()
            cues = stackCues(ExtSubs.at(e.cues, t).map { Cue.Builder().setText(it.text).build() })
            delay(80)
        }
    }
    var syncTick by remember { mutableIntStateOf(0) }
    /** Online subtitles downloaded for this video (up to five) — auto sync picks the one that fits the talking best. */
    var subCands by remember { mutableStateOf<List<ExtActive>>(emptyList()) }
    /** The shown online subtitle was picked by the app (so auto sync may swap it for a better-fitting one). */
    var autoPickedSub by remember { mutableStateOf(false) }
    /** What auto sync is doing (shown under Adjust timing). */
    var syncNote by remember { mutableStateOf("") }
    /** "Sync now": line the online subtitle up with the speech heard so far (the last 3 minutes). Quiet: the result
     *  shows under Adjust timing only, never as a popup. */
    fun syncNow() {
        val e = ext ?: return
        val t = curPos()
        syncNote = "Syncing…"
        scope.launch {
            val f = withContext(kotlinx.coroutines.Dispatchers.Default) { Speech.fit(e.cues, t - 240_000, t, subOffsetMs, subRatio) }
            syncNote = when {
                f != null && Speech.lastWhy == "moved" -> { subOffsetMs = f.offsetMs; subRatio = f.ratio; manualSync = false
                    ActLog.add("SUBSYNC", "sync now: ${f.offsetMs} ms ×${"%.4f".format(f.ratio)} fit ${"%.2f".format(f.fit)}")
                    "Synced " + (if (f.offsetMs > 0) "+" else "") + "%.1f s".format(f.offsetMs / 1000f) + (if (f.ratio != 1.0) " · frame rate fixed" else "") }
                Speech.lastWhy == "ok" -> "In step ✓"
                else -> "Needs a little more talking — try again in ~30 s"
            }
        }
    }
    // Subtitle auto sync (StreamX): listen once at the start until there's enough talking, sync once, then only check
    // again every 30 minutes (or right away when Sync is tapped). Silent: no popups, just a note under Adjust timing.
    LaunchedEffect(ext?.sub?.url, syncTick) {
        val e0 = ext ?: run { syncNote = ""; return@LaunchedEffect }
        if (!isOn(opt("subAutoSync")) || usingVlc) { syncNote = ""; return@LaunchedEffect }
        // Another subtitle file: its timing starts from 0 again (the last file's shift doesn't carry over).
        if (syncTick == 0 && !manualSync) { subOffsetMs = 0L; subRatio = 1.0 }
        var e = e0
        /** One check (off the main thread): the best-fitting subtitle, its timing for the last 4 minutes heard, and the fit. */
        suspend fun check(): SyncFit? {
            if (manualSync || ext?.sub?.url != e.sub.url || !isPlayingNow()) return null
            val t = curPos()
            val cands = if (autoPickedSub) subCands else listOf(e)
            val off = subOffsetMs; val ratio = subRatio
            val scored = withContext(kotlinx.coroutines.Dispatchers.Default) {
                cands.mapNotNull { c -> Speech.fit(c.cues, t - 240_000, t, if (c.sub.url == e.sub.url) off else 0L, if (c.sub.url == e.sub.url) ratio else 1.0)?.let { c to it } }
            }
            if (scored.isEmpty()) return null
            val (bestSub, fit) = scored.maxBy { it.second.fit }
            if (bestSub.sub.url != e.sub.url && fit.fit >= 0.7f) { e = bestSub; ext = bestSub }
            return fit
        }
        // Listens from the start and checks every 15 s (the first time after 25 s). The timing moves only when it's sure:
        // the same timing found twice in a row for the first lock, then 3 times (4 for shifts over 8 s) and a good fit.
        syncNote = "Auto sync: listening · in step (0.0 s)"
        var cand: SyncFit? = null; var agree = 0; var locked = false
        delay(10_000L)
        while (true) {
            delay(15_000L)
            if (manualSync || ext?.sub?.url != e.sub.url) return@LaunchedEffect
            val f = check() ?: continue
            if (kotlin.math.abs(f.offsetMs - subOffsetMs) < 300 && f.ratio == subRatio) { cand = null; agree = 0
                syncNote = "Auto sync: listening · in step (" + (if (subOffsetMs > 0) "+" else "") + "%.1f s)".format(subOffsetMs / 1000f); continue }
            val c0 = cand
            if (c0 != null && kotlin.math.abs(f.offsetMs - c0.offsetMs) < 300 && f.ratio == c0.ratio) agree++ else { cand = f; agree = 1 }
            val need = if (!locked) 2 else if (kotlin.math.abs(f.offsetMs) > 8_000) 4 else 3
            if (agree >= need && f.fit >= 0.6f) {
                subOffsetMs = f.offsetMs; subRatio = f.ratio; cand = null; agree = 0; locked = true
                syncNote = "Auto sync: in step (" + (if (f.offsetMs > 0) "+" else "") + "%.1f s)".format(f.offsetMs / 1000f) + (if (f.ratio != 1.0) " · frame rate fixed" else "")
                ActLog.add("SUBSYNC", "moved to ${f.offsetMs} ms ×${"%.4f".format(f.ratio)} (fit ${"%.2f".format(f.fit)}, $need checks agreed)")
            } else syncNote = "Auto sync: listening…"
        }
    }
    // Follow the speaker (beta): while a line is on screen, a small copy of the picture is checked ~3 times a second.
    LaunchedEffect(isOn(opt("subFollow")), usingVlc) {
        if (!isOn(opt("subFollow")) || usingVlc || BuildConfig.IS_TV || !SpeakerTracker.supported(ctx)) { speakerAt = 0.5f; return@LaunchedEffect }  // 0.9.6: supported
        SpeakerTracker.reset()
        var away = 0
        // Each subtitle line picks its place once (from its first few looks) and keeps it: no jumping mid-line.
        var cueKey = ""
        val votes = ArrayList<Float?>()
        while (true) {
            delay(200)
            val v = videoView
            if (cues.isEmpty() || v == null || !isPlayingNow()) { if (cues.isEmpty() && ++away > 6) { speakerAt = 0.5f; cueKey = "" }; continue }
            away = 0
            val key = cues.joinToString("|") { it.text?.toString().orEmpty() }
            if (key != cueKey) { cueKey = key; votes.clear() }
            if (votes.size >= 5) continue
            val got = kotlinx.coroutines.CompletableDeferred<android.graphics.Bitmap?>()
            captureFrame(v) { b -> got.complete(b) }
            val bmp = withTimeoutOrNull(1_000) { got.await() } ?: continue
            val x = runCatching { withContext(Dispatchers.Default) { SpeakerTracker.speakerX(bmp) } }.getOrNull()
            votes += x
            val found = votes.filterNotNull().sorted()
            // Half or more of the looks agree on a talker: the line goes under them; otherwise it stays in the middle.
            speakerAt = if (found.isNotEmpty() && found.size * 2 >= votes.size && found.last() - found.first() < 0.25f) found[found.size / 2] else 0.5f
        }
    }
    /** Subtitles chosen by hand during this play (then the automatic defaults leave them alone). */
    var subsByHand by remember { mutableStateOf(false) }
    // Netflix / Prime Video playlists name their audio tracks ("1. Czech, 2. German … 6. Hindi") without a language
    // code, so the player started on the first one (Czech). Once per video: the track whose name matches your language
    // order (or your remembered audio language) is picked.
    var audioAutoFor by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(tracks, now?.url) {
        val u = now?.url ?: return@LaunchedEffect
        // 0.9.84: phones have their own rule below; this older one put English back right after you chose French or Hindi.
        if (usingVlc || !BuildConfig.IS_TV || audioAutoFor == u) return@LaunchedEffect
        val groups = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        if (groups.size < 2) return@LaunchedEffect
        audioAutoFor = u
        val want = (listOfNotNull(vm.playerPref("audio").takeIf { BuildConfig.IS_TV && it.isNotBlank() && it != "off" }?.let { runCatching { java.util.Locale(it).displayLanguage.lowercase() }.getOrNull() }) +
            vm.qsLangs().filter { it != "original" }).distinct()
        fun nameOf(f: androidx.media3.common.Format): String = ((f.label ?: "") + " " + (f.language?.takeIf { it != "und" }?.let { runCatching { java.util.Locale(it).displayLanguage }.getOrNull() } ?: "")).lowercase()
        val cur = groups.firstNotNullOfOrNull { g -> (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let { g.getTrackFormat(it) } }
        val curRank = cur?.let { f -> want.indexOfFirst { it in nameOf(f) } }?.takeIf { it >= 0 } ?: Int.MAX_VALUE
        var best: Pair<Tracks.Group, Int>? = null; var bestRank = curRank
        groups.forEach { g -> (0 until g.length).forEach { i ->
            val r = want.indexOfFirst { it in nameOf(g.getTrackFormat(i)) }
            if (r in 0 until bestRank && g.isTrackSupported(i)) { bestRank = r; best = g to i }
        } }
        val b = best ?: return@LaunchedEffect
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(b.first.mediaTrackGroup, b.second)).build()
        PlayTiming.late("audio: picked ${b.first.getTrackFormat(b.second).label ?: "?"} (your language)")
    }
    /** Is Hindi what you hear now? (the selected audio track, else the stream's language) */
    fun hindiAudioNow(): Boolean {
        val f = (if (tracks.groups.none { it.type == C.TRACK_TYPE_AUDIO }) player.currentTracks else tracks).groups
            .filter { it.type == C.TRACK_TYPE_AUDIO }.firstNotNullOfOrNull { g -> (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let { g.getTrackFormat(it) } }
        val lang = f?.language?.takeIf { it.isNotBlank() && it != "und" }?.let { langName(it) }
            ?: now?.url?.let { itemFor(it) }?.languagesOrOriginal()?.firstOrNull()
        return lang == "hindi"
    }
    // Subtitles inside the video: picked automatically (your subtitle language first, else one with no language named,
    // else the first) — once per video, unless you turned subtitles off.
    var subAutoFor by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(tracks, now?.url, firstFrame) {
        val url0 = now?.url ?: return@LaunchedEffect
        // Never touch the track choice before the picture shows: a change while it opens makes the player start over
        // (that was the 5–6 s "buffering" in 0.9.28).
        if (!firstFrame || usingVlc || subsByHand) return@LaunchedEffect
        // Hindi audio: subtitles off by default (pick one by hand if you want). Any other language: English on.
        val hindi = hindiAudioNow()
        val url = url0 + if (hindi) "#hi" else "#other"
        if (subAutoFor == url) return@LaunchedEffect
        if (hindi) {
            subAutoFor = url
            if (ext != null) ext = null
            val anyOn = tracks.groups.any { g -> g.type == C.TRACK_TYPE_TEXT && (0 until g.length).any { g.isTrackSelected(it) } }
            if (anyOn) disableExoText()
            return@LaunchedEffect
        }
        if (ext != null || vm.playerPref("subs") == "off") return@LaunchedEffect
        val groups = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
        if (groups.isEmpty()) return@LaunchedEffect
        subAutoFor = url
        if (groups.any { g -> (0 until g.length).any { g.isTrackSelected(it) } }) return@LaunchedEffect
        val wanted = subLangCodes(opt("subLangs").ifBlank { "english" }).ifEmpty { listOf("en") }
        val all = groups.flatMap { g -> (0 until g.length).filter { g.isTrackSupported(it) }.map { g to it } }
        fun lang(x: Pair<Tracks.Group, Int>) = x.first.getTrackFormat(x.second).language?.lowercase().orEmpty()
        fun forced(x: Pair<Tracks.Group, Int>) = (x.first.getTrackFormat(x.second).selectionFlags and C.SELECTION_FLAG_FORCED) != 0
        fun side(x: Pair<Tracks.Group, Int>) = x.first.getTrackFormat(x.second).isSidecar()
        val pick = all.filter { !forced(it) }.minWithOrNull(compareBy<Pair<Tracks.Group, Int>>({ x -> wanted.indexOfFirst { lang(x).startsWith(it) }.let { if (it < 0) 99 else it } }, { if (side(it)) 1 else 0 }))
            ?.takeIf { x -> wanted.any { lang(x).startsWith(it) } || lang(x).isEmpty() || lang(x) == "und" }
            ?: return@LaunchedEffect
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .setOverrideForType(TrackSelectionOverride(pick.first.mediaTrackGroup, pick.second)).build()
    }
    // Subtitles sent with the link (addons, CloudStream / Nuvio plugins): the chosen one is drawn by the app instead of
    // the player, so Sync / auto sync can move it (the player can't shift its own subtitles).
    LaunchedEffect(tracks, firstFrame) {
        if (!firstFrame || usingVlc) return@LaunchedEffect
        val f = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
            .firstNotNullOfOrNull { g -> (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let { g.getTrackFormat(it) } } ?: return@LaunchedEffect
        if (!f.isSidecar()) return@LaunchedEffect
        val h = f.id?.substringAfter("side:")?.toIntOrNull() ?: return@LaunchedEffect
        val sub = now?.subs?.firstOrNull { it.url.hashCode() == h } ?: return@LaunchedEffect
        if (ext?.sub?.url == sub.url) return@LaunchedEffect
        val cues = ExtSubs.load(sub.url) ?: return@LaunchedEffect      // can't read it: the player keeps showing it
        autoPickedSub = false; manualSync = false
        ext = ExtActive(sub, cues); disableExoText()
        ActLog.add("SUBSYNC", "link subtitle ${sub.lang} drawn by the app (syncable)")
    }
    // A video without subtitles inside: your language's online subtitles are downloaded (the first three) and the first
    // one is shown at once — unless you turned subtitles off (Settings › Playback › Online subtitles by default).
    // TV 0.9.4: Audio & Subtitles is made ready in the background a while after the picture starts (the online list
    // was fetched only when the panel opened, so it opened late) — never before the first picture.
    LaunchedEffect(firstFrame, p.key) {
        if (!BuildConfig.IS_TV || !firstFrame) return@LaunchedEffect
        delay(12_000)
        withContext(Dispatchers.IO) { runCatching { vm.onlineSubtitles(type, p.key) } }
    }
    LaunchedEffect(firstFrame) {
        if (!firstFrame || usingVlc || BuildConfig.IS_TV || ext != null) return@LaunchedEffect
        if (!isOn(opt("autoOnlineSubs")) || vm.playerPref("subs") == "off") return@LaunchedEffect
        delay(1500)
        if (hindiAudioNow() || subsByHand) return@LaunchedEffect
        val wanted = subLangCodes(opt("subLangs").ifBlank { "english" })
        // Subtitles in your language inside the video (or sent with the link) win: they are picked automatically.
        val textNow = (if (tracks.groups.none { it.type == C.TRACK_TYPE_TEXT }) player.currentTracks else tracks).groups.filter { it.type == C.TRACK_TYPE_TEXT }
        if (textNow.any { g -> (0 until g.length).any { i -> val l = g.getTrackFormat(i).language?.lowercase().orEmpty(); wanted.any { l.startsWith(it) } || ((l.isEmpty() || l == "und") && !g.getTrackFormat(i).isSidecar()) } }) return@LaunchedEffect
        // Five at once: the first that arrives is shown; all five are compared with the talking later (auto sync).
        val list = runCatching { vm.onlineSubtitles(type, p.key) }.getOrDefault(emptyList())
            .filter { s0 -> wanted.any { w -> s0.lang.lowercase().startsWith(w) } }.take(5)
        kotlinx.coroutines.coroutineScope {
            list.map { sub -> async { ExtSubs.load(sub.url)?.let { ExtActive(sub, it) } } }.forEach { d ->
                launch {
                    val x = d.await() ?: return@launch
                    subCands = subCands + x
                    if (ext == null) { ext = x; autoPickedSub = true; disableExoText() }
                }
            }
        }
    }
    var guide by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    LaunchedEffect(p.key) { guide = ParentalGuide.get(p.key) }
    var openingShown by remember { mutableStateOf(false) }
    var showOpening by remember { mutableStateOf(false) }
    LaunchedEffect(firstFrame) {
        if (!firstFrame || openingShown) return@LaunchedEffect
        openingShown = true; delay(500); showOpening = true; delay(7_500); showOpening = false
    }
    LaunchedEffect(controls) { if (!controls) touchingControls = false }
    LaunchedEffect(inPip) { if (inPip) { controls = false; panel = null; showInfo = false } }
    // Sleep timer: the sound fades out over the last 30 s, then the video pauses.
    LaunchedEffect(sleepAt, sleepEnd) {
        val at = sleepAt
        if (at == null && !sleepEnd) return@LaunchedEffect
        while (true) {
            val left = if (sleepEnd) (curDur() - curPos()).coerceAtLeast(0L) else at!! - SystemClock.elapsedRealtime()
            if (left <= 30_000) {
                if (!usingVlc) player.volume = (left / 30_000f).coerceIn(0f, 1f)
                if (left <= 300) break
            }
            delay(if (left > 40_000) 5_000 else 250)
        }
        pauseNow()
        if (!usingVlc) player.volume = 1f
        sleepAt = null; sleepEnd = false
        Snack.show("Sleep timer: paused. Sleep well!")
    }
    // Paused: the info screen appears after 6 s without any touch (a touch on the controls, › included, starts the 6 s again).
    // TV 0.8.8: never while the Quality list (or the better-quality pill) is open — and it goes away if one opens.
    LaunchedEffect(playing, firstFrame, poke, panel, touchingControls, qualityMenu, tvQ, tvPillMode) {
        if ((tvQ || tvPillMode) && showInfo && !infoManual) showInfo = false
        if (firstFrame && !playing && !buffering && isOn(opt("pauseInfo"))) {
            if (panel != null || touchingControls || qualityMenu || tvQ || tvPillMode) return@LaunchedEffect
            delay(6000); if (!isPlayingNow() && panel == null && !tvQ && !tvPillMode && !(Feature.wt2 && Together.active())) { showInfo = true; controls = false }   // 0.9.8: never in a room
        } else if (playing && !infoManual) showInfo = false
    }

    fun seekBy(ms: Long) {
        seekAbs((curPos() + ms).coerceIn(0L, maxOf(0L, curDur()))); poke++
        if (OfflineTogether.role.value != "off") OfflineTogether.local(isPlayingNow(), curPos() + 0, user = true)
    }

    // Multi-audio files: the right language by the tracks' labels (tags are often wrong) — this title's language first,
    // then your preferred order. Once per link; your own pick in Audio always wins after that.
    val audioFixedFor = remember { mutableSetOf<String>() }
    LaunchedEffect(tracks, now?.url) {
        val u = now?.url ?: return@LaunchedEffect
        if (usingVlc || u in audioFixedFor) return@LaunchedEffect
        val groups = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        val all = groups.flatMap { g -> (0 until g.length).map { i -> Triple(g, i, trackLang(g.getTrackFormat(i))) } }
        // 0.9.40: a copy whose name didn't say its language turned out to have none of the locked one: the next copy.
        val lock = lockLang()
        val it0 = itemFor(u)
        if (lock != null && u != handUrl && u != Together.remote.value?.url && it0 != null && langFit(it0) == LangLock.Fit.UNKNOWN &&
            LangLock.missing(all.map { roomLangCode(it.first.getTrackFormat(it.second)) }, lock)) {
            audioFixedFor += u; tried += u
            PlayTiming.mark("this copy has no $lock audio — next one"); tryNextSource(now, keepPos(), "NO_LANGUAGE", quiet = true); return@LaunchedEffect
        }
        // 0.9.84: you asked for a language and this copy doesn't have it after all: said plainly, and the copy isn't offered for it again.
        langAsked?.takeIf { u == handUrl && all.isNotEmpty() && !BuildConfig.IS_TV }?.let { w ->
            val named = all.mapNotNull { it.third }.filter { it != "original" && it != "unlabelled" }
            val want = if (w == "original") OrigLang.name() else w
            if (named.isNotEmpty() && want != null && want !in named) { lacksLang += "$u|$w"; Snack.show("That copy has no ${langLabel(w)} after all. Pick it again to try the next one"); ActLog.add("PLAY", "audio wanted: $w · the copy has ${named.distinct().joinToString()}") }
        }
        if (all.size < 2) return@LaunchedEffect
        audioFixedFor += u
        // The locked language first (a new copy of the film you're in the middle of), then this title's, then your order.
        val want = (listOfNotNull(lock?.takeIf { u != handUrl }?.let { langName(it) }, LangPick.current?.lowercase()) + vm.qsLangs().map { it.lowercase() }).distinct()
        val pick = want.firstNotNullOfOrNull { w -> all.firstOrNull { it.third == w && it.first.isTrackSupported(it.second) } } ?: return@LaunchedEffect
        val cur = all.firstOrNull { it.first.isTrackSelected(it.second) }
        if (cur?.third == pick.third) return@LaunchedEffect
        PlayTiming.late("audio: ${pick.third} (by the track's label; it was ${cur?.third ?: "?"})")
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
            .setOverrideForType(TrackSelectionOverride(pick.first.mediaTrackGroup, pick.second)).build()
    }
    // 0.9.40: what you hear, after 3 s of it: a copy that names exactly one language and has one track is believed by its
    // name (tags inside files are often wrong), else the selected track.
    LaunchedEffect(tracks, firstFrame, now?.url) {
        val u = now?.url ?: return@LaunchedEffect
        if (!firstFrame || usingVlc || tracks.isEmpty) return@LaunchedEffect
        delay(3_000)
        val named = itemFor(u)?.languages().orEmpty().filter { it != "multi" && it != "original" }
        val count = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }.sumOf { it.length }
        // 0.9.50 (phone): CNCVerse writes "original + english" / "hindi + english" on single-language copies: the original, or the dub, is what you hear.
        val said = itemFor(u)?.languages().orEmpty()
        val inside = ManifestPeek.of(u)?.langs.orEmpty()
        val one = if (BuildConfig.IS_TV || count > 1) null else if (inside.size == 1) inside.first() else if ("original" in said && OrigLang.code() != null) OrigLang.code()
            else named.filter { it != "english" }.singleOrNull()?.let { langCodeOf(it) }
        (one ?: (if (named.size == 1 && count < 2) langCodeOf(named[0]) else null) ?: audioLangNow()
            ?: OrigLang.code()?.takeIf { !BuildConfig.IS_TV && count < 2 && itemFor(u)?.languages().orEmpty().let { x -> "original" in x && named.isEmpty() } })?.let { heardLang = it }
    }
    // ───── Watch next, loaded in the corner ─────
    var wnLoad by remember { mutableStateOf<WnLoad?>(null) }
    var wnAt by remember { mutableLongStateOf(0L) }
    /** 0.9.69 (from Xstream 0.8.13, phone): a failed prepare is retried in the corner twice before the usual way. */
    var wnTries by remember { mutableIntStateOf(0) }
    fun wnBegin(w: WnLoad) {
        wnLoad = w; wnAt = SystemClock.elapsedRealtime(); wnTries = 0
        PlayTiming.late("Watch next: getting ${w.name} ready in the corner (the current video keeps playing)")
        val level = vm.playerPref("quality").ifEmpty { vm.texts.value["qsQuality"] ?: "auto" }
        Prepare.start(vm, ctx, w.type, w.id, w.resume, null, vm.qsActive(), level, w.meta)
    }
    fun wnOpen(w: WnLoad, st: Prepared?) {
        wnLoad = null
        val item = st?.item; val url = item?.stream?.url
        PlayTiming.begin(w.title, "Watch next · " + if (url != null) "ready in the corner" else "not ready — opening the usual way")
        if (st != null && item != null && url != null) {
            Prepare.stopSaving()
            onReplace(Screen.Player(w.title, url, st.subs, key = w.id, image = w.image, type = w.type, meta = w.meta, resumeMs = w.resume,
                source = item.stream.name ?: item.addonName, addon = item.addonName,
                candidates = st.list.filter { it.stream.url != url }, quick = vm.qsActive(), instant = true))
        } else {
            Prepare.cancel()
            onReplace(Screen.Player(w.title, "", emptyList(), key = w.id, image = w.image, type = w.type, meta = w.meta, resumeMs = w.resume, find = true, quick = vm.qsActive()))
        }
    }
    fun wnBusy() = wnLoad != null
    LaunchedEffect(wnLoad) {
        val w = wnLoad ?: return@LaunchedEffect
        while (wnLoad === w) {
            val st = Prepare.state.value?.takeIf { it.key == w.id }
            val waited = SystemClock.elapsedRealtime() - wnAt
            when {
                // Ready to show a picture at once: the new title plays now and this one stops.
                st != null && st.item != null && (st.playerReady || (BuildConfig.IS_TV && st.ready)) -> { wnOpen(w, st); return@LaunchedEffect }
                // 0.9.69 (from Xstream 0.8.13, phone): the card stays until the next title's first frame is ready; a failed try
                // is retried quietly twice; a link without a background player (memory) opens after 25 s; 60 s at most.
                !BuildConfig.IS_TV && st != null && st.failed && wnTries < 2 -> {
                    wnTries++
                    ActLog.add("PLAY", "Watch next: ${w.name} not ready — trying other links in the corner ($wnTries)")
                    val level = vm.playerPref("quality").ifEmpty { vm.texts.value["qsQuality"] ?: "auto" }
                    Prepare.start(vm, ctx, w.type, w.id, w.resume, null, vm.qsActive(), level, w.meta)
                }
                !BuildConfig.IS_TV && st != null && st.item != null && waited > 25_000 -> { wnOpen(w, st); return@LaunchedEffect }
                !BuildConfig.IS_TV && ((st != null && st.failed) || waited > 60_000) -> { wnOpen(w, st?.takeIf { it.item != null }); return@LaunchedEffect }
                st != null && st.failed -> { wnOpen(w, null); return@LaunchedEffect }
                waited > 25_000 -> { wnOpen(w, st?.takeIf { it.item != null }); return@LaunchedEffect }
            }
            delay(150)
        }
    }
    /** 0.9.48: the next episode goes on in the language you hear in this one. */
    fun carryLang() {
        if (BuildConfig.IS_TV) return
        val l = heardLang?.let { langName(it) } ?: return
        LangPick.carry = p.key.substringBefore(':') to l
        LangPick.current = vm.titleLang(p.key)
    }
    fun playEpisode(ep: Video) {
        val m = meta ?: return
        carryLang()
        // Same saved place the title page would use (Continue Watching or the episode's own progress).
        val cw = vm.progress.value.firstOrNull { it.key == ep.id }
        val savedRaw = (cw ?: vm.epProgress.value[ep.id])
            ?.takeIf { it.durationMs <= 0 || it.positionMs < it.durationMs * 0.95 }?.positionMs ?: 0L
        // TV 0.9.12: a spot in the first minute isn't a resume (S2E12 started at 0:24 for an episode never really watched).
        val saved = if (BuildConfig.IS_TV && savedRaw < 60_000L) 0L else savedRaw
        if (savedRaw > 0) ActLog.add("PLAY", "S${ep.season}E${ep.episode}: saved spot ${fmtTime(savedRaw)} (${if (cw != null) "Continue Watching" else "episode progress"})" +
            if (saved == 0L) " — under 1 min, starting from the beginning" else " — resuming there")
        // Phones: no loading screen — the episode gets ready in the corner ("Now playing", ring running down) while this
        // one keeps playing, then takes over.
        // TV 0.9.14: the same while the video plays, unless the episode was already made ready ahead (that opens in a second)
        // or the episode has ended (nothing left to keep playing).
        val tvCorner = BuildConfig.IS_TV && firstFrame && videoEndedAt == 0L && !NextUp.fresh(ep.id) && Downloads.readyFile(ctx, ep.id) == null
        if ((!BuildConfig.IS_TV || tvCorner) && !wnBusy()) {
            wnBegin(WnLoad(ep.id, "${m.name}  S${ep.season}E${ep.episode}", ep.thumbnail ?: m.background ?: m.poster, m.poster ?: m.background,
                "S${ep.season} E${ep.episode}" + ((ep.title ?: ep.name)?.let { " · $it" } ?: ""), "series", m, resume = saved, label = "Now playing"))
            return
        }
        // TV 0.9.10: a downloaded episode plays from its file.
        (if (BuildConfig.IS_TV) { Downloads.init(ctx); Downloads.readyFile(ctx, ep.id) } else null)?.let { f ->
            onReplace(Screen.Player("${m.name}  S${ep.season}E${ep.episode}", android.net.Uri.fromFile(f).toString(), emptyList(), key = ep.id,
                image = ep.thumbnail ?: m.background ?: m.poster, type = type, meta = m, resumeMs = saved, source = "Downloaded", addon = "Downloads"))
            return
        }
        onReplace(
            Screen.Player(
                "${m.name}  S${ep.season}E${ep.episode}", "", emptyList(), key = ep.id,
                image = ep.thumbnail ?: m.background ?: m.poster, type = type, meta = m, resumeMs = saved,
                source = if (p.quick) null else now?.source, addon = now?.addon, find = true, quick = p.quick,
            )
        )
    }
    fun playNext() { nextEp?.let { playEpisode(it) } }
    // Auto play next is off: the next episode starts only when you pick it, or when this one has really ended.
    LaunchedEffect(videoEndedAt) {
        if (videoEndedAt == 0L || type != "series") return@LaunchedEffect
        if (nextEp != null) { PlayTiming.late("episode ended — the next one starts"); playNext() }
    }
    // From about 93 % the next episode is opened in the background up to its first picture, so picking it (or the end
    // of this one) starts it at once.
    var nextPrepped by remember { mutableStateOf(false) }
    // 0.9.48 (owner): from 70 %, the HD files first (VegaMovies, 4KHDHub), in the language you hear now; checked again at 93 %.
    LaunchedEffect(dur > 0 && pos >= dur * 0.93) { if (!BuildConfig.IS_TV && nextPrepped && dur > 60_000 && pos >= dur * 0.93) nextEp?.let { Prepare.recheck(it.id) } }
    LaunchedEffect(dur > 0 && pos >= dur * 0.7) {
        val ep = nextEp ?: return@LaunchedEffect
        if (nextPrepped || BuildConfig.IS_TV || type != "series" || dur <= 60_000 || pos < dur * 0.7 || wnLoad != null) return@LaunchedEffect
        nextPrepped = true
        val m = meta ?: return@LaunchedEffect
        val saved = (vm.progress.value.firstOrNull { it.key == ep.id } ?: vm.epProgress.value[ep.id])
            ?.takeIf { it.durationMs <= 0 || it.positionMs < it.durationMs * 0.95 }?.positionMs ?: 0L
        carryLang()
        PlayTiming.late("70 %: getting S${ep.season}E${ep.episode} ready in the background (HD first)")
        val level = vm.playerPref("quality").ifEmpty { vm.texts.value["qsQuality"] ?: "auto" }
        Prepare.start(vm, ctx, "series", ep.id, saved, null, vm.qsActive(), level, m, hd = true)
    }
    // The AI card: voice commands for this video ("pause", "next episode", "forward 30"); it pauses the video while you talk.
    DisposableEffect(Unit) { AiPlayerBus.open = true; AiPlayerBus.title = p.title; onDispose { AiPlayerBus.open = false; AiPlayerBus.wasPlaying = false } }
    LaunchedEffect(Unit) {
        AiPlayerBus.cmd.collect { (act, secs) ->
            when (act) {
                "duck" -> { AiPlayerBus.wasPlaying = isPlayingNow() || player.playWhenReady; pauseNow() }
                "unduck" -> { if (AiPlayerBus.wasPlaying) playNow(); AiPlayerBus.wasPlaying = false }
                "pause" -> { AiPlayerBus.wasPlaying = false; pauseNow() }
                "resume" -> playNow()
                "next_episode" -> playNext()
                "forward" -> seekBy(secs * 1000L)
                "rewind" -> seekBy(-secs * 1000L)
                "stop" -> onBack()
            }
        }
    }
    /** Play another Quick Start file (quality or language change) from the same second. */
    fun descr(u: String?, live: Boolean = false): String {
        val it = u?.let { x -> itemFor(x) } ?: return u?.substringAfter("//")?.take(50) ?: "-"
        val f = if (live && !usingVlc) runCatching { player.videoFormat }.getOrNull() else null
        val hdr = if (f != null) HdrRule.isHdr(f) else HdrRule.named(it)
        return "${it.addonName.removePrefix("CloudStream · ")} · ${Public.streamName(it).take(60)} · ${f?.height?.takeIf { h -> h > 0 } ?: it.effectiveRes()}p ${if (hdr) "HDR" else "SDR"}" +
            (f?.frameRate?.takeIf { r -> r > 0 }?.let { r -> " ${"%.0f".format(r)}fps" } ?: "") + " · " + it.languagesOrOriginal().joinToString("+")
    }
    /** One line per stream change: who did it (the player = auto, or you), why, from → to, where, and how it went. */
    fun swLog(auto: Boolean, why: String, toUrl: String?, how: String) =
        ActLog.add("SWITCH", "${if (auto) "auto" else "you"} · $why · at ${fmtTime(curPos())}\n  from: ${descr(now?.url, live = true)}\n  to:   ${descr(toUrl)} · $how")
    fun switchTo(st: StreamItem, label: String? = null, auto: Boolean = false, why: String? = null, upgrade: Boolean = false) {
        // TV 0.9.14: once the picture is on, the TV never changes the stream by itself (it caused lag, a different cut and
        // Hindi audio). Better copies are only offered with the Upgrade button. The one exception: going back to the copy
        // you were watching when an upgrade you chose fails.
        if (BuildConfig.IS_TV && auto && everPictured && why?.startsWith("the upgraded file failed") != true) {
            swLog(true, (why ?: label ?: "switch") + " — not done", st.stream.url, "TV: no automatic switch while watching"); return
        }
        // 0.9.9: in a Watch together room nothing switches by itself (everyone stays on the host's copy and language);
        // only ExoPlayer's own quality steps inside the same copy. Going back after an upgrade you chose failed is kept.
        if (auto && Together.active() && why?.startsWith("the upgraded file failed") != true) {
            swLog(true, (why ?: label ?: "switch") + " — not done", st.stream.url, "Watch together: no automatic switch in a room"); return
        }
        // 0.9.40: the quality may change by itself, the language never.
        if (auto && !langKeeps(st)) { swLog(true, (why ?: label ?: "switch") + " — not done", st.stream.url, "another audio language (${lockLang()} stays)"); return }
        if (!auto) handUrl = st.stream.url
        if ((auto || upgrade) && HdrRule.banned(vm) && (HdrRule.named(st) || st.stream.url in hdrBlocked)) {
            swLog(auto, (why ?: label ?: "switch") + " — blocked", st.stream.url, "not switched: HDR isn't allowed"); return
        }
        swLog(auto, why ?: label ?: "switch", st.stream.url, "reloaded from the same second")
        hdrBackTo = if (auto || upgrade) now?.url else null
        val keep = keepPos()
        val addonSubs = now?.subs.orEmpty().filter { sub -> st.stream.subtitles.orEmpty().none { it.url == sub.url } }
        load(Now(st.stream.url!!, st.stream.subtitles.orEmpty() + addonSubs, st.stream.name ?: st.addonName, st.addonName), keep, label)
    }
    // 0.9.48: a friend's phone was refused the room's link: the host moves everyone to another copy in the same language.
    var roomMoves by remember(p.key) { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        Together.refused.collect { bad ->
            val u = now?.url
            if (!Together.isHost || !Together.active() || u == null || bad != Together.linkId(u) || roomMoves >= 3) return@collect
            tried += u
            val next = vm.rankedCandidates((candidates + known).distinctBy { it.stream.url }, quality, quickOnly = false)
                .firstOrNull { it.stream.url != u && it.stream.url.orEmpty() !in tried && hostOf(it.stream.url) != hostOf(u) && langFit(it) == LangLock.Fit.YES }
                ?: return@collect
            roomMoves++
            ActLog.add("TOGETHER", "a friend's phone was refused this link · moving the room to ${Public.streamName(next)}")
            switchTo(next, "A link that works for everyone", why = "Watch together: refused on a friend's phone")
        }
    }
    LaunchedEffect(tv60Plain) { tv60Plain?.let { tv60Plain = null; switchTo(it, "1080p · same moment", why = "TV 60 fps too heavy") } }
    // TV 0.9.8: start with the streaming playlist (it's usually first); if it still shows nothing after 7 s, MovieBox
    // takes over (once per title, before the picture only) — Supergirl's playlist took 13.6 s to start.
    var tvSlowHlsDone by remember(p.key) { mutableStateOf(false) }
    LaunchedEffect(now?.url, firstFrame) {
        if (!BuildConfig.IS_TV || firstFrame || tvSlowHlsDone || usingVlc) return@LaunchedEffect
        val cur = now ?: return@LaunchedEffect
        val curItem = itemFor(cur.url)
        if (curItem?.isPlaylist() != true || curItem.isMovieBox()) return@LaunchedEffect
        delay(7_000)
        if (firstFrame || now?.url != cur.url) return@LaunchedEffect
        val mb = (quickList + known).distinctBy { it.stream.url }
            .firstOrNull { it.isMovieBox() && it.stream.url != cur.url && it.stream.url !in tried && !Ranker.isDead(it) } ?: return@LaunchedEffect
        tvSlowHlsDone = true
        PlayTiming.late("TV: the streaming playlist hasn't started in 7 s — MovieBox takes over")
        switchTo(mb, "MovieBox · quicker start", auto = true, why = "streaming playlist slow to start")
    }
    /** The upgraded HD file failed: straight back to the MovieBox link at the same second (no hunting through other HD files). */
    // 0.9.73 (from Xstream): VR magnifies every pixel — when VR starts on a picture below 1080p, a 1080p copy (4K on
    // Wi-Fi) takes over from the same second, only with memory to spare.
    LaunchedEffect(vrOn) {
        if (!vrOn || BuildConfig.IS_TV) return@LaunchedEffect
        delay(800)
        val curH = player.videoSize.height
        val wifi = runCatching { !(ctx.getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager).isActiveNetworkMetered }.getOrDefault(false)
        val want = if (wifi) 2000..2300 else 1000..1200
        if (curH in 1 until want.first) {
            val best = known.filter { it.resolution() in want && it.stream.url != now?.url }.firstOrNull()
                ?: if (curH < 1000) known.filter { it.resolution() in 1000..1200 && it.stream.url != now?.url }.firstOrNull() else null
            val rt = Runtime.getRuntime(); val heapFrac = (rt.totalMemory() - rt.freeMemory()).toFloat() / rt.maxMemory()
            if (best != null && heapFrac < 0.60f) switchTo(best, "VR: best picture", auto = true, why = "VR: best picture (was ${curH}p${if (wifi) ", Wi-Fi" else ""})")
            else if (best != null) ActLog.add("SWITCH", "auto · VR: best picture skipped — memory ${(heapFrac * 100).toInt()} % in use")
        }
    }
    backToMovieBox = fun(why: String): Boolean {
        val from = upgradedFrom ?: return false
        val n = now ?: return false
        if (n.url != upgradedUrl) return false
        PlayTiming.mark("upgrade: the HD file failed ($why) — back to MovieBox")
        tried += n.url
        upTried += n.url
        upgradedFrom = null; upgradedUrl = null
        upCooldownUntil = SystemClock.elapsedRealtime() + 60_000
        HdMemo.forget(ctx, p.key)
        Snack.show("The HD file stopped — back to the quick server")
        switchTo(from, "Back to the quick server", auto = true, why = "the upgraded file failed ($why)")
        return true
    }
    // ───── Plugin mode: playing MovieBox because Netflix / Prime Video / Hotstar / MPlayer weren't ready yet ─────
    // Their links keep loading in the background; the best one (same or better language) opens in a second, silent
    // player a few seconds ahead, paused on that exact frame. When the video reaches that frame the second player starts,
    // fades in over 0.3 s (sound crossfades too) and simply becomes the player — no loading, no message. If the two
    // copies aren't the same length (another cut), there's no swap: "Upgrade quality" pops up instead.
    var ottSwapStarted by remember(p.key) { mutableStateOf(false) }
    /** 0.9.7 (addonFirst): the quality lane — 0 = not done yet, 1 = switched, 2 = nothing found / not run. */
    var laneState by remember(p.key) { mutableIntStateOf(0) }
    /** A stream you picked yourself (Play manually / Sources): it is never swapped for another one. */
    var byHand by remember(p.key) { mutableStateOf(p.manual) }
    /** Why the last fade didn't happen: smooth… / timing… / cut… (a quick switch is fine), other = skip that copy. */
    var swapFail by remember { mutableStateOf<String?>(null) }
    /** How long a quiet copy took to open (for the head start of the next fade). */
    var swapOpenMs by remember { mutableLongStateOf(if (BuildConfig.IS_TV) 4_000L else 2_500L) }
    /** Source groups whose copy lacked your audio language (not tried again for this title). */
    val langMissGroups = remember { mutableSetOf<String>() }
    /**
     * Opens [c] quietly and fades it in at the same frame. [asked]: you tapped "Upgrade" — a copy of another length is
     * not faded (returns false, the caller then switches the usual way). The audio language you are hearing is kept.
     * Heavy files (60 fps, 4K): "freeze fade" — the old picture stops on its frame and the new one fades in over it,
     * so only one video is decoded at a time (no stutter).
     */
    suspend fun ottSwapTo(c: StreamItem, asked: Boolean = false, why: String = if (asked) "Upgrade" else "OTT swap",
                          laneHdr: Boolean = true, lane4k: Boolean = true): Boolean {
        swapFail = null
        val url = c.stream.url ?: return false
        val name = Public.streamName(c)
        val startUrl = now?.url
        val auto = !asked
        // 0.9.9: no automatic fade to another copy in a Watch together room (see switchTo).
        if (auto && Together.active()) { swLog(true, "$why — not done", url, "Watch together: no automatic switch in a room"); return false }
        if (auto && langFit(c) == LangLock.Fit.NO) { swLog(true, "$why — not done", url, "another audio language (${lockLang()} stays)"); return false }   // 0.9.40
        if (asked) handUrl = url
        if (HdrRule.banned(vm) && (HdrRule.named(c) || url in hdrBlocked)) { swLog(auto, "$why — blocked", url, "not switched: HDR isn't allowed"); hdrBlocked += url; return false }
        // A file you can't jump inside is never switched to (the picture went back to 0:01 after every jump).
        if (!isPlaylistLink(c, url) && StreamType.mimeFor(url, c.fileName()) == null) {
            val pr = StreamCache.probe(url)
            if (pr.ok && !pr.seekable) { Ranker.markUnseekable(url); swLog(auto, "$why — skipped", url, "not switched: the file can't be jumped inside"); return false }
        }
        val hold = HeaderHold(StreamHeaders.forUrl(url))
        val sp = buildPlayer(ctx, vm, true, hold = hold)
        sp.setSeekParameters(androidx.media3.exoplayer.SeekParameters.EXACT)
        sp.volume = 0f
        // Same audio language as now (it used to start in the file's first language, e.g. Hindi).
        // Changing the language itself (Audio → Hindi version): the new copy is meant to be in another language.
        val langChange = why.startsWith("Audio →")
        val audioLang = runCatching { if (usingVlc || langChange) null else player.currentTracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }
            ?.let { g -> (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let { g.getTrackFormat(it).language } } }.getOrNull()
        if (audioLang != null) sp.trackSelectionParameters = sp.trackSelectionParameters.buildUpon().setPreferredAudioLanguage(audioLang).build()
        // 0.9.52 (phone): the second player loads no subtitles until it has taken over (see buildPlayer).
        val textOff = sp.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
        if (!BuildConfig.IS_TV) sp.trackSelectionParameters = sp.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
        var failed = false
        sp.addListener(object : Player.Listener { override fun onPlayerError(error: PlaybackException) { failed = true } })
        val mime = StreamType.mimeFor(url, c.fileName())
        val subsNow = withSubs(c, now?.subs.orEmpty())
        // Head start: how long such a file takes to open here (measured), plus 4 s — a slow file used to arrive after its
        // moment and the fade gave up silently (RogMovies / VegaMovies tried 5 times in a row).
        // 0.9.49 (phone): what you tapped (a language, Upgrade) doesn't wait 8 s for its moment: just the time it takes to open.
        val lead = if (asked && !BuildConfig.IS_TV) (swapOpenMs + 400L).coerceIn(1_500L, 12_000L) else (swapOpenMs + 4_000L).coerceIn(8_000L, 25_000L)
        val tOpen = SystemClock.elapsedRealtime()
        var target = curPos() + lead
        sp.setMediaItem(MediaItem.Builder().setUri(url).apply { if (mime != null) setMimeType(mime) }.setSubtitleConfigurations(subtitleConfigs(subsNow)).build(), target)
        sp.playWhenReady = false
        sp.prepare()
        shadow = sp; shadowAlpha = 0f
        fun drop() { if (shadow === sp) { shadow = null; shadowAlpha = 0f }; runCatching { sp.release() } }
        suspend fun ready(ms: Long): Boolean {
            val t0 = SystemClock.elapsedRealtime()
            while (SystemClock.elapsedRealtime() - t0 < ms) { if (failed) return false; if (sp.playbackState == Player.STATE_READY) return true; delay(100) }
            return false
        }
        PlayTiming.late("swap: opening $name quietly at ${fmtTime(target)}")
        // 0.9.50 (phone): a language you tapped never hangs for 25 s: 5 s, then it is opened the direct way.
        val openMs = if (langChange && asked && !BuildConfig.IS_TV) 5_000L else 25_000L
        if (!ready(openMs)) {
            swapFail = "open"; PlayTiming.late("swap: $name didn't open in time")
            swLog(auto, "$why — failed", url, "not switched: didn't open in ${openMs / 1000} s (state ${sp.playbackState} · loading ${sp.isLoading} · ${sp.bufferedPosition - sp.currentPosition} ms loaded · ${sp.currentTracks.groups.size} tracks · ${sp.playerError?.errorCodeName ?: "no error"})")
            drop(); return false
        }
        swapOpenMs = maxOf(if (BuildConfig.IS_TV) 2_000L else 700L, (swapOpenMs + (SystemClock.elapsedRealtime() - tOpen)) / 2)
        // The copy must really be at the asked moment (a file that ignores the start time began at 0:00 — Mirzapur).
        if (target > 30_000 && kotlin.math.abs(sp.currentPosition - target) > 3_000) {
            swapFail = "seek"; Ranker.markUnseekable(url, c.fileName())
            swLog(auto, "$why — skipped", url, "not switched: it opened at ${fmtTime(sp.currentPosition)}, not ${fmtTime(target)} (can't jump)"); drop(); return false
        }
        if (!isPlaylistLink(c, url) && StreamType.mimeFor(url, c.fileName()) == null && sp.duration > 0 && !sp.isCurrentMediaItemSeekable) {
            swapFail = "seek"; Ranker.markUnseekable(url, c.fileName())
            swLog(auto, "$why — skipped", url, "not switched: the file has no index to jump with"); drop(); return false
        }
        if (HdrRule.banned(vm) && HdrRule.isHdr(sp.videoFormat)) {
            hdrBlocked += url; swLog(auto, "$why — blocked", url, "not switched: the picture is HDR (its name didn't say so)"); drop(); return false
        }
        // 0.9.9: the quality lane checks the real picture too: no HDR without HDR mode, no 4K unless you chose 4K.
        if (!laneHdr && HdrRule.isHdr(sp.videoFormat)) { swLog(auto, "$why — skipped", url, "not switched: the picture is HDR (HDR mode is off)"); drop(); return false }
        if (!lane4k && (sp.videoFormat?.height ?: 0) > 1200) { swLog(auto, "$why — skipped", url, "not switched: ${sp.videoFormat?.height}p (4K only when you choose it)"); drop(); return false }
        val dMain = curDur(); val dSh = sp.duration
        // Same length (the 0.8.1 fade): within 1.5 s for the automatic steps; when you tapped Upgrade, within 10 s (4K
        // copies are often a few seconds longer or shorter at the credits — they used to reload with "Resuming at").
        if (dMain <= 0 || dSh <= 0 || kotlin.math.abs(dMain - dSh) > (if (asked) Rules.int(Rules.CHECK_SWAP_ASKED_MS) else if (BuildConfig.IS_TV) Rules.int(Rules.CHECK_SWAP_MS) else maxOf(4_000, Rules.int(Rules.CHECK_SWAP_MS)))) {
            swapFail = if (dMain > 0 && dSh > 0 && kotlin.math.abs(dMain - dSh) < dMain * 0.08) "cut (${kotlin.math.abs(dMain - dSh) / 1000} s longer/shorter)" else "length"
            if (!asked && why.startsWith("ladder")) { swLog(true, "$why — not faded", url, "lengths differ (${fmtTime(dMain)} vs ${fmtTime(dSh)})"); drop(); return false }
            PlayTiming.late("swap: lengths differ (${fmtTime(dMain)} vs ${fmtTime(dSh)})" + if (asked) " — switching the usual way" else " — Upgrade quality offered instead")
            if (!asked) swLog(true, "$why — not faded", url, "lengths differ by ${kotlin.math.abs(dMain - dSh) / 1000} s, offered as Upgrade instead")
            drop()
            if (asked) return false
            return true
        }
        // 0.9.48 (phone, strict): a fade the app does by itself needs the SAME audio language, read from the file's own tracks. When
        // either side can't be told, nothing changes.
        if (!BuildConfig.IS_TV && auto && !langChange) {
            val hear = (heardLang ?: audioLang)?.take(2)?.lowercase()
            val tr = sp.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }.flatMap { g -> (0 until g.length).map { g to it } }
            fun codeOf(t: Pair<Tracks.Group, Int>) = roomLangCode(t.first.getTrackFormat(t.second))?.take(2)?.lowercase()
            val hit = if (hear == null) null else tr.firstOrNull { codeOf(it) == hear && it.first.isTrackSupported(it.second) }
                // One track without a tag in a file that names exactly this language.
                ?: tr.singleOrNull()?.takeIf { codeOf(it) == null && c.languages().singleOrNull()?.let { n -> langCodeOf(n) } == hear }
            if (hit == null) {
                swapFail = "lang"; swLog(true, "$why — skipped", url, "not switched: same audio not confirmed (hearing ${hear ?: "?"}, file has ${tr.joinToString { codeOf(it) ?: "?" }})"); drop(); return false
            }
            if (!hit.first.isTrackSelected(hit.second)) {
                sp.trackSelectionParameters = sp.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                    .setOverrideForType(TrackSelectionOverride(hit.first.mediaTrackGroup, hit.second)).build()
                delay(300)
                if (!ready(8_000)) { swLog(true, "$why — failed", url, "not switched: the $hear track didn't get ready"); drop(); return false }
            }
        }
        // The language must be there too: a copy without it is never faded in.
        if (audioLang != null) {
            val langs = sp.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }.flatMap { g -> (0 until g.length).mapNotNull { g.getTrackFormat(it).language } }
            if (langs.isNotEmpty() && langs.none { it.take(2).equals(audioLang.take(2), true) }) {
                swapFail = "lang"; langMissGroups += Ranker.groupKey(c); PlayTiming.late("swap: $name has no ${audioLang} audio — not switched"); swLog(auto, "$why — skipped", url, "not switched: no $audioLang audio"); drop(); return false
            }
        }
        val vf = sp.videoFormat
        // TV: always the freeze fade — only one video is decoded at a time on the stick.
        // 0.9.79: a tapped Upgrade always freeze-fades (one video decoded at a time while the better one comes in).
        val heavy = BuildConfig.IS_TV || asked || langChange || (vf?.frameRate ?: 0f) >= 48f || (vf?.height ?: 0) >= 2000
        if (heavy) PlayTiming.late("swap: ${vf?.height}p ${vf?.frameRate?.toInt()} fps — freeze fade")
        // Wait for the picture to reach the second player's frame; aim again if you jumped or paused for long.
        while (true) {
            if (failed) { swLog(auto, "$why — failed", url, "not switched: the copy stopped while waiting for its moment"); drop(); return false }
            val n = now ?: run { drop(); return true }
            if (usingVlc || n.url != startUrl) { drop(); return true }
            val pos = curPos()
            if (pos > target - 40 && pos < target + 250 && isPlayingNow()) break
            if (pos >= target + 250 || pos < target - 90_000) {
                target = pos + (if (asked && !BuildConfig.IS_TV) 1_500L else lead)
                sp.seekTo(target)
                if (!ready(15_000)) { swapOpenMs = maxOf(swapOpenMs, SystemClock.elapsedRealtime() - tOpen); swLog(auto, "$why — failed", url, "not switched: it couldn't reach the moment in time (next try gets a longer head start)"); drop(); return false }
                continue
            }
            delay(((target - 40 - pos) / 2).coerceIn(5, 100))
        }
        // Go: the second player starts and fades in, the sound crossfades, then it IS the player.
        val old = player
        if (heavy) {
            // Freeze fade: the old picture stops on this frame, the new one starts under it and fades in.
            repeat(4) { i -> runCatching { old.volume = 1f - (i + 1) / 4f }; delay(25) }
            runCatching { old.pause() }
            sp.play()
            repeat(12) { i -> val f = (i + 1) / 12f; shadowAlpha = f; sp.volume = f; delay(30) }
        } else {
            sp.play()
            repeat(10) { i -> val f = (i + 1) / 10f; shadowAlpha = f; sp.volume = f; runCatching { old.volume = 1f - f }; delay(30) }
        }
        PlayTiming.late("swap: now playing $name (frame-matched, ${kotlin.math.abs(curPos() - (sp.currentPosition))} ms apart)")
        swLog(auto, why, url, if (heavy) "freeze-faded, no loading" else "faded, no loading")
        hold.map = null
        StreamHeaders.active = StreamHeaders.forUrl(url)
        known = (known + c).distinctBy { it.stream.url }
        sp.setSeekParameters(androidx.media3.exoplayer.SeekParameters(300_000L, 0L))
        player = sp
        runCatching { old.release() }
        ways = waysFor(url, "exo", manifest = mime != null); wayIdx = 0
        now = Now(url, subsNow, c.stream.name ?: c.addonName, c.addonName)
        if (!BuildConfig.IS_TV && !textOff && ext == null) sp.trackSelectionParameters = sp.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).build()
        vm.rememberLink(p.key, url, now?.source, now?.addon)
        if (speed != 1f) sp.setPlaybackSpeed(speed)
        playing = sp.isPlaying; buffering = false
        // Back onto the main surface view: a texture view drops frames with 1080p HEVC / 60 fps, and only a surface view
        // gets the screen's refresh rate matched to the film. The faded-in picture stays on top until the surface view
        // has drawn its first frame, so nothing flickers.
        mainPv[0]?.let { pv ->
            var drawn = false
            val l = object : Player.Listener { override fun onRenderedFirstFrame() { drawn = true } }
            sp.addListener(l)
            pv.player = sp
            val t0 = SystemClock.elapsedRealtime()
            while (!drawn && SystemClock.elapsedRealtime() - t0 < 1_500) delay(20)
            sp.removeListener(l)
            delay(60)
            if (shadow === sp) { shadow = null; shadowAlpha = 0f }
            videoView = pv
            PlayTiming.late("swap: moved to the surface view${if (drawn) "" else " (no new frame in 1.5 s)"}")
        }
        return true
    }
    /** The Upgrade pill goes away when what plays (or is about to) is already as good as the offer. */
    fun hideOfferIfNotBetter(st: StreamItem?) {
        val u = upgrade ?: return
        val res = maxOf(st?.effectiveRes() ?: 0, runCatching { if (usingVlc) 0 else player.videoFormat?.height ?: 0 }.getOrDefault(0))
        if (res >= u.item.effectiveRes() || (u.is4k && res >= 1440)) { upgrade = null; PlayTiming.late("Upgrade pill hidden — already ${res}p") }
    }
    LaunchedEffect(now?.url, tracks) { hideOfferIfNotBetter(now?.url?.let { itemFor(it) }) }
    /** Every switch you ask for (Quality menu, Upgrade, Sources): faded in at the same frame when it can be, else reloaded. */
    fun fadeTo(st: StreamItem, label: String?, why: String, upgrade: Boolean = false) {
        byHand = true   // your choice: no automatic swap afterwards
        userPicked = true
        hideOfferIfNotBetter(st)
        if (usingVlc || !firstFrame) { switchTo(st, label, why = why, upgrade = upgrade); return }
        scope.launch {
            Snack.show("${label ?: "Switching"} · getting it ready")
            val ok = runCatching { ottSwapTo(st, asked = true, why = why) }.getOrDefault(false)
            if (ok) label?.let { Snack.show(it) }
            else if (st.stream.url in hdrBlocked && HdrRule.banned(vm) && upgrade) Snack.show("That copy is HDR — not switched (no HDR is on)")
            else switchTo(st, label, why = why, upgrade = upgrade)
        }
    }
    /** 0.9.83: the best copy of this title that has [lang] inside (its playlist's own list beats its name). */
    fun copyIn(lang: String): StreamItem? = (known + quickList).distinctBy { it.stream.url }
        .filter { it.stream.url != now?.url && it.stream.url !in tried && !Ranker.isDead(it) && "${it.stream.url}|$lang" !in lacksLang && lang in versionLangs(it) }
        .minWithOrNull(compareBy({ if (it.isPlaylist()) 0 else 1 }, { if (Ranker.score(it) < 0) 1 else 0 }, { MultiAsk.favRank(it) }, { SrcOrder.tier(it) }, { -it.effectiveRes().coerceAtMost(1080) }))
    LaunchedEffect(langWait) {
        val lang = langWait ?: return@LaunchedEffect
        val label = langLabel(lang)
        Snack.show("$label isn't available yet. It will switch by itself when it's found")
        PluginSources.widen(p.key)
        ActLog.add("PLAY", "audio wanted: $lang · wider search for 15 s")
        val look = scope.launch { withTimeoutOrNull(15_000) { vm.streamsFlow(type, p.key).collect { (l, _) -> val n = vm.filtered(l).list; if (n.isNotEmpty()) known = (known + n).distinctBy { it.stream.url } } } }
        val t0 = SystemClock.elapsedRealtime()
        var hit: StreamItem? = null
        while (SystemClock.elapsedRealtime() - t0 < 16_000) {
            ManifestPeek.ask((known + PluginSources.soFar(p.key)).distinctBy { it.stream.url }, 900)
            hit = copyIn(lang); if (hit != null) break
            delay(600)
        }
        look.cancel(); PluginSources.close(p.key)
        langWait = null
        val h = hit
        if (h == null) { Snack.show("$label wasn't found for this title"); ActLog.add("PLAY", "audio wanted: $lang · not found"); return@LaunchedEffect }
        ActLog.add("PLAY", "audio wanted: $lang · found after ${SystemClock.elapsedRealtime() - t0} ms in ${h.addonName}")
        langAsked = lang; vm.setTitleLang(p.key, lang); fadeTo(h, label, "Audio → $label (found later)")
    }
    // The picture turned out HDR after a switch the app made while "no HDR" is set: back to what played before.
    LaunchedEffect(hdrHit) {
        if (!hdrHit) return@LaunchedEffect
        hdrHit = false
        val back = hdrBackTo?.let { itemFor(it) } ?: return@LaunchedEffect
        now?.url?.let { hdrBlocked += it; upTried += it }
        hdrBackTo = null
        swLog(true, "HDR not allowed", back.stream.url, "going back")
        switchTo(back, "Back · no HDR")
    }
    // ───── Plugin mode: the quality ladder (same 1080p film, lowest → highest) ─────
    //   0 = MovieBox streaming playlist (MPD / HLS) or Netflix / Prime Video / Hotstar / MPlayer at 720p or lower
    //   1 = MovieBox MP4 · 2 = Netflix / Prime Video / Hotstar / MPlayer above 720p · 3 = VegaMovies / RogMovies (CNCVerse)
    // Play starts on the quickest link; the player then climbs silently: VegaMovies / RogMovies are waited for 25 s, then
    // the highest rung that is there (OTT above 720p, else MovieBox MP4). Each step fades in at the same frame when every
    // safety check passes, else one quick switch with a still frame. 4K is never automatic (the pill offers it).
    fun hasLang(s: StreamItem, code: String?): Boolean {
        val want = (if (BuildConfig.IS_TV) code else heardLang ?: code)?.let { langName(it) } ?: return true
        val l = (if (BuildConfig.IS_TV) s.languages() else OrigLang.same(s.languages())).filter { it != "multi" && it != "unlabelled" }
        return l.isEmpty() || "multi" in s.languages() || l.any { it.equals(want, true) }
    }
    // ───── 0.9.4 (hdrMode): HDR on → an HDR copy is found and faded in at the same moment; off → back to the regular copy ─────
    // The fade is the same quiet switch as the ladder / Upgrade (ottSwapTo: same length, same audio language, same frame).
    // The remembered choice (Quality › HDR) starts every play on the instant regular copy first, then fades to HDR.
    /** HDR wanted now. Never on screens that can't show it. */
    var hdrWant by remember { mutableStateOf(Feature.hdrMode && !BuildConfig.IS_TV && HdrRule.on(vm) && PicturePref.hdrScreen(ctx)) }
    /** Turned on / off from the Quality sheet during this play (the remembered choice alone is "automatic"). */
    var hdrTapped by remember(p.key) { mutableStateOf(false) }
    /** The regular copy that played before HDR (HDR off fades back to it). */
    var hdrFrom by remember(p.key) { mutableStateOf<StreamItem?>(null) }
    if (Feature.hdrMode && !BuildConfig.IS_TV) LaunchedEffect(hdrWant, firstFrame, p.key) {
        if (!firstFrame || usingVlc) return@LaunchedEffect
        if (!hdrWant) {
            val back = hdrFrom ?: return@LaunchedEffect
            hdrFrom = null
            if (now?.url == back.stream.url) return@LaunchedEffect
            PlayTiming.late("HDR off: back to the regular copy")
            val ok = runCatching { ottSwapTo(back, asked = true, why = "HDR off") }.getOrDefault(false)
            if (!ok || now?.url != back.stream.url) switchTo(back, "Regular picture", why = "HDR off")
            return@LaunchedEffect
        }
        if (runCatching { HdrRule.isHdr(player.videoFormat) }.getOrDefault(false)) return@LaunchedEffect
        if (hdrFrom != null) return@LaunchedEffect
        val asked = hdrTapped
        if (!asked && Together.active()) { ActLog.add("SWITCH", "auto · HDR — not in a Watch together room"); return@LaunchedEffect }
        if (!asked) {
            // The remembered choice: never on slow or metered internet unless it is clearly fast; only once the regular
            // copy plays smoothly with some of it loaded ahead.
            delay(4_000)
            val metered = runCatching { (ctx.getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager).isActiveNetworkMetered }.getOrDefault(true)
            val fast = bwNow[0] >= (Rules.num(Rules.WEAK_MIN_BW) * 2_000_000).toLong()
            val weak = hlsCap > 0 || (lastSlowAt > 0 && SystemClock.uptimeMillis() - lastSlowAt < Rules.ms(Rules.WEAK_COOLDOWN))
            if (weak || (metered && !fast)) { ActLog.add("SWITCH", "auto · HDR — not now: ${if (weak) "the internet was slow" else "mobile data, not clearly fast"}"); return@LaunchedEffect }
            withTimeoutOrNull(60_000) { while (buffering || curBuffered() - curPos() < 15_000) delay(1_000) } ?: return@LaunchedEffect
        }
        val cur = now?.url?.let { itemFor(it) } ?: return@LaunchedEffect
        val curAudio = runCatching { player.currentTracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }
            ?.let { g -> (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let { g.getTrackFormat(it).language } } }.getOrNull()
        // HDR copies: what the player already knows, the link memory, then every source (the cloud first) for ≤ 20 s.
        val pool = LinkedHashMap<String, StreamItem>()
        fun take(l: List<StreamItem>) = l.forEach { s -> val u = s.stream.url; if (u != null && HdrRule.named(s)) pool.putIfAbsent(u, s) }
        fun cands() = vm.rankedCandidates(pool.values.toList(), "auto", quickOnly = false).filter {
            it.stream.url != cur.stream.url && !Ranker.isDead(it) && !Ranker.knownUnseekable(it) && !it.unplayableHere() &&
                it.addonName !in wrongAddons && hasLang(it, curAudio) && vm.langRank(it) <= vm.langRank(cur)
        }
        take(known + quickList)
        if (Feature.linkMemory) LinkMemory.get(ctx, p.key)?.let { take(it) }
        if (cands().isEmpty()) withTimeoutOrNull(20_000) {
            vm.streamsFlow(type, p.key).first { (l, d) -> take(vm.filtered(l).list); d || cands().size >= 3 }
        }
        val list = cands().take(3)
        if (list.isEmpty()) {
            ActLog.add("SWITCH", "${if (asked) "you" else "auto"} · HDR — no HDR copy for this title")
            if (asked) Snack.show("HDR isn't available for this title")
            return@LaunchedEffect
        }
        for (c in list) {
            if (!hdrWant || now?.url != cur.stream.url) return@LaunchedEffect
            val ok = runCatching { ottSwapTo(c, asked = false, why = "HDR") }.getOrDefault(false)
            if (ok && now?.url == c.stream.url) {
                hdrFrom = cur
                byHand = true   // your picture choice: no automatic swap away from it
                if (asked) Snack.show("✨ HDR on")
                else Snack.show("✨ Switched to HDR — your preference\nPrefer the regular picture? Turn off HDR in Quality.", millis = 6_000)
                return@LaunchedEffect
            }
        }
        if (asked) Snack.show("HDR isn't available for this title")
    }
    fun rung(s: StreamItem): Int = when {
        s.isVega() || (!BuildConfig.IS_TV && SrcOrder.is4kHub(s.addonName)) -> 3   // 0.9.48: 4KHDHub right after VegaMovies
        s.isOtt() -> if (s.effectiveRes() > 720) 2 else 0
        s.isMovieBox() -> if (s.mbKind() == 2) 1 else 0
        else -> if (BuildConfig.IS_TV) -1 else 0
    }
    /** What actually plays: a playlist that tops out at 720p counts as 720p. */
    fun rungNow(s: StreamItem): Int {
        val r = rung(s)
        if (r != 2 || usingVlc) return r
        val top = runCatching { player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }.flatMap { g -> (0 until g.length).map { g.getTrackFormat(it).height } }.maxOrNull() }.getOrNull() ?: 0
        return if (top in 1..720) 0 else 2
    }
    LaunchedEffect(firstFrame) {
        // 0.9.3: auto-switch per device type from the rules (phone on, TV off by default — as before).
        if (!firstFrame || !Rules.autoSwitchHere() || usingVlc || !vm.pluginMode() || ottSwapStarted || byHand) return@LaunchedEffect
        val start = now?.url?.let { itemFor(it) } ?: return@LaunchedEffect
        if (rung(start) < 0 || rung(start) >= 3) return@LaunchedEffect
        ottSwapStarted = true
        ottSwapping = true
        scope.launch {
            val pool = java.util.concurrent.ConcurrentHashMap<String, StreamItem>()
            val gather = scope.launch {
                if (Feature.dataDiet) delay(if (BuildConfig.IS_TV) 20_000 else 2_000)   // 0.9.7: no second search while the film starts
                runCatching { vm.streamsFlow(type, p.key).collect { (l, _) -> vm.filtered(l).list.filter { rung(it) >= 1 }.forEach { s -> s.stream.url?.let { u -> pool.putIfAbsent(u, s) } } } }
            }
            try {
                val t0 = SystemClock.elapsedRealtime()
                val tried = HashSet<String>()
                // A source whose copies failed twice to fade in is left alone (Endgame: 11 VegaMovies copies in 50 s).
                val failsBy = HashMap<String, Int>()
                val stallTicks = ArrayDeque<Long>()
                PlayTiming.late("ladder: playing rung ${rungNow(start)} (${Public.streamName(start)}) — climbing to the best copy")
                while (SystemClock.elapsedRealtime() - t0 < 600_000) {
                    val cur = now?.url?.let { itemFor(it) } ?: break
                    if (usingVlc || byHand || cur.addonName == LiveServer.NAME) break
                    val here = rungNow(cur)
                    if (here >= 3 || !BuildConfig.IS_TV && laneState == 1) break
                    // 0.9.9: no climbing while in a Watch together room (waits; climbs again after the room).
                    if (Together.active()) { delay(2_000); continue }
                    // Never at the cost of the film you're watching: only while it plays smoothly with 30 s loaded ahead —
                    // unless this copy itself keeps buffering (8 s or more of the last minute): then a better copy is
                    // switched to straight away (Infinity War: MovieBox DASH kept stalling while VegaMovies was there).
                    val tNow = SystemClock.elapsedRealtime()
                    if (buffering && firstFrame) stallTicks.addLast(tNow)
                    while (stallTicks.isNotEmpty() && tNow - stallTicks.first() > 60_000) stallTicks.removeFirst()
                    val struggling = stallTicks.size >= Rules.int(Rules.WEAK_STRUGGLE)
                    // 0.9.84: a 1080p playlist that plays stays. Five tries with a second player in two minutes made the film stutter.
                    if (SrcOrder.fastHls(cur) && (!struggling || isPlay4u(cur))) { delay(1_000); continue }
                    // 0.9.85 (owner): MovieBox's MP4 stays too; a better copy is offered (HD offer). Its adaptive stream still climbs.
                    if (!BuildConfig.IS_TV && cur.isMovieBox() && cur.mbKind() == 2 && !struggling) { delay(1_000); continue }
                    // 0.9.7 (addonFirst): the quality lane goes first; the ladder climbs only when it found nothing (≤ 90 s wait).
                    // 0.9.49: on phones this ladder goes first (the lane's 4KHDHub came in while VegaMovies was there).
                    if (BuildConfig.IS_TV && Feature.addonFirst && !struggling) {
                        if (laneState == 1) break
                        if (laneState == 0 && tNow - t0 < 90_000) { delay(1_000); continue }
                    }
                    // 0.9.7 (dataDiet): not in the first 30 s; ≥ 20 s ahead on Wi-Fi, ≥ 30 s on mobile data.
                    val needAhead = if (!BuildConfig.IS_TV) 15_000L else if (Feature.dataDiet) (if (isOnWifi(ctx)) DataDiet.AHEAD_WIFI_MS else DataDiet.AHEAD_MOBILE_MS) else 30_000L
                    val tooEarly = Feature.dataDiet && tNow - t0 < (if (BuildConfig.IS_TV) DataDiet.CLIMB_AFTER_MS else 10_000L)
                    if (!struggling && (buffering || tooEarly || curBuffered() - curPos() < needAhead)) { delay(1_000); continue }
                    // 0.9.75 (from Xstream 0.8.11): no heavy upgrades on weak internet (they took the speed the film needed),
                    // 3 tries per title. Phones; TV has its own rules.
                    if (!BuildConfig.IS_TV && (hlsCap > 0 || (lastSlowAt > 0 && SystemClock.uptimeMillis() - lastSlowAt < Rules.ms(Rules.WEAK_COOLDOWN)) || tried.size >= Rules.int(Rules.SWITCH_TRIES).let { if (BuildConfig.IS_TV) it else maxOf(it, 6) } ||
                        (bwNow[0] in 1 until (Rules.num(Rules.WEAK_MIN_BW) * 1_000_000).toLong()))) { delay(2_000); continue }
                    val hdrOff = HdrRule.banned(vm)
                    // The language you're hearing: a copy that names its languages and doesn't have it is skipped
                    // before opening (Heart of Stone: 7 Hindi-only MovieBox files tried for an English film).
                    val curAudio = runCatching { player.currentTracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }
                        ?.let { g -> (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let { g.getTrackFormat(it).language } } }.getOrNull()
                    val ok = vm.rankedCandidates(pool.values.toList(), "auto", quickOnly = false).filter {
                        it.stream.url !in tried && (failsBy[it.addonName] ?: 0) < 2 && it.effectiveRes() in 1000..1199 && (!BuildConfig.IS_TV || vm.langRank(it) <= vm.langRank(cur)) && !it.unplayableHere() &&
                            !Ranker.knownUnseekable(it) && !Ranker.isDead(it) && !(hdrOff && (HdrRule.named(it) || it.stream.url in hdrBlocked)) && rung(it) > here &&
                            !(Feature.addonFirst && !hdrWant && HdrRule.named(it)) &&   // 0.9.9: HDR only with HDR mode on
                            it.addonName !in wrongAddons && Ranker.groupKey(it) !in langMissGroups && hasLang(it, curAudio) &&
                            // Never one streaming service for another (Netflix ↔ Prime: different cuts, different shows).
                            !(cur.isOtt() && it.isOtt())
                    }
                    val waited = SystemClock.elapsedRealtime() - t0 >= Rules.ms(Rules.SWITCH_VEGA_WAIT) + (if (Feature.dataDiet) 20_000L else 0L) || struggling
                    // VegaMovies / RogMovies first; after 25 s without them, the highest rung that is there.
                    // 0.9.49: VegaMovies / RogMovies; 4KHDHub after 25 s without them; MovieBox's MP4 when none of those is there.
                    val c = ok.firstOrNull { rung(it) == 3 && (it.isVega() || waited) }
                        ?: (if (waited) (ok.firstOrNull { rung(it) == 2 } ?: ok.firstOrNull { rung(it) == 1 }) else null)
                    if (c == null) { delay(1_000); continue }
                    tried += c.stream.url!!
                    val why = "ladder ${here} → ${rung(c)} (${if (rung(c) == 3) "VegaMovies/RogMovies" else if (rung(c) == 2) "OTT 1080p" else "MovieBox MP4"})"
                    PlayTiming.late("$why: trying ${Public.streamName(c)}")
                    if (struggling) {
                        // The copy playing keeps stalling: a quick switch now beats waiting for a perfect fade.
                        stallTicks.clear()
                        switchTo(c, null, auto = true, why = "$why — this copy keeps buffering")
                        delay(10_000); continue
                    }
                    // Fade only (no reload, no "Resuming"): if it can't be faded, the next copy is tried later.
                    val swapped = runCatching { ottSwapTo(c, why = why) }.getOrDefault(false)
                    if (!swapped) failsBy[c.addonName] = (failsBy[c.addonName] ?: 0) + 1
                }
            } finally {
                gather.cancel()
                shadow?.takeIf { it !== player }?.let { runCatching { it.release() }; shadow = null; shadowAlpha = 0f }
                ottSwapping = false
            }
        }
    }
    LaunchedEffect(firstFrame, p.key, "p4u") {
        if (!firstFrame || BuildConfig.IS_TV || Together.active()) return@LaunchedEffect
        val t0 = SystemClock.elapsedRealtime(); var p4uTried = false
        while (!p4uTried && SystemClock.elapsedRealtime() - t0 < 45_000) {
            delay(1_000)
            // 0.9.85 (owner): started on the quickest playlist; Play4u (better picture, several languages) fades in once, then stays.
            val cur = now?.url?.let { itemFor(it) }
            if (!p4uTried && !byHand && !userPicked && !usingVlc && shadow == null && cur != null && SrcOrder.fastHls(cur) && !isPlay4u(cur) && !buffering && SystemClock.elapsedRealtime() - t0 > 2_500) {
                val want = LangPick.current ?: OrigLang.order(emptyList()).firstOrNull() ?: "original"
                val code = if (want == "original") OrigLang.code() else langCodeOf(want)
                val c = known.firstOrNull { isPlay4u(it) && it.stream.url !in tried && !Ranker.isDead(it) && ManifestPeek.good(it.stream.url.orEmpty()) && (code == null || code in ManifestPeek.of(it.stream.url)?.langs.orEmpty()) }
                if (c != null) { p4uTried = true; runCatching { ottSwapTo(c, why = "Audio → Play4u (better picture)") } }
            }
        }
    }
    // 0.9.85 (owner): MovieBox's MP4 plays and an HD copy was found: it is offered once, nothing is saved ahead.
    LaunchedEffect(firstFrame, p.key) {
        if (!firstFrame || BuildConfig.IS_TV) return@LaunchedEffect
        val t0 = SystemClock.elapsedRealtime(); val seen = HashSet<String>()
        delay(9_000)
        while (SystemClock.elapsedRealtime() - t0 < 180_000) {
            val cur = now?.url?.let { itemFor(it) }
            if (cur == null || byHand || usingVlc || !cur.isMovieBox() || cur.mbKind() != 2) return@LaunchedEffect
            if (Together.active() || locked || inPip || buffering) { delay(2_000); continue }
            val hear = heardLang ?: runCatching { player.currentTracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }?.let { g -> (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let { g.getTrackFormat(it).language } } }.getOrNull()
            val c = known.filter { (it.isVega() || SrcOrder.is4kHub(it.addonName)) && it.effectiveRes() in 1000..1199 && it.stream.url !in seen && it.stream.url !in tried && !it.unplayableHere() &&
                !Ranker.knownUnseekable(it) && !Ranker.isDead(it) && !(HdrRule.banned(vm) && HdrRule.named(it)) && hasLang(it, hear) }.minByOrNull { if (it.isVega()) 0 else 1 }
            val u = c?.stream?.url
            if (c == null || u == null) { delay(2_000); continue }
            seen += u
            val pr = StreamCache.probe(u)
            if (!pr.ok || !pr.seekable) { delay(500); continue }
            ActLog.add("PLAY", "HD offer shown · ${c.addonName}")
            hdOffer = c; delay(14_000); hdOffer = null
            return@LaunchedEffect
        }
    }
    // 0.9.7 (addonFirst): quality lane — quietly, once playback is steady, CNCVerse Rocky (Vega / Rog) and HdHub are asked
    // through the cloud finder; a clearly better copy (4K / 60 fps / HDR / higher bitrate) fades in with ottSwapTo (same
    // length, same audio language, same frame). One run per play.
    LaunchedEffect(firstFrame, p.key) {
        if (!Feature.addonFirst || !firstFrame || laneState != 0) return@LaunchedEffect
        if (BuildConfig.IS_TV || usingVlc || byHand || !vm.upgradeAllowed() || !QualityLane.hasAddons(vm, type, p.key)) { laneState = 2; return@LaunchedEffect }
        val t0 = SystemClock.elapsedRealtime()
        var ready = false
        while (SystemClock.elapsedRealtime() - t0 < 300_000) {
            val weak = hlsCap > 0 || (lastSlowAt > 0 && SystemClock.uptimeMillis() - lastSlowAt < Rules.ms(Rules.WEAK_COOLDOWN)) ||
                (bwNow[0] in 1 until (Rules.num(Rules.WEAK_MIN_BW) * 1_000_000).toLong())
            if (byHand || usingVlc) { laneState = 2; return@LaunchedEffect }
            if (!buffering && !weak && shadow == null && !Together.active() && (!ottSwapping || SystemClock.elapsedRealtime() - t0 > 90_000) &&   // 0.9.9: never in a room
                DataDiet.climbOk(SystemClock.elapsedRealtime() - t0, curBuffered() - curPos(), isOnWifi(ctx))) { ready = true; break }
            delay(1_000)
        }
        val cur = now?.url?.let { itemFor(it) }
        if (!BuildConfig.IS_TV && cur != null && (rung(cur) >= 3 || SrcOrder.fastHls(cur) || cur.isMovieBox() && cur.mbKind() == 2)) { laneState = 2; return@LaunchedEffect }
        if (!ready || cur == null || Together.active()) { laneState = 2; return@LaunchedEffect }
        val found = QualityLane.fetch(vm, type, p.key)
        if (found.isEmpty()) { ActLog.add("SWITCH", "auto · quality lane — nothing from the addons"); laneState = 2; return@LaunchedEffect }
        val curAudio = runCatching { player.currentTracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }
            ?.let { g -> (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let { g.getTrackFormat(it).language } } }.getOrNull()
        // 0.9.9: HDR only with HDR mode on; 4K only when you chose 4K (Quality › 4K) — never by the lane itself.
        val hdrOk = hdrWant && !HdrRule.banned(vm) && PicturePref.hdrScreen(ctx)
        val allow4k = quality == Quality4K.id
        val list = vm.filtered(found).list.filter { s ->
            val u = s.stream.url
            u != null && u != cur.stream.url && !s.unplayableHere() && !Ranker.knownUnseekable(s) && !Ranker.isDead(s) &&
                hasLang(s, curAudio) && !TitleMatch.wrong(s, type, p.key) &&
                s.addonName !in wrongAddons && Ranker.groupKey(s) !in langMissGroups && !(!hdrOk && (HdrRule.named(s) || u in hdrBlocked))
        }.mapNotNull { s -> QualityLane.reason(cur, s, hdrOk, allow4k)?.let { s to it } }
            .sortedByDescending { QualityLane.score(it.first) }.take(2)
        if (list.isEmpty()) ActLog.add("SWITCH", "auto · quality lane — ${found.size} links, none clearly better")
        for ((c, why) in list) {
            if (byHand || now?.url != cur.stream.url) break
            withTimeoutOrNull(30_000) { while (shadow != null) delay(1_000) }   // another fade is running: wait for it
            val ok = runCatching { ottSwapTo(c, asked = false, why = "quality lane · $why", laneHdr = hdrOk, lane4k = allow4k) }.getOrDefault(false)
            if (ok && now?.url == c.stream.url) {
                Snack.show("✨ Better quality found — switched to ${QualityLane.label(c)}")
                ActLog.add("SWITCH", "auto · quality lane · $why → ${Public.streamName(c)}")
                laneState = 1; return@LaunchedEffect
            }
        }
        laneState = 2
    }
    /** An online subtitle: reload this link from the same second with it added first, and pick it. */
    fun addOnlineSub(sub: Subtitle) {
        val cur = now ?: return
        if (ext?.sub?.url?.let { sameSubUrl(it, sub.url) } == true) return   // already on: no reload, no flicker
        vm.setPlayerPref("subs", sub.lang)
        // Shown by the app itself: no reload, the video keeps playing.
        if (!usingVlc) {
            scope.launch {
                val c = ExtSubs.load(sub.url)
                if (c != null) { subsByHand = true; autoPickedSub = false; manualSync = false; ext = ExtActive(sub, c); disableExoText(); Snack.show("Subtitles: ${sub.lang.uppercase()}") }
                else Snack.show("That subtitle file couldn't be read — try another one")
            }
            return
        }
        panel = null
        if (!usingVlc) player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).setPreferredTextLanguage(sub.lang).build()
        load(Now(cur.url, listOf(sub) + cur.subs.filter { it.url != sub.url }, cur.source, cur.addon), keepPos(), "Adding subtitles")
    }
    fun setQuality(id: String) {
        quality = id; qualityMenu = false; poke++
        vm.setPlayerPref("quality", id)
        val st = vm.pickQuick(quickList, id) ?: return
        if (st.stream.url != now?.url) fadeTo(st, AllQualityLevels.firstOrNull { it.id == id }?.label, "Quality menu → ${AllQualityLevels.firstOrNull { it.id == id }?.label ?: id}")
    }
    fun setAspect(i: Int, label: String = AspectModes[i].first) {
        cinematic = false
        // A pinch zoom left on top made Fit / Crop look like nothing changed: a frame choice starts from no zoom.
        fz = 1f; fzX = 0f; fzY = 0f
        aspectIdx = i; resize = AspectModes[i].second; aspectLabel = label
        vlc?.setAspect(if (BuildConfig.IS_TV && i == 2) 0 else i)
        if (!BuildConfig.IS_TV) vm.setPlayerPref("aspect", i.toString())
    }

    // ───── Elite auto quality ─────
    // With "Auto" chosen and Elite on, the player steps between 4K / 1080p / 720p (TV: 1080p / 720p) at the same second:
    // down after two stalls (or one long one), up again after 90 s of smooth playback with a full buffer.
    var stalls by remember { mutableIntStateOf(0) }
    var tvHlsDropped by remember { mutableStateOf(false) }
    val loadBackFr = remember { FocusRequester() }
    val loadSrcFr = remember { FocusRequester() }
    /** TV 0.9.4: the quality chosen in the sheet (its white frame). */
    var tvChosen by remember { mutableStateOf("Auto") }
    var stallAt by remember { mutableLongStateOf(0L) }
    // ───── 0.9.75 (from Xstream 0.8.11): quality that follows the internet, with no loading (phones) ─────
    // Every second: seconds loaded ahead + the measured speed. Inside an HLS stream the next lower quality is chosen
    // BEFORE the buffer runs out (speed below what this quality needs and < 10 s ahead), so the loaded part keeps playing
    // and the next piece is lighter — no ring. Up one step when the speed has carried 1.4× the next quality for 12 s with
    // 20 s ahead. A step up that stalls within 60 s waits longer next time (30 s, 60 s…). Only in Auto.
    DisposableEffect(player) {
        val pl = player
        val l = object : androidx.media3.exoplayer.analytics.AnalyticsListener {
            override fun onBandwidthEstimate(eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, totalLoadTimeMs: Int, totalBytesLoaded: Long, bitrateEstimate: Long) {
                bwNow[0] = if (bwNow[0] == 0L) bitrateEstimate else (bwNow[0] * 6 + bitrateEstimate * 4) / 10
            }
        }
        runCatching { pl.addAnalyticsListener(l) }
        onDispose { runCatching { pl.removeAnalyticsListener(l) } }
    }
    LaunchedEffect(firstFrame, p.key) {
        if (!firstFrame || BuildConfig.IS_TV) return@LaunchedEffect
        val ffAt = SystemClock.uptimeMillis()   // 0.9.7: when the picture came (step-down guard)
        var loggedFor: String? = null
        var capFor: String? = null
        var goodSince = 0L
        var upAt = 0L
        var upWait = 12_000L
        fun setCap(h: Int) {
            hlsCap = h
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setMaxVideoSize(Int.MAX_VALUE, if (h > 0) h else Int.MAX_VALUE).build()
        }
        while (isActive) {
            delay(1_000)
            if (usingVlc) continue
            val url = now?.url ?: continue
            if (capFor != url) { if (hlsCap > 0) setCap(0); capFor = url; goodSince = 0L; upWait = 12_000L }
            val g = player.currentTracks.groups.firstOrNull { it.type == C.TRACK_TYPE_VIDEO }
            val rungs = g?.let { gg -> (0 until gg.length).map { gg.getTrackFormat(it) }.filter { it.height > 0 }
                .groupBy { it.height }.map { (h, fs) -> h to (fs.maxOf { it.bitrate.takeIf { b -> b > 0 } ?: it.peakBitrate.takeIf { b -> b > 0 } ?: (h * h * 2) }) } }
                .orEmpty().sortedByDescending { it.first }
            if (rungs.isNotEmpty() && loggedFor != url) { loggedFor = url; ActLog.add("QUALITY", "stream qualities: ${rungs.joinToString(", ") { "${it.first}p ${it.second / 1000} kb/s" }}") }
            if (byHand || qChosen != "auto" || switching || !firstFrame) continue
            if (g != null && player.trackSelectionParameters.overrides.keys.any { it == g.mediaTrackGroup }) continue
            val t = SystemClock.uptimeMillis()
            val ahead = (player.bufferedPosition - player.currentPosition).coerceAtLeast(0)
            val bw = bwNow[0]
            val curH = player.videoSize.height.takeIf { it > 0 } ?: rungs.firstOrNull()?.first ?: continue
            val cur = rungs.minByOrNull { kotlin.math.abs(it.first - curH) }
            val afterSeek = t - seekedAt < 6_000
            if (buffering && !afterSeek) {
                lastSlowAt = t; goodSince = 0L
                if (upAt > 0 && t - upAt < 60_000) { upWait = (upWait * 2).coerceAtMost(120_000); upAt = 0L }
            }
            if (rungs.size > 1 && cur != null) {
                val top = if (hlsCap > 0) minOf(hlsCap, cur.first) else cur.first
                val topRate = rungs.firstOrNull { it.first <= top }?.second ?: cur.second
                // Down, early: the speed can't carry this quality and the loaded part is getting short (or it already stalled).
                val tooSlow = bw in 1 until (topRate * 12 / 10) && ahead < 10_000
                // 0.9.7 (dataDiet): first 10 s after the start / a jump: little ahead alone is no reason while the speed is ≥ 2× this quality.
                val hold = Feature.dataDiet && DataDiet.holdQuality(t - maxOf(ffAt, seekedAt), ahead, bw, topRate.toLong())
                if (!afterSeek && !hold && (tooSlow || (buffering && t - stallAt > 1_500))) {
                    val lower = rungs.firstOrNull { it.first < top - 50 && (bw <= 0 || it.second * 12 / 10 <= bw || it == rungs.last()) }
                        ?: rungs.firstOrNull { it.first < top - 50 }
                    if (lower != null) {
                        stalls = 0; setCap(lower.first); goodSince = 0L; lastSlowAt = t
                        ActLog.add("QUALITY", "speed ${bw / 1000} kb/s, ${ahead / 1000} s ahead → ${lower.first}p inside the stream (no reload)")
                    }
                } else if (hlsCap > 0) {
                    // Up: steady speed for 12 s (longer after a failed climb) with 20 s ahead.
                    val next = rungs.filter { it.first > hlsCap + 50 }.minByOrNull { it.first }
                    val canCarry = next != null && bw > next.second * 14 / 10 && ahead > 20_000 && !buffering
                    if (!canCarry) goodSince = 0L
                    else if (goodSince == 0L) goodSince = t
                    else if (t - goodSince >= upWait) {
                        val newCap = if (next!!.first >= rungs.first().first) 0 else next.first
                        setCap(newCap); upAt = t; goodSince = 0L
                        ActLog.add("QUALITY", "speed ${bw / 1000} kb/s steady → " + (if (newCap == 0) "top quality" else "${newCap}p") + " (no reload)")
                    }
                }
            } else if (rungs.size <= 1 && hlsCap == 0 && !afterSeek && ((buffering && t - stallAt > 3_000) || stalls >= 2)) {
                // One quality only: a lighter copy, faded in (not more than once a minute).
                if (t - upAt > 60_000) {
                    val curItem = itemFor(url)
                    val c = (known + quickList).distinctBy { it.stream.url }.filter { it.stream.url != url && it.stream.url.orEmpty() !in tried && !Ranker.isDead(it) &&
                        it.effectiveRes() in 1 until (curH - 50) && (curItem == null || vm.langRank(it) <= vm.langRank(curItem)) }
                        .sortedWith(compareBy<StreamItem>({ if (it.isPlaylist()) 0 else 1 }, { -it.effectiveRes() })).firstOrNull()
                    if (c != null) {
                        stalls = 0; upAt = t; lastSlowAt = t
                        ActLog.add("QUALITY", "slow internet, one-quality stream → lighter copy ${Public.streamName(c)} (fade)")
                        runCatching { ottSwapTo(c, why = "slow internet → lighter copy") }
                    }
                }
            }
        }
    }
    LaunchedEffect(stalls) {
        if (BuildConfig.IS_TV && stalls >= 2 && player.trackSelectionParameters.forceHighestSupportedBitrate && itemFor(now?.url.orEmpty())?.isMovieBox() != true) {
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setForceHighestSupportedBitrate(false).build()
            tvHlsDropped = true
            PlayTiming.late("TV: buffering — streaming playlist back to automatic quality")
        }
    }
    // TV 0.9.4 (as Xstream 0.8.11): the playlist that dropped lower climbs back to its best once playback has been smooth
    // for 90 s with a full buffer (only on Auto — a quality picked in the sheet stays).
    LaunchedEffect(tvHlsDropped, now?.url) {
        if (!BuildConfig.IS_TV || !tvHlsDropped) return@LaunchedEffect
        var smooth = SystemClock.uptimeMillis()
        while (isActive) {
            delay(5000)
            val t = SystemClock.uptimeMillis()
            if (buffering || stalls > 0 && t - stallAt < 90_000) smooth = t
            val pinned = player.trackSelectionParameters.overrides.keys.any { it.type == C.TRACK_TYPE_VIDEO }
            if (!pinned && t - smooth > 90_000 && player.bufferedPosition - player.currentPosition > 45_000) {
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setForceHighestSupportedBitrate(true).build()
                tvHlsDropped = false; stalls = 0
                PlayTiming.late("TV: smooth again — streaming playlist back to its best quality")
                return@LaunchedEffect
            }
        }
    }
    LaunchedEffect(buffering, firstFrame) {
        if (firstFrame && buffering && !switching) {
            val t = SystemClock.uptimeMillis()
            stalls = if (t - stallAt < 90_000) stalls + 1 else 1
            stallAt = t
        }
    }
    LaunchedEffect(firstFrame, quality, quickList.size) {
        if (!firstFrame || quality != "auto" || quickList.isEmpty() || !isOn(opt("autoQuality")) || !vm.eliteOn()) return@LaunchedEffect
        stalls = 0
        var smoothSince = SystemClock.uptimeMillis()
        val ladder = if (BuildConfig.IS_TV) listOf(720, 1080) else listOf(720, 1080, 2160)
        fun streamAt(r: Int, cur: StreamItem): StreamItem? = quickList
            .filter { vm.isQuick(it) && it.resolution() == r && it.stream.url.let { u -> u != null && u !in tried } &&
                // 0.9.76: with HDR off, no HDR copy and no 4K copy whose picture isn't known (MovieBox "2160p SDR" was HDR).
                !(HdrRule.banned(vm) && (HdrRule.named(it) || it.stream.url in hdrBlocked || it.resolution() >= 2160)) &&
                // On the Live server, a lighter Live server file of the same title; never another source.
                (cur.addonName != LiveServer.NAME || it.addonName == LiveServer.NAME) }
            .sortedWith(compareBy({ if (it.addonName == cur.addonName) 0 else 1 }, { vm.langRank(it) }))
            .firstOrNull()?.takeIf { vm.langRank(it) <= vm.langRank(cur) }
        while (isActive) {
            delay(4000)
            val url = now?.url ?: continue
            val cur = itemFor(url) ?: continue
            val res = cur.resolution()
            val t = SystemClock.uptimeMillis()
            if (buffering || stalls > 0) smoothSince = t
            // 0.9.3: weak-network thresholds from the rules (defaults as before: 2 stalls / 5 s, up after 90 s with 45 s ahead).
            val longStall = buffering && t - stallAt > Rules.int(Rules.WEAK_LONG_STALL) && t - seekedAt > 60_000
            if ((stalls >= Rules.int(Rules.WEAK_STALLS) && t - seekedAt > 60_000) || longStall) {
                val lower = ladder.filter { it < res }.sortedDescending().firstNotNullOfOrNull { r -> streamAt(r, cur) }
                if (lower != null) { stalls = 0; switchTo(lower, "Auto · ${lower.resolution()}p (slow connection)", auto = true, why = "slow connection, lower quality"); return@LaunchedEffect }
            } else if (!usingVlc && t - smoothSince > Rules.ms(Rules.WEAK_UP_SMOOTH) && player.bufferedPosition - player.currentPosition > Rules.ms(Rules.WEAK_AHEAD)) {
                val higher = ladder.filter { it > res }.sorted().firstNotNullOfOrNull { r -> streamAt(r, cur) }
                if (higher != null) { switchTo(higher, "Auto · ${higher.resolution()}p", auto = true, why = "connection good again, higher quality"); return@LaunchedEffect }
                smoothSince = t // nothing better: check again later
            }
        }
    }

    // ───── Remote seeking: ◀ ▶ move a target (with a preview frame); OK / Play jumps there, or it jumps by itself 1.6 s later ─────
    fun commitSeek() {
        val t = pendingSeek ?: return
        pendingSeek = null
        seekAbs(t); pos = t; poke++
    }
    fun nudgeSeek(forward: Boolean, repeat: Int) {
        val d = curDur()
        if (d <= 0L) return
        // On the seek bar: 10 s a press (30 s while held down). TV 0.8.5: held longer → 30 s, then 1 min a step.
        val step = if (BuildConfig.IS_TV) (if (repeat >= 24) 60_000L else if (repeat >= 8) 30_000L else 10_000L) else if (repeat >= 6) 30_000L else 10_000L
        val base = pendingSeek ?: curPos()
        pendingSeek = (base + if (forward) step else -step).coerceIn(0L, d)
        if (!(BuildConfig.IS_TV && tvSeekOnly)) controls = true
        poke++; seekKeyTick++
        thumbs?.warmUp()
    }
    /** Controls hidden: ◀ ▶ jump 30 s straight away, shown as a bubble that adds up while you keep pressing. */
    fun bubbleSeek(forward: Boolean) {
        // Phones: a plain 10 s jump with the small hint (the 30 s bubble is TV only).
        if (!BuildConfig.IS_TV) { seekBy(if (forward) 10_000 else -10_000); hintSeek(if (forward) 10 else -10); return }
        val d = curDur()
        if (d <= 0L) return
        seekAbs((curPos() + if (forward) 30_000L else -30_000L).coerceIn(0L, d))
        val b = bubble
        bubble = if (b != null && b.first == forward) forward to (b.second + 30) else forward to 30
        bubbleTick++
    }
    /** Hide the controls; play on if ▲ had paused the video. */
    fun hideControls() {
        controls = false; more = false
        if (pausedByUp) { pausedByUp = false; if (!isPlayingNow()) togglePlay() }
    }
    /** TV: Back (or ▲ in Watch Next / ▼ under the buttons) — everything away, the video plays on. */
    fun tvClearAll() {
        watchNext = false; panel = null; panelFromMore = false; tvPillMode = false; qualityMenu = false; tvQ = false; showEpisodes = false; showInfo = false; pendingSeek = null
        controls = false; more = false; tvZone = "bar"; pausedByUp = false
        val paused = if (usingVlc) vlc?.isPlaying != true else !player.playWhenReady
        if (paused && firstFrame) togglePlay()
    }
    fun handleBack() {
        if (BuildConfig.IS_TV && firstFrame && !locked && failure == null) {
            if (tvQ) { tvQ = false; controls = true; tvZone = "top"; return }
            if (tvSeekOnly) { pendingSeek = null; tvSeekOnly = false; return }
            if (tvPillMode) { tvPillMode = false; return }
            if (panel != null && panelFromMore) { panel = null; panelFromMore = false; controls = true; more = true; return }
            if (watchNext || panel != null || qualityMenu || showEpisodes || showInfo || controls || more || pendingSeek != null || !isPlayingNow() && !(if (usingVlc) vlc?.isPlaying == true else player.playWhenReady)) { tvClearAll(); return }
            onBack(); return
        }
        when {
            watchNext -> watchNext = false
            panel != null -> panel = null
            qualityMenu -> qualityMenu = false
            showEpisodes -> showEpisodes = false
            showInfo -> showInfo = false
            pendingSeek != null -> pendingSeek = null
            locked && firstFrame -> { controls = true; poke++ }
            // TV: the first Back hides the controls, the next one leaves.
            BuildConfig.IS_TV && controls && firstFrame -> { controls = false; more = false }
            else -> onBack()
        }
    }
    /** TV: the green "better quality is ready" pill is on screen (for 30 s, or while the controls show). */
    fun tvUpVisible(): Boolean = BuildConfig.IS_TV && tvUp != null && !tvUpHidden && tvUpLeft > 0
    /** The pills on screen now, top to bottom. */
    fun tvPills(): List<String> = buildList { if (tvSkipOn) add("skip"); if (tvUpVisible()) add("upg"); if (tvNextOn) add("next") }.filter { it !in tvPillGone }
    /** ▶ / ▼ on a pill: it slides away that way and stays gone until it shows up again. */
    fun tvSendAway(k: String, dir: String) {
        tvPillGoneDir = tvPillGoneDir + (k to dir); tvPillGone = tvPillGone + k
        if (k == "upg") tvUpHidden = true
    }
    fun tvTakeUpgrade() {
        val u = tvUp ?: return
        tvUp = null; tvZone = "bar"
        PlayTiming.late("TV: upgrade taken (${VisualTags.quality(u)}${if (tvUpFallback) ", backup" else ""})")
        // TV 0.9.14: made ready in the background while this keeps playing, then swapped in (no loading screen).
        upgradedFrom = now?.url?.let { itemFor(it) }; upgradedUrl = u.stream.url
        fadeTo(u, "${tvQualityOf(u)} · same moment", why = "TV upgrade", upgrade = true)
    }
    // A pill that just appeared is selected at once (one OK uses it), unless the player options or a panel are open.
    val tvPillsKey = (if (tvSkipOn) "s" else "") + (if (tvUp != null && !tvUpHidden) "u" else "") + (if (tvNextOn) "n" else "")
    var tvPillsSeen by remember { mutableStateOf("") }
    LaunchedEffect(tvPillsKey) {
        if (!BuildConfig.IS_TV) return@LaunchedEffect
        // A pill that went away may come back later (the next intro, the next episode): forget it was sent away.
        if (!tvSkipOn) tvPillGone = tvPillGone - "skip"
        if (!tvNextOn) tvPillGone = tvPillGone - "next"
        if (tvUp == null) tvPillGone = tvPillGone - "upg"
        if (tvPillsKey.isEmpty()) tvPillMode = false
        val fresh = tvPillsKey.filter { it !in tvPillsSeen }
        tvPillsSeen = tvPillsKey
        if (fresh.isEmpty() || controls || panel != null || watchNext || tvQ || showEpisodes) return@LaunchedEffect
        val k = when (fresh.last()) { 's' -> "skip"; 'u' -> "upg"; else -> "next" }
        val pills = tvPills()
        val i = pills.indexOf(k)
        if (i >= 0) { tvPillMode = true; tvPillIdx = i }
    }
    /** TV bottom row: Watch Next · Next · Episodes (series) · More. */
    // Movies: only Watch Next and ❯ More (Next title lives inside More). Series: Watch Next · Next episode · Episodes · More.
    fun tvBotKeys(): List<String> = buildList { add("wn"); if (type == "series") add("next"); if (type == "series" && episodes.isNotEmpty()) add("eps"); add("size"); add("more") }
    /** TV Next: the next episode, or (movies) the first title like this one. */
    fun tvNext() {
        if (type == "series") { if (nextEp != null) playNext() else Snack.show("This is the last episode for now"); return }
        scope.launch {
            val imdb = p.key.substringBefore(":")
            val r = runCatching { vm.tmdbInfo(imdb, type)?.let { vm.likedCandidates(imdb, it).firstOrNull() } }.getOrNull()
            val id = r?.let { runCatching { vm.tmdbToImdb(it) }.getOrNull() }
            val m = if (r != null && !id.isNullOrBlank()) Meta(id = id, type = if (r.kind == "tv") "series" else "movie", name = r.title, poster = r.poster)
                else vm.shelves.value.flatMap { it.items }.firstOrNull { it.id != imdb && it.type == "movie" }
            if (m == null) { Snack.show("Nothing to play next yet"); return@launch }
            Snack.show("Next: ${m.name}")
            tvPlayTitle?.invoke(m)
        }
    }
    /**
     * TV remote, as Rick designed it. Watching: ◀ ▶ = −30/+30 s (no controls), ▲ = timeline, ▼ = Watch Next, OK = pause.
     * Timeline: ◀ ▶ = 10 s (with a preview), ▲ = Quality / Audio & Subtitles, ▼ = Watch Next / ❯ More.
     * Under the buttons: ▼ = everything away. Null = not handled here (media keys, panels move their own focus).
     */
    fun tvKey(e: KeyEvent): Boolean? {
        // TV 0.9.8: a panel is open (Audio & Subtitles…) but the remote's focus stayed outside it (its first item wasn't
        // there yet): any arrow / OK puts focus inside the panel instead of doing nothing.
        if (panel != null && !panelHasFocus && e.key in setOf(Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight, Key.DirectionCenter, Key.Enter)) {
            val ok = runCatching { panelFocus.requestFocus(); true }.getOrDefault(false)
            if (!ok) runCatching { tvFocusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Down) || tvFocusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Right) }
            ActLog.add("PLAY", "TV: focus brought into the open panel")
            return true
        }
        // TV 0.9.4: on the loading screen the remote reaches its two buttons — ▲ ▶ = Back (top right), ◀ ▼ = Sources.
        if (!firstFrame && !switching && failure == null && panel == null) {
            when (e.key) {
                Key.DirectionUp, Key.DirectionRight -> { loadBackFr.tryFocus(); return true }
                Key.DirectionLeft, Key.DirectionDown -> { loadSrcFr.tryFocus(); return true }
                else -> {}
            }
        }
        if (!firstFrame || locked || failure != null) return null
        if (panel != null || qualityMenu || tvQ || showEpisodes || (more && controls)) return false
        val k = e.key
        if (watchNext) { if (k == Key.DirectionUp) { tvClearAll(); return true }; return false }
        val ok = k == Key.DirectionCenter || k == Key.Enter || k == Key.NumPadEnter
        if (k != Key.DirectionLeft && k != Key.DirectionRight && k != Key.DirectionUp && k != Key.DirectionDown && !ok) return null
        if (showInfo) showInfo = false
        poke++
        // TV 0.8.3 — Skip Intro / Skip Recap / Upgrade quality / Next episode are selected as soon as they show:
        // OK uses it, ▶ or ▼ sends it away (it slides out that way), ▲ = the pill above (or the player options), ◀ = the
        // player options.
        if (tvPillMode) {
            val pills = tvPills()
            if (pills.isEmpty()) { tvPillMode = false } else {
                tvPillIdx = tvPillIdx.coerceIn(0, pills.lastIndex)
                val cur = pills[tvPillIdx]
                when {
                    ok -> { swallowOkUp = true; tvPillMode = false; when (cur) { "skip" -> tvSkipAction?.invoke(); "upg" -> tvTakeUpgrade(); "next" -> playNext() } }
                    // TV 0.8.5: with the player options open, ▼ goes back to the seek bar (the pill stays).
                    k == Key.DirectionDown && controls -> { tvPillMode = false; tvZone = "bar" }
                    k == Key.DirectionRight || k == Key.DirectionDown -> {
                        tvSendAway(cur, if (k == Key.DirectionDown) "down" else "right")
                        val rest = pills - cur
                        if (rest.isEmpty()) tvPillMode = false else tvPillIdx = 0
                    }
                    k == Key.DirectionUp -> if (tvPillIdx > 0) tvPillIdx-- else { tvPillMode = false; controls = true; tvZone = if (controls) "top" else "bar" }
                    else -> { tvPillMode = false; controls = true; tvZone = "bar" }
                }
                return true
            }
        }
        // TV 0.8.3: with nothing on screen, any arrow shows the player options first (▼ again = Watch Next, ▲ = Quality
        // and the other options, BACK hides them); OK pauses / plays.
        // TV 0.8.5: ◀ ▶ with the options hidden → only the seek bar and its preview picture (10 s a press, faster while
        // held), one jump after you let go; OK jumps at once. ▲ ▼ show the options.
        if (!controls) {
            when {
                tvSeekOnly && ok -> { swallowOkUp = true; commitSeek() }
                ok -> { swallowOkUp = true; val was = isPlayingNow(); togglePlay(); if (was) { controls = true; tvZone = "bar" } }
                k == Key.DirectionLeft || k == Key.DirectionRight -> { tvSeekOnly = true; nudgeSeek(k == Key.DirectionRight, e.nativeKeyEvent.repeatCount) }
                else -> { if (tvSeekOnly) { pendingSeek = null; tvSeekOnly = false }; controls = true; tvZone = "bar" }
            }
            return true
        }
        when (tvZone) {
            "bar" -> when {
                k == Key.DirectionLeft || k == Key.DirectionRight -> nudgeSeek(k == Key.DirectionRight, e.nativeKeyEvent.repeatCount)
                // TV 0.8.5: a pill on screen (Upgrade quality, Skip…) is reached first with ▲, then the top row.
                k == Key.DirectionUp && tvPills().isNotEmpty() -> { tvPillMode = true; tvPillIdx = tvPills().lastIndex }
                k == Key.DirectionUp -> tvZone = "top"
                k == Key.DirectionDown -> { tvZone = "bot"; tvBot = 0 }
                ok -> { swallowOkUp = true; if (pendingSeek != null) commitSeek() else togglePlay() }
            }
            "top" -> when {
                k == Key.DirectionLeft -> tvTop = 0
                k == Key.DirectionRight -> tvTop = 1
                // TV 0.9.4: ▲ from Quality / Audio & Subtitles hides the options and the video plays on.
                k == Key.DirectionUp -> { controls = false; tvZone = "bar"; if (!isPlayingNow()) togglePlay() }
                k == Key.DirectionDown -> tvZone = "bar"
                ok -> { swallowOkUp = true; panelFromMore = false; if (tvTop == 0) tvQ = true else panel = "avsubs" }
            }
            else -> when {
                k == Key.DirectionLeft -> tvBot = (tvBot - 1).coerceAtLeast(0)
                k == Key.DirectionRight -> tvBot = (tvBot + 1).coerceAtMost(tvBotKeys().lastIndex)
                k == Key.DirectionUp -> tvZone = "bar"
                k == Key.DirectionDown -> tvClearAll()
                ok -> { swallowOkUp = true; when (tvBotKeys().getOrNull(tvBot)) {
                    "wn" -> { watchNext = true; controls = false }
                    "next" -> tvNext()
                    "eps" -> { showEpisodes = true; controls = false }
                    "size" -> { setAspect((aspectIdx + 1) % AspectModes.size); poke++ }
                    else -> more = true
                } }
            }
        }
        return true
    }
    /** Remote / keyboard keys. Arrows and OK act on the video only while nothing else (a button, a panel) has focus. */
    fun onKey(e: KeyEvent): Boolean {
        val k = e.key
        if (k == Key.Back) {
            if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) handleBack()
            return true
        }
        if (BuildConfig.IS_TV && e.type == KeyEventType.KeyUp && swallowOkUp &&
            (k == Key.DirectionCenter || k == Key.Enter || k == Key.NumPadEnter)) { swallowOkUp = false; return true }
        if (e.type != KeyEventType.KeyDown) return false
        if (BuildConfig.IS_TV) tvKey(e)?.let { return it }
        val repeat = e.nativeKeyEvent.repeatCount
        val free = rootFocused && panel == null && !showEpisodes && !qualityMenu && !watchNext
        if (free && showInfo) showInfo = false
        if (firstFrame) poke++
        return when (k) {
            Key.MediaPlayPause, Key.MediaPlay, Key.MediaPause -> {
                if (!firstFrame) return false
                if (pendingSeek != null) commitSeek()
                else {
                    val playingNow = isPlayingNow()
                    if (k == Key.MediaPlayPause || (k == Key.MediaPlay && !playingNow) || (k == Key.MediaPause && playingNow)) togglePlay()
                }
                if (!locked && panel == null && !showEpisodes) controls = true
                true
            }
            Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.Spacebar -> {
                // On the seek bar: OK jumps to the chosen point (or plays / pauses).
                if (seekFocused && controls && firstFrame) {
                    if (pendingSeek != null) commitSeek() else { togglePlay(); pausedByUp = false }
                    return true
                }
                if (!free || !firstFrame) return false
                if (locked) controls = true
                else if (pendingSeek != null) commitSeek()
                else { togglePlay(); controls = true }
                true
            }
            Key.DirectionLeft, Key.DirectionRight, Key.MediaRewind, Key.MediaFastForward -> {
                val media = k == Key.MediaRewind || k == Key.MediaFastForward
                val fwd = k == Key.DirectionRight || k == Key.MediaFastForward
                when {
                    // Panels (Audio & Subtitles columns, Sources tabs): the remote moves between them.
                    panel != null || watchNext -> false
                    !firstFrame -> false
                    media && (showEpisodes || qualityMenu) -> false
                    locked -> { controls = true; true }
                    // On the seek bar: move a target 10 s at a time, with a preview frame.
                    seekFocused && controls -> { nudgeSeek(fwd, repeat); true }
                    // Phones: only a real remote / keyboard / game pad may jump (a stray key from earbuds, an accessibility
                    // service or the system made the 30 s bubble pop up on its own every few seconds).
                    !BuildConfig.IS_TV && !realKeys(e) -> true
                    // Controls hidden: 30 s jumps with a bubble.
                    free && !controls -> { bubbleSeek(fwd); true }
                    media -> { if (controls) nudgeSeek(fwd, repeat) else bubbleSeek(fwd); true }
                    // Controls shown, focus on a button: move between buttons.
                    !free -> false
                    else -> { nudgeSeek(fwd, repeat); true }
                }
            }
            Key.DirectionUp -> {
                if (!firstFrame) return false
                when {
                    free -> {
                        // ▲ : controls on, video paused, focus on the buttons.
                        controls = true
                        if (!locked) {
                            if (isPlayingNow()) { pauseNow(); pausedByUp = true }
                            focusRowTick++
                        }
                        true
                    }
                    // ▲ from the top bar: hide everything.
                    topHasFocus && controls && panel == null && !qualityMenu -> { hideControls(); true }
                    else -> false // buttons → seek bar → top bar
                }
            }
            Key.DirectionDown -> {
                if (!firstFrame) return false
                when {
                    free -> { controls = true; if (!locked) focusRowTick++; true }
                    // ▼ from the buttons: hide and play on.
                    rowHasFocus && controls && panel == null -> { hideControls(); true }
                    else -> false
                }
            }
            Key.Menu -> {
                if (!firstFrame || locked) return false
                panel = "avsubs"
                true
            }
            else -> false
        }
    }
    LaunchedEffect(playing) { if (playing) pausedByUp = false }
    LaunchedEffect(bubbleTick) { if (bubbleTick > 0) { delay(1000); bubble = null } }
    LaunchedEffect(seekKeyTick) {
        if (pendingSeek == null) return@LaunchedEffect
        // TV 0.8.5: one jump 0.6 s after the last press (the player reloaded on every press before).
        delay(if (BuildConfig.IS_TV) 600 else 1600)
        commitSeek()
    }
    // The seek-only bar fades a moment after the jump.
    LaunchedEffect(tvSeekOnly, pendingSeek) { if (tvSeekOnly && pendingSeek == null) { delay(1_200); tvSeekOnly = false } }
    LaunchedEffect(Unit) { delay(80); runCatching { rootFocus.requestFocus() } }
    // ▲ : into the control row (once it is on screen).
    LaunchedEffect(focusRowTick) {
        if (focusRowTick == 0) return@LaunchedEffect
        for (i in 0 until 12) { delay(50); runCatching { rowFocus.requestFocus() }; if (!rootFocused) break }
    }
    // TV 0.9.4: the picture is up — focus leaves the loading screen's Back / Sources for the video.
    LaunchedEffect(firstFrame, switching) { if (BuildConfig.IS_TV && (firstFrame || switching) && !rootFocused && panel == null && !controls) { delay(60); runCatching { rootFocus.requestFocus() } } }
    // Controls gone (or a pop-up closed): the keys go back to the video.
    LaunchedEffect(controls, panel, showEpisodes, qualityMenu, watchNext) {
        if (!controls && panel == null && !showEpisodes && !qualityMenu && !tvQ && !watchNext && !rootFocused) { delay(30); runCatching { rootFocus.requestFocus() } }
    }
    LaunchedEffect(qualityMenu, panel, tvNeedOthers) {
        if (!BuildConfig.IS_TV || !tvNeedOthers || !(qualityMenu || panel == "sources" || panel == "avsubs" || panel == "audio")) return@LaunchedEffect
        tvNeedOthers = false
        val playing = now?.url
        val l = withContext(Dispatchers.IO) { runCatching { if (p.quick) vm.quickStreams(type, p.key) else vm.allStreams(type, p.key) }.getOrDefault(emptyList()) }
        if (l.isEmpty()) return@LaunchedEffect
        if (p.quick) quickList = l
        known = (known + l).distinctBy { it.stream.url }
        candidates = l.filter { it.stream.url != playing && (!p.quick || vm.isQuick(it)) }.sortedBy { vm.langRank(it) }
    }
    // A side panel opened: focus its first item (TV: the controls step aside).
    LaunchedEffect(panel) {
        // TV 0.9.11: reset only when the panel closes. Resetting on open, after focus had already moved inside, left the
        // flag wrong, and then every key press was spent "bringing focus into the panel" (Audio & Subtitles felt stuck).
        if (panel == null) { panelHasFocus = false; return@LaunchedEffect }
        if (BuildConfig.IS_TV) { controls = false; more = false }
        for (i in 0 until 80) { delay(100); if (panelHasFocus) break; runCatching { panelFocus.requestFocus() } }
    }
    LaunchedEffect(qualityMenu) {
        if (!qualityMenu) return@LaunchedEffect
        menuHasFocus = false
        for (i in 0 until 10) { delay(80); if (menuHasFocus) break; runCatching { qualityFocus.requestFocus() } }
    }
    LaunchedEffect(failure) {
        if (failure == null) return@LaunchedEffect
        for (i in 0 until 10) { delay(120); runCatching { failFocus.requestFocus() }; if (!rootFocused && rootHasFocus) break }
    }

    // 60% into an episode: find the next one's link now (picked exactly like its own search would),
    // hand it over to the next episode and warm up its server, so it starts at once.
    var nextPrefetched by remember { mutableStateOf(false) }
    // TV 0.9.12: from 20 s in (once the picture is up), but only when at most 18 min are left, so the link is still
    // fresh (links are kept 20 min) when the episode ends.
    val aheadNow = if (BuildConfig.IS_TV) firstFrame && dur > 60_000 && pos >= 20_000 && dur - pos <= 18 * 60_000L
        else dur > 60_000 && pos >= dur * 0.6
    LaunchedEffect(aheadNow) {
        val ep = nextEp
        if (nextPrefetched || ep == null || !aheadNow) return@LaunchedEffect
        nextPrefetched = true
        val cur = now
        scope.launch {
            val picked: StreamItem? = if (p.quick) {
                val list = runCatching { vm.quickStreams(type, ep.id) }.getOrDefault(emptyList())
                vm.pickQuick(list, quality) ?: vm.pickQuick(list, "auto")
            } else {
                val prefer = cur?.source
                // TV 0.9.12: no waiting for every source (4K HDHUB alone takes ~20 s): the first answers that hold this
                // episode's source (or everything, at most 12 s); the full list only if nothing came.
                // TV 0.9.14: only the source that is playing is asked (MovieBox → MovieBox), nothing else scraped while
                // you watch — asking six sources mid-episode dropped frames on the stick. Nothing from it: the next
                // episode simply searches the usual way when it starts.
                val pool = if (BuildConfig.IS_TV) {
                    val ad = cur?.addon
                    if (ad.isNullOrBlank()) emptyList() else {
                        val only = if (ad.contains("moviebox", true)) setOf(ad, MB_ANY, "MovieBox") else setOf(ad)
                        var last: List<StreamItem> = emptyList()
                        withTimeoutOrNull(15_000) { vm.streamsFlow(type, ep.id, only = only).first { (l, done) -> last = vm.filtered(l).list; done || last.isNotEmpty() } }
                        last
                    }
                } else runCatching { vm.allStreams(type, ep.id) }.getOrDefault(emptyList())
                val mode = opt("autoPlayMode").let { if (it == "manual") "first" else it }
                val patterns = regexList(opt("autoRegex"))
                val s0 = when {
                    pool.isEmpty() -> null
                    else -> prefer?.let { pr -> pool.firstOrNull { it.stream.name == pr && it.addonName == (cur?.addon ?: it.addonName) } ?: pool.firstOrNull { it.stream.name == pr } }
                        ?: (if (mode == "regex" && patterns.isNotEmpty()) matchChain(pool, patterns.take(1))?.first ?: vm.autoPick(pool, "regex", opt("autoRegex")) else null)
                        ?: cur?.addon?.let { a -> pool.firstOrNull { it.addonName == a } }
                        ?: vm.autoPick(pool, "first", "", prefer)
                }
                // Prefer your audio language among versions of the same file from the same addon (as the search does).
                s0?.let { a -> pool.filter { it.addonName == a.addonName && it.resolution() == a.resolution() }.minByOrNull { vm.langRank(it) }
                    ?.takeIf { vm.langRank(it) < vm.langRank(a) } ?: a }
            }
            val pk = picked ?: return@launch
            val url = pk.stream.url ?: return@launch
            if (!isActive) return@launch
            val source = pk.stream.name ?: pk.addonName
            vm.rememberLink(ep.id, url, source, pk.addonName)
            NextUp.set(ep.id, url, source, pk.addonName, pk.stream.subtitles.orEmpty())
            launch(kotlinx.coroutines.Dispatchers.IO) { warmUpLink(url) }
            // TV 0.9.11: no second player on 1 GB sticks, so the next episode's start and its index are saved to storage
            // instead (no memory), and its subtitles fetched — it opens in about a second.
            if (BuildConfig.IS_TV) {
                launch { runCatching { vm.subtitles(type, ep.id) }.getOrNull()?.let { l -> NextUp.extra = ep.id to l } }
                if (!isPlaylistLink(pk, url)) launch(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching {
                        StreamCache.register(pk); StreamHeaders.remember(pk)
                        val pr = StreamCache.probe(url)
                        if (!pr.ok || pr.size <= 0) return@runCatching
                        // TV 0.9.14: saved in small pieces, one connection, and only while playback is calm (no buffering,
                        // no dropped frames for 20 s) — it waits otherwise.
                        suspend fun calm() { var w = 0; while (w < 120 && (buffering || SystemClock.elapsedRealtime() - tvDropAt < 20_000)) { delay(1_000); w++ } }
                        suspend fun slowSave(from: Long, len: Long) {
                            var at = 0L; val piece = 512L * 1024
                            while (at < len && isActive) { calm(); StreamCache.saveParts(ctx, url, from + at, minOf(piece, len - at), 1, null) { }; at += piece; delay(300) }
                        }
                        withTimeoutOrNull(4 * 60_000L) {
                            slowSave(0, minOf(3L * 1024 * 1024, pr.size))
                            if (pr.size > 40L * 1024 * 1024) {
                                val t = minOf(8L * 1024 * 1024, pr.size / 60)
                                slowSave(pr.size - t, t)
                            }
                        }
                        ActLog.add("PLAY", "TV: next episode S${ep.season}E${ep.episode} ready ahead (start + index saved)")
                    }
                }
            }
        }
    }
    // Elite, 75% in: the next episode's first minute is loaded in the background, so it starts instantly.
    var nextPreloaded by remember { mutableStateOf(false) }
    LaunchedEffect(dur > 60_000 && pos >= dur * 0.75) {
        val ep = nextEp ?: return@LaunchedEffect
        if (BuildConfig.IS_TV) return@LaunchedEffect // too heavy for 1 GB TV sticks
        if (nextPreloaded || dur <= 60_000 || pos < dur * 0.75 || usingVlc || engine != "exo" || !vm.eliteOn()) return@LaunchedEffect
        // The link from the 60% look-up (wait for it a little if it's still coming).
        var tries = 0
        while (!NextUp.fresh(ep.id) && tries < 20) { delay(1500); tries++ }
        if (!NextUp.fresh(ep.id) || Preloader.has(ep.id)) return@LaunchedEffect
        val url = NextUp.url ?: return@LaunchedEffect
        nextPreloaded = true
        val subs = NextUp.subs
        val fname = itemFor(url)?.stream?.behaviorHints?.filename
        val mime = if (StreamType.needsProbe(url, fname)) withContext(Dispatchers.IO) { StreamType.probe(url) }.takeIf { it.isNotEmpty() } else StreamType.mimeFor(url, fname)
        val next = buildPlayer(ctx, vm, isOn(opt("fastStart")), hidden = true)
        next.setMediaItem(MediaItem.Builder().setUri(url).apply { if (mime != null) setMimeType(mime) }.setSubtitleConfigurations(subtitleConfigs(subs)).build(), 0L)
        next.playWhenReady = false
        next.prepare()
        Preloader.set(Preloaded(ep.id, url, subs, NextUp.source, NextUp.addon, emptyList(), next))
    }
    // Last 5 minutes of an episode (quick play): the next episode's HD file is found — CNCVerse (Vegamovies) first, then
    // HdHub — and its start + index saved, so the next episode opens straight in HD. Elite on → only on Wi-Fi.
    var nextHdDone by remember { mutableStateOf(false) }
    LaunchedEffect(dur > 10 * 60_000L && pos >= dur - 5 * 60_000L) {
        val ep = nextEp ?: return@LaunchedEffect
        if (nextHdDone || dur <= 10 * 60_000L || pos < dur - 5 * 60_000L || BuildConfig.IS_TV || usingVlc || !p.quick ||
            !isOn(opt("qsUpgrade")) || !vm.upgradeAllowed()) return@LaunchedEffect
        nextHdDone = true
        scope.launch {
            val lang = now?.url?.let { itemFor(it) }?.let { vm.langRank(it) } ?: 0
            fun usable(l: List<StreamItem>) = vm.rankedCandidates(vm.filtered(l).list, "fhd", quickOnly = false)
                .filter { !it.isMovieBox() && !it.isPlaylist() && !it.slowMp4() && Ranker.tier(it.effectiveRes()) >= 3 &&
                    (vm.langRank(it) <= lang || "multi" in it.languages()) && !Ranker.isDead(it) && !Ranker.keepsFailing(it) && !it.unplayableHere() && !AutoPlayRules.blocked(it.stream.url) }
                .sortedWith(compareBy<StreamItem>({ if (it.isVegamovies()) 0 else 1 }, { AutoPlayRules.hostRank(it.stream.url) }, { PicturePref.rank(vm, it) }))
            PlayTiming.late("Next episode: looking for its HD file")
            var list = usable(askCncverse(vm, type, ep.id) { l -> l.any { it.isVegamovies() } })
            if (list.none { it.isVegamovies() }) {
                val hd = vm.addons.value.filter { it.label().contains("hdhub", true) || it.manifest.name.contains("hdhub", true) }.map { it.label() }.toSet()
                if (hd.isNotEmpty()) list = list + usable(withTimeoutOrNull(20_000) { vm.streamsFlow(type, ep.id, only = hd).first { it.second } }?.first.orEmpty())
            }
            for (c in list.distinctBy { it.stream.url }.take(4)) {
                if (!isActive) return@launch
                if (!saveHdStart(ctx, c)) continue
                val u = c.stream.url ?: continue
                StreamCache.register(c); StreamHeaders.remember(c)
                if (Preloader.has(ep.id)) Preloader.release(ep.id)
                NextUp.set(ep.id, u, c.stream.name ?: c.addonName, c.addonName, c.stream.subtitles.orEmpty())
                PlayTiming.late("Next episode: HD file ready (${Prepare.qualityName(c.effectiveRes())} · ${Ranker.labelOf(Ranker.groupKey(c))})")
                return@launch
            }
            PlayTiming.late("Next episode: no HD file — it starts from the quick server")
        }
    }
    // 98 % by default (the old default 95 counts as 98): the skip / next-episode pill shows at the credits anyway.
    val threshold = (opt("nextThreshold").toIntOrNull()?.let { if (it == 95) 98 else it } ?: 98).coerceIn(50, 100) / 100f
    LaunchedEffect(pos, dur) {
        // Auto play next is switched off for good (0.9.59): see "episode ended" above.
        if (false && !autoNextDone && nextEp != null && dur > 60_000 && pos >= dur * threshold) { autoNextDone = true; playNext() }
    }

    // Back on the playlist from the 4K file with a quality picked: it is applied as soon as the qualities are known.
    LaunchedEffect(tracks) {
        val h = wantVariant ?: return@LaunchedEffect
        val g = tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_VIDEO && it.length > 1 } ?: return@LaunchedEffect
        val idx = (0 until g.length).filter { g.getTrackFormat(it).height == h }
        if (idx.isNotEmpty()) player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO)
            .setOverrideForType(androidx.media3.common.TrackSelectionOverride(g.mediaTrackGroup, idx)).build()
        wantVariant = null
    }
    // Your place is saved while you watch (every 30 s), the moment you pause, and right after a jump — not only when you
    // leave — so Continue Watching and your other devices always have where you really are.
    fun saveNow() { val d = curDur(); now?.let { n -> if (firstFrame && d > 0) onProgress(reportPos(), d, n.url, n.subs) } }
    LaunchedEffect(firstFrame) { if (!firstFrame) return@LaunchedEffect; while (true) { delay(if (BuildConfig.IS_TV) 15_000 else 30_000); if (playing) saveNow() } }
    // smallSync: in between, a small line every 5 s, so the other devices follow along live.
    LaunchedEffect(firstFrame) {
        if (!Feature.smallSync || !firstFrame || p.key.isEmpty()) return@LaunchedEffect
        Cloud.titleOpened(vm.current.value?.id)
        while (true) {
            delay(5_000)
            val d = curDur(); val n = now
            if (playing && n != null && d > 0 && n.url.isNotEmpty()) vm.tellPlace(Progress(p.key, p.title, p.image, n.url, emptyList(), reportPos(), d, 0L,
                source = PlayingSrc.source.takeIf { PlayingSrc.url == n.url }, addon = PlayingSrc.addon.takeIf { PlayingSrc.url == n.url }))
        }
    }
    // TV 0.8.5: the account's other devices see "Now playing" on this title while it plays here (refreshed each minute).
    if (BuildConfig.IS_TV) {
        LaunchedEffect(playing, firstFrame) {
            val pid = vm.current.value?.id
            if (!(playing && firstFrame)) { Cloud.nowPlaying(pid, null); return@LaunchedEffect }
            while (true) { Cloud.nowPlaying(pid, p.key); delay(60_000) }
        }
        DisposableEffect(Unit) { onDispose { Cloud.nowPlaying(vm.current.value?.id, null) } }
    }
    if (!BuildConfig.IS_TV) XcNowFilm(playing && firstFrame, p.key, p.title)
    LaunchedEffect(playing) { if (!playing && firstFrame) { delay(800); saveNow() } }
    LaunchedEffect(saveSoon) { if (saveSoon > 0) { delay(1_500); saveNow() } }
    LaunchedEffect(creditsReached) { if (creditsReached) saveNow() }
    KeepScreenOn()
    DisposableEffect(Unit) {
        val activity = ctx as Activity
        val ctrl = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        ctrl.hide(WindowInsetsCompat.Type.systemBars())
        ctrl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        onDispose {
            val d = curDur()
            now?.let { n -> if (firstFrame) onProgress(reportPos(), if (d > 0) d else 0L, n.url, n.subs) }
            if (firstFrame) Cloud.titleClosed(vm.current.value?.id)
            // TV 0.9.11: only this player's own record (the next episode's player has already started its own).
            if (PlayTiming.active() && PlayTiming.session == timingId) PlayTiming.finish("left the player before the first picture")
            // 0.9.83 (phone): coming back lagged. The sound stops now, the loading is called off on the player's own thread, and the
            // player is taken apart a moment later, when the page stands.
            if (BuildConfig.IS_TV) player.release() else {
                runCatching { player.volume = 0f; player.playWhenReady = false; player.clearVideoSurface(); player.stop() }
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                    val t0 = SystemClock.elapsedRealtime(); runCatching { player.release() }
                    val ms = SystemClock.elapsedRealtime() - t0; if (ms > 60) ActLog.add("PLAY", "player taken apart in $ms ms")
                }, 900)
            }
            vlc?.release()
            // Next episode prepared but not played (left the player): free it. (Taken already when it plays next.)
            nextEpState.value?.let { Preloader.release(it.id) }
            activity.window.attributes = activity.window.attributes.apply { screenBrightness = -1f }
            // Give the phone its own volume back (only when we set a starting volume).
            if (volBefore >= 0) runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, volBefore, 0) }
            // 0.9.48: the next episode's player is already open: it keeps the screen sideways and full.
            if (!BuildConfig.IS_TV && PlayingSrc.open > 1) return@onDispose
            ctrl.show(WindowInsetsCompat.Type.systemBars())
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    BackHandler { handleBack() }

    val subSize = opt("subSize").toFloatOrNull() ?: 20f
    // Netflix style (default): clean medium-weight white text, a soft shadow, no box — for every subtitle, inside the
    // video or online.
    val netflixSubs = isOn(opt("subNetflix"))
    val subStyle = if (netflixSubs) CaptionStyleCompat(
        Color.White.toArgb(), Color.Transparent.toArgb(), Color.Transparent.toArgb(),
        CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW, Color(0xE6000000).toArgb(),
        Typeface.create("sans-serif-medium", if (isOn(opt("subBold"))) Typeface.BOLD else Typeface.NORMAL),
    ) else CaptionStyleCompat(
        (parseColor(opt("subColor")) ?: Color.White).toArgb(),
        (parseColor(opt("subBg")) ?: Color.Transparent).toArgb(),
        Color.Transparent.toArgb(),
        if (isOn(opt("subOutline"))) CaptionStyleCompat.EDGE_TYPE_OUTLINE else CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW,
        (parseColor(opt("subOutlineColor")) ?: Color.Black).toArgb(),
        if (isOn(opt("subBold"))) Typeface.DEFAULT_BOLD else Typeface.DEFAULT,
    )

    // Loading screen fades out, then the video fades in from black.
    val loadingAlpha by animateFloatAsState(if ((firstFrame || switching || sawPicture) && failure == null) 0f else 1f, tween(420), label = "loading")
    // TV 0.8.8: while switching links the screen keeps the last picture (no fade to black), and the new one takes over.
    val videoAlpha by animateFloatAsState(if (firstFrame || (BuildConfig.IS_TV && switching)) 1f else 0f, tween(650, delayMillis = 180), label = "video")

    // Batch 2 B1: in the Liquid glass theme a Watch together room sits beside the video (split screen): the video on the
    // left and the room panel on the right, or the video on top and the panel below in portrait. Other themes keep the
    // overlays over the video. The split button on the player turns it on or off (remembered).
    val wtCode by Together.code.collectAsState()
    remember { WtSplit.init(ctx); 0 }
    val wtSplitOn by WtSplit.on.collectAsState()
    val wtSplitOk = Feature.wtSplit && Liquid.on(texts) && wtCode != null && !inPip && !BuildConfig.IS_TV
    val wtSplit = wtSplitOk && wtSplitOn
    val surf = Surf.on(texts) && !BuildConfig.IS_TV
    WtSplitOrientation(wtSplit)
    val wtRemote by Together.remote.collectAsState()
    val wtQueue = remember(wtRemote?.title, wtRemote?.image, wtRemote?.host, nextEp, meta?.name, p.key) {
        val amHost = wtRemote?.host.isNullOrBlank() || wtRemote?.host == Together.me
        buildList {
            add(WtQueueEntry(wtRemote?.title?.takeIf { it.isNotBlank() } ?: meta?.name ?: "This video", meta?.name?.takeIf { it != wtRemote?.title }.orEmpty(),
                wtRemote?.image ?: meta?.background ?: meta?.poster, now = true))
            nextEp?.let { ep ->
                val se = if (ep.season != null && ep.episode != null) "S${ep.season} E${ep.episode}" else ""
                add(WtQueueEntry(ep.title ?: ep.name ?: se.ifBlank { "Next episode" }, listOf(se, if (amHost) "" else "The host plays it").filter { it.isNotBlank() }.joinToString(" · "),
                    ep.thumbnail ?: meta?.background, now = false, onPlay = if (amHost) ({ playEpisode(ep) }) else null))
            }
        }
    }

    ProvideTextStyle(TextStyle(fontFamily = InterFont, color = Color.White)) {
      WtSplitHost(wtSplit, share = if (surf) 0.55f else 0.65f, panel = { land -> if (surf) SurfRoomPanel(land, wtQueue) { WtSplit.set(false) } else WtSplitPanel(land, wtQueue) { WtSplit.set(false) } }) { wtPlayerMod ->
        BoxWithConstraints(
            wtPlayerMod.background(Color.Black)
                .onPreviewKeyEvent { onKey(it) }
                .focusRequester(rootFocus)
                .onFocusChanged {
                    rootFocused = it.isFocused
                    val lost = rootHasFocus && !it.hasFocus
                    rootHasFocus = it.hasFocus
                    // The focused button went away (controls hid, a list changed): take the keys back.
                    if (lost) scope.launch { delay(60); if (!rootHasFocus) runCatching { rootFocus.requestFocus() } }
                }
                .focusable(),
        ) {
            // Measured from the reference player: wide side margins, scaled to this screen.
            val side = (maxWidth * 0.11f).coerceIn(28.dp, 110.dp)
            // The screen's size, for pop-ups placed inside inner layouts (where the outer scope isn't reachable).
            val screenWPx = constraints.maxWidth; val screenHPx = constraints.maxHeight
            val screenW = maxWidth; val screenH = maxHeight
            val topEnd = (maxWidth * 0.12f).coerceIn(28.dp, 120.dp)
            val topY = (maxHeight * 0.12f).coerceIn(16.dp, 64.dp)
            val bottomY = (maxHeight * 0.06f).coerceIn(12.dp, 36.dp)

            Box(Modifier.fillMaxSize()) {
                if (usingVlc) {
                    val v = vlc
                    if (v != null && !Feature.noVlc) AndroidView(  // 0.9.6: never a VLC view in the slim build
                        factory = { c -> org.videolan.libvlc.util.VLCVideoLayout(c).apply { keepScreenOn = true; videoView = this } },
                        update = { layout -> v.attach(layout); v.setAspect(aspectIdx) },
                        modifier = Modifier.fillMaxSize(),
                    )
                } else AndroidView(
                    factory = { c -> PlayerView(c).apply { useController = false; this.player = if (shadow === player) null else player; keepScreenOn = true; mainPv[0] = this; if (Feature.prepRescue && !BuildConfig.IS_TV) surfaceAt[0] = SystemClock.elapsedRealtime(); if (shadow == null) videoView = this } },
                    update = { v -> v.resizeMode = if (BuildConfig.IS_TV) AspectRatioFrameLayout.RESIZE_MODE_FIT else resize; v.subtitleView?.visibility = View.GONE },
                    // TV: most videos are 16:9 like the TV, so Crop / Stretch changed nothing. On TV they zoom past the
                    // black bars instead: Crop = 1.33× (fills a wide film), Stretch = taller only.
                    modifier = Modifier.fillMaxSize().then(if (BuildConfig.IS_TV) Modifier.graphicsLayer {
                        when (aspectIdx) { 1 -> { scaleX = 1.33f; scaleY = 1.33f }; 2 -> { scaleX = 1.15f; scaleY = 1.15f }; else -> { scaleX = 1f; scaleY = 1f } }
                    } else Modifier.graphicsLayer { scaleX = vScale; scaleY = vScale; if (freeZoom) { translationX = fzX; translationY = fzY } }),
                )
                if (vrOn && !usingVlc) key(player) {
                    // 0.9.73 (from Xstream): a real 3D copy (side by side / top-bottom) plays as 3D in VR; another 3D copy offers a 3D button.
                    val curItem = known.firstOrNull { it.stream.url == now?.url }
                    val stereo = stereoKind(listOfNotNull(curItem?.stream?.name, curItem?.stream?.title, curItem?.stream?.behaviorHints?.filename, now?.source).joinToString(" "))
                    val other3d = if (stereo != 0) null else known.firstOrNull { k -> stereoKind(listOfNotNull(k.stream.name, k.stream.title, k.stream.behaviorHints?.filename).joinToString(" ")) != 0 }
                    VrHeadsetView(vm, player, p.title, subText = { cues.joinToString("\n") { c -> c.text?.toString().orEmpty() }.trim() },
                        stereo = stereo, threeD = other3d?.let { o -> { switchTo(o, "VR: 3D copy") } },
                        onSeekTo = { seekAbs(it); poke++ }, onNext = if (nextEp != null) ({ playNext() }) else null) { ActLog.add("PLAY", "VR: left"); vrOn = false }
                }
                // Plugin mode's quiet swap: the second player's picture, above the main one (fades in, then stays).
                val sh = shadow
                if (sh != null && !usingVlc) key(sh) {
                    AndroidView(
                        factory = { c ->
                            val outer = android.widget.FrameLayout(c)
                            val arf = AspectRatioFrameLayout(c)
                            val tv = android.view.TextureView(c)
                            arf.addView(tv, android.widget.FrameLayout.LayoutParams(-1, -1))
                            outer.addView(arf, android.widget.FrameLayout.LayoutParams(-1, -1, android.view.Gravity.CENTER))
                            sh.setVideoTextureView(tv)
                            fun aspect(vs: androidx.media3.common.VideoSize) { if (vs.width > 0 && vs.height > 0) arf.setAspectRatio(vs.width * vs.pixelWidthHeightRatio / vs.height) }
                            aspect(sh.videoSize)
                            sh.addListener(object : Player.Listener { override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) { aspect(videoSize) } })
                            outer.tag = arf
                            outer
                        },
                        update = { v -> (v.tag as? AspectRatioFrameLayout)?.resizeMode = resize; if (sh === player) videoView = v },
                        modifier = Modifier.fillMaxSize().graphicsLayer { alpha = shadowAlpha; scaleX = vScale; scaleY = vScale; if (freeZoom) { translationX = fzX; translationY = fzY } },
                    )
                }
                // Subtitles live outside the video frame, so zoom / crop never moves or enlarges them.
                // Like Netflix: while the controls are on screen the subtitles glide up above the timeline and buttons,
                // and back down when they hide.
                val subLiftDp by animateFloatAsState(
                    if (controls && !locked && firstFrame && !inPip) (if (BuildConfig.IS_TV) 210f else 130f) else 0f,
                    tween(if (controls) 220 else 300), label = "subLift",
                )
                val screenHdp = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.coerceAtLeast(200)
                // Follow the speaker (beta): the line slides under the person talking (left / right), else stays centred.
                val spkX by animateFloatAsState(speakerAt, tween(380), label = "speaker")
                if (!usingVlc) AndroidView(
                    factory = { c -> SubtitleView(c).apply { setBottomPaddingFraction(0.07f) } },
                    update = { sv ->
                        sv.setBottomPaddingFraction((0.07f + subLiftDp / screenHdp).coerceAtMost(0.6f))
                        sv.setApplyEmbeddedStyles(false); sv.setApplyEmbeddedFontSizes(false)
                        sv.setStyle(subStyle); sv.setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, subSize); sv.setCues(liftCues(cues, subLiftDp / screenHdp))
                    },
                    modifier = Modifier.fillMaxSize().graphicsLayer { translationX = (spkX - 0.5f) * size.width * 0.55f },
                )
                // The video surface can't fade itself, so a black layer on top fades away instead.
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - videoAlpha }.background(Color.Black))
                // Switching link mid-playback: the last frame stays, softly blurred, until the new one is on screen.
                androidx.compose.animation.AnimatedVisibility((switching || (sawPicture && !firstFrame)) && failure == null, Modifier.fillMaxSize(), enter = fadeIn(tween(120)), exit = fadeOut(tween(450))) {
                    // The frame stays sharp (it looks paused, not loading); the loading capsule only shows if the new
                    // link takes longer than 2.5 s.
                    var slowSwitch by remember { mutableStateOf(false) }
                    LaunchedEffect(Unit) { delay(2_500); slowSwitch = true }
                    Box(Modifier.fillMaxSize().then(if (BuildConfig.IS_TV && frozen == null) Modifier else Modifier.background(Color.Black))) {
                        frozen?.let { bmp ->
                            androidx.compose.foundation.Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = if (aspectIdx == 1) ContentScale.Crop else ContentScale.Fit)
                        }
                        androidx.compose.animation.AnimatedVisibility(slowSwitch || (frozen == null && !BuildConfig.IS_TV), Modifier.fillMaxSize(), enter = fadeIn(tween(250)), exit = fadeOut(tween(150))) {
                            Box(Modifier.fillMaxSize()) {
                                Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color(0x33000000), Color(0x99000000)))))
                                SwitchCapsule(bufProgress, resumeAt, Modifier.align(Alignment.Center))
                            }
                        }
                    }
                }
            }

            // Gestures:
            //  tap = controls · double-tap left/right = ∓10 s · double-tap middle = play/pause
            //  swipe up/down left = brightness, right = volume · pinch = zoom to fill / original
            //  press & hold = 2x, keep holding and slide right/left = faster/slower (0.5x – 4x)
            Box(
                Modifier.fillMaxSize().pointerInput(locked, firstFrame) {
                    if (!firstFrame) return@pointerInput
                    if (locked) { detectTapGestures(onTap = { controls = !controls; poke++ }); return@pointerInput }
                    val slop = viewConfiguration.touchSlop
                    val longMs = viewConfiguration.longPressTimeoutMillis
                    val stepPx = 36.dp.toPx()
                    var lastTapAt = 0L
                    var lastTapX = 0f
                    // Gestures & controls: what swiping up/down does on the left, in the middle and on the right.
                    val zoneL = opt("gestLeft").ifBlank { "brightness" }
                    val zoneM = opt("gestMiddle").ifBlank { "watchnext" }
                    val zoneR = opt("gestRight").ifBlank { "volume" }
                    val midW = (opt("gestMidWidth").toFloatOrNull() ?: 0.5f).coerceIn(0.2f, 0.8f)
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val start = down.position
                        val downAt = SystemClock.uptimeMillis()
                        var mode = 0 // 0 = undecided, 1 = brightness/volume, 2 = hold speed, 3 = pinch, 4 = ignore, 5 = watch next, 6 = pan (free zoom)
                        val zoneRole = when {
                            start.x < size.width * (0.5f - midW / 2f) -> zoneL
                            start.x > size.width * (0.5f + midW / 2f) -> zoneR
                            else -> zoneM
                        }
                        // 0.9.70 (from Xstream): swipes that start in the top or bottom strip are ignored on phones (pulling
                        // down the status bar turned the volume down; swiping up to go home opened Watch next). Taps still work.
                        val edgeStart = !BuildConfig.IS_TV && (start.y < size.height * 0.13f || start.y > size.height * 0.87f)
                        // brightness or volume for this swipe
                        val left = zoneRole == "brightness"
                        var fzStart = 1f; var fzX0 = 0f; var fzY0 = 0f; var c0 = androidx.compose.ui.geometry.Offset.Zero
                        var lastRateAt = 0L
                        var level = 0f
                        var pinchStart = 0f
                        var pinchRatio = 1f
                        var baseSpeed = 1f
                        var lastStep = 0
                        var wnLastY = 0f; var wnLastT = 0L; var wnVel = 0f
                        while (true) {
                            val wait = if (mode == 0) (longMs - (SystemClock.uptimeMillis() - downAt)).coerceAtLeast(1L) else Long.MAX_VALUE
                            val ev = this.withTimeoutOrNull(wait) { awaitPointerEvent() }
                            if (ev == null) {
                                // Held still long enough: 2x while holding.
                                if (mode == 0) {
                                    mode = 2
                                    baseSpeed = rateNow()
                                    setRate(2f); holdSpeed = 2f
                                    controls = false
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                }
                                continue
                            }
                            val pressed = ev.changes.filter { it.pressed }
                            if (pressed.isEmpty()) break
                            if (pressed.size >= 2 && (mode == 0 || mode == 3 || mode == 6)) {
                                val d = (pressed[0].position - pressed[1].position).getDistance()
                                val cen = (pressed[0].position + pressed[1].position) / 2f
                                if (mode != 3) { mode = 3; pinchStart = d.coerceAtLeast(1f); fzStart = fz; fzX0 = fzX; fzY0 = fzY; c0 = cen }
                                else pinchRatio = d / pinchStart
                                if (freeZoom && !BuildConfig.IS_TV) {
                                    val nz = (fzStart * pinchRatio).coerceIn(1f, 5f)
                                    // zoom around the point between the fingers, and follow them as they move
                                    val cx = c0.x - size.width / 2f; val cy = c0.y - size.height / 2f
                                    val k = nz / fzStart
                                    fz = nz
                                    val maxX = (nz - 1f) * size.width / 2f; val maxY = (nz - 1f) * size.height / 2f
                                    fzX = (cx - (cx - fzX0) * k + (cen.x - c0.x)).coerceIn(-maxX, maxX)
                                    fzY = (cy - (cy - fzY0) * k + (cen.y - c0.y)).coerceIn(-maxY, maxY)
                                }
                                ev.changes.forEach { it.consume() }
                                continue
                            }
                            val c = ev.changes.firstOrNull { it.id == down.id } ?: pressed.first()
                            val delta = c.position - start
                            when (mode) {
                                0 -> if (freeZoom && fz > 1.01f && !BuildConfig.IS_TV && delta.getDistance() > slop) {
                                    mode = 6
                                } else if ((!BuildConfig.IS_TV || TouchInput.on) && !edgeStart && abs(delta.y) > slop && abs(delta.y) > abs(delta.x) && zoneRole == "watchnext") {
                                    // StreamX: the middle third — swiping up there pulls Watch Next up (like YouTube).
                                    mode = 5
                                    wnDrag = 0f; wnLastY = c.position.y; wnLastT = SystemClock.uptimeMillis(); wnVel = 0f
                                } else if (abs(delta.y) > slop && abs(delta.y) > abs(delta.x) && (zoneRole == "none" || edgeStart)) {
                                    mode = 4
                                } else if (abs(delta.y) > slop && abs(delta.y) > abs(delta.x)) {
                                    mode = 1
                                    val act = ctx as Activity
                                    level = if (left) act.window.attributes.screenBrightness.let { if (it < 0f) 0.5f else it }
                                    else audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVol
                                } else if (abs(delta.x) > slop * 2) mode = 4
                                1 -> {
                                    val dy = c.position.y - c.previousPosition.y
                                    level = (level - dy / (size.height * 0.8f)).coerceIn(0f, 1f)
                                    if (left) {
                                        val act = ctx as Activity
                                        act.window.attributes = act.window.attributes.apply { screenBrightness = level.coerceAtLeast(0.01f) }
                                        hud = "brightness" to level
                                    } else {
                                        audio.setStreamVolume(AudioManager.STREAM_MUSIC, (level * maxVol).toInt(), 0)
                                        hud = "volume" to level
                                    }
                                    c.consume()
                                }
                                5 -> {
                                    // The sheet tracks the finger: a full pull is just over half the screen.
                                    wnDrag = ((start.y - c.position.y) / (size.height * 0.55f)).coerceIn(0f, 1f)
                                    val tNow = SystemClock.uptimeMillis()
                                    if (tNow > wnLastT) { wnVel = (wnLastY - c.position.y) / (tNow - wnLastT); wnLastY = c.position.y; wnLastT = tNow }
                                    c.consume()
                                }
                                2 -> {
                                    val step = (delta.x / stepPx).toInt()
                                    if (step != lastStep) {
                                        lastStep = step
                                        val sp = (2f + 0.25f * step).coerceIn(0.5f, 4f)
                                        if (sp != holdSpeed) {
                                            holdSpeed = sp
                                            // the number follows the finger at once; the player's speed changes at most
                                            // every 120 ms (changing it on every pixel made the video stutter)
                                            val tNow = SystemClock.uptimeMillis()
                                            if (tNow - lastRateAt > 120) { setRate(sp); lastRateAt = tNow }
                                        }
                                    }
                                    c.consume()
                                }
                                6 -> {
                                    val maxX = (fz - 1f) * size.width / 2f; val maxY = (fz - 1f) * size.height / 2f
                                    fzX = (fzX + c.position.x - c.previousPosition.x).coerceIn(-maxX, maxX)
                                    fzY = (fzY + c.position.y - c.previousPosition.y).coerceIn(-maxY, maxY)
                                    c.consume()
                                }
                            }
                        }
                        if (mode == 5) {
                            // Let go past a third of the way (or with a quick flick up) and it opens; otherwise it drops back.
                            val pNow = wnDrag.coerceAtLeast(0f)
                            val open = pNow > 0.3f || (wnVel > 0.6f && pNow > 0.05f)
                            scope.launch {
                                wnAnim.snapTo(pNow); wnDrag = -1f
                                if (open) { if (!watchNext) { watchNext = true; controls = false } else wnAnim.animateTo(1f, spring(dampingRatio = 0.86f, stiffness = 420f)) }
                                else wnAnim.animateTo(0f, tween(200))
                            }
                        }
                        when (mode) {
                            0 -> {
                                // A tap. Two quick taps = double-tap.
                                val t = SystemClock.uptimeMillis()
                                if (t - lastTapAt < 300 && abs(start.x - lastTapX) < 120.dp.toPx()) {
                                    tapJob?.cancel(); lastTapAt = 0L
                                    val third = size.width / 3f
                                    when {
                                        // Like the TV: controls hidden = 30 s jumps with the bubble; controls shown = 10 s.
                                        // Phones: 10 s back / forward, controls shown or hidden (no 30 s bubble).
                                        start.x < third -> { seekBy(-10_000); hintSeek(-10) }
                                        start.x > third * 2 -> { seekBy(10_000); hintSeek(10) }
                                        else -> { val was = isPlayingNow(); togglePlay(); hintText(if (was) "❚❚" else "▶") }
                                    }
                                } else {
                                    lastTapAt = t; lastTapX = start.x
                                    tapJob?.cancel()
                                    tapJob = scope.launch {
                                        delay(260)
                                        if (showInfo) showInfo = false else { controls = !controls; poke++ }
                                    }
                                }
                            }
                            1 -> {
                                // Remember the brightness you swiped to (used by "Remember my last").
                                if (left) {
                                    val b = (ctx as Activity).window.attributes.screenBrightness
                                    if (b > 0f) vm.setPlayerPref("bright", b.toString())
                                } else {
                                    // And the volume (0..1), for the volume's "Remember my last".
                                    runCatching { vm.setPlayerPref("vol", (audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVol).toString()) }
                                }
                                hud = null
                            }
                            2 -> { setRate(baseSpeed); holdSpeed = null }
                            3 -> if (freeZoom && !BuildConfig.IS_TV) { if (fz < 1.03f) { fz = 1f; fzX = 0f; fzY = 0f } } else when {
                                pinchRatio > 1.12f && aspectIdx != 1 -> setAspect(1, "Zoomed to fill")
                                pinchRatio > 1.12f && aspectIdx == 1 && !cinematic -> { cinematic = true; aspectLabel = "Cinematic zoom" }
                                pinchRatio < 0.9f && cinematic -> { cinematic = false; aspectLabel = "Zoomed to fill" }
                                pinchRatio < 0.9f && aspectIdx != 0 -> setAspect(0, "Original")
                            }
                        }
                    }
                },
            )

            // Start of the video: age guide (IMDb parents guide) and the real picture size, top left, for a few seconds.
            if (showOpening && !inPip && !BuildConfig.IS_TV) OpeningOverlay(guide, realVideoLine(tracks),
                Modifier.align(Alignment.TopStart).padding(start = side, top = topY + 58.dp))

            // Watch together: reactions from everyone float up the right side.
            val roomCode by Together.code.collectAsState()
            if (roomCode != null) ReactionsOverlay(Modifier.fillMaxSize())
            // 0.9.8 (wt2): one small emoji button you can drag anywhere, instead of the fixed bar.
            if (Feature.wt2) {
                if (roomCode != null && !inPip && !BuildConfig.IS_TV && firstFrame && !wtSplit) WtMovableReact(Modifier.fillMaxSize())
            } else if (roomCode != null && !inPip && !BuildConfig.IS_TV && firstFrame) QuickReactBar(Modifier.align(Alignment.BottomStart).padding(start = side, bottom = if (controls) 150.dp else 28.dp))
            if (roomCode != null && !inPip && !wtSplit) ChatToasts(Modifier.align(Alignment.CenterEnd).padding(end = side, top = 40.dp))
            // Friends' camera / voice bubbles (tap one = Watch together), and "Waiting for …" while someone buffers.
            if (roomCode != null && !inPip && !wtSplit) CallBubbles(Modifier.fillMaxSize(), controlsVisible = controls) { panel = "together"; controls = true; poke++ }
            // 0.9.8 (wt2): the movie's own buffering state lets the call lower video on a weak link.
            if (Feature.wt2 && roomCode != null) DisposableEffect(buffering) { Call.movieBuffering.value = buffering; onDispose { Call.movieBuffering.value = false } }
            if (Feature.wt2) {
                // 0.9.8: small top-centre lines (loading / in sync / joined / raised hand). "Pause" = the pause button's own call (sync sends it).
                if (roomCode != null && !inPip) WtRoomNotices { pauseNow() }
            } else if (roomCode != null && waitingFor != null) Text("Waiting for $waitingFor…", Modifier.align(Alignment.TopCenter).padding(top = 28.dp)
                .clip(RoundedCornerShape(22.dp)).background(Color(0xB3000000)).padding(horizontal = 16.dp, vertical = 8.dp), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            // Batch 2 B1: the split button (Liquid theme). While split is on the panel has the chat, people and reactions.
            if (wtSplitOk && controls && !surf)
                WtSplitButton(wtSplitOn, Modifier.align(Alignment.TopEnd).padding(top = topY + if (wtSplitOn) 52.dp else 104.dp, end = topEnd))
            if (wtSplit) LaunchedEffect(Unit) { Together.chatShown.value = false; if (panel == "together") panel = null }
            if (Feature.wt2 && roomCode != null && !inPip && !BuildConfig.IS_TV && !wtSplit) {
                val chatShown by Together.chatShown.collectAsState()
                val chatUnread by Together.unread.collectAsState()
                LaunchedEffect(chatShown) {
                    if (!chatShown) return@LaunchedEffect
                    panel = null   // the room panel closes when the chat opens
                    // 0.9.9: the player controls hide at once and stay hidden while the chat is open.
                    snapshotFlow { controls }.collect { if (it) controls = false }
                }
                if (!chatShown && (controls || chatUnread > 0))
                    WtChatButton(Modifier.align(Alignment.TopEnd).padding(top = topY + 52.dp, end = topEnd)) { Together.chatShown.value = true }
                if (chatShown) WtChatPanel { Together.chatShown.value = false }
            }

            // Hold-for-speed pill.
            AnimatedVisibility(holdSpeed != null, Modifier.align(Alignment.TopCenter).padding(top = 28.dp), enter = fadeIn(tween(150)), exit = fadeOut(tween(200))) {
                Row(
                    Modifier.clip(RoundedCornerShape(22.dp)).background(Color(0xB3000000)).padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("${(holdSpeed ?: 2f).let { if (it % 1f == 0f) it.toInt().toString() else it.toString() }}x", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(6.dp))
                    Icon(Icons.Default.FastForward, null, Modifier.size(18.dp))
                }
            }

            LaunchedEffect(seekHintAt) { if (seekHint != null) { delay(800); seekHint = null; seekAccum = 0 } }
            // Controls hidden + double-tap seek: only a slim progress bar with the picture preview shows.
            if (!controls && seekHint?.let { it.startsWith("+") || it.startsWith("-") } == true) {
                val d = curDur(); val pos = curPos()
                if (d > 0) {
                    val frac = (pos.toFloat() / d).coerceIn(0f, 1f)
                    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 24.dp, vertical = 28.dp)) {
                        Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color(0x55FFFFFF))) {
                            Box(Modifier.fillMaxHeight().fillMaxWidth(frac).background(Color(0xFFE50914)))
                        }
                        if (thumbs != null) SeekPreview(thumbs, pos, frac, Modifier.fillMaxWidth())
                    }
                }
            }
            seekHint?.let {
                Text(it, Modifier.align(when { it.startsWith("-") -> Alignment.CenterStart; it.startsWith("+") -> Alignment.CenterEnd; else -> Alignment.Center }).padding(horizontal = side)
                    .clip(RoundedCornerShape(30.dp)).background(Color(0x88000000)).padding(horizontal = 18.dp, vertical = 10.dp),
                    fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            }
            // Mid-playback buffering: a thin spinner only.
            if (firstFrame && buffering && failure == null) CircularProgressIndicator(Modifier.align(Alignment.Center).size(40.dp), color = Color.White, strokeWidth = 3.dp)
            hud?.let { (kind, lvl) ->
                Row(
                    Modifier.align(Alignment.TopCenter).padding(top = 32.dp).clip(RoundedCornerShape(24.dp)).background(Color(0xB3000000))
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(if (kind == "brightness") Icons.Default.LightMode else if (lvl == 0f) Icons.Default.VolumeOff else Icons.Default.VolumeUp, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Box(Modifier.width(140.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color(0x55FFFFFF))) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(lvl).background(Color.White))
                    }
                    Spacer(Modifier.width(10.dp))
                    Text("${(lvl * 100).toInt()}%", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            // "Pinch out to fill the screen": once per title, when the picture doesn't reach the edges.
            var pinchHint by remember { mutableStateOf(false) }
            if (!BuildConfig.IS_TV) LaunchedEffect(firstFrame) {
                if (!firstFrame) return@LaunchedEffect
                delay(1500)
                // Checked for a few seconds (the picture size and the landscape turn can come a moment late).
                repeat(10) {
                    val vs = if (usingVlc) null else player.videoSize
                    val cfgNow = ctx.resources.configuration
                    val sw = cfgNow.screenWidthDp.toFloat(); val sh = cfgNow.screenHeightDp.toFloat()
                    val vr = vs?.takeIf { it.width > 0 && it.height > 0 }?.let { it.width * it.pixelWidthHeightRatio / it.height }
                    if (vr != null && sw > sh) {
                        val sr = sw / sh
                        val key = "pinchHint:" + p.key.substringBefore(":")
                        if (aspectIdx == 0 && !cinematic && fz <= 1.01f && kotlin.math.abs(vr - sr) > 0.08f && vm.store(key) == null) {
                            vm.storePut(key, "1"); pinchHint = true; delay(2200); pinchHint = false
                        }
                        return@LaunchedEffect
                    }
                    delay(700)
                }
            }
            // Any touch hides it at once.
            LaunchedEffect(poke, controls) { pinchHint = false }
            if (pinchHint) PinchHint(Modifier.align(Alignment.Center))
            LaunchedEffect(aspectLabel) { if (aspectLabel != null) { pinchHint = false; delay(1500); aspectLabel = null } }
            aspectLabel?.let {
                Text(it, Modifier.align(Alignment.Center).padding(top = 110.dp).clip(RoundedCornerShape(20.dp)).background(Color(0xB3000000))
                    .padding(horizontal = 16.dp, vertical = 8.dp), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }

            // Content advisory, top-left: white bar + "Category · Level" lines, 12sp.
            AnimatedVisibility(showAdvisory && advisory.isNotEmpty() && !controls, Modifier.align(Alignment.TopStart).padding(start = side, top = 20.dp),
                enter = fadeIn(tween(500)), exit = fadeOut(tween(500))) {
                Row(Modifier.height(IntrinsicSize.Min)) {
                    Box(Modifier.width(3.dp).fillMaxHeight().background(Color.White))
                    Column(Modifier.padding(start = 12.dp)) {
                        advisory.forEach { (cat, level) ->
                            Row(Modifier.padding(vertical = 4.dp)) {
                                Text(cat, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                Text("  ·  $level", fontSize = 12.sp, color = Color(0xFFB6BDCC))
                            }
                        }
                    }
                }
            }

            // Skip intro / recap, and Next episode near the end.
            val s = remember(segs, introFps, introOff) { segs?.let { IntroFix.adjust(it, IntroFix.speed(introFps), introOff) } }
            val inIntro = s?.intro?.let { pos >= it.start_ms && pos < it.end_ms - 1500 } == true
            val inRecap = s?.recap?.let { pos >= it.start_ms && pos < it.end_ms - 1500 } == true
            // TV 0.7.4: a credits mark that is clearly wrong (past the end, or in the first 80 %) is ignored, so the pop-up
            // still shows in the last two minutes.
            val outroAt = s?.outro?.start_ms?.takeIf { !BuildConfig.IS_TV || (dur > 0 && it in (dur * 8 / 10)..(dur - 10_000)) }
            val nearEnd = nextEp != null && dur > 0 && (outroAt?.let { pos >= it } ?: (pos >= dur - 120_000))
            // TV 0.8.5: the episode counts as watched as soon as the Next episode pop-up shows.
            if (dur > 0 && !creditsReached && ((outroAt != null && pos >= outroAt) || (BuildConfig.IS_TV && nearEnd))) SideEffect { creditsReached = true }
            // Auto-skip (Settings › Skip Intro): jumps over an intro / recap by itself, once each, with a short note.
            val autoSkip = isOn(opt("autoSkipIntro"))
            LaunchedEffect(inIntro, inRecap, autoSkip) {
                if (!autoSkip || !(inIntro || inRecap) || s == null) return@LaunchedEffect
                val seg = if (inIntro) s.intro else s.recap
                val tag = (if (inIntro) "i" else "r") + (seg?.start_ms ?: 0)
                if (seg == null || tag in autoSkipped) return@LaunchedEffect
                autoSkipped += tag
                delay(600)
                seekAbs(seg.end_ms); introMark()
                Snack.show(if (inIntro) "Intro skipped" else "Recap skipped")
            }
            // TV: the same pills, drawn for the remote (▲ reaches them; the focused one grows and gets the white edge).
            if (BuildConfig.IS_TV) {
                val skipOn = firstFrame && !inPip && (inIntro || inRecap)
                val nextOn = firstFrame && !inPip && nearEnd && !locked && wnLoad == null // never together with the "Now playing" card
                SideEffect {
                    tvSkipOn = skipOn; tvNextOn = nextOn
                    tvSkipAction = { s?.let { seg -> (if (inIntro) seg.intro else seg.recap)?.let { seekAbs(it.end_ms); introMark(); poke++ } } }
                }
                // TV 0.9.4: one second at a time on its own timer (it skipped or froze when the controls came and went).
                LaunchedEffect(tvUp, tvUpAt) {
                    tvUpLeft = if (tvUp != null) 30 else 0
                    while (tvUp != null && tvUpLeft > 0) {
                        delay(1000)
                        // TV 0.8.5: no countdown while the pill is selected.
                        if (!(tvPillMode && tvPills().getOrNull(tvPillIdx) == "upg")) tvUpLeft--
                    }
                }
                LaunchedEffect(controls) { if (!controls && !tvPillMode && panel == null && !tvQ && !watchNext && !showEpisodes && tvPills().isNotEmpty()) { tvPillMode = true; tvPillIdx = 0 } }
                val upLeftTv = if (tvUp == null) 0 else tvUpLeft
                val pillsAll = buildList { if (skipOn) add("skip"); if (tvUp != null && tvUpVisible() && panel == null && !tvQ) add("upg"); if (nextOn) add("next") }
                val pills = pillsAll.filter { it !in tvPillGone }
                // TV 0.9.2 (from Xstream): a scene during / after the credits (TMDB keywords) — a note when the credits
                // start, so nobody closes the film too early. Display only: never takes the remote.
                val stinger by produceState<String?>(null, p.key) { value = if (type == "movie") runCatching { vm.stingerOf(p.key.substringBefore(":")) }.getOrNull() else null }
                val inCredits = dur > 0 && (creditsReached || pos >= dur * 0.93)
                AnimatedVisibility(stinger != null && inCredits && firstFrame && !inPip && !locked,
                    Modifier.align(Alignment.BottomEnd).padding(end = side, bottom = (if (controls) 160.dp else 32.dp) + (if (pillsAll.isNotEmpty()) 74.dp else 0.dp)),
                    enter = fadeIn(tween(240)) + slideInHorizontally(tween(320)) { it / 3 }, exit = fadeOut(tween(180))) {
                    Row(Modifier.clip(RoundedCornerShape(50)).background(Color(0xCC101116)).border(1.dp, Color(0x40FFFFFF), RoundedCornerShape(50))
                        .padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Star, null, Modifier.size(16.dp), tint = Color(0xFFF5C518))
                        Spacer(Modifier.width(8.dp))
                        Text(if (stinger == "after") "Scene after the credits" else "Scene during the credits", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                    }
                }
                val focusedPill = if (tvPillMode) pills.getOrNull(tvPillIdx) else null
                if (pillsAll.isNotEmpty()) Column(Modifier.align(Alignment.BottomEnd).padding(end = side, bottom = if (controls) 160.dp else 32.dp),
                    horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    pillsAll.forEach { k ->
                        val down = tvPillGoneDir[k] == "down"
                        AnimatedVisibility(k !in tvPillGone, enter = fadeIn(tween(160)),
                            exit = (if (down) slideOutVertically(tween(260)) { it * 2 } else slideOutHorizontally(tween(260)) { it * 2 }) + fadeOut(tween(220))) {
                        TvPillFrame(focusedPill == k) {
                            when (k) {
                                "skip" -> PillButton(if (inIntro) "Skip Intro" else "Skip Recap", Icons.Default.FastForward) {}
                                "upg" -> { val u = tvUp; if (u != null && upLeftTv > 0) UpgradePill(tvQualityOf(u) == "4K", upLeftTv) {} }
                                else -> { val windowStart = outroAt ?: (dur - 120_000)
                                    val curI = episodes.indexOfFirst { it.id == p.key }
                                    val nextEp = episodes.getOrNull(curI + 1)
                                    NextEpisodePill(left = (dur - pos).coerceAtLeast(0L), window = (dur - windowStart).coerceAtLeast(1L),
                                        poster = nextEp?.thumbnail ?: meta?.background ?: p.image,
                                        label = nextEp?.let { "S${it.season} E${it.episode}" + ((it.title ?: it.name)?.let { n -> " · $n" } ?: "") }) {} }
                            }
                        }
                        }
                    }
                }
                // TV 0.9.14: Watch next / an episode you picked gets ready in the corner while this one keeps playing.
                AnimatedVisibility(wnLoad != null && firstFrame && !inPip, Modifier.align(Alignment.BottomEnd).padding(end = side, bottom = 32.dp),
                    enter = fadeIn(tween(260)) + slideInHorizontally(tween(360)) { it / 3 }, exit = fadeOut(tween(200))) {
                    val w = wnLoad
                    if (w != null) WatchNextLoadingCard(w, wnAt) { wnLoad = null; Prepare.cancel() }
                }
                // "60fps available": a small glass note at the top for 4 s (Quality › Full HD 60fps plays it).
                var show60 by remember { mutableStateOf(false) }
                LaunchedEffect(tv60At) { if (tv60At > 0L) { show60 = true; delay(8_000); show60 = false } }
                // TV 0.9.2, as on the phone: moves below the top bar while the controls are up; not while the screen is locked.
                // 0.9.85: slides in from the right edge; a tap sends it back the same way and the HD copy fades in when it is ready.
                androidx.compose.animation.AnimatedVisibility(hdOffer != null && !locked && !inPip && !switching, Modifier.align(Alignment.CenterEnd).padding(bottom = 96.dp),
                    enter = slideInHorizontally(tween(520, easing = FastOutSlowInEasing)) { it } + fadeIn(tween(300)), exit = slideOutHorizontally(tween(420, easing = FastOutSlowInEasing)) { it } + fadeOut(tween(360))) {
                    HdOffer(onClose = { hdOffer = null }) {
                        val c = hdOffer ?: return@HdOffer
                        hdOffer = null; hdPrep = true
                        scope.launch { delay(2_400); hdPrep = false }
                        scope.launch {
                            val ok = runCatching { ottSwapTo(c, asked = true, why = "Higher definition") }.getOrDefault(false)
                            if (ok) byHand = true else Snack.show("That copy doesn't fit this one. Your film stays as it is")
                        }
                    }
                }
                androidx.compose.animation.AnimatedVisibility(hdPrep && !inPip, Modifier.align(Alignment.TopEnd).padding(top = if (controls) 86.dp else 24.dp, end = side),
                    enter = slideInVertically(tween(320)) { -it } + fadeIn(tween(240)), exit = slideOutVertically(tween(300)) { -it } + fadeOut(tween(260))) {
                    Text("Preparing in the background", Modifier.clip(RoundedCornerShape(50)).background(Color(0xCC14161C)).padding(horizontal = 14.dp, vertical = 8.dp), fontSize = 12.5.sp, color = Color.White)
                }
                AnimatedVisibility(show60 && firstFrame && !inPip && !locked, Modifier.align(Alignment.TopEnd).padding(top = if (controls) 86.dp else 22.dp, end = side),
                    enter = fadeIn(tween(220)) + slideInVertically(tween(260)) { -it }, exit = fadeOut(tween(260))) {
                    Text("60fps available", Modifier.clip(RoundedCornerShape(50)).background(Color(0x66101116)).border(1.dp, Color(0x40FFFFFF), RoundedCornerShape(50))
                        .padding(horizontal = 12.dp, vertical = 5.dp), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                }
            }
            if (!BuildConfig.IS_TV && firstFrame && !inPip) Column(Modifier.align(Alignment.BottomEnd).padding(end = side, bottom = if (controls) 160.dp else 32.dp), horizontalAlignment = Alignment.End) {
                AnimatedVisibility(inIntro || inRecap,
                    enter = fadeIn(tween(220)) + slideInHorizontally(tween(320)) { it / 3 },
                    exit = fadeOut(tween(180))) {
                    val landMs = if (inIntro) s?.intro?.end_ms else s?.recap?.end_ms
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // A small picture of where Skip lands (from the seek previews), Netflix style.
                        val frame = landMs?.let { thumbs?.nearest(it, 60_000L) }
                        if (frame != null) Image(frame, null, Modifier.padding(end = 8.dp).width(80.dp).height(45.dp).clip(RoundedCornerShape(8.dp))
                            .border(1.dp, Color(0x55FFFFFF), RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
                        PillButton(if (inIntro) "Skip Intro" else "Skip Recap", Icons.Default.FastForward) {
                            seekAbs(if (inIntro) s!!.intro!!.end_ms else s!!.recap!!.end_ms); introMark(); poke++
                        }
                    }
                }
                // 0.9.70 (from Xstream): a scene during / after the credits (TMDB keywords): when the credits start, a pill
                // says so, so nobody closes the film too early. Tap to hide it.
                val stingerP by produceState<String?>(null, p.key) { value = if (type == "movie") runCatching { vm.stingerOf(p.key.substringBefore(":")) }.getOrNull() else null }
                var stingerGone by remember(p.key) { mutableStateOf(false) }
                val inCreditsP = dur > 0 && (creditsReached || pos >= dur * 0.93)
                AnimatedVisibility(stingerP != null && inCreditsP && !stingerGone && !locked,
                    enter = fadeIn(tween(240)) + slideInHorizontally(tween(320)) { it / 3 }, exit = fadeOut(tween(180))) {
                    PillButton(if (stingerP == "after") "★ Scene after the credits" else "★ Scene during the credits", Icons.Default.Star) { stingerGone = true }
                }
                // Quick start + upgrade: the better file is saved ahead — the ring counts down the seconds still saved.
                AnimatedVisibility(upgrade != null && upLeft > 0 && !locked && !switching,
                    enter = fadeIn(tween(260)) + slideInHorizontally(tween(360)) { it / 3 },
                    exit = fadeOut(tween(200))) {
                    val u = upgrade
                    // Slide it right or up (anywhere) to send it away.
                    var dx by remember { mutableFloatStateOf(0f) }
                    var dy by remember { mutableFloatStateOf(0f) }
                    if (u != null) Box(Modifier
                        .offset { androidx.compose.ui.unit.IntOffset(dx.toInt(), dy.toInt()) }
                        .graphicsLayer { alpha = (1f - (dx - dy) / 500f).coerceIn(0f, 1f) }
                        .pointerInput(u) {
                            detectDragGestures(
                                onDragEnd = {
                                    if (dx > 110f || dy < -110f) { upgrade = null; PlayTiming.late("Upgrade offer swiped away") }
                                    dx = 0f; dy = 0f
                                },
                                onDragCancel = { dx = 0f; dy = 0f },
                            ) { ch, d -> ch.consume(); dx = (dx + d.x).coerceAtLeast(0f); dy = (dy + d.y).coerceAtMost(0f) }
                        }) {
                        val upTarget = upgradeTarget(u.item)
                        UpgradePill(u.is4k, upLeft, upTarget) {
                            upgradedFrom = now?.url?.let { itemFor(it) }; upgradedUrl = u.item.stream.url
                            upgrade = null; poke++
                            // Gets the better file ready in the background, then fades it in at the same frame (no
                            // "Resuming" screen). Only when that can't be done does it switch the usual way.
                            byHand = true   // after your upgrade the player never swaps back by itself
                            val upWhy = if (u.is4k) "Upgrade to 4K" else upTarget?.let { "Upgrade to $it" } ?: "Upgrade quality"
                            if (usingVlc) switchTo(u.item, if (u.is4k) "4K" else upTarget ?: "Better quality", why = upWhy, upgrade = true)
                            else scope.launch {
                                upPrep = if (u.is4k) "Getting 4K ready" else upTarget?.let { "Getting $it ready" } ?: "Getting better quality ready"
                                val ok = runCatching { ottSwapTo(u.item, asked = true, why = upWhy) }.getOrDefault(false)
                                upPrep = null
                                if (!ok && u.item.stream.url in hdrBlocked && HdrRule.banned(vm)) Snack.show("That copy is HDR — not switched (no HDR is on)")
                                else if (!ok) switchTo(u.item, if (u.is4k) "4K" else upTarget ?: "Better quality", why = upWhy, upgrade = true)
                                else Snack.show(if (u.is4k) "Now in 4K" else upTarget?.let { "Now in $it" } ?: "Better quality on")
                            }
                        }
                    }
                }
                AnimatedVisibility(nearEnd && !locked,
                    enter = fadeIn(tween(260)) + slideInHorizontally(tween(360)) { it / 3 },
                    exit = fadeOut(tween(200))) {
                    val windowStart = outroAt ?: (dur - 120_000)
                    // The next episode's picture and name with the countdown (Netflix style).
                    val cur = episodes.indexOfFirst { it.id == p.key }
                    val nextEp = episodes.getOrNull(cur + 1)
                    NextEpisodePill(left = (dur - pos).coerceAtLeast(0L), window = (dur - windowStart).coerceAtLeast(1L),
                        poster = nextEp?.thumbnail ?: meta?.background ?: p.image,
                        label = nextEp?.let { "S${it.season} E${it.episode}" + ((it.title ?: it.name)?.let { n -> " · $n" } ?: "") }) { playNext() }
                }
                AnimatedVisibility(wnLoad != null,
                    enter = fadeIn(tween(260)) + slideInHorizontally(tween(360)) { it / 3 },
                    exit = fadeOut(tween(200))) {
                    val w = wnLoad
                    if (w != null) WatchNextLoadingCard(w, wnAt) { wnLoad = null; Prepare.cancel() }
                }
            }

            // ───── Controls (fade in / out), Hotstar layout ─────
            //  top-left: title · top-right: lock, quality, back (+ clock)
            //  bottom: seek bar, then Next Episode · Audio & Subtitles · Episodes · Watch Next · More ▸
            AnimatedVisibility(!BuildConfig.IS_TV && controls && !locked && !showInfo && firstFrame && !inPip, Modifier.fillMaxSize(), enter = fadeIn(tween(220)), exit = fadeOut(tween(260))) {
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0xB3000000), 0.25f to Color(0x26000000), 0.6f to Color(0x33000000), 1f to Color(0xE6000000)))
) {
                    // Only the buttons watch for a finger (the empty video area keeps its tap-to-hide and double-taps).
                    val touch: (Boolean) -> Unit = { d -> touchingControls = d; if (!d) poke++ }
                    // Phones: one play / pause button in the middle.
                    // StreamX: play / pause lives at the bottom right, next to ›. The top-right buttons' width keeps the title clear of them.
                    var topRightW by remember { mutableIntStateOf(0) }
                    // 0.9.70 (from Xstream): while you drag the progress bar only the bar and its preview stay; the rest fades out.
                    val scrubHide by animateFloatAsState(if (scrubbing && !BuildConfig.IS_TV) 0f else 1f, tween(180), label = "scrubHide")
                    val topRightDp = with(LocalDensity.current) { topRightW.toDp() }
                    // Title, top-left.
                    val showName = meta?.name?.takeIf { it.isNotBlank() }
                    val epNow = episodes.firstOrNull { it.id == p.key }
                    Column(Modifier.align(Alignment.TopStart).padding(start = side, top = topY - 4.dp, end = side + topRightDp + 14.dp).fillMaxWidth().graphicsLayer { alpha = scrubHide }) {
                        Text(if (type == "series") showName ?: p.title.substringBefore("  S") else showName ?: p.title,
                            fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 26.sp)
                        if (type == "series" && epNow != null) Text(
                            "S${epNow.season} E${epNow.episode}" + (epNow.title ?: epNow.name)?.let { " · $it" }.orEmpty(),
                            Modifier.padding(top = 2.dp), fontSize = 14.sp, color = Color(0xFFD0D4DD), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    // Top-right: clock, lock (phone), quality, back.
                    Row(
                        Modifier.align(Alignment.TopEnd).padding(top = topY - 8.dp, end = side - 8.dp).graphicsLayer { alpha = scrubHide }.onSizeChanged { topRightW = it.width }.onFocusChanged { topHasFocus = it.hasFocus }.watchTouch(touch),
                        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(clockNow(), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFE6E8EE))
                        // 0.9.73 (from Xstream): Watch together and VR sit inside a round ‹ between the clock and the lock. When the
                        // player opens they slide out for ~3 s and fold back in, so people learn they are there.
                        if (!BuildConfig.IS_TV) Row(verticalAlignment = Alignment.CenterVertically) {
                            var extrasOpen by remember { mutableStateOf(false) }
                            LaunchedEffect(Unit) { delay(900); extrasOpen = true; delay(3_000); extrasOpen = false }
                            androidx.compose.animation.AnimatedVisibility(extrasOpen || surf,
                                enter = androidx.compose.animation.expandHorizontally(tween(380), expandFrom = Alignment.End) + fadeIn(tween(300)),
                                exit = androidx.compose.animation.shrinkHorizontally(tween(380), shrinkTowards = Alignment.End) + fadeOut(tween(250))) {
                                Row(Modifier.padding(end = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Box {
                                        GlassBtn(Icons.Default.Groups, null, "Watch together", at("together")) {
                                            // Surf UI: in a room this button opens and closes the split screen; else it opens the room panel.
                                            if (surf && wtSplitOk) { WtSplit.set(!wtSplitOn); poke++ } else panel = "together"
                                        }
                                        val unread by Together.unread.collectAsState()
                                        if (roomNow != null && unread > 0) Text(if (unread > 9) "9+" else "$unread", Modifier.align(Alignment.TopEnd).clip(CircleShape).background(Color(0xFFE50914))
                                            .border(1.5.dp, Color.Black, CircleShape).padding(horizontal = 5.dp, vertical = 1.dp), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                        else if (roomNow != null) Box(Modifier.align(Alignment.TopEnd).padding(top = 5.dp, end = 5.dp).size(9.dp).clip(CircleShape).background(Color(0xFF3CCF7A)).border(2.dp, Color.Black, CircleShape))
                                    }
                                    if (!usingVlc) GlassBtn(VrHeadsetIcon, null, "VR headset") { vrOn = true; controls = false }
                                }
                            }
                            // In a room the ‹ shows the room's green dot too, so it isn't hidden while folded.
                            if (!surf) Box {
                                Box(Modifier.size(38.dp).clip(CircleShape).background(Color(0x2EFFFFFF)).clickable { extrasOpen = !extrasOpen; poke++ }, Alignment.Center) {
                                    Icon(if (extrasOpen) Icons.Default.ChevronRight else Icons.Default.ChevronLeft, if (extrasOpen) "Hide" else "Watch together and VR", Modifier.size(22.dp), tint = Color.White)
                                }
                                if (roomNow != null && !extrasOpen) Box(Modifier.align(Alignment.TopEnd).size(9.dp).clip(CircleShape).background(Color(0xFF3CCF7A)).border(2.dp, Color.Black, CircleShape))
                            }
                        }
                        if (!BuildConfig.IS_TV && !surf) GlassBtn(Icons.Default.LockOpen, null, "Lock") { locked = true; controls = true; poke++ }
                        // Phones: plugin mode and Sources (addon) mode share the same quality button and menu.
                        val plugQ = !BuildConfig.IS_TV
                        if (quickList.isNotEmpty() || plugQ) GlassBtn(if (qualityMenu) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                            run {
                                // Show what is really playing (a 1080p file is never labelled 4K).
                                // The real picture height of the playing file when known (wide films: by width), else its name.
                                val vf = tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_VIDEO && it.isSelected }?.let { g -> (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let { g.getTrackFormat(it) } }
                                val res = vf?.takeIf { it.width > 0 }?.let { f -> when { f.width >= 3200 -> 2160; f.width >= 1800 -> 1080; f.width >= 1200 -> 720; else -> f.height } }
                                    ?: now?.url?.let { itemFor(it) }?.effectiveRes() ?: 0
                                // 0.9.70 (from Xstream): the playing quality itself (4K 60fps, 1080p…); "Auto" for 20 s after it changes.
                                val sixty = (vf?.frameRate ?: 0f) >= 48f
                                val real = when { res >= 1440 -> "4K"; res >= 1000 -> "1080p"; res >= 700 -> "720p"; res > 0 -> "480p"; else -> null }
                                    ?.let { if (sixty && res >= 1000) "$it 60fps" else it }
                                    ?.let { if (qChosen == "auto" && SystemClock.elapsedRealtime() - qLastChange < 20_000) "Auto" else it }
                                if (res > 0 && qLastH > 0 && res != qLastH) SideEffect { qLastChange = SystemClock.elapsedRealtime() }
                                if (res > 0 && res != qLastH) SideEffect { qLastH = res }
                                val quickNow = now?.url?.let { itemFor(it) }?.let { it.isMovieBox() || vm.isQuick(it) } == true
                                // Plugin mode: what plays, plus "4K ready" once a 4K file waits in the menu (the pop-up shows once only).
                                val ready4k = hdReady["4k"].orEmpty().isNotEmpty() && res < 1440
                                // 0.9.79: the button shows your pick (what really plays is in the log).
                                if (plugQ) (if (qChosen != "auto") qChosen else real ?: "Auto") + (if (ready4k) " · 4K READY" else "")
                                else if (quality == "auto" || quickNow) "Quick" + (real?.let { " · $it" } ?: "") else real ?: (AllQualityLevels.firstOrNull { it.id == quality }?.label ?: "Quick")
                            }, "Quality", at("quality"), iconFirst = false) { qualityMenu = !qualityMenu; poke++ }
                        // StreamX: one stream that carries several qualities (an HLS playlist, like CloudStream's Netflix
                        // server): pick one of them here, or Auto.
                        if (false && !BuildConfig.IS_TV && quickList.isEmpty() && !vm.pluginMode()) {
                            val vg = tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_VIDEO && it.length > 1 }
                            val heights = vg?.let { g -> (0 until g.length).map { g.getTrackFormat(it).height }.filter { it > 0 }.distinct().sortedDescending() }.orEmpty()
                            if (vg != null && heights.size > 1) Box {
                                var open by remember { mutableStateOf(false) }
                                val curH = (0 until vg.length).firstOrNull { vg.isTrackSelected(it) }?.let { vg.getTrackFormat(it).height }
                                val pinned = player.trackSelectionParameters.overrides.keys.any { it == vg.mediaTrackGroup }
                                GlassBtn(if (open) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                    (if (pinned) "" else "Auto · ") + (curH?.let { "${it}p" } ?: "Quality"), "Quality", iconFirst = false) { open = !open; poke++ }
                                androidx.compose.material3.DropdownMenu(open, { open = false }, containerColor = Color(0xF21A1A20)) {
                                    androidx.compose.material3.DropdownMenuItem({ Text("Auto" + if (!pinned) "  ✓" else "") }, {
                                        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO).build(); open = false
                                    })
                                    heights.forEach { h ->
                                        androidx.compose.material3.DropdownMenuItem({ Text("${h}p" + if (pinned && curH == h) "  ✓" else "") }, {
                                            val idx = (0 until vg.length).filter { vg.getTrackFormat(it).height == h }
                                            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                                                .setOverrideForType(androidx.media3.common.TrackSelectionOverride(vg.mediaTrackGroup, idx)).build()
                                            open = false
                                        })
                                    }
                                }
                            }
                        }
                        GlassBtn(Icons.Default.Close, null, "Back") { onBack() }
                    }
                    // Surf UI: the lock sits in the middle of the left side; unlock comes up in the same place.
                    if (surf) Box(Modifier.align(Alignment.CenterStart).padding(start = (side - 8.dp).coerceAtLeast(6.dp)).graphicsLayer { alpha = scrubHide }.watchTouch(touch)) {
                        GlassBtn(Icons.Default.LockOpen, null, "Lock") { locked = true; controls = true; poke++ }
                    }
                    // Phones: play / pause is the big centre button. TV: it stays the first button of the bottom row (remote focus).
                    Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = side, end = side, bottom = bottomY).watchTouch(touch)) {
                        Row(Modifier.fillMaxWidth().padding(bottom = 2.dp).graphicsLayer { alpha = scrubHide }, verticalAlignment = Alignment.CenterVertically) {
                            Text("${fmtTime(pendingSeek ?: pos)} / ${fmtTime(dur)}", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.weight(1f))
                            if (dur > 0) Text("Ends at ${endsAt(dur - pos, rateNow())}", fontSize = 13.sp, color = Color(0xFFB6BDCC))
                        }
                        Box(
                            Modifier.fillMaxWidth()
                                .then(if (BuildConfig.IS_TV) Modifier.focusRequester(seekFocus).onFocusChanged { seekFocused = it.isFocused }.focusable() else Modifier),
                        ) {
                            SeekBar(pos, buffered, dur, thumbs, pendingSeek, focused = seekFocused,
                                onScrub = { scrubbing = it; if (it) { controls = true; thumbs?.warmUp() }; poke++ }) { pendingSeek = null; seekAbs(it); poke++ }
                        }
                        Spacer(Modifier.height(10.dp))
                        val railScroll = androidx.compose.foundation.rememberScrollState()
                        // Phones: › sits on its own just under the right end of the progress bar (› closed, ⌃ open).
                        Row(Modifier.fillMaxWidth().graphicsLayer { alpha = scrubHide }, verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            Modifier.then(if (BuildConfig.IS_TV) Modifier else Modifier.weight(1f)).onFocusChanged { rowHasFocus = it.hasFocus }
                                // Buttons slide away under a rounded, invisible edge (same shape as the buttons) and fade out
                                // there, instead of being cut by a straight line.
                                .clip(RoundedCornerShape(percent = 50))
                                .railFade(railScroll)
                                .horizontalScroll(railScroll)
                                .padding(horizontal = 2.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            var firstSet = false
                            fun firstMod(): Modifier = if (!firstSet) { firstSet = true; Modifier.focusRequester(rowFocus) } else Modifier
                            if (BuildConfig.IS_TV) GlassBtn(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, null, if (playing) "Pause" else "Play", firstMod()) {
                                togglePlay(); pausedByUp = false; poke++
                            }
                            if (BuildConfig.IS_TV) {
                            // Order: Watch Next · Audio & Subtitles · Episodes · Next Episode · ›
                            GlassBtn(Icons.Default.Theaters, "Watch Next", "Watch next", firstMod().then(at("watchnext"))) { watchNext = true; controls = false }
                            GlassBtn(Icons.Default.Subtitles, "Audio & Subtitles", "Audio and subtitles",
                                firstMod().then(Modifier.onGloballyPositioned { c -> avBtnCenter = c.boundsInRoot().center; btnCenters["avsubs"] = c.boundsInRoot().center })) { panel = "avsubs" }
                            if (type == "series" && episodes.isNotEmpty()) GlassBtn(Icons.Default.VideoLibrary, "Episodes", "Episodes", firstMod().then(at("episodes"))) { showEpisodes = true; controls = false }
                            if (nextEp != null) GlassBtn(Icons.Default.SkipNext, "Next Episode", "Next episode", firstMod()) { playNext() }
                            } else {
                                // StreamX phone: Audio & Subtitles, then Watch Next (movies) or Episodes (series) in the same spot.
                                GlassBtn(Icons.Default.Subtitles, "Audio & Subtitles", "Audio and subtitles",
                                    Modifier.onGloballyPositioned { c -> avBtnCenter = c.boundsInRoot().center; btnCenters["avsubs"] = c.boundsInRoot().center; btnRects["avsubs"] = c.boundsInRoot() }) { panel = "avsubs" }
                                if (type == "series" && episodes.isNotEmpty()) GlassBtn(Icons.Default.VideoLibrary, "Episodes", "Episodes", at("episodes")) { showEpisodes = true; controls = false }
                                else GlassBtn(Icons.Default.Theaters, "Watch Next", "Watch next", at("watchnext")) { watchNext = true; controls = false }
                            }
                            // TV: the extra buttons in the row; phones: › opens them as a small bubble above the button.
                            if (more && BuildConfig.IS_TV) {
                                GlassBtn(Icons.Default.CloudQueue, "Sources", "Sources") { panel = "sources" }
                                GlassBtn(Icons.Default.AspectRatio, AspectModes[aspectIdx].first, "Aspect ratio") { setAspect((aspectIdx + 1) % AspectModes.size); poke++ }
                                GlassBtn(Icons.Default.Speed, "${speed.let { if (it % 1f == 0f) it.toInt().toString() else it.toString() }}x", "Speed") { panel = "speed" }
                                GlassBtn(Icons.Default.Bedtime, if (sleepAt != null || sleepEnd) "Sleep on" else "Sleep", "Sleep timer") { panel = "sleep" }
                                GlassBtn(Icons.Outlined.Info, null, "Info") { infoManual = true; showInfo = true; controls = false }
                            }
                            if (BuildConfig.IS_TV) GlassBtn(if (more) Icons.Default.ChevronLeft else Icons.Default.ChevronRight, null, if (more) "Less" else "More", at("more")) { more = !more; poke++ }
                        }
                        if (!BuildConfig.IS_TV) {
                            // Series: next episode (icon only) before play / pause.
                            if (type == "series" && nextEp != null) { Spacer(Modifier.width(10.dp)); GlassBtn(Icons.Default.SkipNext, null, "Next episode") { playNext() } }
                            Spacer(Modifier.width(10.dp))
                            GlassBtn(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, null, if (playing) "Pause" else "Play",
                                if (surf) Modifier.padding(horizontal = 7.dp).graphicsLayer { scaleX = 1.32f; scaleY = 1.32f } else Modifier) { togglePlay(); pausedByUp = false; poke++ }
                            Spacer(Modifier.width(10.dp))
                            GlassBtn(if (surf) Icons.Default.MoreHoriz else if (more) Icons.Default.KeyboardArrowUp else Icons.Default.ChevronRight, null, if (more) "Less" else "More", at("more")) { more = !more; poke++ }
                        }
                        }
                    }
                    // › More (phones): a small glass bubble that grows out of the › button with the extra options.
                    if (!BuildConfig.IS_TV) {
                        if (more && !surf) Box(Modifier.fillMaxSize().clickable(interactionSource = noRipple, indication = null) { more = false })
                        val mc = btnCenters["more"]
                        val wPx0 = screenWPx.toFloat().coerceAtLeast(1f); val hPx0 = screenHPx.toFloat().coerceAtLeast(1f)
                        val mo = androidx.compose.ui.graphics.TransformOrigin(((mc?.x ?: wPx0 * 0.8f) / wPx0).coerceIn(0f, 1f), ((mc?.y ?: hPx0 * 0.9f) / hPx0).coerceIn(0f, 1f))
                        fun pick(block: () -> Unit) { more = false; poke++; block() }
                        val moreBody: @Composable () -> Unit = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text("More", Modifier.weight(1f), fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                        if (!surf) Box(Modifier.size(32.dp).clip(CircleShape).background(Color(0x9E14141A)).border(1.dp, Color(0x8CE50914), CircleShape)
                                            .clickable { more = false }, Alignment.Center) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Close", Modifier.size(17.dp)) }
                                    }
                                    val items = buildList<Triple<ImageVector, String, () -> Unit>> {
                                        add(Triple(Icons.Default.CloudQueue, "Sources") { pick { panel = "sources" } })
                                        add(Triple(Icons.Default.Speed, "Speed · ${speed.let { if (it % 1f == 0f) it.toInt().toString() else it.toString() }}x") { pick { panel = "speed" } })
                                        add(Triple(Icons.Default.Bedtime, if (sleepAt != null || sleepEnd) "Sleep on" else "Sleep timer") { pick { panel = "sleep" } })
                                        add(Triple(Icons.Default.ZoomOutMap, if (freeZoom) "Free zoom: on" else "Free zoom: off") {
                                            poke++; freeZoom = !freeZoom; fz = 1f; fzX = 0f; fzY = 0f; vm.setPlayerPref("freeZoom", if (freeZoom) "yes" else "no")
                                            aspectLabel = if (freeZoom) "Free zoom: pinch anywhere, drag to move" else "Free zoom off: pinch to fill"
                                        })
                                        if (PipState.supported(ctx)) add(Triple(Icons.Default.PictureInPictureAlt, if (surf) "Small window" else "Picture in picture") { pick { PipState.enter(ctx as Activity, player.videoSize) } })
                                        add(Triple(Icons.Default.OpenInNew, "Other player") { pick { pauseNow(); now?.let { openExternal(ctx, it.url, p.title) } } })
                                        add(Triple(Icons.Outlined.Info, "Info") { pick { infoManual = true; showInfo = true; controls = false } })
                                    }
                                    items.chunked(2).forEach { row ->
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            row.forEach { (ic, label, act) ->
                                                Row((if (surf) Modifier.weight(1f) else Modifier.width(150.dp)).clip(RoundedCornerShape(14.dp)).background(Color(0x12FFFFFF)).clickable { act() }
                                                    .padding(horizontal = 12.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                                                    Icon(ic, null, Modifier.size(19.dp), tint = Color(0xFFE6E8EE))
                                                    Spacer(Modifier.width(9.dp))
                                                    Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                }
                                            }
                                        }
                                    }
                                    // Dev sources: a small icon at the end of the bubble, developer accounts only.
                                    if (Public.dev) Row(Modifier.width(308.dp), horizontalArrangement = Arrangement.End) {
                                        Box(Modifier.size(32.dp).clip(CircleShape).background(Color(0x2EE50914)).border(1.dp, Color(0x8CE50914), CircleShape)
                                            .clickable { pick { panel = "devsources" } }, Alignment.Center) { Icon(Icons.Default.Code, "Dev sources", Modifier.size(16.dp), tint = Color(0xFFFF9AA1)) }
                                    }
                                }
                        }
                        if (surf) SurfPop(more, btnRects["more"], 384.dp, onClose = { more = false; poke++ }) { Box(Modifier.padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 16.dp)) { moreBody() } }
                        else AnimatedVisibility(more, Modifier.fillMaxSize(),
                            enter = scaleIn(spring(dampingRatio = 0.78f, stiffness = 420f), initialScale = 0.08f, transformOrigin = mo) + fadeIn(tween(140)),
                            exit = scaleOut(tween(200), targetScale = 0.08f, transformOrigin = mo) + fadeOut(tween(180))) {
                            val shape = RoundedCornerShape(22.dp)
                            Box(Modifier.fillMaxSize().layout { m, c ->
                                val pl = m.measure(c.copy(minWidth = 0, minHeight = 0))
                                layout(c.maxWidth, c.maxHeight) {
                                    val cx = mc?.x ?: (c.maxWidth * 0.8f); val cy = mc?.y ?: (c.maxHeight * 0.9f)
                                    val x = (cx - pl.width + 60f).toInt().coerceIn(16, (c.maxWidth - pl.width - 16).coerceAtLeast(16))
                                    val y = (cy - pl.height - 40f).toInt().coerceAtLeast(16)
                                    pl.place(x, y)
                                }
                            }.widthIn(max = 340.dp).shadow(26.dp, shape, ambientColor = Color.Black, spotColor = Color.Black)
                                .clip(shape).background(Color(0xF2111216)).border(1.dp, Color(0x59E50914), shape)
                                .clickable(interactionSource = noRipple, indication = null) {}.padding(14.dp)) {
                                moreBody()
                            }
                        }
                    }
                }
            }

            // ───── TV: remote-first controls (nothing here takes focus; the remote drives tvZone) ─────
            // TV 0.8.5: ◀ ▶ with the options hidden — only the seek bar, the times and the preview picture.
            if (BuildConfig.IS_TV) AnimatedVisibility(tvSeekOnly && !controls && !locked && firstFrame && !inPip, Modifier.fillMaxSize(), enter = fadeIn(tween(120)), exit = fadeOut(tween(260))) {
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.62f to Color.Transparent, 1f to Color(0xB3000000)))) {
                    Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 48.dp, end = 48.dp, bottom = 34.dp)) {
                        Row(Modifier.fillMaxWidth().padding(bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(fmtTime(pendingSeek ?: pos), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFE6E8EE))
                            Spacer(Modifier.weight(1f))
                            if (dur > 0) Text(fmtTime((dur - (pendingSeek ?: pos)).coerceAtLeast(0)), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFE6E8EE))
                        }
                        SeekBar(pos, buffered, dur, thumbs, pendingSeek, focused = true) { pendingSeek = null; seekAbs(it); poke++ }
                    }
                }
            }
            //  top-left title · top-right Quality / Audio & Subtitles · thin timeline · Watch Next  ❯ More
            if (BuildConfig.IS_TV) AnimatedVisibility(controls && !locked && !showInfo && firstFrame && !inPip, Modifier.fillMaxSize(), enter = fadeIn(tween(200)), exit = fadeOut(tween(220))) {
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0xA6000000), 0.2f to Color.Transparent, 0.6f to Color.Transparent, 1f to Color(0xD9000000)))) {
                    val showName = meta?.name?.takeIf { it.isNotBlank() }
                    val epNow = episodes.firstOrNull { it.id == p.key }
                    Column(Modifier.align(Alignment.TopStart).padding(start = 48.dp, top = 28.dp).fillMaxWidth(0.55f)) {
                        Text(if (type == "series") showName ?: p.title.substringBefore("  S") else showName ?: p.title, fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (type == "series" && epNow != null) Text("S${epNow.season} E${epNow.episode}" + (epNow.title ?: epNow.name)?.let { " · $it" }.orEmpty(),
                            Modifier.padding(top = 2.dp), fontSize = 13.sp, color = Color(0xFFD0D4DD), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    val qLabel = run {
                        val vf = tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_VIDEO && it.isSelected }?.let { g -> (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let { g.getTrackFormat(it) } }
                        val res = vf?.takeIf { it.width > 0 }?.let { f -> when { f.width >= 3200 -> 2160; f.width >= 1800 -> 1080; f.width >= 1200 -> 720; else -> f.height } }
                            ?: now?.url?.let { itemFor(it) }?.effectiveRes() ?: 0
                        when { res >= 1440 -> "4K"; res >= 1080 -> "Full HD"; res >= 720 -> "HD"; res > 0 -> "SD"; else -> "Auto" }
                    }
                    Row(Modifier.align(Alignment.TopEnd).padding(end = 40.dp, top = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box {
                            TvPill(tvZone == "top" && tvTop == 0, Icons.Outlined.Slideshow, "Quality", now?.url?.let { itemFor(it) }?.let { tvQualityOf(it) } ?: qLabel, at("quality"))
                            if (tvUp != null) Box(Modifier.align(Alignment.TopEnd).padding(top = 4.dp, end = 4.dp).size(8.dp).clip(CircleShape).background(Color(0xFF3CCF7A)))
                        }
                        TvPill(tvZone == "top" && tvTop == 1, Icons.Outlined.Subtitles, "Audio & Subtitles", null,
                            Modifier.onGloballyPositioned { c -> avBtnCenter = c.boundsInRoot().center; btnCenters["avsubs"] = c.boundsInRoot().center })
                    }
                    Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 48.dp, end = 48.dp, bottom = 30.dp)) {
                        Row(Modifier.fillMaxWidth().padding(bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(fmtTime(pendingSeek ?: pos), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFE6E8EE))
                            Spacer(Modifier.weight(1f))
                            if (dur > 0) Text(fmtTime((dur - (pendingSeek ?: pos)).coerceAtLeast(0)), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFE6E8EE))
                        }
                        SeekBar(pos, buffered, dur, thumbs, pendingSeek, focused = tvZone == "bar") { pendingSeek = null; seekAbs(it); poke++ }
                        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            // Watch Next · Next · Episodes (series) · ❯ More — icons only after Watch Next, same glass on focus.
                            val keys = tvBotKeys()
                            fun on(k: String) = tvZone == "bot" && keys.getOrNull(tvBot) == k
                            TvPill(on("wn"), Icons.Outlined.Explore, "Watch Next", null, at("watchnext"))
                            if ("next" in keys) TvIconPill(on("next"), Icons.Default.SkipNext, "Next episode")
                            if ("eps" in keys) TvIconPill(on("eps"), Icons.Default.VideoLibrary, "Episodes")
                            // TV 0.9.4: picture size, out of ❯ More (after Episodes, or after Watch Next for films).
                            TvIconPill(on("size"), Icons.Default.AspectRatio, "Picture · ${AspectModes[aspectIdx].first}")
                            val rot by animateFloatAsState(if (more) -90f else 0f, spring(dampingRatio = 0.6f, stiffness = 400f), label = "moreRot")
                            TvPill(on("more"), Icons.Default.ChevronRight, null, null, at("more"), iconRotation = rot)
                        }
                    }
                }
            }
            // TV Quality: Instant · 4K · Full HD · Mid HD (the tags and every link are in Sources).
            if (BuildConfig.IS_TV) {
                val slowTv by SlowAddons.links.collectAsStateWithLifecycle()
                // Worked out ahead of time, so the bubble opens with its four qualities ready.
                // TV 0.9.6: a while after the first picture, the playlists' real qualities are read in the background.
                var hlsRead by remember { mutableIntStateOf(0) }
                LaunchedEffect(firstFrame, (quickList + known).count { it.isPlaylist() }) {
                    if (!firstFrame) return@LaunchedEffect
                    delay(8000)
                    val urls = (quickList + known + slowTv[p.key].orEmpty()).filter { it.isPlaylist() && it.stream.url != now?.url }.mapNotNull { it.stream.url }.distinct()
                    if (urls.isNotEmpty()) { HlsTop.read(urls); hlsRead++ }
                }
                val tvGroupsNow by produceState(emptyMap<String, List<StreamItem>>(), quickList, known, slowTv[p.key], hlsRead) {
                    value = withContext(Dispatchers.Default) {
                        runCatching { vm.tvGroups(vm.filtered((quickList + known + slowTv[p.key].orEmpty()).distinctBy { it.stream.url }).list) }.getOrDefault(emptyMap())
                    }
                }
                // TV 0.8.3: a plain quick fade (the springy zoom made the stick stutter as it opened).
                AnimatedVisibility(tvQ, Modifier.align(Alignment.TopEnd).padding(top = 70.dp, end = 40.dp),
                    enter = fadeIn(tween(120)), exit = fadeOut(tween(100))) {
                    // TV 0.9.4: the playing streaming playlist's own levels (Hotstar / Netflix / Prime: 1080p, 720p, 480p…).
                    val vgTv = tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_VIDEO && it.length > 1 }
                    val ladderTv = vgTv?.let { g -> (0 until g.length).map { g.getTrackFormat(it).height }.filter { it > 0 }.distinct().sortedDescending() }.orEmpty()
                    val playingHTv = tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_VIDEO && it.isSelected }?.let { g ->
                        (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let { g.getTrackFormat(it).height } } ?: 0
                    TvQualityBubble(tvGroupsNow, now?.url, upgradeReady = tvUp != null, ladder = ladderTv, playingH = playingHTv, chosen = tvChosen,
                        onAuto = { tvChosen = "Auto"; tvQ = false; controls = false; ActLog.add("PLAY", "TV quality: Auto (same stream)") },
                        onVariant = { h ->
                            val g = vgTv
                            if (g != null && ladderTv.size > 1) {
                                player.trackSelectionParameters = if (h == null) player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO).build()
                                    else player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                                        .setOverrideForType(androidx.media3.common.TrackSelectionOverride(g.mediaTrackGroup, (0 until g.length).filter { g.getTrackFormat(it).height == h })).build()
                                ActLog.add("PLAY", "TV quality: ${h?.let { "${it}p (this stream's level)" } ?: "Auto"}")
                                tvChosen = h?.let { if (it >= 1440) "4K" else if (it >= 980) "1080p" else if (it >= 620) "720p" else "480p" } ?: "Auto"
                            } else if (h == null) tvChosen = "Auto"
                            if (h != null) { tvQ = false; controls = false }
                        }, onClose = { tvQ = false; controls = true; tvZone = "top" }, onPick = { q, st ->
                        tvQ = false; controls = false
                        tvChosen = q
                        if (st.stream.url == now?.url) return@TvQualityBubble
                        if (st.stream.url == tvUp?.stream?.url) tvUp = null
                        fadeTo(st, "$q · same moment", why = "TV quality $q")
                    })
                }
            }
            // TV ❯ More: a compact StreamX bubble with the phone player's other buttons (the remote moves inside it).
            if (BuildConfig.IS_TV) {
                val mc = btnCenters["more"]
                val bw = constraints.maxWidth.toFloat().coerceAtLeast(1f); val bh = constraints.maxHeight.toFloat().coerceAtLeast(1f)
                val mo = androidx.compose.ui.graphics.TransformOrigin(((mc?.x ?: bw * 0.12f) / bw).coerceIn(0f, 1f), ((mc?.y ?: bh * 0.9f) / bh).coerceIn(0f, 1f))
                AnimatedVisibility(more && controls && firstFrame && !inPip, Modifier.fillMaxSize(),
                    enter = scaleIn(spring(dampingRatio = 0.8f, stiffness = 420f), initialScale = 0.1f, transformOrigin = mo) + fadeIn(tween(140)),
                    exit = scaleOut(tween(180), targetScale = 0.1f, transformOrigin = mo) + fadeOut(tween(160))) {
                    val shape = RoundedCornerShape(24.dp)
                    val first = remember { FocusRequester() }
                    LaunchedEffect(Unit) { repeat(8) { delay(60); runCatching { first.requestFocus() } } }
                    fun pick(block: () -> Unit) { more = false; block(); if (panel != null) panelFromMore = true }
                    Box(Modifier.fillMaxSize()) {
                        Column(Modifier.align(Alignment.BottomStart).padding(start = 40.dp, bottom = 92.dp).widthIn(max = 420.dp)
                            .shadow(26.dp, shape, ambientColor = Color.Black, spotColor = Color.Black).clip(shape).background(Color(0xF5111216)).border(1.dp, Color(0x52E50914), shape).padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("More", Modifier.weight(1f), fontSize = 17.sp, fontWeight = FontWeight.Bold)
                                Box(Modifier.size(32.dp).clip(CircleShape).background(Color(0x9E14141A)).border(1.dp, Color(0x8CE50914), CircleShape), Alignment.Center) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Close", Modifier.size(17.dp)) }
                            }
                            val items = buildList<Triple<ImageVector, String, () -> Unit>> {
                                add(Triple(Icons.Default.CloudQueue, "Sources") { pick { panel = "sources" } })
                                add(Triple(Icons.Default.Speed, "Speed · ${speed.let { if (it % 1f == 0f) it.toInt().toString() else it.toString() }}x") { pick { panel = "speed" } })
                                add(Triple(Icons.Default.Bedtime, if (sleepAt != null || sleepEnd) "Sleep on" else "Sleep timer") { pick { panel = "sleep" } })
                                if (!BuildConfig.IS_TV) add(Triple(Icons.Default.ZoomOutMap, if (freeZoom) "Free zoom: on" else "Free zoom: off") {
                                    poke++; freeZoom = !freeZoom; fz = 1f; fzX = 0f; fzY = 0f; vm.setPlayerPref("freeZoom", if (freeZoom) "yes" else "no")
                                    aspectLabel = if (freeZoom) "Free zoom: pinch anywhere, drag to move" else "Free zoom off: pinch to fill"
                                })
                                add(Triple(Icons.Default.GraphicEq, "Sound") { pick { panel = "sound" } })
                                add(Triple(Icons.Default.Groups, "Watch together") { pick { panel = "together" } })
                                if (type == "series" && episodes.isNotEmpty()) add(Triple(Icons.Default.VideoLibrary, "Episodes") { pick { showEpisodes = true; controls = false } })
                                if (nextEp != null) add(Triple(Icons.Default.SkipNext, "Next episode") { pick { playNext() } })
                                if (type != "series") add(Triple(Icons.Default.SkipNext, "Next title") { pick { tvNext() } })
                                add(Triple(Icons.Default.OpenInNew, "Other player") { pick { pauseNow(); now?.let { openExternal(ctx, it.url, p.title) } } })
                                add(Triple(Icons.Outlined.Info, "Info") { pick { infoManual = true; showInfo = true; controls = false } })
                            }
                            items.chunked(2).forEachIndexed { r, row ->
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    row.forEachIndexed { c, (ic, label, act) ->
                                        TvTile(ic, label, if (r == 0 && c == 0) Modifier.focusRequester(first) else Modifier, act)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Seek bubble (controls hidden): « 30s / 30s » that adds up while you keep pressing.
            // The side and text stay those of the last skip while it fades (it used to flip to the other side for a moment).
            var lastBubble by remember { mutableStateOf(true to 30) }
            bubble?.let { if (it != lastBubble) lastBubble = it }
            AnimatedVisibility(bubble != null, Modifier.align(if ((bubble ?: lastBubble).first) Alignment.CenterEnd else Alignment.CenterStart).padding(horizontal = side),
                enter = fadeIn(tween(120)) + androidx.compose.animation.scaleIn(tween(160), initialScale = 0.85f), exit = fadeOut(tween(260))) {
                val b = bubble ?: lastBubble
                Column(
                    Modifier.size(132.dp).clip(CircleShape).background(Color(0x66000000)).border(1.dp, Color(0x33FFFFFF), CircleShape),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                ) {
                    Icon(if (b.first) Icons.Default.FastForward else Icons.Default.FastRewind, null, Modifier.size(34.dp))
                    Text("${b.second}s", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text(fmtTime(pos), fontSize = 12.sp, color = Color(0xFFC9CED9))
                }
            }

            if (locked && controls) {
                Box((if (surf) Modifier.align(Alignment.CenterStart).padding(start = (side - 8.dp).coerceAtLeast(6.dp)) else Modifier.align(Alignment.TopEnd).padding(top = topY, end = topEnd)).size(44.dp).clip(CircleShape).background(Color(0x99000000))
                    .focusRing(CircleShape).clickable { locked = false; poke++ }, Alignment.Center) { Icon(Icons.Default.Lock, "Unlock", Modifier.size(22.dp)) }
                LaunchedEffect(poke) { delay(2500); if (locked) controls = false }
            }

            // Info screen while paused. 0.9.8 (wt2): completely off while in a room.
            AnimatedVisibility(
                showInfo && !(Feature.wt2 && roomCode != null), Modifier.fillMaxSize(),
                enter = fadeIn(tween(450)) + androidx.compose.animation.scaleIn(tween(450), initialScale = 1.03f),
                exit = fadeOut(tween(380)) + androidx.compose.animation.scaleOut(tween(380), targetScale = 1.06f),
            ) {
                val m = meta
                // Tap anywhere: the info softly blurs, grows and fades away (no click ripple).
                val infoBlur by transition.animateDp(transitionSpec = { tween(380) }, label = "infoBlur") {
                    if (it == androidx.compose.animation.EnterExitState.Visible) 0.dp else 14.dp
                }
                Box(Modifier.fillMaxSize().blur(infoBlur).background(Brush.horizontalGradient(0f to Color(0xF2000000), 0.6f to Color(0xAA000000), 1f to Color(0x22000000)))
                    .pointerInput(Unit) { detectTapGestures { showInfo = false } }) {
                    Column(Modifier.align(Alignment.CenterStart).fillMaxWidth(0.55f).padding(start = side)) {
                        Text("You're watching", fontSize = 15.sp, color = Color(0xFFB6BDCC))
                        if (m != null && logoOf(m) != null) AsyncImage(logoOf(m), m.name, Modifier.padding(vertical = 10.dp).height(70.dp), contentScale = ContentScale.Fit, alignment = Alignment.CenterStart)
                        else Text(m?.name ?: p.title, fontSize = 30.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 8.dp))
                        if (type == "series") Text(p.title.removePrefix(m?.name ?: "").trim(), fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                        m?.let { mm ->
                            Text(listOfNotNull(mm.releaseInfo, mm.runtime, mm.imdbRating?.let { "IMDb $it" }).joinToString("  •  "), fontSize = 14.sp, color = Color(0xFFC9CEDB), modifier = Modifier.padding(top = 6.dp))
                            mm.genres?.takeIf { it.isNotEmpty() }?.let { Text(it.take(3).joinToString(" · "), fontSize = 14.sp, color = Accent, modifier = Modifier.padding(top = 4.dp)) }
                            val epDesc = mm.videos?.firstOrNull { it.id == p.key }?.let { it.title ?: it.name }
                            Text(mm.description ?: epDesc ?: "", fontSize = 15.sp, lineHeight = 22.sp, color = Color(0xFFE2E5EC), maxLines = 5, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 12.dp))
                        }
                        realVideoLine(tracks)?.let { Text("Video · $it", fontSize = 13.sp, color = Color(0xFFC9CEDB), fontFamily = FontFamily.Monospace, modifier = Modifier.padding(top = 12.dp)) }
                        Text("Tap anywhere to continue", fontSize = 13.sp, color = Color(0xFF8A94A8), modifier = Modifier.padding(top = 16.dp))
                    }
                }
            }

            // ───── Loading screen: dimmed artwork, "Finding stream source" → "Buffering…" ─────
            if (loadingAlpha > 0.01f) {
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = loadingAlpha }.noFocus().clickable(interactionSource = noRipple, indication = null) {}) {
                    AsyncImage(p.image ?: meta?.background ?: meta?.poster, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    Box(Modifier.fillMaxSize().background(Color(0xA6000000)))
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x66000000), 0.5f to Color.Transparent, 1f to Color(0x99000000))))
                    // TV 0.8.4: while it quietly races other links after a failure, the loading screen stays.
                    val f = failure?.takeUnless { BuildConfig.IS_TV && tvAutoFinds < 3 && !firstFrame }
                    if (f == null) {
                        // Finding a source → the cat inspects the poster; buffering → the movie is served under a cloche.
                        val scenePoster = meta?.poster ?: p.image
                        val sceneQuality = when {
                            bestRes >= 2160 -> "4K · SHARP"
                            bestRes >= 1440 -> "1440p · SHARP"
                            bestRes >= 1080 -> "1080p · SHARP"
                            bestRes >= 720 -> "720p · CLEAR"
                            else -> null
                        }
                        // Instant play: no loading scenes — just the artwork for the moment the saved video takes to open
                        // (a small ring only if it takes longer than 1.5 s).
                        // TV: the heartbeat monitor with a real percentage (finding = up to 40 %, loading the video = the rest).
                        if (BuildConfig.IS_TV && !handoff && !(p.instant && !status.startsWith("Finding"))) {
                            val finding = status.startsWith("Finding") || status.startsWith("Quick")
                            val pct = if (finding) (if (sourceTotal > 0) answered * 38 / sourceTotal.coerceAtLeast(1) else 5).coerceIn(3, 39)
                                else (40 + bufProgress * 59).toInt().coerceIn(40, 99)
                            TvMomentLoader(vm, p.key.substringBefore(":"), type, meta?.name ?: p.title.substringBefore("  S"),
                                poster = meta?.poster, fallbackArt = meta?.background ?: p.image, story = meta?.description,
                                stage = when { status.startsWith("Quick") -> "Trying the fastest servers"; finding -> "Finding the best source"; pct < 70 -> "Connecting"; else -> if (BuildConfig.IS_TV) "Getting your stream ready" else "Loading the first minutes" },
                                percent = pct, modifier = Modifier.fillMaxSize())
                        } else if (handoff || (p.instant && !status.startsWith("Finding"))) {
                            var slow by remember { mutableStateOf(false) }
                            LaunchedEffect(Unit) { delay(if (handoff) 600L else 1500L); slow = true }
                            if (slow) CircularProgressIndicator(Modifier.align(Alignment.Center).size(34.dp), color = Color.White, strokeWidth = 2.5.dp)
                        // Quick play starts in a moment: only the "Serving it fresh" scene (no finding scene first).
                        // Playing from all addons: finding → serving, as before.
                        } else {
                            // StreamX phone: the StreamX TV style loader, with the trailer playing inside the frame.
                            val finding = status.startsWith("Finding") || status.startsWith("Quick")
                            val pct = if (finding) (if (sourceTotal > 0) answered * 38 / sourceTotal.coerceAtLeast(1) else 5).coerceIn(3, 39)
                                else (40 + bufProgress * 59).toInt().coerceIn(40, 99)
                            XMomentLoader(vm, meta, p.key.substringBefore(":"), type, meta?.name ?: p.title.substringBefore("  S"), meta?.background ?: p.image,
                                stage = when { status.startsWith("Quick") -> "Trying the fastest servers"; finding -> "Finding the best source"; pct < 70 -> "Connecting"; else -> if (BuildConfig.IS_TV) "Getting your stream ready" else "Loading the first minutes" },
                                percent = pct, modifier = Modifier.fillMaxSize())
                        }
                    } else {
                        Column(Modifier.align(Alignment.Center).padding(horizontal = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(Public.say(f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                            Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                LoadBtn("Find another source", true, Modifier.focusRequester(failFocus)) { findRequest = if (findRequest < 1) 2 else findRequest + 1 }
                                LoadBtn("Choose source", false) { failure = null; panel = "sources"; status = "Buffering…" }
                            }
                        }
                    }
                    Box(
                        Modifier.align(Alignment.TopEnd).padding(top = 20.dp, end = topEnd - 14.dp).size(50.dp).focusRequester(loadBackFr).clip(CircleShape).background(Color(0x80000000)).focusRing(CircleShape).clickable { onBack() },
                        Alignment.Center,
                    ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", Modifier.size(22.dp)) }
                    // Sources: top-left, a little down from the edge so the thumb reaches it.
                    Box(
                        Modifier.align(Alignment.TopStart).padding(start = 30.dp, top = 74.dp).size(44.dp).focusRequester(loadSrcFr)
                            .shadow(10.dp, CircleShape, ambientColor = Color.Black, spotColor = Color.Black)
                            .background(Color(0x8C101014), CircleShape).border(1.dp, Color(0x24FFFFFF), CircleShape)
                            .focusRing(CircleShape)
                            .clickable(interactionSource = noRipple, indication = null) { panel = "sources" },
                        Alignment.Center,
                    ) { Icon(Icons.Default.KeyboardArrowDown, "Sources", Modifier.size(20.dp), tint = Color.White) }
                }
            }

            // ───── Quality menu (Auto / Full HD / Mid HD / Low) ─────
            LaunchedEffect(controls) { if (!controls) qualityMenu = false }
            // The menu's rows are worked out in the background as soon as the links are known (sorting every link by
            // language and quality took seconds on the main thread, so the menu appeared late after a tap).
            val picOrder = remember(vm.texts.collectAsStateWithLifecycle().value["picPref"], vm.texts.value["picMatch"]) { PicturePref.order(vm) }
            val slowNow by SlowAddons.links.collectAsStateWithLifecycle()
            val qCols by produceState<List<Pair<String, List<Pair<String, List<StreamItem>>>>>>(emptyList(), quickList, known, hdReady, slowNow[p.key], picOrder, qualityMenu) {
                value = withContext(Dispatchers.Default) { runCatching {
                    // Every link that can still play is listed (links whose server had a bad moment come last instead of
                    // vanishing: Netflix / Hotstar showed in Sources but not here), and the one playing is always in it.
                    val playingNow = now?.url?.let { u -> (quickList + known).firstOrNull { it.stream.url == u } }
                    val all = (vm.filtered((quickList + known + hdReady.values.flatten() + slowNow[p.key].orEmpty()).distinctBy { it.stream.url }).list
                        .filter { !Ranker.isDead(it) && !it.unplayableHere() && !it.slowMp4() } + listOfNotNull(playingNow)).distinctBy { it.stream.url }
                        .sortedBy { if (HostStats.penalty(it.stream.url.orEmpty()) > 0 || Ranker.keepsFailing(it)) 1 else 0 }
                    fun col(lo: Int, hi: Int) = all.filter { it.effectiveRes() in lo until hi }
                        .groupBy { if (it.isPlaylist()) "Instant" else VisualTags.primary(it) }.toList()
                        .sortedBy { (g, _) -> if (g == "Instant") -1 else picOrder.indexOf(g).let { i -> if (i < 0) 99 else i } }
                        .map { (g, l) -> g to l.sortedWith(compareBy<StreamItem>({ vm.langRank(it) }, { -Ranker.score(it) })).take(if (vm.pluginMode() || !BuildConfig.IS_TV) 60 else 4) }
                    (if (vm.pluginMode() || !BuildConfig.IS_TV) listOf("Auto" to col(0, 1)) else emptyList()) +
                        listOf("4K" to col(1440, 100_000), "1080p" to col(1080, 1440), "720p" to col(700, 1080))
                }.getOrDefault(emptyList()) }
            }
            // Opening the menu with few links known: every source is asked now (in plugin mode a title started from the
            // ready player only knew its own link, so the menu stayed empty).
            LaunchedEffect(qualityMenu) {
                if (!qualityMenu || BuildConfig.IS_TV || known.size > 3) return@LaunchedEffect
                runCatching { kotlinx.coroutines.withTimeoutOrNull(25_000) { vm.streamsFlow(type, p.key).collect { (l, _) -> known = (known + vm.filtered(l).list).distinctBy { it.stream.url } } } }
            }
            // The first file of each quality gets its start + index saved (opens in about a second from the menu). On mobile
            // data only the quality playing and the next one up; on Wi-Fi all three. Elite on → only on Wi-Fi.
            // 0.9.7 (dataDiet): only once the Quality sheet was opened for this video, and only a short start of each file.
            var qmOpened by remember(p.key) { mutableStateOf(false) }
            LaunchedEffect(qualityMenu) { if (qualityMenu) qmOpened = true }
            LaunchedEffect(qCols.any { it.second.isNotEmpty() }, firstFrame, p.key, if (Feature.dataDiet) qmOpened else false) {
                if (!firstFrame || BuildConfig.IS_TV || usingVlc || !vm.upgradeAllowed() || qCols.all { it.second.isEmpty() }) return@LaunchedEffect
                if (Feature.dataDiet) { if (!qmOpened) return@LaunchedEffect; delay(1_500) } else delay(20_000)
                val wifi = isOnWifi(ctx)
                val curRes = now?.url?.let { itemFor(it) }?.effectiveRes() ?: 0
                val curCol = when { curRes >= 1440 -> 0; curRes >= 1080 -> 1; else -> 2 }
                qCols.forEachIndexed { i, (title, groups) ->
                    while (buffering) delay(1_000)
                    if (now?.url?.let { itemFor(it) }?.isPlaylist() != true) return@LaunchedEffect
                    if (!wifi && i != curCol && i != curCol - 1) return@forEachIndexed
                    val c = groups.flatMap { it.second }.firstOrNull { !it.isPlaylist() && it.stream.url != now?.url } ?: return@forEachIndexed
                    val u = c.stream.url ?: return@forEachIndexed
                    if (u in tagReady || hdReady.values.flatten().any { it.stream.url == u }) return@forEachIndexed
                    if (saveHdStart(ctx, c, light = Feature.dataDiet)) { tagReady = tagReady + u; PlayTiming.late("Quality menu: $title first file ready") }
                }
            }
            // Instant (already playing) folds away 2 s after the menu opens; tap its header to open it again.
            var instantOpen by remember { mutableStateOf(true) }
            LaunchedEffect(qualityMenu) { if (qualityMenu) { instantOpen = true; delay(2_000); instantOpen = false } }
            val qualityBody: @Composable () -> Unit = {
                // Three columns — 4K | 1080p | 720p — each grouped by picture tag in your picture-preference order
                // (instant streaming playlists first). A red tick = start and index saved (opens in about a second).
                val shape = RoundedCornerShape(20.dp)
                val playing = now?.url
                val curItem = playing?.let { itemFor(it) }
                val onQuick = curItem?.isMovieBox() == true || curItem?.let { vm.isQuick(it) } == true
                val readySet = tagReady + hdReady.values.flatten().mapNotNull { it.stream.url }
                val focusUrl = qCols.flatMap { c -> c.second.flatMap { it.second } }.let { all -> all.firstOrNull { it.stream.url == playing } ?: all.firstOrNull() }?.stream?.url
                val vgNow = tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_VIDEO && it.length > 1 }
                val ladder = vgNow?.let { g -> (0 until g.length).map { g.getTrackFormat(it).height }.filter { it > 0 }.distinct().sortedDescending() }.orEmpty()
                val pinnedH = vgNow?.takeIf { g -> player.trackSelectionParameters.overrides.keys.any { it == g.mediaTrackGroup } }
                    ?.let { g -> (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let { g.getTrackFormat(it).height } }
                // Sources (addon) mode on phones gets the same menu as plugin mode.
                val playingRes = curItem?.effectiveRes() ?: 0
                val fourK = curItem?.takeIf { playingRes >= 1440 } ?: qCols.firstOrNull { it.first == "4K" }?.second?.flatMap { it.second }?.firstOrNull { it.stream.url in readySet }
                val onBasePl = basePl?.stream?.url != null && basePl?.stream?.url == playing
                // 0.9.70 (from Xstream): what really plays (height and 60 fps) and the tick's colour by the kind of stream.
                val vfNow = tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_VIDEO && it.isSelected }?.let { g -> (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let { g.getTrackFormat(it) } }
                val hNow = vfNow?.takeIf { it.width > 0 }?.let { f -> when { f.width >= 3200 -> 2160; f.width >= 1800 -> 1080; f.width >= 1200 -> 720; else -> f.height } } ?: playingRes
                val sixtyNow = (vfNow?.frameRate ?: 0f) >= 48f || (curItem?.let { VisualTags.video(it).contains("60 fps") } == true)
                val tickColor = remember(curItem?.stream?.url) { qualityTick(curItem, vm) }
                if (!BuildConfig.IS_TV) PhoneQualityBar(qCols, playing, readySet, if (ladder.size > 1) ladder else if (onBasePl) ladder else baseLadder,
                    if (ladder.size > 1) pinnedH else null, fourK = fourK, onBase = !onBasePl && ladder.size <= 1 && basePl != null,
                    playingH = hNow, playing60 = sixtyNow, tick = tickColor, chosen = qChosen, onChosen = { qChosen = it; if (it == "auto") { byHand = false; userPicked = false } },
                    hdrOn = HdrRule.on(vm) && (!Feature.hdrMode || PicturePref.hdrScreen(ctx)),
                    // 0.9.4 (hdrMode): the switch finds and fades to an HDR copy; screens that can't show HDR say so.
                    hdrSub = if (!Feature.hdrMode) null else if (!PicturePref.hdrScreen(ctx)) "This screen can't show HDR" else if (HdrRule.on(vm)) "On — HDR when there's a copy" else "Off — regular picture",
                    hdrEnabled = !Feature.hdrMode || PicturePref.hdrScreen(ctx),
                    onHdr = { on -> vm.setText("hdrOn", if (on) "on" else "off"); ActLog.add("PLAY", "HDR ${if (on) "on" else "off"} (quality menu)")
                        if (Feature.hdrMode) { hdrTapped = true; hdrWant = on; Snack.show(if (on) "HDR on — looking for an HDR copy" else "HDR off — back to the regular picture") }
                        else Snack.show(if (on) "HDR on — HDR copies are offered and played" else "HDR off — no HDR copies") },
                    curLabel = curItem?.let { if (playingRes >= 1440) "4K" else if (playingRes > 0) "${playingRes}p" else null }, onVariant = { h ->
                    // Playing the 4K file (or another file): back to the playlist first, then that quality.
                    if (ladder.size <= 1 && basePl != null && !onBasePl) {
                        wantVariant = h; qualityMenu = false; poke++; upgrade = null
                        switchTo(basePl!!, h?.let { if (it >= 1440) "4K" else "${it}p" } ?: "Auto")
                        return@PhoneQualityBar
                    }
                    val g = vgNow ?: return@PhoneQualityBar
                    player.trackSelectionParameters = if (h == null) player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO).build()
                        else player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                            .setOverrideForType(androidx.media3.common.TrackSelectionOverride(g.mediaTrackGroup, (0 until g.length).filter { g.getTrackFormat(it).height == h })).build()
                    qualityMenu = false; poke++
                }, modifier = Modifier.onFocusChanged {
                    val had = menuHasFocus
                    menuHasFocus = it.hasFocus
                    if (had && !it.hasFocus) qualityMenu = false
                }, onPoke = { poke++ }) { st ->
                    qualityMenu = false; poke++
                    upgrade = null
                    fadeTo(st, VisualTags.quality(st), "Quality menu → ${VisualTags.quality(st)}")
                } else if (vm.pluginMode()) PluginQualityBar(qCols, playing, readySet, if (ladder.size > 1) ladder else if (onBasePl) ladder else baseLadder,
                    if (ladder.size > 1) pinnedH else null, fourK = fourK, onBase = !onBasePl && ladder.size <= 1 && basePl != null,
                    curLabel = curItem?.let { if (playingRes >= 1440) "4K" else if (playingRes > 0) "${playingRes}p" else null }, onVariant = { h ->
                    // Playing the 4K file (or another file): back to the playlist first, then that quality.
                    if (ladder.size <= 1 && basePl != null && !onBasePl) {
                        wantVariant = h; qualityMenu = false; poke++; upgrade = null
                        switchTo(basePl!!, h?.let { if (it >= 1440) "4K" else "${it}p" } ?: "Auto")
                        return@PluginQualityBar
                    }
                    val g = vgNow ?: return@PluginQualityBar
                    player.trackSelectionParameters = if (h == null) player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO).build()
                        else player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                            .setOverrideForType(androidx.media3.common.TrackSelectionOverride(g.mediaTrackGroup, (0 until g.length).filter { g.getTrackFormat(it).height == h })).build()
                    qualityMenu = false; poke++
                }, modifier = Modifier.onFocusChanged {
                    val had = menuHasFocus
                    menuHasFocus = it.hasFocus
                    if (had && !it.hasFocus) qualityMenu = false
                }, onPoke = { poke++ }) { st ->
                    qualityMenu = false; poke++
                    upgrade = null
                    fadeTo(st, VisualTags.quality(st), "Quality menu → ${VisualTags.quality(st)}")
                } else Row(
                    Modifier.widthIn(max = 660.dp).heightIn(max = 330.dp).clip(shape).background(Color(0xF0141418)).border(1.dp, Color(0x1FFFFFFF), shape)
                        .onFocusChanged {
                            val had = menuHasFocus
                            menuHasFocus = it.hasFocus
                            if (had && !it.hasFocus) qualityMenu = false
                        }
                        .padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (qCols.all { it.second.isEmpty() }) Text("Finding qualities…", Modifier.padding(16.dp), fontSize = 13.sp, color = Color(0xFF9AA3B5))
                    else qCols.forEach { (title, groups) ->
                        Column(Modifier.width(200.dp).clip(RoundedCornerShape(14.dp)).background(Color(0x08FFFFFF)).verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(8.dp)) {
                            Row(Modifier.padding(start = 4.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(title, Modifier.weight(1f), fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                Text("${groups.sumOf { it.second.size }}", fontSize = 11.sp, color = Color(0xFF8A94A8))
                            }
                            if (groups.isEmpty()) Text("Not available", Modifier.padding(4.dp), fontSize = 12.sp, color = Color(0xFF6E7687))
                            groups.forEach { (tag, files) ->
                                val inst = tag == "Instant"
                                Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp).clip(RoundedCornerShape(6.dp))
                                    .then(if (inst) Modifier.clickable { instantOpen = !instantOpen; poke++ } else Modifier).padding(start = 4.dp, end = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Text(tag.uppercase(), Modifier.weight(1f), fontSize = 10.sp, fontWeight = FontWeight.Bold,
                                        color = if (inst) Color(0xFFFFB3B8) else Color(0xFF8A94A8), letterSpacing = 0.8.sp)
                                    if (inst) {
                                        val rot by androidx.compose.animation.core.animateFloatAsState(if (instantOpen) 0f else -90f, tween(300), label = "instChev")
                                        Text("${files.size}", fontSize = 10.sp, color = Color(0xFF8A94A8))
                                        Icon(Icons.Default.KeyboardArrowDown, if (instantOpen) "Fold" else "Open", Modifier.size(14.dp).graphicsLayer { rotationZ = rot }, tint = Color(0xFFFFB3B8))
                                    }
                                }
                                AnimatedVisibility(!inst || instantOpen,
                                    enter = androidx.compose.animation.expandVertically(tween(380)) + fadeIn(tween(300)),
                                    exit = androidx.compose.animation.shrinkVertically(tween(420)) + fadeOut(tween(260))) {
                                Column {
                                files.forEach { st ->
                                    val on = st.stream.url == playing
                                    val ready = st.stream.url in readySet || st.isPlaylist()
                                    Column(
                                        Modifier.padding(bottom = 5.dp).fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                            .background(if (on) Color(0x26E50914) else Color(0x0DFFFFFF))
                                            .border(1.dp, if (on) Color(0xCCE50914) else Color(0x12FFFFFF), RoundedCornerShape(10.dp))
                                            .then(if (st.stream.url == focusUrl) Modifier.focusRequester(qualityFocus) else Modifier)
                                            .focusFill().clickable(enabled = BuildConfig.IS_TV || !on) { if (on) return@clickable;
                                                qualityMenu = false; poke++
                                                if (onQuick && !st.isMovieBox()) { upgradedFrom = curItem; upgradedUrl = st.stream.url }
                                                upgrade = null
                                                fadeTo(st, VisualTags.quality(st), "Quality menu → ${VisualTags.quality(st)}")
                                            }
                                            .padding(horizontal = 9.dp, vertical = 7.dp),
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text((if (st.isPlaylist()) listOf("Instant") else VisualTags.video(st).ifEmpty { listOf(VisualTags.primary(st)) }).joinToString(" · "),
                                                Modifier.weight(1f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            if (on) Icon(Icons.Default.Check, null, Modifier.size(15.dp), tint = Color(0xFFFF3B47))
                                            else if (ready) Icon(Icons.Default.Check, "Ready", Modifier.size(14.dp), tint = Color(0x99FF3B47))
                                        }
                                        Text(listOfNotNull(VisualTags.audio(st), VisualTags.size(st), st.languagesOrOriginal().joinToString(" + ") { langLabel(it) }).joinToString(" · "),
                                            fontSize = 10.5.sp, color = Color(0xFF9AA3B5), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                }
                                }
                            }
                        }
                    }
                }
            }
            if (surf) SurfPop(qualityMenu && controls, btnRects["quality"], 236.dp, onClose = { qualityMenu = false; poke++ }, maxHeight = 340.dp) { Box(Modifier.padding(top = 4.dp, bottom = 18.dp)) { qualityBody() } }
            else AnimatedVisibility(
                qualityMenu && controls, Modifier.align(Alignment.TopEnd).padding(top = topY + 40.dp, end = topEnd + 40.dp),
                enter = fadeIn(tween(160)) + androidx.compose.animation.scaleIn(spring(dampingRatio = 0.75f, stiffness = 500f), initialScale = 0.9f,
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f)),
                exit = fadeOut(tween(140)) + androidx.compose.animation.scaleOut(tween(140), targetScale = 0.95f),
            ) { qualityBody() }

            // Episodes and Watch Next grow out of their buttons too (a bubble), then settle.
            val bw = constraints.maxWidth.toFloat().coerceAtLeast(1f); val bh = constraints.maxHeight.toFloat().coerceAtLeast(1f)
            fun originOf(k: String) = btnCenters[k]?.let { androidx.compose.ui.graphics.TransformOrigin((it.x / bw).coerceIn(0f, 1f), (it.y / bh).coerceIn(0f, 1f)) }
                ?: androidx.compose.ui.graphics.TransformOrigin(0.5f, 0.9f)
            val epScale by animateFloatAsState(if (showEpisodes) 1f else 0.08f, if (showEpisodes) spring(dampingRatio = 0.8f, stiffness = 380f) else tween(220), label = "epB")
            // ───── Episodes (series): premium pop-up grouped by season ─────
            var epMenu by remember { mutableStateOf<Video?>(null) }
            if (surf) SurfEpisodes(showEpisodes, btnRects["episodes"], episodes, p.key, meta?.name.orEmpty(),
                { id -> (vm.progress.value.firstOrNull { it.key == id } ?: vm.epProgress.value[id])?.let { s -> if (s.durationMs > 0) (s.positionMs.toFloat() / s.durationMs).coerceIn(0f, 1f) else null } },
                onClose = { showEpisodes = false }) { ep -> showEpisodes = false; if (ep.id != p.key) playEpisode(ep) }
            else Box(Modifier.fillMaxSize().graphicsLayer { if (!BuildConfig.IS_TV) { scaleX = epScale; scaleY = epScale; transformOrigin = originOf("episodes") } }) {
            EpisodesPopup(
                visible = showEpisodes, episodes = episodes, currentId = p.key, showName = meta?.name ?: "",
                maxW = screenW, maxH = screenH, onClose = { showEpisodes = false },
                onMenu = { epMenu = it }, menuOpen = epMenu != null,
                watched = { id -> (vm.progress.value.firstOrNull { it.key == id } ?: vm.epProgress.value[id])?.let { s -> if (s.durationMs > 0) (s.positionMs.toFloat() / s.durationMs).coerceIn(0f, 1f) else null } },
            ) { ep -> showEpisodes = false; if (ep.id != p.key) playEpisode(ep) }
            }
            // TV 0.9.10: hold OK on an episode: Play / Play manually / Download / Mark watched / unwatched.
            epMenu?.let { ep ->
                val doneSet by vm.doneKeys.collectAsState()
                val f = (vm.progress.value.firstOrNull { it.key == ep.id } ?: vm.epProgress.value[ep.id])?.let { s -> if (s.durationMs > 0) s.positionMs.toFloat() / s.durationMs else 0f } ?: 0f
                TvEpisodeMenu(ep, meta?.name ?: "", watched = ep.id in doneSet || f >= 0.95f, started = f > 0.01f, onDismiss = { epMenu = null },
                    onPlay = { showEpisodes = false; if (ep.id != p.key) playEpisode(ep) },
                    onManual = { val m = meta; if (m != null) { showEpisodes = false; TvEpNav.manual?.invoke(m, ep.id) } },
                    onDownload = { meta?.let { m -> tvDownloadEp(vm, ctx, scope, m, ep) } },
                    onMark = { on -> vm.setEpWatched(ep.id, on); Snack.show(if (on) "Marked watched" else "Marked unwatched") })
            }

            // ───── Watch Next: the next episodes and titles like this one ─────
            if (BuildConfig.IS_TV) SideEffect {
                tvPlayTitle = { m ->
                    // TV 0.9.14: like the phone — the picked title gets ready in the corner while this one keeps playing.
                    scope.launch {
                        if (m.type == "series") {
                            val full = vm.fullMeta(m) ?: m
                            val first = full.videos.orEmpty().filter { (it.season ?: 0) > 0 && it.episode != null }
                                .sortedWith(compareBy({ it.season }, { it.episode })).firstOrNull()
                            if (first == null) { Snack.show("No episodes found for ${m.name}"); return@launch }
                            wnBegin(WnLoad(first.id, "${full.name}  S${first.season}E${first.episode}", first.thumbnail ?: full.background ?: full.poster, full.poster ?: full.background, full.name, "series", full))
                        } else wnBegin(WnLoad(m.id, m.name, m.background ?: m.poster, m.poster ?: m.background, m.name, "movie", m))
                    }
                }
            }
            val wnP = if (wnDrag >= 0f) wnDrag else wnAnim.value
            Box(Modifier.fillMaxSize().graphicsLayer {
                // Phones: the sheet slides up from the bottom, following the finger while it is dragged.
                if (!BuildConfig.IS_TV) { translationY = (1f - wnP) * bh; alpha = (wnP * 1.6f).coerceAtMost(1f) }
            }) {
            WatchNextOverlay(
                vm, watchNext || wnP > 0.001f, meta, type, p.key, episodes, onClose = { watchNext = false },
                onEpisode = { ep -> watchNext = false; playEpisode(ep) },
                onDrag = { dy, h ->
                    val cur = if (wnDrag >= 0f) wnDrag else wnAnim.value
                    wnDrag = (cur - dy / (h * 0.55f)).coerceIn(0f, 1f)
                },
                onDragEnd = { vel ->
                    // Let go below 70 % (or flick down) and it closes; otherwise it springs back open.
                    val pNow = wnDrag.coerceAtLeast(0f)
                    val close = pNow < 0.7f || vel > 1200f
                    scope.launch {
                        wnAnim.snapTo(pNow); wnDrag = -1f
                        if (close) { watchNext = false; wnAnim.animateTo(0f, tween(220)) }
                        else wnAnim.animateTo(1f, spring(dampingRatio = 0.86f, stiffness = 420f))
                    }
                },
                dragging = { wnDrag >= 0f },
            ) { m ->
                watchNext = false
                // Watch next: the film keeps playing; the picked title gets ready in the corner (poster, "Playing now"
                // and a ring running down), then takes over the moment it can play.
                scope.launch {
                    if (m.type == "series") {
                        val full = vm.fullMeta(m) ?: m
                        val first = full.videos.orEmpty().filter { (it.season ?: 0) > 0 && it.episode != null }
                            .sortedWith(compareBy({ it.season }, { it.episode })).firstOrNull()
                        if (first == null) { Snack.show("No episodes found for ${m.name}"); return@launch }
                        wnBegin(WnLoad(first.id, "${full.name}  S${first.season}E${first.episode}", first.thumbnail ?: full.background ?: full.poster, full.poster ?: full.background, full.name, "series", full))
                    } else wnBegin(WnLoad(m.id, m.name, m.background ?: m.poster, m.poster ?: m.background, m.name, "movie", m))
                }
            }
            }

            // ───── Side panels slide in from the right ─────
            LaunchedEffect(panel) { panel?.let { lastPanel = it } }
            // Audio & Subtitles: Bubble (grows out of its button, default), Today's layout or Compact (Settings › Player).
            val avLayout = opt("avLayout").ifBlank { "bubble" }
            val whichNow = panel ?: lastPanel
            // Bubble style (default): every panel grows out of the button that opened it; Audio & Subtitles is the big one.
            val bubbleAll = avLayout == "bubble" || BuildConfig.IS_TV
            val bubble = bubbleAll
            val compact = whichNow == "avsubs" && avLayout == "compact" && !BuildConfig.IS_TV
            val wPx = constraints.maxWidth.toFloat().coerceAtLeast(1f); val hPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)
            val from = btnCenters[whichNow.orEmpty()] ?: btnCenters["more"] ?: avBtnCenter
            val origin = androidx.compose.ui.graphics.TransformOrigin(
                ((from?.x ?: wPx * 0.3f) / wPx).coerceIn(0f, 1f), ((from?.y ?: hPx * 0.9f) / hPx).coerceIn(0f, 1f))
            val panelAlpha by animateFloatAsState(if (subPreview) 0f else 1f, tween(220), label = "panelAlpha")
            if (!surf) AnimatedVisibility(panel != null, Modifier.fillMaxSize().graphicsLayer { alpha = panelAlpha }, enter = fadeIn(tween(200)), exit = fadeOut(tween(200))) {
                // Audio & Subtitles closes only with its back button; the other panels also with a tap outside.
                Box(Modifier.fillMaxSize().background(Color(0x66000000)).noFocus().clickable(interactionSource = noRipple, indication = null) { if (whichNow != "avsubs" || BuildConfig.IS_TV) panel = null })
            }
            val panelBody: @Composable ColumnScope.() -> Unit = {
                val which = panel ?: lastPanel

                    Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            when (which) { "subs" -> "Subtitles"; "audio" -> "Audio"; "avsubs" -> "Audio & Subtitles"; "speed" -> "Playback speed"; "sleep" -> "Sleep timer"; "sound" -> "Sound"; "together" -> "Watch together"; "devsources" -> "Dev sources"; else -> "Sources" },
                            Modifier.weight(1f), fontSize = 20.sp, fontWeight = FontWeight.Bold,
                        )
                        // Back: a glass circle with the StreamX red edge.
                        if (!BuildConfig.IS_TV && !surf) Box(
                            Modifier.size(38.dp).shadow(12.dp, CircleShape, ambientColor = Color(0x99E50914), spotColor = Color(0x99E50914))
                                .clip(CircleShape).background(Color(0x9E14141A)).border(1.dp, Color(0x8CE50914), CircleShape)
                                .clickable { panel = null },
                            Alignment.Center,
                        ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Close", Modifier.size(19.dp)) }
                    }
                    val audioContent: @Composable ColumnScope.() -> Unit = {
                        if (usingVlc) vlc?.let { v -> VlcTrackList(v, audio = true, tick = vlcTick) }
                        else {
                            // Every version of this title by language (same provider as what plays; MovieBox: every dub).
                            val cur = now?.url?.let { itemFor(it) }
                            val groups = remember(known, quickList, now) {
                                val pool = (known + quickList).distinctBy { it.stream.url }
                                    // 0.9.48 (phone): every source's languages, this source's own copies first.
                                    .filter { cur == null || !BuildConfig.IS_TV && !SrcOrder.weak(it) || it.addonName == cur.addonName || (cur.isMovieBox() && it.isMovieBox()) }
                                val curRes = cur?.effectiveRes() ?: 0
                                // Per language: the link it last played from, then streaming playlists (MovieBox .mpd — start at
                                // once), working servers, the quality closest to now. (Hindi → Original → Hindi = the same Hindi.)
                                pool.flatMap { s -> (if (BuildConfig.IS_TV) s.languagesOrOriginal() else versionLangs(s)).map { it to s } }.groupBy({ it.first }, { it.second })
                                    .mapValues { (lang, l) -> l.filter { "${it.stream.url}|$lang" !in lacksLang }.sortedWith(compareBy<StreamItem>(
                                        { if (it.stream.url == urlByLang[lang]) 0 else 1 }, { if (Ranker.isDead(it) || Ranker.keepsFailing(it)) 1 else 0 },
                                        { if (BuildConfig.IS_TV) 0 else if (Ranker.score(it) < 0) 9 else MultiAsk.favRank(it) },
                                        { if (BuildConfig.IS_TV || cur == null || it.addonName == cur.addonName) 0 else 1 + SrcOrder.tier(it) },
                                        { if (it.isPlaylist()) 0 else 1 }, { if (!BuildConfig.IS_TV || it.languagesOrOriginal().size == 1) 0 else 1 },
                                        { kotlin.math.abs(it.effectiveRes() - curRes) })).take(3) }
                            }
                            val order = (listOfNotNull(LangPick.current) + vm.qsLangs()).distinct()
                            AudioByLanguage(
                                tracks, player, order, groups, now?.url, cur?.languagesOrOriginal().orEmpty(), LangAhead.saved, panelFocus,
                                onTrack = { code -> vm.setPlayerPref("audio", code); langName(code)?.let { vm.setTitleLang(p.key, it) } },
                                orig = if (BuildConfig.IS_TV) null else OrigLang.name() ?: "original", waiting = langWait, onMissing = { l -> panel = null; langWait = l },
                            ) { lang, v -> panel = null; langAsked = lang; vm.setTitleLang(p.key, lang); fadeTo(v, langLabel(lang), "Audio → ${langLabel(lang)}") }
                        }
                    }
                    CompositionLocalProvider(LocalFirstFocus provides panelFocus) {
                    when (which) {
                        "subs" -> SubsPanel(
                            vm, type, p.key, loaded = now?.subs.orEmpty(),
                            tracks = {
                                if (usingVlc) vlc?.let { v -> VlcTrackList(v, audio = false, tick = vlcTick) }
                                else TrackList(tracks, C.TRACK_TYPE_TEXT, player, allowOff = true, offOverride = ext != null) { lang -> vm.setPlayerPref("subs", lang); ext = null }
                            },
                        ) { sub -> addOnlineSub(sub) }
                        "audio" -> audioContent()
                        "avsubs" -> {
                            val audioCol: @Composable () -> Unit = {
                            Column(Modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                                if (!surf) SubSection("Audio")
                                audioContent()
                                // Sound: Audio boost and Night mode (remembered).
                                if (!BuildConfig.IS_TV) {
                                    Text("Sound", Modifier.padding(top = 14.dp, bottom = 4.dp), fontSize = 13.sp, color = Color(0xFF8A94A8))
                                    SoundToggle("Audio boost", "Up to ~2× louder on phone speakers", boost) { boost = it; vm.setPlayerPref("boost", if (it) "yes" else "") }
                                    SoundToggle("Night mode", "Softer loud scenes, clearer dialogue", night) { night = it; vm.setPlayerPref("night", if (it) "yes" else "") }
                                    // Two pairs of earbuds: apps can't do it, the phone can (Dual Audio / Audio sharing / Auracast).
                                    val sctx = LocalContext.current
                                    Text("Share audio with a second pair of earbuds  ›", Modifier.padding(top = 10.dp).clip(RoundedCornerShape(12.dp))
                                        .background(Color(0x14FFFFFF)).clickable { ShareAudio.open(sctx) }.padding(horizontal = 12.dp, vertical = 10.dp),
                                        fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                            }
                            val subsCol: @Composable () -> Unit = {
                                CompositionLocalProvider(LocalFirstFocus provides null) {
                                    SubtitlesColumn(
                                        vm, type, p.key, loaded = now?.subs.orEmpty(), activeUrl = ext?.sub?.url,
                                        hasInside = tracks.groups.any { it.type == C.TRACK_TYPE_TEXT },
                                        tracks = {
                                            if (usingVlc) vlc?.let { v -> VlcTrackList(v, audio = false, tick = vlcTick) }
                                            else TrackList(tracks, C.TRACK_TYPE_TEXT, player, allowOff = true, offOverride = ext != null) { lang -> vm.setPlayerPref("subs", lang); ext = null }
                                        },
                                        scroll = !compact,
                                        exo = if (usingVlc) null else tracks to player,
                                        onInside = { lang -> subsByHand = true; if (lang == "off") vm.setPlayerPref("subs", "") ; ext = null }, syncNote = syncNote,
                                    ) { sub -> addOnlineSub(sub) }
                                }
                            }
                            val styleCol: @Composable () -> Unit = {
                                CompositionLocalProvider(LocalFirstFocus provides null) {
                                    SubStyleColumn(vm, subOffsetMs, ext != null, { subOffsetMs = it; manualSync = true }, { subPreview = it }, scroll = !compact,
                                        onSyncNow = { manualSync = false; syncNote = "Auto sync: checking…"; syncNow(); syncTick++ }, onAuto = { on -> if (on) { manualSync = false; syncTick++ } }, syncNote = syncNote)
                                }
                            }
                            if (surf) {
                                // Surf UI: one compact panel with three tabs; every option is still there.
                                var avTab by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }
                                SurfTabs(listOf("Audio", "Subtitles", "Style"), avTab) { avTab = it }
                                Box(Modifier.fillMaxWidth().padding(top = 10.dp).weight(1f, fill = false).height(252.dp)) { when (avTab) { 0 -> audioCol(); 1 -> subsCol(); else -> styleCol() } }
                            } else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) { Row(Modifier.fillMaxHeight().widthIn(max = 1040.dp).fillMaxWidth().padding(horizontal = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                            // Audio | Subtitles | Style — three equal columns with the same gap, centred; the remote moves
                            // between them with ◀ ▶.
                            Column(Modifier.weight(1f).fillMaxHeight()) { audioCol() }
                            if (compact) Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(androidx.compose.foundation.rememberScrollState())) { subsCol(); styleCol() }
                            else {
                                Column(Modifier.weight(1f).fillMaxHeight()) { subsCol() }
                                Column(Modifier.weight(1f).fillMaxHeight()) { styleCol() }
                            }
                        } }
                        }
                        "speed" -> OptionList(listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f).map { "${it}x" to (speed == it) }) { i ->
                            speed = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)[i]; setRate(speed); panel = null
                        }
                        "sleep" -> {
                            val mins = listOf(0, 15, 30, 45, 60)
                            val cur = sleepAt?.let { ((it - SystemClock.elapsedRealtime()) / 60_000L).toInt() }
                            OptionList(mins.map { m -> (if (m == 0) "Off" else "$m minutes") to (if (m == 0) sleepAt == null && !sleepEnd else false) } +
                                listOf("End of this video" to sleepEnd)) { i ->
                                if (i < mins.size) {
                                    sleepEnd = false
                                    sleepAt = if (mins[i] == 0) null else SystemClock.elapsedRealtime() + mins[i] * 60_000L
                                    Snack.show(if (mins[i] == 0) "Sleep timer off" else "Pausing in ${mins[i]} minutes (the sound fades out first)")
                                } else { sleepAt = null; sleepEnd = true; Snack.show("Pausing at the end of this video") }
                                panel = null
                            }
                            if (cur != null) Text("About $cur min left", Modifier.padding(top = 10.dp), fontSize = 13.sp, color = Color(0xFF9AA1AE))
                        }
                        "together" -> Column {
                            var nearbyShare by remember { mutableStateOf(false) }
                            Text(if (OfflineTogether.role.collectAsState().value == "host") "Sharing with people nearby ›" else "Share with people nearby (one internet for all) ›",
                                Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(12.dp)).background(Color(0x14FFFFFF))
                                    .clickable { nearbyShare = true }.padding(horizontal = 12.dp, vertical = 10.dp), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            if (nearbyShare) NearbyStreamSheet(now?.url.orEmpty(), p.title) { nearbyShare = false }
                        TogetherPanel(current = { roomState(isPlayingNow()) }) { st ->
                            panel = null
                            appliedRev = st.rev
                            val expected = Together.expected(st)
                            when {
                                st.key.isNotBlank() && st.key != p.key -> onReplace(Screen.Player(st.title, st.url, emptyList(), key = st.key, image = st.image, resumeMs = expected, type = st.type))
                                st.url != now?.url -> load(Now(st.url, now?.subs.orEmpty(), "Watch together", null), expected, "Watch together")
                                else -> { Together.applying = true; try { seekAbs(expected); if (st.playing) playNow() else pauseNow() } finally { Together.applying = false } }
                            }
                        }
                        }
                        "sound" -> OptionList(listOf(
                            "Audio boost${if (boost) "  ✓" else ""} — up to 2× louder on phone speakers" to boost,
                            "Night mode${if (night) "  ✓" else ""} — softer loud scenes, clearer quiet dialogue" to night,
                        )) { i ->
                            if (i == 0) { boost = !boost; vm.setPlayerPref("boost", if (boost) "yes" else "") }
                            else { night = !night; vm.setPlayerPref("night", if (night) "yes" else "") }
                        }
                        else -> {
                          val pickSource: (StreamItem, List<StreamItem>) -> Unit = { st, all ->
                            panel = null
                            byHand = true   // your choice: no automatic swap afterwards
                            userPicked = true
                            known = all
                            candidates = all.filter { it !== st }
                            val keep = keepPos()
                            scope.launch {
                                val extra = withTimeoutOrNull(1500) { runCatching { vm.subtitles(type, p.key) }.getOrDefault(emptyList()) }.orEmpty()
                                swLog(false, "Sources list", st.stream.url, "reloaded from the same second"); hdrBackTo = null; load(Now(st.stream.url!!, st.stream.subtitles.orEmpty() + extra, st.stream.name ?: st.addonName, st.addonName), keep, "Source changed")
                            }
                          }
                          // Sources: by visual tag, no server / provider names. Dev sources (chosen accounts): everything, as before.
                          if (which == "devsources") DevSourcesPanel(vm, type, p.key, now?.url, quickList.filter { it.manualOk() }, meta, onSwitch = pickSource, nowItem = now?.url?.let { itemFor(it) }, nowName = now?.let { listOfNotNull(it.addon, it.source).distinct().joinToString(" · ") })
                          // TV: by quality (Instant · 4K · Full HD · Mid HD) with every link's picture / sound tags.
                          else if (BuildConfig.IS_TV) TvSourcesPanel(vm, type, p.key, now?.url, (known + quickList).distinctBy { it.stream.url }.filter { it.manualOk() }, panelFocus) { st, all ->
                              if (st.stream.url == tvUp?.stream?.url) tvUp = null
                              // TV 0.9.14: the picked stream gets ready in the background (the video keeps playing).
                              if (firstFrame && !usingVlc) { panel = null; candidates = all.filter { it !== st }; fadeTo(st, null, why = "Sources list") } else pickSource(st, all)
                          }
                          else TagSourcesList(vm, type, p.key, now?.url, (known + quickList).distinctBy { it.stream.url }.filter { it.manualOk() },
                              tagReady + hdReady.values.flatten().mapNotNull { it.stream.url }, pickSource)
                        }
                    }
                    }
                            }
            if (surf) SurfPop(panel != null, btnRects[whichNow.orEmpty()] ?: btnRects["more"], when (whichNow) { "avsubs" -> 430.dp; "sources", "devsources" -> 520.dp; "together" -> 420.dp; else -> 300.dp },
                onClose = { panel = null; poke++ }, modifier = Modifier.graphicsLayer { alpha = panelAlpha }, maxHeight = 420.dp) {
                Column(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 20.dp, bottom = 16.dp)) { panelBody() }
            }
            else AnimatedVisibility(
                panel != null,
                (when {
                    // TV: compact bubbles, only as big as their options need (the screen is big already).
                    BuildConfig.IS_TV && whichNow == "avsubs" -> Modifier.align(Alignment.Center).fillMaxWidth(0.92f).fillMaxHeight(0.86f)
                    BuildConfig.IS_TV && whichNow == "sources" -> Modifier.align(Alignment.Center).width(820.dp).fillMaxHeight(0.82f)
                    BuildConfig.IS_TV -> Modifier.align(Alignment.Center).width(420.dp).fillMaxHeight(0.66f)
                    bubble && (whichNow == "avsubs" || whichNow == "devsources") -> Modifier.align(Alignment.Center).fillMaxWidth(0.94f).fillMaxHeight(0.9f)
                    bubble -> Modifier.align(Alignment.Center).width(440.dp).fillMaxHeight(0.88f)
                    else -> Modifier.align(Alignment.CenterEnd).fillMaxHeight()
                })
                    .graphicsLayer { alpha = panelAlpha },
                enter = if (bubble) scaleIn(spring(dampingRatio = 0.8f, stiffness = 360f), initialScale = 0.06f, transformOrigin = origin) + fadeIn(tween(140))
                    else slideInHorizontally(spring(dampingRatio = 0.86f, stiffness = 420f)) { it } + fadeIn(tween(160)),
                exit = if (bubble) scaleOut(tween(240), targetScale = 0.06f, transformOrigin = origin) + fadeOut(tween(220))
                    else slideOutHorizontally(tween(220)) { it } + fadeOut(tween(200)),
            ) {
                val which = panel ?: lastPanel
                val pShape = if (bubble) RoundedCornerShape(26.dp) else RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp)
                Column(
                    Modifier.fillMaxHeight().then(if (bubble) Modifier.fillMaxWidth() else Modifier.width(when {
                        which != "avsubs" && which != "devsources" -> 400.dp
                        compact -> (maxWidth * 0.66f).coerceAtMost(600.dp)
                        else -> (maxWidth * 0.94f).coerceAtMost(1060.dp)
                    }))
                        .then(if (bubble) Modifier.shadow(30.dp, pShape, ambientColor = Color.Black, spotColor = Color.Black) else Modifier)
                        .clip(pShape)
                        .background(Color(0xF5111216)).border(1.dp, if (bubble) Color(0x47E50914) else Color(0x14FFFFFF), pShape)
                        .onFocusChanged {
                            val had = panelHasFocus
                            panelHasFocus = it.hasFocus
                            // Remote focus slipped out of the open panel (or its list changed): back to its first item.
                            if (had && !it.hasFocus) scope.launch { delay(60); if (panel != null && !panelHasFocus) runCatching { panelFocus.requestFocus() } }
                        }
                        .noFocus()
                        .clickable(interactionSource = noRipple, indication = null) {}
                        .padding(horizontal = 20.dp, vertical = 20.dp),
                ) { panelBody() }
            }
        }
      }
    }
}

/** The first item of an open side panel gets the remote's focus through this. */
internal val LocalFirstFocus = staticCompositionLocalOf<FocusRequester?> { null }

/** Never takes the remote's focus (tap-through blockers and scrims). */
private fun Modifier.noFocus(): Modifier = this.focusProperties { canFocus = false }

/** White ring while a control has the remote's focus. Put it before the clickable. */
@Composable
private fun Modifier.focusRing(shape: Shape, width: Dp = 2.dp, color: Color = Color.White): Modifier {
    var f by remember { mutableStateOf(false) }
    return this.onFocusChanged { f = it.isFocused }.border(width, if (f) color else Color.Transparent, shape)
}

/** Soft highlight behind a list row while it has the remote's focus. Put it before the clickable. */
@Composable
private fun Modifier.focusFill(color: Color = Color(0x2EFFFFFF)): Modifier {
    var f by remember { mutableStateOf(false) }
    return this.onFocusChanged { f = it.isFocused }.background(if (f) color else Color.Transparent)
}

@Composable
private fun CtlIcon(icon: ImageVector, desc: String, size: Int, modifier: Modifier = Modifier, pad: Int = 8, onClick: () -> Unit) {
    // Remote focus: a soft white circle behind the icon and a slightly bigger icon.
    var focused by remember { mutableStateOf(false) }
    Icon(
        icon, desc,
        modifier
            .graphicsLayer { val sc = if (focused) 1.1f else 1f; scaleX = sc; scaleY = sc }
            .drawBehind { if (focused) drawCircle(Color(0x40FFFFFF), radius = this.size.minDimension / 2f + 6.dp.toPx()) }
            .clip(CircleShape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick).padding(pad.dp).size(size.dp),
        tint = Color.White,
    )
}

@Composable
private fun LoadBtn(text: String, primary: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) =
    Text(text, modifier.clip(RoundedCornerShape(22.dp)).background(if (primary) Color.White else Color(0x33FFFFFF))
        .focusRing(RoundedCornerShape(22.dp), if (primary) 3.dp else 2.dp, if (primary) Accent else Color.White).clickable(onClick = onClick)
        .padding(horizontal = 18.dp, vertical = 10.dp), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = if (primary) Color.Black else Color.White)

@OptIn(UnstableApi::class)
private val AspectModes = if (BuildConfig.IS_TV) listOf(
    // TV 0.9.4: Original (the video's own shape) · Crop (fills the screen, 1.33×) · Fit (most of the black bars gone,
    // 1.15×). No Stretch. Every video starts at Original.
    "Original" to AspectRatioFrameLayout.RESIZE_MODE_FIT,
    "Crop" to AspectRatioFrameLayout.RESIZE_MODE_ZOOM,
    "Fit" to AspectRatioFrameLayout.RESIZE_MODE_FIT,
) else listOf(
    "Fit" to AspectRatioFrameLayout.RESIZE_MODE_FIT,
    "Crop" to AspectRatioFrameLayout.RESIZE_MODE_ZOOM,
    "Stretch" to AspectRatioFrameLayout.RESIZE_MODE_FILL,
)

/** TV: wraps a pill so it can't take focus itself (the remote's ▲ selects it) and shows the white edge when selected. */
@Composable
private fun TvPillFrame(selected: Boolean, content: @Composable () -> Unit) {
    val sc by animateFloatAsState(if (selected) 1.06f else 1f, spring(dampingRatio = 0.6f, stiffness = 500f), label = "pillSel")
    Box(Modifier.graphicsLayer { scaleX = sc; scaleY = sc }.focusProperties { canFocus = false }) {
        androidx.compose.runtime.CompositionLocalProvider(LocalTvPillSel provides selected) { content() }
    }
}

/** TV: is the pill being drawn the selected one (its own shape then gets the white edge). */
private val LocalTvPillSel = androidx.compose.runtime.compositionLocalOf { false }

/** TV 0.8.3: the selection edge drawn from the pill's own (capsule) outline, an even 4 dp outside it. */
private fun Modifier.tvPillRing(corner: Dp? = null): Modifier = composed {
    if (!BuildConfig.IS_TV || !LocalTvPillSel.current) this else drawWithContent {
        drawContent()
        val g = 4.dp.toPx(); val w = size.width + 2 * g; val h = size.height + 2 * g
        val r = corner?.let { it.toPx() + g } ?: (h / 2f)
        drawRoundRect(TvFocusEdge, topLeft = Offset(-g, -g), size = Size(w, h), cornerRadius = CornerRadius(r),
            style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
    }
}

@Composable
private fun PillButton(text: String, icon: ImageVector, onClick: () -> Unit) {
    // TV: the pill itself never takes the remote's focus (the player's ▲ selects it).
    val tap = !BuildConfig.IS_TV || TouchInput.on
    val shape = RoundedCornerShape(26.dp)
    Row(
        Modifier.padding(top = 10.dp).tvPillRing().clip(shape).background(Color(0xE6FFFFFF)).border(1.dp, Color(0x33000000), shape)
            .focusRing(shape, 3.dp, Accent).clickable(enabled = tap, onClick = onClick).padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(18.dp), tint = Color.Black)
        Spacer(Modifier.width(6.dp))
        Text(text, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.Black)
    }
}

/**
 * "Next Episode" at the end credits: a white pill whose ring fills up as the credits run out (the next episode starts by
 * itself at the end, as before). Tap to start it now.
 */
@Composable
private fun NextEpisodePill(left: Long, window: Long, poster: String? = null, label: String? = null, onClick: () -> Unit) {
    val shape = RoundedCornerShape(26.dp)
    val frac = (1f - left.toFloat() / window).coerceIn(0f, 1f)
    val ring by androidx.compose.animation.core.animateFloatAsState(frac, tween(900), label = "nextRing")
    // A card with the next episode's picture, its name and the countdown ring over the picture (TV too, from 0.8.4 —
    // its selection edge follows the card's own rounded corners).
    if (poster != null) {
        // TV 0.9.3 (as Xstream): a small landscape card — the picture on the left with the countdown ring, the episode
        // on the right, a red line along the bottom as the credits run out.
        val cs = RoundedCornerShape(14.dp)
        Box(Modifier.padding(top = 10.dp).width(270.dp).height(76.dp).softHalo(14.dp, spread = 8.dp, strength = 0.4f).tvPillRing(14.dp).clip(cs).background(Color(0xF014151B))
            .border(1.dp, Color(0x26FFFFFF), cs).clickable(onClick = onClick)) {
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.width(134.dp).fillMaxHeight()) {
                    AsyncImage(poster, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    Box(Modifier.align(Alignment.Center).size(32.dp).clip(CircleShape).background(Color(0x99000000)), Alignment.Center) {
                        CircularProgressIndicator(progress = { ring }, modifier = Modifier.fillMaxSize(), color = Color.White, strokeWidth = 2.5.dp, trackColor = Color(0x33FFFFFF))
                        Icon(Icons.Default.SkipNext, null, Modifier.size(15.dp), tint = Color.White)
                    }
                }
                Column(Modifier.padding(horizontal = 11.dp).align(Alignment.CenterVertically)) {
                    Text("NEXT EPISODE" + if (left in 1L..60_000L) " · ${(left + 999) / 1000} s" else "", fontSize = 9.sp, letterSpacing = 1.sp, color = Color(0xFFFF6A5C), fontWeight = FontWeight.Bold, maxLines = 1)
                    if (label != null) Text(label, Modifier.padding(top = 3.dp), fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 16.sp)
                }
            }
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(ring).height(3.dp).background(BrandRed))
        }
        return
    }
    Row(
        Modifier.padding(top = 10.dp).softHalo(26.dp, spread = 8.dp, strength = 0.35f).tvPillRing().clip(shape).background(Color(0xF2FFFFFF))
            .focusRing(shape, 3.dp, Accent).clickable(enabled = !BuildConfig.IS_TV || TouchInput.on, onClick = onClick).padding(start = 8.dp, end = 18.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(30.dp), Alignment.Center) {
            CircularProgressIndicator(progress = { ring }, modifier = Modifier.fillMaxSize(), color = Color.Black, strokeWidth = 2.5.dp, trackColor = Color(0x22000000))
            Icon(Icons.Default.SkipNext, null, Modifier.size(16.dp), tint = Color.Black)
        }
        Spacer(Modifier.width(10.dp))
        Column {
            Text("Next Episode", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.Black)
            if (left in 1L..60_000L) Text("in ${(left + 999) / 1000} s", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = Color(0xFF4A4F5C))
        }
    }
}

/** "9:41 PM" (or 21:41, as the device shows time). */
private fun clockNow(): String =
    java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date())

/** When the video ends at this speed. */
private fun endsAt(leftMs: Long, rate: Float): String {
    val r = if (rate > 0f) rate else 1f
    return java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(System.currentTimeMillis() + (leftMs.coerceAtLeast(0L) / r).toLong()))
}

/**
 * Player button: icon (+ optional label). Remote focus = a frosted glass circle / pill around it, a little bigger
 * (no square highlight). [big] = the phone's centre play / pause.
 */
@Composable
private fun GlassBtn(
    icon: ImageVector, label: String?, desc: String, modifier: Modifier = Modifier, big: Boolean = false, iconFirst: Boolean = true, onClick: () -> Unit,
) {
    if (BuildConfig.IS_TV) { GlassBtnTv(icon, label, desc, modifier, big, iconFirst, onClick); return }
    // StreamX: text-only player buttons — no fill, no border, no glass. A soft shadow keeps them readable on bright
    // scenes; touching one makes it pure white with a short glow and a little bigger.
    var focused by remember { mutableStateOf(false) }
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val hot = pressed || focused
    val sc by animateFloatAsState(if (hot) 1.1f else 1f, spring(dampingRatio = 0.55f, stiffness = 600f), label = "txtBtn")
    val iconSize = if (big) 44.dp else 22.dp
    val glow = androidx.compose.ui.text.TextStyle(shadow = androidx.compose.ui.graphics.Shadow(if (hot) Color(0xCCFFFFFF) else Color(0xCC000000), blurRadius = if (hot) 18f else 8f))
    val tint = if (hot) Color.White else Color(0xFFEDEFF4)
    // 0.9.26 Liquid glass theme: the player's buttons become glass pills (rim, specular band, smoky tint). The video is
    // a hardware surface that can't be bent, so the player uses the light glass, not the refraction lens.
    val liquidPlayer = Liquid.on(Public.vm?.texts?.value)
    val glassShape = if (label == null) androidx.compose.foundation.shape.CircleShape else RoundedCornerShape(50)
    Row(
        modifier
            .graphicsLayer { scaleX = sc; scaleY = sc }
            .then(if (liquidPlayer) Modifier.padding(3.dp).background(Color(if (hot) 0x55FFFFFF else 0x47000000), glassShape).lightGlass(glassShape, Color.White, if (hot) 1f else 0.7f) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clickable(interactionSource = src, indication = null, onClick = onClick)
            .semantics { contentDescription = desc }
            .padding(horizontal = if (label == null) (if (big) 18.dp else 9.dp) else 10.dp, vertical = if (big) 18.dp else 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (iconFirst) Icon(icon, null, Modifier.size(iconSize).softGlow(hot), tint = tint)
        if (label != null) Text(label, Modifier.padding(start = if (iconFirst) 8.dp else 0.dp, end = if (iconFirst) 2.dp else 4.dp),
            fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, color = tint, style = glow)
        if (!iconFirst) Icon(icon, null, Modifier.size(iconSize).softGlow(hot), tint = tint)
    }
}

/** A soft round glow behind an icon while it's touched (and a faint shadow otherwise, for bright scenes). */
private fun Modifier.softGlow(on: Boolean): Modifier = drawBehind {
    val r = size.minDimension * 0.9f
    drawCircle(Brush.radialGradient(listOf(if (on) Color(0x55FFFFFF) else Color(0x33000000), Color.Transparent), center = center, radius = r), r)
}

/** The TV focus box (from Rick's photo): dark glass, a cool off-white edge, soft round corners. */
val TvFocusFill = Color(0x9E0E121C)
val TvFocusEdge = Color(0xEBE2E9F5)
val TvFocusShape = RoundedCornerShape(14.dp)

/** A TV control (Quality, Audio & Subtitles, Watch Next, ❯): text with the focus box when the remote is on it. */
@Composable
private fun TvPill(focused: Boolean, icon: ImageVector, label: String?, value: String?, modifier: Modifier = Modifier, iconRotation: Float = 0f) {
    Row(
        modifier.clip(TvFocusShape).background(if (focused) TvFocusFill else Color.Transparent)
            .border(2.dp, if (focused) TvFocusEdge else Color.Transparent, TvFocusShape)
            .padding(horizontal = if (label == null) 9.dp else 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(20.dp).graphicsLayer { rotationZ = iconRotation }, tint = Color.White)
        if (label != null) Text(label, Modifier.padding(start = 7.dp), fontSize = 14.sp, fontWeight = FontWeight.Bold)
        if (value != null) Text(value, Modifier.padding(start = 6.dp), fontSize = 14.sp, color = Color(0xFFD5D9E2))
    }
}

/** A tile in the TV ❯ More bubble (focusable: the remote moves between them). */
@Composable
private fun TvTile(icon: ImageVector, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    Row(
        modifier.width(186.dp).onFocusChanged { f = it.isFocused }.clip(TvFocusShape)
            .background(if (f) TvFocusFill else Color(0x12FFFFFF)).border(2.dp, if (f) TvFocusEdge else Color.Transparent, TvFocusShape)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick).padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(19.dp), tint = Color(0xFFE6E8EE))
        Text(label, Modifier.padding(start = 9.dp), fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * 6dp rounded seek bar: white = watched, grey = buffered. Tap or drag to seek.
 * While dragging (phone) or moving a remote seek target ([pending], TV) a preview frame shows above it.
 */
@Composable
private fun SeekBar(pos: Long, buffered: Long, dur: Long, thumbs: SeekThumbs?, pending: Long?, focused: Boolean = false, onScrub: (Boolean) -> Unit = {}, onSeek: (Long) -> Unit) {
    var dragFrac by remember { mutableStateOf<Float?>(null) }
    // Read through State so a changing duration never restarts (= cancels) a drag in progress.
    val durNow = rememberUpdatedState(dur)
    val scrub = rememberUpdatedState(onScrub)
    val seek = rememberUpdatedState(onSeek)
    val frac = dragFrac ?: if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f
    val bFrac = if (dur > 0) (buffered.toFloat() / dur).coerceIn(0f, 1f) else 0f
    val pendFrac = if (pending != null && dur > 0) (pending.toFloat() / dur).coerceIn(0f, 1f) else null
    val previewFrac = dragFrac ?: pendFrac
    val previewMs = if (previewFrac != null && dur > 0) (dragFrac?.let { (it * dur).toLong() } ?: pending ?: 0L) else null
    Box(Modifier.fillMaxWidth().height(22.dp)) {
        Canvas(
            Modifier.fillMaxSize()
                .pointerInput(Unit) { detectTapGestures { o -> val d = durNow.value; if (d > 0) seek.value((o.x / size.width * d).toLong()) } }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { o -> dragFrac = (o.x / size.width).coerceIn(0f, 1f); scrub.value(true) },
                        onDragEnd = {
                            val d = durNow.value
                            dragFrac?.let { if (d > 0) seek.value((it * d).toLong()) }
                            dragFrac = null; scrub.value(false)
                        },
                        onDragCancel = { dragFrac = null; scrub.value(false) },
                    ) { change, _ -> change.consume(); dragFrac = (change.position.x / size.width).coerceIn(0f, 1f) }
                },
        ) {
            val h = (if (focused) 7 else 5).dp.toPx(); val y = (size.height - h) / 2f; val r = CornerRadius(h / 2f)
            drawRoundRect(Color(0x4DFFFFFF), Offset(0f, y), Size(size.width, h), r)
            drawRoundRect(Color(0x80FFFFFF), Offset(0f, y), Size(size.width * bFrac, h), r)
            drawRoundRect(Color.White, Offset(0f, y), Size(size.width * frac, h), r)
            // 0.9.70 (from Xstream): dragging shows a red dot with a soft halo.
            if (dragFrac != null) { drawCircle(Color(0x55E50914), 14.dp.toPx(), Offset(size.width * frac, size.height / 2f)); drawCircle(BrandRed, 9.dp.toPx(), Offset(size.width * frac, size.height / 2f)) }
            else if (pendFrac != null) {
                // Remote seek target: the jump shown as a light span, with a white marker where it lands.
                val a = minOf(frac, pendFrac); val b = maxOf(frac, pendFrac)
                drawRoundRect(Color(0x99FFFFFF), Offset(size.width * a, y), Size(size.width * (b - a), h), r)
                drawRoundRect(Color.White, Offset(size.width * pendFrac - 1.5.dp.toPx(), size.height / 2f - 8.dp.toPx()), Size(3.dp.toPx(), 16.dp.toPx()), CornerRadius(1.5.dp.toPx()))
                drawCircle(if (focused) BrandRed else Color.White, (if (focused) 9 else 6).dp.toPx(), Offset(size.width * pendFrac, size.height / 2f))
            } else if (focused) {
                // Seek bar has the remote's focus: a red dot where you are (◀ ▶ = 10 s).
                drawCircle(Color(0x55E50914), 15.dp.toPx(), Offset(size.width * frac, size.height / 2f))
                drawCircle(BrandRed, 9.dp.toPx(), Offset(size.width * frac, size.height / 2f))
            } else if (!BuildConfig.IS_TV) {
                // 0.9.70 (from Xstream): phones always show a small red dot where the film is.
                drawCircle(BrandRed, 6.5.dp.toPx(), Offset(size.width * frac, size.height / 2f))
            }
        }
        if (previewFrac != null && previewMs != null) SeekPreview(thumbs, previewMs, previewFrac, Modifier.align(Alignment.TopStart))
    }
}

/** The preview frame above the seek bar (160×90 on phones, 240×135 on TV), with the time under it. */
@Composable
private fun SeekPreview(thumbs: SeekThumbs?, ms: Long, frac: Float, modifier: Modifier = Modifier) {
    val tv = BuildConfig.IS_TV
    val bucket = ms / 10_000L
    var img by remember { mutableStateOf<ImageBitmap?>(null) }
    var imgBucket by remember { mutableLongStateOf(-1L) }
    // Asked for after the finger / remote rests for ~120 ms on a 10-second step; a newer step cancels the older one.
    var loading by remember { mutableStateOf(false) }
    LaunchedEffect(thumbs, bucket) {
        val t = thumbs ?: return@LaunchedEffect
        t.cached(ms)?.let { img = it; imgBucket = bucket; loading = false; return@LaunchedEffect }
        loading = true
        delay(90)
        val b = t.frameAt(ms)
        if (b != null) { img = b; imgBucket = bucket }
        loading = false
    }
    // The exact frame, else the closest one already made (so the box is rarely empty while you drag).
    val shown = if (imgBucket == bucket) img else (thumbs?.nearest(ms) ?: img)
    // No empty box: the frame shows when there is one (or while one is on its way); otherwise just the time.
    // Never a loading spinner: the exact frame, else the nearest one made so far, else just the time.
    val withFrame = shown != null
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier.layout { m, c ->
            val pl = m.measure(Constraints())
            val full = c.maxWidth
            layout(0, 0) {
                val x = (frac * full - pl.width / 2f).roundToInt().coerceIn(0, (full - pl.width).coerceAtLeast(0))
                pl.place(x, -pl.height - 8.dp.roundToPx())
            }
        },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (withFrame) Box(
            Modifier.size(if (tv) 240.dp else 160.dp, if (tv) 135.dp else 90.dp).clip(shape).background(Color(0xFF15161B)).border(2.dp, Color.White, shape),
        ) {
            shown?.let { androidx.compose.foundation.Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        }
        Text(
            fmtTime(ms),
            Modifier.padding(top = if (withFrame) 6.dp else 0.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xB3000000)).padding(horizontal = 8.dp, vertical = 3.dp),
            fontSize = if (tv) 15.sp else 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White,
        )
    }
}

@Composable
private fun OptionList(options: List<Pair<String, Boolean>>, enabled: List<Boolean> = emptyList(), onPick: (Int) -> Unit) {
    val first = LocalFirstFocus.current
    // Remote: focus starts on the chosen option (else the first one that can be picked).
    val focusAt = options.indices.firstOrNull { options[it].second && enabled.getOrElse(it) { true } }
        ?: options.indices.firstOrNull { enabled.getOrElse(it) { true } } ?: -1
    LazyColumn {
        items(options.size) { i ->
            val (label, on) = options[i]
            val en = enabled.getOrElse(i) { true }
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).then(if (i == focusAt && first != null) Modifier.focusRequester(first) else Modifier)
                .focusFill().clickable(enabled = BuildConfig.IS_TV || en) { if (en) onPick(i) }.graphicsLayer { alpha = if (en) 1f else 0.4f }.padding(vertical = 13.dp, horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.weight(1f), fontSize = 16.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
                if (on) Icon(Icons.Default.Check, null, tint = Accent)
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun TrackList(tracks: Tracks, trackType: Int, player: ExoPlayer, allowOff: Boolean, offOverride: Boolean = false, onRemember: (String) -> Unit) {
    // Every track is listed by its language only (details behind ⓘ); ones this phone can't decode are greyed out.
    data class Opt(val name: String, val details: List<String>, val group: Tracks.Group, val index: Int, val selected: Boolean, val supported: Boolean, val lang: String?)
    // The live tracks of the player when the remembered list is empty (e.g. a player prepared on the title page).
    val src = if (tracks.groups.none { it.type == trackType } && !player.currentTracks.isEmpty) player.currentTracks else tracks
    val raw = src.groups.filter { it.type == trackType }.flatMap { g ->
        (0 until g.length).map { i ->
            val f = g.getTrackFormat(i)
            val langName = f.language?.let { java.util.Locale(it).displayLanguage.takeIf { d -> d.isNotBlank() } ?: it }
            val name = (langName ?: "Track ${i + 1}")
            val details = buildList {
                // No release-group / site names from the track label — only its kind.
                f.label.orEmpty().lowercase().let { l -> when {
                    "commentary" in l -> "Commentary"; "sdh" in l -> "SDH"; "forced" in l -> "Forced"; "descri" in l -> "Audio description"; else -> null
                } }?.let { add(it) }
                if (trackType == C.TRACK_TYPE_AUDIO) {
                    listOfNotNull(audioCodecName(f.sampleMimeType) ?: f.sampleMimeType?.substringAfter('/')?.uppercase(), f.channelCount.takeIf { it > 0 }?.let { channelsLabel(it) })
                        .joinToString(" · ").takeIf { it.isNotBlank() }?.let { add(it) }
                    listOfNotNull(f.bitrate.takeIf { it > 0 }?.let { "${it / 1000} kbps" }, f.sampleRate.takeIf { it > 0 }?.let { "${"%.1f".format(it / 1000f)} kHz" })
                        .joinToString(" · ").takeIf { it.isNotBlank() }?.let { add(it) }
                } else {
                    f.sampleMimeType?.substringAfter('/')?.uppercase()?.let { add(it) }
                    if ((f.selectionFlags and C.SELECTION_FLAG_FORCED) != 0) add("Forced")
                }
                if (!g.isTrackSupported(i)) add("Not supported on this device")
            }
            Opt(name, details, g, i, g.isTrackSelected(i), g.isTrackSupported(i), f.language)
        }
    }
    // Same language twice: numbered ("English", "English 2").
    val seen = HashMap<String, Int>()
    val opts = raw.map { o -> val n = (seen[o.name] ?: 0) + 1; seen[o.name] = n; if (n > 1) o.copy(name = "${o.name} $n") else o }
    val off = player.trackSelectionParameters.disabledTrackTypes.contains(trackType) && !offOverride
    if (opts.isEmpty()) {
        Text(if (trackType == C.TRACK_TYPE_TEXT) "None inside this video." else "Only one audio track.", color = Color(0xFF9AA3B5), fontSize = 13.sp)
        return
    }
    val first = LocalFirstFocus.current
    Column {
        if (allowOff) TrackRow("Off", off, null, true, first) {
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(trackType, true).build()
            onRemember("off")
        }
        opts.forEachIndexed { i, o ->
            TrackRow(o.name, o.selected && !off, o.details, o.supported, if (!allowOff && i == 0) first else null) {
                val params = player.trackSelectionParameters.buildUpon()
                params.setTrackTypeDisabled(trackType, false).setOverrideForType(TrackSelectionOverride(o.group.mediaTrackGroup, o.index))
                val lang = o.lang.orEmpty()
                if (trackType == C.TRACK_TYPE_AUDIO) params.setPreferredAudioLanguage(lang.ifEmpty { null }) else params.setPreferredTextLanguage(lang.ifEmpty { null })
                player.trackSelectionParameters = params.build()
                onRemember(lang)
            }
        }
    }
}

internal fun isPlay4u(s: StreamItem) = MultiAsk.isMultiName(s.addonName) && s.stream.name.orEmpty().startsWith(MultiAsk.PLAY4U, true)

/** 0.9.85: "Not happy with the quality?" at the right edge. */
@Composable
private fun HdOffer(onClose: () -> Unit, onYes: () -> Unit) {
    Row(Modifier.clip(RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp)).background(Color(0xE6101218)).padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column {
            Text("Not happy with the quality?", fontSize = 13.sp, color = Color(0xFFB8BECB))
            Text("Switch to higher definition", Modifier.padding(top = 8.dp).clip(RoundedCornerShape(50)).background(Color.White).clickable(onClick = onYes).padding(horizontal = 16.dp, vertical = 10.dp), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color(0xFF0D0E12))
        }
        Text("✕", Modifier.padding(start = 6.dp).clip(RoundedCornerShape(50)).clickable(onClick = onClose).padding(12.dp), fontSize = 14.sp, color = Color(0xFF9AA3B5))
    }
}

/** 0.9.83: the languages a copy has: its playlist's own list when it was read, else what its name says (else the original). */
internal fun versionLangs(s: StreamItem): List<String> {
    val inside = ManifestPeek.of(s.stream.url)?.langs.orEmpty().mapNotNull { c -> QsLanguages.keys.firstOrNull { langCodeOf(it) == c } ?: langName(c) }
    return (inside.ifEmpty { s.languagesOrOriginal().filter { it != "multi" && it != "unlabelled" } }).ifEmpty { listOf("original") }.let { OrigLang.same(it) }.distinct()
}

/**
 * Audio, all at once and grouped by language: each language is one line with its choices as chips — the tracks inside
 * the playing file (✓ = playing) and the other versions of this title in that language (by quality). No inner scrolling.
 */
/**
 * Audio, everything at once: one line per language — just the name, a small ⓘ with the details (codec, channels,
 * quality, where it comes from) and a red tick on the one playing. Tracks inside the playing file switch at once; other
 * languages play another stream of the title from the same second. Your languages first, then the rest.
 */
@OptIn(UnstableApi::class)
@Composable
private fun AudioByLanguage(
    tracks: Tracks, player: ExoPlayer, order: List<String>, versions: Map<String, List<StreamItem>>, currentUrl: String?,
    currentLangs: List<String>, saved: Set<String>, focus: FocusRequester?,
    onTrack: (String) -> Unit, orig: String? = null, waiting: String? = null, onMissing: (String) -> Unit = {}, onVersion: (String, StreamItem) -> Unit,
) {
    class FT(val lang: String, val details: List<String>, val g: Tracks.Group, val i: Int, val sel: Boolean, val ok: Boolean, val code: String?)
    val src = if (tracks.groups.none { it.type == C.TRACK_TYPE_AUDIO } && !player.currentTracks.isEmpty) player.currentTracks else tracks
    val inFile = src.groups.filter { it.type == C.TRACK_TYPE_AUDIO }.flatMap { g ->
        (0 until g.length).map { i ->
            val f = g.getTrackFormat(i)
            // The track's own label names its language more reliably than its tag (VegaMovies files often tag a Hindi
            // track "eng": it showed English but played Hindi).
            val labelLang = trackLabelLang(f)
            val code = labelLang?.let { langCodeOf(it) } ?: f.language?.takeIf { it.isNotBlank() && it != "und" }
            val lang = labelLang ?: code?.let { langName(it) ?: it.lowercase() } ?: currentLangs.firstOrNull() ?: "original"
            val details = buildList {
                add("In this video")
                // Never the track's own label (often the release group / site, e.g. "Vegamovies.To") — only what kind of
                // track it is, when it says so.
                f.label.orEmpty().lowercase().let { l -> when {
                    "commentary" in l -> "Commentary"; "descri" in l || Regex("(^|[^a-z])ad([^a-z]|$)").containsMatchIn(l) -> "Audio description"; else -> null
                } }?.let { add(it) }
                listOfNotNull(audioCodecName(f.sampleMimeType) ?: f.sampleMimeType?.substringAfter('/')?.uppercase(), f.channelCount.takeIf { it > 0 }?.let { channelsLabel(it) })
                    .joinToString(" · ").takeIf { it.isNotBlank() }?.let { add(it) }
                listOfNotNull(f.bitrate.takeIf { it > 0 }?.let { "${it / 1000} kbps" }, f.sampleRate.takeIf { it > 0 }?.let { "${"%.1f".format(it / 1000f)} kHz" })
                    .joinToString(" · ").takeIf { it.isNotBlank() }?.let { add(it) }
                if (!g.isTrackSupported(i)) add("Not supported on this device")
            }
            FT(lang, details, g, i, g.isTrackSelected(i), g.isTrackSupported(i), code)
        }
    }
    val langs = (inFile.map { it.lang } + versions.keys).distinct()
    if (langs.isEmpty() && orig == null) { Text("Only one audio track.", color = Color(0xFF9AA3B5), fontSize = 13.sp); return }
    val mine = langs.filter { it in order || inFile.any { t -> t.lang == it } }.sortedBy { order.indexOf(it).let { i -> if (i < 0) 99 else i } }
    val rest = (langs - mine.toSet()).sorted()
    var focusUsed = false
    fun nextFocus(): FocusRequester? = if (!focusUsed && focus != null) { focusUsed = true; focus } else null
    // 0.9.83 (owner): Original, English and Hindi are always listed, there or not. "Original" is the title's own language (TMDB).
    @Composable
    fun fixedRow(lang: String, label: String) {
        val keys = if (lang == orig) setOf(lang, "original") else setOf(lang)
        val t = inFile.firstOrNull { it.lang in keys && it.sel } ?: inFile.firstOrNull { it.lang in keys && it.ok }
        if (t != null) {
            TrackRow(label, t.sel, t.details, t.ok, if (!t.sel) nextFocus() else null) {
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false).setOverrideForType(TrackSelectionOverride(t.g.mediaTrackGroup, t.i))
                    .setPreferredAudioLanguage(t.code).build()
                onTrack(t.code.orEmpty())
            }
            return
        }
        if (inFile.isEmpty() && currentLangs.any { it in keys }) { TrackRow(label, true, listOf("In this video"), true, null) {}; return }
        val v = keys.firstNotNullOfOrNull { k -> versions[k].orEmpty().firstOrNull { it.stream.url != currentUrl } }
        if (v != null) TrackRow(label, false, null, true, nextFocus(), note = "Changes the video file" + (v.effectiveRes().takeIf { it > 0 }?.let { if (it >= 2160) " · 4K" else " · ${it}p" } ?: "")) { onVersion(lang, v) }
        else TrackRow(label, false, null, true, nextFocus(), note = if (waiting == lang) "Looking for it…" else "Not found yet. Tap to look for it") { if (waiting == null) onMissing(lang) }
    }
    if (orig != null) {
        // The same sound is one line: "English (original)". Two lines with two ticks for one sound only confuse.
        val fixed = listOf(orig to (if (orig == "original") "Original" else "${langLabel(orig)} (original)"), "english" to "English", "hindi" to "Hindi").distinctBy { it.first }
        fun has(l: String) = inFile.any { it.lang == l || l == orig && it.lang == "original" } || inFile.isEmpty() && currentLangs.any { it == l || l == orig && it == "original" }
        val hidden = setOf("original", "multi", "unlabelled")
        val others = langs.filter { l -> l !in hidden && fixed.none { it.first == l } }.sortedBy { l -> order.indexOf(l).let { if (it < 0) 99 else it } }.map { it to langLabel(it) }
        val rows = (fixed + others).distinctBy { it.second }
        val here = rows.filter { has(it.first) }; val away = rows.filter { !has(it.first) }
        Column {
            // What this video holds, and what would change the video, are two lists (1 Jan: they were one, and nobody could tell).
            @Composable fun head(t: String, sub: String) = Column(Modifier.padding(start = 8.dp, top = 10.dp, bottom = 4.dp)) {
                Text(t, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color(0xFFDFE3EC)); Text(sub, fontSize = 11.5.sp, color = Color(0xFF9AA3B5)) }
            if (here.isNotEmpty()) { head("In this video", "Changes at once"); here.forEach { (l, n) -> fixedRow(l, n) } }
            else head("In this video", "One sound, its language isn't named")
            if (away.isNotEmpty()) { head("Not in this video", "Another copy opens at the same moment"); away.forEach { (l, n) -> fixedRow(l, n) } }
        }
        return
    }
    @Composable
    fun langRows(lang: String) {
        val here = inFile.filter { it.lang == lang }
        if (here.isNotEmpty()) {
            here.forEachIndexed { n, t ->
                TrackRow(langLabel(lang) + if (here.size > 1) " ${n + 1}" else "", t.sel, t.details, t.ok, if (!t.sel) nextFocus() else null) {
                    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false).setOverrideForType(TrackSelectionOverride(t.g.mediaTrackGroup, t.i))
                        .setPreferredAudioLanguage(t.code).build()
                    onTrack(t.code.orEmpty())
                }
            }
            return
        }
        val playing = inFile.isEmpty() && lang in currentLangs
        val v = versions[lang].orEmpty().firstOrNull { it.stream.url != currentUrl }
        if (playing || v == null) { TrackRow(langLabel(lang), playing, listOf("In this video"), true, null) {}; return }
        val res = v.effectiveRes().takeIf { it > 0 }?.let { if (it >= 2160) "4K" else "${it}p" }
        TrackRow(langLabel(lang), false, listOfNotNull(
            "Another stream of this title", res ?: "Other file",
            if (v.stream.url in saved) "Its start is cached: switches in about a second" else if (v.isPlaylist()) "Starts at once (streaming playlist)" else null,
        ), true, nextFocus()) { onVersion(lang, v) }
    }
    Column {
        mine.forEach { langRows(it) }
        if (rest.isNotEmpty()) {
            Text("OTHER LANGUAGES", Modifier.padding(start = 8.dp, top = 12.dp, bottom = 2.dp), fontSize = 11.sp, letterSpacing = 0.8.sp, color = Color(0xFF6F7890))
            rest.forEach { langRows(it) }
        }
    }
}

@Composable
private fun AudioChip(title: String, sub: String?, selected: Boolean, enabled: Boolean, focus: FocusRequester?, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier.then(if (focus != null) Modifier.focusRequester(focus) else Modifier).clip(shape)
            .background(if (selected) Color(0x2E5FE0A8) else Color(0x14FFFFFF))
            .border(1.dp, if (selected) Color(0x995FE0A8) else Color(0x1FFFFFFF), shape)
            .focusFill().clickable(enabled = BuildConfig.IS_TV || (enabled && !selected)) { if (enabled && !selected) onClick() }.padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selected) { Icon(Icons.Default.Check, null, Modifier.size(15.dp), tint = Color(0xFF5FE0A8)); Spacer(Modifier.width(6.dp)) }
        Column {
            Text(title, fontSize = 14.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold, color = if (enabled) Color.White else Color(0xFF6B7280), maxLines = 1)
            if (!sub.isNullOrBlank()) Text(sub, fontSize = 11.sp, color = Color(0xFF9AA3B5), maxLines = 1)
        }
    }
}

/** One choice in Audio & Subtitles: the name, a small ⓘ with its details, and a tick when it is the one playing. */
@Composable
private fun TrackRow(name: String, selected: Boolean, details: List<String>?, enabled: Boolean, focus: FocusRequester? = null, ready: Boolean = false, note: String? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
            .focusFill().clickable(enabled = BuildConfig.IS_TV || (enabled && !selected)) { if (enabled && !selected) onClick() }.padding(vertical = 11.dp, horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f, fill = false)) {
            Text(name, fontSize = 16.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                color = if (enabled) Color.White else Color(0xFF6B7280), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (note != null) Text(note, fontSize = 11.5.sp, color = Color(0xFF9AA3B5), maxLines = 2)
        }
        if (ready) Box(Modifier.padding(start = 8.dp).size(6.dp).clip(CircleShape).background(Color(0xFF5FE0A8)))
        if (!details.isNullOrEmpty()) InfoDot(name, details)
        Spacer(Modifier.weight(1f))
        // The one playing: a red tick on the right.
        if (selected) Icon(Icons.Default.Check, null, Modifier.padding(start = 8.dp).size(20.dp), tint = Color(0xFFFF3B47))
    }
}

/** A small ⓘ: tap it and a card with the details springs open beside it (tap anywhere to close). */
@Composable
private fun InfoDot(title: String, lines: List<String>) {
    var open by remember { mutableStateOf(false) }
    Box {
        Box(
            Modifier.padding(start = 8.dp).size(20.dp).clip(CircleShape).border(1.dp, Color(0x40FFFFFF), CircleShape).clickable { open = !open },
            Alignment.Center,
        ) { Text("i", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFFB6BDCC)) }
        if (open) androidx.compose.ui.window.Popup(
            alignment = Alignment.TopStart, offset = androidx.compose.ui.unit.IntOffset(0, 70),
            onDismissRequest = { open = false }, properties = androidx.compose.ui.window.PopupProperties(focusable = true),
        ) {
            val a = remember { androidx.compose.animation.core.Animatable(0f) }
            LaunchedEffect(Unit) { a.animateTo(1f, spring(dampingRatio = 0.72f, stiffness = 520f)) }
            Column(
                Modifier.graphicsLayer {
                    val k = 0.85f + 0.15f * a.value; scaleX = k; scaleY = k; alpha = a.value.coerceIn(0f, 1f)
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0f)
                }.widthIn(min = 190.dp, max = 300.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xF71C1C24))
                    .border(1.dp, Color(0x8CE50914), RoundedCornerShape(14.dp)).clickable { open = false }.padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 4.dp))
                lines.forEach { Text(it, fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = Color(0xFFE8E8EE)) }
            }
        }
    }
}

private fun channelsLabel(n: Int) = when (n) { 1 -> "Mono"; 2 -> "Stereo"; 6 -> "5.1"; 8 -> "7.1"; else -> "${n}ch" }

@OptIn(UnstableApi::class)
private fun audioCodecName(mime: String?): String? = when (mime) {
    MimeTypes.AUDIO_AAC -> "AAC"
    MimeTypes.AUDIO_AC3 -> "Dolby Digital"
    MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC -> "Dolby Digital+"
    MimeTypes.AUDIO_AC4 -> "AC-4"
    MimeTypes.AUDIO_DTS, MimeTypes.AUDIO_DTS_HD, MimeTypes.AUDIO_DTS_EXPRESS -> "DTS"
    MimeTypes.AUDIO_TRUEHD -> "TrueHD"
    MimeTypes.AUDIO_OPUS -> "Opus"
    MimeTypes.AUDIO_FLAC -> "FLAC"
    MimeTypes.AUDIO_MPEG -> "MP3"
    MimeTypes.AUDIO_VORBIS -> "Vorbis"
    else -> null
}

/**
 * Sources inside the player. With Quick Start on there are two tabs: "Quick Start" (your Quick Start addons' links,
 * grouped by addon, the playing one marked) and "All sources" (every other addon, same filters and badges as the
 * sources page).
 */
private val Flags = mapOf("hindi" to "🇮🇳", "english" to "🇺🇸", "tamil" to "🇮🇳", "telugu" to "🇮🇳", "malayalam" to "🇮🇳", "kannada" to "🇮🇳",
    "bengali" to "🇮🇳", "marathi" to "🇮🇳", "punjabi" to "🇮🇳", "korean" to "🇰🇷", "japanese" to "🇯🇵", "spanish" to "🇪🇸", "french" to "🇫🇷",
    "german" to "🇩🇪", "italian" to "🇮🇹", "russian" to "🇷🇺", "portuguese" to "🇵🇹", "arabic" to "🇸🇦", "chinese" to "🇨🇳", "turkish" to "🇹🇷")

/**
 * Dev sources (developer accounts): two sections side by side — Quick play (left) and All addons (right, addon by
 * addon) — every file with its Fusion badges, the full file name, languages with flags, and size / server.
 * ↻ asks every addon again. Tap a file to switch to it.
 */
@kotlin.OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun DevSourcesPanel(vm: AppViewModel, type: String, key: String, playingUrl: String?, quick: List<StreamItem>, meta: Meta?,
                            onSwitch: (StreamItem, List<StreamItem>) -> Unit, nowItem: StreamItem? = null, nowName: String? = null) {
    // The same link can come back slightly different (other query, http/https): compared without those.
    fun bare(u: String?) = u?.substringBefore('#')?.substringBefore('?')?.removePrefix("https://")?.removePrefix("http://")?.trimEnd('/')?.lowercase()
    val playBare = bare(playingUrl)
    fun isNow(s: StreamItem): Boolean = s.stream.url == playingUrl || (playBare != null && bare(s.stream.url) == playBare) || (nowItem != null && s === nowItem)
    val pack by vm.badgePack.collectAsStateWithLifecycle()
    val pctx = LocalContext.current
    var reload by remember { mutableIntStateOf(0) }
    var qs by remember { mutableStateOf(quick) }
    var all by remember { mutableStateOf<List<StreamItem>>(emptyList()) }
    var csItems by remember { mutableStateOf<List<StreamItem>>(emptyList()) }
    var nuItems by remember { mutableStateOf<List<StreamItem>>(emptyList()) }
    var done by remember { mutableStateOf(false) }
    LaunchedEffect(key, reload) {
        if (reload > 0) { forgetStreams(key); if (!BuildConfig.IS_TV) PluginSources.widen(key); qs = emptyList() }   // Refresh asks every source
        all = emptyList(); done = false
        launch { if (qs.isEmpty()) qs = runCatching { vm.quickStreams(type, key) }.getOrDefault(emptyList()) }
        if (reload > 0) SlowAddons.poll(vm, type, key, forMs = 6_000) else SlowAddons.watch(vm, type, key)
        vm.streamsFlow(type, key, except = if (vm.qsActive()) vm.qsAddons() else null).collect { (l, d) -> all = l.filter { it.manualOk() }; done = d }
    }
    // Plugin mode: the plugins' links come through streamsFlow like an addon's (grouped by provider below).
    val slow by SlowAddons.links.collectAsStateWithLifecycle()
    val others = remember(all, slow[key], qs, csItems, nuItems) {
        val qUrls = qs.mapNotNull { it.stream.url }.toSet()
        (all + slow[key].orEmpty() + csItems + nuItems).distinctBy { it.stream.url }.filter { it.stream.url !in qUrls }.groupBy { AddonFirst.shownGroup(it) }.toList()   // 0.9.9: shownGroup
    }
    // Groups fold: the one holding what's playing starts open, the rest closed (tap a header to open it).
    var openGroups by remember(key) { mutableStateOf<Set<String>?>(null) }
    val playingGroup = remember(others, qs, playingUrl) {
        (qs.firstOrNull { isNow(it) } ?: others.flatMap { it.second }.firstOrNull { isNow(it) })?.let { AddonFirst.shownGroup(it) }
    }
    val opened = openGroups ?: setOfNotNull(playingGroup)
    fun toggle(g: String) { openGroups = if (g in opened) opened - g else opened + g }
    val spin by animateFloatAsState(reload * 360f, tween(700), label = "devspin")
    val allFiles = remember(others) { others.flatMap { it.second } }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${qs.size + others.sumOf { it.second.size }} files${if (!done) " · still asking…" else ""}", Modifier.weight(1f), fontSize = 12.sp, color = Color(0xFF8A94A8))
            Box(Modifier.size(34.dp).clip(CircleShape).background(Color(0x14FFFFFF)).border(1.dp, Color(0x1FFFFFFF), CircleShape).clickable { reload++ }, Alignment.Center) {
                Icon(Icons.Default.Refresh, "Refresh", Modifier.size(18.dp).graphicsLayer { rotationZ = spin })
            }
        }
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            DevColumn("Quick play", qs.size, Modifier.weight(1f)) {
                // What's playing is always shown, even when it isn't in the lists (a swapped-in file, a plugin link).
                val listed = qs.any { isNow(it) } || allFiles.any { isNow(it) }
                if (!listed && playingUrl != null) item(key = "nowPlaying") {
                    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(12.dp)).background(Color(0x26E50914)).border(1.dp, Color(0x99E50914), RoundedCornerShape(12.dp)).padding(10.dp)) {
                        Text("Playing now", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFFFF9AA1))
                        Text(nowItem?.let { Public.streamName(it) } ?: nowName?.let { if (Public.realNames.containsMatchIn(it)) null else it } ?: "This video", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2)
                        Text(hostOf(playingUrl), fontSize = 11.sp, color = Color(0xFF8A94A8), maxLines = 1)
                    }
                }
                if (qs.isEmpty()) item { Text(if (done) "Nothing from quick play" else "Asking…", Modifier.padding(8.dp), fontSize = 12.sp, color = Color(0xFF8A94A8)) }
                qs.groupBy { AddonFirst.shownGroup(it) }.forEach { (addon, files) ->
                    item(key = "qh$addon") { DevGroupHeader(addon, files.size, addon in opened, files.any { isNow(it) }) { toggle(addon) } }
                    if (addon in opened) items(files, key = { "q" + it.stream.url }) { s -> DevFileCard(s, isNow(s), pack) { onSwitch(s, qs) } }
                }
            }
            DevColumn("All addons", others.sumOf { it.second.size }, Modifier.weight(1.35f)) {
                others.forEach { (addon, files) ->
                    item(key = "h$addon") { DevGroupHeader(addon, files.size, addon in opened, files.any { isNow(it) }) { toggle(addon) } }
                    if (addon in opened) items(files, key = { "a" + it.stream.url }) { s -> DevFileCard(s, isNow(s), pack) { onSwitch(s, allFiles) } }
                }
                if (!done) item { Box(Modifier.fillMaxWidth().padding(10.dp), Alignment.Center) { CircularProgressIndicator(Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp) } }
            }
        }
    }
}

/** A foldable addon group in the dev sources: name, file count, ▾ / ▸. */
@Composable
private fun DevGroupHeader(addon: String, n: Int, open: Boolean, playingHere: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (playingHere) Color(0x14E50914) else Color(0x0AFFFFFF))
        .clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, Modifier.size(18.dp), tint = Color(0xFFC9CED9))
        Text(addonLabel(addon), Modifier.weight(1f).padding(start = 4.dp), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFFC9CED9),
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (playingHere) Text("▶ ", fontSize = 11.sp, color = Color(0xFFFF8D94))
        Text("$n", fontSize = 11.sp, color = Color(0xFF8A94A8))
    }
}

@Composable
private fun DevColumn(title: String, n: Int, modifier: Modifier, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    Column(modifier.fillMaxHeight().clip(RoundedCornerShape(16.dp)).background(Color(0x08FFFFFF)).border(1.dp, Color(0x0FFFFFFF), RoundedCornerShape(16.dp))) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title.uppercase(), fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
            Text("  $n files", fontSize = 11.sp, color = Color(0xFF8A94A8))
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
    }
}

@kotlin.OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun DevFileCard(s: StreamItem, playing: Boolean, pack: List<PackBadge>, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    val badges = remember(s, pack) { s.badges(pack) }
    Column(
        Modifier.fillMaxWidth().clip(shape).background(if (playing) Color(0x1FE50914) else Color(0xFF15161B))
            .border(1.dp, if (playing) Color(0xD9E50914) else Color(0x0DFFFFFF), shape).clickable(enabled = BuildConfig.IS_TV || !playing) { if (!playing) onClick() }
            .padding(horizontal = 9.dp, vertical = 8.dp),
    ) {
        if (badges.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(bottom = 5.dp)) {
            badges.forEach { BadgeChip(it) }
        }
        val fname = s.fileName() ?: s.stream.title?.lineSequence()?.firstOrNull() ?: s.stream.name ?: ""
        Text(fname, fontSize = 11.sp, lineHeight = 15.sp, fontFamily = FontFamily.Monospace, color = Color(0xFFE2E5EC))
        val langs = s.languagesOrOriginal().joinToString("  ") { l -> listOfNotNull(Flags[l], langLabel(l)).joinToString(" ") }
        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(langs, Modifier.weight(1f), fontSize = 11.5.sp, color = Color(0xFFC9CED9), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (playing) Text("▶ Playing", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFFFF8D94))
        }
        Text(listOfNotNull(Public.streamName(s), VisualTags.size(s), hostOf(s.stream.url).takeIf { it.isNotBlank() }).joinToString(" · "),
            fontSize = 10.sp, color = Color(0xFF8A94A8), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SourcesPanel(
    vm: AppViewModel, type: String, key: String, playingUrl: String?, except: Set<String>? = null,
    quick: List<StreamItem> = emptyList(), onSwitch: (StreamItem, List<StreamItem>) -> Unit,
) {
    val texts by vm.texts.collectAsStateWithLifecycle()
    val pack by vm.badgePack.collectAsStateWithLifecycle()
    val hasQuick = except != null
    var qs by remember { mutableStateOf(quick) }
    LaunchedEffect(key, hasQuick) {
        if (hasQuick && qs.isEmpty()) qs = runCatching { vm.quickStreams(type, key) }.getOrDefault(emptyList())
    }
    var tab by remember { mutableStateOf(if (hasQuick && (playingUrl == null || quick.isEmpty() || quick.any { it.stream.url == playingUrl })) 0 else 1) }
    val first = LocalFirstFocus.current
    Column {
        if (hasQuick) {
            Row(Modifier.padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Quick Start", "All sources").forEachIndexed { i, label ->
                    val sel = tab == i
                    Text(
                        label,
                        Modifier.clip(RoundedCornerShape(18.dp))
                            .then(if (sel && first != null) Modifier.focusRequester(first) else Modifier)
                            .focusRing(RoundedCornerShape(18.dp))
                            .background(if (sel) Color.White else Color(0x1FFFFFFF))
                            .clickable { tab = i }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = if (sel) Color.Black else Color.White,
                    )
                }
            }
        }
        if (hasQuick && tab == 0) QuickSourcesList(vm, qs, playingUrl, pack, texts) { st -> onSwitch(st, qs) }
        else CompositionLocalProvider(LocalFirstFocus provides (if (hasQuick) null else first)) {
            AllSourcesList(vm, type, key, playingUrl, except, texts, pack, onSwitch)
        }
    }
}

/** Quick Start links grouped by addon: which one is playing, and what else each addon has. */
@Composable
private fun QuickSourcesList(vm: AppViewModel, list: List<StreamItem>, playingUrl: String?, pack: List<PackBadge>, texts: Map<String, String>, onPick: (StreamItem) -> Unit) {
    val fusion = isOn(texts["fusionBadges"] ?: Defaults["fusionBadges"] ?: "yes")
    if (list.isEmpty()) {
        Box(Modifier.fillMaxWidth().padding(30.dp), Alignment.Center) { CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp) }
        return
    }
    val groups = remember(list) { list.groupBy { AddonFirst.shownGroup(it) } }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        groups.forEach { (addon, links) ->
            item(key = "h:$addon") {
                Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(addon, Modifier.weight(1f), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color(0xFFB6BDCC), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val playingHere = links.any { it.stream.url == playingUrl }
                    Text(if (playingHere) "Playing · ${links.size} links" else "${links.size} links", fontSize = 12.sp,
                        color = if (playingHere) Accent else Color(0xFF8A94A8))
                }
            }
            itemsIndexed(links, key = { i, it -> "q:$addon:$i:${it.stream.url}" }) { _, s ->
                var focused by remember { mutableStateOf(false) }
                val shape = RoundedCornerShape(16.dp)
                Box(Modifier.fillMaxWidth().onFocusChanged { focused = it.hasFocus }.border(2.dp, if (focused) Color.White else Color.Transparent, shape)) {
                    StreamCard(s, fusion, true, pack, playing = s.stream.url == playingUrl, compact = true) { if (s.stream.url != playingUrl) onPick(s) }
                }
            }
        }
    }
}

@Composable
private fun AllSourcesList(
    vm: AppViewModel, type: String, key: String, playingUrl: String?, except: Set<String>?, texts: Map<String, String>,
    pack: List<PackBadge>, onSwitch: (StreamItem, List<StreamItem>) -> Unit,
) {
    var all by remember { mutableStateOf<List<StreamItem>>(emptyList()) }
    var done by remember { mutableStateOf(false) }
    var showAll by remember { mutableStateOf(false) }
    LaunchedEffect(key) { vm.streamsFlow(type, key, except = except).collect { (l, d) -> all = l; done = d } }
    // Links a slow-server addon (CNCVerse) finds later appear here by themselves.
    LaunchedEffect(key) { SlowAddons.watch(vm, type, key) }
    val slow by SlowAddons.links.collectAsStateWithLifecycle()
    val merged = remember(all, slow[key]) { (all + slow[key].orEmpty().filter { except == null || it.addonName !in except }).distinctBy { it.stream.url } }
    // While a quick play is on: only servers that play (Source Test ranking order) — dead, keeps-failing and web-page
    // servers (hubcloud & co.) are left out.
    val playable = remember(merged, except) {
        if (except == null) merged
        else merged.filter { !Ranker.isDead(it) && !Ranker.keepsFailing(it) && HostStats.penalty(it.stream.url.orEmpty()) == 0 }
            .sortedByDescending { Ranker.score(it) }
    }
    val f = remember(playable, texts["tagRules"], showAll) { if (showAll) Filtered(playable, 0, false, emptyList()) else vm.filtered(playable) }
    val fusion = isOn(texts["fusionBadges"] ?: Defaults["fusionBadges"] ?: "yes")
    val showAddon = isOn(texts["showAddonName"] ?: "yes")
    val first = LocalFirstFocus.current
    when {
        f.forcedEmpty -> Column {
            Text("No ${f.forcedLabels.joinToString(" / ")} streams for this title.", color = Color(0xFF9AA3B5))
            LoadBtn("Show all streams", true, first?.let { Modifier.focusRequester(it) } ?: Modifier) { showAll = true }
        }
        f.list.isEmpty() && done -> Text("No sources found.", color = Color(0xFF9AA3B5))
        f.list.isEmpty() -> Box(Modifier.fillMaxWidth().padding(30.dp), Alignment.Center) { CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp) }
        else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // Remote: focus starts on the first card that isn't the one playing.
            val focusUrl = f.list.firstOrNull { it.stream.url != playingUrl }?.stream?.url
            items(f.list) { s ->
                var focused by remember { mutableStateOf(false) }
                val shape = RoundedCornerShape(16.dp)
                Box(
                    Modifier.fillMaxWidth().then(if (first != null && s.stream.url == focusUrl) Modifier.focusRequester(first) else Modifier)
                        .onFocusChanged { focused = it.hasFocus }
                        .border(2.dp, if (focused) Color.White else Color.Transparent, shape),
                ) {
                    StreamCard(s, fusion, showAddon, pack, playing = s.stream.url == playingUrl, compact = true) { onSwitch(s, f.list) }
                }
            }
            if (!done) item { Box(Modifier.fillMaxWidth().padding(12.dp), Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp), color = Color.White, strokeWidth = 2.dp) } }
        }
    }
}

/**
 * Audio & Subtitles › Subtitles: two stacks — "In this video" (open) and "Online · <your languages>": only the
 * languages chosen in Settings › Playback are fetched, the first three are downloaded ahead (green dot) and switch
 * without any loading.
 */
@OptIn(UnstableApi::class)
@kotlin.OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun SubtitlesColumn(
    vm: AppViewModel, type: String, key: String, loaded: List<Subtitle>, activeUrl: String?, hasInside: Boolean,
    tracks: @Composable () -> Unit, scroll: Boolean = true,
    /** ExoPlayer only (null with VLC: the old track list is shown instead). */
    exo: Pair<Tracks, ExoPlayer>? = null, onInside: (String) -> Unit = {}, syncNote: String = "",
    onPick: (Subtitle) -> Unit,
) {
    val texts by vm.texts.collectAsStateWithLifecycle()
    val langSetting = texts["subLangs"] ?: Defaults["subLangs"] ?: "english"
    val wanted = remember(langSetting) { subLangCodes(langSetting) }
    var online by remember { mutableStateOf<List<Subtitle>?>(null) }
    var ready by remember { mutableStateOf(setOf<String>()) }
    var insideOpen by remember { mutableStateOf(true) }
    var onlineOpen by remember { mutableStateOf(BuildConfig.IS_TV || !hasInside || activeUrl != null) }
    LaunchedEffect(key, wanted) {
        val l = runCatching { vm.onlineSubtitles(type, key) }.getOrDefault(emptyList())
            .filter { o -> loaded.none { it.url == o.url } && wanted.any { w -> o.lang.lowercase().startsWith(w) } }
            .sortedBy { o -> wanted.indexOfFirst { w -> o.lang.lowercase().startsWith(w) } }
        online = l
        ready = l.filter { ExtSubs.has(it.url) }.map { it.url }.toSet()
        // The first three are downloaded ahead: picking one then shows it at once.
        for (sub in l.take(3)) if (ExtSubs.load(sub.url) != null) ready = ready + sub.url
    }
    val langTitle = langSetting.split(",").map { it.trim().replaceFirstChar { c -> c.uppercase() } }.filter { it.isNotEmpty() }.joinToString(" · ")
    Column(Modifier.fillMaxWidth().then(if (scroll) Modifier.fillMaxHeight().verticalScroll(androidx.compose.foundation.rememberScrollState()) else Modifier)) {
        // The Subtitles column in focus: a red-edged header card saying what shows now and what auto sync is doing.
        run {
            val insideOn = exo?.let { (tr, pl) ->
                val src = if (tr.groups.none { it.type == C.TRACK_TYPE_TEXT } && !pl.currentTracks.isEmpty) pl.currentTracks else tr
                src.groups.filter { it.type == C.TRACK_TYPE_TEXT }.firstNotNullOfOrNull { g -> (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let { g.getTrackFormat(it) } }
            }
            val showing = when {
                activeUrl != null -> (online?.firstOrNull { it.url == activeUrl }?.lang?.let { subLangName(it) } ?: "Online") + " · online"
                insideOn != null -> (insideOn.language?.let { subLangName(it) } ?: insideOn.label ?: "On") + " · in the video"
                else -> "Off"
            }
            val shape = RoundedCornerShape(16.dp)
            Column(Modifier.padding(top = 10.dp, bottom = 4.dp).fillMaxWidth().clip(shape)
                .background(Brush.horizontalGradient(listOf(Color(0x33E50914), Color(0x0DFFFFFF)))).border(1.dp, Color(0x66E50914), shape)
                .padding(horizontal = 14.dp, vertical = 11.dp)) {
                Text("Subtitles", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text("Showing: $showing", Modifier.padding(top = 2.dp), fontSize = 13.sp, color = Color(0xFFD5D8DF), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (activeUrl != null && syncNote.isNotBlank()) Text(syncNote, fontSize = 12.sp,
                    color = if (syncNote.contains("✓")) Color(0xFF5FE0A8) else Color(0xFFFFB4B9))
            }
        }
        if (exo == null) {
            // VLC: its own list of the tracks inside, then the online ones below.
            SubStack("In this video", null, true, {}) { tracks() }
        }
        // Two stacks as before: "In this video" (Off + the ones inside, picked automatically) and "Online · <languages>"
        // (used only when the video has none). Each row: the language, a small ⓘ, a red tick on the one showing.
        val list = online
        var sidecars: List<Pair<Tracks.Group, Int>> = emptyList()
        if (exo != null) {
            val (tr, player) = exo
            val src = if (tr.groups.none { it.type == C.TRACK_TYPE_TEXT } && !player.currentTracks.isEmpty) player.currentTracks else tr
            val off = player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT) && activeUrl == null
            val allText = src.groups.filter { it.type == C.TRACK_TYPE_TEXT }.flatMap { g -> (0 until g.length).map { g to it } }
            val inside = allText.filter { (g, i) -> !g.getTrackFormat(i).isSidecar() }
            sidecars = allText.filter { (g, i) -> g.getTrackFormat(i).isSidecar() && wanted.any { w -> g.getTrackFormat(i).language.orEmpty().lowercase().startsWith(w) } }
            val anyInsideOn = allText.any { (g, i) -> g.isTrackSelected(i) } && activeUrl == null && !off
            SubStack("In this video", inside.size.takeIf { it > 0 }?.toString(), insideOpen, { insideOpen = !insideOpen }) {
                TrackRow("Off", off || (!anyInsideOn && activeUrl == null), null, true) {
                    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
                    onInside("off")
                }
                if (inside.isEmpty()) Text("None inside this video.", Modifier.padding(horizontal = 8.dp, vertical = 6.dp), fontSize = 13.sp, color = Color(0xFF9AA3B5))
                val seen = HashMap<String, Int>()
                inside.forEach { (g, i) ->
                    val f = g.getTrackFormat(i)
                    // Just the language and its kind (SDH / Forced / CC) — never the provider's name from the label.
                    val lbl = f.label.orEmpty().lowercase()
                    val forced = (f.selectionFlags and C.SELECTION_FLAG_FORCED) != 0 || "forced" in lbl
                    val kind = when { forced -> "Forced"; "sdh" in lbl -> "SDH"; Regex("(^|[^a-z])cc([^a-z]|$)").containsMatchIn(lbl) -> "CC"; else -> null }
                    val lang = f.language?.takeIf { it.isNotBlank() && it != "und" }?.let { subLangName(it) }
                        ?: QsLanguages.entries.firstOrNull { (_, ws) -> ws.any { w -> w.length > 2 && w in lbl } }?.key?.let { langLabel(it) } ?: "Subtitles"
                    val base = lang + (kind?.let { " – $it" } ?: "")
                    val n = (seen[base] ?: 0) + 1; seen[base] = n
                    TrackRow(if (n > 1) "$base $n" else base, g.isTrackSelected(i) && activeUrl == null && !off,
                        listOfNotNull("Inside the video", kind, f.sampleMimeType?.substringAfter('/')?.uppercase()),
                        g.isTrackSupported(i)) {
                        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                            .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i)).setPreferredTextLanguage(f.language).build()
                        onInside(f.language.orEmpty())
                    }
                }
            }
        }
        SubStack("Online · $langTitle", ((list?.size ?: 0) + sidecars.size).takeIf { list != null || sidecars.isNotEmpty() }?.toString(), onlineOpen, { onlineOpen = !onlineOpen }) {
            // Subtitles that came with the link / from your subtitle addons (already loaded: switch at once).
            if (exo != null) {
                val pl = exo.second
                val seenS = HashMap<String, Int>()
                sidecars.forEach { (g, i) ->
                    val f = g.getTrackFormat(i)
                    val lang = f.language?.let { subLangName(it) } ?: "Subtitles"
                    val n = (seenS[lang] ?: 0) + 1; seenS[lang] = n
                    // Shown by the app now (sidecars become app-drawn subtitles): its tick follows that, and tapping it
                    // again does nothing (it used to switch to the player's own copy too — two subtitles flickering).
                    val src = loaded.firstOrNull { s -> f.id?.contains("side:" + s.url.hashCode()) == true }
                    val onApp = src != null && activeUrl != null && sameSubUrl(src.url, activeUrl)
                    TrackRow(if (n > 1) "$lang $n" else lang, onApp || (g.isTrackSelected(i) && activeUrl == null), listOf("Online · loaded with the video", "Switches at once"), true, ready = true) {
                        if (onApp) return@TrackRow
                        if (src != null && activeUrl != null) { onPick(src); return@TrackRow }
                        pl.trackSelectionParameters = pl.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                            .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i)).setPreferredTextLanguage(f.language).build()
                        onInside(f.language.orEmpty())
                    }
                }
            }
            when {
                list == null && sidecars.isEmpty() -> Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
                    Text("Looking for $langTitle subtitles…", Modifier.padding(start = 10.dp), fontSize = 13.sp, color = Color(0xFF9AA3B5))
                }
                list == null -> Unit
                list.isEmpty() && sidecars.isEmpty() -> Text("None found in $langTitle (Settings › Playback › Subtitle languages).", Modifier.padding(8.dp), fontSize = 13.sp, color = Color(0xFF9AA3B5))
                list.isEmpty() -> Unit
                else -> {
                    val count = HashMap<String, Int>()
                    // The subtitle playing came from another list (auto pick) or a link written differently: it's still
                    // shown first with its tick, so it's clear which one is on.
                    val shown = list.take(30)
                    if (activeUrl != null && shown.none { sameSubUrl(it.url, activeUrl) })
                        TrackRow((online?.firstOrNull { sameSubUrl(it.url, activeUrl) }?.lang?.let { subLangName(it) } ?: "Online") + " · in use", true, listOf("Auto sync on"), true, ready = true) { }
                    shown.forEach { sub ->
                        val src = when {
                            sub.url.contains("opensubtitles", true) || sub.url.contains("strem.io", true) -> "OpenSubtitles"
                            sub.id?.isNotBlank() == true -> sub.id.substringBefore(':').substringBefore('_').take(14).ifBlank { "Online" }
                            else -> "Online"
                        }
                        val lang = subLangName(sub.lang)
                        val n = (count[lang] ?: 0) + 1; count[lang] = n
                        val on = activeUrl != null && sameSubUrl(sub.url, activeUrl)
                        TrackRow(if (n > 1) "$lang $n" else lang, on,
                            listOfNotNull(src, if (sub.url in ready) "Downloaded · switches at once" else "Downloads when you pick it", if (on) "Auto sync on" else null),
                            true, ready = sub.url in ready || on) { if (!on) onPick(sub) }
                    }
                }
            }
        }
        Text("Online languages: $langTitle — change in Settings › Playback › Subtitle languages.", Modifier.padding(top = 12.dp), fontSize = 11.sp, color = Color(0xFF8A94A8))
        Spacer(Modifier.height(16.dp))
    }
}

/** Two links to the same subtitle file (one with %-escapes or extra parameters) count as one. */
fun sameSubUrl(a: String, b: String): Boolean {
    if (a == b) return true
    fun n(u: String) = runCatching { java.net.URLDecoder.decode(u, "UTF-8") }.getOrDefault(u).substringBefore('#').trimEnd('/')
    return n(a) == n(b)
}

/** A stack in the Subtitles column: a header you tap to open or close, its rows inside. */
@Composable
private fun SubStack(title: String, count: String?, open: Boolean, onToggle: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Column(Modifier.fillMaxWidth().padding(top = 8.dp).clip(shape).border(1.dp, Color(0x1AFFFFFF), shape)) {
        Row(
            Modifier.fillMaxWidth().background(Color(0x0DFFFFFF)).focusFill().clickable { onToggle() }.padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, Modifier.weight(1f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            count?.let { Text(it, Modifier.padding(end = 6.dp), fontSize = 12.sp, color = Color(0xFF8A94A8)) }
            Icon(if (open) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown, null, tint = Color(0xFFB6BDCC))
        }
        AnimatedVisibility(open) { Column(Modifier.padding(6.dp)) { content() } }
    }
}

/**
 * Audio & Subtitles › Style & timing: Adjust timing (online subtitles, by 0.1 s), Size as a slider (while you drag it
 * the panel fades away and sample lines show on the video at the real size), then colour, background and text.
 */
@Composable
private fun SubStyleColumn(
    vm: AppViewModel, offsetMs: Long, extActive: Boolean, onOffset: (Long) -> Unit, onPreview: (Boolean) -> Unit, scroll: Boolean = true,
    onSyncNow: () -> Unit = {}, onAuto: (Boolean) -> Unit = {}, syncNote: String = "",
) {
    val texts by vm.texts.collectAsStateWithLifecycle()
    fun v(k: String) = texts[k] ?: Defaults[k] ?: ""
    Column(Modifier.fillMaxWidth().then(if (scroll) Modifier.fillMaxHeight().verticalScroll(androidx.compose.foundation.rememberScrollState()) else Modifier)) {
        SubSection("Style & timing")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Adjust timing", Modifier.weight(1f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text((if (offsetMs > 0) "+" else "") + "%.1f s".format(offsetMs / 1000f), fontSize = 13.sp, color = Color(0xFFB6BDCC))
        }
        // − slider + : the buttons move it 0.1 s per tap (hold to keep moving).
        Row(verticalAlignment = Alignment.CenterVertically) {
            @Composable
            fun step(label: String, d: Long) {
                val src = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                val held by src.collectIsPressedAsState()
                val cur by rememberUpdatedState(offsetMs)
                LaunchedEffect(held) { if (held) { delay(450); while (true) { onOffset((cur + d).coerceIn(-10_000L, 10_000L)); delay(90) } } }
                Box(Modifier.size(34.dp).clip(CircleShape).background(Color(0x9E14141A)).border(1.dp, Color(0x8CE50914), CircleShape)
                    .clickable(enabled = BuildConfig.IS_TV || extActive, interactionSource = src, indication = null) { if (!extActive) return@clickable; onOffset((offsetMs + d).coerceIn(-10_000L, 10_000L)) }
                    .graphicsLayer { alpha = if (extActive) 1f else 0.4f },
                    Alignment.Center) { Text(label, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
            }
            step("−", -100L)
            if (BuildConfig.IS_TV) TvSlider(offsetMs / 1000f, { onOffset((it * 10).roundToInt() * 100L) }, -10f..10f, 0.1f, Modifier.weight(1f).padding(horizontal = 6.dp), enabled = extActive)
            else Slider(
                offsetMs / 1000f, { onOffset((it * 10).roundToInt() * 100L) }, Modifier.weight(1f).padding(horizontal = 6.dp), valueRange = -10f..10f, enabled = extActive,
                colors = SliderDefaults.colors(thumbColor = Color(0xFFE50914), activeTrackColor = Color(0xFFE50914), inactiveTrackColor = Color(0x33FFFFFF)),
            )
            step("+", 100L)
        }
        // Auto sync (listens to the speech and slides the subtitles to it) + a button to line them up right now.
        val auto = isOn(v("subAutoSync"))
        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Auto sync", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text(if (!auto) "Off" else syncNote.ifBlank { "Lines them up with the speech every 30 s" }, fontSize = 11.sp,
                    color = if (syncNote.contains("✓")) Color(0xFF5FE0A8) else Color(0xFF8A94A8))
            }
            androidx.compose.material3.Switch(auto, { vm.setText("subAutoSync", if (it) "yes" else "no"); onAuto(it) },
                colors = androidx.compose.material3.SwitchDefaults.colors(checkedTrackColor = Color(0xFFE50914), checkedThumbColor = Color.White))
        }
        Text("Sync now", Modifier.padding(top = 6.dp).clip(RoundedCornerShape(14.dp)).background(Color(0x1FE50914)).border(1.dp, Color(0x59E50914), RoundedCornerShape(14.dp))
            .clickable(enabled = BuildConfig.IS_TV || extActive) { if (extActive) onSyncNow() }.padding(horizontal = 14.dp, vertical = 8.dp).graphicsLayer { alpha = if (extActive) 1f else 0.4f },
            fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Text(if (extActive) "Subtitles early? Slide right. Late? Slide left." else "For online subtitles (pick one in the Online stack).",
            fontSize = 11.sp, color = Color(0xFF8A94A8))
        Spacer(Modifier.height(10.dp))
        val size = v("subSize").toFloatOrNull() ?: 20f
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Size", Modifier.weight(1f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text("${(size / 20f * 100).roundToInt()}%", fontSize = 13.sp, color = Color(0xFFB6BDCC))
        }
        val src = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
        val dragged by src.collectIsDraggedAsState()
        val pressed by src.collectIsPressedAsState()
        LaunchedEffect(dragged || pressed) { if (dragged || pressed) onPreview(true) else { delay(700); onPreview(false) } }
        if (BuildConfig.IS_TV) TvSlider(size, { vm.setText("subSize", it.roundToInt().toString()) }, 12f..40f, 1f)
        else Slider(
            size, { vm.setText("subSize", it.roundToInt().toString()) }, valueRange = 12f..40f, interactionSource = src,
            colors = SliderDefaults.colors(thumbColor = Color(0xFFE50914), activeTrackColor = Color(0xFFE50914), inactiveTrackColor = Color(0x33FFFFFF)),
        )
        SubSection("Look")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SubChip("Netflix style", isOn(v("subNetflix"))) { vm.setText("subNetflix", if (isOn(v("subNetflix"))) "no" else "yes") }
            // 0.9.6 (mlkitUnbundled): hidden without Google Play services; turning it on asks Play services for the model.
            val fsCtx = androidx.compose.ui.platform.LocalContext.current
            if (!BuildConfig.IS_TV && SpeakerTracker.supported(fsCtx)) SubChip("Follow the speaker · beta", isOn(v("subFollow"))) { if (!isOn(v("subFollow"))) SpeakerTracker.prepare(fsCtx); vm.setText("subFollow", if (isOn(v("subFollow"))) "no" else "yes") }
        }
        if (isOn(v("subNetflix"))) Text("Netflix style sets the font, colour and shadow; turn it off to choose your own below.", fontSize = 11.5.sp, color = Color(0xFF8A94A8))
        SubSection("Text colour")
        SubChips(listOf("White" to "#FFFFFF", "Yellow" to "#FFE14D", "Cyan" to "#6FE3FF", "Green" to "#7CFF8A", "Pink" to "#FF8FB1"), v("subColor").uppercase()) { vm.setText("subColor", it) }
        SubSection("Background")
        SubChips(listOf("None" to "#00000000", "Shadow" to "#80000000", "Black" to "#FF000000", "Grey" to "#B3333333"), v("subBg").uppercase()) { vm.setText("subBg", it) }
        SubSection("Text")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SubChip("Bold", isOn(v("subBold"))) { vm.setText("subBold", if (isOn(v("subBold"))) "no" else "yes") }
            SubChip("Outline", isOn(v("subOutline"))) { vm.setText("subOutline", if (isOn(v("subOutline"))) "no" else "yes") }
        }
        if (isOn(v("subOutline"))) {
            SubSection("Outline colour")
            SubChips(listOf("Black" to "#000000", "Dark grey" to "#333333", "Red" to "#B00020", "Blue" to "#0A3D91"), v("subOutlineColor").uppercase()) { vm.setText("subOutlineColor", it) }
        }
        Spacer(Modifier.height(20.dp))
    }
}

/** "english, hindi" → language-code prefixes to match subtitle languages ("en", "eng", "hi", "hin"…). */
fun subLangCodes(setting: String): List<String> = setting.split(",").map { it.trim().lowercase() }.filter { it.isNotEmpty() }.flatMap { name ->
    val code = java.util.Locale.getAvailableLocales().firstOrNull { it.getDisplayLanguage(java.util.Locale.ENGLISH).equals(name, true) }?.language
    listOfNotNull(code, runCatching { code?.let { java.util.Locale(it).isO3Language } }.getOrNull(), name.take(3))
}.distinct()

/**
 * Subtitles panel: the tracks in this video, "Find subtitles online" (your subtitle addons + OpenSubtitles, preferred
 * languages first) and the look of the subtitles (size, colour, background, bold, outline) — changes show at once.
 */
@Composable
private fun SubsPanel(
    vm: AppViewModel, type: String, key: String, loaded: List<Subtitle>,
    tracks: @Composable () -> Unit, onPick: (Subtitle) -> Unit,
) {
    val texts by vm.texts.collectAsStateWithLifecycle()
    fun v(k: String) = texts[k] ?: Defaults[k] ?: ""
    var online by remember { mutableStateOf<List<Subtitle>?>(null) }
    var searching by remember { mutableStateOf(false) }
    var openLang by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val prefs = remember(texts["qsLangs"]) {
        (listOf("en", "eng", "english") + v("qsLangs").split(",").map { it.trim().lowercase() }).distinct()
    }

    Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
        SubSection("In this video")
        Column(Modifier.heightIn(max = 230.dp)) { tracks() }

        SubSection("Find subtitles online")
        when {
            online == null -> SubChip(if (searching) "Searching…" else "Search OpenSubtitles & your addons", selected = false) {
                if (!searching) {
                    searching = true
                    scope.launch {
                        online = runCatching { vm.onlineSubtitles(type, key) }.getOrDefault(emptyList())
                            .filter { o -> loaded.none { it.url == o.url } }
                        searching = false
                    }
                }
            }
            online!!.isEmpty() -> Text("No more subtitles found for this title.", fontSize = 13.sp, color = Color(0xFF9AA3B5))
            else -> {
                val byLang = remember(online) {
                    val rank = { code: String -> val l = code.lowercase(); prefs.indexOfFirst { p -> l.startsWith(p.take(2)) }.let { if (it < 0) 99 else it } }
                    online!!.groupBy { subLangName(it.lang) }.entries.toList()
                        .sortedWith(compareBy<Map.Entry<String, List<Subtitle>>> { rank(it.value.first().lang) }.thenBy { it.key })
                }
                Text("${online!!.size} found · tap one to add it", fontSize = 12.sp, color = Color(0xFF8A94A8), modifier = Modifier.padding(bottom = 6.dp))
                byLang.forEach { (lang, list) ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).focusFill().clickable { openLang = if (openLang == lang) null else lang }
                            .padding(vertical = 10.dp, horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(lang, Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text("${list.size}", fontSize = 12.sp, color = Color(0xFF8A94A8))
                        Icon(if (openLang == lang) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown, null, tint = Color(0xFFB6BDCC))
                    }
                    if (openLang == lang) list.take(25).forEachIndexed { i, sub ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).focusFill().clickable { onPick(sub) }
                                .padding(vertical = 9.dp, horizontal = 20.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Default.ClosedCaption, null, Modifier.size(16.dp), tint = Color(0xFFB6BDCC))
                            Spacer(Modifier.width(10.dp))
                            Text("$lang ${i + 1}", Modifier.weight(1f), fontSize = 14.sp)
                            Text(if (sub.url.contains("opensubtitles", true)) "OpenSubtitles" else "Addon", fontSize = 11.sp, color = Color(0xFF8A94A8))
                        }
                    }
                }
            }
        }

        SubSection("Size")
        SubChips(listOf("Small" to "16", "Medium" to "20", "Large" to "26", "Extra large" to "32"), v("subSize")) { vm.setText("subSize", it) }
        SubSection("Look")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SubChip("Netflix style", isOn(v("subNetflix"))) { vm.setText("subNetflix", if (isOn(v("subNetflix"))) "no" else "yes") }
            // 0.9.6 (mlkitUnbundled): hidden without Google Play services; turning it on asks Play services for the model.
            val fsCtx = androidx.compose.ui.platform.LocalContext.current
            if (!BuildConfig.IS_TV && SpeakerTracker.supported(fsCtx)) SubChip("Follow the speaker · beta", isOn(v("subFollow"))) { if (!isOn(v("subFollow"))) SpeakerTracker.prepare(fsCtx); vm.setText("subFollow", if (isOn(v("subFollow"))) "no" else "yes") }
        }
        if (isOn(v("subNetflix"))) Text("Netflix style sets the font, colour and shadow; turn it off to choose your own below.", fontSize = 11.5.sp, color = Color(0xFF8A94A8))
        SubSection("Text colour")
        SubChips(listOf("White" to "#FFFFFF", "Yellow" to "#FFE14D", "Cyan" to "#6FE3FF", "Green" to "#7CFF8A", "Pink" to "#FF8FB1"), v("subColor").uppercase()) { vm.setText("subColor", it) }
        SubSection("Background")
        SubChips(listOf("None" to "#00000000", "Shadow" to "#80000000", "Black" to "#FF000000", "Grey" to "#B3333333"), v("subBg").uppercase()) { vm.setText("subBg", it) }
        SubSection("Style")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SubChip("Bold", isOn(v("subBold"))) { vm.setText("subBold", if (isOn(v("subBold"))) "no" else "yes") }
            SubChip("Outline", isOn(v("subOutline"))) { vm.setText("subOutline", if (isOn(v("subOutline"))) "no" else "yes") }
        }
        if (isOn(v("subOutline"))) {
            SubSection("Outline colour")
            SubChips(listOf("Black" to "#000000", "Dark grey" to "#333333", "Red" to "#B00020", "Blue" to "#0A3D91"), v("subOutlineColor").uppercase()) { vm.setText("subOutlineColor", it) }
        }
        Spacer(Modifier.height(20.dp))
    }
}

/** "eng" / "en" / "hin" → English / Hindi (falls back to the code). */
private fun subLangName(code: String): String =
    runCatching { java.util.Locale(code.trim()).displayLanguage }.getOrNull()?.takeIf { it.isNotBlank() && !it.equals(code.trim(), true) }
        ?: code.replaceFirstChar { it.uppercase() }

@Composable
private fun SubSection(text: String) =
    Text(text, Modifier.padding(top = 16.dp, bottom = 8.dp), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF8A94A8))

@Composable
private fun SubChips(options: List<Pair<String, String>>, current: String, onPick: (String) -> Unit) {
    // Two rows at most, wrapping by hand (no FlowRow needed).
    options.chunked(3).forEach { row ->
        Row(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEach { (label, value) -> SubChip(label, value.equals(current, ignoreCase = true)) { onPick(value) } }
        }
    }
}

@Composable
private fun SubChip(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Text(
        label,
        modifier.clip(shape).focusRing(shape).background(if (selected) Color.White else Color(0x1FFFFFFF))
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (selected) Color.Black else Color.White, maxLines = 1,
    )
}

/** Episodes pop-up: scales in with a spring, season chips on top, "Now playing" on the current episode. */
@Composable
private fun EpisodesPopup(
    visible: Boolean, episodes: List<Video>, currentId: String, showName: String,
    maxW: androidx.compose.ui.unit.Dp, maxH: androidx.compose.ui.unit.Dp,
    onClose: () -> Unit, watched: (String) -> Float? = { null }, onMenu: ((Video) -> Unit)? = null, menuOpen: Boolean = false, onPick: (Video) -> Unit,
) {
    val prog = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(visible) {
        if (visible) prog.animateTo(1f, spring(dampingRatio = 0.8f, stiffness = 380f)) else prog.animateTo(0f, tween(200))
    }
    if (!visible && prog.value <= 0.01f) return
    val seasons = remember(episodes) { episodes.mapNotNull { it.season }.distinct().sorted() }
    val currentSeason = episodes.firstOrNull { it.id == currentId }?.season ?: seasons.firstOrNull() ?: 1
    var season by remember(currentSeason) { mutableIntStateOf(currentSeason) }
    // TV 0.9.10: ◀ ▶ on an episode switches season and lands on the same episode number (else the season's last one).
    var wantEp by remember(currentSeason) { mutableStateOf<Int?>(null) }
    var keySwitch by remember { mutableIntStateOf(0) }
    LaunchedEffect(visible) { if (visible) { season = currentSeason; wantEp = null } }
    val list = remember(episodes, season) { episodes.filter { it.season == season } }
    val listState = rememberLazyListState()
    val seasonRow = rememberLazyListState()
    val focusId = wantEp?.let { n -> (list.firstOrNull { it.episode == n } ?: list.lastOrNull())?.id }
        ?: list.firstOrNull { it.id == currentId }?.id ?: list.firstOrNull()?.id
    LaunchedEffect(season, visible) {
        if (!visible) return@LaunchedEffect
        val i = list.indexOfFirst { it.id == focusId }
        if (i > 0) listState.scrollToItem((i - 1).coerceAtLeast(0)) else if (i == 0) listState.scrollToItem(0)
        seasons.indexOf(season).takeIf { it >= 0 }?.let { runCatching { seasonRow.animateScrollToItem((it - 1).coerceAtLeast(0)) } }
    }
    fun stepSeason(d: Int, from: Video): Boolean {
        val i = seasons.indexOf(season) + d
        if (i !in seasons.indices) return false
        wantEp = from.episode; season = seasons[i]; keySwitch++
        return true
    }
    // Remote: focus starts on the episode playing (else the season's first one) and stays inside the pop-up.
    val epFocus = remember { FocusRequester() }
    val popScope = rememberCoroutineScope()
    var popHasFocus by remember { mutableStateOf(false) }
    LaunchedEffect(keySwitch) {
        if (keySwitch == 0) return@LaunchedEffect
        for (i in 0 until 12) { delay(50); if (runCatching { epFocus.requestFocus() }.isSuccess) break }
    }
    LaunchedEffect(visible) {
        if (!visible) return@LaunchedEffect
        popHasFocus = false
        for (i in 0 until 30) { delay(80); if (popHasFocus) break; runCatching { epFocus.requestFocus() } }
    }
    val shape = RoundedCornerShape(28.dp)
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = prog.value.coerceIn(0f, 1f) }.background(Color(0xA6000000))
            .noFocus().clickable(interactionSource = noRipple, indication = null) { onClose() })
        Column(
            Modifier.align(Alignment.Center)
                .width((maxW * 0.86f).coerceAtMost(820.dp)).height((maxH * 0.84f))
                .graphicsLayer {
                    val v = prog.value
                    alpha = v.coerceIn(0f, 1f); scaleX = 0.9f + 0.1f * v; scaleY = scaleX
                }
                .clip(shape)
                .background(Brush.verticalGradient(listOf(Color(0xF21C1C22), Color(0xF5121216))))
                .border(1.dp, Brush.linearGradient(listOf(Color(0x33FFFFFF), Color(0x0AFFFFFF))), shape)
                .onFocusChanged {
                    val had = popHasFocus
                    popHasFocus = it.hasFocus
                    if (had && !it.hasFocus) popScope.launch { delay(60); if (visible && !popHasFocus && !menuOpen) runCatching { epFocus.requestFocus() } }
                }
                .noFocus()
                .clickable(interactionSource = noRipple, indication = null) {}
                .padding(top = 18.dp, bottom = 10.dp),
        ) {
            Row(Modifier.padding(horizontal = 22.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Episodes", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    if (showName.isNotBlank()) Text(showName, fontSize = 13.sp, color = Color(0xFF9AA3B5), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box(Modifier.size(36.dp).clip(CircleShape).background(Color(0x1FFFFFFF)).focusRing(CircleShape).clickable { onClose() }, Alignment.Center) {
                    Icon(Icons.Default.Close, "Close", Modifier.size(20.dp))
                }
            }
            LazyRow(state = seasonRow, contentPadding = PaddingValues(horizontal = 22.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(seasons) { sn ->
                    val on = sn == season
                    Text(
                        "Season $sn" + if (sn == currentSeason) " •" else "",
                        Modifier.clip(RoundedCornerShape(20.dp)).background(if (on) Color.White else Color(0x1AFFFFFF))
                            .focusRing(RoundedCornerShape(20.dp), 2.dp, if (on) Accent else Color.White).clickable { season = sn }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = if (on) Color.Black else Color.White,
                    )
                }
            }
            LazyColumn(state = listState, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(list, key = { _, e -> e.id }) { _, ep ->
                    val now = ep.id == currentId
                    val rs = RoundedCornerShape(18.dp)
                    var focused by remember { mutableStateOf(false) }
                    Row(
                        Modifier.fillMaxWidth().clip(rs).background(if (focused) Color(0x26FFFFFF) else if (now) Accent.copy(alpha = 0.14f) else Color(0x0DFFFFFF))
                            .border(if (focused) 2.dp else 1.dp, if (focused) Color.White else if (now) Accent.copy(alpha = 0.7f) else Color.Transparent, rs)
                            .then(if (ep.id == focusId) Modifier.focusRequester(epFocus) else Modifier)
                            .onFocusChanged { focused = it.isFocused }
                            .then(if (BuildConfig.IS_TV) Modifier.onPreviewKeyEvent { e ->
                                if (e.type != KeyEventType.KeyDown) false
                                else when (e.key) { Key.DirectionLeft -> stepSeason(-1, ep); Key.DirectionRight -> stepSeason(1, ep); else -> false }
                            } else Modifier)
                            .then(if (BuildConfig.IS_TV && onMenu != null) Modifier.okLongPress { onMenu(ep) } else Modifier)
                            .clickable { onPick(ep) }.padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.width(150.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)).background(Color(0xFF22222A))) {
                            AsyncImage(ep.thumbnail, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            if (now) Box(Modifier.fillMaxSize().background(Color(0x66000000)), Alignment.Center) {
                                Icon(Icons.Default.GraphicEq, null, Modifier.size(28.dp), tint = Color.White)
                            }
                            // How much of this episode you've watched.
                            watched(ep.id)?.takeIf { it > 0.01f }?.let { f ->
                                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color(0x66FFFFFF))) {
                                    Box(Modifier.fillMaxHeight().fillMaxWidth(f).background(BrandRed))
                                }
                            }
                        }
                        Column(Modifier.weight(1f).padding(start = 14.dp, end = 6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("E${ep.episode}", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color(0xFF9AA3B5))
                                if (!now) watched(ep.id)?.takeIf { it > 0.01f }?.let { f ->
                                    Text(if (f >= 0.95f) "Watched" else "${(f * 100).toInt()}% watched", Modifier.padding(start = 8.dp), fontSize = 11.sp, color = Color(0xFFB6BDCC))
                                }
                                if (now) Text("NOW PLAYING", Modifier.padding(start = 8.dp).clip(RoundedCornerShape(6.dp)).background(Accent)
                                    .padding(horizontal = 6.dp, vertical = 2.dp), fontSize = 10.sp, fontWeight = FontWeight.Bold, color = OnAccent, letterSpacing = 0.5.sp)
                            }
                            Text(ep.title ?: ep.name ?: "Episode ${ep.episode}", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 2.dp))
                            (ep.overview ?: ep.description)?.takeIf { it.isNotBlank() }?.let {
                                Text(it, fontSize = 12.sp, color = Color(0xFFB6BDCC), maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 16.sp, modifier = Modifier.padding(top = 2.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

/** One card in Watch Next. */
private data class WnItem(val key: String, val title: String, val sub: String?, val image: String?, val ep: Video? = null, val rec: TmRec? = null, val meta: Meta? = null)

/**
 * Watch Next (player): "Up next" episodes of this show, then "More like this" (TMDB recommendations, else your Home rows).
 * Slides up from the bottom; the remote stays inside; Back closes it.
 */
@Composable
private fun WatchNextOverlay(
    vm: AppViewModel, visible: Boolean, meta: Meta?, type: String, key: String, episodes: List<Video>,
    onClose: () -> Unit, onEpisode: (Video) -> Unit,
    // Phones: dragging the sheet (dy px, sheet height px) and letting go (vertical speed, px/s, down = +).
    onDrag: (Float, Float) -> Unit = { _, _ -> }, onDragEnd: (Float) -> Unit = {}, dragging: () -> Boolean = { false },
    onTitle: (Meta) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var similar by remember(key) { mutableStateOf<List<WnItem>?>(null) }
    LaunchedEffect(visible, key) {
        if (!visible || similar != null) return@LaunchedEffect
        val imdb = key.substringBefore(":")
        val fromTmdb = runCatching {
            val info = vm.tmdbInfo(imdb, type)
            if (info == null) emptyList() else vm.likedCandidates(imdb, info).map { r ->
                WnItem("t:${r.kind}${r.tmdbId}", r.title, listOfNotNull(r.year, if (r.kind == "tv") "Series" else "Movie").joinToString(" · "), r.poster, rec = r)
            }
        }.getOrDefault(emptyList())
        similar = fromTmdb.ifEmpty {
            vm.shelves.value.flatMap { it.items }.filter { it.id != imdb && (it.type == "movie" || it.type == "series") }.distinctBy { it.id }.take(20)
                .map { m -> WnItem("m:${m.id}", m.name, listOfNotNull(m.releaseInfo, if (m.type == "series") "Series" else "Movie").joinToString(" · "), m.poster, meta = m) }
        }
    }
    val upNext = remember(episodes, key) {
        val i = episodes.indexOfFirst { it.id == key }
        if (i < 0) emptyList() else episodes.drop(i + 1).take(8).map { e ->
            WnItem("e:${e.id}", "S${e.season} E${e.episode}" + (e.title ?: e.name)?.let { " · $it" }.orEmpty(), null, e.thumbnail ?: meta?.background, ep = e)
        }
    }
    val firstFr = remember { FocusRequester() }
    var hasFocus by remember { mutableStateOf(false) }
    LaunchedEffect(visible, similar, upNext) {
        if (!visible) return@LaunchedEffect
        for (i in 0 until 25) { delay(80); if (hasFocus) break; runCatching { firstFr.requestFocus() } }
    }
    fun pick(it: WnItem) {
        val ep = it.ep
        val mt = it.meta
        when {
            ep != null -> onEpisode(ep)
            mt != null -> onTitle(mt)
            it.rec != null -> scope.launch {
                val r = it.rec ?: return@launch
                val imdb = vm.tmdbToImdb(r)
                if (imdb == null) Snack.show("Couldn't open ${r.title}")
                else onTitle(Meta(id = imdb, type = if (r.kind == "tv") "series" else "movie", name = r.title, poster = r.poster))
            }
        }
    }
    val epProg by vm.epProgress.collectAsState()
    val prog by vm.progress.collectAsState()
    fun watched(id: String): Float? = (prog.firstOrNull { it.key == id } ?: epProg[id])?.let { s -> if (s.durationMs > 0) (s.positionMs.toFloat() / s.durationMs).coerceIn(0f, 1f) else null }
    AnimatedVisibility(visible, Modifier.fillMaxSize(), enter = fadeIn(tween(200)), exit = fadeOut(tween(200))) {
        BoxWithConstraints(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x33000000), 0.45f to Color(0xB3000000), 1f to Color(0xF2000000)))
            .noFocus()) {
            val sheetH = constraints.maxHeight.toFloat()
            val sheetMinH = maxHeight
            val scroll = androidx.compose.foundation.rememberScrollState()
            // Phones: when the list can't scroll any further, the drag moves the whole sheet (it follows the finger both ways).
            val sheetScroll = remember(sheetH) {
                object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
                    override fun onPreScroll(available: Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): Offset {
                        if (BuildConfig.IS_TV || !dragging() || available.y >= 0f) return Offset.Zero
                        onDrag(available.y, sheetH); return Offset(0f, available.y)   // pulling back up first re-opens the sheet
                    }
                    override fun onPostScroll(consumed: Offset, available: Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): Offset {
                        if (BuildConfig.IS_TV || available.y <= 0f || source != androidx.compose.ui.input.nestedscroll.NestedScrollSource.UserInput) return Offset.Zero
                        onDrag(available.y, sheetH); return Offset(0f, available.y)
                    }
                    override suspend fun onPreFling(available: androidx.compose.ui.unit.Velocity): androidx.compose.ui.unit.Velocity {
                        if (BuildConfig.IS_TV || !dragging()) return androidx.compose.ui.unit.Velocity.Zero
                        onDragEnd(available.y); return available
                    }
                }
            }
            Column(Modifier.fillMaxSize().nestedScroll(sheetScroll).verticalScroll(scroll)) {
            Column(
                Modifier.fillMaxWidth().heightIn(min = sheetMinH)
                    .clickable(interactionSource = noRipple, indication = null) { onClose() }
                    .padding(top = 24.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.Bottom,
            ) {
            Column(
                Modifier.fillMaxWidth()
                    .onFocusChanged {
                        val had = hasFocus
                        hasFocus = it.hasFocus
                        if (had && !it.hasFocus) scope.launch { delay(60); if (visible && !hasFocus) runCatching { firstFr.requestFocus() } }
                    },
            ) {
                Text("Watch Next", Modifier.padding(start = 40.dp, bottom = 6.dp), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                var first = true
                if (upNext.isNotEmpty()) {
                    Text("Up next", Modifier.padding(start = 40.dp, top = 6.dp, bottom = 8.dp), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFB6BDCC))
                    val isFirst = first; first = false
                    WnRow(upNext, wide = true, firstFr = if (isFirst) firstFr else null, progressOf = { it.ep?.id?.let(::watched) }) { pick(it) }
                }
                val sim = similar
                Text("More like this", Modifier.padding(start = 40.dp, top = 12.dp, bottom = 8.dp), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFB6BDCC))
                when {
                    sim == null -> CircularProgressIndicator(Modifier.padding(start = 40.dp).size(24.dp), color = Color.White, strokeWidth = 2.dp)
                    sim.isEmpty() -> Text("Nothing to suggest yet.", Modifier.padding(start = 40.dp), fontSize = 13.sp, color = Color(0xFF9AA3B5))
                    else -> WnRow(sim, wide = false, firstFr = if (first) firstFr else null) { pick(it) }
                }
            }
            }
            }
        }
    }
}

@Composable
private fun WnRow(items: List<WnItem>, wide: Boolean, firstFr: FocusRequester?, progressOf: (WnItem) -> Float? = { null }, onPick: (WnItem) -> Unit) {
    LazyRow(contentPadding = PaddingValues(horizontal = 40.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        itemsIndexed(items, key = { _, it -> it.key }) { i, it ->
            var focused by remember { mutableStateOf(false) }
            val shape = RoundedCornerShape(12.dp)
            // TV: a poster opens up when focused — the poster plus its title, year and rating beside it.
            if (BuildConfig.IS_TV && !wide) { TvWnPoster(it, i == 0 && firstFr != null, firstFr) { onPick(it) }; return@itemsIndexed }
            Column(Modifier.width(if (wide) 200.dp else 100.dp)) {
                Box(
                    Modifier.fillMaxWidth().aspectRatio(if (wide) 16f / 9f else 2f / 3f)
                        .graphicsLayer { val sc = if (focused) 1.06f else 1f; scaleX = sc; scaleY = sc }
                        .then(if (i == 0 && firstFr != null) Modifier.focusRequester(firstFr) else Modifier)
                        .onFocusChanged { f -> focused = f.isFocused }
                        .clip(shape).background(Color(0xFF1E1F26))
                        .border(if (focused) 2.dp else 0.dp, if (focused) Color.White else Color.Transparent, shape)
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onPick(it) },
                ) {
                    AsyncImage(it.image, it.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    if (wide) Box(Modifier.align(Alignment.Center).size(38.dp).clip(CircleShape).background(Color(0x80000000)), Alignment.Center) {
                        Icon(Icons.Default.PlayArrow, null, Modifier.size(22.dp), tint = Color.White)
                    }
                    // How much of this episode you've watched.
                    progressOf(it)?.takeIf { f -> f > 0.01f }?.let { f ->
                        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color(0x66FFFFFF))) {
                            Box(Modifier.fillMaxHeight().fillMaxWidth(f).background(BrandRed))
                        }
                    }
                }
                Text(it.title, Modifier.padding(top = 6.dp), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                it.sub?.let { sub -> Text(sub, fontSize = 11.sp, color = Color(0xFF9AA3B5), maxLines = 1) }
            }
        }
    }
}

/** TV Watch Next poster: 116 wide; focused it opens to 330 with the title, year / kind and TMDB score beside the poster. */
@Composable
private fun TvWnPoster(it: WnItem, first: Boolean, firstFr: FocusRequester?, onPick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val w by androidx.compose.animation.core.animateDpAsState(if (focused) 330.dp else 116.dp, tween(200), label = "wnW")
    val shape = RoundedCornerShape(12.dp)
    Column(Modifier.width(w)) {
        Row(
            Modifier.fillMaxWidth().height(174.dp)
                .then(if (first && firstFr != null) Modifier.focusRequester(firstFr) else Modifier)
                .onFocusChanged { f -> focused = f.isFocused }
                .clip(shape).background(if (focused) Color(0xF2141519) else Color(0xFF1E1F26))
                .border(2.dp, if (focused) TvFocusEdge else Color.Transparent, shape)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onPick() },
        ) {
            AsyncImage(it.image, it.title, Modifier.width(116.dp).fillMaxHeight().clip(shape), contentScale = ContentScale.Crop)
            if (focused) Column(Modifier.weight(1f).fillMaxHeight().padding(12.dp), verticalArrangement = Arrangement.Bottom) {
                Text(it.title, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, maxLines = 3, overflow = TextOverflow.Ellipsis, lineHeight = 18.sp)
                it.sub?.let { sub -> Text(sub, Modifier.padding(top = 4.dp), fontSize = 11.sp, color = Color(0xFFC9CED8), maxLines = 1) }
                it.rec?.score?.takeIf { s -> s > 0 }?.let { sc -> Text("★ %.1f".format(sc), Modifier.padding(top = 4.dp), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFFF5C518)) }
                it.meta?.imdbRating?.takeIf { r -> r.isNotBlank() }?.let { r -> Text("IMDb $r", Modifier.padding(top = 4.dp), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFFF5C518)) }
                Text("▶  OK to play", Modifier.padding(top = 8.dp), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFE6E8EE))
            }
        }
        if (!focused) Text(it.title, Modifier.padding(top = 6.dp), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Audio / subtitle lists when the VLC engine is playing. */
@Composable
private fun VlcTrackList(v: VlcEngine, audio: Boolean, tick: Int) {
    var refresh by remember { mutableIntStateOf(0) }
    val list = remember(tick, refresh) { if (audio) v.audioTracks() else v.subTracks() }
    val cur = remember(tick, refresh) { if (audio) v.audioTrack else v.subTrack }
    if (list.isEmpty()) {
        Text(if (audio) "Only one audio track." else "No subtitles in this stream.", color = Color(0xFF9AA3B5))
        return
    }
    val rows = (if (!audio) listOf("Off" to (cur < 0)) else emptyList()) + list.map { it.second to (it.first == cur) }
    OptionList(rows) { i ->
        if (!audio && i == 0) v.selectSub(-1)
        else { val id = list[if (audio) i else i - 1].first; if (audio) v.selectAudio(id) else v.selectSub(id) }
        refresh++
    }
}


/** The play / pause in the middle of the phone player: a clean, flat, see-through circle with a bold icon and a soft press. */
@Composable
private fun CenterPlayPause(playing: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val press = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val scale by androidx.compose.animation.core.animateFloatAsState(if (pressed) 0.9f else 1f, androidx.compose.animation.core.spring(dampingRatio = 0.5f, stiffness = 600f), label = "ppScale")
    Box(
        // StreamX: no circle behind it — just the icon (brighter with a glow while pressed).
        modifier.size(76.dp)
            .graphicsLayer { val k = if (pressed) 1.12f else scale; scaleX = k; scaleY = k }
            .softGlow(pressed)
            .clickable(interactionSource = press, indication = null, onClickLabel = if (playing) "Pause" else "Play", onClick = onClick),
        Alignment.Center,
    ) {
        androidx.compose.animation.Crossfade(playing, label = "pp") { pl ->
            Icon(if (pl) Icons.Rounded.RoundedPause else Icons.Rounded.RoundedPlay, if (pl) "Pause" else "Play", Modifier.size(44.dp), tint = Color.White)
        }
    }
}

/**
 * Changing source / language / quality mid-video: a glass capsule with a red ring that fills with the real loading
 * progress (percentage inside) and where the video continues; a soft light sweeps across while it loads.
 */
@Composable
private fun SwitchCapsule(progress: Float, at: Long, modifier: Modifier = Modifier) {
    val p by androidx.compose.animation.core.animateFloatAsState(progress.coerceIn(0f, 1f), tween(300), label = "swp")
    val sheen = rememberInfiniteTransition(label = "sheen")
    val x by sheen.animateFloat(-1f, 2f, infiniteRepeatable(tween(1600, easing = FastOutSlowInEasing)), label = "sx")
    // TV 0.9.4, phones 0.9.75: no "Continuing from" pill on a stream change — just a plain ring in the middle.
    if (true) {
        Box(modifier.size(54.dp).clip(CircleShape).background(Color(0x8C000000)), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(40.dp), color = Color.White, strokeWidth = 3.dp, trackColor = Color(0x29FFFFFF))
        }
        return
    }
    val shape = RoundedCornerShape(50)
    Row(
        modifier.clip(shape).background(Color(0xA614141A)).border(1.dp, Color(0x8CE50914), shape)
            .drawWithContent {
                drawContent()
                drawRect(Brush.linearGradient(listOf(Color.Transparent, Color(0x17FFFFFF), Color.Transparent),
                    start = Offset(size.width * x - size.width * 0.3f, 0f), end = Offset(size.width * x + size.width * 0.3f, size.height)))
            }
            .padding(start = 10.dp, end = 22.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(progress = { p }, modifier = Modifier.fillMaxSize(), color = Color(0xFFE50914), strokeWidth = 3.dp,
                trackColor = Color(0x24FFFFFF), strokeCap = androidx.compose.ui.graphics.StrokeCap.Round)
            Text("${(p * 100).toInt()}%", fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(12.dp))
        Text("Continuing from ${fmtTime(at)}", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFF2F2F4))
    }
}

private data class UpgradeOffer(val item: StreamItem, val is4k: Boolean)

/** 0.9.9 (addonFirst, Turbo wording): what an upgrade goes to — "1080p", "1080p 60 fps", "HDR"; null = unknown (old label). */
private fun upgradeTarget(s: StreamItem): String? {
    if (!Feature.addonFirst) return null
    val r = s.effectiveRes()
    val q = when { r >= 2160 -> "4K"; r >= 1440 -> "1440p"; r >= 1080 -> "1080p"; r >= 720 -> "720p"; else -> null }
    val fps60 = Regex("(?i)\\b(50|59|60)\\s?fps\\b").containsMatchIn(listOfNotNull(s.stream.name, s.stream.title, s.stream.description, s.stream.behaviorHints?.filename).joinToString(" "))
    val hdr = HdrRule.named(s)
    return when {
        q != null && fps60 -> "$q 60 fps"
        q != null && hdr -> "$q HDR"
        q != null -> q
        hdr -> "HDR"
        else -> null
    }
}

/**
 * "Upgrade to 4K" (4K bold in StreamX red) / "Upgrade quality": the size of Skip intro, glass with a red edge; the ring
 * counts down the seconds of the better file still saved ahead (38 → 1).
 */
@Composable
private fun UpgradePill(is4k: Boolean, left: Int, target: String? = null, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    val frac by animateFloatAsState(left / 30f, tween(450), label = "upLeft")
    Row(
        Modifier.padding(bottom = 10.dp).height(40.dp).tvPillRing().shadow(16.dp, shape, ambientColor = Color(0x99E50914), spotColor = Color(0x99E50914))
            .clip(shape).background(Color(0x9E14141A)).border(1.dp, Color(0x8CE50914), shape).clickable(enabled = !BuildConfig.IS_TV || TouchInput.on) { onClick() }
            .padding(start = 6.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxSize(), color = Color(0xFFE50914), strokeWidth = 2.5.dp,
                trackColor = Color(0x29FFFFFF), strokeCap = androidx.compose.ui.graphics.StrokeCap.Round)
            Text("$left", fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(9.dp))
        if (is4k) {
            Text("Upgrade to ", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text("4K", fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFFFF4B55))
        } else if (target != null) {
            // 0.9.9 (addonFirst): the Turbo wording — the target itself ("Upgrade to 1080p"), never a generic label.
            Text("Upgrade to ", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(target, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFFFF4B55))
        } else Text("Upgrade quality", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Notes when a finger is on these controls (they then stay up), without taking the touch from them. */
private fun Modifier.watchTouch(onChange: (Boolean) -> Unit): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        var down = false
        while (true) {
            val e = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
            val now = e.changes.any { it.pressed }
            if (now != down) { down = now; onChange(now) }
        }
    }
}

/** Fades the button row out at an edge only where more buttons are hidden behind it. */
private fun Modifier.railFade(scroll: androidx.compose.foundation.ScrollState): Modifier =
    graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val f = 28.dp.toPx()
            if (scroll.value > 0) drawRect(
                Brush.horizontalGradient(0f to Color.Transparent, 1f to Color.Black, startX = 0f, endX = f),
                size = Size(f, size.height), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
            )
            if (scroll.value < scroll.maxValue) drawRect(
                Brush.horizontalGradient(0f to Color.Black, 1f to Color.Transparent, startX = size.width - f, endX = size.width),
                topLeft = Offset(size.width - f, 0f), size = Size(f, size.height), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
            )
        }


/** Audio boost (LoudnessEnhancer) and Night mode (a soft compressor that tames loud scenes and lifts dialogue). */
object SoundFx {
    private var boostFx: android.media.audiofx.LoudnessEnhancer? = null
    private var nightFx: android.media.audiofx.DynamicsProcessing? = null
    private var session = 0

    fun apply(sessionId: Int, boost: Boolean, night: Boolean) {
        if (sessionId <= 0) return
        if (sessionId != session) { release(); session = sessionId }
        runCatching {
            if (boost) {
                val fx = boostFx ?: android.media.audiofx.LoudnessEnhancer(sessionId).also { boostFx = it }
                fx.setTargetGain(700) // +7 dB
                fx.enabled = true
            } else boostFx?.enabled = false
        }
        runCatching {
            if (night && android.os.Build.VERSION.SDK_INT >= 28) {
                val fx = nightFx ?: run {
                    val cfg = android.media.audiofx.DynamicsProcessing.Config.Builder(
                        android.media.audiofx.DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2,
                        false, 0, false, 0, false, 0, true,
                    ).build()
                    android.media.audiofx.DynamicsProcessing(0, sessionId, cfg).also { nightFx = it }
                }
                // Loud parts are held back above -26 dB, then everything is lifted: explosions softer, voices louder.
                fx.setLimiterAllChannelsTo(android.media.audiofx.DynamicsProcessing.Limiter(true, true, 0, 2f, 120f, 6f, -26f, 12f))
                fx.enabled = true
            } else if (android.os.Build.VERSION.SDK_INT >= 28) nightFx?.enabled = false
        }
    }

    fun release() {
        runCatching { boostFx?.release() }; boostFx = null
        runCatching { if (android.os.Build.VERSION.SDK_INT >= 28) nightFx?.release() }; nightFx = null
        session = 0
    }
}

/** Picture-in-picture: the player keeps playing in a small window (button in the player, or when you go Home while playing). */
object PipState {
    @Volatile var playerOpen = false
    @Volatile var playing = false

    fun supported(ctx: android.content.Context): Boolean =
        android.os.Build.VERSION.SDK_INT >= 26 && ctx.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)

    fun enter(act: Activity, size: androidx.media3.common.VideoSize? = null) {
        if (android.os.Build.VERSION.SDK_INT < 26) return
        runCatching {
            val w = size?.width?.takeIf { it > 0 } ?: 16
            val h = size?.height?.takeIf { it > 0 } ?: 9
            // Android allows aspect ratios between 1:2.39 and 2.39:1.
            val ratio = (w.toFloat() / h).coerceIn(0.42f, 2.39f)
            val r = android.util.Rational((ratio * 1000).toInt(), 1000)
            act.enterPictureInPictureMode(android.app.PictureInPictureParams.Builder().setAspectRatio(r).build())
        }
    }
}


/** A compact switch row in the player's Audio column. */
@Composable
private fun SoundToggle(title: String, sub: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onChange(!on) }.padding(vertical = 6.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(sub, fontSize = 11.sp, color = Color(0xFF9AA1AE))
        }
        androidx.compose.material3.Switch(on, onChange)
    }
}


/** A quick / lower-quality file worth upgrading from: MovieBox, a streaming playlist, or a file under Full HD. */
private fun StreamItem.belowFullHd(): Boolean = isMovieBox() || isPlaylist() || effectiveRes() in 1..1079 || effectiveRes() <= 0


/**
 * Subtitles inside the video often carry their own place on screen, so the bottom padding alone never moved them.
 * Text lines placed near the bottom go back to the normal (padded) place; picture subtitles (PGS / VobSub) are moved up
 * by the same amount the controls need. Lines placed at the top (signs, songs) stay where they are.
 */
internal fun liftCues(cues: List<Cue>, lift: Float): List<Cue> = cues.map { c ->
    when {
        c.bitmap != null -> if (lift > 0f && c.lineType == Cue.LINE_TYPE_FRACTION && c.line != Cue.DIMEN_UNSET)
            c.buildUpon().setLine((c.line - lift).coerceAtLeast(0f), Cue.LINE_TYPE_FRACTION).build() else c
        c.line == Cue.DIMEN_UNSET -> c
        (c.lineType == Cue.LINE_TYPE_FRACTION && c.line >= 0.6f) || (c.lineType == Cue.LINE_TYPE_NUMBER && c.line < 0f) ->
            c.buildUpon().setLine(Cue.DIMEN_UNSET, Cue.TYPE_UNSET).setLineAnchor(Cue.TYPE_UNSET).build()
        else -> c
    }
}

/** StreamX TV keeps its glass buttons (the phone uses text-only buttons). */
@Composable
private fun GlassBtnTv(
    icon: ImageVector, label: String?, desc: String, modifier: Modifier = Modifier, big: Boolean = false, iconFirst: Boolean = true, onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val src = remember { MutableInteractionSource() }
    val sc by animateFloatAsState(if (focused) 1.08f else 1f, tween(140), label = "glass")
    val shape = if (label == null) CircleShape else RoundedCornerShape(50)
    val iconSize = if (big) 44.dp else if (BuildConfig.IS_TV) 22.dp else 22.dp
    // Labelled buttons get a little depth: a soft shadow under them, lit from the top (brighter edge and fill on top).
    val depth = label != null && !focused
    Row(
        modifier
            .graphicsLayer { scaleX = sc; scaleY = sc }
            .onFocusChanged { focused = it.isFocused }
            .then(if (depth) Modifier.softHalo(22.dp, spread = 6.dp, strength = 0.32f, dy = 3.dp) else Modifier)
            .clip(shape)
            .then(
                if (depth) Modifier.background(Brush.verticalGradient(listOf(Color(0x33FFFFFF), Color(0x14FFFFFF))))
                else Modifier.background(
                    when {
                        focused -> Color(0x40FFFFFF)
                        big -> Color(0x33000000)
                        else -> Color.Transparent
                    },
                ),
            )
            .then(
                if (depth) Modifier.border(1.dp, Brush.verticalGradient(listOf(Color(0x40FFFFFF), Color(0x0DFFFFFF))), shape)
                else Modifier.border(1.dp, if (focused) Color(0x99FFFFFF) else Color.Transparent, shape),
            )
            .clickable(interactionSource = src, indication = null, onClick = onClick)
            .semantics { contentDescription = desc }
            .padding(horizontal = if (label == null) (if (big) 18.dp else 9.dp) else 14.dp, vertical = if (big) 18.dp else 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (iconFirst) Icon(icon, null, Modifier.size(iconSize), tint = Color.White)
        if (label != null) Text(label, Modifier.padding(start = if (iconFirst) 8.dp else 0.dp, end = if (iconFirst) 2.dp else 4.dp),
            fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        if (!iconFirst) Icon(icon, null, Modifier.size(iconSize), tint = Color.White)
    }
}

/**
 * Plugin mode's quality picker, inside the bubble: the playing stream's own qualities (Auto / 1080p / 720p, for Netflix,
 * Prime Video, Hotstar, MPlayer playlists) first, then Auto · 4K · Full HD · Mid HD downwards. Tap = play the best of that
 * quality; long-press = every stream of it, ranked 1, 2, 3… (servers the Source Test hasn't checked yet say Unidentified).
 */
@kotlin.OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun PluginQualityBar(
    cols: List<Pair<String, List<Pair<String, List<StreamItem>>>>>, playing: String?, ready: Set<String>,
    ladder: List<Int>, pinnedH: Int?, onVariant: (Int?) -> Unit, modifier: Modifier,
    onPoke: () -> Unit, fourK: StreamItem? = null, onBase: Boolean = false, curLabel: String? = null, onPick: (StreamItem) -> Unit,
) {
    var open by remember { mutableStateOf<String?>(null) }
    /** "Other streams" is folded until you open it. */
    var otherOpen by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(20.dp)
    val red = Color(0xFFFF4D57)
    Column(modifier.width(300.dp).heightIn(max = 340.dp).clip(shape).background(Color(0xF0141418)).border(1.dp, Color(0x1FFFFFFF), shape)
        .verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // THIS STREAM: Auto, 4K (when a 4K file plays or is ready), then the playlist's own qualities (1080p, 720p, 480p).
        // A single file with no qualities of its own shows just its quality, ticked.
        val playing4k = fourK != null && fourK.stream.url == playing
        Text("THIS STREAM", Modifier.padding(start = 6.dp, top = 2.dp), fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color(0xFF8A94A8), letterSpacing = 0.8.sp)
        val rs = RoundedCornerShape(12.dp)
        @Composable fun row(label: String, sel: Boolean, accent: Boolean = false, onTap: () -> Unit) {
            Row(Modifier.fillMaxWidth().clip(rs).background(if (sel) Color(0x26E50914) else Color(0x0DFFFFFF))
                .border(1.dp, if (sel) Color(0xCCE50914) else if (accent) Color(0x66FFCF5A) else Color(0x12FFFFFF), rs).focusFill().clickable { onTap() }
                .padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.weight(1f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                if (sel) Icon(Icons.Default.Check, null, Modifier.size(16.dp), tint = red)
            }
        }
        if (ladder.size > 1) {
            row("Auto", !playing4k && !onBase && pinnedH == null) { onVariant(null) }
            if (fourK != null) row("4K", playing4k, accent = true) { if (!playing4k) onPick(fourK) }
            ladder.filter { it < 1440 }.forEach { h -> row("${h}p", !playing4k && !onBase && h == pinnedH) { onVariant(h) } }
        } else {
            if (fourK != null && !playing4k) row("4K", false, accent = true) { onPick(fourK) }
            row(curLabel ?: "Auto", true) { }
        }
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).focusFill().clickable { onPoke(); otherOpen = !otherOpen }.padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text("OTHER STREAMS · ${cols.sumOf { c -> c.second.sumOf { it.second.size } }}", Modifier.weight(1f), fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color(0xFF8A94A8), letterSpacing = 0.8.sp)
            Icon(if (otherOpen) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown, if (otherOpen) "Fold" else "Open", Modifier.size(18.dp), tint = Color(0xFF8A94A8))
        }
        if (otherOpen && cols.all { it.second.isEmpty() }) Text("Finding qualities…", Modifier.padding(12.dp), fontSize = 13.sp, color = Color(0xFF9AA3B5))
        if (otherOpen) cols.forEach { (title, groups) ->
            val files = groups.flatMap { it.second }
            if (files.isEmpty() && title == "Auto") return@forEach
            val label = when (title) { "4K" -> "4K"; "1080p" -> "Full HD"; "720p" -> "Mid HD"; else -> "Auto" }
            val here = files.any { it.stream.url == playing }
            // A file of this quality is ready (start saved / a playlist): tap plays it from where you are.
            val readyOne = files.firstOrNull { it.stream.url in ready }
            val ps = RoundedCornerShape(14.dp)
            Row(
                Modifier.fillMaxWidth().clip(ps).background(if (here) Color(0x33E50914) else if (open == title) Color(0x26FFFFFF) else Color(0x0FFFFFFF))
                    .border(1.dp, if (here) Color(0xCCE50914) else Color(0x14FFFFFF), ps).focusFill()
                    .combinedClickable(enabled = files.isNotEmpty(),
                        onClick = { onPoke(); if (!here) (readyOne ?: files.firstOrNull())?.let(onPick) else open = if (open == title) null else title },
                        onLongClick = { onPoke(); open = if (open == title) null else title })
                    .padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(label, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = if (files.isEmpty()) Color(0xFF6E7687) else Color.White)
                    Text(if (files.isEmpty()) "Not available" else if (here) "Playing · ${files.size} streams · hold for all"
                        else if (readyOne != null && title == "4K") "Ready — tap to play from here" else "${files.size} streams · hold for all",
                        fontSize = 11.sp, color = if (here || (readyOne != null && title == "4K")) Color(0xFFFF8D94) else Color(0xFF9AA3B5))
                }
                if (here) Icon(Icons.Default.Check, null, Modifier.size(16.dp), tint = red)
                else if (readyOne != null && title == "4K") Text("READY", Modifier.clip(RoundedCornerShape(8.dp)).background(Color(0xFFE50914)).padding(horizontal = 8.dp, vertical = 3.dp),
                    fontSize = 10.sp, fontWeight = FontWeight.Black, color = Color.White)
            }
            AnimatedVisibility(open == title && files.isNotEmpty(), enter = androidx.compose.animation.expandVertically(tween(260)) + fadeIn(tween(200)),
                exit = androidx.compose.animation.shrinkVertically(tween(220)) + fadeOut(tween(160))) {
                Column(Modifier.padding(start = 6.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    files.forEachIndexed { i, st ->
                        val on = st.stream.url == playing
                        val rs = RoundedCornerShape(10.dp)
                        Row(
                            Modifier.fillMaxWidth().clip(rs).background(if (on) Color(0x26E50914) else Color(0x0DFFFFFF))
                                .border(1.dp, if (on) Color(0xCCE50914) else Color(0x12FFFFFF), rs).focusFill()
                                .clickable(enabled = BuildConfig.IS_TV || !on) { if (!on) onPick(st) }.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("${i + 1}", Modifier.width(22.dp), fontSize = 15.sp, fontWeight = FontWeight.Black, color = red)
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text((VisualTags.video(st).ifEmpty { listOf(VisualTags.primary(st)) } + Public.streamName(st)).joinToString(" · "),
                                        Modifier.weight(1f, fill = false), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (Ranker.untested(st)) Text("Unidentified", Modifier.padding(start = 6.dp).clip(RoundedCornerShape(5.dp)).background(Color(0x1FFFFFFF))
                                        .padding(horizontal = 5.dp, vertical = 1.dp), fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color(0xFFB6BDCC))
                                }
                                Text(listOfNotNull(VisualTags.audio(st), VisualTags.size(st), st.languagesOrOriginal().joinToString(" + ") { langLabel(it) },
                                    if (Ranker.knownUnseekable(st)) "Can't jump" else if (st.isEmbedBackup()) "backup" else null).joinToString(" · "),
                                    fontSize = 10.5.sp, color = Color(0xFF9AA3B5), maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            if (on) Icon(Icons.Default.Check, null, Modifier.size(15.dp), tint = red)
                            else if (st.stream.url in ready || st.isPlaylist()) Icon(Icons.Default.Check, "Ready", Modifier.size(14.dp), tint = Color(0x99FF3B47))
                        }
                    }
                }
            }
        }
    }
}


/** 0.9.79: one quality the phone sheet can play (its row key, height, and how to play it). */
private class QOpt(val key: String, val h: Int, val go: () -> Unit)

// 0.9.70 (from Xstream 0.8.7–0.8.10): the phone quality sheet — fixed rows, frame = your choice, tick = what plays.
@kotlin.OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun PhoneQualityBar(
    cols: List<Pair<String, List<Pair<String, List<StreamItem>>>>>, playing: String?, ready: Set<String>,
    ladder: List<Int>, pinnedH: Int?, onVariant: (Int?) -> Unit, modifier: Modifier,
    onPoke: () -> Unit, fourK: StreamItem? = null, onBase: Boolean = false, curLabel: String? = null,
    playingH: Int = 0, playing60: Boolean = false, tick: Color = Color(0xFFFF4D57), chosen: String = "auto", onChosen: (String) -> Unit = {},
    hdrOn: Boolean = false, onHdr: (Boolean) -> Unit = {},
    /** 0.9.4 (hdrMode): the line under "HDR" (null = the 0.9.76 wording) and whether the switch can be used. */
    hdrSub: String? = null, hdrEnabled: Boolean = true,
    onPick: (StreamItem) -> Unit,
) {
    var open by remember { mutableStateOf<String?>(null) }
    /** "Other streams" is folded until you open it. */
    var otherOpen by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(20.dp)
    val red = Color(0xFFFF4D57)
    val surfSkin = Surf.on(Public.vm?.texts?.value)   // Surf UI: the panel around it has the glass and the edge
    Column(modifier.width(236.dp).heightIn(max = if (surfSkin) 304.dp else 340.dp).then(if (surfSkin) Modifier else Modifier.clip(shape).background(Color(0xF0141418)).border(1.dp, Color(0x1FFFFFFF), shape))
        .verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // 0.8.7: always the same list — Auto · 4K 60fps · 4K · 1080p 60fps · 1080p · 720p · 480p. The white frame is what you
        // chose; the tick is what really plays, coloured by its kind: red = HLS, yellow = MovieBox / plugin, green = a
        // high-quality file (VegaMovies, RogMovies, 4KHDHub). Rows with nothing to play are dimmed.
        Text("QUALITY", Modifier.padding(start = 6.dp, top = 2.dp), fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color(0xFF8A94A8), letterSpacing = 0.8.sp)
        val rs = RoundedCornerShape(12.dp)
        // 0.9.76: HDR on / off (default off = strictly no HDR copies; on = HDR offered and played without limits).
        Row(Modifier.fillMaxWidth().clip(rs).background(Color(0x14FFFFFF)).clickable(enabled = hdrEnabled) { onHdr(!hdrOn) }.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("HDR", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text(hdrSub ?: if (hdrOn) "HDR copies allowed" else "No HDR copies", fontSize = 10.5.sp, color = Color(0xFF9AA3B5))
            }
            androidx.compose.material3.Switch(hdrOn, { onHdr(it) }, Modifier.graphicsLayer { scaleX = 0.75f; scaleY = 0.75f }, enabled = hdrEnabled,
                colors = androidx.compose.material3.SwitchDefaults.colors(checkedTrackColor = red, checkedThumbColor = Color.White))
        }
        fun is60(st: StreamItem) = VisualTags.video(st).contains("60 fps")
        // Worked out once per list (not on every redraw).
        val groups = remember(cols, fourK) {
            val all = cols.flatMap { c -> c.second.flatMap { it.second }.map { c.first to it } }
            fun files(group: String, sixty: Boolean) = all.filter { it.first == group && is60(it.second) == sixty }.map { it.second }
            listOf(files("4K", true), files("4K", false).ifEmpty { listOfNotNull(fourK?.takeIf { !is60(it) }) }, files("1080p", true), files("1080p", false))
        }
        val k4_60 = groups[0]; val k4 = groups[1]; val f60 = groups[2]; val f = groups[3]
        val playRow = when {
            playingH >= 1440 -> if (playing60) "4K 60fps" else "4K"
            playingH >= 1000 -> if (playing60) "1080p 60fps" else "1080p"
            playingH >= 700 -> "720p"
            playingH > 0 -> "480p"
            else -> null
        }
        fun bestOf(l: List<StreamItem>) = l.firstOrNull { it.stream.url in ready } ?: l.firstOrNull()
        // 0.9.79: every row is white and can be tapped; the tick goes on YOUR pick. A playlist switches to that rung; any
        // other way, the nearest quality that exists plays (quietly), and what really plays is written in the log.
        val opts = buildList<QOpt> {
            bestOf(k4_60)?.let { st -> add(QOpt("4K 60fps", 2161, { onPick(st) })) }
            if (ladder.any { it >= 1440 }) add(QOpt("4K", 2160, { onVariant(ladder.first { it >= 1440 }) }))
            else bestOf(k4)?.let { st -> add(QOpt("4K", 2160, { onPick(st) })) }
            bestOf(f60)?.let { st -> add(QOpt("1080p 60fps", 1081, { onPick(st) })) }
            for (h in listOf(1080, 720, 480)) {
                val inLadder = ladder.firstOrNull { it in (h - 100)..(h + 100) }
                val file = if (h == 1080) bestOf(f) else null
                if (inLadder != null) add(QOpt("${h}p", h, { onVariant(inLadder) })) else if (file != null) add(QOpt("${h}p", h, { onPick(file) }))
                else if (curLabel == "${h}p") add(QOpt("${h}p", h, { }))
            }
        }
        @Composable fun row(key: String, label: String, sixty: Boolean, h: Int, onTap: (() -> Unit)? = null) {
            val framed = chosen == key
            val ticked = chosen == key
            Row(Modifier.fillMaxWidth().clip(rs).background(if (framed) Color(0x1FFFFFFF) else Color(0x0DFFFFFF))
                .border(if (framed) 1.5.dp else 1.dp, if (framed) Color.White else Color(0x12FFFFFF), rs).focusFill()
                .clickable {
                    onPoke(); onChosen(key)
                    if (onTap != null) { onTap(); return@clickable }
                    val own = opts.firstOrNull { it.key == key }
                    val near = own ?: opts.minWithOrNull(compareBy<QOpt>({ kotlin.math.abs(it.h - h) }, { if (it.h > h) 1 else 0 }))
                    ActLog.add("PLAY", "quality: you picked $key" + when { own != null -> ""; near != null -> " · not here, the nearest plays: ${near.key}"; else -> " · only ${playRow ?: "this quality"} exists" })
                    // The nearest is what already plays: nothing to switch.
                    if (own != null || near?.key != playRow) near?.go?.invoke()
                }
                .padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                if (sixty) Text("60fps", Modifier.padding(start = 7.dp).clip(RoundedCornerShape(5.dp)).background(Color(0xFFF5C518)).padding(horizontal = 5.dp, vertical = 1.dp),
                    fontSize = 9.sp, fontWeight = FontWeight.Black, color = Color.Black)
                Spacer(Modifier.weight(1f))
                if (ticked) Icon(Icons.Default.Check, null, Modifier.size(17.dp), tint = tick)
            }
        }
        row("auto", "Auto", false, 0) { ActLog.add("PLAY", "quality: you picked Auto"); onVariant(null) }
        // 0.8.8: the 60fps rows appear only when such a copy exists.
        if (k4_60.isNotEmpty()) row("4K 60fps", "4K", true, 2161)
        row("4K", "4K", false, 2160)
        if (f60.isNotEmpty()) row("1080p 60fps", "1080p", true, 1081)
        for (h in listOf(1080, 720, 480)) row("${h}p", "${h}p", false, h)
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).focusFill().clickable { onPoke(); otherOpen = !otherOpen }.padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text("OTHER STREAMS · ${cols.sumOf { c -> c.second.sumOf { it.second.size } }}", Modifier.weight(1f), fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color(0xFF8A94A8), letterSpacing = 0.8.sp)
            Icon(if (otherOpen) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown, if (otherOpen) "Fold" else "Open", Modifier.size(18.dp), tint = Color(0xFF8A94A8))
        }
        if (otherOpen) OtherStreamsList(cols, playing, ready, tick, onPoke, onPick)
    }
}

/**
 * 0.8.10: "Other streams" — 4K / 1080p / Unlabelled / Auto, each with its streams (hold or tap the playing one for all).
 * Used in the Quality menu, and on the loading screen / held frame (the ⌄ Sources button).
 */
@kotlin.OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun OtherStreamsList(cols: List<Pair<String, List<Pair<String, List<StreamItem>>>>>, playing: String?, ready: Set<String>, tick: Color,
    onPoke: () -> Unit, onPick: (StreamItem) -> Unit) {
    var open by remember { mutableStateOf<String?>(null) }
    val red = Color(0xFFFF4D57)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    if (cols.all { it.second.isEmpty() }) Text("Finding qualities…", Modifier.padding(12.dp), fontSize = 13.sp, color = Color(0xFF9AA3B5))
    cols.forEach { (title, groups) ->
        val files = groups.flatMap { it.second }
        if (files.isEmpty() && title == "Auto") return@forEach
        // 0.8.7: the groups are named 1080p and Unlabelled (were Full HD and Mid HD).
        val label = when (title) { "4K" -> "4K"; "1080p" -> "1080p"; "720p" -> "Unlabelled"; else -> "Auto" }
        val here = files.any { it.stream.url == playing }
        // A file of this quality is ready (start saved / a playlist): tap plays it from where you are.
        val readyOne = files.firstOrNull { it.stream.url in ready }
        val ps = RoundedCornerShape(14.dp)
        Row(
            Modifier.fillMaxWidth().clip(ps).background(if (here) Color(0x33E50914) else if (open == title) Color(0x26FFFFFF) else Color(0x0FFFFFFF))
                .border(1.dp, if (here) Color(0xCCE50914) else Color(0x14FFFFFF), ps).focusFill()
                .combinedClickable(enabled = files.isNotEmpty(),
                    onClick = { onPoke(); if (!here) (readyOne ?: files.firstOrNull())?.let(onPick) else open = if (open == title) null else title },
                    onLongClick = { onPoke(); open = if (open == title) null else title })
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(label, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = if (files.isEmpty()) Color(0xFF6E7687) else Color.White)
                Text(if (files.isEmpty()) "Not available" else if (here) "Playing · ${files.size} streams · hold for all"
                    else if (readyOne != null && title == "4K") "Ready — tap to play from here" else "${files.size} streams · hold for all",
                    fontSize = 11.sp, color = if (here || (readyOne != null && title == "4K")) Color(0xFFFF8D94) else Color(0xFF9AA3B5))
            }
            if (here) Icon(Icons.Default.Check, null, Modifier.size(16.dp), tint = tick)
            else if (readyOne != null && title == "4K") Text("READY", Modifier.clip(RoundedCornerShape(8.dp)).background(Color(0xFFE50914)).padding(horizontal = 8.dp, vertical = 3.dp),
                fontSize = 10.sp, fontWeight = FontWeight.Black, color = Color.White)
        }
        AnimatedVisibility(open == title && files.isNotEmpty(), enter = androidx.compose.animation.expandVertically(tween(260)) + fadeIn(tween(200)),
            exit = androidx.compose.animation.shrinkVertically(tween(220)) + fadeOut(tween(160))) {
            Column(Modifier.padding(start = 6.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                files.forEachIndexed { i, st ->
                    val on = st.stream.url == playing
                    val rs = RoundedCornerShape(10.dp)
                    Row(
                        Modifier.fillMaxWidth().clip(rs).background(if (on) Color(0x26E50914) else Color(0x0DFFFFFF))
                            .border(1.dp, if (on) Color(0xCCE50914) else Color(0x12FFFFFF), rs).focusFill()
                            .clickable(enabled = !on) { onPick(st) }.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("${i + 1}", Modifier.width(22.dp), fontSize = 15.sp, fontWeight = FontWeight.Black, color = red)
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text((VisualTags.video(st).ifEmpty { listOf(VisualTags.primary(st)) } + Public.streamName(st)).joinToString(" · "),
                                    Modifier.weight(1f, fill = false), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (Ranker.untested(st)) Text("Unidentified", Modifier.padding(start = 6.dp).clip(RoundedCornerShape(5.dp)).background(Color(0x1FFFFFFF))
                                    .padding(horizontal = 5.dp, vertical = 1.dp), fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color(0xFFB6BDCC))
                            }
                            Text(listOfNotNull(VisualTags.audio(st), VisualTags.size(st), st.languagesOrOriginal().joinToString(" + ") { langLabel(it) },
                                if (Ranker.knownUnseekable(st)) "Can't jump" else if (st.isEmbedBackup()) "backup" else null).joinToString(" · "),
                                fontSize = 10.5.sp, color = Color(0xFF9AA3B5), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        if (on) Icon(Icons.Default.Check, null, Modifier.size(15.dp), tint = red)
                        else if (st.stream.url in ready || st.isPlaylist()) Icon(Icons.Default.Check, "Ready", Modifier.size(14.dp), tint = Color(0x99FF3B47))
                    }
                }
            }
        }
    }
    }
}

internal fun qualityTick(st: StreamItem?, vm: AppViewModel): Color = when {
    st == null -> Color(0xFFFF4D57)
    st.isPlaylist() -> Color(0xFFFF4D57)
    // 0.8.8: VegaMovies' family (RogMovies) and the other HD file sites are green, before the plugin check.
    Regex("(?i)vega|rog ?movies|4k ?hd ?hub|hdhub4u|hd ?hub").containsMatchIn(listOfNotNull(st.addonName, st.stream.name, st.stream.title, st.stream.url).joinToString(" ")) -> Color(0xFF2FBF71)
    st.isMovieBox() || vm.isQuick(st) -> Color(0xFFF5C518)
    else -> Color(0xFF2FBF71)
}


/** Two fingers spreading apart, looping, with "Pinch out to fill the screen". */
@Composable
private fun PinchHint(modifier: Modifier) {
    val t = rememberInfiniteTransition(label = "pinch")
    val k by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1100, easing = FastOutSlowInEasing), RepeatMode.Restart), label = "k")
    // See-through: only the two fingers and the words, no box over the picture.
    Column(modifier.padding(horizontal = 22.dp, vertical = 16.dp).graphicsLayer { alpha = 0.85f }, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(width = 120.dp, height = 56.dp)) {
            val gap = 10.dp + 34.dp * k
            Box(Modifier.align(Alignment.Center).offset(x = -gap, y = gap * 0.5f).size(18.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.9f - 0.4f * k)))
            Box(Modifier.align(Alignment.Center).offset(x = gap, y = -gap * 0.5f).size(18.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.9f - 0.4f * k)))
        }
        Text("Pinch out to fill the screen", fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            style = androidx.compose.ui.text.TextStyle(shadow = androidx.compose.ui.graphics.Shadow(Color.Black, androidx.compose.ui.geometry.Offset(0f, 2f), 6f)))
    }
}

/**
 * Phones whose video decoder refuses files (reported on vivo): the safe decoder set-up, and a device report in the
 * activity log (uploaded to the account's logs like every error) so the cause can be seen without the phone.
 */
object DecoderSafe {
    fun on(vm: AppViewModel): Boolean = android.os.Build.MANUFACTURER.lowercase().let { it == "vivo" || it == "iqoo" } || vm.store("safeDecoders") == "yes"

    fun noteError(vm: AppViewModel, ctx: android.content.Context, e: PlaybackException, tracks: Tracks) {
        val code = e.errorCodeName.removePrefix("ERROR_CODE_")
        val decoder = e.errorCode in listOf(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED, PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED, PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED, PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES)
        val formats = tracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO || it.type == C.TRACK_TYPE_AUDIO }.joinToString(" | ") { g ->
            (0 until g.length).joinToString(", ") { i -> val f = g.getTrackFormat(i); "${f.sampleMimeType} ${f.codecs ?: ""} ${f.width}x${f.height}${if (g.isTrackSupported(i)) "" else " NOT-SUPPORTED"}" } }
        val chain = generateSequence(e as Throwable) { it.cause }.take(4).joinToString(" ← ") { "${it.javaClass.simpleName}: ${it.message?.take(120)}" }
        val b = android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL + " · Android " + android.os.Build.VERSION.RELEASE + " · " + (if (android.os.Build.VERSION.SDK_INT >= 31) android.os.Build.SOC_MODEL else android.os.Build.HARDWARE)
        val http = generateSequence(e as Throwable) { it.cause }.filterIsInstance<androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException>().firstOrNull()
        val why = NoStream.reason(code, http?.responseCode, http?.headerFields?.get("Content-Type")?.firstOrNull())
        ActLog.add("PLAYFAIL", "why: $why")
        PlayFailNote.addon?.let { SourceHealth.failed(it, why) }
        ActLog.add("ERROR", "player $code on $b · async feeding ${if (on(vm)) "off" else "on"} · tracks: ${formats.ifEmpty { "none yet" }} · $chain".take(900))
        if (decoder && vm.store("safeDecoders") != "yes") {
            vm.storePut("safeDecoders", "yes")
            ActLog.add("ERROR", "video decoder refused a file: safe decoder set-up from the next video on")
            runCatching {
                val names = android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS).codecInfos.filter { !it.isEncoder && it.supportedTypes.any { t -> t.startsWith("video/") } }
                    .joinToString(", ") { it.name }
                ActLog.add("ERROR", "video decoders on this phone: $names".take(900))
            }
        }
    }
}

/**
 * Subtitle lines that are on screen at the same moment are drawn as one block (one line above the other): drawn as
 * separate cues they all sat at the bottom, on top of each other. Repeated identical lines are shown once.
 */
fun stackCues(cs: List<Cue>): List<Cue> {
    if (cs.size < 2) return cs
    // Cues the file placed itself (a line position) keep their place.
    if (cs.any { it.line != Cue.DIMEN_UNSET || it.bitmap != null }) return cs
    val texts = cs.mapNotNull { it.text?.toString()?.trim()?.takeIf { t -> t.isNotEmpty() } }.distinct()
    if (texts.isEmpty()) return cs
    return listOf(Cue.Builder().setText(texts.joinToString("\n")).build())
}


/** The source of the link that is playing (for Source health when it fails). */
object PlayFailNote { @Volatile var addon: String? = null }


/** A title picked from Watch next, getting ready in the corner while the current video plays. */
private data class WnLoad(val id: String, val title: String, val image: String?, val poster: String?, val name: String, val type: String, val meta: Meta?,
                          val resume: Long = 0L, val label: String = "Playing now")

/**
 * The corner card for Watch next (like the next-episode card): the picture, "Playing now" and the title, with a ring that
 * runs down while the stream gets ready. Tap ✕ to keep watching what's on.
 */
@Composable
private fun WatchNextLoadingCard(w: WnLoad, startedAt: Long, onCancel: () -> Unit) {
    val st by Prepare.state.collectAsState()
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(Unit) { while (true) { now = SystemClock.elapsedRealtime(); delay(100) } }
    // Runs down over ~12 s, faster as the stream gets ready (the prepared player's progress).
    val mine = st?.takeIf { it.key == w.id }
    val byTime = ((now - startedAt) / 12_000f).coerceIn(0f, 0.95f)
    val done = maxOf(byTime, if (mine?.item != null) 0.7f else 0f, mine?.progress ?: 0f)
    val left by androidx.compose.animation.core.animateFloatAsState(1f - done, tween(300), label = "wnRing")
    val cs = RoundedCornerShape(14.dp)
    // 0.9.48: a wide card, the picture on the left and the words beside it.
    Row(Modifier.padding(top = 10.dp).width(330.dp).height(78.dp).softHalo(14.dp, spread = 8.dp, strength = 0.4f).clip(cs).background(Color(0xF014151B))
        .border(1.dp, Color(0x26FFFFFF), cs), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(138.dp).fillMaxHeight()) {
            AsyncImage(w.image ?: w.poster, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(Modifier.align(Alignment.Center).size(34.dp).clip(CircleShape).background(Color(0x99000000)), Alignment.Center) {
                CircularProgressIndicator(progress = { left }, modifier = Modifier.fillMaxSize(), color = Color.White, strokeWidth = 2.5.dp, trackColor = Color(0x33FFFFFF))
                Icon(Icons.Default.PlayArrow, null, Modifier.size(16.dp), tint = Color.White)
            }
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(w.label, fontSize = 12.sp, color = Color(0xFFB8BECB), fontWeight = FontWeight.SemiBold)
            Text(w.name, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onCancel), Alignment.Center) {
            Icon(Icons.Default.Close, "Cancel", Modifier.size(16.dp), tint = Color(0xFFB8BECB))
        }
    }
}


/** Opens the phone's own audio sharing (Samsung Dual Audio, Realme/OnePlus/Oppo Audio sharing, Android Auracast)
 *  where it exists; otherwise the Bluetooth settings with a short hint. */
object ShareAudio {
    fun open(ctx: android.content.Context) {
        val tries = listOf(
            android.content.Intent("android.settings.BLUETOOTH_AUDIO_SHARING_SETTINGS"),
            android.content.Intent().setClassName("com.android.settings", "com.android.settings.Settings\$AudioSharingSettingsActivity"),
            android.content.Intent().setClassName("com.android.settings", "com.android.settings.Settings\$BluetoothBroadcastActivity"),
            android.content.Intent("com.samsung.android.settings.bluetooth.DUAL_AUDIO"),
        )
        for (i in tries) {
            if (runCatching { ctx.startActivity(i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)); true }.getOrDefault(false)) return
        }
        runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
        Snack.show("Look for Dual audio / Audio sharing in Bluetooth settings (not every phone has it)")
    }
}
