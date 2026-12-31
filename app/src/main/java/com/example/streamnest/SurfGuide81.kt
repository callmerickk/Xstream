package com.example.streamnest

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp

/** The film of 0.9.81. */
internal val film143 = listOf(
    GuideScene("Trailers in the big player", "The same player as Xpress. The film's own language first, the others below.", 6f) { t ->
        room(colour(1)); val up = go(t, 0.4f, 0.45f)
        film(Rect(20f, 170f + 60f * (1f - up), 370f, 367f + 60f * (1f - up)), 1, 26f, 0.1f, up); if (t in 0.9f..1.7f) play(Offset(195f, 268f), 30f)
        val part = 0.1f + 0.12f * t; box(Rect(40f, 340f, 350f, 345f), Color(0x55FFFFFF), 3f); box(Rect(40f, 340f, 40f + 310f * part.coerceAtMost(1f), 345f), Color(0xFFE50914), 3f)
        val l = listOf("Hindi", "Tamil", "English"); val two = go(t, 3.1f, 0.25f, 0f)
        l.forEachIndexed { i, n -> val a = go(t, 1.6f + i * 0.12f, 0.4f); if (a > 0.03f) { val on = if (i == 0) 1f - two else if (i == 1) two else 0f; val x = 34f + i * 110f; val y = 396f + 26f * (1f - a)
            box(Rect(x, y, x + 100f, y + 44f), lerp(Color(0x33FFFFFF), Color.White, on), 22f); text(n, x + 50f, y + 12f, 16f, lerp(Color.White, Color(0xFF141012), on), mid = true) } }
        finger(Offset(194f, 430f), go(t, 3f, 0.12f, 0f) - go(t, 3.3f, 0.2f, 0f), go(t, 2.6f, 0.2f, 0f) - go(t, 3.7f, 0.3f, 0f))
    },
    GuideScene("A closer chat", "Small bubbles, your calls in between, and a new screenshot is offered at once.", 6f) { t ->
        room(Color(0xFF3E7C8C)); fun up(at: Float) = go(t, at, 0.4f)
        up(0.3f).let { if (it > 0.03f) { box(Rect(20f, 200f, 214f, 242f), Color(0xF22B2229), 18f); text("Reached home?", 34f, 212f, 16f); text("7:42 pm", 160f, 218f, 11f, Color(0xA6FFFFFF)) } }
        up(0.9f).let { if (it > 0.03f) { box(Rect(258f, 252f, 370f, 294f), Color(0xFF2F6F80), 18f); text("Yes", 272f, 264f, 16f); text("7:43 pm", 316f, 270f, 11f, Color(0xA6FFFFFF)) } }
        up(1.6f).let { if (it > 0.03f) { box(Rect(20f, 306f, 250f, 366f), Color(0xF22B2229), 18f); d.drawCircle(Color(0x2EFFFFFF), 21f, Offset(49f, 336f)); d.rotate(135f, Offset(49f, 336f)) { drawLine(Color(0xFFFF6B74), Offset(41f, 336f), Offset(57f, 336f), 6f, StrokeCap.Round) }
            text("Missed voice call", 80f, 315f, 16f); text("Tap to call back", 80f, 338f, 13f, Color(0xC7FFFFFF)) } }
        val s = up(3f) * (1f - go(t, 4.6f, 0.3f, 0f)); if (s > 0.03f) { val y = 610f + 30f * (1f - s); box(Rect(85f, y, 305f, y + 54f), Color(0xE61D161B), 22f, Color(0x33FFFFFF)); film(Rect(92f, y + 7f, 132f, y + 47f), 3, 13f); text("Send photo?", 146f, y + 17f, 16f) }
        up(4.9f).let { if (it > 0.03f) film(Rect(230f, 380f + 60f * (1f - it), 370f, 580f + 60f * (1f - it)), 3, 18f, 0f, it.coerceAtMost(1f)) }
        box(Rect(20f, 680f, 370f, 734f), Color(0xE61D161B), 27f); text("Message", 44f, 697f, 16f, Color(0x99FFFFFF), bold = false)
        finger(Offset(195f, 638f), go(t, 4.4f, 0.12f, 0f) - go(t, 4.7f, 0.2f, 0f), go(t, 4f, 0.2f, 0f) - go(t, 4.9f, 0.2f, 0f))
    },
    GuideScene("Clear player", "A new music widget without a background. Slide the posters, tap one to play.", 5.6f) { t ->
        room(colour(4)); val s = move(t, 1.2f, 0.5f) + move(t, 2.2f, 0.5f)
        for (k in 4 downTo 0) { val at = k - s; if (at < -1f) continue; val gone = (-at).coerceIn(0f, 1f); val z = 1f - 0.12f * at.coerceAtLeast(0f); val r = 62f * z
            val c = Offset(105f + 16f * at.coerceAtLeast(0f), 330f - 20f * at.coerceAtLeast(0f) + 150f * gone); film(Rect(c.x - r, c.y - r, c.x + r, c.y + r), k + 1, 20f, 0f, (1f - gone) * (1f - 0.2f * at.coerceIn(0f, 4f))) }
        val on = go(t, 3.4f, 0.3f, 0f); text(if (on > 0.5f) "Tu Hi Hai" else "Xstream Music", 200f, 280f, 19f); text(if (on > 0.5f) "Playing" else "Off. Tap a poster", 200f, 306f, 14f, Color(0xD9FFFFFF), bold = false)
        d.drawCircle(Color(0xFFE50914), 20f, Offset(if (on > 0.5f) 345f else 221f, 356f)); if (on > 0.5f) { d.drawCircle(Color.White, 23f, Offset(240f, 356f)); box(Rect(232f, 347f, 237f, 365f), Color(0xFF141012), 2f); box(Rect(243f, 347f, 248f, 365f), Color(0xFF141012), 2f) }
        val y = 300f + 80f * (move(t, 1.2f, 0.4f) - move(t, 1.7f, 0.3f) + move(t, 2.2f, 0.4f) - move(t, 2.7f, 0.3f)); finger(Offset(105f, y), go(t, 3.2f, 0.12f, 0f) - go(t, 3.5f, 0.2f, 0f), go(t, 0.8f, 0.2f, 0f) - go(t, 4f, 0.3f, 0f))
    },
)
