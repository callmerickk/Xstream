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
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import kotlin.math.sin

/** The film of 0.9.80. */
internal val film142 = listOf(
    GuideScene("Aiden and June at the window", "They wave from Home. Tap to talk, or push them around: the frame holds.", 6f) { t ->
        room(Color(0xFF8A6BB4)); val c = Offset(195f, 330f); val r = 104f; val k = r / 57f
        fun pic(i: androidx.compose.ui.graphics.ImageBitmap?, at: Offset, w: Float, px: Float, py: Float) { if (i == null) return; val h = w * i.height / i.width; d.drawImageIn(i, Rect(at.x - px * w, at.y - py * h, at.x + (1f - px) * w, at.y + (1f - py) * h), 1f) }
        val out = go(t, 1.2f, 0.4f) * (1f - go(t, 4.9f, 0.4f, 0f)); val s = 0.88f + 0.3f * out; val y = 3f - 35f * out + sin(t * 2f)
        d.drawCircle(Brush.linearGradient(listOf(Color(0xFF7A67B4), Color(0xFFCF9A72)), Offset(c.x - r, c.y - r), Offset(c.x + r, c.y + r)), r, c)
        d.clipPathOf(Path().apply { addOval(Rect(c, r)) }) { pic(logos.getOrNull(7), Offset(c.x, c.y + (y + 61f * s) * k), 175f * k * 0.93f, 0.5f, 119f / 210.5f); if (out < 0.5f) pic(logos.getOrNull(6), Offset(c.x, c.y + y * k), 175f * k * s, 0.5f, 58f / 210.5f) }
        d.drawCircle(Color.White, r, c, 0.86f, androidx.compose.ui.graphics.drawscope.Stroke(4.4f))
        val arm = go(t, 1.9f, 0.35f) * (1f - go(t, 4.4f, 0.3f, 0f))
        if (arm > 0.02f) d.rotate(-33f + 15f * sin(t * 9.4f), Offset(c.x - 20f * k, c.y + 34f * k)) { val p = Offset(c.x - 20f * k, c.y + 34f * k); clipRect(p.x - 170f, p.y - 420f, p.x + 170f, p.y + 1f) { pic(logos.getOrNull(8), Offset(p.x, p.y + 95f * k * (1f - arm)), 42f * k, 0.5f, 1f) } }
        if (out >= 0.5f) pic(logos.getOrNull(6), Offset(c.x + 6f * k, c.y + y * k), 175f * k * s, 0.5f, 58f / 210.5f)
    },
    GuideScene("Less to read", "Their words rise with the voice. Ask for a message to a friend, and send it when you like.", 6f) { t ->
        room(Color(0xFF8A6BB4)); val c = Offset(195f, 210f); d.clipPathOf(Path().apply { addOval(Rect(c, 92f)) }) { logos.getOrNull(4)?.let { d.drawImageIn(it, Rect(c, 92f), 1f) } }; d.drawCircle(Color.White, 92f, c, 0.86f, androidx.compose.ui.graphics.drawscope.Stroke(4f))
        val say = if (t < 2.9f) "Tell Meera I am late" else "Wrote it. Have a look."; val t0 = if (t < 2.9f) 0.6f else 3.1f; val n = ((t - t0) * 17f).toInt().coerceIn(0, say.length)
        if (n > 0) text(say.take(n), 195f, 350f, 24f, mid = true)
        val b = go(t, 3.9f, 0.4f); if (b > 0.03f) { box(Rect(34f, 440f + 40f * (1f - b), 356f, 530f + 40f * (1f - b)), Color(0x33FFFFFF), 28f); text("Running late, start without me", 56f, 458f + 40f * (1f - b), 16f); text("To Meera, today, 9:00 PM", 56f, 488f + 40f * (1f - b), 14f, Color(0xC2FFFFFF), false)
            val sent = go(t, 5.1f, 0.3f); box(Rect(125f, 560f, 265f, 610f), lerp(Color.White, Color(0xFF2FB866), sent), 25f); text(if (sent > 0.4f) "Waiting" else "Schedule", 195f, 574f, 17f, lerp(Color(0xFF141012), Color.White, sent), mid = true)
            finger(Offset(195f, 585f), go(t, 4.9f, 0.12f, 0f) - go(t, 5.2f, 0.2f, 0f), go(t, 4.5f, 0.2f, 0f)) }
    },
    GuideScene("Back without the wait", "When you leave a video, the page is there at once and moves smoothly.", 4.4f) { t ->
        val b = go(t, 1.3f, 0.45f, 0.1f); room(colour(2)); film(Rect(mix(0f, 60f, b), mix(250f, 180f, b), mix(390f, 330f, b), mix(470f, 560f, b)), 2, mix(0f, 40f, b))
        play(Offset(195f, 620f), 34f * b + 0.01f); if (b > 0.3f) text("Continue", 195f, 676f, 18f, mid = true)
        finger(Offset(20f + 90f * move(t, 0.7f, 0.5f), 420f), go(t, 0.6f, 0.12f, 0f) - go(t, 1.2f, 0.2f, 0f), go(t, 0.3f, 0.2f, 0f) - go(t, 1.4f, 0.2f, 0f))
    },
)
