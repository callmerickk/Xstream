package com.example.streamnest

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import kotlin.math.PI
import kotlin.math.sin

/*
 * 0.9.41: Xconnect's drawings: logo A (the owner's pick, X in a speech bubble), the moving stickers and the small loops.
 * Everything is drawn from shapes (no pictures in the app), and only the drawing step runs again on each frame.
 */

private val paths = HashMap<String, Path>()
private fun path(d: String): Path = synchronized(paths) { paths.getOrPut(d) { PathParser().parsePathString(d).toPath() } }

// ───────────── Logo A ─────────────

private const val BUBBLE = "M-250,-190H250A90,90 0 0 1 340,-100V120A90,90 0 0 1 250,210H-40L-170,300L-150,210H-250A90,90 0 0 1 -340,120V-100A90,90 0 0 1 -250,-190Z"
private const val WORD = "M26 8C22 -1 0 -1 0 16C0 33 22 33 26 24M38 16a14 14 0 1 0 28 0a14 14 0 1 0 -28 0M76 30V2L98 30V2M108 30V2L130 30V2M160 2H140V30H160M140 16H156M190 8C186 -1 164 -1 164 16C164 33 186 33 190 24M198 2H222M210 2V30"
private val bubbleLength by lazy { PathMeasure().apply { setPath(path(BUBBLE), true) }.length }
private val Ribbon = Brush.verticalGradient(0f to Color(0xFFFF7A7F), 0.3f to Color(0xFFF01622), 0.8f to Color(0xFFB8060F), 1f to Color(0xFF6E0007), startY = -59f, endY = 59f)
private val Silver = Brush.verticalGradient(listOf(Color(0xFFE4E4EA), Color(0xFF5D5D66)), startY = -190f, endY = 300f)
private val Pill = Brush.verticalGradient(listOf(Color(0xFFFF2A34), Color(0xFFB8050E)), startY = 806f, endY = 898f)

private fun DrawScope.ribbon(deg: Float, p: Float, from: Float) {
    if (p <= 0f) return
    val a = p.coerceIn(0f, 1f)
    rotate(deg, Offset.Zero) {
        translate(left = from * (1f - p)) {
            drawRoundRect(Color.Black, Offset(-205f, -43f), Size(430f, 118f), CornerRadius(59f), alpha = 0.35f * a)
            drawRoundRect(Ribbon, Offset(-215f, -59f), Size(430f, 118f), CornerRadius(59f), alpha = a)
            drawRoundRect(Color.White, Offset(-175f, -45f), Size(350f, 23.6f), CornerRadius(11.8f), alpha = 0.45f * a)
        }
    }
}

/**
 * Logo A over the whole canvas. [tile]: its dark rounded square. The four numbers are how far each part has arrived
 * (0..1, a spring may pass 1): the bubble's line, the two ribbons of the X, the CONNECT pill (the opening uses them).
 */
internal fun DrawScope.xconnectLogo(tile: Boolean = true, bubble: Float = 1f, left: Float = 1f, right: Float = 1f, pill: Float = 1f) {
    val s = size.minDimension / 1024f
    scale(s, s, Offset.Zero) {
        if (tile) {
            val c = CornerRadius(230f); val all = Size(1024f, 1024f)
            drawRoundRect(Brush.verticalGradient(0f to Color(0xFF34323D), 0.55f to Color(0xFF1B1A21), 1f to Color(0xFF0F0F12), startY = 0f, endY = 1024f), Offset.Zero, all, c)
            drawRoundRect(Brush.radialGradient(listOf(Color(0x8C6A5A8A), Color(0x006A5A8A)), Offset(512f, 389f), 563f), Offset.Zero, all, c)
            drawRoundRect(Brush.radialGradient(listOf(Color(0x8CFF1A2A), Color(0x00FF1A2A)), Offset(512f, 481f), 338f), Offset.Zero, all, c)
        }
        translate(512f, 470f) {
            if (bubble > 0f) scale(0.82f, 0.82f, Offset.Zero) {
                val b = bubble.coerceIn(0f, 1f)
                drawPath(path(BUBBLE), Silver, style = Stroke(40f, join = StrokeJoin.Round, cap = StrokeCap.Round,
                    pathEffect = if (b < 1f) PathEffect.dashPathEffect(floatArrayOf(bubbleLength * b, bubbleLength * 2)) else null))
            }
            if (bubble > 0.98f) drawPath(path("M-232,-140A60,60 0 0 1 -180,-168H100"), Color(0x59FFFFFF), style = Stroke(10f, cap = StrokeCap.Round))
            scale(0.58f, 0.58f, Offset.Zero) { ribbon(-45f, left, -900f); ribbon(45f, right, 900f) }
        }
        if (pill > 0f) scale(pill, pill, Offset(512f, 852f)) {
            drawRoundRect(Pill, Offset(356f, 806f), Size(312f, 92f), CornerRadius(46f))
            drawRoundRect(Color(0xFF5A0006), Offset(356f, 806f), Size(312f, 92f), CornerRadius(46f), style = Stroke(5f))
            drawCircle(Color.White, 13f, Offset(394f, 852f))
            translate(424f, 836f) { drawPath(path(WORD), Color.White, style = Stroke(8f, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
        }
    }
}

@Composable
fun XconnectLogo(size: Dp, modifier: Modifier = Modifier) { if (XcSurf.look) FamLogo(FamApp.XCONNECT, size, modifier) else Canvas(modifier.size(size)) { xconnectLogo() } }

// ───────────── Stickers and loops ─────────────

private fun DrawScope.f(d: String, c: Color, a: Float = 1f) = drawPath(path(d), c, alpha = a.coerceIn(0f, 1f))
private fun DrawScope.l(d: String, c: Color, w: Float, a: Float = 1f) =
    drawPath(path(d), c, alpha = a.coerceIn(0f, 1f), style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round))
private fun DrawScope.dot(x: Float, y: Float, r: Float, c: Color) = drawCircle(c, r, Offset(x, y))
private fun DrawScope.eye(x: Float, y: Float) { dot(x, y, 4f, Ink); dot(x + 1.5f, y - 1.5f, 1.3f, Color.White) }
private val Ink = Color(0xFF1B0B0E)
private val Ruby = Color(0xFFE8323F)
private fun wave(t: Float, period: Float) = sin(t / period * 2 * PI).toFloat()

/** Things that float up and fade, again and again ([t] in seconds). */
private inline fun DrawScope.rise(t: Float, period: Float, draw: DrawScope.(Float) -> Unit) {
    val p = (t % period) / period
    val a = if (p < 0.5f) p * 2f else (1f - p) * 2f
    translate(top = 6f - 18f * p) { draw(a) }
}

/** A sticker or loop: [id] goes in the message, [emoji] is what an older app and the chat list show. */
internal class XcPic(val id: String, val emoji: String, val name: String, val w: Float, val h: Float, val draw: DrawScope.(Float) -> Unit)

internal val xcStickers: List<XcPic> = listOf(
    XcPic("laugh", "😂", "Laughing", 120f, 120f) { t ->
        rotate(9f * wave(t, 1.6f), Offset(60f, 100f)) {
            f("M26 24h68a18 18 0 0 1 18 18v28a18 18 0 0 1-18 18H56L34 106l4-18H26A18 18 0 0 1 8 70V42a18 18 0 0 1 18-18z", Ruby)
            l("M36 50q6-8 12 0M72 50q6-8 12 0", Color(0xFF2B070C), 4f)
            f("M42 62h36q-4 18-18 18T42 62z", Color(0xFF2B070C)); f("M50 74q10-6 20 0-4 6-10 6t-10-6z", Color(0xFFFF9AA1))
            f("M28 56q-8 10 0 14 8-4 0-14zM92 56q-8 10 0 14 8-4 0-14z", Color(0xFF8FDCFF))
        }
    },
    XcPic("popcorn", "🍿", "Popcorn", 120f, 120f) { t ->
        val s = 1f + 0.05f * wave(t, 1f)
        scale(s, s, Offset(60f, 108f)) {
            dot(38f, 40f, 13f, Color(0xFFFFF0C4)); dot(60f, 30f, 15f, Color(0xFFFFE39A)); dot(82f, 40f, 13f, Color(0xFFFFF0C4))
            f("M26 46h68l-8 62H34z", Color.White)
            f("M26 46h14l3 62h-9zM53 46h14l-1 62H54zM80 46h14l-8 62h-9z", Ruby)
            eye(50f, 74f); eye(70f, 74f); l("M54 83q6 6 12 0", Ink, 3f)
        }
    },
    XcPic("heart", "❤️", "Heart", 120f, 120f) { t ->
        val s = 1f + 0.08f * wave(t, 1f)
        scale(s, s, Offset(60f, 62f)) {
            f("M60 104Q10 70 14 42q4-22 24-20 14 2 22 16 8-14 22-16 20-2 24 20 4 28-46 62z", Color(0xFFFF4A5E))
            l("M30 34q-8 6-6 18", Color.White, 6f, 0.6f)
        }
    },
    XcPic("night", "🌙", "Good night", 120f, 120f) { t ->
        f("M74 18a44 44 0 1 0 26 66A38 38 0 0 1 74 18z", Color(0xFFFFD97A)); l("M40 66q6 6 12 0M66 78q5 4 10-1", Color(0xFF7A5200), 4f)
        rise(t, 1.8f) { a -> l("M86 34h14L86 50h14", Color(0xFFB9C7FF), 5f, a) }
    },
    XcPic("tea", "☕", "Tea", 120f, 120f) { t ->
        f("M22 52h66v26a24 24 0 0 1-24 24H46a24 24 0 0 1-24-24z", Color(0xFFF4F1EA)); l("M88 60h8a11 11 0 0 1 0 22h-9", Color(0xFFF4F1EA), 7f)
        f("M28 52h54v7H28z", Color(0xFFA4542A)); eye(46f, 76f); eye(64f, 76f); l("M50 86q5 4 10 0", Ink, 3f)
        rise(t, 1.8f) { a -> l("M42 42q-6-9 0-17M58 42q-6-9 0-17M74 42q-6-9 0-17", Color.White, 5f, a * 0.7f) }
    },
    XcPic("party", "🎉", "Party", 120f, 120f) { t ->
        rotate(7f * wave(t, 1.6f), Offset(22f, 102f)) { f("M22 102 48 40l36 34z", Ruby); l("M33 76l22 20M41 58l30 28", Color(0xFFFFD166), 7f) }
        rise(t, 1.8f) { a ->
            drawCircle(Color(0xFF8FDCFF), 5f, Offset(70f, 28f), alpha = a.coerceIn(0f, 1f)); drawCircle(Color(0xFFB98CFF), 5f, Offset(100f, 78f), alpha = a.coerceIn(0f, 1f))
            l("M88 40l10-6M84 60l14 2", Color(0xFFFFD166), 5f, a); f("M54 18l3 9 9 1-7 6", Color(0xFFFF8D95), a)
        }
    },
)

internal val xcLoops: List<XcPic> = listOf(
    XcPic("clap", "🎬", "Movie time", 200f, 138f) { t ->
        f("M0 0h200v138H0z", Color(0xFF2B3350)); f("M50 58h100v56H50z", Color(0xFF11131A)); f("M50 58h100v14H50z", Color.White)
        f("M58 58l10 14h12L70 58zM88 58l10 14h12l-10-14zM118 58l10 14h12l-10-14z", Color(0xFF11131A))
        val p = (t % 1.4f) / 1.4f
        val deg = if (p < 0.6f) -26f else if (p < 0.72f) -26f * (1f - (p - 0.6f) / 0.12f) else 0f
        rotate(deg, Offset(50f, 54f)) { f("M50 40h100v14H50z", Color.White); f("M58 54l10-14h12L70 54zM88 54l10-14h12l-10 14zM118 54l10-14h12l-10 14z", Color(0xFF11131A)) }
    },
    XcPic("rain", "🌧️", "Rain", 200f, 138f) { t ->
        f("M0 0h200v138H0z", Color(0xFF1D3148)); f("M20 14h160v110H20z", Color(0xFF35577A))
        clipRect(20f, 14f, 180f, 124f) {
            translate(top = -40f + 40f * ((t % 0.6f) / 0.6f)) {
                l("M40 0l-6 20M80 30l-6 20M120 6l-6 20M160 40l-6 20M60 70l-6 20M100 90l-6 20M150 100l-6 20M34 110l-6 20M40 40l-6 20M120 46l-6 20M80 110l-6 20M60 130l-6 20M160 130l-6 20", Color(0xFFCFE6FF), 3f, 0.75f)
            }
        }
        f("M96 14h8v110h-8zM20 62h160v8H20z", Color(0xFFF0E4D2)); f("M0 124h200v14H0z", Color(0xFFD9BF9C))
    },
    XcPic("rocket", "🚀", "Rocket", 200f, 138f) { t ->
        f("M0 0h200v138H0z", Color(0xFF3A1450)); dot(30f, 30f, 2f, Color.White); dot(160f, 24f, 3f, Color.White); dot(140f, 100f, 2f, Color.White); dot(48f, 96f, 2f, Color.White)
        translate(top = 5f * wave(t, 1.2f)) {
            rotate(5f * wave(t, 1.9f), Offset(100f, 90f)) {
                val s = 1f + 0.2f * wave(t, 0.22f)
                scale(1f, s, Offset(100f, 86f)) { f("M88 86h24l-12 36z", Color(0xFFFFB347)) }
                f("M100 18q24 24 18 66H82q-6-42 18-66z", Color(0xFFF4F1EA)); dot(100f, 54f, 9f, Color(0xFF5AA7D6)); f("M82 66 66 94h18zM118 66l16 28h-18z", Ruby)
            }
        }
    },
    XcPic("sunset", "🌅", "Sunset", 200f, 138f) { t ->
        f("M0 0h200v138H0z", Color(0xFFFFB36B)); dot(100f, 70f + 3f * wave(t, 6f), 30f, Color(0xFFFFF0CF))
        clipRect(0f, 0f, 200f, 138f) {
            translate(left = -60f + 60f * ((t % 3f) / 3f)) { f("M-60 88q30-20 60 0t60 0 60 0 60 0 60 0 60 0v60H-60z", Color(0xFFC23B4E)) }
            translate(left = -60f * ((t % 2.2f) / 2.2f)) { f("M-60 108q30-16 60 0t60 0 60 0 60 0 60 0 60 0v40H-60z", Color(0xFF7D1D34)) }
        }
    },
)

internal fun xcPic(id: String): XcPic? = xcStickers.firstOrNull { it.id == id } ?: xcLoops.firstOrNull { it.id == id }

/** Draws a sticker or loop, moving. Only the drawing runs on each frame. */
@Composable
internal fun XcPicView(pic: XcPic, modifier: Modifier) {
    var now by remember { mutableLongStateOf(0L) }
    LaunchedEffect(pic.id) { val t0 = withFrameMillis { it }; while (true) withFrameMillis { now = it - t0 } }
    Canvas(modifier) {
        val s = minOf(size.width / pic.w, size.height / pic.h)
        val t = (now % 3_600_000L) / 1000f
        translate((size.width - pic.w * s) / 2f, (size.height - pic.h * s) / 2f) { scale(s, s, Offset.Zero) { pic.draw(this, t) } }
    }
}
