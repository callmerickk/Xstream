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

/** The film of 0.9.78. */
internal val film140 = listOf(
    GuideScene("Your films stand in a fan", "Swipe either way. The IMDb rating and the kind of film are on every picture.", 6.2f) { t ->
        val a = move(t, 1.2f, 0.6f); val b = move(t, 3.5f, 0.6f); val at = a - b
        room(lerp(colour(0), colour(1), at)); head("Xstream")
        fun one(n: Int, k: Float) { val q = abs(k).coerceAtMost(1f); val r = Rect(45f, 128f, 345f, 566f); turned(r.center, k * 34f + (if (k < 0f) -330f * (-k).coerceAtMost(1f) * (if (n == 0) at else 0f) else 0f), k * 5f, 1f - 0.08f * q) {
            film(r, n, 34f, 0.18f * q); text(GuidePen.NAMES[n.mod(8)], r.left + 20f, r.bottom - 152f, 31f); box(Rect(r.left + 20f, r.bottom - 102f, r.left + 96f, r.bottom - 78f), Color(0xFFF5C518), 8f); text("IMDb 8.${4 - n.mod(4)}", r.left + 58f, r.bottom - 90f, 13f, SurfInk, mid = true)
            box(Rect(r.left + 104f, r.bottom - 102f, r.left + 172f, r.bottom - 78f), Color(0x33FFFFFF), 12f); text("Drama", r.left + 138f, r.bottom - 90f, 13f, mid = true); pill(Rect(r.left + 20f, r.bottom - 64f, r.right - 78f, r.bottom - 16f), "Play") } }
        one(7, -1f - at * 0.2f); one(2, 1f + (1f - at) * 0.3f); one(1, 1f - at); one(0, -at)
        text("Continue watching", 20f, 600f, 19f); film(Rect(20f, 636f, 250f, 770f), 4, 26f); film(Rect(262f, 636f, 480f, 770f), 6, 26f); bar(0f)
        finger(Offset(280f - 170f * a + 170f * b, 360f), go(t, 1f, 0.15f, 0f) - go(t, 1.9f, 0.2f, 0f) + go(t, 3.3f, 0.15f, 0f), go(t, 0.6f, 0.25f, 0f) - go(t, 4.3f, 0.3f, 0f))
    },
    GuideScene("A new film page", "Tap Trailer and it plays on the page, with your phone\u2019s sound switch. Hold it for all videos.", 7.4f) { t ->
        room(colour(2)); val p = Path().apply { moveTo(0f, 0f); lineTo(390f, 0f); lineTo(390f, 420f); quadraticTo(195f, 520f, 0f, 420f); close() }
        d.clipPathOf(p) { film(Rect(0f, 0f, 390f, 480f), 2, 0f); d.drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color(0xD906070A)), 220f, 480f), Offset(0f, 220f), Size(390f, 260f)) }
        text("Chaand", 195f, 340f, 46f, mid = true); text("2025, Romance, 2 seasons", 195f, 384f, 15f, Color(0xE6FFFFFF), false, true)
        pill(Rect(100f, 432f, 290f, 500f), "Play"); d.drawCircle(Color(0xFF24262D), 29f, Offset(58f, 466f)); text("+", 58f, 466f, 26f, mid = true)
        val b = Rect(303f, 437f, 361f, 495f); val play = go(t, 1.6f, 0.4f) - go(t, 3.4f, 0.3f, 0f); d.drawCircle(lerp(Color(0xFF24262D), Color.White, play.coerceIn(0f, 1f)), 29f, b.center); val ink = lerp(Color.White, SurfInk, play.coerceIn(0f, 1f)); d.drawRoundRect(ink, Offset(321f, 458f), Size(22f, 17f), CornerRadius(4f), style = Stroke(2.4f)); d.drawLine(ink, Offset(328f, 458f), Offset(328f, 475f), 2f); d.drawLine(ink, Offset(336f, 458f), Offset(336f, 475f), 2f)
        val down = 200f * play; if (play > 0.02f) film(Rect(20f, 516f, 370f, 516f + down * 0.98f), 5, 26f)
        val y = 530f + down; listOf("8.0" to Color(0xFFF5C518), "81" to Color(0xFF3FC6D6), "92" to Color(0xFFFF5A4A), "4.1" to Color(0xFF46D483)).forEachIndexed { i, (s, c) -> val o = Offset(62f + i * 89f, y + 100f); d.drawCircle(Color(0x1FFFFFFF), 31f, o, style = Stroke(5f)); d.drawArc(c, -90f, 300f * move(t, 0.3f + i * 0.1f, 0.9f), false, Offset(o.x - 31f, o.y - 31f), Size(62f, 62f), style = Stroke(5f, cap = StrokeCap.Round)); text(s, o.x, o.y, 19f, mid = true) }
        text("Two people see the same moon", 195f, y + 34f, 15f, Color(0xE6FFFFFF), false, true)
        val open = go(t, 4.9f, 0.5f); under(open) { val r = mix(b, Rect(60f, 170f, 361f, 495f), open); box(r, Color(0xFA221A1D), mix(29f, 30f, open.coerceIn(0f, 1f)), Color(0x4DFFFFFF)); val a = ((open - 0.5f) * 2f).coerceIn(0f, 1f); if (a > 0.05f) listOf("Trailer", "Teaser", "Behind the scenes").forEachIndexed { i, s -> film(Rect(r.left + 16f, r.top + 22f + i * 98f, r.left + 136f, r.top + 102f + i * 98f), i + 3, 18f, a = a); text(s, r.left + 150f, r.top + 50f + i * 98f, 15f, Color.White.copy(alpha = a), wide = 130f) } }
        finger(b.center, go(t, 1.4f, 0.12f, 0f) - go(t, 1.7f, 0.12f, 0f) + go(t, 4.3f, 0.15f, 0f), go(t, 0.9f, 0.25f, 0f) - go(t, 5.6f, 0.3f, 0f)); ring(b.center, (t - 1.5f) / 0.6f); ring(b.center, (t - 4.8f) / 0.6f)
    },
    GuideScene("Meet Aiden and June", "Pick who you like. They talk with you, find films, play songs and plan with your friends.", 7.6f) { t ->
        val j = go(t, 3.2f, 0.5f, 0f); room(lerp(Color(0xFF8A6BB4), Color(0xFFA03A86), j))
        val a = logos.getOrNull(4); val b = logos.getOrNull(5); val bob = sin(t * 2f) * 4f
        fun face(i: androidx.compose.ui.graphics.ImageBitmap?, c: Offset, h: Float, al: Float, c0: Color) { if (i == null || al < 0.02f) return; d.drawCircle(Brush.linearGradient(listOf(c0, lerp(c0, Color(0xFFCF9A72), 0.7f)), Offset(c.x, c.y - h), Offset(c.x, c.y + h)), h, c, al); d.clipPathOf(Path().apply { addOval(Rect(c, h)) }) { d.drawImageIn(i, Rect(c, h), al) } }
        face(a, Offset(195f - 330f * j, 290f + bob), 142f, 1f - j, Color(0xFF7A67B4)); face(b, Offset(195f + 330f * (1f - j), 290f + bob), 142f, j, Color(0xFF8A2A72))
        text(if (j > 0.5f) "June" else "Aiden", 195f, 470f, 34f, mid = true)
        listOf(a to 0f, b to 1f).forEachIndexed { i, (p, w) -> val c = Offset(300f + i * 46f, 68f); face(p, c, 20f, if (abs(j - w) < 0.5f) 1f else 0.5f, Color(0xFF7A67B4)); if (abs(j - w) < 0.5f) d.drawCircle(Color.White, 22f, c, style = Stroke(2.6f)) }
        val say = if (j < 0.5f) "This one is calm, and it ends before you fall asleep." else "Done. Meera has the invite for nine."
        text(say, 195f, 528f, 18f, wide = 320f, mid = true)
        val v = go(t, if (j < 0.5f) 1.2f else 4.6f, 0.5f); if (j < 0.5f) for (q in 0..2) { val r = Rect(38f + q * 108f, 566f + (1f - v) * 40f, 136f + q * 108f, 706f + (1f - v) * 40f); if (v > 0.05f) film(r, q + 1, 22f, a = v.coerceIn(0f, 1f)) }
        else if (v > 0.05f) { val r = Rect(24f, 580f, 366f, 690f); box(r, Color(0x26FFFFFF), 30f, Color(0x2EFFFFFF)); film(Rect(38f, 594f, 100f, 676f), 2, 18f); text("Chaand", 118f, 604f, 19f); text("Tonight, 9:00 pm", 118f, 634f, 14f, Color(0xC2FFFFFF), false) }
        val c = Offset(346f, 68f); finger(c, go(t, 3f, 0.12f, 0f), go(t, 2.5f, 0.25f, 0f) - go(t, 3.6f, 0.25f, 0f)); ring(c, (t - 3.05f) / 0.6f)
    },
    GuideScene("Hold Me, change who you are", "The profiles rise under your finger. Let go on one and it is yours.", 5.6f) { t ->
        room(Color(0xFFA5603A)); text("Me", 20f, 48f, 30f); box(Rect(16f, 110f, 374f, 260f), Color(0x26FFFFFF), 34f, Color(0x33FFFFFF)); d.drawCircle(colour(3), 37f, Offset(74f, 166f)); text("You", 126f, 146f, 24f)
        for (q in 0..3) box(Rect(16f + (q % 2) * 183f, 276f + (q / 2) * 178f, 191f + (q % 2) * 183f, 440f + (q / 2) * 178f), Color(0x1FFFFFFF), 32f)
        bar(5f); val v = go(t, 1.2f, 0.5f) - go(t, 4.1f, 0.4f, 0f); dim(0.72f * v.coerceIn(0f, 1f)); val me = Offset(314f, 722f); val up = move(t, 2f, 1.1f)
        listOf("You", "Meera", "Kabir", "Kids").forEachIndexed { i, n -> val on = abs(up * 1.9f - i + 0.0f) < 0.5f && t > 1.9f; val c = Offset(me.x + 24f - sin(i * 0.42f) * 26f * v - (if (on) 10f else 0f), me.y - (76f + i * 92f) * v); val h = 34f * v.coerceIn(0f, 1.1f) * (if (on) 1.18f else 0.94f); if (v > 0.05f) { d.drawCircle(colour(i + 3), h, c); text(n.take(1), c.x, c.y, 24f * v.coerceIn(0.1f, 1f), mid = true); if (on) d.drawCircle(Color.White, h + 3f, c, style = Stroke(4f)); text(n, c.x - 130f, c.y - 11f, 19f, Color.White.copy(alpha = (if (on) 1f else 0.5f) * v.coerceIn(0f, 1f))) } }
        finger(Offset(me.x, me.y - up * (76f + 1.9f * 92f)), go(t, 0.8f, 0.15f, 0f), go(t, 0.4f, 0.2f, 0f) - go(t, 4.1f, 0.2f, 0f)); ring(me, (t - 1.2f) / 0.6f)
    },
    GuideScene("Every page for itself", "My list, Downloads, Calendar and Watch together each have their own page now.", 6.4f) { t ->
        val n = ((t - 0.5f) / 1.4f).toInt().coerceIn(0, 3); val k = go(t, 0.5f + n * 1.4f, 0.45f); val c = listOf(0, 7, 2, 3)[n]; room(colour(c)); text(listOf("My list", "Downloads", "December", "Watch together")[n], 20f, 52f, 30f)
        val y = (1f - k) * 60f
        when (n) {
            0 -> { film(Rect(18f, 110f + y, 372f, 316f + y), 4, 36f); text("Aiden says tonight", 38f, 240f + y, 14f, Color(0xD9FFFFFF), false); text("Above Spiti", 38f, 262f + y, 26f); for (q in 0..5) film(Rect(18f + (q % 3) * 122f, 340f + (q / 3) * 180f + y, 128f + (q % 3) * 122f, 500f + (q / 3) * 180f + y), q + 1, 22f) }
            1 -> { box(Rect(18f, 110f + y, 372f, 226f + y), Color(0x1FFFFFFF), 32f); text("9.4 GB", 38f, 126f + y, 26f); box(Rect(38f, 176f + y, 352f, 190f + y), Color(0x2EFFFFFF), 7f); box(Rect(38f, 176f + y, 38f + 150f * k, 190f + y), Color.White, 7f); for (q in 0..3) { val r = Rect(18f, 250f + q * 104f + y, 372f, 344f + q * 104f + y); box(r, Color(0x1AFFFFFF), 28f); film(Rect(30f, r.top + 11f, 86f, r.bottom - 11f), q + 2, 16f); text(GuidePen.NAMES[q + 2], 104f, r.top + 22f, 17f); if (q == 0) { box(Rect(104f, r.bottom - 26f, 330f, r.bottom - 20f), Color(0x33FFFFFF), 3f); box(Rect(104f, r.bottom - 26f, 104f + 226f * move(t, 1.9f, 1.4f), r.bottom - 20f), Color.White, 3f) } } }
            2 -> { for (q in 0..30) { val r = Rect(16f + (q % 7) * 52f, 116f + (q / 7) * 70f + y, 62f + (q % 7) * 52f, 178f + (q / 7) * 70f + y); if (q in setOf(3, 11, 17, 22, 29)) film(r, q, 15f) else box(r, Color(0x12FFFFFF), 15f); text("${q + 1}", r.center.x, r.center.y, 15f, mid = true) }; film(Rect(18f, 490f + y, 372f, 670f + y), 2, 36f); text("Your plan", 38f, 592f + y, 14f, Color(0xD9FFFFFF), false); text("Chaand with Meera", 38f, 614f + y, 24f) }
            else -> { box(Rect(18f, 110f + y, 372f, 350f + y), Color(0xFF0B0709), 38f); film(Rect(64f, 128f + y, 326f, 262f + y), 3, 14f); for (q in 0..3) { val r = Rect(58f + q * 70f, 274f + y, 120f + q * 70f, 336f + y); box(r, if (q < 2) Color(0xFF7E1230) else Color(0x26FFFFFF), 22f); if (q < 2) d.drawCircle(colour(q + 5), 22f, r.center) else text("+", r.center.x, r.center.y, 22f, Color(0x99FFFFFF), mid = true) }; pill(Rect(212f, 372f + y, 372f, 420f + y), "Take a seat"); text("Meera\u2019s room", 22f, 384f + y, 19f); text("Your people", 20f, 450f + y, 20f); for (q in 0..3) d.drawCircle(colour(q + 3), 35f, Offset(56f + q * 90f, 530f + y)) }
        }
        bar(5f)
    },
    GuideScene("Better GIFs for your picture", "Edit your profile, tap GIFs. You get the original file, and you see how long it is.", 5.4f) { t ->
        room(Color(0xFFA5603A)); text("Pick a GIF", 20f, 52f, 30f); val n = if (t < 2.4f) 1 else 6; val pop = go(t, 2.45f, 0.4f, 0.5f); val h = 66f * (if (t < 2.4f) 1f else 0.86f + 0.14f * pop); val c = Offset(195f, 176f)
        d.clipPathOf(Path().apply { addOval(Rect(c, h)) }) { film(Rect(c.x - h - 14f * sin(t * 2f), c.y - h - 10f, c.x + h + 14f, c.y + h + 10f), n, 0f) }; d.drawCircle(Color.White, h + 3f, c, style = Stroke(4f))
        listOf("Best quality", "Longest", "Films").forEachIndexed { i, s -> pill(Rect(18f + i * 122f, 268f, 132f + i * 122f, 306f), s, i == 0) }
        for (q in 0..3) { val r = Rect(18f + (q % 2) * 182f, 322f + (q / 2) * 184f, 190f + (q % 2) * 182f, 494f + (q / 2) * 184f); film(r, listOf(1, 6, 4, 0)[q], 28f); box(Rect(r.left + 10f, r.bottom - 34f, r.left + 48f, r.bottom - 10f), Color(0xB80A080B), 11f); text("HD", r.left + 29f, r.bottom - 22f, 13f, mid = true); box(Rect(r.right - 54f, r.bottom - 34f, r.right - 10f, r.bottom - 10f), Color(0xB80A080B), 11f); text("${8 + q} s", r.right - 32f, r.bottom - 22f, 13f, mid = true)
            if ((q == 0 && t < 2.4f) || (q == 1 && t >= 2.4f)) box(r, Color.Transparent, 28f, Color.White) }
        pill(Rect(18f, 704f, 372f, 758f), "Use this one"); val f = Offset(286f, 408f); finger(f, go(t, 2.2f, 0.12f, 0f), go(t, 1.7f, 0.25f, 0f) - go(t, 2.8f, 0.25f, 0f)); ring(f, (t - 2.3f) / 0.6f)
    },
    GuideScene("Each app opens its own way", "Settings are sorted by what they are for. What you turn off on Home stays off.", 4.8f) { t ->
        d.drawRect(Color(0xFF060608), size = Size(390f, 780f)); d.drawRect(Brush.radialGradient(listOf(Color(0xFF20222A), Color.Transparent), Offset(195f, 340f), 360f), size = Size(390f, 780f))
        logos.take(4).forEachIndexed { q, i -> val v = go(t, 0.3f + q * 0.28f, 0.6f, 0.7f); if (i != null && v > 0.01f) { val c = Offset(108f + (q % 2) * 174f, 250f + (q / 2) * 210f); val h = 62f * v; picture(i, Rect(c.x - h, c.y - h, c.x + h, c.y + h), 32f * v); text(FamApp.entries[q].label, c.x, c.y + 92f, 16f, Color.White.copy(alpha = v.coerceIn(0f, 1f)), mid = true) } }
    },
)

internal inline fun androidx.compose.ui.graphics.drawscope.DrawScope.clipPathOf(p: Path, block: () -> Unit) { drawContext.canvas.save(); drawContext.canvas.clipPath(p); block(); drawContext.canvas.restore() }
internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawImageIn(i: androidx.compose.ui.graphics.ImageBitmap, r: Rect, a: Float) = drawImage(i, dstOffset = androidx.compose.ui.unit.IntOffset(r.left.toInt(), r.top.toInt()), dstSize = androidx.compose.ui.unit.IntSize(r.width.toInt(), r.height.toInt()), alpha = a)
