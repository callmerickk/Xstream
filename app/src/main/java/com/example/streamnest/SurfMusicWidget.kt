package com.example.streamnest

// Xstream Music on the home screen in Surf UI (approved 30 Dec 2026). Two widgets and one power button: the player (posters,
// the line being sung, controls) and Recommended. Off means off: the music service ends and nothing of Music stays running.

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer

internal suspend fun picture(ctx: Context, url: String?, px: Int): Bitmap? = try {
    if (url.isNullOrBlank()) null
    else (coil.Coil.imageLoader(ctx).execute(coil.request.ImageRequest.Builder(ctx).data(url).size(px).allowHardware(false).build()).drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap
} catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }

internal fun rounded(src: Bitmap, side: Int, r: Float): Bitmap {
    val bars = src.width > src.height * 1.2f && src.width < src.height * 1.4f   // a 4:3 video frame has black bars
    val n = (minOf(src.width, src.height) * if (bars) 0.74f else 1f).toInt().coerceAtLeast(1)
    val out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
    val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG)
    val k = side / n.toFloat()
    p.shader = android.graphics.BitmapShader(src, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP).apply { setLocalMatrix(android.graphics.Matrix().apply { setTranslate(-(src.width - n) / 2f, -(src.height - n) / 2f); postScale(k, k) }) }
    android.graphics.Canvas(out).drawRoundRect(0f, 0f, side.toFloat(), side.toFloat(), r, r, p)
    return out
}

/** The player widget. The first drawing sets everything; after that only what changed is sent. 0.9.81: plain views only, on or
 *  off is a view that is there or not: some home screens (realme) build the widget again for every small change, and then a
 *  ViewFlipper plays all its animations again. */
object SurfWidget {
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var drawn = false
    private var sentAt = -1L
    private var sentPlay: Boolean? = null
    private var shownId: String? = null
    private var shownOn: Boolean? = null
    private var art: Bitmap? = null
    private var back: Bitmap? = null
    private var lines: List<LyricLine> = emptyList()
    private var linesFor: String? = null
    private var said = ""
    private var job: Job? = null

    private fun ids(ctx: Context) = runCatching { AppWidgetManager.getInstance(ctx).getAppWidgetIds(ComponentName(ctx, MusicWidget::class.java)) }.getOrNull() ?: IntArray(0)
    private fun running() = MusicService.live?.let { it.mediaItemCount > 0 } == true
    private fun press(ctx: Context, action: String, code: Int) = PendingIntent.getBroadcast(ctx, code, Intent(ctx, MusicWidgetControl::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    private fun RemoteViews.stand(on: Boolean) { setViewVisibility(R.id.ws_off, if (on) View.GONE else View.VISIBLE); setViewVisibility(R.id.ws_live, if (on) View.VISIBLE else View.GONE) }
    private fun send(ctx: Context, what: RemoteViews.() -> Unit) { val i = ids(ctx); if (i.isEmpty()) return
        // The first time after the app started everything is sent once: what the home screen kept may be from an older version.
        if (!drawn) { drawn = true; runCatching { AppWidgetManager.getInstance(ctx).updateAppWidget(i, whole(ctx).apply(what)) }; return }
        runCatching { AppWidgetManager.getInstance(ctx).partiallyUpdateAppWidget(i, RemoteViews(ctx.packageName, R.layout.widget_surf_music).apply(what)) } }

    /** Everything, for a widget that was just placed or after a restart of the phone. */
    fun whole(ctx: Context): RemoteViews = RemoteViews(ctx.packageName, R.layout.widget_surf_music).apply {
        val on = running()
        setTextViewText(R.id.ws_off_t, "${Brand.NAME} Music")
        setOnClickPendingIntent(R.id.ws_on, press(ctx, "power", 91)); setOnClickPendingIntent(R.id.ws_off, press(ctx, "power", 91)); setOnClickPendingIntent(R.id.ws_power, press(ctx, "power", 91))
        setOnClickPendingIntent(R.id.ws_prev, press(ctx, "prev", 78)); setOnClickPendingIntent(R.id.ws_play, press(ctx, "toggle", 79)); setOnClickPendingIntent(R.id.ws_next, press(ctx, "next", 80))
        val open = MusicOpen.player(ctx)
        for (v in intArrayOf(R.id.ws_art, R.id.ws_title, R.id.ws_artist, R.id.ws_line)) setOnClickPendingIntent(v, open)
        song(this); state(this)
        art?.let { setImageViewBitmap(R.id.ws_art0, it) }; back?.let { setImageViewBitmap(R.id.ws_bg0, it) }
        setTextViewText(R.id.ws_line0, said)
        stand(on)
        shownOn = on
        if (on && art == null) { shownId = null; main.post { changed(ctx) } }   // placed while music plays: its pictures come next
    }
    private fun song(v: RemoteViews) { val m = MusicService.live?.currentMediaItem?.mediaMetadata ?: return; v.setTextViewText(R.id.ws_title, m.title ?: ""); v.setTextViewText(R.id.ws_artist, m.artist ?: "") }
    private fun state(v: RemoteViews) {
        val p = MusicService.live ?: return
        val playing = p.playWhenReady && p.playbackState != androidx.media3.common.Player.STATE_ENDED
        v.setImageViewResource(R.id.ws_play, if (playing) R.drawable.ic_ws_pause else R.drawable.ic_ws_play)
        v.setProgressBar(R.id.ws_progress, 1000, if (p.duration > 0) (p.currentPosition * 1000 / p.duration).toInt().coerceIn(0, 1000) else 0, false)
    }

    /** Something changed in the player (main thread): the song, play or pause, on or off. */
    fun changed(ctx: Context) {
        SurfClear.changed(ctx)
        if (ids(ctx).isEmpty() && SurfClear.ids(ctx).isEmpty()) return
        val on = running()
        if (on != shownOn) { shownOn = on; send(ctx) { if (on) { song(this); state(this) }; stand(on) } }
        if (!on) { shownId = null; lines = emptyList(); linesFor = null; main.removeCallbacks(sing); return }
        val p = MusicService.live ?: return
        val id = p.currentMediaItem?.mediaId
        if (id != shownId) {
            shownId = id
            send(ctx) { song(this); state(this) }
            val at = p.currentMediaItemIndex
            val urls = (0..2).map { k -> if (at + k < p.mediaItemCount) p.getMediaItemAt(at + k).mediaMetadata.artworkUri?.toString() else null }
            job?.cancel()
            job = scope.launch {
                val made = withContext(Dispatchers.IO) { fan(ctx, urls) to wash(ctx, urls[0]) }
                if (shownId != id) return@launch
                art = made.first ?: art; back = made.second ?: back
                send(ctx) {
                    art?.let { setImageViewBitmap(R.id.ws_art0, it) }; back?.let { setImageViewBitmap(R.id.ws_bg0, it) }
                }
            }
            words(ctx, id, p)
        } else {
            // Only when there is something to see: play or pause, or the line moved by half a percent.
            val at = if (p.duration > 0) p.currentPosition * 200 / p.duration else 0L; val going = p.playWhenReady && p.playbackState != androidx.media3.common.Player.STATE_ENDED
            if (at != sentAt || going != sentPlay) { sentAt = at; sentPlay = going; send(ctx) { state(this) } }
        }
        if (p.isPlaying) { main.removeCallbacks(sing); sing.ctx = ctx.applicationContext; main.post(sing) }
    }

    /** The song's poster with the next two behind it. */
    private suspend fun fan(ctx: Context, urls: List<String?>): Bitmap? {
        val l = urls.map { picture(ctx, it, 260) }
        if (l[0] == null) return null
        val out = Bitmap.createBitmap(320, 270, Bitmap.Config.ARGB_8888); val c = android.graphics.Canvas(out)
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG)
        for (i in 2 downTo 0) { val b = l[i] ?: continue; val s = 226 - i * 26; p.alpha = 255 - i * 60
            c.save(); c.translate(6f + i * 44f, (270 - s) / 2f); c.rotate(i * 5f, s / 2f, s / 2f); c.drawBitmap(rounded(b, s, 34f), 0f, 0f, p); c.restore() }
        return out
    }
    /** The cover's colours, melted, with round corners. */
    private suspend fun wash(ctx: Context, url: String?): Bitmap? {
        val m = url?.let { SurfMeltArt.of(ctx, it) }?.asAndroidBitmap() ?: return null
        val w = 420; val h = 200; val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = android.graphics.Canvas(out)
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG)
        p.shader = android.graphics.BitmapShader(m, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP).apply { setLocalMatrix(android.graphics.Matrix().apply { setScale(w / 40f, w / 40f); postTranslate(0f, -(w - h) / 2f) }) }
        val r = android.graphics.RectF(0f, 0f, w.toFloat(), h.toFloat()); c.drawRoundRect(r, 34f, 34f, p)
        p.shader = null; p.color = 0x66000000; c.drawRoundRect(r, 34f, 34f, p)
        return out
    }

    private fun words(ctx: Context, id: String?, p: androidx.media3.exoplayer.ExoPlayer) {
        lines = emptyList(); linesFor = id; said = ""
        send(ctx) { setTextViewText(R.id.ws_line0, "") }; SurfClear.line(ctx, "")
        if (id == null) return
        val m = p.currentMediaItem?.mediaMetadata
        val t = LiveServer.Track(id = id, title = m?.title?.toString().orEmpty(), artist = m?.artist?.toString().orEmpty(), durationMs = p.duration.coerceAtLeast(0L))
        scope.launch {
            val l = runCatching { LyricsHub.candidates(t, id.removePrefix("yt:").takeIf { id.startsWith("yt:") }) }.getOrNull()?.firstOrNull { it.synced }?.lines ?: return@launch
            val r = if (LyricsRoman.savedMode(ctx) == "roman") withContext(Dispatchers.IO) { LyricsRoman.lines(id.removePrefix("yt:") + "#0", l.map { it.text }) } else null
            if (linesFor == id) { lines = l.mapIndexed { i, x -> r?.getOrNull(i)?.takeIf { it.isNotBlank() }?.let { x.copy(text = it) } ?: x }; main.removeCallbacks(sing); sing.ctx = ctx.applicationContext; main.post(sing) }
        }
    }
    /** Puts up the line being sung and sleeps until the next one. Not while the screen is off. */
    private val sing = object : Runnable {
        lateinit var ctx: Context
        override fun run() {
            val p = MusicService.live ?: return
            if (lines.isEmpty() || !p.isPlaying || ctx.getSystemService(android.os.PowerManager::class.java)?.isInteractive != true) return
            val at = p.currentPosition + 120L
            val i = lines.indexOfLast { it.startMs <= at }
            val text = lines.getOrNull(i)?.text?.trim().orEmpty()
            if (text != said) { said = text; send(ctx) { setTextViewText(R.id.ws_line0, text) }; SurfClear.line(ctx, text) }
            lines.getOrNull(i + 1)?.let { main.postDelayed(this, (it.startMs - at).coerceIn(120L, 30_000L)) }
        }
    }

    fun power(ctx: Context, done: () -> Unit) {
        val on = running()
        MusicPlayer.power(ctx, !on) { changed(ctx); SurfRecs.shown(ctx, !on); done() }
    }
}

// ───────────── Recommended ─────────────

object SurfRecs {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile var list: List<YtmItem> = emptyList(); private set
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("music", Context.MODE_PRIVATE)
    private fun ids(ctx: Context) = runCatching { AppWidgetManager.getInstance(ctx).getAppWidgetIds(ComponentName(ctx, SurfRecWidget::class.java)) }.getOrNull() ?: IntArray(0)
    fun saved(ctx: Context): List<YtmItem> { if (list.isEmpty()) list = runCatching { Api.json.decodeFromString(ListSerializer(YtmItem.serializer()), prefs(ctx).getString("surfRecs", "[]")!!) }.getOrDefault(emptyList()); return list }

    /** Music went on or off. Songs are only looked up while it is on. */
    fun shown(ctx: Context, on: Boolean) {
        val i = ids(ctx); if (i.isEmpty()) return
        runCatching { AppWidgetManager.getInstance(ctx).partiallyUpdateAppWidget(i, RemoteViews(ctx.packageName, R.layout.widget_surf_rec).apply { setViewVisibility(R.id.wr_off, if (on) View.GONE else View.VISIBLE); setViewVisibility(R.id.wr_live, if (on) View.VISIBLE else View.GONE) }) }
        if (on) load(ctx, i)
    }
    fun load(ctx: Context, i: IntArray = ids(ctx)) {
        scope.launch {
            SurfTune.profile(ctx)?.let { runCatching { MusicLibraryStore.open(ctx, it) } }
            val l = runCatching { YtMusic.home().shelves.flatMap { it.items }.filter { it.kind == YtmKind.SONG }.distinctBy { it.id }.take(20) }.getOrDefault(emptyList())
                .ifEmpty { MusicLibraryStore.active().history.map { it.item }.filter { it.kind == YtmKind.SONG }.take(20) }
            if (l.isNotEmpty()) { list = l; prefs(ctx).edit().putString("surfRecs", Api.json.encodeToString(ListSerializer(YtmItem.serializer()), l)).apply() }
            runCatching { AppWidgetManager.getInstance(ctx).notifyAppWidgetViewDataChanged(i, R.id.wr_grid); SurfClear.ids(ctx).let { c -> if (c.isNotEmpty()) AppWidgetManager.getInstance(ctx).notifyAppWidgetViewDataChanged(c, R.id.wc_stack) } }
        }
    }
    fun views(ctx: Context, id: Int): RemoteViews = RemoteViews(ctx.packageName, R.layout.widget_surf_rec).apply {
        val on = MusicService.live?.let { it.mediaItemCount > 0 } == true
        fun press(a: String, code: Int) = PendingIntent.getBroadcast(ctx, code, Intent(ctx, MusicWidgetControl::class.java).setAction(a), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        setOnClickPendingIntent(R.id.wr_on, press("power", 91)); setOnClickPendingIntent(R.id.wr_off, press("power", 91))
        setOnClickPendingIntent(R.id.wr_expand, PendingIntent.getActivity(ctx, 92, Intent(ctx, SurfExpandActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        setRemoteAdapter(R.id.wr_grid, Intent(ctx, SurfRecService::class.java).setData(Uri.parse("surfrec://$id"))); setEmptyView(R.id.wr_grid, R.id.wr_empty)
        setPendingIntentTemplate(R.id.wr_grid, PendingIntent.getBroadcast(ctx, 93, Intent(ctx, MusicWidgetControl::class.java).setAction("song"), (if (android.os.Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0) or PendingIntent.FLAG_UPDATE_CURRENT))
        setViewVisibility(R.id.wr_off, if (on) View.GONE else View.VISIBLE); setViewVisibility(R.id.wr_live, if (on) View.VISIBLE else View.GONE)
    }
    fun play(ctx: Context, id: String) { saved(ctx).firstOrNull { it.id == id }?.let { MusicPlayer.init(ctx); MusicPlayer.startRadio(ctx, it) } }

    /** Surf UI was used: the second widget can be picked from the phone's widget list from now on. */
    fun offer(ctx: Context) = runCatching {
        val pm = ctx.packageManager
        for (c in listOf(ComponentName(ctx, SurfRecWidget::class.java), ComponentName(ctx, SurfClearWidget::class.java))) if (pm.getComponentEnabledSetting(c) != android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED) pm.setComponentEnabledSetting(c, android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED, android.content.pm.PackageManager.DONT_KILL_APP)
    }
    fun pin(ctx: Context) {
        offer(ctx); val m = AppWidgetManager.getInstance(ctx)
        val ok = runCatching { android.os.Build.VERSION.SDK_INT >= 26 && m.isRequestPinAppWidgetSupported && m.requestPinAppWidget(ComponentName(ctx, SurfRecWidget::class.java), null, null) }.getOrDefault(false)
        if (!ok) Snack.show("Hold your home screen › Widgets › ${Brand.NAME} · Recommended")
    }
}

class SurfRecWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, m: AppWidgetManager, ids: IntArray) { ids.forEach { m.updateAppWidget(it, SurfRecs.views(ctx, it)) }; if (MusicService.live != null) SurfRecs.load(ctx, ids) }
}

/** The posters of the Recommended widget. */
class SurfRecService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory = object : RemoteViewsFactory {
        private var l: List<YtmItem> = emptyList()
        override fun onCreate() {}
        override fun onDataSetChanged() { l = SurfRecs.saved(applicationContext) }
        override fun onDestroy() {}
        override fun getCount() = l.size
        override fun getLoadingView(): RemoteViews? = RemoteViews(packageName, R.layout.widget_surf_rec_item)
        override fun getViewTypeCount() = 1
        override fun getItemId(position: Int) = position.toLong()
        override fun hasStableIds() = true
        override fun getViewAt(position: Int): RemoteViews = RemoteViews(packageName, R.layout.widget_surf_rec_item).apply {
            val it = l.getOrNull(position) ?: return@apply
            setTextViewText(R.id.wi_name, it.title)
            kotlinx.coroutines.runBlocking { picture(applicationContext, it.coverUrl(), 220) }?.let { b -> setImageViewBitmap(R.id.wi_art, rounded(b, 200, 40f)) }
            setOnClickFillInIntent(R.id.wi_root, Intent().putExtra("song", it.id))
        }
    }
}

/** "Expand": the panel grows out of the widget over the home screen, and only then looks for the other sections. */
class SurfExpandActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        XcImages.init(this); MusicPlayer.init(applicationContext)
        val b = intent.sourceBounds
        setContent { StreamNestTheme {
            val at = remember { IntArray(2).also { window.decorView.getLocationOnScreen(it) } }
            val from = b?.let { Rect((it.left - at[0]).toFloat(), (it.top - at[1]).toFloat(), (it.right - at[0]).toFloat(), (it.bottom - at[1]).toFloat()) }
            var open by remember { mutableStateOf(false) }; var ready by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) { SurfTune.profile(this@SurfExpandActivity)?.let { MusicLibraryStore.open(this@SurfExpandActivity, it) }; ready = true; open = true }
            LaunchedEffect(open) { if (ready && !open) { delay(430); finish(); @Suppress("DEPRECATION") overridePendingTransition(0, 0) } }
            CompositionLocalProvider(LocalSurf provides true) {
                Box(Modifier.fillMaxSize()) {
                    SurfPop(open, from, LocalConfiguration.current.screenWidthDp.dp - 20.dp, { open = false }, maxHeight = 760.dp, dim = 0.55f) {
                        SurfForYou(SurfRecs.saved(this@SurfExpandActivity), onClose = { open = false }) { i, l -> MusicPlayer.startRadio(this@SurfExpandActivity, i) }
                    }
                }
            }
        } }
    }
}
