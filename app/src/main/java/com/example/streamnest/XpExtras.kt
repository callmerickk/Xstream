package com.example.streamnest

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.util.Calendar

// ───────────── 0.9.85 Xpress extras: search inside a video, ask the video, quiet hours, learn offline ─────────────

/** What is said in the video, from its captions (your language or English first). Null when it has none or they didn't load. */
internal object XpWords {
    private val kept = HashMap<String, List<XpCue>>()
    suspend fun of(p: XpressPlayer, id: String): List<XpCue>? {
        kept[id]?.let { return it }
        val c = p.captions.sortedBy { if (it.lang.startsWith("en")) 0 else if (it.auto) 2 else 1 }.firstOrNull() ?: return null
        val l = XpressSubs.load(c.url)?.takeIf { it.isNotEmpty() } ?: return null
        kept[id] = l; return l
    }
    fun clock(ms: Long): String { val s = ms / 1000; return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60) }
}

/** Search inside a video: type a word, see where it is said, tap to jump there. */
@Composable
internal fun XpSearchInside(p: XpressPlayer, id: String, onClose: () -> Unit) {
    var q by remember { mutableStateOf("") }
    var cues by remember { mutableStateOf<List<XpCue>?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(id) { cues = XpWords.of(p, id); failed = cues == null }
    val hits = remember(q, cues) { val w = q.trim(); if (w.length < 2) emptyList() else cues.orEmpty().filter { it.text.contains(w, ignoreCase = true) }.take(60) }
    SurfAsk("Search inside this video", if (failed) "The words of this video didn't load. Try again later." else "Type a word: tap a line to jump there.", onClose) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Color(0x1FFFFFFF)).padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Search, null, tint = Color(0xB3FFFFFF))
            Box(Modifier.padding(start = 10.dp).weight(1f)) {
                if (q.isEmpty()) Text("A word or name", color = Color(0x80FFFFFF), fontSize = 16.sp)
                BasicTextField(q, { q = it.take(60) }, singleLine = true, textStyle = TextStyle(color = Color.White, fontSize = 16.sp), cursorBrush = SolidColor(Color.White), modifier = Modifier.fillMaxWidth())
            }
        }
        if (q.trim().length >= 2 && cues != null && hits.isEmpty()) Text("It isn't said in this video.", Modifier.padding(top = 12.dp), fontSize = 14.sp, color = Color(0xB3FFFFFF))
        LazyColumn(Modifier.heightIn(max = 320.dp).padding(top = 6.dp)) {
            items(hits, key = { it.start }) { c ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).press(0.98f) { p.seekTo(c.start); onClose() }.padding(vertical = 9.dp, horizontal = 4.dp)) {
                    Text(XpWords.clock(c.start), Modifier.padding(end = 12.dp), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color(0xFFFF8A94))
                    Text(c.text, fontSize = 14.sp, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** Ask the video: the question goes to Aiden (or June) with what is said in the video, so the answer comes from it. */
@Composable
internal fun XpAskVideo(p: XpressPlayer, id: String, title: String, onClose: () -> Unit) {
    var q by remember { mutableStateOf("") }
    var cues by remember { mutableStateOf<List<XpCue>?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(id) { cues = XpWords.of(p, id); failed = cues == null }
    fun send() {
        val w = q.trim(); val c = cues ?: return; if (w.isEmpty()) return
        val said = buildString { for (x in c) { if (length > 9_000) break; append('[').append(XpWords.clock(x.start)).append("] ").append(x.text).append('\n') } }
        FriendCall.place = "xpress"
        VoiceAskBus.pending.value = "Answer only from what is said in this video (\"$title\"). If it isn't said there, say so. Give the time when it helps.\nWhat is said:\n$said\nMy question: $w"
        onClose()
    }
    SurfAsk("Ask the video", if (failed) "The words of this video didn't load. Try again later." else "${if (Friend.june()) "June" else "Aiden"} answers from what is said in it.", onClose) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Color(0x1FFFFFFF)).padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).padding(vertical = 8.dp)) {
                if (q.isEmpty()) Text("What do you want to know?", color = Color(0x80FFFFFF), fontSize = 16.sp)
                BasicTextField(q, { q = it.take(300) }, textStyle = TextStyle(color = Color.White, fontSize = 16.sp), cursorBrush = SolidColor(Color.White), modifier = Modifier.fillMaxWidth())
            }
            Text("Ask", Modifier.clip(RoundedCornerShape(18.dp)).background(if (q.isNotBlank() && cues != null) Color.White else Color(0x33FFFFFF)).press(0.95f) { send() }.padding(horizontal = 16.dp, vertical = 9.dp), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = if (q.isNotBlank() && cues != null) Color(0xFF17121F) else Color.White)
        }
    }
}

/** Quiet hours: from [start] to [end] (minutes of the day, 10 PM to 7 AM unless changed) Shorts stop. */
internal object XpQuiet {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("extras", 0)
    fun start(ctx: Context) = prefs(ctx).getInt("quiet_s", 22 * 60)
    fun end(ctx: Context) = prefs(ctx).getInt("quiet_e", 7 * 60)
    fun set(ctx: Context, s: Int, e: Int) { prefs(ctx).edit().putInt("quiet_s", s).putInt("quiet_e", e).apply(); Extras.changed.value++ }
    fun now(ctx: Context): Boolean {
        if (!Extras.on(ctx, "quiet")) return false
        val c = Calendar.getInstance(); val m = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE); val s = start(ctx); val e = end(ctx)
        return if (s <= e) m in s until e else m >= s || m < e
    }
    fun label(m: Int): String { val h = m / 60; return "%d:%02d %s".format(if (h % 12 == 0) 12 else h % 12, m % 60, if (h < 12) "AM" else "PM") }
}

/** Learn offline: a playlist's videos saved on the phone (video and sound, at the quality chosen), played from there. */
@androidx.annotation.OptIn(UnstableApi::class)
internal object XpOffline {
    data class Kept(val id: String, val title: String, val channel: String, val thumb: String)
    val busy = MutableStateFlow<String?>(null)
    val tick = MutableStateFlow(0)
    private fun dir(ctx: Context) = File(ctx.filesDir, "xp-offline").apply { mkdirs() }
    private fun v(ctx: Context, id: String) = File(dir(ctx), "$id.v.mp4")
    private fun a(ctx: Context, id: String) = File(dir(ctx), "$id.a.m4a")
    private fun meta(ctx: Context, id: String) = File(dir(ctx), "$id.txt")
    fun has(ctx: Context, id: String) = v(ctx, id).isFile && meta(ctx, id).isFile
    fun all(ctx: Context): List<Kept> = dir(ctx).listFiles { f -> f.name.endsWith(".txt") }?.sortedByDescending { it.lastModified() }?.mapNotNull { f ->
        val l = runCatching { f.readLines() }.getOrNull() ?: return@mapNotNull null; if (l.size < 4) null else Kept(l[0], l[1], l[2], l[3]) }.orEmpty()
    fun drop(ctx: Context, id: String) { v(ctx, id).delete(); a(ctx, id).delete(); meta(ctx, id).delete(); tick.value++ }
    fun source(ctx: Context, id: String): MediaSource? {
        if (!has(ctx, id)) return null
        val f = ProgressiveMediaSource.Factory(DefaultDataSource.Factory(ctx))
        val video = f.createMediaSource(MediaItem.fromUri(android.net.Uri.fromFile(v(ctx, id))))
        return if (a(ctx, id).isFile) MergingMediaSource(video, f.createMediaSource(MediaItem.fromUri(android.net.Uri.fromFile(a(ctx, id))))) else video
    }
    /** Saves the videos one after the other. Returns how many are on the phone afterwards. */
    suspend fun save(ctx: Context, list: List<XpItem>): Int = withContext(Dispatchers.IO) {
        var n = 0
        for ((i, it) in list.take(25).withIndex()) {
            if (has(ctx, it.id)) { n++; continue }
            busy.value = "Saving ${i + 1} of ${list.size.coerceAtMost(25)}"
            val src = runCatching { YtDirect.resolve(it.id) }.getOrNull()
            if (src == null || src.hls) continue
            val ok = fetch(src.video, File(v(ctx, it.id).path + ".part"), src.ua) && (src.audio == null || fetch(src.audio, File(a(ctx, it.id).path + ".part"), src.ua))
            if (!ok) { File(v(ctx, it.id).path + ".part").delete(); File(a(ctx, it.id).path + ".part").delete(); continue }
            File(v(ctx, it.id).path + ".part").renameTo(v(ctx, it.id)); if (src.audio != null) File(a(ctx, it.id).path + ".part").renameTo(a(ctx, it.id))
            meta(ctx, it.id).writeText(listOf(it.id, it.title, it.channel, it.thumb).joinToString("\n") { s -> s.replace('\n', ' ') })
            n++; tick.value++
        }
        busy.value = null; ActLog.add("XPRESS", "learn offline: $n of ${list.size.coerceAtMost(25)} saved"); n
    }
    /** YouTube's links are read in 10 MB pieces (one long read gets slowed or cut). */
    private fun fetch(url: String, out: File, ua: String): Boolean = runCatching {
        val piece = 10L * 1024 * 1024; var at = 0L
        out.outputStream().use { o ->
            while (true) {
                val u = if ("googlevideo.com" in url) "$url&range=$at-${at + piece - 1}" else url
                val got = YtDirect.http.newCall(Request.Builder().url(u).header("User-Agent", ua).build()).execute().use { r ->
                    if (!r.isSuccessful) return@runCatching false
                    r.body!!.byteStream().use { it.copyTo(o) }
                }
                at += got
                if ("googlevideo.com" !in url || got < piece) break
                if (at > 1_500L * 1024 * 1024) return@runCatching false
            }
        }
        at > 0
    }.getOrDefault(false)
}
