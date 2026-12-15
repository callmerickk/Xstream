package com.example.streamnest

// Worker piece W5 (reviewed): light glass, smoky backdrop for the Up next tray, poster colours, low-RAM check.
// Poster colours use plain pixel sampling: the app has no androidx.palette, and its own `Palette` object would clash.

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

fun Modifier.lightGlass(
    shape: Shape = RoundedCornerShape(22.dp),
    tint: Color = Color.White,
    strength: Float = 1f,
): Modifier = this
    .clip(shape)
    .drawBehind {
        drawRect(Brush.verticalGradient(listOf(tint.copy(alpha = 0.16f * strength), tint.copy(alpha = 0.06f * strength))))
    }
    .border(
        width = 1.dp,
        brush = Brush.linearGradient(listOf(Color.White.copy(alpha = 0.55f), Color.White.copy(alpha = 0.08f), Color.White.copy(alpha = 0.30f))),
        shape = shape,
    )
    .drawWithContent {
        drawContent()
        drawRect(
            Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.18f),
                0.35f to Color.White.copy(alpha = 0.10f),
                0.5f to Color.Transparent,
                1f to Color.Transparent,
            )
        )
    }

/** Background for the Up next / Lyrics / Related tray: blurred cover + smoke on API 31+, plain smoke below. */
@Composable
fun SmokyBackdrop(cover: ImageBitmap?, modifier: Modifier = Modifier) {
    val smoke = Color(0xFF0E0F14)
    Box(modifier) {
        if (cover != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Image(
                bitmap = cover, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize().graphicsLayer { renderEffect = BlurEffect(60f, 60f) },
            )
            Box(Modifier.matchParentSize().background(smoke.copy(alpha = 0.72f)))
        } else {
            Box(Modifier.matchParentSize().background(smoke.copy(alpha = 0.88f)))
        }
    }
}

data class PosterColors(val dominant: Color, val vibrant: Color, val dark: Color, val onColor: Color)

/** Dominant (average), most vivid and a dark shade from a 24x24 sample of the poster. Never throws. */
suspend fun posterColors(bitmap: Bitmap): PosterColors = withContext(Dispatchers.Default) {
    val fallback = Color(0xFF2A2D35)
    runCatching {
        val small = Bitmap.createScaledBitmap(bitmap, 24, 24, true)
        var r = 0L; var g = 0L; var b = 0L; var n = 0
        var best = fallback; var bestScore = -1f
        for (y in 0 until small.height) for (x in 0 until small.width) {
            val p = small.getPixel(x, y)
            if ((p ushr 24) < 128) continue
            val pr = (p shr 16) and 0xFF; val pg = (p shr 8) and 0xFF; val pb = p and 0xFF
            r += pr; g += pg; b += pb; n++
            val mx = maxOf(pr, pg, pb); val mn = minOf(pr, pg, pb)
            val sat = if (mx == 0) 0f else (mx - mn) / mx.toFloat()
            val v = mx / 255f
            val score = sat * (1f - kotlin.math.abs(v - 0.65f))
            if (score > bestScore) { bestScore = score; best = Color(pr, pg, pb) }
        }
        if (small !== bitmap) small.recycle()
        if (n == 0) return@runCatching PosterColors(fallback, fallback, fallback, Color.White)
        val dominant = Color((r / n).toInt(), (g / n).toInt(), (b / n).toInt())
        val vibrant = if (bestScore > 0.15f) best else dominant
        val dark = Color(vibrant.red * 0.35f, vibrant.green * 0.35f, vibrant.blue * 0.35f)
        PosterColors(dominant, vibrant, dark, if (dominant.luminance() > 0.55f) Color.Black else Color.White)
    }.getOrElse { PosterColors(fallback, fallback, fallback, Color.White) }
}

fun isLowRam(context: Context): Boolean {
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return false
    return am.isLowRamDevice || am.memoryClass < 256
}
