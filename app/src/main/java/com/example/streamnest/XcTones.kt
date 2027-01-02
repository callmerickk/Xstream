package com.example.streamnest

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.InputStream

/*
 * 0.9.43: your own sounds in Xconnect. A ringtone per friend ("r_<uid>") or for every Xconnect call ("r_all"), a message
 * sound per chat ("m_<chat>") or for all ("m_all"). Nothing picked = the phone's own sound, which also plays when a picked
 * one is gone or broken. The sound is copied into the app, so it works offline and only you hear it.
 */
object XcTones {
    const val RING_MS = 30_000L
    const val MSG_MS = 8_000L
    private const val MAX_BYTES = 25L * 1024 * 1024
    val changed = MutableStateFlow(0)
    /** A sound another app shared to Xconnect, waiting for "whose is it?". */
    val incoming = MutableStateFlow<Picked?>(null)
    data class Picked(val file: File, val name: String, val ms: Long)

    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences("xcTones", Context.MODE_PRIVATE)
    private fun dir(ctx: Context) = File(ctx.applicationContext.filesDir, "xc-tones").apply { mkdirs() }
    private fun file(ctx: Context, key: String) = File(dir(ctx), key.filter { it.isLetterOrDigit() || it == '-' || it == '_' })
    fun length(key: String) = if (key.startsWith("r_")) RING_MS else MSG_MS

    fun has(ctx: Context, key: String) = sp(ctx).contains("n_$key")
    fun label(ctx: Context, key: String): String = sp(ctx).getString("n_$key", null)
        ?: if (key.endsWith("_all") || !has(ctx, key.take(2) + "all")) "Phone's own" else "Same as all: ${sp(ctx).getString("n_" + key.take(2) + "all", "")}"

    fun save(ctx: Context, key: String, p: Picked, start: Long) {
        val f = file(ctx, key); if (p.file != f) p.file.copyTo(f, true)
        sp(ctx).edit().putString("n_$key", p.name).putLong("s_$key", start).putLong("d_$key", p.ms).remove("q_$key").apply(); changed.value++
    }
    fun silent(ctx: Context, key: String) { file(ctx, key).delete(); sp(ctx).edit().putString("n_$key", "Silent").putBoolean("q_$key", true).apply(); changed.value++ }
    fun reset(ctx: Context, key: String) { file(ctx, key).delete(); sp(ctx).edit().remove("n_$key").remove("s_$key").remove("d_$key").remove("q_$key").apply(); changed.value++ }
    fun current(ctx: Context, key: String): Picked? = file(ctx, key).takeIf { has(ctx, key) && it.exists() }?.let { Picked(it, label(ctx, key), sp(ctx).getLong("d_$key", 0L)) }
    fun start(ctx: Context, key: String) = sp(ctx).getLong("s_$key", 0L)

    /** Starts the ringtone picked for [peer] (or for all). Null = play the phone's own. */
    fun ring(ctx: Context, peer: String): XcTonePlayer? {
        val key = listOf("r_$peer", "r_all").firstOrNull { has(ctx, it) } ?: return null
        return XcTonePlayer.play(file(ctx, key), start(ctx, key), RING_MS, AudioAttributes.USAGE_NOTIFICATION_RINGTONE, loop = true)
            .also { ActLog.add("XC", if (it != null) "own ringtone" else "own ringtone couldn't play: using the phone's") }
    }

    @Volatile private var last: XcTonePlayer? = null
    /** The sound picked for [chat] (its notification itself is quiet then). Follows silent, vibrate and Do not disturb. */
    fun message(ctx: Context, chat: String) {
        val key = listOf("m_$chat", "m_all").firstOrNull { has(ctx, it) } ?: return
        if (sp(ctx).getBoolean("q_$key", false)) return
        if ((ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager).ringerMode != AudioManager.RINGER_MODE_NORMAL) return
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.currentInterruptionFilter > NotificationManager.INTERRUPTION_FILTER_ALL) return
        if (Build.VERSION.SDK_INT >= 24 && !nm.areNotificationsEnabled()) return
        last?.stop()
        last = XcTonePlayer.play(file(ctx, key), start(ctx, key), MSG_MS, AudioAttributes.USAGE_NOTIFICATION, loop = false)
        if (last == null) runCatching { RingtoneManager.getRingtone(ctx, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))?.play() }
    }

    // ───────────── picking ─────────────

    private fun temp(ctx: Context) = File(File(ctx.cacheDir, "xc-tones").apply { mkdirs() }, "pick-${System.nanoTime()}")

    /** Copies at most [MAX_BYTES] and checks that it really is a sound. */
    private fun take(ctx: Context, name: String, i: InputStream): Picked? {
        val f = temp(ctx)
        f.parentFile?.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 3_600_000L }?.forEach { it.delete() }
        var total = 0L
        f.outputStream().use { o -> val b = ByteArray(64 * 1024); while (true) { val n = i.read(b); if (n < 0) break; total += n; if (total > MAX_BYTES) { f.delete(); return null }; o.write(b, 0, n) } }
        val ms = MediaMetadataRetriever().run {
            try { setDataSource(f.path); if (extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == null) 0L else extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L }
            catch (_: Exception) { 0L } finally { runCatching { release() } }
        }
        if (ms <= 0L) { f.delete(); return null }
        return Picked(f, name.substringBeforeLast('.').replace('_', ' ').trim().ifBlank { "My sound" }.take(40), ms)
    }

    suspend fun fromUri(ctx: Context, u: Uri, name: String? = null): Picked? = withContext(Dispatchers.IO) {
        if (u.scheme != "content" || u.authority.orEmpty().startsWith(ctx.packageName)) return@withContext null   // only another app's shared file, never a path
        runCatching {
            val n = name ?: ctx.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "My sound"
            ctx.contentResolver.openInputStream(u)?.use { take(ctx, n, it) }
        }.getOrNull()
    }

    /** Returns the sound, or why not. */
    suspend fun fromLink(ctx: Context, link: String): Pair<Picked?, String?> = withContext(Dispatchers.IO) {
        val u = link.trim()
        if (!u.startsWith("https://") && !u.startsWith("http://")) return@withContext null to "Paste a link that starts with https://"
        runCatching {
            Api.http.newCall(Request.Builder().url(u).header("User-Agent", "Mozilla/5.0").build()).execute().use { r ->
                if (!r.isSuccessful) return@use null to "The site didn't give the file (error ${r.code})"
                val b = r.body ?: return@use null to "That file is empty"
                if (b.contentLength() > MAX_BYTES) return@use null to "That file is too big (25 MB at most)"
                if (r.header("Content-Type").orEmpty().startsWith("text/")) return@use null to "That link opens a web page, not a sound. Use a link that ends in .mp3 or similar"
                val p = b.byteStream().use { take(ctx, Uri.decode(r.request.url.pathSegments.lastOrNull().orEmpty()), it) }
                p to if (p == null) "That isn't a sound this phone can play" else null
            }
        }.getOrElse { null to "Couldn't download that link" }
    }

    /** A sound shared to Xconnect from a browser or file app. */
    fun shared(a: android.app.Activity, i: Intent?) {
        if (i?.action != Intent.ACTION_SEND || i.type?.startsWith("audio/") != true) return
        val u = if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else @Suppress("DEPRECATION") (i.getParcelableExtra<android.os.Parcelable>(Intent.EXTRA_STREAM) as? Uri)
        i.removeExtra(Intent.EXTRA_STREAM); i.action = Intent.ACTION_MAIN
        val app = a.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.Main).launch {
            val p = u?.let { fromUri(app, it) }
            if (p != null) incoming.value = p else XcToast.show("Couldn't open that sound")
        }
    }
}

/** Plays one part of a sound file ([start], at most [len] long), once or in a loop. */
class XcTonePlayer private constructor(private val mp: MediaPlayer, start: Long, len: Long, loop: Boolean) {
    private var job: Job? = null
    @Volatile var playing = true; private set
    init {
        val from = start.toInt()
        mp.setOnCompletionListener { if (loop && playing) runCatching { mp.seekTo(from); mp.start() } else stop() }
        job = CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            while (isActive && playing) {
                delay(120)
                val at = runCatching { mp.currentPosition }.getOrDefault(0)
                if (at >= from + len) { if (loop) runCatching { mp.seekTo(from) } else { stop(); break } }
            }
        }
    }
    fun stop() { if (!playing) return; playing = false; job?.cancel(); runCatching { mp.stop() }; runCatching { mp.release() } }
    private val from0 = start.toInt()
    /** 0.9.84 (A): true while sound comes out (some phones end a looping player without calling back). */
    fun sounding(): Boolean = !playing || runCatching { mp.isPlaying }.getOrDefault(true)
    /** Starts it again from its start point. */
    fun again() { if (playing) runCatching { mp.seekTo(from0); mp.start() } }

    companion object {
        fun play(f: File, start: Long, len: Long, usage: Int, loop: Boolean): XcTonePlayer? {
            if (!f.exists()) return null
            val mp = MediaPlayer()
            return runCatching {
                mp.setAudioAttributes(AudioAttributes.Builder().setUsage(usage).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                mp.setDataSource(f.path); mp.prepare()
                val from = if (start in 1 until mp.duration.toLong()) start else 0L
                if (from > 0) mp.seekTo(from.toInt())
                mp.start()
                XcTonePlayer(mp, from, len, loop)
            }.getOrElse { runCatching { mp.release() }; null }
        }
    }
}

// ───────────────────────────── Screens ─────────────────────────────

/** A sheet over everything, also over the tab bar. */
@Composable
private fun Over(onGone: () -> Unit, content: @Composable ColumnScope.(close: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    fun close() { open = false }
    Dialog({ close() }, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        LaunchedEffect(Unit) { open = true }
        Box(Modifier.fillMaxSize().keyboardPad()) { XcSheet(open, { close() }, onGone) { content { close() } } }
    }
}

/** Picks the sound [key] uses. [who]: the friend or chat ("" = all). [ready]: already chosen, straight to trimming. */
@Composable
internal fun XcToneSheet(key: String, who: String, ready: XcTones.Picked?, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val uri = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val ring = key.startsWith("r_")
    var pick by remember { mutableStateOf(ready) }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    var linking by remember { mutableStateOf(false) }
    var link by remember { mutableStateOf("") }
    fun got(p: XcTones.Picked?, why: String?) { busy = false; if (p != null) { pick = p; note = null } else note = why ?: "Couldn't open that sound" }

    val phone = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val u = r.data?.let { d -> if (Build.VERSION.SDK_INT >= 33) d.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java) else @Suppress("DEPRECATION") d.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI) }
            ?: return@rememberLauncherForActivityResult
        busy = true
        scope.launch { val n = withContext(Dispatchers.IO) { runCatching { RingtoneManager.getRingtone(ctx, u)?.getTitle(ctx) }.getOrNull() }; got(XcTones.fromUri(ctx, u, n), "Couldn't read that phone sound. Try one from your files") }
    }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u ->
        if (u != null) { busy = true; scope.launch { got(XcTones.fromUri(ctx, u), "That isn't a sound this phone can play (25 MB at most)") } }
    }

    Over(onClose) { close ->
        val p = pick
        if (p != null) Trim(p, key, if (p.file == XcTones.current(ctx, key)?.file) XcTones.start(ctx, key) else 0L) { at ->
            if (at != null) { runCatching { XcTones.save(ctx, key, p, at) }.onFailure { note = "Couldn't save that sound" }; close() } else if (ready != null) close() else pick = null
        } else Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(if (ring) "Ringtone" else "Message sound", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Text((if (who.isBlank()) (if (ring) "For every Xconnect call" else "For every Xconnect chat") else if (ring) "When $who calls you on Xconnect" else "For the chat with $who") + " · now: ${XcTones.label(ctx, key)}",
                Modifier.padding(top = 2.dp, bottom = 10.dp), fontSize = 14.sp, color = XcColors.Sub)
            note?.let { Text(it, Modifier.padding(bottom = 8.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0x29E8323F)).padding(12.dp), fontSize = 14.sp, color = Color.White) }
            if (busy) Text("Getting the sound…", Modifier.padding(vertical = 10.dp), fontSize = 15.sp, color = XcColors.Accent)
            XcTones.current(ctx, key)?.let { c -> Row1(Icons.Filled.PlayArrow, "Listen or trim", c.name) { pick = c } }
            Row1(Icons.Outlined.PhoneAndroid, "Phone sounds", "The list on your phone") {
                runCatching {
                    phone.launch(Intent(RingtoneManager.ACTION_RINGTONE_PICKER).putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, if (ring) RingtoneManager.TYPE_RINGTONE else RingtoneManager.TYPE_NOTIFICATION)
                        .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false).putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, false))
                }.onFailure { note = "This phone has no sound list" }
            }
            Row1(Icons.Outlined.FolderOpen, "From your files", "Any audio file") { runCatching { files.launch("audio/*") }.onFailure { note = "No file app found" } }
            Row1(Icons.Outlined.Link, "Paste a link", "Straight to a sound file, like one ending in .mp3") { linking = !linking }
            if (linking) Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(Color(0x14FFFFFF)).padding(horizontal = 14.dp, vertical = 13.dp)) {
                    if (link.isEmpty()) Text("https://…", fontSize = 16.sp, color = XcColors.Sub)
                    BasicTextField(link, { link = it.take(2000) }, singleLine = true, textStyle = TextStyle(color = Color.White, fontSize = 16.sp), cursorBrush = SolidColor(XcColors.Accent), modifier = Modifier.fillMaxWidth())
                }
                Text("Get", Modifier.padding(start = 8.dp).clip(CircleShape).background(XcColors.Accent).clickable(enabled = !busy && link.isNotBlank()) { busy = true; note = null; scope.launch { val (s, why) = XcTones.fromLink(ctx, link); got(s, why) } }
                    .padding(horizontal = 18.dp, vertical = 12.dp), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
            Text("Free sounds online", Modifier.padding(top = 14.dp, bottom = 2.dp), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = XcColors.Accent)
            Row1(Icons.Outlined.Public, "Pixabay", "Opens in your browser") { runCatching { uri.openUri("https://pixabay.com/sound-effects/search/ringtone/") } }
            Row1(Icons.Outlined.Public, "Zedge", "Opens in your browser") { runCatching { uri.openUri("https://www.zedge.net/ringtones-and-alarms") } }
            Text("After downloading, come back and tap From your files. Or share the file to Xconnect.", Modifier.padding(top = 2.dp, bottom = 10.dp), fontSize = 13.sp, color = XcColors.Sub)
            if (!ring) Row1(Icons.AutoMirrored.Outlined.VolumeOff, "No sound", "Messages still show and vibrate") { XcTones.silent(ctx, key); close() }
            if (XcTones.has(ctx, key)) Row1(Icons.Outlined.Restore, if (who.isBlank()) "Use the phone's own" else "Remove this one", "Back to the usual sound") { XcTones.reset(ctx, key); close() }
        }
    }
}

@Composable
private fun Row1(icon: ImageVector, title: String, line: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(vertical = 11.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(24.dp), tint = XcColors.Accent)
        Column(Modifier.padding(start = 16.dp)) {
            Text(title, fontSize = 16.sp, color = Color.White)
            Text(line, fontSize = 13.sp, color = XcColors.Sub, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Listen, choose where it starts, keep it. */
@Composable
private fun Trim(p: XcTones.Picked, key: String, from: Long, done: (Long?) -> Unit) {
    val len = XcTones.length(key)
    val room = (p.ms - len).coerceAtLeast(0L)
    var at by remember(p) { mutableFloatStateOf(from.coerceIn(0L, room).toFloat()) }
    var player by remember { mutableStateOf<XcTonePlayer?>(null) }
    var on by remember { mutableStateOf(false) }
    var bad by remember { mutableStateOf(false) }
    fun play() { player?.stop(); player = XcTonePlayer.play(p.file, at.toLong(), len, AudioAttributes.USAGE_MEDIA, loop = false); on = player != null; bad = player == null }
    LaunchedEffect(Unit) { play() }
    LaunchedEffect(player) { while (player?.playing == true) delay(200); on = false }
    DisposableEffect(Unit) { onDispose { player?.stop() } }
    fun t(ms: Long) = com.example.streamnest.xconnect.durationLabel(ms)
    Text(p.name, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
    Text(if (bad) "This phone can't play that sound" else "Plays from ${t(at.toLong())} to ${t(minOf(p.ms, at.toLong() + len))}", Modifier.padding(top = 2.dp), fontSize = 14.sp, color = XcColors.Sub)
    Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(56.dp).clip(CircleShape).background(XcColors.Accent).clickable { if (on) player?.stop() else play() }, Alignment.Center) {
            Icon(if (on) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (on) "Stop" else "Listen", Modifier.size(30.dp), tint = Color.White)
        }
        Spacer(Modifier.width(14.dp))
        if (room > 500) Slider(at, { at = it }, Modifier.weight(1f), valueRange = 0f..room.toFloat(), onValueChangeFinished = { play() },
            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = XcColors.Accent, inactiveTrackColor = Color(0x33FFFFFF)))
        else Text("The whole sound (${t(p.ms)})", fontSize = 15.sp, color = Color.White)
    }
    if (room > 500) Text("Slide to pick the part you like best.", fontSize = 13.sp, color = XcColors.Sub)
    Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        listOf("Back" to false, "Use this sound" to true).forEach { (l, yes) ->
            Box(Modifier.weight(1f).height(48.dp).clip(CircleShape).background(if (yes) XcColors.Accent else Color(0x24FFFFFF)).clickable(enabled = !(yes && bad)) { player?.stop(); done(if (yes) at.toLong() else null) }, Alignment.Center) {
                Text(l, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
        }
    }
}

/** A sound was shared to Xconnect: whose is it? */
@Composable
internal fun XcToneFor(p: XcTones.Picked, onClose: () -> Unit) {
    val friends by Social.friends.collectAsState()
    var key by remember { mutableStateOf<Pair<String, String>?>(null) }
    val k = key
    if (k != null) XcToneSheet(k.first, k.second, p, onClose)
    else Over({ if (key == null) onClose() }) { _ ->
        Text("Use “${p.name}” for…", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text("Tap the phone for calls or the note for messages.", Modifier.padding(top = 2.dp, bottom = 10.dp), fontSize = 14.sp, color = XcColors.Sub)
        LazyColumn(Modifier.heightIn(max = 440.dp)) {
            item { Who("Everyone", null) { ring -> key = (if (ring) "r_all" else "m_all") to "" } }
            items(friends, key = { it.uid }) { f -> Who(f.name.ifBlank { "Friend" }, f.uid) { ring -> key = (if (ring) "r_${f.uid}" else "m_${XcFaces.dmOf(f.uid)}") to f.name } }
        }
    }
}

@Composable
private fun Who(name: String, uid: String?, pick: (ring: Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        XcAvatar(name, Color(connectColor(uid ?: "all")), false, 42.dp, uid.orEmpty())
        Text(name, Modifier.weight(1f).padding(horizontal = 12.dp), fontSize = 16.sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
        listOf(Icons.Outlined.Call to true, Icons.Outlined.MusicNote to false).forEach { (i, ring) ->
            Box(Modifier.padding(start = 8.dp).size(46.dp).clip(CircleShape).background(Color(0x1FFFFFFF)).border(1.dp, XcColors.Line, CircleShape).clickable { pick(ring) }, Alignment.Center) {
                Icon(i, if (ring) "$name's ringtone" else "$name's message sound", Modifier.size(22.dp), tint = Color.White)
            }
        }
    }
}
