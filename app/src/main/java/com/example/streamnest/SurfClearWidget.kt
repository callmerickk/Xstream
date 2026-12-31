package com.example.streamnest

// 0.9.81: Xstream Music on the home screen without a background. A stack of posters to slide with the finger (the one thing
// Android's home screen lets a finger slide inside a widget), a tap plays that song, and the same power button. With music on
// the stack is the queue from the song playing now; with music off it is Recommended, so a tap also turns music on.

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService

object SurfClear {
    class Poster(val id: String, val art: String?)
    /** The queue's posters; null = music is off. */
    @Volatile private var queue: List<Poster>? = null
    /** Where in the stack the finger tapped last: the song playing keeps that place, so the poster in front stays in front. */
    private var place = 0
    private var shown = ""
    private var sent = ""

    fun ids(ctx: Context) = runCatching { AppWidgetManager.getInstance(ctx).getAppWidgetIds(ComponentName(ctx, SurfClearWidget::class.java)) }.getOrNull() ?: IntArray(0)
    fun posters(ctx: Context): List<Poster> = queue ?: SurfRecs.saved(ctx).map { Poster(it.id, it.coverUrl()) }.take(16)
    private fun press(ctx: Context, a: String, code: Int) = PendingIntent.getBroadcast(ctx, code, Intent(ctx, MusicWidgetControl::class.java).setAction(a), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun RemoteViews.now(ctx: Context) {
        val p = MusicService.live?.takeIf { it.mediaItemCount > 0 }; val m = p?.currentMediaItem?.mediaMetadata
        val there = if (p != null) View.VISIBLE else View.GONE
        setTextViewText(R.id.wc_title, m?.title ?: "${Brand.NAME} Music"); setTextViewText(R.id.wc_artist, if (p != null) m?.artist ?: "" else "Off. Tap a poster to play")
        setViewVisibility(R.id.wc_keys, there); setViewVisibility(R.id.wc_progress, there); setViewVisibility(R.id.wc_line, there)
        if (p != null) {
            setImageViewResource(R.id.wc_play, if (p.playWhenReady && p.playbackState != androidx.media3.common.Player.STATE_ENDED) R.drawable.ic_ws_pause else R.drawable.ic_ws_play)
            setProgressBar(R.id.wc_progress, 1000, if (p.duration > 0) (p.currentPosition * 1000 / p.duration).toInt().coerceIn(0, 1000) else 0, false)
        } else setTextViewText(R.id.wc_line, "")
    }

    fun whole(ctx: Context, id: Int): RemoteViews = RemoteViews(ctx.packageName, R.layout.widget_surf_clear).apply {
        setOnClickPendingIntent(R.id.wc_power, press(ctx, "power", 91)); setOnClickPendingIntent(R.id.wc_empty, press(ctx, "power", 91))
        setOnClickPendingIntent(R.id.wc_prev, press(ctx, "prev", 78)); setOnClickPendingIntent(R.id.wc_play, press(ctx, "toggle", 79)); setOnClickPendingIntent(R.id.wc_next, press(ctx, "next", 80))
        val open = MusicOpen.player(ctx); for (v in intArrayOf(R.id.wc_title, R.id.wc_artist, R.id.wc_line)) setOnClickPendingIntent(v, open)
        setRemoteAdapter(R.id.wc_stack, Intent(ctx, SurfClearService::class.java).setData(Uri.parse("surfclear://$id"))); setEmptyView(R.id.wc_stack, R.id.wc_empty)
        setPendingIntentTemplate(R.id.wc_stack, PendingIntent.getBroadcast(ctx, 94, Intent(ctx, MusicWidgetControl::class.java).setAction("poster"), (if (android.os.Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0) or PendingIntent.FLAG_UPDATE_CURRENT))
        now(ctx)
    }
    private fun send(ctx: Context, i: IntArray, what: RemoteViews.() -> Unit) { runCatching { AppWidgetManager.getInstance(ctx).partiallyUpdateAppWidget(i, RemoteViews(ctx.packageName, R.layout.widget_surf_clear).apply(what)) } }

    /** Something changed in the player (main thread). */
    fun changed(ctx: Context) {
        val i = ids(ctx); if (i.isEmpty()) return
        val p = MusicService.live?.takeIf { it.mediaItemCount > 0 }
        val state = if (p == null) "off" else "${p.currentMediaItem?.mediaId}|${p.currentMediaItem?.mediaMetadata?.title}|${p.playWhenReady}|${p.playbackState == androidx.media3.common.Player.STATE_ENDED}|${if (p.duration > 0) p.currentPosition * 200 / p.duration else 0}"
        if (state != sent) { sent = state; send(ctx, i) { now(ctx) } }
        val l = p?.let { q -> val a = q.currentMediaItemIndex.coerceAtLeast(0); (a until minOf(a + 14, q.mediaItemCount)).map { k -> q.getMediaItemAt(k).let { Poster(it.mediaId, it.mediaMetadata.artworkUri?.toString()) } } }
        val turned = l?.let { x -> val n = x.size; val at = place % n; List(n) { k -> x[(k - at + n) % n] } }
        val key = turned?.joinToString("|") { it.id } ?: "off"
        if (key != shown) { shown = key; queue = turned; runCatching { AppWidgetManager.getInstance(ctx).notifyAppWidgetViewDataChanged(i, R.id.wc_stack) } }
    }
    fun line(ctx: Context, text: String) { val i = ids(ctx); if (i.isNotEmpty()) send(ctx, i) { setTextViewText(R.id.wc_line, text) } }

    /** A poster was tapped: a song of the queue plays at once, any other starts its own radio. */
    fun tap(ctx: Context, id: String, at: Int) {
        place = at.coerceAtLeast(0)
        val p = MusicService.live
        val k = if (p == null) -1 else (0 until p.mediaItemCount).firstOrNull { it >= p.currentMediaItemIndex && p.getMediaItemAt(it).mediaId == id } ?: -1
        if (p != null && k >= 0) { if (k != p.currentMediaItemIndex) { p.seekTo(k, 0L); if (p.playbackState == androidx.media3.common.Player.STATE_IDLE) p.prepare(); p.play() } else if (p.isPlaying) p.pause() else p.play() }
        else SurfRecs.play(ctx, id)
    }
    fun pin(ctx: Context) {
        SurfRecs.offer(ctx); val m = AppWidgetManager.getInstance(ctx)
        val ok = runCatching { android.os.Build.VERSION.SDK_INT >= 26 && m.isRequestPinAppWidgetSupported && m.requestPinAppWidget(ComponentName(ctx, SurfClearWidget::class.java), null, null) }.getOrDefault(false)
        if (!ok) Snack.show("Hold your home screen › Widgets › ${Brand.NAME} · Clear player")
    }
}

class SurfClearWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, m: AppWidgetManager, ids: IntArray) {
        ids.forEach { m.updateAppWidget(it, SurfClear.whole(ctx, it)) }
        SurfClear.changed(ctx)
        if (SurfRecs.saved(ctx).isEmpty()) SurfRecs.load(ctx)
    }
}

/** The posters of the stack. */
class SurfClearService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory = object : RemoteViewsFactory {
        private var l: List<SurfClear.Poster> = emptyList()
        override fun onCreate() {}
        override fun onDataSetChanged() { l = SurfClear.posters(applicationContext) }
        override fun onDestroy() {}
        override fun getCount() = l.size
        override fun getLoadingView(): RemoteViews? = RemoteViews(packageName, R.layout.widget_surf_clear_item)
        override fun getViewTypeCount() = 1
        override fun getItemId(position: Int) = position.toLong()
        override fun hasStableIds() = false
        override fun getViewAt(position: Int): RemoteViews = RemoteViews(packageName, R.layout.widget_surf_clear_item).apply {
            val it = l.getOrNull(position) ?: return@apply
            kotlinx.coroutines.runBlocking { picture(applicationContext, it.art, 320) }?.let { b -> setImageViewBitmap(R.id.wci_art, rounded(b, 300, 52f)) }
            setOnClickFillInIntent(R.id.wci_root, Intent().putExtra("song", it.id).putExtra("at", position))
        }
    }
}
