package com.example.streamnest

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate

/** A small tablet lying in the film's phone: its screen (362 x 226) and what [body] draws on it. */
private fun GuidePen.tablet(body: GuidePen.(Rect) -> Unit) {
    val frame = Rect(8f, 232f, 382f, 470f); box(frame, Color(0xFF2A2328), 22f, Color(0x40FFFFFF))
    val s = Rect(frame.left + 6f, frame.top + 6f, frame.right - 6f, frame.bottom - 6f); box(s, Color(0xFF15101A), 17f)
    d.clipRect(s.left, s.top, s.right, s.bottom) { this@tablet.body(s) }
}

/** The tablet's side bar: 5 places, the white selector at [at] (may be between two). */
private fun GuidePen.rail(s: Rect, at: Float, a: Float = 1f) {
    if (a <= 0.03f) return
    val x = s.left + 8f - 40f * (1f - a); val top = s.top + 36f
    box(Rect(x, top, x + 28f, top + 5 * 26f + 6f), Color(0xF21D161B), 14f, Color(0x2EFFFFFF))
    d.drawCircle(Color.White, 11f, Offset(x + 14f, top + 16f + at * 26f))
    for (i in 0..4) d.drawCircle(if (kotlin.math.abs(at - i) < 0.3f) SurfInk else Color(0xCCFFFFFF), 3.2f, Offset(x + 14f, top + 16f + i * 26f))
}

/** The film of 0.9.87 (the tablet look). Shown on tablets only. */
internal val film149 = listOf(
    GuideScene("Xstream, made for your tablet", "A side bar on the left. Slide along it and the page under your finger opens.", 5.6f) { t ->
        room(Color(0xFF8566C9)); text("Made for your tablet", 195f, 150f, 24f, mid = true)
        val at = when { t < 1.6f -> 0f; t < 3.2f -> move(t, 1.6f, 1.2f) * 2f; else -> 2f + move(t, 3.2f, 0.8f) }
        tablet { s ->
            rail(s, at)
            val x0 = s.left + 48f
            when { at < 0.5f -> { text("Home", x0, s.top + 18f, 15f); for (i in 0..3) film(Rect(x0 + i * 74f, s.top + 60f, x0 + i * 74f + 66f, s.top + 160f), i, 10f) }
                at < 1.5f -> { text("Search", x0, s.top + 18f, 15f); box(Rect(x0, s.top + 50f, s.right - 14f, s.top + 80f), Color(0x2EFFFFFF), 15f) }
                else -> { text("Music", x0, s.top + 18f, 15f); for (i in 0..4) film(Rect(x0 + i * 60f, s.top + 60f, x0 + i * 60f + 52f, s.top + 112f), i + 5, 10f) } }
        }
        val fy = 232f + 6f + 36f + 16f + at * 26f
        finger(Offset(36f, fy), go(t, 1.4f, 0.12f, 0f) - go(t, 4.2f, 0.2f, 0f), go(t, 1f, 0.2f, 0f) - go(t, 4.6f, 0.3f, 0f))
        text("Scroll down and it glides out of the way.", 195f, 540f, 15f, Color(0xC7FFFFFF), bold = false, mid = true)
    },
    GuideScene("Home gets a stage", "The film's words on the left, the cards fanned out on the right. Swipe them like on your phone.", 5.6f) { t ->
        room(Color(0xFFB0593E)); text("Home gets a stage", 195f, 150f, 24f, mid = true)
        tablet { s ->
            rail(s, 0f)
            val sw = move(t, 2f, 0.9f) - move(t, 3.8f, 0.9f)
            text(if (sw > 0.5f) "The next film" else "Tonight's pick", s.left + 48f, s.top + 60f, 16f)
            box(Rect(s.left + 48f, s.top + 90f, s.left + 150f, s.top + 96f), Color(0x66FFFFFF), 3f); box(Rect(s.left + 48f, s.top + 104f, s.left + 130f, s.top + 110f), Color(0x66FFFFFF), 3f)
            box(Rect(s.left + 48f, s.top + 128f, s.left + 110f, s.top + 152f), Color.White, 12f); text("Play", s.left + 79f, s.top + 133f, 12f, SurfInk, mid = true)
            val cx = s.left + 262f; val cy = s.top + 30f
            for (k in listOf(-3, 3, -2, 2, -1, 1, 0)) { val p = k - sw; val w = 78f * (1f - 0.08f * kotlin.math.abs(p)); val h = 112f * (1f - 0.08f * kotlin.math.abs(p))
                d.rotate(p * 7f, Offset(cx + p * 30f, cy + 150f)) { film(Rect(cx + p * 30f - w / 2, cy + 12f, cx + p * 30f + w / 2, cy + 12f + h), k + 3, 10f, shade = 0.12f * kotlin.math.abs(p)) } }
        }
        finger(Offset(300f + 0f, 330f), go(t, 1.8f, 0.12f, 0f) - go(t, 2.9f, 0.2f, 0f), go(t, 1.4f, 0.2f, 0f) - go(t, 3.2f, 0.3f, 0f))
    },
    GuideScene("Two panes", "A film opens with its picture on the left and the story on the right. Xconnect keeps your chats beside the chat.", 5.6f) { t ->
        room(Color(0xFF3E7C8C)); text("Two panes", 195f, 150f, 24f, mid = true)
        val chat = move(t, 3f, 0.6f)
        tablet { s ->
            val open = go(t, 0.5f, 0.6f)
            if (chat < 0.5f) {
                film(mix(Rect(s.left + 200f, s.top + 60f, s.left + 260f, s.top + 150f), Rect(s.left, s.top, s.left + 150f, s.bottom), open), 2, mix(10f, 0f, open))
                if (open > 0.5f) { text("The Story", s.left + 14f, s.bottom - 52f, 14f); box(Rect(s.left + 14f, s.bottom - 28f, s.left + 80f, s.bottom - 10f), Color.White, 9f)
                    val up = move(t, 1.4f, 1.4f) * 40f
                    for (i in 0..4) box(Rect(s.left + 166f, s.top + 20f + i * 30f - up, s.right - 14f - (i % 2) * 40f, s.top + 30f + i * 30f - up), Color(0x40FFFFFF), 5f) }
            } else {
                box(Rect(s.left, s.top, s.left + 118f, s.bottom), Color(0xFF1D161B), 0f)
                for (i in 0..3) { d.drawCircle(colour(i), 11f, Offset(s.left + 20f, s.top + 30f + i * 40f)); box(Rect(s.left + 38f, s.top + 24f + i * 40f, s.left + 104f, s.top + 32f + i * 40f), Color(0x59FFFFFF), 4f) }
                box(Rect(s.left + 130f, s.top + 40f, s.left + 240f, s.top + 66f), Color(0xF22B2229), 13f); text("Chai at 7?", s.left + 140f, s.top + 46f, 12f)
                box(Rect(s.right - 130f, s.top + 84f, s.right - 14f, s.top + 110f), Color(0xFF2F6F80), 13f); text("Haan, ginger wali", s.right - 122f, s.top + 90f, 12f)
            }
        }
    },
    GuideScene("Music side by side", "The song's cover and buttons on the left, its words always on the right.", 5.2f) { t ->
        room(Color(0xFF4F86A8)); text("Music side by side", 195f, 150f, 24f, mid = true)
        tablet { s ->
            film(Rect(s.left + 48f, s.top + 28f, s.left + 148f, s.top + 128f), 6, 14f)
            text("Evening Song", s.left + 48f, s.top + 140f, 13f)
            d.drawCircle(Color.White, 14f, Offset(s.left + 98f, s.top + 190f)); d.drawCircle(Color(0x99FFFFFF), 7f, Offset(s.left + 60f, s.top + 190f)); d.drawCircle(Color(0x99FFFFFF), 7f, Offset(s.left + 136f, s.top + 190f))
            val lines = listOf("Lights over the water", "the night is young", "walk with me slowly", "all the way home", "la la la, la la")
            val run = t * 0.55f
            lines.forEachIndexed { i, l -> val y = s.top + 60f + (i - run) * 34f; if (y > s.top + 4f && y < s.bottom - 14f) {
                val now = kotlin.math.abs(i - run) < 0.5f; text(l, s.left + 196f, y, if (now) 14f else 12.5f, if (now) Color.White else Color(0x66FFFFFF)) } }
        }
    },
    GuideScene("Turn it any way", "Turn the tablet and you stay where you were. Upright, it looks like your phone, only bigger.", 5f) { t ->
        room(Color(0xFF3F8F86)); text("Turn it any way", 195f, 150f, 24f, mid = true)
        val turn = move(t, 1.4f, 1.1f) - move(t, 3.6f, 1.1f)
        d.rotate(-90f * turn, Offset(195f, 351f)) { tablet { s -> rail(s, 0f, 1f - turn); for (i in 0..3) film(Rect(s.left + 48f + i * 74f, s.top + 40f, s.left + 48f + i * 74f + 66f, s.top + 150f), i + 1, 10f) } }
        text("Tablets only. Your phone stays the same.", 195f, 620f, 15f, Color(0xC7FFFFFF), bold = false, mid = true)
    },
)
