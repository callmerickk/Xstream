package com.example.streamnest

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionToken
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * Music (64-bit app): songs from the Live server's music addon, played in the background with the phone's media
 * notification and lock-screen controls. A queue holds "xlive://track/<id>" placeholders; each song's real address is
 * asked for only when it's about to play (the next one is fetched ahead by the player), so a long queue costs nothing.
 */
@OptIn(UnstableApi::class)
class MusicService : MediaSessionService() {
    private var session: MediaSession? = null
    private var fade: MusicFade? = null

    companion object {
        /** 0.9.60: the player itself, for the lyrics clock and the Island (main thread only). */
        var live: ExoPlayer? = null
            private set
        fun hasSong(): Boolean = live?.let { it.mediaItemCount > 0 && it.playbackState != Player.STATE_IDLE } == true
    }

    override fun onCreate() {
        super.onCreate()
        val ctx = applicationContext
        MusicChain.appCtx = ctx
        MusicDownloads.load(ctx)
        // googlevideo songs are read in pieces (YtChunked), Live server songs straight from this phone.
        val ok = OkHttpDataSource.Factory(LiveServer.http)
        val upstream = DefaultDataSource.Factory(ctx, androidx.media3.datasource.DataSource.Factory { YtChunked(ok.createDataSource()) })
        val resolving = ResolvingDataSource.Factory(upstream) { spec ->
            val uri = spec.uri
            if (uri.scheme == "ytm") {
                // Xstream Music (SimpMusic): the song's audio in the quality the connection can carry right now.
                val vid = uri.lastPathSegment.orEmpty()
                // 0.9.26: a downloaded song plays from the phone.
                MusicDownloads.saved(vid)?.let { f -> MusicLog.add("song address · $vid · downloaded copy"); return@Factory spec.withUri(Uri.fromFile(f)) }
                val t0 = android.os.SystemClock.elapsedRealtime()
                // 0.9.23: every source in turn (YouTube, signed-in, SimpMusic, JioSaavn); throws MusicChain.Unplayable.
                val m = runBlocking { MusicChain.audio(vid, force = true) }
                val url = (if (MusicQuality.hi) m.hi ?: m.lo else m.lo ?: m.hi) ?: run { MusicLog.add("song address failed · $vid · no audio file"); throw IOException("This song isn't available right now") }
                MusicLog.add("song address · $vid in ${android.os.SystemClock.elapsedRealtime() - t0} ms · ${if (MusicQuality.hi && m.hi != null) "high" else "low"} quality")
                return@Factory spec.withUri(Uri.parse(url)).withRequestHeaders(mapOf("User-Agent" to m.ua))
            }
            // DASH pieces of a music video: the client's user agent.
            if (uri.host?.contains("googlevideo") == true && spec.httpRequestHeaders["User-Agent"] == null)
                return@Factory spec.withAdditionalHeaders(mapOf("User-Agent" to YtDirect.musicUa))
            if (uri.scheme != "xlive") return@Factory spec
            val id = uri.lastPathSegment.orEmpty()
            val url = MusicPlayer.resolved[id] ?: runBlocking { LiveServer.trackUrl(ctx, LiveServer.Track(id = id)) }
                ?.also { MusicPlayer.resolved[id] = it } ?: run { MusicLog.add("song address failed · Live server · $id"); throw IOException("This song isn't available right now") }
            spec.withUri(Uri.parse(url))
        }
        // FFmpeg audio decoders too (FLAC / ALAC / Opus files play on every phone).
        // 0.9.80: about a second of sound is always ready. Unlocking the phone wakes the whole screen at once, and with a quarter of a
        // second the music stuttered.
        val renderers = object : FfRenderers(ctx) {
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): androidx.media3.exoplayer.audio.AudioSink =
                androidx.media3.exoplayer.audio.DefaultAudioSink.Builder(context).setEnableFloatOutput(enableFloatOutput).setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioTrackBufferSizeProvider(androidx.media3.exoplayer.audio.DefaultAudioTrackBufferSizeProvider.Builder().setMinPcmBufferDurationUs(900_000).setMaxPcmBufferDurationUs(1_400_000).build()).build()
        }
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
        val player = ExoPlayer.Builder(ctx, renderers)
            // "ytmpd://track/<id>": a song with a video, as one DASH manifest made on the spot (see YtDirect.dashManifest).
            .setMediaSourceFactory(YtLazyFactory(DefaultMediaSourceFactory(androidx.media3.datasource.DataSource.Factory { MpdOrUpstream(resolving.createDataSource()) }).setLoadErrorHandlingPolicy(RefusedFast())))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        // 0.9.32: Sound (equaliser, bass, loudness, speed, skip silence) on the player's audio session.
        MusicSound.attach(ctx, player)
        // 0.9.59: once this song has enough saved ahead, the first 10 s of the next one are loaded too.
        player.setPreloadConfiguration(androidx.media3.exoplayer.ExoPlayer.PreloadConfiguration(10_000_000L))
        player.addAnalyticsListener(object : androidx.media3.exoplayer.analytics.AnalyticsListener {
            override fun onAudioSessionIdChanged(eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, audioSessionId: Int) { MusicSound.rebind(audioSessionId) }
        })
        // 0.9.7: the notification opens Music in its own task (MusicActivity); the main app's task is never turned into
        // Music. 0.9.23.1: one shared PendingIntent (MusicOpen) for the notification, the Island and the widget: always
        // the Music full player, whatever started the song.
        val open = MusicOpen.player(ctx)
        // 0.9.60: songs fade into each other. The second player only plays a song's last seconds.
        fade = MusicFade(ctx, player) {
            ExoPlayer.Builder(ctx, FfRenderers(ctx).setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON))
                .setMediaSourceFactory(YtLazyFactory(DefaultMediaSourceFactory(androidx.media3.datasource.DataSource.Factory { MpdOrUpstream(resolving.createDataSource()) }).setLoadErrorHandlingPolicy(RefusedFast())))
                .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), false)
                .build()
        }.also { it.start() }
        live = player
        session = MediaSession.Builder(this, player).setSessionActivity(open).setCallback(object : MediaSession.Callback {
            // Next from the notification, lock screen or headphones fades too. The app's own button has already faded.
            override fun onPlayerCommandRequest(session: MediaSession, controller: MediaSession.ControllerInfo, playerCommand: Int): Int {
                val next = playerCommand == Player.COMMAND_SEEK_TO_NEXT || playerCommand == Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM
                val app = controller.packageName == packageName && !session.isMediaNotificationController(controller)
                if (!next || app || !player.isPlaying || !player.hasNextMediaItem()) return androidx.media3.session.SessionResult.RESULT_SUCCESS
                MusicFade.skip { player.seekToNextMediaItem() }
                return androidx.media3.session.SessionResult.RESULT_INFO_SKIPPED
            }
        }).build()
        MusicLog.attach(player)   // 0.9.8: every song, pause, jump, buffering and error in the log
        // Auto quality: a song that stops to load for more than 1.5 s drops to 128 kbps at the same second; after a
        // minute of smooth play the next songs go back to 160 kbps.
        MusicQuality.start(ctx)
        // Home-screen widget: play state and progress every 3 s while playing; title and cover on each new song.
        val widgetTick = object : Runnable {
            override fun run() {
                MusicWidget.push(ctx, player.isPlaying, player.currentPosition, player.duration)
                // At 90 % of a song the next one's address is fetched, so it starts the moment this one ends.
                val d = player.duration
                if (d > 0 && player.currentPosition > d * 0.85 && player.hasNextMediaItem()) {
                    player.getMediaItemAt(player.nextMediaItemIndex).localConfiguration?.uri?.let { u -> MusicPrefetch.ahead(u) }
                }
                if (player.isPlaying) android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(this, 3_000)
            }
        }
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { widgetTick.run() }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                mediaItem?.mediaMetadata?.let { m -> MusicWidget.update(ctx, m.title?.toString(), m.artist?.toString(), m.artworkUri?.toString()) }
                widgetUpNext()
            }
            override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) { widgetUpNext() }
            private fun widgetUpNext() = runCatching {
                val names = (1..2).mapNotNull { k ->
                    val i = player.currentMediaItemIndex + k
                    if (i < player.mediaItemCount) player.getMediaItemAt(i).mediaMetadata.let { md ->
                        listOfNotNull(md.title?.toString(), md.artist?.toString()).joinToString(" — ").ifBlank { null }
                    } else null
                }
                MusicWidget.upNext(ctx, names)
            }
        })
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        var stallCheck: Runnable? = null
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                stallCheck?.let(main::removeCallbacks); stallCheck = null
                if (state == Player.STATE_BUFFERING && player.playWhenReady && player.currentPosition > 1_000 && MusicQuality.hi && !MusicQuality.wifi(ctx) &&
                    player.currentMediaItem?.localConfiguration?.uri?.let { it.scheme == "ytm" && it.lastPathSegment !in YtDirect.onPlaylist } == true) {
                    stallCheck = Runnable {
                        if (player.playbackState != Player.STATE_BUFFERING) return@Runnable
                        MusicQuality.hi = false; MusicQuality.smoothSince = System.currentTimeMillis()
                        MusicLog.add("quality → low (128 kbps): stuck loading for 1.5 s at ${MusicLog.t(player.currentPosition)}")
                        val i = player.currentMediaItemIndex; val pos = player.currentPosition
                        player.currentMediaItem?.let { cur ->
                            // Same song again at 128 kbps (a new address makes the player load it afresh).
                            val u = cur.localConfiguration?.uri?.buildUpon()?.encodedFragment("lo${System.currentTimeMillis()}")?.build()
                            player.replaceMediaItem(i, cur.buildUpon().setUri(u).build()); player.seekTo(i, pos)
                        }
                    }.also { main.postDelayed(it, 1_500) }
                }
                if (state == Player.STATE_READY && !MusicQuality.hi && System.currentTimeMillis() - MusicQuality.smoothSince > 60_000) { MusicQuality.hi = true; MusicLog.add("quality → high again (smooth for a minute)") }
            }
        })
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        fade?.stop(); fade = null; live = null
        if (SurfTune.on) { SurfWidget.changed(applicationContext); SurfRecs.shown(applicationContext, false) }
        session?.run { player.release(); release() }
        session = null
        super.onDestroy()
    }
}

/** The app's side of the music player: the queue, what's playing, and the controls. */
object MusicPlayer {
    data class Now(
        val track: LiveServer.Track? = null, val playing: Boolean = false, val buffering: Boolean = false,
        val posMs: Long = 0, val durMs: Long = 0, val index: Int = 0, val shuffle: Boolean = false,
        val repeat: Int = Player.REPEAT_MODE_OFF, val error: String? = null,
        /** 0.9.25.1: when posMs was read from the player (the lyrics clock counts from here, not from when the UI saw it). */
        val atMs: Long = android.os.SystemClock.elapsedRealtime(),
    )

    val now = MutableStateFlow(Now())
    val queue = MutableStateFlow<List<LiveServer.Track>>(emptyList())
    val recent = MutableStateFlow<List<LiveServer.Track>>(emptyList())
    /** Full-screen music page / now-playing page requests (from Home, the mini bar or the notification). */
    val openLibrary = MutableStateFlow(false)
    val openNow = MutableStateFlow(false)
    /** 0.9.13: bumped when the notification / live pill is tapped while Music is already open = show Now playing. */
    val openNowTick = MutableStateFlow(0)
    /** 0.9.23.1: a tap on the notification / Island / widget asked for the full player; it opens as soon as a song is there. */
    val wantPlayer = MutableStateFlow(false)
    /** Opened from the Xstream Music icon / widget: the "Xstream Music" opening, then the music page. */
    val splash = MutableStateFlow(false)
    internal val resolved = ConcurrentHashMap<String, String>()

    private var controller: MediaController? = null
    private var connecting = false
    private var pending: (() -> Unit)? = null
    private var appCtx: Context? = null
    /** listenTogether: true while a "Listen together" room is playing. */
    private fun inRoom() = Feature.listenTogether && ListenRoom.isMusicRoom.value
    /**
     * listenTogether: [list] holds the song playing now at [index]. Rebuild the queue around it (songs before and after)
     * without touching the song itself, so nothing restarts when a friend adds a song or the order changes.
     */
    private fun keepPlaying(mc: MediaController, list: List<LiveServer.Track>, index: Int): Boolean {
        val at = index.coerceIn(0, list.lastIndex)
        if (mc.mediaItemCount == 0 || mc.currentMediaItem?.mediaId != list[at].id) return false
        val cur = mc.currentMediaItemIndex
        if (cur < mc.mediaItemCount - 1) mc.removeMediaItems(cur + 1, mc.mediaItemCount)
        if (cur > 0) mc.removeMediaItems(0, cur)
        if (at > 0) mc.addMediaItems(0, list.subList(0, at).map(::item))
        if (at < list.lastIndex) mc.addMediaItems(mc.mediaItemCount, list.subList(at + 1, list.size).map(::item))
        MusicLog.add("room: queue rebuilt around \"${list[at].title}\" without a restart (${list.size} songs)")
        return true
    }

    /** 0.9.23: a song's video frame has no hq720 (404), so notification / lock screen / widget start on hqdefault, which always exists; upgradeArt then swaps in the album art. */
    private fun itemArt(t: LiveServer.Track): String? {
        val frames = MusicImages.frames(t.artworkURL)
        return if (frames != null && t.format != "ytv") frames.last() else (MusicImages.hd(t.artworkURL, false, 544) ?: t.artworkURL)
    }

    private fun item(t: LiveServer.Track): MediaItem = MediaItem.Builder().setMediaId(t.id)
        .setUri(when {
            t.id.startsWith("yt:demo") -> "https://storage.googleapis.com/exoplayer-test-media-0/BigBuckBunny_320x180.mp4"
            t.id.startsWith("yt:") && t.format == "ytv" -> "ytmpd://track/${t.id.removePrefix("yt:")}"
            t.id.startsWith("yt:") -> "ytm://track/${t.id.removePrefix("yt:")}"
            else -> "xlive://track/${t.id}"
        })
        .apply { if (t.format == "ytv" && !t.id.startsWith("yt:demo")) setMimeType(androidx.media3.common.MimeTypes.APPLICATION_MPD) }
        .setMediaMetadata(MediaMetadata.Builder().setTitle(t.title).setArtist(t.artist).setAlbumTitle(t.album)
            .setArtworkUri(itemArt(t)?.let(Uri::parse)).setIsPlayable(true).setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC).build()).build()

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("music", Context.MODE_PRIVATE)

    fun init(ctx: Context) {
        if (appCtx != null) return
        appCtx = ctx.applicationContext
        recent.value = runCatching {
            Api.json.decodeFromString(ListSerializer(LiveServer.Track.serializer()), prefs(ctx).getString("recent", null) ?: "[]")
        }.getOrDefault(emptyList())
    }

    private fun remember(t: LiveServer.Track) {
        val ctx = appCtx ?: return
        recent.value = (listOf(t) + recent.value.filter { it.id != t.id }).take(40)
        prefs(ctx).edit().putString("recent", Api.json.encodeToString(ListSerializer(LiveServer.Track.serializer()), recent.value)).apply()
    }

    private fun withController(ctx: Context, then: (MediaController) -> Unit) {
        init(ctx)
        controller?.let { then(it); return }
        pending = { controller?.let(then) }
        if (connecting) return
        connecting = true
        val c = ctx.applicationContext
        val future = MediaController.Builder(c, SessionToken(c, ComponentName(c, MusicService::class.java))).buildAsync()
        future.addListener({
            connecting = false
            val mc = runCatching { future.get() }.getOrNull() ?: return@addListener
            controller = mc
            var retried: String? = null
            var tries = 0            // 0.9.39: how often this song was asked again
            var waited: String? = null   // 0.9.39: the song that already got its 30 s wait
            var netId: String? = null; var netTries = 0   // 0.9.61: how often this song was asked again on slow internet
            var ownSkip = false      // 0.9.39: the app skipped, not you: the failure count goes on
            fun skipOn(why: String) {
                val t = queue.value.getOrNull(mc.currentMediaItemIndex)?.title?.ifBlank { null } ?: "this song"
                if (mc.hasNextMediaItem()) { Snack.show("Couldn't play $t · $why. Skipped"); ownSkip = true; mc.seekToNextMediaItem(); mc.prepare(); mc.play() }
                else Snack.show("Couldn't play $t · $why")
            }
            // Resume by itself the moment the internet is back.
            runCatching {
                val cm = c.getSystemService(android.net.ConnectivityManager::class.java)
                cm.registerDefaultNetworkCallback(object : android.net.ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: android.net.Network) {
                        if (!waitingForNet) return
                        waitingForNet = false
                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                            MusicLog.add("internet is back: continuing")
                            now.value = now.value.copy(error = null)
                            mc.prepare(); mc.play()
                        }
                    }
                })
            }
            mc.addListener(object : Player.Listener {
                override fun onEvents(player: Player, events: Player.Events) = publish()
                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    val id = mc.currentMediaItem?.mediaId.orEmpty()
                    // 0.9.39: the saved addresses are kept without "yt:". With it, a refused address was never dropped
                    // and the "fresh" one was the same address again.
                    val vid = id.substringAfterLast('/').removePrefix("yt:")
                    MusicLog.add("play error · $vid · ${error.errorCodeName} · ${error.cause?.message?.take(120) ?: error.message}")
                    // 0.9.34: a 403 while playing means YouTube now refuses that client's links: switch client, same song.
                    val refused = generateSequence(error.cause) { it.cause }.filterIsInstance<androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException>().any { it.responseCode == 403 }
                    if (refused) YtDirect.streamRefused(vid)
                    // First error on a song: its saved address is often stale (network changed, link expired), so
                    // forget it and try the same song again once. Only a second error skips to the next song.
                    // No internet: don't burn through the queue. Pause, say so, and carry on by itself when it's back.
                    if (!online(c)) {
                        now.value = now.value.copy(error = "No internet · waiting to continue")
                        MusicLog.add("no internet: paused at ${vid}, will continue when the connection is back")
                        YtDirect.forget(vid)
                        waitingForNet = true
                        return
                    }
                    // 0.9.23: every source was already asked for this song: say so and move on (no retry, no silence).
                    val unplayable = generateSequence(error.cause) { it.cause }.filterIsInstance<MusicChain.Unplayable>().firstOrNull()
                    // 0.9.61: nobody answered in time: that is the internet, not the song. Wait and ask again, never skip it.
                    if (unplayable?.net == true || unplayable == null && error.errorCode in setOf(androidx.media3.common.PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, androidx.media3.common.PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT)) {
                        if (netId != id) { netId = id; netTries = 0 }
                        netTries++
                        val at = mc.currentPosition; val idx = mc.currentMediaItemIndex
                        if (netTries > 8) { MusicLog.add("slow internet: stopped at $vid, play asks again"); now.value = now.value.copy(error = "The internet is too slow · tap play to try again"); netTries = 0; mc.pause(); return }
                        val wait = (netTries * 2_000L).coerceAtMost(10_000L)
                        now.value = now.value.copy(error = "Slow internet · trying again")
                        MusicLog.add("slow internet: asking again for $vid in ${wait / 1000} s (try $netTries)")
                        YtDirect.forget(vid); YtDirect.freshConnections()
                        retryHandler.removeCallbacksAndMessages(null)
                        retryHandler.postDelayed({ if (mc.currentMediaItemIndex == idx && mc.currentMediaItem?.mediaId == id) { mc.seekTo(idx, at); mc.prepare() } }, wait)
                        return
                    }
                    if (unplayable != null) {
                        now.value = now.value.copy(error = unplayable.message)
                        MusicLog.add("skipped · $vid · ${unplayable.reason}")
                        skipOn(unplayable.reason)
                        return
                    }
                    // 0.9.39: a refused address gets two more tries (another client, then the other sources).
                    if (retried != id) tries = 0
                    if (tries < (if (refused) 2 else 1)) {
                        tries++; retried = id
                        YtDirect.forget(vid)
                        val at = mc.currentPosition
                        MusicLog.add("retrying the same song with a fresh address")
                        mc.seekTo(mc.currentMediaItemIndex, at); mc.prepare(); mc.play()
                        return
                    }
                    // 0.9.21: YouTube's bot-check comes in bursts. After 2 failures in a row (or when it's
                    // limiting) don't burn through the queue: wait 30 s and try the same song again.
                    failStreak++
                    // 0.9.39: once per song, so one bad song can't hold the queue.
                    if ((YtDirect.blocked() || failStreak >= 2) && waited != id) {
                        waited = id
                        val idx = mc.currentMediaItemIndex
                        now.value = now.value.copy(error = "YouTube is limiting for a moment · retrying in 30 s")
                        MusicLog.add("limited: $failStreak failures in a row, retrying $vid in 30 s instead of skipping")
                        retryHandler.removeCallbacksAndMessages(null)
                        retryHandler.postDelayed({
                            YtDirect.forget(vid); retried = null
                            if (idx < mc.mediaItemCount) { mc.seekTo(idx, 0); mc.prepare(); mc.play() }
                        }, 30_000L)
                        return
                    }
                    now.value = now.value.copy(error = "Couldn't play this song")
                    MusicLog.add(if (mc.hasNextMediaItem()) "skipping to the next song after the error" else "stopped: error on the last song in the queue")
                    skipOn(if (refused) "the address was refused" else "no answer")
                }
                override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
                    if (mediaItem?.mediaId != retried) retried = null
                    warmSoon()
                    val own = ownSkip; ownSkip = false
                    if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK && !own) { failStreak = 0; waited = null; retryHandler.removeCallbacksAndMessages(null) }
                }
                override fun onIsPlayingChanged(isPlaying: Boolean) { if (isPlaying) { warmSoon(); failStreak = 0; netTries = 0; waited = null; retryHandler.removeCallbacksAndMessages(null) } }
            })
            pending?.invoke(); pending = null
            publish()
        }, ContextCompat.getMainExecutor(c))
    }

    /** Keeps [now] fresh (call every half second while a music screen is visible). */
    fun publish() {
        val mc = controller ?: return
        val i = mc.currentMediaItemIndex
        val t = queue.value.getOrNull(i) ?: mc.currentMediaItem?.let { m ->
            LiveServer.Track(m.mediaId, m.mediaMetadata.title?.toString().orEmpty(), m.mediaMetadata.artist?.toString().orEmpty(),
                artworkURL = m.mediaMetadata.artworkUri?.toString())
        }
        val prev = now.value.track?.id
        val buffering = mc.playbackState == Player.STATE_BUFFERING
        val playing = mc.isPlaying || (inRoom() && buffering && mc.playWhenReady)
        now.value = Now(t, playing, buffering, mc.currentPosition.coerceAtLeast(0),
            mc.duration.takeIf { it > 0 } ?: (t?.durationMs ?: 0), i, mc.shuffleModeEnabled, mc.repeatMode,
            if (t?.id == prev && !mc.isPlaying) now.value.error else null)   // 0.9.39: playing = no old error left
        saveSession(t?.id != prev || playing != lastSavedPlaying)
        if (t != null && t.id != prev) {
            // 0.9.23.1: one "cover ready · source · ms" line for every song that starts.
            artReady.remove(t.id); artStart[t.id] = android.os.SystemClock.elapsedRealtime()
            handAdded.remove(t.id)   // a hand-added song that is now playing is an ordinary song again
            appCtx?.let { upgradeArt(it, i) }   // 0.9.25.1: also for square covers (a small list cover is sized up to 1200 px)
        }
        if (playing) warmNext(mc)
        if (t != null && t.id != prev) {
            remember(t); appCtx?.let { MusicWidget.update(it, t.title, t.artist, t.artworkURL); ensureMoreRadio(it) }
            if (t.id.startsWith("yt:")) videoMode.value = t.format == "ytv"
        }
    }

    /** Plays [list] from [index] (the list becomes the queue). */
    fun play(ctx: Context, list: List<LiveServer.Track>, index: Int, fromRoom: Boolean = false) {
        if (list.isEmpty()) return
        // 0.9.31: whatever you start in a room (Home, search, a playlist, a mix) goes to everyone; [fromRoom] = the room
        // itself is moving this phone, so nothing is shared back.
        if (inRoom() && !fromRoom && ListenRoom.canControl()) scope.launch { ListenSync.shareQueue(list.drop(index.coerceIn(0, list.lastIndex))) }
        queue.value = list
        withController(ctx) { mc ->
            if (inRoom() && keepPlaying(mc, list, index)) { publish(); return@withController }
            mc.setMediaItems(list.map(::item), index.coerceIn(0, list.lastIndex), 0)
            mc.prepare(); mc.play()
            publish()
            upgradeArt(ctx, index)
        }
    }

    // ───── 0.9.20: HD covers at the source ─────
    // Root cause of the blurry FIRST poster: the tapped song's Track got its picture from the list item's thumbnail,
    // which for songs is a YouTube VIDEO frame (i.ytimg). Songs have no big frames (maxres / hq720 404), so the
    // notification, pill, ring and Now playing fell back to the small 480x360 letterboxed frame. Radio songs come
    // from the "next" answer with album art (lh3), which is why everything after the first was sharp.
    // Now every song in the queue around the current one gets its album art (1080 px) and its MediaItem is updated
    // in place (same address = no interruption), so notification, lock screen and widget are HD too.
    private val artDone = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    @Volatile private var failStreak = 0
    // 0.9.22: ~30 s before a song ends, get the NEXT song's audio ready (only that one). Our way first, then the
    // SimpMusic plugin; if both fail the song is quietly taken out of the queue and the one after is readied,
    // so a song that can't play is never seen.
    @Volatile private var warming = false
    // 0.9.23: the next song is readied as soon as the current one is playing (was: only the last 30 s) and the one after
    // it in the last 90 s. A song is taken out of the queue only after 3 failed tries (10 s, 20 s apart) while YouTube is
    // not limiting; while it is limiting the song just waits and is tried again.
    private val warmFails = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private val warmWaitUntil = java.util.concurrent.ConcurrentHashMap<String, Long>()
    /** 0.9.59: the next two songs in playing order (shuffle and repeat included). */
    private fun nextTwo(mc: MediaController): List<Int> {
        val rep = if (mc.repeatMode == Player.REPEAT_MODE_ALL) Player.REPEAT_MODE_ALL else Player.REPEAT_MODE_OFF
        val tl = mc.currentTimeline
        val cur = mc.currentMediaItemIndex
        if (tl.isEmpty || cur >= tl.windowCount) return emptyList()
        val a = tl.getNextWindowIndex(cur, rep, mc.shuffleModeEnabled)
        if (a == androidx.media3.common.C.INDEX_UNSET || a == cur) return emptyList()
        val b = tl.getNextWindowIndex(a, rep, mc.shuffleModeEnabled)
        return if (b == androidx.media3.common.C.INDEX_UNSET || b == cur || b == a) listOf(a) else listOf(a, b)
    }
    // 0.9.59: looks every 2 s while music plays, first 1 s into a song. It used to run only while a Music page was on
    // the screen, so with the screen off the next song was not ready until 85 % of this one.
    private val warmHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val warmTick = object : Runnable {
        override fun run() {
            val mc = controller ?: return
            if (!mc.isPlaying) return
            warmNext(mc)
            warmHandler.postDelayed(this, 2_000L)
        }
    }
    private fun warmSoon() { warmHandler.removeCallbacks(warmTick); warmHandler.postDelayed(warmTick, 1_100L) }

    private fun warmNext(mc: MediaController) {
        val dur = mc.duration; val pos = mc.currentPosition
        // 0.9.59: from the first second (was 3 s), and both of the next two songs (the 2nd was only for the last 90 s),
        // one after the other so the song playing keeps its internet.
        if (dur <= 0 || pos < 1_000L || warming || YtDirect.blocked()) return
        val nowMs = System.currentTimeMillis()
        var id: String? = null
        for (ni in nextTwo(mc)) {
            if (ni >= mc.mediaItemCount) break
            val cand = mc.getMediaItemAt(ni).mediaId
            if (!cand.startsWith("yt:")) continue
            val v = cand.removePrefix("yt:")
            if (YtDirect.cached(v) || YtDirect.playlistReady(v) || MusicDownloads.saved(v) != null) continue
            if (nowMs < (warmWaitUntil[cand] ?: 0L)) continue
            id = cand; break
        }
        val wid = id ?: return
        val vid = wid.removePrefix("yt:"); if (vid.startsWith("demo")) return
        warming = true
        scope.launch {
            try {
                // 0.9.23: the whole chain (YouTube, signed-in, SimpMusic, JioSaavn), not just YouTube + SimpMusic.
                var why: String? = null
                var net = false
                // 0.9.59: tries 2 and 3 really ask YouTube again. They fell inside the 40 s "just failed" memory, so one
                // slow moment took a playable song out of the queue.
                val ok = try { if (YtDirect.music(vid, force = (warmFails[wid] ?: 0) > 0) == null && !YtDirect.playlistReady(vid)) MusicChain.audio(vid, force = false); true }
                    catch (e: MusicChain.Unplayable) { why = e.reason; net = e.net; false }
                    catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (e: Exception) { why = e.javaClass.simpleName; false }
                if (ok) { warmFails.remove(wid); MusicLog.add("next song ready · $vid") }
                else {
                    if (YtDirect.blocked()) { warmWaitUntil[wid] = System.currentTimeMillis() + 5_000L }
                    else if (net) { warmWaitUntil[wid] = System.currentTimeMillis() + 6_000L; MusicLog.add("next song not ready · $vid · slow internet, asking again (not counted)") }
                    else {
                        val n = (warmFails[wid] ?: 0) + 1
                        warmFails[wid] = n
                        if (n < 3) {
                            warmWaitUntil[wid] = System.currentTimeMillis() + n * 10_000L
                            MusicLog.add("next song not ready · $vid · try $n of 3, asking again soon")
                        } else { warmWaitUntil[wid] = System.currentTimeMillis() + 30_000L; appCtx?.let { ctx -> withController(ctx) { c ->
                            val at = (0 until c.mediaItemCount).firstOrNull { c.getMediaItemAt(it).mediaId == wid && it > c.currentMediaItemIndex } ?: return@withController
                            val gone = c.getMediaItemAt(at).mediaMetadata.title?.toString()   // 0.9.59: read before it is taken out (it named the song after it)
                            queue.value = queue.value.filterIndexed { k, tr -> !(k == at && tr.id == wid) }
                            c.removeMediaItem(at)
                            // 0.9.23: never silent: say which song was skipped and why.
                            val title = gone ?: "A song"
                            MusicLog.add("next song can't play · $vid · 3 tries failed · skipped · ${why ?: "no source has it"}")
                            android.widget.Toast.makeText(ctx, "Couldn't play \"$title\" — skipped · ${why ?: "no source has it"}", android.widget.Toast.LENGTH_LONG).show()
                        } } }
                    }
                }
            } finally { warming = false }
        }
    }
    private val retryHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private fun isAlbumArt(u: String?) = MusicArt.isSquare(u)
    /** 0.9.23: waits before the 2nd, 3rd and 4th try of a cover that failed (only while that song is still playing). */
    private val artRetryMs = longArrayOf(2_000L, 8_000L, 35_000L)
    /** 0.9.23.1: when each song's cover hunt started (for the "cover ready · source · ms" line) and the songs already logged. */
    private val artStart = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val artReady = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private fun coverReady(id: String, source: String) {
        if (!artReady.add(id)) return
        if (artReady.size > 400) artReady.clear()
        val ms = artStart.remove(id)?.let { android.os.SystemClock.elapsedRealtime() - it } ?: 0L
        MusicLog.add("cover ready · $source · $ms ms · ${id.removePrefix("yt:")} · ${MusicImages.tag(queue.value.firstOrNull { it.id == id }?.artworkURL)}")
    }
    fun upgradeArt(ctx: Context, around: Int, attempt: Int = 0) {
        val q = queue.value
        if (q.isEmpty()) return
        // 0.9.23: no YtDirect.blocked() guard here: songArt asks YouTube Music "next" (not the player endpoint that
        // raises the bot check), so the 30 s block never applied to it and only left the song blurry for good.
        // 0.9.21: only the current song (was the next 6: too many requests).
        val idx = listOf(around.coerceIn(0, q.lastIndex))
        scope.launch {
            for (i in idx) {
                val t = queue.value.getOrNull(i) ?: continue
                // 0.9.25.1: a square cover from the list is often a 60-226 px thumbnail (that was the blur): size it up.
                if (isAlbumArt(t.artworkURL)) {
                    val up = sizeUp(t.artworkURL)
                    if (up != null && up != t.artworkURL) applyArt(ctx, t.id, up, "square cover sized up to 1200 px", t.artworkURL)
                    else coverReady(t.id, "square cover in the list")
                    continue
                }
                if (!t.id.startsWith("yt:") || !artDone.add(t.id)) continue
                val vid = t.id.removePrefix("yt:")
                val t0 = android.os.SystemClock.elapsedRealtime()
                artStart.putIfAbsent(t.id, t0)
                val ytArt = runCatching { YtMusic.songArt(vid) }.getOrNull()?.let { MusicImages.hd(it, false, 1080) }
                // 0.9.23.1: iTunes whenever YouTube Music has no square album art: also for the song put back at start and
                // for a music video (the square cover is what the mini player, notification and widget show).
                var source = "YouTube Music"
                val art = ytArt ?: run {
                    val i0 = android.os.SystemClock.elapsedRealtime()
                    val found = runCatching { ItunesArt.cover(t.title, t.artist, (t.durationMs / 1000).toInt().takeIf { s -> s > 0 }) }.getOrNull()
                    MusicLog.add("cover: iTunes ${if (found != null) "found" else "has no match"} for \"${t.title}\" · ${android.os.SystemClock.elapsedRealtime() - i0} ms")
                    source = "iTunes"
                    found
                }
                if (art == null) {
                    artDone.remove(t.id)   // 0.9.23: a failed try is never final
                    val noArt = YtMusic.knownNoArt(vid)   // YouTube answered and has no album art (e.g. a music video): nothing to retry
                    MusicLog.add("cover: ${if (noArt) "no album art" else "failed"} for \"${t.title}\" · try ${attempt + 1}")
                    val wait = artRetryMs.getOrNull(attempt)
                    if (!noArt && wait != null) retryHandler.postDelayed({
                        val cur = queue.value
                        val at = cur.indexOfFirst { it.id == t.id }
                        if (at >= 0 && now.value.track?.id == t.id) appCtx?.let { upgradeArt(it, at, attempt + 1) }
                    }, wait)
                    else coverReady(t.id, "video frame (no album cover found)")
                    continue
                }
                // A square cover is never replaced by a video frame; a square one already there is only sized up.
                val already = queue.value.firstOrNull { it.id == t.id }?.artworkURL
                if (isAlbumArt(already)) { sizeUp(already)?.takeIf { it != already }?.let { applyArt(ctx, t.id, it, "square cover sized up to 1200 px", already) } ?: coverReady(t.id, "square cover in the list"); continue }
                MusicLog.add("cover: HD album art for \"${t.title}\" in ${android.os.SystemClock.elapsedRealtime() - t0} ms (was ${t.artworkURL?.substringAfterLast('/')?.take(40)})")
                applyArt(ctx, t.id, art, source, t.artworkURL)
            }
        }
    }

    /** 0.9.25.1: a YouTube Music square cover (lh3 / ggpht) at 1200 px; other addresses as they are. */
    private fun sizeUp(u: String?): String? =
        if (MusicImages.canSize(u)) MusicImages.hd(u, false, 1200) else u

    /** Put a better cover on a queued song (list, player item, notification, widget). */
    private fun applyArt(ctx: Context, id: String, art: String, source: String, was: String?) {
        val cur = queue.value
        val at = cur.indexOfFirst { it.id == id }.takeIf { it >= 0 } ?: return
        val nt = cur[at].copy(artworkURL = art)
        queue.value = cur.toMutableList().also { it[at] = nt }
        withController(ctx) { mc ->
            if (at < mc.mediaItemCount && mc.getMediaItemAt(at).mediaId == nt.id) runCatching { mc.replaceMediaItem(at, item(nt)) }
            publish()
            if (now.value.track?.id == nt.id) appCtx?.let { MusicWidget.update(it, nt.title, nt.artist, nt.artworkURL) }
        }
        if (source.startsWith("square")) MusicLog.add("cover: sized up the square cover (was ${was?.substringAfterLast('=')?.take(30)})")
        coverReady(id, source)
    }

    /** Add radio results behind the current item without interrupting playback. */
    fun appendRadio(ctx: Context, tracks: List<LiveServer.Track>) = withController(ctx) { mc ->
        if (inRoom()) { MusicLog.add("room: radio songs not added (the room has its own queue)"); return@withController }
        val seen = (queue.value.map { it.id } + listOfNotNull(mc.currentMediaItem?.mediaId)).toMutableSet()
        val add = tracks.filter { seen.add(it.id) }
        if (add.isEmpty()) return@withController
        mc.addMediaItems(mc.mediaItemCount, add.map(::item))
        queue.value = (queue.value + add).ifEmpty { add }
    }

    /** 0.9.23.1: songs the user put in Up next by hand (Play next / Add to queue): a new radio keeps them in place. */
    private val handAdded = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    /** Hand-added songs after the current one, with their place (1 = right after it). */
    private fun handAddedAhead(): List<Pair<Int, LiveServer.Track>> {
        val q = queue.value
        val at = (controller?.currentMediaItemIndex ?: now.value.index).coerceIn(0, (q.size - 1).coerceAtLeast(0))
        return q.withIndex().filter { it.index > at && it.value.id in handAdded }.map { (it.index - at) to it.value }
    }

    /** Replace future radio items; the song already playing and its position remain intact. */
    fun replaceRadio(ctx: Context, tracks: List<LiveServer.Track>, keep: List<Pair<Int, LiveServer.Track>> = emptyList()) = withController(ctx) { mc ->
        if (inRoom()) return@withController
        val kept = (keep + handAddedAhead()).distinctBy { it.second.id }.sortedBy { it.first }
        val at = mc.currentMediaItemIndex.coerceAtLeast(0)
        if (mc.mediaItemCount > at + 1) mc.removeMediaItems(at + 1, mc.mediaItemCount)
        val cur = queue.value.getOrNull(at) ?: now.value.track
        val keptIds = kept.map { it.second.id }.toSet()
        val future = tracks.filterNot { it.id == cur?.id || it.id in keptIds }.toMutableList()
            .apply { kept.forEach { (place, t) -> if (t.id != cur?.id) add((place - 1).coerceIn(0, size), t) } }
        if (kept.isNotEmpty()) MusicLog.add("radio: kept ${kept.size} song${if (kept.size == 1) "" else "s"} you added by hand in place")
        if (future.isNotEmpty()) mc.addMediaItems(mc.mediaItemCount, future.map(::item))
        queue.value = listOfNotNull(cur) + future
        upgradeArt(ctx, 0)
    }

    val radioLabel = MutableStateFlow("")

    // ───── Xstream Music: radio, Song ↔ Video ─────
    /** song id ↔ its other version (from YouTube Music's queue): a Song with a music video, or the reverse. */
    val counterparts = java.util.concurrent.ConcurrentHashMap<String, String>()
    /** The Now playing page shows the picture (Video) or the cover (Song). */
    val videoMode = MutableStateFlow(false)
    private var radioJob: kotlinx.coroutines.Job? = null
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main)

    fun ytTrack(i: YtmItem, from: String? = null) = LiveServer.Track(id = "yt:" + i.id, title = i.title, artist = i.subtitle.substringAfter("Song • ").substringAfter("Video • ").substringBefore(" • "),
        album = from, durationMs = i.durationMs, format = if (i.kind == YtmKind.VIDEO) "ytv" else "yt", artworkURL = ytHd(i.thumb))

    /** Plays [i] and fills the queue with its YouTube Music radio (like tapping a song in YouTube Music). */
    fun startRadio(ctx: Context, i: YtmItem) {
        MusicLog.add("play ${if (i.kind == YtmKind.VIDEO) "video" else "song"} \"${i.title}\" · ${i.subtitle.take(60)} · with its radio")
        videoMode.value = i.kind == YtmKind.VIDEO
        val keep = if (inRoom()) emptyList() else handAddedAhead()   // 0.9.23.1: songs added by hand stay in Up next
        play(ctx, listOf(ytTrack(i)), 0)
        radioLabel.value = i.title + " mix"
        radioJob?.cancel()
        radioJob = scope.launch {
            val r0 = android.os.SystemClock.elapsedRealtime()
            val n = runCatching { YtMusic.next(i.id, "RDAMVM" + i.id) }.getOrNull() ?: run { MusicLog.add("radio failed for \"${i.title}\" (no answer)"); return@launch }
            MusicLog.add("radio: ${n.queue.size} songs in ${android.os.SystemClock.elapsedRealtime() - r0} ms")
            counterparts.putAll(n.counterparts)
            radioChips.value = n.chips; radioChip.value = n.chips.firstOrNull()?.first
            n.title?.let { radioLabel.value = it }
            if (Feature.musicFix1) {
                val mix = RadioMix.build(i.id, n)
                mix.extra?.let { counterparts.putAll(it.counterparts) }
                MusicLog.add("radio: ${mix.songs.size} songs, all shuffled (new order each play), flavour: ${mix.flavour}")
                if (inRoom()) ListenSync.shareQueue(listOf(ytTrack(i)) + mix.songs.map { ytTrack(it) })   // 0.9.31: the room gets it too
                else replaceRadio(ctx, mix.songs.map { ytTrack(it) }, keep)
            } else {
                if (inRoom()) ListenSync.shareQueue(listOf(ytTrack(i)) + n.queue.filter { it.id != i.id }.map { ytTrack(it) })
                else replaceRadio(ctx, n.queue.filter { it.id != i.id }.map { ytTrack(it) }, keep)
            }
        }
    }

    /** Up next chips of the radio playing (label → "playlistId|params") and the one picked. */
    val radioChips = kotlinx.coroutines.flow.MutableStateFlow<List<Pair<String, String>>>(emptyList())
    val radioChip = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    /** A chip tapped: the songs after this one become that version of the radio. */
    fun pickChip(ctx: Context, label: String) {
        if (inRoom()) { Snack.show("Mixes are off in a shared room"); return }
        val v = radioChips.value.firstOrNull { it.first == label }?.second ?: return
        MusicLog.add("radio chip: $label")
        val cur = now.value.track?.id?.removePrefix("yt:") ?: return
        radioChip.value = label
        radioJob?.cancel()
        radioJob = scope.launch {
            val n = runCatching { YtMusic.next(cur, v.substringBefore('|'), v.substringAfter('|').ifBlank { null }) }.getOrNull() ?: return@launch
            counterparts.putAll(n.counterparts)
            dismissQueue()
            appendRadio(ctx, n.queue.filter { it.id != cur }.map { ytTrack(it) })
        }
    }

    /** Plays an album / playlist as it is (Play all / Shuffle / a song in it). */
    fun playList(ctx: Context, list: List<YtmItem>, index: Int, label: String) {
        val songs = list.filter { it.kind == YtmKind.SONG || it.kind == YtmKind.VIDEO }
        if (songs.isEmpty()) return
        val at = songs.indexOf(list.getOrNull(index)).coerceAtLeast(0)
        videoMode.value = false
        radioLabel.value = label
        MusicLog.add("play list \"$label\" · song ${at + 1} of ${songs.size}")
        val tracks = songs.map { ytTrack(it, label) }
        // 0.9.82 review: the small covers of the 6 songs on each side are asked for now, the same way the player's fan asks.
        runCatching { val l = coil.Coil.imageLoader(ctx); (-6..6).map { ((at + it) % tracks.size + tracks.size) % tracks.size }.distinct().forEach { i -> tracks[i].artworkURL?.takeIf { it.isNotBlank() }?.let { u -> l.enqueue(coil.request.ImageRequest.Builder(ctx).data(u).size(96).build()) } } }
        play(ctx, tracks, at)
    }

    /** Adds the radio's next songs when the queue is about to end. */
    fun ensureMoreRadio(ctx: Context) {
        if (inRoom()) return
        val mc = controller ?: return
        if (mc.mediaItemCount - mc.currentMediaItemIndex > 3 || radioJob?.isActive == true) return
        val last = queue.value.lastOrNull()?.id?.removePrefix("yt:") ?: return
        radioJob = scope.launch {
            val n = runCatching { YtMusic.next(last, "RDAMVM$last") }.getOrNull() ?: run { MusicLog.add("radio: more songs failed (no answer)"); return@launch }
            // 0.9.23.1: the whole list shuffled (the last queued song in it is dropped as a repeat by appendRadio)
            val more = if (Feature.musicFix1) RadioMix.shuffleFrom(n.queue, 0) else n.queue
            MusicLog.add(
                if (Feature.musicFix1) "radio: ${more.size} more songs, all shuffled, flavour: none"
                else "radio: ${n.queue.size} more songs added"
            )
            counterparts.putAll(n.counterparts)
            appendRadio(ctx, more.map { ytTrack(it) })
        }
    }

    fun addNext(ctx: Context, i: YtmItem) {
        if (inRoom()) { addToQueue(ctx, i); return }
        MusicLog.add("play next: \"${i.title}\""); handAdded.add("yt:" + i.id); playNext(ctx, ytTrack(i))
    }
    fun addToQueue(ctx: Context, i: YtmItem) {
        if (inRoom()) {
            MusicLog.add("room: \"${i.title}\" goes to the shared queue")
            scope.launch { ListenRoom.addTrack(ytTrack(i)) }
            return
        }
        withController(ctx) { mc ->
            MusicLog.add("added to queue: \"${i.title}\"")
            val t = ytTrack(i); handAdded.add(t.id); mc.addMediaItem(item(t)); queue.value = queue.value + t
        }
    }
/** The list first, then the player: the player answers at once and reads the list. */
    fun removeAt(i: Int) {
        val mc = controller ?: return
        if (i !in 0 until mc.mediaItemCount || i == mc.currentMediaItemIndex) return
        MusicLog.add("removed queue item ${i + 1}")
        queue.value = queue.value.filterIndexed { k, _ -> k != i }
        mc.removeMediaItem(i)
    }

    /** 0.9.59: a song in Up next dragged to another place. The song playing goes on, also when it is the one moved. */
    fun moveItem(from: Int, to: Int): Boolean {
        val mc = controller ?: return false
        val q = queue.value
        if (from == to || from !in q.indices || to !in q.indices) return false
        if (inRoom()) { Snack.show("The room keeps its own order"); return false }
        if (q.size != mc.mediaItemCount) { MusicLog.add("up next: not moved, the list and the player differ (${q.size} / ${mc.mediaItemCount})"); return false }
        MusicLog.add("up next: \"${q[from].title}\" moved ${from + 1} → ${to + 1}")
        if (from != mc.currentMediaItemIndex) handAdded.add(q[from].id)   // a place chosen by hand is kept when the radio changes
        queue.value = q.toMutableList().apply { add(to, removeAt(from)) }
        mc.moveMediaItem(from, to)
        publish()
        return true
    }
    /** Up next menu: right after the song playing. */
    fun moveToNext(i: Int) { val cur = controller?.currentMediaItemIndex ?: return; moveItem(i, if (i < cur) cur else cur + 1) }
    fun dismissQueue() { MusicLog.add("up next cleared"); controller?.let { mc -> val at = mc.currentMediaItemIndex; if (mc.mediaItemCount > at + 1) mc.removeMediaItems(at + 1, mc.mediaItemCount); queue.value = queue.value.take(at + 1) } }

    /**
     * The picture: on (inline: at most [maxHeight] px tall; full screen: any size the connection carries) or off (Song:
     * only the sound is downloaded). Track selection only: the song never stops.
     */
    private var lastVideo: Pair<Boolean, Int>? = null
    private var lastVideoMc: Any? = null
    // 0.9.13: only change tracks when something really changed — every change re-buffers (the pause when a video opened).
    fun setVideo(on: Boolean, maxHeight: Int = Int.MAX_VALUE) {
        val mc = controller ?: return
        val want = on to maxHeight
        if (want == lastVideo && mc === lastVideoMc) return
        lastVideo = want; lastVideoMc = mc
        mc.trackSelectionParameters = mc.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_VIDEO, !on)
            .apply { if (maxHeight == Int.MAX_VALUE) clearVideoSizeConstraints() else setMaxVideoSize(Int.MAX_VALUE, maxHeight) }
            .build()
    }

    /** Switches the song playing to its other version (Song → its music video, Video → the song) at the same second. */
    fun swapVersion(ctx: Context, toId: String, asVideo: Boolean) = withController(ctx) { mc ->
        val i = mc.currentMediaItemIndex; val pos = mc.currentPosition
        val cur = queue.value.getOrNull(i) ?: return@withController
        val t = cur.copy(id = "yt:$toId", format = if (asVideo) "ytv" else "yt")
        MusicLog.add("switched to the ${if (asVideo) "video" else "song"} version at ${MusicLog.t(pos)}")
        mc.replaceMediaItem(i, item(t)); mc.seekTo(i, pos); mc.play()
        queue.value = queue.value.toMutableList().apply { set(i, t) }
        publish()
    }

    private val sleepHandler = android.os.Handler(android.os.Looper.getMainLooper())
    /** Sleep timer: music pauses after [ms]. */
    fun sleepIn(ms: Long) { MusicLog.add("sleep timer: ${ms / 60_000} min"); sleepHandler.removeCallbacksAndMessages(null); sleepHandler.postDelayed({ MusicLog.add("sleep timer: music paused"); controller?.pause() }, ms) }

    // 0.9.13: the newest picture view owns the video. Full screen closing used to clear the surface AFTER the small
    // player had attached its own view, so portrait kept the last frame from when full screen opened.
    private val videoViews = ArrayList<java.lang.ref.WeakReference<android.view.TextureView>>()
    fun attachVideo(tv: android.view.TextureView) {
        videoViews.removeAll { it.get() == null || it.get() === tv }
        videoViews.add(java.lang.ref.WeakReference(tv)); controller?.setVideoTextureView(tv)
    }
    /** A view goes away: if it was showing the video, the one under it (the small player) gets the picture back. */
    fun detachVideo(tv: android.view.TextureView) {
        val top = videoViews.lastOrNull()?.get()
        videoViews.removeAll { it.get() == null || it.get() === tv }
        if (top !== tv) return
        val below = videoViews.lastOrNull()?.get()
        if (below != null) controller?.setVideoTextureView(below) else controller?.clearVideoTextureView(tv)
    }
    fun videoSize(): androidx.media3.common.VideoSize = controller?.videoSize ?: androidx.media3.common.VideoSize.UNKNOWN
    fun hasVideoTrack(): Boolean = controller?.currentTracks?.groups?.any { it.type == androidx.media3.common.C.TRACK_TYPE_VIDEO } == true

    /** Adds a song to play right after the current one. */
    fun playNext(ctx: Context, t: LiveServer.Track) = withController(ctx) { mc ->
        if (mc.mediaItemCount == 0) { play(ctx, listOf(t), 0); return@withController }
        val at = (mc.currentMediaItemIndex + 1).coerceAtMost(mc.mediaItemCount)
        mc.addMediaItem(at, item(t)); queue.value = queue.value.toMutableList().apply { add(at.coerceAtMost(size), t) }
    }

    fun toggle() { MusicLog.add("tap: ${if (controller?.isPlaying == true) "pause" else "play"}"); controller?.let { if (it.isPlaying) it.pause() else { if (it.playbackState == Player.STATE_IDLE) it.prepare(); it.play() } }; publish() }
    @Volatile private var waitingForNet = false
    private fun online(ctx: android.content.Context): Boolean = runCatching {
        val cm = ctx.getSystemService(android.net.ConnectivityManager::class.java)
        cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
    }.getOrDefault(true)

    fun next() { MusicLog.add("tap: next (skipped at ${MusicLog.t(controller?.currentPosition ?: 0)})"); MusicFade.skip { controller?.seekToNextMediaItem(); publish() } }
    fun previous() { MusicLog.add("tap: previous"); if ((controller?.currentPosition ?: 0) > 4_000) { controller?.seekTo(0); publish() } else MusicFade.skip { controller?.seekToPreviousMediaItem(); publish() } }
    fun seekTo(ms: Long) { MusicLog.add("tap: seek ${MusicLog.t(controller?.currentPosition ?: 0)} → ${MusicLog.t(ms)}"); controller?.seekTo(ms); publish() }
    fun jumpTo(i: Int) { MusicLog.add("tap: queue item ${i + 1}"); val id = queue.value.getOrNull(i)?.id; MusicFade.skip { val at = if (queue.value.getOrNull(i)?.id == id) i else queue.value.indexOfFirst { t -> t.id == id }.coerceAtLeast(0); controller?.let { it.seekTo(at, 0); it.play() }; publish() } }
    fun shuffle() {
        if (inRoom()) { Snack.show("Shuffle is off in a shared room"); return }
        MusicLog.add("tap: shuffle"); controller?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled }; publish()
    }
    fun cycleRepeat() {
        if (inRoom()) { Snack.show("Repeat is off in a shared room"); return }
        MusicLog.add("tap: repeat")
        controller?.let { it.repeatMode = when (it.repeatMode) { Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL; Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE; else -> Player.REPEAT_MODE_OFF } }
        publish()
    }
    fun stop() { MusicLog.add("stopped (queue cleared)"); controller?.let { it.stop(); it.clearMediaItems() }; queue.value = emptyList(); now.value = Now(); clearSession() }

    // ───── 0.9.16: the last session comes back (paused, whole queue) when the app opens again, like YouTube Music ─────
    @kotlinx.serialization.Serializable
    private data class Session(val queue: List<LiveServer.Track> = emptyList(), val index: Int = 0, val posMs: Long = 0, val label: String = "", val at: Long = 0)
    private var lastSaveAt = 0L
    private var lastSavedPlaying = false
    @Volatile private var restoring = false
    private fun sessionFile(): java.io.File? = appCtx?.let { java.io.File(java.io.File(it.filesDir, "music").apply { mkdirs() }, "session.json") }
    private fun saveSession(force: Boolean) {
        if (restoring) return
        val q = queue.value
        val n = now.value
        if (q.isEmpty() || n.track == null) return
        val t = System.currentTimeMillis()
        if (!force && t - lastSaveAt < 5_000) return
        lastSaveAt = t; lastSavedPlaying = n.playing
        val s = Session(q.take(300), n.index.coerceIn(0, q.lastIndex.coerceAtMost(299)), n.posMs, radioLabel.value, t)
        val f = sessionFile() ?: return
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            runCatching { f.writeText(Api.json.encodeToString(Session.serializer(), s)) }
        }
    }
    private fun clearSession() { runCatching { sessionFile()?.delete() } }

    /** App opened with nothing playing: put the last queue back, paused where it was (no sound until you press play). */
    fun restoreSession(ctx: Context) {
        init(ctx)
        if (queue.value.isNotEmpty() || now.value.track != null) return
        val f = sessionFile() ?: return
        val s = runCatching { if (f.isFile) Api.json.decodeFromString(Session.serializer(), f.readText()) else null }.getOrNull() ?: return
        if (s.queue.isEmpty()) return
        val i = s.index.coerceIn(0, s.queue.lastIndex)
        withController(ctx) { mc ->
            if (mc.mediaItemCount > 0) return@withController   // something started meanwhile
            restoring = true
            queue.value = s.queue
            radioLabel.value = s.label
            mc.setMediaItems(s.queue.map(::item), i, s.posMs.coerceAtLeast(0))
            mc.playWhenReady = false
            mc.prepare()
            restoring = false
            publish()
            upgradeArt(ctx, i)
            MusicLog.add("last session back: \"${s.queue[i].title}\" at ${MusicLog.t(s.posMs)}, ${s.queue.size} songs in the queue (paused)")
        }
    }
    /** A movie starts: music pauses (audio focus does it too; this also covers players that don't ask for it). */
    /** Widget buttons: "prev", "toggle", "next" ([done] is called once it's sent). */
    fun control(ctx: Context, action: String, done: () -> Unit) {
        MusicLog.add("widget: $action")
        val timeout = android.os.Handler(android.os.Looper.getMainLooper())
        timeout.postDelayed({ done() }, 8_000)
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            withController(ctx) { mc ->
                when (action) {
                    "prev" -> if (mc.currentPosition > 4_000) mc.seekTo(0) else mc.seekToPreviousMediaItem()
                    "next" -> mc.seekToNextMediaItem()
                    else -> if (mc.isPlaying) mc.pause() else { if (mc.playbackState == Player.STATE_IDLE) mc.prepare(); mc.play() }
                }
                timeout.removeCallbacksAndMessages(null); done()
            }
        }
    }

    /**
     * Surf UI's power button. On: the last songs play on from where they were, with no screen open. Off: the player, its
     * notification and the service end; the songs are remembered for the next time.
     */
    fun power(ctx: Context, on: Boolean, done: () -> Unit) {
        init(ctx); MusicLog.add("power button: ${if (on) "on" else "off"}")
        var told = false
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        fun end() { if (!told) { told = true; main.removeCallbacksAndMessages(null); done() } }
        main.postDelayed({ end() }, 8_000)
        if (on) withController(ctx) { mc ->
            if (mc.mediaItemCount == 0) {
                val s = runCatching { sessionFile()?.takeIf { it.isFile }?.let { Api.json.decodeFromString(Session.serializer(), it.readText()) } }.getOrNull()
                if (s != null && s.queue.isNotEmpty()) {
                    val i = s.index.coerceIn(0, s.queue.lastIndex)
                    queue.value = s.queue; radioLabel.value = s.label
                    mc.setMediaItems(s.queue.map(::item), i, s.posMs.coerceAtLeast(0)); mc.prepare(); upgradeArt(ctx, i)
                } else (SurfRecs.saved(ctx).firstOrNull() ?: MusicLibraryStore.active().history.firstOrNull()?.item)?.let { startRadio(ctx, it) } ?: Snack.show("Play a song in ${Brand.NAME} Music first")
            } else if (mc.playbackState == Player.STATE_IDLE) mc.prepare()
            mc.play(); publish(); main.postDelayed({ end() }, 500)
        } else {
            saveSession(true)
            controller?.let { it.pause(); it.clearMediaItems(); it.release() }; controller = null
            queue.value = emptyList(); now.value = Now()
            runCatching { ctx.stopService(android.content.Intent(ctx, MusicService::class.java)) }
            main.postDelayed({ end() }, 350)
        }
    }

    fun pauseForVideo() { if (controller?.isPlaying == true) MusicLog.add("paused for a movie"); controller?.takeIf { it.isPlaying }?.pause() }
    /** Position of the song playing now (for "Video": the music video starts at the same second). */
    fun positionMs(): Long = controller?.currentPosition ?: 0L
    /** 0.9.15: Listen together plays a little faster / slower for a moment to stay with the room (1 = normal). */
    fun syncSpeed(f: Float) { controller?.setPlaybackSpeed(f) }
}


/** Serves "ytmpd://track/<id>" (the DASH manifest made by [YtDirect.dashManifest]); everything else goes upstream. */
@OptIn(UnstableApi::class)
private class MpdOrUpstream(private val up: androidx.media3.datasource.DataSource) : androidx.media3.datasource.DataSource {
    private var mem: androidx.media3.datasource.ByteArrayDataSource? = null
    override fun addTransferListener(transferListener: androidx.media3.datasource.TransferListener) = up.addTransferListener(transferListener)
    override fun open(dataSpec: androidx.media3.datasource.DataSpec): Long {
        if (dataSpec.uri.scheme == "ytmpd") {
            val id = dataSpec.uri.lastPathSegment.orEmpty()
            val xml = runBlocking { YtDirect.dashManifest(id, MusicQuality.hi) } ?: throw IOException("This video isn't available right now")
            return androidx.media3.datasource.ByteArrayDataSource(xml.toByteArray()).also { mem = it }.open(dataSpec)
        }
        mem = null
        return up.open(dataSpec)
    }
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = mem?.read(buffer, offset, length) ?: up.read(buffer, offset, length)
    override fun getUri(): Uri? = mem?.uri ?: up.uri
    override fun getResponseHeaders(): Map<String, List<String>> = if (mem != null) emptyMap() else up.responseHeaders
    override fun close() { mem?.close(); mem = null; up.close() }
}


/** The next song's stream address, fetched ahead (no wait between songs). */
object MusicPrefetch {
    private val done = java.util.Collections.synchronizedSet(HashSet<String>())
    private val io = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)
    fun ahead(u: android.net.Uri) {
        val id = u.lastPathSegment ?: return
        if (!done.add(u.scheme + id)) return
        io.launch {
            when (u.scheme) {
                "ytm" -> runCatching { YtDirect.music(id) }
                "ytmpd" -> runCatching { YtDirect.musicStreams(id) }
            }
        }
        if (done.size > 300) done.clear()
    }
}
