package com.example.streamnest

import android.content.Context
import java.io.IOException

/**
 * 0.9.23: a song's audio from every source in turn, never a silent skip.
 * YouTube (anonymous clients, 6 s each, 15 s in all) → your signed-in YouTube Music → SimpMusic plugin → JioSaavn
 * (only a real match, switch in Music settings). While the backups are asked, the song shows "Trying another source…".
 * When all of them fail the player gets [Unplayable] with the reasons, shows "Couldn't play — skipped" and logs it.
 */
object MusicChain {
    /** Thrown to the player when no source has the song (message = the reason shown and logged). */
    class Unplayable(val reason: String) : IOException("Couldn't play — skipped · $reason")

    @Volatile var appCtx: Context? = null

    /** The song's audio, or [Unplayable]. [force]: a tap / the song about to play (ignores the 40 s failed-memory). */
    suspend fun audio(videoId: String, force: Boolean = true): YtDirect.MusicSrc {
        val t0 = android.os.SystemClock.elapsedRealtime()
        // 0.9.39: refused twice while playing: straight to the other sources.
        val skipYt = YtDirect.refusedTwice(videoId)
        if (YtDirect.cached(videoId) || !skipYt) YtDirect.music(videoId, force)?.let { return it }
        val why = mutableListOf("YouTube: " + (if (skipYt) "refused while playing" else YtDirect.lastReason[videoId] ?: "no audio"))
        note(videoId, "Trying another source…")
        try {
            if (!skipYt) YtDirect.musicSignedIn(videoId)?.let { return done(videoId, "signed-in YouTube Music", t0, it) }
            why += "signed-in: no audio"
            SimpMusic.audio(videoId)?.let { return done(videoId, "SimpMusic", t0, it) }
            why += "SimpMusic: no audio"
            val ctx = appCtx
            if (ctx != null && JioSaavn.enabled(ctx)) {
                val t = track(videoId)
                if (t != null) JioSaavn.audio(t)?.let { YtDirect.keep(videoId, it); return done(videoId, "JioSaavn", t0, it) }
                why += "JioSaavn: " + if (t == null) "song details unknown" else "no matching song"
            } else why += "JioSaavn: off"
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { why += "error ${e.javaClass.simpleName}" }
        val reason = why.joinToString(" · ")
        MusicLog.add("song unplayable · $videoId · after ${android.os.SystemClock.elapsedRealtime() - t0} ms · $reason")
        throw Unplayable(shortReason(videoId))
    }

    private fun done(videoId: String, src: String, t0: Long, m: YtDirect.MusicSrc): YtDirect.MusicSrc {
        MusicLog.add("song address from $src · $videoId in ${android.os.SystemClock.elapsedRealtime() - t0} ms")
        note(videoId, null)
        return m
    }

    /** What the person reads: the main reason in a few words. */
    private fun shortReason(videoId: String): String = when {
        videoId in YtDirect.removed -> "removed from YouTube"
        YtDirect.blocked() -> "YouTube is limiting"
        else -> "no source has it"
    }

    private fun track(videoId: String): LiveServer.Track? =
        MusicPlayer.queue.value.firstOrNull { it.id == "yt:$videoId" }?.takeIf { it.title.isNotBlank() }

    /** Shows [text] under the song while it is the one playing (null clears it). */
    private fun note(videoId: String, text: String?) = runCatching {
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            val n = MusicPlayer.now.value
            if (n.track?.id == "yt:$videoId" && (text != null || n.error == "Trying another source…")) MusicPlayer.now.value = n.copy(error = text)
        }
    }
}
