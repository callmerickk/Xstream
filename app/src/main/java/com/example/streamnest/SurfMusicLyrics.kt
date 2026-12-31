package com.example.streamnest

// The words of a song for Surf UI: over the upright video, as subtitles in the full player, and in time with a music video
// even though its words were written for the song.

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.*
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/** The synced lines of a song in the script chosen on the Lyrics page, and where it is now. */
internal class SurfLines(val lines: List<LyricLine>, val pos: () -> Long)

@Composable
internal fun rememberSurfLines(t: LiveServer.Track?, vid: String?): SurfLines {
    val ctx = LocalContext.current
    val id = t?.id
    var picks by remember(id) { mutableStateOf(id?.let { LyricsHub.cached(it) }) }
    LaunchedEffect(id) { if (picks == null && t != null) picks = LyricsHub.candidates(t, vid) }
    val which = id?.let { LyricsHub.choice[it] } ?: 0
    val mode = remember(id) { LyricsRoman.savedMode(ctx) }
    // 0.9.82: Roman letters: a version the source already has in Latin letters is better written than any conversion.
    val pick = picks?.let { l -> val p0 = l.getOrNull(which) ?: l.firstOrNull()
        if (mode == "roman" && id != null && LyricsHub.choice[id] == null && p0 != null && LyricsRoman.scriptLabel(p0.lines.map { it.text }) != null)
            l.firstOrNull { it.synced && LyricsRoman.scriptLabel(it.lines.map { x -> x.text }) == null && it.score >= p0.score - 0.15 } ?: p0 else p0 }
    val roman by produceState<List<String>?>(null, pick, mode) {
        val texts = pick?.lines?.map { it.text }
        value = if (mode == "roman" && !texts.isNullOrEmpty()) withContext(Dispatchers.IO) { LyricsRoman.lines((vid ?: "") + "#$which", texts) } else null
    }
    val lines = remember(pick, roman) { pick?.lines?.mapIndexed { i, l -> roman?.getOrNull(i)?.takeIf { it.isNotBlank() }?.let { relined(l, it) } ?: l }.orEmpty() }
    val offset = remember(id) { id?.let { LyricsHub.offset(ctx, it) } ?: 0L }
    val clock = rememberLyricClock()
    return remember(lines, offset, clock) { SurfLines(lines) { clock.value + offset } }
}

/** The line being sung, broken into pieces that take their own place on the screen; every letter lights up as it is sung. */
@Composable
internal fun SurfFloatingWords(l: SurfLines, modifier: Modifier = Modifier) {
    if (l.lines.isEmpty()) return
    val cur by remember(l) { derivedStateOf { l.lines.indexOfLast { it.startMs <= l.pos() + 200L } } }
    AnimatedContent(cur, modifier.fillMaxSize(), transitionSpec = { fadeIn(tween(120)) togetherWith fadeOut(tween(420)) }, label = "pieces") { i ->
        val line = l.lines.getOrNull(i)
        val words = line?.words.orEmpty().filter { it.text.isNotBlank() }
        if (line == null || words.isEmpty()) return@AnimatedContent
        val n = when { words.size <= 3 -> 1; words.size <= 6 -> 2; else -> 3 }
        val each = (words.size + n - 1) / n
        val place = Places[i % Places.size]
        Box(Modifier.fillMaxSize()) {
            words.chunked(each).forEachIndexed { k, part ->
                val (x, y, size) = place[if (n == 1) i % 3 else k % 3]
                val here by remember(part) { derivedStateOf { l.pos() >= part.first().startMs - 240L } }
                val a by animateFloatAsState(if (here) 1f else 0f, surfSpring(0.42f, 0.74f), label = "piece")
                Box(Modifier.align(BiasAlignment(x, y)).fillMaxWidth(0.70f).graphicsLayer { alpha = a.coerceIn(0f, 1f); val s = 0.82f + 0.18f * a; scaleX = s; scaleY = s; translationY = (1f - a) * 26.dp.toPx() }) {
                    LineWords(line.copy(words = part, text = part.joinToString(" ") { it.text.trim() }), true, l.pos, size, x == 0f)
                }
            }
        }
    }
}
private val Places = listOf(
    listOf(Triple(-0.7f, -0.42f, 36f), Triple(0.8f, -0.08f, 31f), Triple(-0.5f, 0.24f, 40f)),
    listOf(Triple(0.7f, -0.50f, 32f), Triple(-0.8f, -0.12f, 40f), Triple(0.6f, 0.22f, 33f)),
    listOf(Triple(0f, -0.38f, 42f), Triple(-0.8f, 0f, 32f), Triple(0.8f, 0.28f, 36f)),
    listOf(Triple(-0.8f, -0.54f, 33f), Triple(0.3f, -0.18f, 42f), Triple(-0.7f, 0.18f, 34f)),
)

/**
 * A music video often starts with a scene the song doesn't have, so the song's lyrics run early. When the video has its own
 * subtitles, the same words are looked for in both; the time between them is the shift. Nothing found = nothing moved.
 */
object SurfSync {
    private val known = ConcurrentHashMap<String, Long>()
    fun shift(id: String?): Long = if (!SurfTune.on || id == null) 0L else known[id] ?: 0L

    suspend fun learn(t: LiveServer.Track, vid: String) {
        if (!SurfTune.on || known.containsKey(t.id)) return
        var caps = YtDirect.extrasOf[vid]?.captions.orEmpty()
        repeat(12) { if (caps.isEmpty()) { delay(700); caps = YtDirect.extrasOf[vid]?.captions.orEmpty() } }
        if (caps.isEmpty()) return
        val lines = LyricsHub.candidates(t, vid).firstOrNull { it.synced }?.lines.orEmpty().filter { it.text.length > 7 }
        if (lines.size < 5) return
        val best = caps.sortedBy { (if (it.auto) 10 else 0) + when (it.lang.substringBefore('-')) { "hi", "te", "ta", "pa", "kn", "ml", "bn", "ur" -> 0; "en" -> 2; else -> 1 } }.take(2)
        for (c in best) {
            val cues = XpressSubs.load(c.url)?.filter { it.text.length > 5 && !it.text.startsWith("[") }.orEmpty()
            if (cues.size < 4) continue
            val d = withContext(Dispatchers.Default) { between(lines, cues, vid) }
            if (d != null) { known[t.id] = if (abs(d) < 250L) 0L else -d; MusicLog.add("lyrics: in time with this video's own subtitles (${c.lang}), moved ${"%.1f".format(d / 1000f)} s"); return }
        }
        known[t.id] = 0L
    }

    /** How much later the video sings the same words, or null when they can't be matched for sure. */
    private fun between(lines: List<LyricLine>, cues: List<XpCue>, vid: String): Long? {
        val a = LyricsRoman.lines("$vid#sync-l", lines.map { it.text }).map(::bones)
        val b = LyricsRoman.lines("$vid#sync-c", cues.map { it.text.replace('\n', ' ') }).map(::bones)
        val found = ArrayList<Pair<Int, Long>>()
        a.forEachIndexed { i, x -> if (x.size >= 4) b.forEachIndexed { j, y -> if (y.size >= 4 && like(x, y) > 0.58f) found += i to (cues[j].start - lines[i].startMs) } }
        if (found.size < 4) return null
        // Repeated lines match in many places; the true shift is the one most different lines agree on.
        val best = found.maxByOrNull { f -> found.filter { abs(it.second - f.second) < 700L }.distinctBy { it.first }.size } ?: return null
        val same = found.filter { abs(it.second - best.second) < 700L }
        if (same.distinctBy { it.first }.size < maxOf(4, (found.distinctBy { it.first }.size * 0.45f).toInt())) return null
        return same.map { it.second }.sorted().let { it[it.size / 2] }.takeIf { abs(it) < 180_000L }
    }
    /** The word sounds without vowels, in pairs: spellings differ between sources, these don't. */
    private fun bones(s: String): Set<String> = s.lowercase().filter { it in 'a'..'z' && it !in "aeiouhyw" }.replace('v', 'b').replace('z', 'j').windowed(2).toSet()
    private fun like(a: Set<String>, b: Set<String>): Float { val c = a.count { it in b }; return 2f * c / (a.size + b.size) }
}
