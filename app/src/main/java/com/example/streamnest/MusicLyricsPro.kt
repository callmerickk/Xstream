package com.example.streamnest

// 0.9.24: lyrics from several places at once, word-by-word fill, and the new lyrics screen.
// Motion ideas (springs, row blur ladder, word wave) are our own code, after the approved preview.

import android.content.Context
import android.os.Build
import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Mic
import androidx.compose.runtime.DisposableEffect
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import java.util.concurrent.ConcurrentHashMap

/** Lyrics from LRCLIB and YouTube Music, asked at the same time; the best match by SongMatch comes first. */
object LyricsHub {
    data class Pick(val source: String, val lines: List<LyricLine>, val plain: String?, val score: Double) {
        val synced: Boolean get() = lines.isNotEmpty()
    }

    private val cache = ConcurrentHashMap<String, List<Pick>>()
    /** Which candidate "Try another source" chose, per song (while the app is open). */
    val choice = ConcurrentHashMap<String, Int>()
    /** Bumped by the lyrics screen's "Now playing" button: the cover spins back in. */
    val backToNow = MutableStateFlow(0)

    fun cached(id: String): List<Pick>? = cache[id]

    suspend fun candidates(t: LiveServer.Track, vid: String?): List<Pick> {
        cache[t.id]?.let { return it }
        val started = SystemClock.elapsedRealtime()
        val all = coroutineScope {
            val a = async(Dispatchers.IO) { withTimeoutOrNull(7000) { runCatching { lrclib(t, fields = true) }.getOrNull() }.orEmpty() }
            val b = async(Dispatchers.IO) { withTimeoutOrNull(7000) { runCatching { lrclib(t, fields = false) }.getOrNull() }.orEmpty() }
            val c = async(Dispatchers.IO) { withTimeoutOrNull(7000) { runCatching { ytm(vid) }.getOrNull() } }
            a.await() + b.await() + listOfNotNull(c.await())
        }
        val picks = all
            .filter { it.score >= 0.45 }
            .distinctBy { it.source + "|" + (it.lines.take(3).joinToString { l -> l.text } .ifEmpty { it.plain.orEmpty().take(60) }) }
            .sortedByDescending { it.score + if (it.synced) 0.25 else 0.0 }
            .take(6)
        val ms = SystemClock.elapsedRealtime() - started
        MusicLog.add("lyrics: ${picks.size} source(s) in $ms ms" + (picks.firstOrNull()?.let { " · best ${it.source}" + (if (it.synced) " (synced)" else " (plain)") + " · match ${"%.2f".format(it.score)}" } ?: " · none"))
        if (picks.isNotEmpty()) cache[t.id] = picks
        return picks
    }

    private fun clean(title: String) = title.replace(Regex("\\s*[(\\[].*?[)\\]]"), "").substringBefore(" - ").trim()
    private fun firstArtist(a: String) = a.substringBefore(",").substringBefore("&").substringBefore(" • ").trim()

    private fun lrclib(t: LiveServer.Track, fields: Boolean): List<Pick> {
        val name = clean(t.title)
        val artist = firstArtist(t.artist)
        val enc = { s: String -> java.net.URLEncoder.encode(s, "UTF-8") }
        val url = if (fields) "https://lrclib.net/api/search?track_name=${enc(name)}&artist_name=${enc(artist)}"
                  else "https://lrclib.net/api/search?q=${enc("$name $artist")}"
        val body = Api.http.newCall(okhttp3.Request.Builder().url(url).header("User-Agent", "Xstream Music").build()).execute().use { it.body?.string() } ?: return emptyList()
        val arr = Api.json.parseToJsonElement(body) as? JsonArray ?: return emptyList()
        val wantSec = (t.durationMs / 1000).toInt().takeIf { it > 0 }
        return arr.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            fun s(k: String) = (o[k] as? JsonPrimitive)?.contentOrNull
            val sec = (o["duration"] as? JsonPrimitive)?.doubleOrNull?.toInt()
            val score = SongMatch.score(name, t.artist, wantSec, s("trackName").orEmpty(), s("artistName").orEmpty(), sec)
            val synced = s("syncedLyrics")?.takeIf { it.isNotBlank() }
            val plain = s("plainLyrics")?.takeIf { it.isNotBlank() }
            when {
                synced != null -> {
                    val lines = WordTiming.fillAll(LrcWords.parse(synced, sec?.let { it * 1000L } ?: t.durationMs.takeIf { it > 0 }))
                    if (lines.isEmpty()) null else Pick("LRCLIB", lines, plain, score)
                }
                plain != null -> Pick("LRCLIB", emptyList(), plain, score)
                else -> null
            }
        }.sortedByDescending { it.score }.take(4)
    }

    private suspend fun ytm(vid: String?): Pick? {
        if (vid == null) return null
        val id = YtMusic.next(vid).lyricsBrowseId ?: return null
        val text = YtMusic.lyrics(id).takeIf { it.isNotBlank() } ?: return null
        return Pick("YouTube Music", emptyList(), text, 0.8)   // matched by the video itself
    }

    // Per-song sync offset and the look of the lyrics, kept on the phone.
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("music", Context.MODE_PRIVATE)
    fun offset(ctx: Context, id: String): Long = prefs(ctx).getLong("lyrOff_$id", 0L)
    fun setOffset(ctx: Context, id: String, ms: Long) { prefs(ctx).edit().putLong("lyrOff_$id", ms).apply() }
    fun size(ctx: Context): Int = prefs(ctx).getInt("lyrSize", 1)
    fun setSize(ctx: Context, v: Int) { prefs(ctx).edit().putInt("lyrSize", v).apply() }
    fun centered(ctx: Context): Boolean = prefs(ctx).getBoolean("lyrCenter", true)
    fun setCentered(ctx: Context, v: Boolean) { prefs(ctx).edit().putBoolean("lyrCenter", v).apply() }
    fun mini(ctx: Context): Boolean = prefs(ctx).getBoolean("lyrMini", true)
    fun setMini(ctx: Context, v: Boolean) { prefs(ctx).edit().putBoolean("lyrMini", v).apply() }
    val miniOn = MutableStateFlow<Boolean?>(null)
}

/** The playing position, moved on every frame between the player's own updates (read it only while drawing). */
@Composable
fun rememberLyricClock(): State<Long> {
    val now by MusicPlayer.now.collectAsStateWithLifecycle()
    val n by androidx.compose.runtime.rememberUpdatedState(now)
    val out = remember { mutableLongStateOf(0L) }
    val lead by androidx.compose.runtime.rememberUpdatedState(lyricLead(LocalContext.current))
    LaunchedEffect(now.track?.id) {
        // 0.9.60: read from the player itself on every frame (it runs in this app), and small differences are smoothed
        // away. The remote control's position came twice a second and was a little off each time: the lyrics fell behind
        // and jumped. [LEAD_MS]: words start a hair early, which reads as "in time".
        fun real(): Double {
            val p = MusicService.live
            val shift = SurfSync.shift(n.track?.id)   // Surf UI only: a music video whose words start later than the song's
            if (p != null && p.currentMediaItem?.mediaId == n.track?.id) return (p.currentPosition + lead + shift).toDouble()
            return (n.posMs + lead + shift + if (n.playing) SystemClock.elapsedRealtime() - n.atMs else 0L).toDouble()
        }
        var shown = real(); var last = SystemClock.elapsedRealtime()
        while (true) {
            if (n.playing) withFrameMillis { } else kotlinx.coroutines.delay(60)
            val t = SystemClock.elapsedRealtime(); val dt = (t - last).toDouble(); last = t
            val want = real()
            shown = if (!n.playing || kotlin.math.abs(want - shown) > 600.0) want else {
                val go = shown + dt * (MusicService.live?.playbackParameters?.speed ?: 1f)
                (go + (want - go) * (dt / 300.0).coerceAtMost(1.0)).coerceAtLeast(shown)
            }
            val v = shown.toLong(); if (v != out.longValue) out.longValue = v
        }
    }
    return out
}

private const val LEAD_MS = 90L
/** 0.9.60: a line comes in this much before its first word, so it has settled when the word is sung. */
private const val LINE_EARLY_MS = 180L

/** 0.9.26: Bluetooth headphones play the sound ~150-250 ms after the phone does: the lyrics run that much ahead. */
private fun lyricLead(ctx: android.content.Context): Long = runCatching {
    val am = ctx.getSystemService(android.media.AudioManager::class.java)
    val bt = am.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS).any {
        it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || (android.os.Build.VERSION.SDK_INT >= 31 && it.type == android.media.AudioDeviceInfo.TYPE_BLE_HEADSET)
    }
    if (bt && am.isBluetoothA2dpOn) LEAD_MS + 180L else LEAD_MS
}.getOrDefault(LEAD_MS)

internal fun relined(line: LyricLine, text: String): LyricLine {
    if (text == line.text) return line
    val parts = text.split(Regex("\\s+")).filter { it.isNotEmpty() }
    // 0.9.25.1: Roman words keep the source's own word timings when the word count is the same.
    if (line.wordTimed && parts.size == line.words.size) return line.copy(text = text, words = line.words.mapIndexed { i, w -> w.copy(text = parts[i]) })
    val words = parts.map { LyricWord(it, -1L, -1L) }
    return WordTiming.fill(LyricLine(line.startMs, line.endMs, text, words, false))
}

/** Letters that stand on their own. Joined scripts (Hindi, Urdu, Tamil…) must be drawn as whole words. */
private fun singleLetters(s: String) = s.all { c -> !c.isLetter() || Character.UnicodeScript.of(c.code).let { it == Character.UnicodeScript.LATIN || it == Character.UnicodeScript.CYRILLIC || it == Character.UnicodeScript.GREEK } }

/** 0.9.60: one word whose letters light up and rise one after another (before, the whole word moved at once). */
@Composable
private fun LetterWord(w: LyricWord, pos: () -> Long, fontSize: Float) {
    val word = w.text.trim()
    val style = androidx.compose.material3.LocalTextStyle.current.merge(TextStyle(color = Color.White, fontSize = fontSize.sp, lineHeight = (fontSize * 1.22f).sp, fontWeight = FontWeight.ExtraBold))
    val measurer = androidx.compose.ui.text.rememberTextMeasurer(0)
    val density = LocalDensity.current
    val whole = remember(word, style, measurer, density) { measurer.measure(word, style, softWrap = false, maxLines = 1) }
    val letters = remember(whole) {
        val it = java.text.BreakIterator.getCharacterInstance().apply { setText(word) }
        buildList {
            var a = it.first(); var b = it.next()
            while (b != java.text.BreakIterator.DONE) { add(whole.getHorizontalPosition(a, true) to measurer.measure(word.substring(a, b), style, softWrap = false, maxLines = 1)); a = b; b = it.next() }
        }
    }
    val size = with(density) { androidx.compose.ui.unit.DpSize(whole.size.width.toDp(), whole.size.height.toDp()) }
    Spacer(Modifier.size(size).semantics { contentDescription = word }.drawBehind {
        val p = WordTiming.progress(w, pos()).coerceIn(0f, 1f)
        val n = letters.size
        letters.forEachIndexed { i, (x, l) ->
            // Each letter takes the time of two, half of it together with the one before: a wave, not steps.
            val k = ((p * (n + 1) - i) / 2f).coerceIn(0f, 1f)
            val e = k * k * (3f - 2f * k)
            val lift = kotlin.math.sin(e * Math.PI).toFloat() * 2.5.dp.toPx()
            drawText(l, Color.White, Offset(x, -lift), alpha = 0.32f + 0.68f * e, shadow = if (e > 0.02f) Shadow(Color.White.copy(alpha = 0.42f * e), blurRadius = 20f) else null)
        }
    })
}

/** One word that fills left to right with a soft edge (scripts whose letters are joined). */
@Composable
private fun FillWord(w: LyricWord, pos: () -> Long, fontSize: Float, glow: Boolean) {
    Text(
        w.text.trim(),
        color = Color.White,
        fontSize = fontSize.sp,
        lineHeight = (fontSize * 1.22f).sp,
        fontWeight = FontWeight.ExtraBold,
        style = TextStyle(shadow = if (glow) Shadow(Color.White.copy(alpha = 0.45f), blurRadius = 22f) else null),
        modifier = Modifier
            .graphicsLayer {
                compositingStrategy = CompositingStrategy.Offscreen
            }
            .drawWithContent {
                drawContent()
                // 0.9.25.1: the soft edge travels from just before the word to just after it, so a word that has not
                // started is fully dim (before, its first letter was already lit) and a finished word is fully bright.
                val p = WordTiming.progress(w, pos()).coerceIn(0f, 1f)
                val dim = Color.White.copy(alpha = 0.32f)
                // 0.9.31: character by character: the soft edge is about one letter wide, so letters light one at a time.
                val letters = w.text.trim().length.coerceAtLeast(1)
                val soft = (size.width / letters * 0.6f).coerceIn(1f, size.height * 0.4f)
                val x = -soft + p * (size.width + 2 * soft)
                drawRect(Brush.horizontalGradient(0f to Color.White, 1f to dim, startX = x - soft, endX = x + soft), blendMode = BlendMode.DstIn)
            },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LineWords(line: LyricLine, active: Boolean, pos: () -> Long, fontSize: Float, center: Boolean) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy((fontSize * 0.28f).dp, if (center) Alignment.CenterHorizontally else Alignment.Start),
    ) {
        if (active) line.words.forEach { if (singleLetters(it.text)) LetterWord(it, pos, fontSize) else FillWord(it, pos, fontSize, glow = true) }
        else line.words.forEach { w ->
            Text(w.text.trim(), color = Color.White, fontSize = fontSize.sp, lineHeight = (fontSize * 1.22f).sp, fontWeight = FontWeight.ExtraBold)
        }
    }
}

/** Three dots that breathe during an intro or an instrumental break. */
@Composable
private fun BreathingDots(center: Boolean) {
    val inf = rememberInfiniteTransition(label = "breath")
    val e by inf.animateFloat(0f, 1f, infiniteRepeatable(tween(1400, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "e")
    Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp, if (center) Alignment.CenterHorizontally else Alignment.Start)) {
        repeat(3) { i ->
            val k = ((e + i * 0.18f) % 1f)
            Box(Modifier.size(11.dp).graphicsLayer { val s = 0.78f + 0.34f * k; scaleX = s; scaleY = s; alpha = 0.3f + 0.7f * k }.clip(CircleShape).background(Color.White))
        }
    }
}

/**
 * The lyrics screen: the sung line large and sharp, others smaller, dimmer and softer the further away they are,
 * a spring scroll that keeps the sung line near the top, tap a line to jump there, and soft cover-colour light behind.
 */
@Composable
fun LyricsPro(vid: String?, t: LiveServer.Track?, onNowPlaying: (() -> Unit)?) {
    val ctx = LocalContext.current
    val id = t?.id
    var picks by remember(id) { mutableStateOf<List<LyricsHub.Pick>?>(id?.let { LyricsHub.cached(it) }) }
    var which by remember(id) { mutableIntStateOf(id?.let { LyricsHub.choice[it] } ?: 0) }
    LaunchedEffect(id) { if (picks == null) picks = if (t == null) emptyList() else LyricsHub.candidates(t, vid) }
    val pick = picks?.let { it.getOrNull(which) ?: it.firstOrNull() }
    var offset by remember(id) { mutableLongStateOf(id?.let { LyricsHub.offset(ctx, it) } ?: 0L) }
    var sizeIdx by remember { mutableIntStateOf(LyricsHub.size(ctx)) }
    var center by remember { mutableStateOf(LyricsHub.centered(ctx)) }
    var miniOn by remember { mutableStateOf(LyricsHub.mini(ctx)) }
    var options by remember { mutableStateOf(false) }
    val lowGlass = remember { MusicPerf.lightGlass(ctx) }
    // 0.9.85 (Sing along, an extra): the voices go down and the words get big; off again when you leave the lyrics.
    val singOk = remember { Extras.on(ctx, "sing") }
    var sing by remember { mutableStateOf(MusicSound.sing) }
    DisposableEffect(Unit) { onDispose { if (MusicSound.sing) MusicSound.setSing(false) } }
    val fontSize = listOf(24f, 28f, 33f)[sizeIdx.coerceIn(0, 2)] * (if (sing) 1.35f else 1f)

    // Roman / हिंदी / English, as before.
    var mode by remember { mutableStateOf(LyricsRoman.savedMode(ctx)) }
    val tr = mode == "en"
    val texts = pick?.let { p -> p.lines.map { it.text }.takeIf { it.isNotEmpty() } ?: p.plain?.lines() }
    val roman by produceState<List<String>?>(null, mode, vid, texts?.size, which) {
        value = null
        if (mode == "roman" && !texts.isNullOrEmpty()) value = kotlinx.coroutines.withContext(Dispatchers.IO) { LyricsRoman.lines((vid ?: "") + "#$which", texts) }
    }
    val english by produceState<List<String>?>(null, tr, vid, texts?.size, which) {
        value = if (tr && !texts.isNullOrEmpty()) kotlinx.coroutines.withContext(Dispatchers.IO) { LyricsTr.english((vid ?: "") + "#$which", texts) } else null
    }
    val scriptLabel = remember(texts?.size, vid, which) { LyricsRoman.scriptLabel(texts) }
    fun pickMode(m: String) { mode = m; LyricsTr.on = m == "en"; LyricsRoman.saveMode(ctx, m) }
    fun shown(i: Int, orig: String): String {
        val r = roman
        return if (mode == "roman" && r != null && r.size == texts?.size) (r.getOrNull(i)?.takeIf { it.isNotBlank() } ?: orig) else orig
    }
    fun under(i: Int, orig: String): String? = english?.getOrNull(i)?.takeIf { it.isNotBlank() && !it.equals(orig.trim(), true) }

    val clock = rememberLyricClock()
    val pos: () -> Long = { clock.value + offset }
    val lines = remember(pick, roman) { pick?.lines?.mapIndexed { i, l -> relined(l, shown(i, l.text)) }.orEmpty() }
    val cur by remember(lines) { derivedStateOf { lines.indexOfLast { it.startMs <= pos() + LINE_EARLY_MS } } }
    val cover by rememberMusicCover(t?.artworkURL)

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val h = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val density = LocalDensity.current
        // Soft cover-colour light that drifts a little with every new line.
        val drift by animateFloatAsState(((cur.coerceAtLeast(0) % 5) - 2) / 2f, spring(dampingRatio = 0.9f, stiffness = 30f), label = "orb")
        Box(Modifier.size(320.dp).offset(x = (-80 + drift * 40).dp, y = (60 - drift * 30).dp).graphicsLayer { alpha = 0.32f }
            .background(Brush.radialGradient(listOf(cover.accent, Color.Transparent)), CircleShape))
        Box(Modifier.size(360.dp).align(Alignment.BottomEnd).offset(x = (90 - drift * 50).dp, y = (40 + drift * 30).dp).graphicsLayer { alpha = 0.28f }
            .background(Brush.radialGradient(listOf(cover.deep, Color.Transparent)), CircleShape))

        when {
            picks == null -> CircularProgressIndicator(Modifier.align(Alignment.Center).size(28.dp), color = Color.White, strokeWidth = 2.dp)
            lines.isNotEmpty() -> {
                val list = rememberLazyListState()
                var userAt by remember { mutableLongStateOf(0L) }
                var auto by remember { mutableStateOf(false) }
                LaunchedEffect(list.isScrollInProgress) { if (list.isScrollInProgress && !auto) userAt = SystemClock.elapsedRealtime() }
                LaunchedEffect(cur, lines) {
                    if (cur < 0 || SystemClock.elapsedRealtime() - userAt < 3500) return@LaunchedEffect
                    val target = cur + 1   // item 0 is the intro dots
                    val info = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == target }
                    auto = true
                    try {
                        if (info != null) list.animateScrollBy(info.offset.toFloat(), spring(dampingRatio = 1f, stiffness = 120f))
                        else list.scrollToItem(target)
                    } finally { auto = false }
                }
                val topPad = with(density) { (h * 0.18f).toDp() }
                LazyColumn(
                    Modifier.fillMaxSize().padding(horizontal = 22.dp)
                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                        .drawWithContent {
                            drawContent()
                            val top = (36.dp.toPx() / size.height).coerceIn(0f, 0.4f)
                            val bot = 1f - (110.dp.toPx() / size.height).coerceIn(0f, 0.5f)
                            drawRect(Brush.verticalGradient(0f to Color.Transparent, top to Color.Black, bot to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
                        },
                    state = list,
                    contentPadding = PaddingValues(top = topPad, bottom = with(density) { (h * 0.6f).toDp() }),
                ) {
                    item(key = "intro") {
                        val first = lines.first().startMs
                        if (first > 3000 && cur < 0) BreathingDots(center) else Spacer(Modifier.height(1.dp))
                    }
                    itemsIndexed(lines, key = { i, _ -> i }) { i, line ->
                        val dist = i - cur
                        val focus by animateFloatAsState(if (dist == 0) 1f else 0f, spring(dampingRatio = 0.86f, stiffness = 150f), label = "focus")
                        val ladder = listOf(0f, 2f, 3.5f, 5f, 6.5f, 8f, 9.5f)
                        val blurTarget = when { dist == 0 -> 0f; dist < 0 -> 5f; else -> ladder[dist.coerceAtMost(6)] }
                        val blurDp by animateDpAsState(blurTarget.dp, spring(dampingRatio = 1f, stiffness = 150f), label = "blur")
                        val rowAlpha = when { dist == 0 -> 1f; dist < 0 -> 0.30f; dist == 1 -> 0.55f; else -> (0.45f - 0.05f * dist).coerceAtLeast(0.2f) }
                        val alpha by animateFloatAsState(rowAlpha, spring(dampingRatio = 1f, stiffness = 150f), label = "alpha")
                        Column(
                            Modifier.fillMaxWidth()
                                .clickable { MusicPlayer.seekTo((line.startMs - offset).coerceAtLeast(0)); userAt = 0L }
                                .graphicsLayer {
                                    val s = 0.9f + 0.1f * focus
                                    scaleX = s; scaleY = s; this.alpha = alpha
                                    transformOrigin = TransformOrigin(if (center) 0.5f else 0f, 0.5f)
                                }
                                // 0.9.32 (owner): no blur. Lines around the sung one fade and shrink a little instead, and
                                // lines already sung drift up and fade further, so the eye stays on the line being sung.
                                .padding(vertical = 10.dp),
                            horizontalAlignment = if (center) Alignment.CenterHorizontally else Alignment.Start,
                        ) {
                            if (line.text.isBlank()) { if (dist == 0) BreathingDots(center) else Text("♪", fontSize = fontSize.sp, color = Color.White) }
                            else LineWords(line, dist == 0, pos, fontSize, center)
                            under(i, pick?.lines?.getOrNull(i)?.text.orEmpty())?.let { e ->
                                Text(e, Modifier.padding(top = 4.dp), fontSize = (fontSize * 0.6f).sp, fontWeight = FontWeight.Medium,
                                    color = if (dist == 0) Color(0xFFFFE0D8) else Color(0x99FFFFFF), textAlign = if (center) TextAlign.Center else TextAlign.Start)
                            }
                        }
                    }
                }
            }
            !pick?.plain.isNullOrBlank() -> LazyColumn(Modifier.fillMaxSize().padding(horizontal = 22.dp), contentPadding = PaddingValues(top = 64.dp, bottom = 120.dp)) {
                itemsIndexed(pick!!.plain!!.lines()) { i, line ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalAlignment = if (center) Alignment.CenterHorizontally else Alignment.Start) {
                        Text(shown(i, line), fontSize = (fontSize * 0.7f).sp, color = Color(0xFFDDDDDD), textAlign = if (center) TextAlign.Center else TextAlign.Start)
                        under(i, line)?.let { e -> Text(e, fontSize = (fontSize * 0.58f).sp, color = Color(0x99FFE0D8)) }
                    }
                }
            }
            else -> Text("Lyrics aren't available for this song.", Modifier.padding(24.dp), color = Color(0xFFAAAAAA))
        }

        val has = lines.isNotEmpty() || !pick?.plain.isNullOrBlank()
        if (has) LyricsModeBar(mode, scriptLabel, Modifier.align(Alignment.TopCenter)) { pickMode(it) }

        // Bottom: Now playing · Translate · Options
        Row(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (onNowPlaying != null) GlassChip(Icons.Default.Album, "Now playing") { LyricsHub.backToNow.value++; onNowPlaying() }
            if (has) GlassChip(Icons.Default.Translate, if (tr && english == null) "Translating…" else "Translate", on = tr) { pickMode(if (tr) "orig" else "en") }
            if (singOk && has) GlassChip(Icons.Default.Mic, "Sing along", on = sing) { sing = !sing; MusicSound.setSing(sing); MusicLog.add("sing along ${if (sing) "on" else "off"}") }
            GlassChip(Icons.Default.Tune, "Options", on = options) { options = !options }
        }

        if (options) Column(
            Modifier.align(Alignment.BottomCenter).padding(start = 14.dp, end = 14.dp, bottom = 74.dp).navigationBarsPadding().fillMaxWidth()
                .clip(RoundedCornerShape(24.dp)).background(Color(0xE6121318)).lightGlass(RoundedCornerShape(24.dp), strength = 0.6f)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OptRow("Sync") {
                SmallBtn("−0.1 s") { offset -= 100; id?.let { LyricsHub.setOffset(ctx, it, offset) } }
                Text(when { offset == 0L -> "in time"; offset > 0 -> "%.1f s sooner".format(offset / 1000f); else -> "%.1f s later".format(-offset / 1000f) },
                    Modifier.width(96.dp), fontSize = 13.sp, color = Color.White, textAlign = TextAlign.Center)
                SmallBtn("+0.1 s") { offset += 100; id?.let { LyricsHub.setOffset(ctx, it, offset) } }
                if (offset != 0L) SmallBtn("Reset") { offset = 0; id?.let { LyricsHub.setOffset(ctx, it, 0) } }
            }
            OptRow("Text") {
                listOf("S", "M", "L").forEachIndexed { i, l -> SmallBtn(l, on = sizeIdx == i) { sizeIdx = i; LyricsHub.setSize(ctx, i) } }
                Spacer(Modifier.width(8.dp))
                SmallBtn("Left", on = !center) { center = false; LyricsHub.setCentered(ctx, false) }
                SmallBtn("Centre", on = center) { center = true; LyricsHub.setCentered(ctx, true) }
            }
            OptRow("Words") {
                SmallBtn("Original", on = mode == "orig") { pickMode("orig") }
                SmallBtn("Romanise", on = mode == "roman") { pickMode("roman") }
                SmallBtn("Translate", on = tr) { pickMode("en") }
            }
            OptRow("Under cover") {
                SmallBtn("Show", on = miniOn) { miniOn = true; LyricsHub.setMini(ctx, true); LyricsHub.miniOn.value = true }
                SmallBtn("Hide", on = !miniOn) { miniOn = false; LyricsHub.setMini(ctx, false); LyricsHub.miniOn.value = false }
            }
            val n = picks?.size ?: 0
            Text(
                if (n > 1) "Try another source  ·  ${(which % n) + 1} of $n · ${pick?.source.orEmpty()}" else "Source: ${pick?.source ?: "none found"}",
                Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(Color(0x26FFFFFF))
                    .clickable(enabled = n > 1) {
                        which = (which + 1) % n; id?.let { LyricsHub.choice[it] = which }
                        MusicLog.add("lyrics: tried another source (${which + 1} of $n, ${picks?.getOrNull(which)?.source})")
                    }.padding(vertical = 11.dp),
                fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun OptRow(label: String, content: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(92.dp), fontSize = 12.sp, color = Color(0xB3FFFFFF), fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { content() }
    }
}

@Composable
private fun SmallBtn(label: String, on: Boolean = false, onClick: () -> Unit) {
    Text(label, Modifier.clip(RoundedCornerShape(50)).background(if (on) Color.White else Color(0x26FFFFFF)).clickable(onClick = onClick)
        .padding(horizontal = 11.dp, vertical = 7.dp), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (on) Color.Black else Color.White)
}

@Composable
private fun GlassChip(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, on: Boolean = false, onClick: () -> Unit) {
    Row(Modifier.clip(RoundedCornerShape(50)).background(if (on) Color.White else Color(0x40121318)).lightGlass(RoundedCornerShape(50), strength = 0.7f)
        .clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(18.dp), tint = if (on) Color.Black else Color.White)
        Text(label, Modifier.padding(start = 7.dp), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (on) Color.Black else Color.White)
    }
}

/** Two lines of lyrics under the cover (the sung line fills word by word); tapping opens the Lyrics tab. */
@Composable
fun MiniLyrics(t: LiveServer.Track?, vid: String?, modifier: Modifier = Modifier, onOpen: () -> Unit) {
    val ctx = LocalContext.current
    val shownSetting by LyricsHub.miniOn.collectAsStateWithLifecycle()
    val saved = remember { LyricsHub.mini(ctx) }
    val on = shownSetting ?: saved
    val id = t?.id
    if (!on || id == null) return
    var picks by remember(id) { mutableStateOf(LyricsHub.cached(id)) }
    LaunchedEffect(id) { if (picks == null) picks = t?.let { LyricsHub.candidates(it, vid) } }
    val pick = picks?.let { it.getOrNull(LyricsHub.choice[id] ?: 0) ?: it.firstOrNull() }
    // 0.9.25.1: same script as the Lyrics tab (Roman by default), word timings kept where the words still match.
    val which = LyricsHub.choice[id] ?: 0
    val mode = remember { LyricsRoman.savedMode(ctx) }
    val roman by produceState<List<String>?>(null, pick, mode) {
        val texts = pick?.lines?.map { it.text }
        value = if (mode == "roman" && !texts.isNullOrEmpty()) kotlinx.coroutines.withContext(Dispatchers.IO) { LyricsRoman.lines((vid ?: "") + "#$which", texts) } else null
    }
    val lines = remember(pick, roman) { pick?.lines?.mapIndexed { i, l -> roman?.getOrNull(i)?.takeIf { it.isNotBlank() }?.let { relined(l, it) } ?: l }.orEmpty() }
    if (lines.isEmpty()) return
    val offset = remember(id) { LyricsHub.offset(ctx, id) }
    val clock = rememberLyricClock()
    val pos: () -> Long = { clock.value + offset }
    val cur by remember(lines) { derivedStateOf { lines.indexOfLast { it.startMs <= pos() + LINE_EARLY_MS } } }
    AnimatedContent(
        cur, modifier.fillMaxWidth().height(78.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = onOpen),
        transitionSpec = {
            (slideInVertically(spring(dampingRatio = 0.86f, stiffness = 150f)) { it / 2 } + fadeIn(tween(260))) togetherWith
                (slideOutVertically(spring(dampingRatio = 0.86f, stiffness = 150f)) { -it / 2 } + fadeOut(tween(200)))
        }, label = "miniLyrics",
    ) { c ->
        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            val line = lines.getOrNull(c)
            if (line == null || line.text.isBlank()) Text("♪  ·  ·  ·", Modifier.fillMaxWidth(), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color(0x99FFFFFF), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            else LineWords(line, true, pos, 19f, true)
            lines.getOrNull(c + 1)?.text?.takeIf { it.isNotBlank() }?.let {
                Text(it, Modifier.fillMaxWidth().padding(top = 4.dp), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color(0x59FFFFFF), maxLines = 1,
                    overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }
}
