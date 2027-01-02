package com.example.streamnest

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate

/** A chat bubble for the films of Xconnect: [me] = right and blue. */
private fun GuidePen.say(s: String, y: Float, me: Boolean, a: Float = 1f, picked: Boolean = false) {
    if (a <= 0.03f) return
    val w = 24f + s.length * 8.6f; val x = if (me) 370f - w else 20f
    if (picked) box(Rect(0f, y - 6f, 390f, y + 48f), Color(0x2E7BA7FF), 0f)
    box(Rect(x, y, x + w, y + 42f), if (me) Color(0xFF2F6F80) else Color(0xF22B2229), 18f)
    text(s, x + 12f, y + 11f, 15.5f)
    if (picked) { d.drawCircle(Color(0xFF7BA7FF), 11f, Offset(if (me) 24f else 366f, y + 21f))
        d.drawPath(androidx.compose.ui.graphics.Path().apply { val c = Offset(if (me) 24f else 366f, y + 21f); moveTo(c.x - 5f, c.y); lineTo(c.x - 1.5f, c.y + 4f); lineTo(c.x + 5f, c.y - 4f) }, Color.White, style = Stroke(2.4f, cap = StrokeCap.Round)) }
}

/** The film of 0.9.86 (Xconnect). */
internal val film148 = listOf(
    GuideScene("It rings until you answer", "A call keeps ringing until you answer, decline, or it's missed.", 5.2f) { t ->
        room(Color(0xFF3E7C8C)); val c = Offset(195f, 300f)
        for (k in 0..2) ring(c, ((t * 0.7f + k / 3f) % 1f))
        d.drawCircle(Color(0xFFD9753A), 56f, c); text("K", 195f, 300f, 40f, mid = true)
        text("Kabir", 195f, 396f, 26f, mid = true); text("Xconnect voice call", 195f, 432f, 14f, Color(0xB3FFFFFF), bold = false, mid = true)
        val b = go(t, 0.4f, 0.5f)
        d.drawCircle(Color(0xFFE5484D), 34f * b, Offset(110f, 640f)); d.rotate(135f, Offset(110f, 640f)) { drawLine(Color.White, Offset(98f, 640f), Offset(122f, 640f), 6f, StrokeCap.Round) }
        d.drawCircle(Color(0xFF30A46C), 34f * b * (1f + 0.06f * kotlin.math.sin(t * 7f)), Offset(280f, 640f)); d.drawLine(Color.White, Offset(268f, 640f), Offset(292f, 640f), 6f, StrokeCap.Round)
        if (b > 0.5f) { text("Decline", 110f, 690f, 13f, Color(0xC7FFFFFF), bold = false, mid = true); text("Answer", 280f, 690f, 13f, Color(0xC7FFFFFF), bold = false, mid = true) }
        finger(Offset(280f, 640f), go(t, 4f, 0.12f, 0f) - go(t, 4.3f, 0.2f, 0f), go(t, 3.5f, 0.2f, 0f))
    },
    GuideScene("Let calls reach you", "When the app starts, one page shows only what is still off. Allow opens the right Android page.", 6f) { t ->
        room(Color(0xFF8566C9)); text("Let calls and messages", 24f, 110f, 22f); text("reach you", 24f, 140f, 22f)
        listOf("Notifications", "Full screen calls", "Lock screen", "Auto launch").forEachIndexed { i, s -> val a = go(t, 0.3f + i * 0.15f, 0.4f); if (a > 0.03f) { val y = 210f + i * 110f + 20f * (1f - a)
            box(Rect(16f, y, 374f, y + 96f), Color(0x24FFFFFF), 24f); box(Rect(28f, y + 12f, 64f, y + 84f), Color(0x33FFFFFF), 10f); text(s, 80f, y + 18f, 16f)
            val ok = i == 0 && t > 2.6f; if (ok) text("✓ Allowed", 80f, y + 52f, 14f, Color(0xFF6BD49A)) else box(Rect(80f, y + 48f, 170f, y + 82f), Color.White, 17f).also { text("Allow", 125f, y + 65f, 14f, SurfInk, mid = true) } } }
        finger(Offset(125f, 275f), go(t, 1.6f, 0.12f, 0f) - go(t, 1.9f, 0.2f, 0f), go(t, 1.2f, 0.2f, 0f) - go(t, 2.4f, 0.3f, 0f))
    },
    GuideScene("Choose several", "Hold a message or a chat and tap Select. Then copy, forward or delete them together.", 6.4f) { t ->
        room(Color(0xFF4F86A8)); val sel = go(t, 2.2f, 0.3f, 0f); val two = go(t, 3.4f, 0.3f, 0f)
        say("Baarish mein chai?", 200f, false, 1f, sel > 0.5f); say("Haan, ginger wali", 262f, true, 1f, two > 0.5f); say("7 baje?", 324f, false)
        val bar = go(t, 1f, 0.3f) - sel; if (bar > 0.03f) { box(Rect(14f, 120f, 376f, 170f), Color(0xF21D161B), 25f)
            listOf("Reply", "Copy", "Forward", "Select", "More").forEachIndexed { i, s -> text(s, 50f + i * 73f, 145f, 13f, if (i == 3) Color(0xFF7BA7FF) else Color.White, mid = true) } }
        if (sel > 0.03f) { box(Rect(14f, 120f, 376f, 170f), Color(0xF21D161B), 25f); text(if (two > 0.5f) "2" else "1", 44f, 145f, 17f, mid = true)
            listOf("Copy", "Forward", "Star", "Delete").forEachIndexed { i, s -> text(s, 130f + i * 68f, 145f, 13f, mid = true) } }
        val f = when { t < 2f -> Offset(120f, 221f); t < 3f -> Offset(268f, 145f); else -> Offset(300f, 283f) }
        finger(f, go(t, 0.5f, 0.12f, 0f) - go(t, 1.3f, 0.2f, 0f) + go(t, 2f, 0.1f, 0f) - go(t, 2.3f, 0.2f, 0f) + go(t, 3.2f, 0.1f, 0f) - go(t, 3.5f, 0.2f, 0f), 1f - go(t, 4.6f, 0.3f, 0f))
        val fw = go(t, 4.8f, 0.4f); if (fw > 0.03f) { box(Rect(40f, 460f + 30f * (1f - fw), 350f, 520f + 30f * (1f - fw)), Color.White, 30f); text("Forward 2 messages to…", 195f, 490f + 30f * (1f - fw), 16f, SurfInk, mid = true) }
    },
    GuideScene("Pins and two reactions", "Pin a message at the top of the chat, and add more than one reaction.", 5f) { t ->
        room(Color(0xFF8566C9)); val p = go(t, 0.5f, 0.4f)
        if (p > 0.03f) { box(Rect(14f, 110f - 40f * (1f - p), 376f, 160f - 40f * (1f - p)), Color(0xF21D161B), 22f); text("📌  Saturday 7 pm at the café", 34f, 124f - 40f * (1f - p), 15f) }
        say("Saturday 7 pm at the café", 220f, false); say("Perfect", 300f, true)
        val r = go(t, 1.2f, 0.4f); if (r > 0.03f) { box(Rect(28f, 258f, 28f + 84f * r, 292f), Color(0xFF3A3038), 17f, Color(0x33FFFFFF)); if (r > 0.6f) text("❤️ 👍", 42f, 264f, 17f) }
        val r2 = go(t, 2.4f, 0.4f); if (r2 > 0.03f) { box(Rect(300f, 338f, 300f + 56f * r2, 370f), Color(0xFF3A3038), 16f, Color(0x33FFFFFF)); if (r2 > 0.6f) text("😂", 316f, 343f, 16f) }
    },
    GuideScene("Files for 24 hours", "Big files go through Xconnect's own server and stay 24 hours. The card shows the time left.", 5.2f) { t ->
        room(Color(0xFF3F8F86)); val a = go(t, 0.4f, 0.4f)
        if (a > 0.03f) { val y = 240f + 30f * (1f - a); box(Rect(20f, y, 290f, y + 76f), Color(0xF22B2229), 20f)
            box(Rect(32f, y + 14f, 80f, y + 62f), Color(0x2EFFFFFF), 12f); text("MP4", 56f, y + 38f, 12f, mid = true)
            text("holiday.mp4", 94f, y + 14f, 16f); text("20 MB · 23 h left", 94f, y + 40f, 13f, Color(0xC7FFFFFF), bold = false) }
        val b = go(t, 1.6f, 0.4f); if (b > 0.03f) { val y = 350f + 30f * (1f - b); box(Rect(100f, y, 370f, y + 76f), Color(0xFF2F6F80), 20f)
            text("Sending, 42%", 116f, y + 14f, 16f); text("keep Xconnect open", 116f, y + 40f, 13f, Color(0xC7FFFFFF), bold = false)
            box(Rect(116f, y + 64f, 116f + 238f * (0.42f + 0.3f * move(t, 2f, 2.5f)), y + 68f), Color.White, 2f) }
    },
)
