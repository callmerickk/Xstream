package com.example.streamnest

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay

/** 0.9.23: square album covers (YouTube Music lh3 / ggpht, iTunes mzstatic) and the Now playing cover wait. */
object MusicArt {
    /** A square album cover. Such a cover is never replaced by a video frame. */
    fun isSquare(u: String?) = u != null && (u.contains("googleusercontent") || u.contains("ggpht") || u.contains("mzstatic.com"))
}

/**
 * Now playing waits up to 1.2 s for the song's HD album cover before it shows the small video frame, so a tapped song
 * doesn't open blurry and then jump. Returns null while waiting (the cover box stays empty).
 */
@Composable
fun rememberNowArt(t: LiveServer.Track?): String? {
    val art = t?.artworkURL
    var waited by remember(t?.id) { mutableStateOf(t == null || MusicArt.isSquare(art) || t.format == "ytv") }
    LaunchedEffect(t?.id) { if (!waited) { delay(1_200); waited = true } }
    return if (waited || MusicArt.isSquare(art)) art else null
}
