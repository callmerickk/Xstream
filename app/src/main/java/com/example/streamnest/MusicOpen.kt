package com.example.streamnest

import android.app.PendingIntent
import android.content.Context
import android.content.Intent

/**
 * 0.9.23.1: the one tap target of the music notification / lock screen (media session), the phone's Island and the
 * home-screen widget. Whatever started the song (the main app or Music), a tap always opens the Music full player.
 * Without Music (StreamX without HAS_MUSIC) it opens the in-app player as before.
 */
object MusicOpen {
    /** "Open the full player" (read by MusicActivity; kept until a song is there to show). */
    const val EXTRA = "openPlayer"

    fun playerIntent(ctx: Context): Intent =
        if (Feature.music) Intent(ctx, MusicActivity::class.java).apply {
            action = "${ctx.packageName}.OPEN_MUSIC_PLAYER"
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("skipIntro", true); putExtra("openNow", true); putExtra(EXTRA, true)
            MusicLibraryStore.currentProfileId()?.let { putExtra("profileId", it) }
        } else Intent(ctx, MainActivity::class.java)
            .setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra("openMusic", true)

    /** One shared PendingIntent (same request code everywhere, so the session, widget and Island hold the same one). */
    fun player(ctx: Context): PendingIntent =
        PendingIntent.getActivity(ctx.applicationContext, 41, playerIntent(ctx.applicationContext), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
}
