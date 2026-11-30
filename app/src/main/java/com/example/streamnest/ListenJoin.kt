package com.example.streamnest

import android.content.Context

/**
 * Guest route for "Listen together".
 * Call it with whatever Together.join(...) returned, from every place that
 * would otherwise open the video player (invite link, ring, code box).
 *
 * Returns true  = it was a music room, we started the sync and opened Music.
 * Returns false = not a music room (or switch off): carry on exactly as before.
 */
object ListenJoin {
    fun handle(ctx: Context, st: RoomState?, openMusic: () -> Unit): Boolean {
        if (!Feature.listenTogether || st == null) return false
        if (!ListenTogether.isMusic(st)) return false
        // Sync must run even if Music was never opened in this session.
        ListenSync.init(ctx.applicationContext)
        MusicLog.add("listen: joined a music room, opening Music instead of the video player")
        openMusic()
        return true
    }
}
