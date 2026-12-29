package com.example.streamnest

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Close
import androidx.compose.foundation.border
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.shadow
import androidx.compose.animation.core.animateFloat
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.io.File

/** One downloaded (or downloading) video. */
@Serializable
data class Dl(
    val dmId: Long, val key: String, val title: String, val epLabel: String? = null, val image: String? = null,
    val type: String = "movie", val metaId: String = "", val file: String = "", val quality: String = "", val at: Long = 0,
    /** The app's own downloads (dmId < 0): the file's address, to pause and resume it. */
    val url: String = "",
)

/** Live state of a download from Android's download manager. */
data class DlStatus(val done: Boolean, val failed: Boolean, val paused: Boolean, val bytes: Long, val total: Long)

/**
 * Downloads for offline viewing: the best plain video file of the title (by the Source Test ranking, your quality and
 * language) is saved by Android's download manager into the app's own folder (no storage permission needed; removed
 * with the app). Play on a downloaded title plays the file — no internet needed.
 */
object Downloads {
    private var prefs: android.content.SharedPreferences? = null
    val list = kotlinx.coroutines.flow.MutableStateFlow<List<Dl>>(emptyList())

    fun init(ctx: Context) {
        if (prefs != null) return
        prefs = ctx.applicationContext.getSharedPreferences("downloads", Context.MODE_PRIVATE)
        list.value = runCatching { Api.json.decodeFromString<List<Dl>>(prefs?.getString("all", null) ?: "[]") }.getOrDefault(emptyList())
        DlEngine.resumeAll(ctx.applicationContext, list.value)
    }

    private fun save(l: List<Dl>) {
        list.value = l
        prefs?.edit()?.putString("all", Api.json.encodeToString(l))?.apply()
    }

    private fun dm(ctx: Context) = ctx.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager

    fun status(ctx: Context, d: Dl): DlStatus = if (d.dmId < 0) DlEngine.state(ctx, d).let { DlStatus(it.done, it.failed, it.paused, it.bytes, it.total) } else runCatching {
        dm(ctx).query(DownloadManager.Query().setFilterById(d.dmId)).use { c ->
            if (!c.moveToFirst()) return@use DlStatus(File(d.file).exists(), !File(d.file).exists(), false, 0, 0)
            val st = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            val bytes = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
            val total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
            DlStatus(st == DownloadManager.STATUS_SUCCESSFUL, st == DownloadManager.STATUS_FAILED, st == DownloadManager.STATUS_PAUSED, bytes, total)
        }
    }.getOrDefault(DlStatus(false, true, false, 0, 0))

    /** The finished file of this video id, if it was downloaded. */
    fun readyFile(ctx: Context, key: String): File? {
        val d = list.value.lastOrNull { it.key == key } ?: return null
        val f = File(d.file)
        return f.takeIf { it.exists() && it.length() > 0 && status(ctx, d).done }
    }

    fun has(key: String): Boolean = list.value.any { it.key == key }

    fun remove(ctx: Context, d: Dl) {
        if (d.dmId < 0) DlEngine.cancel(ctx, d) else runCatching { dm(ctx).remove(d.dmId) }
        runCatching { File(d.file).delete() }
        save(list.value.filter { it.dmId != d.dmId })
    }

    /** Bytes used by finished downloads. */
    fun usedBytes(): Long = list.value.sumOf { runCatching { File(it.file).length() }.getOrDefault(0L) }

    /**
     * Finds the best downloadable file of [target] and starts the download. Returns a message for the user.
     * HLS / DASH playlists can't be downloaded as one file, so only plain video files are picked.
     */
    /** Movies/StreamX (visible to the gallery and file manager), else the app's own Movies folder. */
    fun publicDir(ctx: Context): File {
        if (BuildConfig.IS_TV) return ctx.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: ctx.filesDir
        val pub = runCatching { File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "${Brand.NAME}").apply { mkdirs() } }.getOrNull()
        if (pub != null && runCatching { File(pub, ".streamx-probe.mp4").let { f -> f.writeText("x"); f.delete() } }.getOrDefault(false)) return pub
        return ctx.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: ctx.filesDir
    }

    /** 0.9.77: titles whose download is being set up — a second tap waits for the first (it used to start a whole new
     *  search of every source each time: three taps = three searches at once). */
    private val starting = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    suspend fun start(vm: AppViewModel, ctx: Context, meta: Meta, target: SourceTarget): String {
        init(ctx)
        if (has(target.videoId)) return "Already in your downloads"
        if (!starting.add(target.videoId)) return "Already getting this download ready…"
        try { return startOnce(vm, ctx, meta, target) } finally { starting.remove(target.videoId) }
    }
    private suspend fun startOnce(vm: AppViewModel, ctx: Context, meta: Meta, target: SourceTarget): String {
        val all = runCatching { vm.allStreams(meta.type, target.videoId) }.getOrDefault(emptyList())
        if (all.isEmpty()) return "No streams found to download"
        val level = vm.playerPref("quality").ifEmpty { vm.texts.value["qsQuality"] ?: "auto" }
        val cands = vm.rankedCandidates(all, level, quickOnly = false)
            .filter { s -> s.stream.url?.let { u -> u.startsWith("http") && !isPlaylistLink(s, u) } == true }
            .take(8)
        for (s in cands) {
            val url = s.stream.url ?: continue
            val pr = StreamCache.probe(url)
            if (!pr.ok || pr.size <= 0 || pr.type?.startsWith("text/html", true) == true) continue
            val ext = (s.stream.behaviorHints?.filename ?: url.substringBefore('?')).substringAfterLast('.', "mkv").lowercase()
                .takeIf { it in setOf("mkv", "mp4", "avi", "webm", "mov", "m4v", "ts") } ?: "mkv"
            val name = (target.title + (target.epLabel?.let { " $it" } ?: "")).replace(Regex("[^A-Za-z0-9 ._-]"), "").trim().take(60)
                .ifBlank { "video" } + "-" + System.currentTimeMillis() % 100000 + "." + ext
            // The app downloads it itself (pause / resume / speed); the old system downloads keep working as before.
            StreamHeaders.remember(s)
            // 0.9.73 (from Xstream): phones save to Movies/StreamX (shows in the gallery and file manager); the app's own
            // folder only if that can't be written. TV keeps the app's folder.
            val file = File(publicDir(ctx), name).absolutePath
            val d = Dl(-System.currentTimeMillis(), target.videoId, target.title, target.epLabel, target.image ?: meta.poster, meta.type, meta.id, file,
                Prepare.qualityName(s.resolution()), System.currentTimeMillis(), url = url)
            save(list.value + d)
            DlEngine.start(ctx, d)
            return "Downloading ${Prepare.qualityName(s.resolution())} · ${"%.1f".format(pr.size / 1_073_741_824.0)} GB — check Downloads (the ↓ button on Home)"
        }
        return "No downloadable file found (only streaming playlists or the servers refused)"
    }
}

/** My Space › Downloads: progress, play offline, delete. */
@Composable
fun DownloadsSection(onPlay: (Screen.Player) -> Unit) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { Downloads.init(ctx) }
    val items by Downloads.list.collectAsState()
    if (items.isEmpty()) {
        // No downloads here: still let this phone join a friend's offline Watch together.
        var join0 by remember { mutableStateOf(false) }
        Text("Watch together nearby · Join", Modifier.padding(horizontal = 16.dp, vertical = 14.dp).clip(RoundedCornerShape(14.dp)).background(Color(0x22FFFFFF))
            .clickable { join0 = true }.padding(horizontal = 12.dp, vertical = 7.dp), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        if (join0) OfflineJoinSheet(onClose = { join0 = false }, onJoined = { url, title ->
            join0 = false
            onPlay(Screen.Player(title, url, emptyList(), source = "Watch together (offline)", addon = "Nearby"))
        })
        return
    }
    var tick by remember { mutableIntStateOf(0) }
    var joining by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf<Dl?>(null) }   // 0.9.39: a tap on the bin asks first
    LaunchedEffect(Unit) { while (true) { delay(1000); tick++ } }
    asking?.let { d ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { asking = null },
            title = { Text("Delete ${d.title}${d.epLabel?.let { " $it" } ?: ""}?") },
            text = { Text("You'll need to download it again to watch offline.") },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { asking = null; Downloads.remove(ctx, d); Snack.show("Download deleted") }) { Text("Delete", color = Color(0xFFFF6B73)) } },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { asking = null }) { Text("Keep it") } },
        )
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 22.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Downloads", Modifier.weight(1f), fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Text("Join nearby", Modifier.padding(end = 12.dp).clip(RoundedCornerShape(14.dp)).background(Color(0x22FFFFFF)).clickable { joining = true }
                .padding(horizontal = 10.dp, vertical = 5.dp), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Text("%.1f GB".format(Downloads.usedBytes() / 1_073_741_824.0), fontSize = 13.sp, color = Color(0xFF9AA3B5))
        }
        if (joining) OfflineJoinSheet(onClose = { joining = false }, onJoined = { url, title ->
            joining = false
            onPlay(Screen.Player(title, url, emptyList(), source = "Watch together (offline)", addon = "Nearby"))
        })
        val liveNow by DlEngine.live.collectAsState()
        items.asReversed().forEach { d ->
            val st = remember(d.dmId, tick, liveNow[d.dmId]) { Downloads.status(ctx, d) }
            var details by remember(d.dmId) { mutableStateOf(false) }
            var together by remember(d.dmId) { mutableStateOf(false) }
            if (together) OfflineHostSheet(File(d.file), d.title, onClose = { together = false }, onStart = {
                together = false
                onPlay(Screen.Player(d.title + (d.epLabel?.let { "  $it" } ?: ""), Uri.fromFile(File(d.file)).toString(), emptyList(),
                    key = d.key, image = d.image, type = d.type, source = "Watch together (offline)", addon = "Downloads"))
            })
            Column(Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(14.dp)).background(glassy(Color(0xFF15161C)))) {
            Row(
                Modifier.fillMaxWidth()
                    .clickable {
                        // Finished: play it. Still downloading: open its details (size, done, speed, pause / resume).
                        if (st.done) onPlay(Screen.Player(d.title + (d.epLabel?.let { "  $it" } ?: ""), Uri.fromFile(File(d.file)).toString(), emptyList(),
                            key = d.key, image = d.image, type = d.type, source = "Downloaded · ${d.quality}", addon = "Downloads"))
                        else details = !details
                    }
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AsyncImage(d.image, null, Modifier.size(width = 52.dp, height = 74.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF22252E)), contentScale = ContentScale.Crop)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(d.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(listOfNotNull(d.epLabel, d.quality.ifBlank { null }).joinToString(" · "), fontSize = 12.sp, color = Color(0xFF9AA3B5))
                    when {
                        st.done -> Text("Ready to watch offline", fontSize = 12.sp, color = Color(0xFF7DE2B8))
                        st.failed -> Text("Failed — delete and try again", fontSize = 12.sp, color = Color(0xFFFF8A80))
                        else -> {
                            val f = if (st.total > 0) st.bytes.toFloat() / st.total else 0f
                            Text((if (st.paused) (if (d.dmId < 0) "Paused · " else "Waiting for network · ") else "Downloading · ") + "${(f * 100).toInt()}%" +
                                (if (st.total > 0) " of %.1f GB".format(st.total / 1_073_741_824.0) else ""), fontSize = 12.sp, color = Color(0xFF9AA3B5))
                            LinearProgressIndicator(progress = { f }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp).height(3.dp).clip(RoundedCornerShape(2.dp)))
                        }
                    }
                }
                if (st.done) Box(Modifier.padding(end = 8.dp).size(40.dp).clip(CircleShape).background(Color(0x22FFFFFF)).clickable { together = true }, Alignment.Center) {
                    Icon(Icons.Default.Groups, "Watch together offline", Modifier.size(21.dp))
                }
                if (st.done) Box(Modifier.size(40.dp).clip(CircleShape).background(Color(0x22FFFFFF)), Alignment.Center) {
                    Icon(Icons.Default.PlayArrow, "Play", Modifier.size(22.dp))
                }
                Box(Modifier.padding(start = 8.dp).size(40.dp).clip(CircleShape).clickable { asking = d }, Alignment.Center) {
                    Icon(Icons.Default.Delete, "Delete download", Modifier.size(20.dp), tint = Color(0xFFB6BDCC))
                }
            }
            if (details && !st.done) {
                val lv = liveNow[d.dmId]
                val speed = lv?.speed ?: 0L
                val left = if (speed > 0 && st.total > 0) (st.total - st.bytes) / speed else -1L
                Column(Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        @Composable fun kv(k: String, v: String, m: Modifier) = Column(m.clip(RoundedCornerShape(10.dp)).background(Color(0x0FFFFFFF)).padding(8.dp)) {
                            Text(k.uppercase(), fontSize = 9.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFF9AA3B5), letterSpacing = 0.8.sp)
                            Text(v, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                        kv("File size", if (st.total > 0) "%.2f GB".format(st.total / 1_073_741_824.0) else "—", Modifier.weight(1f))
                        kv("Downloaded", "%.2f GB".format(st.bytes / 1_073_741_824.0), Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        @Composable fun kv(k: String, v: String, m: Modifier) = Column(m.clip(RoundedCornerShape(10.dp)).background(Color(0x0FFFFFFF)).padding(8.dp)) {
                            Text(k.uppercase(), fontSize = 9.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFF9AA3B5), letterSpacing = 0.8.sp)
                            Text(v, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                        kv("Speed", if (st.paused) "Paused" else fmtSpeed(speed), Modifier.weight(1f))
                        kv("Time left", if (left < 0 || st.paused) "—" else if (left >= 3600) "${left / 3600} h ${(left % 3600) / 60} min" else "${(left / 60).coerceAtLeast(1)} min", Modifier.weight(1f))
                    }
                    if (d.dmId < 0) Text(if (st.paused || st.failed) "▶  Resume" else "❚❚  Pause",
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(Color(0xFFE50914))
                            .clickable { if (st.paused || st.failed) DlEngine.start(ctx, d) else DlEngine.pause(ctx, d); tick++ }.padding(vertical = 11.dp),
                        fontSize = 14.sp, fontWeight = FontWeight.Bold, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    else Text("Started before this update: it can't be paused, it finishes by itself.", fontSize = 11.5.sp, color = Color(0xFF9AA3B5))
                }
            }
            }
        }
    }
}

/**
 * Home header: the downloads button left of the bell. While files download, a red number (how many) blinks on it.
 * Tap: your downloads, with progress, play offline and delete.
 */
@Composable
fun DownloadsButton(onPlay: (Screen.Player) -> Unit) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { Downloads.init(ctx) }
    val items by Downloads.list.collectAsState()
    var active by remember { mutableIntStateOf(0) }
    LaunchedEffect(items) {
        while (true) {
            active = items.count { d -> val st = Downloads.status(ctx, d); !st.done && !st.failed }
            if (active == 0) break
            delay(2000)
        }
    }
    var open by remember { mutableStateOf(false) }
    // The download notification was tapped: open this bubble.
    val req by DlEngine.openReq.collectAsState()
    // Surf UI: the panel grows out of the button itself and can be slid closed, like Notifications.
    val surfPanels = LocalSurfPanels.current
    val list by rememberUpdatedState(items)
    fun showIt() {
        if (surfPanels == null) { open = true; return }
        surfPanels.show("downloads") {
            Column(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 20.dp)) {
                Text("Downloads", Modifier.padding(start = 18.dp, bottom = 6.dp), fontSize = 17.sp, fontWeight = FontWeight.Bold)
                if (list.isEmpty()) Text("Nothing downloaded yet. Tap Download on a title.", Modifier.padding(horizontal = 18.dp, vertical = 10.dp), fontSize = 13.sp, color = Color(0xFFB9ABAD))
                else Column(Modifier.heightIn(max = 460.dp).verticalScroll(androidx.compose.foundation.rememberScrollState())) { DownloadsSection { p -> surfPanels.close(); onPlay(p) } }
            }
        }
    }
    LaunchedEffect(req) { if (req > 0) { showIt(); DlEngine.openReq.value = 0 } }
    val blink = androidx.compose.animation.core.rememberInfiniteTransition(label = "dl")
    val a by blink.animateFloat(1f, 0.25f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(650), androidx.compose.animation.core.RepeatMode.Reverse), label = "dlA")
    Box {
        Box(Modifier.surfSource(surfPanels, "downloads").size(42.dp).clip(CircleShape).background(Color(0x99101420)).border(1.dp, Color(0x33FFFFFF), CircleShape).clickable { showIt() }, Alignment.Center) {
            Icon(Icons.Default.Download, "Downloads", Modifier.size(21.dp), tint = Color.White)
        }
        if (active > 0) Box(Modifier.align(Alignment.TopEnd).offset(x = 3.dp, y = (-3).dp).graphicsLayer { alpha = a }
            .size(18.dp).clip(CircleShape).background(Color(0xFFE50914)).border(1.5.dp, Color.Black, CircleShape), Alignment.Center) {
            Text("$active", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.White)
        }
    }
    // A bubble under the button, like the notifications one: small when there's little in it, up to the full size.
    if (open) {
        val below = remember {
            object : androidx.compose.ui.window.PopupPositionProvider {
                override fun calculatePosition(anchorBounds: androidx.compose.ui.unit.IntRect, windowSize: androidx.compose.ui.unit.IntSize,
                    layoutDirection: androidx.compose.ui.unit.LayoutDirection, popupContentSize: androidx.compose.ui.unit.IntSize) =
                    androidx.compose.ui.unit.IntOffset((windowSize.width - popupContentSize.width - 24).coerceAtLeast(16), anchorBounds.bottom + 12)
            }
        }
        androidx.compose.ui.window.Popup(popupPositionProvider = below, onDismissRequest = { open = false }, properties = androidx.compose.ui.window.PopupProperties(focusable = true)) {
            val pop = remember { androidx.compose.animation.core.Animatable(0f) }
            LaunchedEffect(Unit) { pop.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.7f, stiffness = 420f)) }
            val shape = RoundedCornerShape(24.dp)
            Column(
                Modifier.graphicsLayer {
                    alpha = pop.value.coerceIn(0f, 1f); scaleX = 0.3f + 0.7f * pop.value; scaleY = scaleX
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.85f, 0f)
                }.widthIn(max = 340.dp).fillMaxWidth(0.88f).heightIn(max = if (items.size > 3) 480.dp else 340.dp)
                    .shadow(24.dp, shape).clip(shape).background(Color(0xF7181620))
                    .border(1.dp, androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0xB3E50914), Color(0x26E50914))), shape)
                    .padding(vertical = 10.dp),
            ) {
                if (items.isEmpty()) Text("Downloads", Modifier.padding(start = 18.dp, top = 4.dp, bottom = 4.dp), fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
                if (items.isEmpty()) Text("Nothing downloaded yet. Tap Download on a title.", Modifier.padding(horizontal = 18.dp, vertical = 10.dp), fontSize = 12.5.sp, color = Color(0xFF9AA3B5))
                else Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                    DownloadsSection { p -> open = false; onPlay(p) }
                }
            }
        }
    }
}
