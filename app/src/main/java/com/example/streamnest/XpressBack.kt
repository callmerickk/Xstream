package com.example.streamnest

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/**
 * Xpress goes on with the sound when it is minimised or the screen is off, with the phone's own media card (picture, title,
 * play, back and next). The player stays the one on the screen: this service only keeps it alive.
 */
@OptIn(UnstableApi::class)
class XpressService : MediaSessionService() {
    companion object {
        private var session: MediaSession? = null
        private var live: XpressService? = null
        private var asked = false

        /** Called when a video starts while Xpress is on the screen (Android allows starting it only then). */
        fun show(ctx: Context, s: MediaSession) {
            session = s
            live?.let { if (!it.isSessionAdded(s)) it.addSession(s); return }
            if (asked) return
            asked = runCatching { ctx.startService(Intent(ctx, XpressService::class.java)); true }.getOrElse { ActLog.add("XPRESS", "background play didn't start: ${it.message?.take(80)}"); false }
        }
        fun hide() {
            session = null; asked = false
            live?.run { sessions.forEach { removeSession(it) }; stopSelf() }
        }
    }

    override fun onCreate() {
        super.onCreate()
        live = this
        // Its own number: Music's card has another one, so they never replace each other.
        setMediaNotificationProvider(DefaultMediaNotificationProvider.Builder(this).setNotificationId(1771).build())
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val r = super.onStartCommand(intent, flags, startId)
        val s = session
        if (s == null) stopSelf() else if (!isSessionAdded(s)) addSession(s)
        return r
    }
    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session
    override fun onDestroy() { if (live === this) { live = null; asked = false }; super.onDestroy() }
}

/** The player as the phone's media card sees it: Next and Back belong to Xpress (what's up next, what was before). */
@OptIn(UnstableApi::class)
private class XpressRemote(player: Player, private val next: () -> Unit, private val back: () -> Unit) : ForwardingSimpleBasePlayer(player) {
    override fun getState(): State {
        val s = super.getState()
        return s.buildUpon().setAvailableCommands(s.availableCommands.buildUpon().addAll(Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_PREVIOUS).build()).build()
    }
    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: @Player.Command Int): ListenableFuture<*> = when (seekCommand) {
        Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> { next(); Futures.immediateVoidFuture() }
        Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> { back(); Futures.immediateVoidFuture() }
        else -> if (mediaItemIndex == C.INDEX_UNSET) Futures.immediateVoidFuture() else super.handleSeek(mediaItemIndex, positionMs, seekCommand)
    }
}

@OptIn(UnstableApi::class)
internal fun xpressSession(ctx: Context, player: Player, activity: Class<*>, next: () -> Unit, back: () -> Unit): MediaSession =
    MediaSession.Builder(ctx, XpressRemote(player, next, back)).setId("xpress${System.nanoTime()}")
        .setSessionActivity(PendingIntent.getActivity(ctx, 1771, Intent(ctx, activity).setAction(Intent.ACTION_MAIN).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        .build()

/**
 * Black bars that are part of the video file itself (a wide film saved as 16:9, a standing video saved lying down). They are
 * measured on the picture: only what stays black in every look counts, and one lit dot in a bar takes the crop back.
 */
class XpressBars {
    /** Share of the width / height that is black on each side. */
    var x = 0f; private set
    var y = 0f; private set
    private var bx = 1f; private var by = 1f; private var looks = 0
    fun reset() { x = 0f; y = 0f; bx = 1f; by = 1f; looks = 0 }
    /** One look; true = the crop changed. */
    fun look(b: android.graphics.Bitmap): Boolean {
        val w = b.width; val h = b.height
        val px = IntArray(w * h); b.getPixels(px, 0, w, 0, 0, w, h)
        fun lit(i: Int): Boolean { val c = px[i]; return maxOf((c shr 16) and 255, (c shr 8) and 255, c and 255) > 26 }
        fun row(r: Int) = (0 until w).any { lit(r * w + it) }
        fun col(c: Int) = (0 until h).any { lit(it * w + c) }
        var top = 0; while (top < h && !row(top)) top++
        if (top > h * 0.4f) return false   // a dark scene says nothing
        var low = 0; while (low < h && !row(h - 1 - low)) low++
        var left = 0; while (left < w && !col(left)) left++
        var right = 0; while (right < w && !col(w - 1 - right)) right++
        by = minOf(by, minOf(top, low) / h.toFloat()); bx = minOf(bx, minOf(left, right) / w.toFloat()); looks++
        fun ok(v: Float) = if (v < 0.015f || v > 0.36f) 0f else v
        val ny = ok(by); val nx = ok(bx)
        // Three looks before anything is cut; taking a cut back happens at once.
        if (looks < 3 && nx >= x && ny >= y) return false
        if (nx == x && ny == y) return false
        x = nx; y = ny; return true
    }
}
