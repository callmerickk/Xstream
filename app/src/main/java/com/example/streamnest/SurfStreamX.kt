package com.example.streamnest

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import kotlin.math.sin

/*
 * StreamX's own opening (made 31 Dec 2026, KEPT FOR LATER). Its logo is the popcorn: the corn pops, five pieces turn into the
 * films you saw last, they fall back into the box, and the name comes out. Same dark stage and springs as Xstream's openings.
 *
 * It only runs in a build named StreamX with Surf UI on ([StartupSplash]); Xstream never shows it, and StreamX has Surf UI
 * switched off until the owner says so. The plan for that one update: docs/STREAMX-SURF.md.
 */

private class Corn(val x: Float, val up: Float, val at: Float, val spin: Float, val size: Float)
private val corns = List(16) { i -> Corn(((i * 73) % 31 - 15) * 11f, 190f + (i * 47) % 130, 0.42f + (i % 8) * 0.075f, ((i * 37) % 13 - 6) * 60f, 0.7f + (i % 4) * 0.13f) }
private val spots = listOf(-122f to -196f, 124f to -188f, -66f to -262f, 70f to -258f, 0f to -300f)

@Composable
internal fun SurfStreamXOpening(onDone: () -> Unit) {
    val ctx = LocalContext.current; val pics = remember { OpenPics.get(ctx, FamApp.MAIN.key) }
    val name = 1.86f; val out = name + 0.95f
    val clock = openClock(out + 0.42f, name, {}, onDone)
    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }.graphicsLayer { alpha = 1f - part01(clock.floatValue, out, 0.4f) }) {
        OpenStage()
        Box(Modifier.fillMaxSize(), Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) { val t = clock.floatValue; corns.forEachIndexed { i, c -> if (i >= 5) corn(c, t) } }
            spots.forEachIndexed { i, (x, y) ->
                val from = 0.42f + i * 0.09f
                OpenCard(pics.getOrNull(i), 104.dp, 152.dp, 16.dp, Modifier.graphicsLayer {
                    val t = clock.floatValue; val v = springAt(t - from, 0.56f, 0.66f); val back = part01(t, 1.34f + i * 0.03f, 0.3f).let { it * it }
                    translationX = lerp(x * v, 0f, back) * density; translationY = lerp(lerp(-30f, y, v), -20f, back) * density
                    // Pops out as a piece of corn, turns once, and is a film.
                    rotationY = lerp(-180f, 0f, v.coerceIn(0f, 1f)); rotationZ = x * 0.07f * v; cameraDistance = 16f * density
                    val s = lerp(0.12f, 1f, v) * (1f - 0.86f * back); scaleX = s; scaleY = s; alpha = part01(t, from, 0.08f) * (1f - part01(back, 0.8f, 0.2f))
                })
            }
            OpenLogo(clock, 0.05f, name, logo = { m -> Image(painterResource(R.drawable.logo_popcorn), null, m.graphicsLayer {
                // The box shakes while it pops and swallows the films.
                val t = clock.floatValue; val busy = part01(t, 0.4f, 0.1f) * (1f - part01(t, 1.2f, 0.2f)); rotationZ = sin(t * 46f) * 1.8f * busy; val gulp = springAt(t - 1.62f, 0.3f, 0.35f) - part01(t, 1.62f, 0.5f)
                scaleX = 1f + 0.12f * gulp; scaleY = 1f - 0.10f * gulp
            }.size(128.dp)) }) { m -> SurfOwnName(44.sp, m) }
        }
    }
}

private fun DrawScope.corn(c: Corn, t: Float) {
    val s = t - c.at; if (s <= 0f || s > 1.15f) return
    val d = density; val k = s / 0.52f   // up and down again, like a thing that is thrown
    val y = -34f - c.up * (2f * k - k * k); val x = c.x * (1f - (1f - (s / 1.1f).coerceAtMost(1f)).let { it * it }); val a = part01(s, 0f, 0.06f) * (1f - part01(s, 0.85f, 0.3f))
    withTransform({ translate(center.x + x * d, center.y + y * d); rotate(c.spin * s, Offset.Zero); scale(c.size * d, c.size * d, Offset.Zero) }) {
        drawCircle(Color(0xFFE2B65A), 6.5f, Offset(0f, 3f), a)
        for (o in listOf(Offset(-6.5f, -1f), Offset(6f, -2f), Offset(0f, -7.5f), Offset(1f, 5f))) drawCircle(Color(0xFFFFF4DC), 7f, o, a)
        for (o in listOf(Offset(-4f, -3.5f), Offset(4f, -5f))) drawCircle(Color.White, 3f, o, a)
    }
}
