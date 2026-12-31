package com.example.streamnest

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

// ───────────── 0.9.85 Xconnect extras: send later, voice to text, your own stickers, memory of the day ─────────────

/** Send later: when it goes. Times in the 12-hour clock; a time that has passed today means tomorrow. */
@Composable
internal fun XcLaterSheet(onClose: () -> Unit, onPick: (Long) -> Unit) {
    val ctx = LocalContext.current
    fun at(h: Int, m: Int, plusDay: Boolean = false): Long = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, m); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0); if (plusDay || timeInMillis <= System.currentTimeMillis() + 60_000L) add(Calendar.DAY_OF_YEAR, 1) }.timeInMillis
    val hour = System.currentTimeMillis() + 3_600_000L
    SurfAsk("Send later", "It waits and goes by itself, also when your phone is off.", onClose) {
        SurfAskRow(Icons.Default.Schedule, "In an hour, ${FriendPost.say(hour).substringAfter(", ")}") { onPick(hour) }
        SurfAskRow(Icons.Default.Bedtime, "Tonight, 9:00 PM".takeIf { Calendar.getInstance().get(Calendar.HOUR_OF_DAY) < 21 } ?: "Tomorrow, 9:00 PM") { onPick(at(21, 0)) }
        SurfAskRow(Icons.Default.WbSunny, "Tomorrow, 8:00 AM") { onPick(at(8, 0, plusDay = Calendar.getInstance().get(Calendar.HOUR_OF_DAY) >= 8)) }
        SurfAskRow(Icons.Default.AccessTime, "Pick a time") {
            val c = Calendar.getInstance()
            android.app.TimePickerDialog(ctx, { _, h, m -> onPick(at(h, m)) }, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), false).show()
        }
    }
}

/** Voice to text (H5): only when someone taps it, and only after they have read that the sound is sent for it. */
internal object XcHear {
    private val done = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val http by lazy { Api.http.newBuilder().connectTimeout(7, java.util.concurrent.TimeUnit.SECONDS).callTimeout(45, java.util.concurrent.TimeUnit.SECONDS).build() }
    fun known(id: String) = done[id]
    fun agreed(ctx: Context) = ctx.getSharedPreferences("extras", 0).getBoolean("v2t_ok", false)
    fun agree(ctx: Context) = ctx.getSharedPreferences("extras", 0).edit().putBoolean("v2t_ok", true).apply()
    /** The words of a voice note, or null with why in [why]. */
    suspend fun text(id: String, file: File): Pair<String?, String> = withContext(Dispatchers.IO) {
        done[id]?.let { return@withContext it to "" }
        if (!file.isFile) return@withContext null to "The voice note is still loading"
        if (file.length() > 2 * 1024 * 1024) return@withContext null to "This voice note is too long to turn into text"
        val t = Cloud.token() ?: return@withContext null to "Sign in first"
        val bytes = file.readBytes()
        for (u in XcHub.roads("/api/xconnect/friend/hear")) {
            val r = runCatching { http.newCall(Request.Builder().url(u).header("Authorization", "Bearer $t").post(bytes.toRequestBody("audio/mp4".toMediaType())).build()).execute() }.getOrNull() ?: continue
            r.use {
                if (it.code in 502..530) return@use
                if (it.code == 429) return@withContext null to "Too many at once. Try again in a minute"
                if (!it.isSuccessful) return@withContext null to "Couldn't turn it into text now"
                val w = runCatching { Api.json.parseToJsonElement(it.body?.string().orEmpty()).jsonObject["text"]?.jsonPrimitive?.contentOrNull }.getOrNull().orEmpty().trim()
                val v = w.ifEmpty { "(no words heard)" }; done[id] = v; return@withContext v to ""
            }
        }
        null to "No connection to the server"
    }
}

/** The Text button under a voice note, and the words once they are there. */
@Composable
internal fun XcVoiceText(id: String, file: String?) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var words by remember(id) { mutableStateOf(XcHear.known(id)) }
    var busy by remember { mutableStateOf(false) }
    var ask by remember { mutableStateOf(false) }
    fun go() { val f = file?.let(::File) ?: run { XcToast.show("The voice note is still loading"); return }; busy = true; scope.launch { val (w, why) = XcHear.text(id, f); busy = false; if (w != null) words = w else XcToast.show(why) } }
    if (words != null) Text(words!!, Modifier.width(236.dp).padding(top = 6.dp), fontSize = 14.sp, color = Color(0xE6FFFFFF))
    else Text(if (busy) "Turning it into text…" else "Text", Modifier.padding(top = 6.dp).clip(CircleShape).background(Color(0x26FFFFFF)).xcPress { if (!busy) { if (XcHear.agreed(ctx)) go() else ask = true } }.padding(horizontal = 12.dp, vertical = 5.dp), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
    if (ask) SurfAsk("Turn it into text?", "The sound of this voice note is sent to our server to turn it into words. Nothing is kept there.", { ask = false }) {
        SurfAskRow(Icons.Default.Add, "Turn into text") { ask = false; XcHear.agree(ctx); go() }
    }
}

/** Your own stickers: a photo becomes a sticker with a white edge, kept on this phone and sent as a photo (it stays 24 hours like one). */
internal object XcStickers {
    private fun dir(ctx: Context) = File(ctx.filesDir, "xc-stickers").apply { mkdirs() }
    fun all(ctx: Context): List<File> = dir(ctx).listFiles { f -> f.name.endsWith(".png") }?.sortedByDescending { it.lastModified() }.orEmpty()
    suspend fun make(ctx: Context, uri: android.net.Uri): File? = withContext(Dispatchers.IO) { runCatching {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
        var s = 1; while (minOf(o.outWidth, o.outHeight) / (s * 2) >= 512) s *= 2
        val src = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = s }) } ?: return@runCatching null
        val side = minOf(src.width, src.height); val n = 512
        val out = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888); val c = android.graphics.Canvas(out); val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG)
        c.drawColor(android.graphics.Color.WHITE)   // a white edge all round (photos go as JPEG, which has no see-through parts)
        val inner = android.graphics.Path().apply { addRoundRect(android.graphics.RectF(18f, 18f, n - 18f, n - 18f), 96f, 96f, android.graphics.Path.Direction.CW) }
        c.save(); c.clipPath(inner)
        c.drawBitmap(src, android.graphics.Rect((src.width - side) / 2, (src.height - side) / 2, (src.width + side) / 2, (src.height + side) / 2), android.graphics.Rect(18, 18, n - 18, n - 18), p)
        c.restore(); src.recycle()
        File(dir(ctx), "s${System.currentTimeMillis()}.png").also { f -> f.outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }; out.recycle() }
    }.getOrNull() }
}

/** The row of your stickers in the attach sheet: + makes one from a photo, a tap sends one. */
@Composable
internal fun XcStickerRow(onSend: (File) -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    val list = remember(tick) { XcStickers.all(ctx) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u -> if (u != null) scope.launch { if (XcStickers.make(ctx, u) != null) { tick++; XcToast.show("Sticker made. Tap it to send") } else XcToast.show("Couldn't open that photo") } }
    Column(Modifier.fillMaxWidth().padding(top = 10.dp)) {
        Text("Your stickers", Modifier.padding(start = 4.dp, bottom = 6.dp), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color(0xB3FFFFFF))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            item { Box(Modifier.size(64.dp).clip(CircleShape).background(Color(0x1FFFFFFF)).xcPress { runCatching { pick.launch("image/*") } }, Alignment.Center) { Icon(Icons.Default.Add, "Make a sticker from a photo", Modifier.size(26.dp), tint = Color.White) } }
            items(list, key = { it.name }) { f ->
                val b = remember(f.name) { runCatching { BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = 4 })?.asImageBitmap() }.getOrNull() }
                if (b != null) Image(b, "Your sticker", Modifier.size(64.dp).xcPress { onSend(f) }, contentScale = ContentScale.Fit)
            }
        }
    }
}

/** Memory of the day: the first photo of each day in a chat, kept on this phone (photos themselves go after 24 hours). */
internal object XcMemory {
    private val day = SimpleDateFormat("yyyy-MM-dd", Locale.ENGLISH)
    private fun dir(ctx: Context, chat: String) = File(File(ctx.filesDir, "xc-memory"), chat.filter { it.isLetterOrDigit() || it == '_' || it == '-' }.take(80)).apply { mkdirs() }
    /** Keeps the first photo of each day that this phone has seen in the chat. */
    suspend fun keep(ctx: Context, chat: String, photos: List<Pair<Long, String>>) = withContext(Dispatchers.IO) {
        if (!Extras.on(ctx, "memory")) return@withContext
        for ((at, path) in photos.sortedBy { it.first }) {
            val f = File(dir(ctx, chat), day.format(Date(at)) + ".jpg"); if (f.exists()) continue
            runCatching { File(path).takeIf { it.isFile }?.copyTo(f) }
        }
    }
    fun days(ctx: Context, chat: String): List<File> = dir(ctx, chat).listFiles { f -> f.name.endsWith(".jpg") }?.sortedByDescending { it.name }.orEmpty()
    fun label(f: File): String = runCatching { SimpleDateFormat("EEE d MMM", Locale.ENGLISH).format(day.parse(f.name.removeSuffix(".jpg"))!!) }.getOrDefault(f.name)
}

@Composable
internal fun XcMemorySheet(chat: String, name: String, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val days = remember { XcMemory.days(ctx, chat) }
    SurfAsk("Memory of the day", if (days.isEmpty()) "The first photo of each day in your chat with $name will be kept here." else "One photo a day with $name, kept on this phone.", onClose) {
        if (days.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(days, key = { it.name }) { f ->
                val b = remember(f.name) { runCatching { BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = 2 })?.asImageBitmap() }.getOrNull() }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(132.dp, 176.dp).clip(RoundedCornerShape(22.dp)).background(Color(0x1FFFFFFF)).border(1.dp, Color(0x29FFFFFF), RoundedCornerShape(22.dp))) { if (b != null) Image(b, XcMemory.label(f), Modifier.fillMaxWidth().height(176.dp), contentScale = ContentScale.Crop) }
                    Text(XcMemory.label(f), Modifier.padding(top = 6.dp), fontSize = 13.sp, color = Color(0xCCFFFFFF))
                }
            }
        }
        Box(Modifier.height(8.dp))
    }
}
