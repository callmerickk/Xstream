package com.example.streamnest

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import kotlin.math.abs
import kotlin.math.sin

/** The film of 0.9.79. */
internal val film141 = listOf(
    GuideScene("Aiden and June answer again", "Tap, say it, tap when you are done. The answer comes much sooner now.", 6.4f) { t ->
        val j = go(t, 3.4f, 0.5f, 0f); room(lerp(Color(0xFF8A6BB4), Color(0xFFA03A86), j)); val bob = sin(t * 2f) * 4f
        fun face(i: androidx.compose.ui.graphics.ImageBitmap?, x: Float, al: Float, c0: Color) { if (i == null || al < 0.02f) return; val c = Offset(x, 250f + bob); val h = 130f
            d.drawCircle(Brush.linearGradient(listOf(c0, lerp(c0, Color(0xFFCF9A72), 0.7f)), Offset(c.x, c.y - h), Offset(c.x, c.y + h)), h, c, al); d.clipPathOf(Path().apply { addOval(Rect(c, h)) }) { d.drawImageIn(i, Rect(c, h), al) } }
        face(logos.getOrNull(4), 195f - 340f * j, 1f - j, Color(0xFF7A67B4)); face(logos.getOrNull(5), 195f + 340f * (1f - j), j, Color(0xFF8A2A72))
        text(if (j > 0.5f) "June" else "Aiden", 195f, 420f, 32f, mid = true)
        val q = if (j < 0.5f) 0.7f else 4f; val ask = go(t, q, 0.35f); val ans = go(t, q + 0.9f, 0.4f)
        if (ask > 0.05f) { box(Rect(150f, 480f + 20f * (1f - ask), 366f, 526f + 20f * (1f - ask)), Color(0x2EFFFFFF), 23f); text(if (j < 0.5f) "Something short tonight?" else "Play the next episode", 172f, 493f + 20f * (1f - ask), 15.5f) }
        if (ans > 0.05f) text(if (j < 0.5f) "This one is 88 minutes, and it is calm." else "On it. Episode four starts now.", 195f, 566f + 16f * (1f - ans), 18f, wide = 320f, mid = true)
        val c = Offset(195f, 690f); d.drawCircle(Color.White, 34f + 5f * abs(sin(t * 5f)) * (ask - ans).coerceIn(0f, 1f), c); finger(c, go(t, q - 0.2f, 0.12f, 0f) - go(t, q + 0.1f, 0.2f, 0f), go(t, 0.2f, 0.2f, 0f)); ring(c, (t - q) / 0.6f)
    },
    GuideScene("The screen stays on", "While a film, a trailer or a music video plays, your phone doesn\u2019t go dark.", 4.6f) { t ->
        room(colour(2)); film(Rect(16f, 190f, 374f, 402f), 2, 30f); play(Offset(195f, 296f), 30f * (1f - go(t, 0.7f, 0.3f, 0f)).coerceIn(0f, 1f) + 0.01f)
        val v = move(t, 0.9f, 3.4f); box(Rect(40f, 372f, 350f, 377f), Color(0x55FFFFFF), 3f); box(Rect(40f, 372f, 40f + 310f * (0.04f + 0.9f * v), 377f), Color.White, 3f)
        val m = (v * 118).toInt(); text("${m / 60} h ${(m % 60).toString().padStart(2, '0')} min", 195f, 440f, 22f, mid = true); text("and the screen is still on", 195f, 476f, 16f, Color(0xC2FFFFFF), false, mid = true)
        finger(Offset(195f, 296f), go(t, 0.5f, 0.12f, 0f) - go(t, 0.8f, 0.2f, 0f), go(t, 0.1f, 0.2f, 0f) - go(t, 1f, 0.2f, 0f)); ring(Offset(195f, 296f), (t - 0.55f) / 0.6f)
    },
)
