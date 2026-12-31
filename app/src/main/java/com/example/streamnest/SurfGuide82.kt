package com.example.streamnest

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import kotlin.math.cos
import kotlin.math.sin

/** His round window with his face (guide films). */
private fun GuidePen.window(c: Offset, r: Float) {
    d.drawCircle(Brush.linearGradient(listOf(Color(0xFF7A67B4), Color(0xFFCF9A72)), Offset(c.x - r, c.y - r), Offset(c.x + r, c.y + r)), r, c)
    d.clipPathOf(Path().apply { addOval(Rect(c, r)) }) { logos.getOrNull(4)?.let { d.drawImageIn(it, Rect(c, r), 1f) } }
    d.drawCircle(Color.White, r, c, 0.86f, Stroke(3f))
}

/** The film of 0.9.82. */
internal val film144 = listOf(
    GuideScene("Can't choose?", "Keep scrolling on Home for a while: Aiden or June comes out and helps you pick.", 6.4f) { t ->
        room(colour(2)); val up = 150f * (move(t, 0.4f, 0.4f) + move(t, 1.1f, 0.4f)); val out = go(t, 2.2f, 0.6f, 0.1f)
        for (row in 0..5) for (q in 0..2) { val y = 150f + row * 190f - up; film(Rect(20f + q * 122f, y, 130f + q * 122f, y + 160f), row * 3 + q, 20f, 0.05f) }
        d.drawRect(Color(0xFF0A0716), alpha = (out * 0.97f).coerceIn(0f, 1f))
        val c = Offset(mix(330f, 195f, out), mix(690f, 250f, out)); val r = mix(40f, 104f, out)
        if (out > 0.05f) d.drawCircle(Brush.radialGradient(listOf(Color(0xA67B5CFF), Color.Transparent), c, 230f), 230f, c, out.coerceIn(0f, 1f))
        if (out > 0.5f) for (k in 0..6) { val a = t * 0.5f + k * 0.8976f; val z = sin(a); if (z < 0f) film(Rect(Offset(195f + cos(a) * 160f, 330f + z * 18f), 22f), k, 9f, 0.35f) }
        window(c, r)
        if (out > 0.5f) for (k in 0..6) { val a = t * 0.5f + k * 0.8976f; val z = sin(a); if (z >= 0f) film(Rect(Offset(195f + cos(a) * 160f, 330f + z * 18f), 30f), k, 11f) }
        listOf("Ask me three things", "This or that", "Surprise me").forEachIndexed { i, s -> val a = go(t, 3.1f + i * 0.15f, 0.4f); if (a > 0.03f) { val y = 450f + i * 68f + 26f * (1f - a)
            box(Rect(34f, y, 356f, y + 56f), if (i == 0) Color.White else Color(0x24FFFFFF), 28f, Color(0x33FFFFFF)); text(s, 195f, y + 28f, 17f, if (i == 0) Color(0xFF141012) else Color.White, mid = true) } }
        if (t < 2f) finger(Offset(195f, 560f - 170f * (move(t, 0.4f, 0.4f) - move(t, 0.85f, 0.2f) + move(t, 1.1f, 0.4f))), go(t, 0.3f, 0.12f, 0f), 1f - go(t, 1.6f, 0.3f, 0f))
        else finger(Offset(195f, 480f), go(t, 5f, 0.12f, 0f) - go(t, 5.3f, 0.2f, 0f), go(t, 4.5f, 0.2f, 0f) - go(t, 5.8f, 0.3f, 0f))
    },
    GuideScene("Always there", "While you scroll they sit small and quiet. When the bar is back, they are big again.", 5f) { t ->
        room(colour(0)); val v = go(t, 1f, 0.5f) - go(t, 3f, 0.5f); val up = 180f * v
        for (row in 0..5) for (q in 0..2) { val y = 150f + row * 190f - up; film(Rect(20f + q * 122f, y, 130f + q * 122f, y + 160f), row * 3 + q + 1, 20f, 0.05f) }
        box(Rect(20f, 690f + 120f * v, 370f, 746f + 120f * v), Color(0xF21D161B), 28f, Color(0x33FFFFFF)); box(Rect(26f, 696f + 120f * v, 130f, 740f + 120f * v), Color.White, 22f); text("Home", 78f, 718f + 120f * v, 15f, Color(0xFF141012), mid = true)
        window(Offset(mix(318f, 340f, v), mix(624f, 716f, v)), mix(52f, 29f, v))
    },
    GuideScene("Music: posters without an end", "Swipe either way. Every song has its video, or its moving lyrics.", 5.6f) { t ->
        room(colour(4)); val s = move(t, 0.9f, 0.5f) + move(t, 1.7f, 0.5f) - 3f * move(t, 2.8f, 0.8f)
        for (q in listOf(-4, 4, -3, 3, -2, 2, -1, 1, 0)) { val at = q - (s - Math.round(s)); val z = 1f - 0.1f * kotlin.math.abs(at); val r = 88f * z; val x = 195f + at * 34f; film(Rect(Offset(x, 290f), r), q + Math.round(s) + 20, 20f, (0.13f * kotlin.math.abs(at)).coerceAtMost(0.6f)) }
        text("Naav", 34f, 440f, 24f); text("From “UR Debut”", 34f, 472f, 13f, Color(0xB3FFFFFF), bold = false)
        for (q in 0..5) d.drawCircle(Color(0x33FFFFFF), 23f, Offset(57f + q * 55f, 530f))
        val x = 195f - 90f * (move(t, 0.9f, 0.4f) - move(t, 1.35f, 0.3f) + move(t, 1.7f, 0.4f) - move(t, 2.2f, 0.4f)) + 110f * (move(t, 2.8f, 0.5f) - move(t, 3.5f, 0.4f)); finger(Offset(x, 300f), 0.5f, go(t, 0.6f, 0.2f, 0f) - go(t, 3.7f, 0.3f, 0f))
        val on = go(t, 4.2f, 0.3f, 0f); box(Rect(115f, 90f, 275f, 134f), Color(0x4D000000), 22f); box(Rect(mix(119f, 195f, on), 94f, mix(195f, 271f, on), 130f), Color.White, 18f); text("Song", 157f, 112f, 14f, lerp(Color(0xFF141012), Color.White, on), mid = true); text("Video", 233f, 112f, 14f, lerp(Color.White, Color(0xFF141012), on), mid = true)
    },
)
