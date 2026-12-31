package com.example.streamnest

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.delay
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private val MpBg = Color(0xFF030303)
private val MpCardBg = Color(0xFF1D1D1D)
private val MpSub = Color(0xFFAAAAAA)
// Same red as the Elegant look. Fixed here so this page does not depend on the Look type.
private val MpRed = Color(0xFFE50914)

private data class MpWeekDay(val label: String, val ms: Long)

private data class MpSummary(
    val total: String,
    val finished: Int,
    val liked: Int,
    val streak: Int,
    val week: List<MpWeekDay>,
    val weekMs: Long,
    val topSong: MusicSongStat?,
    val topArtist: Pair<String, Long>?,
    val chips: List<String>,
    val since: Long,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MusicProfilePage(vm: AppViewModel, profileName: String, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val profile by vm.current.collectAsStateWithLifecycle()
    val pid = profile?.id ?: "p1"
    val name = profile?.name ?: profileName

    val data by MusicStats.data.collectAsStateWithLifecycle()
    val liked = remember(pid) { likedCount() }
    val s = remember(data, liked) { summarize(data, liked) }
    val maxMs = (s.week.maxOfOrNull { it.ms } ?: 0L).coerceAtLeast(10 * 60_000L)

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .background(MpBg)
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
        ) {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) {
                    Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = Color.White)
                }
                Text("Profile", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }

            // Header: picture, name, taste chips
            MpCard(Modifier.padding(top = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ProfileAvatar(vm, profile, 84.dp, animate = true)
                    Column(Modifier.padding(start = 16.dp)) {
                        Text(name, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            if (s.since > 0L) "Counting since " + DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(s.since))
                            else "Stats start with your next song",
                            color = MpSub, fontSize = 12.sp,
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    s.chips.forEach { c ->
                        Text(
                            c, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.clip(RoundedCornerShape(50)).background(Color(0x1AFFFFFF)).padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
            }

            // Tiles
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MpTile(s.total, "Time listened", Modifier.weight(1f))
                MpTile("${s.finished}", "Songs finished", Modifier.weight(1f))
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MpTile("${s.liked}", "Songs liked", Modifier.weight(1f))
                MpTile(if (s.streak == 1) "1 day" else "${s.streak} days", "Listening streak", Modifier.weight(1f))
            }

            // Your week
            Spacer(Modifier.height(12.dp))
            MpCard {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Your week", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text(mpTime(s.weekMs), color = MpSub, fontSize = 13.sp)
                }
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth().height(150.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    s.week.forEachIndexed { i, d -> MpBar(d, maxMs, today = i == s.week.lastIndex) }
                }
                Text("Minutes per day", color = MpSub, fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp))
            }

            // Most played
            Spacer(Modifier.height(12.dp))
            MpCard {
                Text("Most played song", color = MpSub, fontSize = 12.sp)
                val song = s.topSong
                if (song == null) {
                    Text("Nothing yet. Play something.", color = Color.White, fontSize = 16.sp, modifier = Modifier.padding(top = 4.dp))
                } else {
                    Text(song.title.ifBlank { "Unknown song" }, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                    Text(
                        listOf(song.artist, mpTime(song.ms), if (song.finished > 0) "finished ${song.finished}×" else "").filter { it.isNotBlank() }.joinToString(" · "),
                        color = MpSub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(16.dp))
                Text("Most played artist", color = MpSub, fontSize = 12.sp)
                val artist = s.topArtist
                if (artist == null) {
                    Text("Nothing yet.", color = Color.White, fontSize = 16.sp, modifier = Modifier.padding(top = 4.dp))
                } else {
                    Text(artist.first, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                    Text(mpTime(artist.second), color = MpSub, fontSize = 13.sp)
                }
            }

            if (Feature.musicOrbit) {
                Spacer(Modifier.height(12.dp))
                MusicAccountSettings(pid)
                if (Feature.musicLook2) { Spacer(Modifier.height(12.dp)); MusicLookCard() }
            }

            // Share
            Spacer(Modifier.height(16.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MpRed)
                    .clickable {
                        MusicLog.add("Profile: share my week tapped (profile $pid)")
                        scope.launch {
                            val bmp = withContext(Dispatchers.Default) { weekCard(name, s) }
                            shareWeekCard(ctx, bmp, "My week on ${Brand.NAME} Music: ${s.total} listened")
                        }
                    }
                    .padding(vertical = 14.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.Share, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                Text("Share my week", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp))
            }

            Text(
                "Stats count what you play in ${Brand.NAME} Music on this phone, from the day counting started. Taste chips are guesses from song titles, artists and the hours you listen.",
                color = MpSub, fontSize = 11.sp, modifier = Modifier.padding(top = 14.dp),
            )
        }
    }
}

@Composable
private fun MpCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(MpCardBg)
            .border(1.dp, Color(0x14FFFFFF), RoundedCornerShape(22.dp))
            .padding(16.dp),
        content = content,
    )
}

@Composable
private fun MpTile(value: String, label: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF12151C))
            .border(1.dp, Color(0xFF262A34), RoundedCornerShape(16.dp))
            .padding(14.dp),
    ) {
        Text(value, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
        Spacer(Modifier.height(2.dp))
        Text(label, color = MpSub, fontSize = 12.sp)
    }
}

@Composable
private fun RowScope.MpBar(day: MpWeekDay, maxMs: Long, today: Boolean) {
    val frac by animateFloatAsState(
        if (maxMs <= 0L) 0f else (day.ms.toFloat() / maxMs).coerceIn(0f, 1f),
        tween(600), label = "weekBar",
    )
    Column(
        Modifier.weight(1f).fillMaxHeight(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Bottom,
    ) {
        Text(
            if (day.ms >= 60_000L) "${day.ms / 60_000L}" else " ",
            color = if (today) Color.White else MpSub, fontSize = 10.sp, maxLines = 1,
        )
        Spacer(Modifier.height(4.dp))
        Box(
            Modifier
                .width(24.dp)
                .height(maxOf(4.dp, 96.dp * frac))
                .clip(RoundedCornerShape(8.dp))
                .background(if (today) MpRed else Color(0x40FFFFFF)),
        )
        Spacer(Modifier.height(4.dp))
        Text(day.label, color = if (today) Color.White else MpSub, fontSize = 11.sp, fontWeight = if (today) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
    }
}

// ───────────────────────── numbers ─────────────────────────

/** Songs liked comes from the profile's library, not from the stats file. */
private fun likedCount(): Int = MusicLibraryStore.active().liked.size

private fun mpTime(ms: Long): String {
    val m = ms / 60_000L
    return if (m < 60) "$m min" else "${m / 60}h ${m % 60}m"
}

private fun summarize(d: MusicStatsData, liked: Int): MpSummary {
    val fmt = SimpleDateFormat("EEE", Locale.getDefault())
    val week = (6 downTo 0).map { back ->
        val c = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -back) }
        MpWeekDay(fmt.format(c.time).take(3), d.dayMs[MusicStats.key(c)] ?: 0L)
    }
    // Streak: days in a row with at least a minute of music. Today may still be empty.
    fun has(c: Calendar) = (d.dayMs[MusicStats.key(c)] ?: 0L) >= 60_000L
    val c = Calendar.getInstance()
    if (!has(c)) c.add(Calendar.DAY_OF_YEAR, -1)
    var streak = 0
    while (has(c) && streak < 400) { streak++; c.add(Calendar.DAY_OF_YEAR, -1) }

    return MpSummary(
        total = mpTime(d.totalMs),
        finished = d.finished,
        liked = liked,
        streak = streak,
        week = week,
        weekMs = week.sumOf { it.ms },
        topSong = d.songs.values.filter { it.ms > 0L }.maxByOrNull { it.ms },
        topArtist = d.artists.entries.maxByOrNull { it.value }?.let { it.key to it.value },
        chips = chipsFor(d),
        since = d.since,
    )
}

private val MoodWords = listOf(
    "Punjabi fan" to listOf("punjabi", "jatt", "jatti", "sidhu", "diljit", "dhillon", "aujla", "kudi", "munda"),
    "Romantic" to listOf("love", "pyar", "ishq", "mohabbat", "romantic", "dil"),
    "Sad songs" to listOf("sad", "bewafa", "judai", "broken", "alone", "tanha"),
    "Party mode" to listOf("party", "remix", "bass", "dance", "dj "),
    "Chill" to listOf("lofi", "lo-fi", "chill", "slowed", "relax", "sleep"),
)

private fun chipsFor(d: MusicStatsData): List<String> {
    val total = d.totalMs
    if (total < 10 * 60_000L) return listOf("New here")
    val out = mutableListOf<String>()
    fun share(hours: List<Int>): Float {
        var sum = 0L
        for (h in hours) sum += d.hourMs.getOrElse(h) { 0L }
        return sum.toFloat() / total
    }
    if (share(listOf(23, 0, 1, 2, 3)) >= 0.25f) out += "Night owl"
    if (share(listOf(5, 6, 7, 8)) >= 0.30f) out += "Early bird"
    if (share(listOf(18, 19, 20, 21, 22)) >= 0.45f) out += "Evening listener"
    d.artists.maxByOrNull { it.value }?.let {
        if (total >= 30 * 60_000L && it.value.toFloat() / total >= 0.25f) out += "${it.key.take(18)} fan"
    }
    MoodWords.map { (label, words) ->
        var w = 0L
        for (song in d.songs.values) {
            val t = (song.title + " " + song.artist).lowercase()
            if (words.any { t.contains(it) }) w += song.ms
        }
        label to w
    }.filter { it.second.toFloat() / total >= 0.20f }
        .sortedByDescending { it.second }.take(2).forEach { out += it.first }
    if (d.songs.values.any { it.finished >= 5 }) out += "On repeat"
    if (d.dayMs.values.any { it >= 3 * 3_600_000L }) out += "Marathon listener"
    return out.ifEmpty { listOf("Getting started") }.take(6)
}

// ───────────────────────── share card ─────────────────────────

private fun String.cut(n: Int) = if (length <= n) this else take(n - 1) + "…"

private fun weekCard(name: String, s: MpSummary): Bitmap {
    val w = 1080
    val h = 1350
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), 0xFF2A0A10.toInt(), 0xFF030303.toInt(), Shader.TileMode.CLAMP)
    c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
    p.shader = null

    fun text(str: String, x: Float, y: Float, size: Float, color: Int, bold: Boolean = false, align: Paint.Align = Paint.Align.LEFT) {
        p.color = color
        p.textSize = size
        p.isFakeBoldText = bold
        p.textAlign = align
        c.drawText(str, x, y, p)
    }

    val white = 0xFFFFFFFF.toInt()
    val grey = 0xFFAAAAAA.toInt()
    val red = 0xFFE50914.toInt()

    text("${Brand.NAME} Music", 90f, 130f, 40f, red, bold = true)
    text("${name.cut(16)}'s week", 90f, 250f, 84f, white, bold = true)
    text("${s.weekMs.let { mpTime(it) }} listened", 90f, 330f, 52f, grey)

    val baseline = 930f
    val maxH = 380f
    val maxMs = (s.week.maxOfOrNull { it.ms } ?: 0L).coerceAtLeast(10 * 60_000L)
    s.week.forEachIndexed { i, d ->
        val left = 90f + i * 135f
        val bh = maxOf(10f, maxH * (d.ms.toFloat() / maxMs))
        val today = i == s.week.lastIndex
        p.color = if (today) red else 0x40FFFFFF
        c.drawRoundRect(RectF(left, baseline - bh, left + 90f, baseline), 20f, 20f, p)
        if (d.ms >= 60_000L) text("${d.ms / 60_000L}m", left + 45f, baseline - bh - 16f, 30f, if (today) white else grey, align = Paint.Align.CENTER)
        text(d.label, left + 45f, baseline + 52f, 32f, if (today) white else grey, bold = today, align = Paint.Align.CENTER)
    }

    text("Most played song", 90f, 1085f, 34f, grey)
    text((s.topSong?.title?.ifBlank { null } ?: "-").cut(30), 90f, 1145f, 50f, white, bold = true)
    text("Most played artist", 90f, 1215f, 34f, grey)
    text((s.topArtist?.first ?: "-").cut(30), 90f, 1275f, 50f, white, bold = true)
    return bmp
}

/**
 * Saves the card in Pictures/Xstream (Android 10+, no permission needed) and opens the share sheet.
 * Below Android 10 it shares the text only.
 */
private suspend fun shareWeekCard(ctx: Context, bmp: Bitmap, caption: String) {
    val uri: Uri? = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < 29) return@withContext null
        runCatching {
            val cv = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "appx-week-${System.currentTimeMillis()}.png")
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/${Brand.NAME}")
            }
            val u = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv)
            if (u != null) ctx.contentResolver.openOutputStream(u)?.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            u
        }.onFailure { MusicLog.add("Profile: could not save the week card (${it.message})") }.getOrNull()
    }
    val send = Intent(Intent.ACTION_SEND).apply {
        putExtra(Intent.EXTRA_TEXT, caption)
        if (uri != null) {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } else {
            type = "text/plain"
        }
    }
    MusicLog.add(if (uri != null) "Profile: sharing the week card as a picture" else "Profile: sharing the week as text (no picture on this Android version)")
    ctx.startActivity(Intent.createChooser(send, "Share my week").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

// ───────────────────────── Surf UI: You as a tab ─────────────────────────

/** You, as a page under the bar: your card, your year as a story, the numbers, the week, account and look. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SurfYouTab(vm: AppViewModel, profileName: String) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val profile by vm.current.collectAsStateWithLifecycle()
    val now by MusicPlayer.now.collectAsStateWithLifecycle()
    val pid = profile?.id ?: "p1"; val name = profile?.name ?: profileName
    val data by MusicStats.data.collectAsStateWithLifecycle()
    val liked = remember(pid) { likedCount() }
    val s = remember(data, liked) { summarize(data, liked) }
    val scroll = rememberScrollState()
    Box(Modifier.fillMaxSize().background(Color(0xFF0A080B))) {
        Box(Modifier.fillMaxWidth().height(460.dp).graphicsLayer { translationY = -scroll.value * 0.45f; alpha = (0.8f - scroll.value / 1500f).coerceIn(0f, 1f) }) {
            SurfMelt(now.track?.artworkURL ?: s.topSong?.thumb); Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(0f to Color(0x59000000), 1f to Color(0xFF0A080B))))
        }
        Column(Modifier.fillMaxSize().verticalScroll(scroll).statusBarsPadding().padding(horizontal = 16.dp).padding(bottom = 24.dp + LocalBarSpace.current)) {
            Text("You", Modifier.padding(top = 10.dp, bottom = 12.dp), fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Color.White, letterSpacing = (-0.7).sp)
            // The card leans to the finger and sways a little by itself.
            val rx = remember { androidx.compose.animation.core.Animatable(0f) }; val ry = remember { androidx.compose.animation.core.Animatable(0f) }
            val sway by androidx.compose.animation.core.rememberInfiniteTransition(label = "id").animateFloat(0f, 6.2832f, androidx.compose.animation.core.infiniteRepeatable(tween(8_000, easing = androidx.compose.animation.core.LinearEasing)), label = "sway")
            val shape = RoundedCornerShape(30.dp)
            Box(Modifier.fillMaxWidth().height(196.dp).pointerInput(Unit) {
                awaitEachGesture {
                    val d = awaitFirstDown(requireUnconsumed = false)
                    fun lean(x: Float, y: Float) { scope.launch { ry.animateTo(((x / size.width) - 0.5f) * 22f, surfSpring(0.3f, 0.8f)) }; scope.launch { rx.animateTo((0.5f - y / size.height) * 16f, surfSpring(0.3f, 0.8f)) } }
                    lean(d.position.x, d.position.y)
                    while (true) { val c = awaitPointerEvent().changes.firstOrNull { it.id == d.id } ?: break; if (!c.pressed) break; lean(c.position.x, c.position.y) }
                    scope.launch { ry.animateTo(0f, surfSpring(0.6f, 0.5f)) }; scope.launch { rx.animateTo(0f, surfSpring(0.6f, 0.5f)) }
                }
            }.graphicsLayer { rotationX = rx.value + kotlin.math.sin(sway) * 1.6f; rotationY = ry.value + kotlin.math.cos(sway) * 2.4f; cameraDistance = 14f * density }.clip(shape)
                .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFF5B1220), Color(0xFF1B1016), Color(0xFF241631)))).border(1.dp, androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0x80FFFFFF), Color(0x14FFFFFF), Color(0x40FFFFFF))), shape)) {
                // A band of light that moves with the tilt.
                Box(Modifier.fillMaxSize().graphicsLayer { translationX = (ry.value + kotlin.math.cos(sway) * 2.4f) / 12f * size.width }.background(androidx.compose.ui.graphics.Brush.linearGradient(0.36f to Color.Transparent, 0.5f to Color(0x24FFFFFF), 0.64f to Color.Transparent)))
                Column(Modifier.fillMaxSize().padding(20.dp), Arrangement.SpaceBetween) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ProfileAvatar(vm, profile, 66.dp, animate = true)
                        Column(Modifier.weight(1f).padding(start = 14.dp)) {
                            Text(name, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(if (s.since > 0L) "Listening since " + DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(s.since)) else "Starts with your next song", fontSize = 12.5.sp, color = Color(0xB3FFFFFF))
                        }
                        XMusicMark(30.dp)
                    }
                    Row(verticalAlignment = Alignment.Bottom) {
                        Column(Modifier.weight(1f)) { Text(s.total, fontSize = 32.sp, fontWeight = FontWeight.ExtraBold, color = Color.White, letterSpacing = (-1).sp); Text("listened", fontSize = 12.5.sp, color = Color(0xB3FFFFFF)) }
                        Text(s.chips.firstOrNull().orEmpty(), Modifier.clip(RoundedCornerShape(50)).background(Color(0x26FFFFFF)).padding(horizontal = 13.dp, vertical = 7.dp), fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    }
                }
            }
            FlowRow(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                s.chips.drop(1).forEach { c -> Text(c, Modifier.clip(RoundedCornerShape(50)).background(Color(0x1AFFFFFF)).padding(horizontal = 13.dp, vertical = 7.dp), color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.Bold) }
            }
            SurfStory(s)
            Row(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf("${s.finished}" to "finished", "${s.liked}" to "liked", (if (s.streak == 1) "1 day" else "${s.streak} days") to "in a row").forEach { (v, l) ->
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(22.dp)).background(Color(0x17FFFFFF)).border(1.dp, Color(0x14FFFFFF), RoundedCornerShape(22.dp)).padding(14.dp)) { Text(v, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold, color = Color.White, maxLines = 1); Text(l, fontSize = 12.sp, color = Color(0xB3FFFFFF)) }
                }
            }
            Spacer(Modifier.height(12.dp))
            MpCard {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Your week", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f)); Text(mpTime(s.weekMs), color = MpSub, fontSize = 13.sp)
                }
                Spacer(Modifier.height(12.dp))
                val most = (s.week.maxOfOrNull { it.ms } ?: 0L).coerceAtLeast(10 * 60_000L)
                Row(Modifier.fillMaxWidth().height(150.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) { s.week.forEachIndexed { i, d -> MpBar(d, most, today = i == s.week.lastIndex) } }
                Row(Modifier.padding(top = 14.dp).press(0.95f) {
                    MusicLog.add("Profile: share my week tapped (profile $pid)")
                    scope.launch { val bmp = withContext(Dispatchers.Default) { weekCard(name, s) }; shareWeekCard(ctx, bmp, "My week on ${Brand.NAME} Music: ${s.total} listened") }
                }.clip(RoundedCornerShape(50)).background(Color.White).padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Share, null, Modifier.size(18.dp), tint = Color.Black); Text("Share my week", Modifier.padding(start = 8.dp), fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = Color.Black)
                }
            }
            Text("On your home screen", Modifier.padding(top = 24.dp, bottom = 12.dp), fontSize = 21.sp, fontWeight = FontWeight.Bold, color = Color.White, letterSpacing = (-0.4).sp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf(Triple("Player", "Posters, lyrics, power button") { MusicWidget.pin(ctx) }, Triple("Clear player", "No background, slide the posters") { SurfClear.pin(ctx) }, Triple("Recommended", "Songs for you, opens wide") { SurfRecs.pin(ctx) }).forEach { (n, u, go) ->
                    Column(Modifier.weight(1f).press(0.95f, go).clip(RoundedCornerShape(22.dp)).background(Color(0x17FFFFFF)).border(1.dp, Color(0x14FFFFFF), RoundedCornerShape(22.dp)).padding(15.dp)) {
                        Text(n, fontSize = 15.5.sp, fontWeight = FontWeight.Bold, color = Color.White); Text(u, Modifier.padding(top = 2.dp), fontSize = 12.sp, lineHeight = 16.sp, color = Color(0xB3FFFFFF))
                        Text("Add widget", Modifier.padding(top = 10.dp), maxLines = 1, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color(0xFFFF8A80))
                    }
                }
            }
            if (Feature.musicOrbit) {
                Spacer(Modifier.height(12.dp)); MusicAccountSettings(pid)
                if (Feature.musicLook2) { Spacer(Modifier.height(12.dp)); MusicLookCard() }
            }
        }
    }
}

/** This year, one page after another: they turn by themselves until you touch them. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun SurfStory(s: MpSummary) {
    val year = Calendar.getInstance().get(Calendar.YEAR)
    class Page(val small: String, val big: String, val under: String, val art: String?, val a: Color)
    val pages = remember(s) { buildList {
        add(Page("Your $year", s.total, "of music so far", s.topSong?.thumb, Color(0xFFB3261E)))
        s.topSong?.let { add(Page("Your song", it.title.ifBlank { "Unknown song" }, listOf(it.artist, mpTime(it.ms)).filter(String::isNotBlank).joinToString(" · "), it.thumb, Color(0xFF6A3FC4))) }
        s.topArtist?.let { add(Page("Your artist", it.first, mpTime(it.second) + " together", s.topSong?.takeIf { t -> t.artist.contains(it.first) }?.thumb, Color(0xFF1C63C7))) }
        if (s.streak > 1) add(Page("In a row", "${s.streak} days", "with music every day", null, Color(0xFF1F8A4C)))
        if (s.finished > 0) add(Page("To the very end", "${s.finished} songs", "heard from start to finish", null, Color(0xFFC96A12)))
    } }
    val pager = androidx.compose.foundation.pager.rememberPagerState { pages.size }
    val held by pager.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(held, pages.size) { if (!held && pages.size > 1) while (true) { delay(4_500); pager.animateScrollToPage((pager.currentPage + 1) % pages.size, animationSpec = surfSpring(0.7f, 0.9f)) } }
    Text("Your $year", Modifier.padding(top = 24.dp, bottom = 12.dp), fontSize = 21.sp, fontWeight = FontWeight.Bold, color = Color.White, letterSpacing = (-0.4).sp)
    androidx.compose.foundation.pager.HorizontalPager(pager, pageSpacing = 12.dp) { i ->
        val p = pages[i]
        Box(Modifier.graphicsLayer { val o = (pager.currentPage - i + pager.currentPageOffsetFraction).coerceIn(-1f, 1f); rotationY = o * 24f; cameraDistance = 14f * density; val k = 1f - 0.07f * kotlin.math.abs(o); scaleX = k; scaleY = k }.fillMaxWidth().height(230.dp).clip(RoundedCornerShape(30.dp))
            .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(p.a, androidx.compose.ui.graphics.lerp(p.a, Color.Black, 0.72f))))) {
            if (!p.art.isNullOrBlank()) SurfCover(p.art, null, "", p.a, Modifier.align(Alignment.CenterEnd).padding(end = 18.dp).graphicsLayer { val o = pager.currentPage - i + pager.currentPageOffsetFraction; translationX = -o * 90.dp.toPx(); rotationZ = 8f + o * 14f }.size(132.dp).clip(RoundedCornerShape(24.dp)), px = 544)
            Column(Modifier.align(Alignment.BottomStart).padding(20.dp).fillMaxWidth(if (p.art.isNullOrBlank()) 1f else 0.6f)) {
                Text(p.small, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Color(0xD9FFFFFF))
                Text(p.big, fontSize = 32.sp, lineHeight = 36.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.9).sp, color = Color.White, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Text(p.under, Modifier.padding(top = 4.dp), fontSize = 13.5.sp, color = Color(0xCCFFFFFF), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    if (pages.size > 1) Row(Modifier.fillMaxWidth().padding(top = 10.dp), Arrangement.Center) {
        repeat(pages.size) { i -> val on by animateFloatAsState(if (i == pager.currentPage) 1f else 0f, surfSpring(0.34f, 0.8f), label = "dot"); Box(Modifier.padding(horizontal = 3.dp).height(6.dp).width((6 + 14 * on).dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.3f + 0.7f * on.coerceIn(0f, 1f)))) }
    }
}
