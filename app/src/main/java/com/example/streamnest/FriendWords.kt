package com.example.streamnest

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * 0.9.80: what Aiden and June say, the way the lyrics in Music do it: one short piece at a time, every letter rises and lights
 * up when the voice gets to it.
 */

/** Pieces of at most about [most] letters, cut where a voice would pause. */
internal fun saidPieces(text: String, most: Int = 58): List<IntRange> {
    val out = ArrayList<IntRange>(); var a = 0
    while (a < text.length) {
        while (a < text.length && text[a] == ' ') a++
        if (a >= text.length) break
        val stop = Regex("[.!?।…]+(?=\\s|$)").find(text, a)?.range?.last?.plus(1) ?: text.length
        val b = if (stop - a <= most + 8) stop else {
            // Never a last piece of one or two words: then this one is cut in the middle.
            val left = stop - a; val here = if (left < most * 1.7f) left / 2 + 8 else most
            val cut = text.substring(a, minOf(a + here, text.length))
            val at = cut.lastIndexOf(", ").takeIf { it > here / 2 }?.plus(1) ?: cut.lastIndexOf(' ').takeIf { it > here / 3 } ?: cut.length
            a + at
        }
        out += a until b; a = b
    }
    return out
}

/** How many letters of [text] have been said. Follows the voice; without a voice it writes at reading speed. */
@Composable
internal fun FollowVoice(s: XSession, id: Long, text: String, words: Visemes?, at: MutableFloatState) {
    LaunchedEffect(id) { at.floatValue = 0f }
    LaunchedEffect(id, text, words) {
        var last = 0L
        while (true) {
            var done = false
            withFrameNanos { t ->
                val d = if (last == 0L) 0.016f else ((t - last) / 1e9f).coerceIn(0f, 0.05f); last = t
                val since = s.spokenSince; val p = at.floatValue
                val to = when {
                    s.state == XState.Speaking && s.voiceOut && s.speakingId == id -> if (since == 0L || words == null) p else words.letterAt(words.timeOf(s.spokenFrom) + (android.os.SystemClock.elapsedRealtime() - since) * s.pace)
                    else -> minOf(text.length + 3f, p + d * 38f)
                }
                if (to > p) at.floatValue = if (to - p < 1f) to else p + (to - p) * (1f - kotlin.math.exp(-14f * d))
                done = s.state != XState.Speaking && at.floatValue >= text.length + 2.9f
            }
            if (done) break
        }
    }
}

@Composable
internal fun SaidWords(text: String, at: MutableFloatState, modifier: Modifier = Modifier) {
    val pieces = remember(text) { saidPieces(text) }
    val now by remember(pieces) { derivedStateOf { pieces.indexOfLast { it.first <= at.floatValue + 0.5f }.coerceAtLeast(0) } }
    AnimatedContent(now, modifier.semantics { contentDescription = text }, transitionSpec = { fadeIn(tween(90)) togetherWith (fadeOut(tween(200)) + slideOutVertically(tween(240)) { -it / 5 }) }, contentAlignment = Alignment.Center, label = "said") { i ->
        val r = pieces.getOrNull(i)
        if (r != null) SaidPiece(text.substring(r.first, minOf(r.last + 1, text.length)).trimEnd(), r.first, at) else Box(Modifier.fillMaxWidth())
    }
}

@Composable
private fun SaidPiece(text: String, from: Int, at: MutableFloatState) = BoxWithConstraints(Modifier.fillMaxWidth(), Alignment.Center) {
    val style = LocalTextStyle.current.merge(TextStyle(color = Color.White, fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp, textAlign = TextAlign.Center))
    val ruler = rememberTextMeasurer(0); val den = LocalDensity.current; val w = constraints.maxWidth
    val whole = remember(text, w, style, den) { ruler.measure(text, style, constraints = Constraints(minWidth = w, maxWidth = w), maxLines = 3) }
    val letters = remember(whole) {
        // Scripts whose letters are joined go word by word.
        val joined = text.any { Character.UnicodeBlock.of(it).let { b -> b == Character.UnicodeBlock.DEVANAGARI || b == Character.UnicodeBlock.ARABIC || b == Character.UnicodeBlock.BENGALI || b == Character.UnicodeBlock.TAMIL || b == Character.UnicodeBlock.TELUGU } }
        val cuts = if (joined) Regex("\\S+").findAll(text).map { it.range.first to it.range.last + 1 }.toList() else java.text.BreakIterator.getCharacterInstance().run { setText(text); val l = ArrayList<Pair<Int, Int>>(); var a = first(); var b = next(); while (b != java.text.BreakIterator.DONE) { l += a to b; a = b; b = next() }; l }
        cuts.filter { (a, _) -> !text[a].isWhitespace() && a < whole.getLineEnd(whole.lineCount - 1) }.map { (a, b) -> val o = whole.getBoundingBox(a); Triple(a, Offset(o.left, o.top), ruler.measure(text.substring(a, b), style.copy(textAlign = TextAlign.Start), softWrap = false, maxLines = 1)) }
    }
    Spacer(Modifier.fillMaxWidth().height(with(den) { whole.size.height.toDp() }).drawBehind {
        val p = at.floatValue - from
        for ((a, o, l) in letters) {
            val k = ((p - a + 0.5f) / 2.4f).coerceIn(0f, 1f); if (k <= 0f) continue
            val e = k * k * (3f - 2f * k); val lift = (1f - e) * 8.dp.toPx() - kotlin.math.sin(e * Math.PI).toFloat() * 2.5.dp.toPx()
            drawText(l, Color.White, o + Offset(0f, lift), alpha = e, shadow = if (e < 0.98f) Shadow(Color.White.copy(alpha = 0.5f * e), blurRadius = 20f) else null)
        }
    })
}
