package com.example.streamnest

import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 0.9.80: coming back from a video was slow. In the same moment the player closed its many connections, the page behind it got
 * the same film ready again (a second hidden player, up to 12 connections) and every plugin was asked for links. Now the page
 * comes first: [settled] waits until it stands and your finger rests, then the preparing goes on. Pressing Play doesn't wait.
 */
internal object AfterPlayer {
    @Volatile private var leftAt = 0L
    fun left() {
        if (BuildConfig.IS_TV) { TrailerHold.on.value = false; return }
        leftAt = SystemClock.elapsedRealtime()
        // What was being made ready behind the video (the next episode) stops now.
        Prepare.cancel()
        Multi.rest()
        @Suppress("OPT_IN_USAGE")
        GlobalScope.launch(Dispatchers.Main) { delay(1_800); if (PlayingSrc.open == 0) TrailerHold.on.value = false }
    }
    suspend fun settled() {
        val t0 = leftAt; if (t0 == 0L || BuildConfig.IS_TV) return
        while (true) {
            val gone = SystemClock.elapsedRealtime() - t0
            if (gone > 8_000 || (gone > 2_200 && System.currentTimeMillis() - UserIdle.lastTouch > 900)) return
            delay(150)
        }
    }
}
