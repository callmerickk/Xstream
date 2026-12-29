package com.example.streamnest

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.PowerManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.InputStream

/** 0.9.45: a chat's own background: a picture, a GIF or a silent video of up to 15 s. 0.9.53: for everyone in the chat, or only you. */
object XcWalls {
    private const val MAX = 25L * 1024 * 1024
    val changed = MutableStateFlow(0)
    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences("xcWalls", Context.MODE_PRIVATE)
    fun file(ctx: Context, chat: String) = File(File(ctx.applicationContext.filesDir, "xc-walls").apply { mkdirs() }, chat.filter { it.isLetterOrDigit() || it == '-' || it == '_' })
    fun kind(ctx: Context, chat: String): String? = sp(ctx).getString("k_$chat", null)?.takeIf { file(ctx, chat).exists() }
    fun dim(ctx: Context, chat: String) = sp(ctx).getFloat("d_$chat", 0.35f)
    fun setDim(ctx: Context, chat: String, v: Float) { sp(ctx).edit().putFloat("d_$chat", v).apply(); changed.value++ }
    fun clear(ctx: Context, chat: String) { file(ctx, chat).delete(); sp(ctx).edit().remove("k_$chat").remove("d_$chat").apply(); changed.value++ }

    /** What a file is, read from its first bytes, not from its name. */
    fun kindOf(h: ByteArray): String? {
        fun at(i: Int, vararg b: Int) = h.size >= i + b.size && b.withIndex().all { (k, v) -> (h[i + k].toInt() and 0xFF) == v }
        return when {
            at(0, 0x47, 0x49, 0x46) -> "gif"
            at(0, 0x89, 0x50, 0x4E, 0x47) || at(0, 0xFF, 0xD8, 0xFF) -> "img"
            at(0, 0x52, 0x49, 0x46, 0x46) && at(8, 0x57, 0x45, 0x42, 0x50) -> "gif"
            at(4, 0x66, 0x74, 0x79, 0x70) && (at(8, 0x68, 0x65, 0x69) || at(8, 0x6D, 0x69, 0x66, 0x31) || at(8, 0x61, 0x76, 0x69, 0x66)) -> "img"   // HEIC, AVIF
            at(4, 0x66, 0x74, 0x79, 0x70) || at(0, 0x1A, 0x45, 0xDF, 0xA3) -> "video"
            else -> null
        }
    }

    private fun take(ctx: Context, chat: String, i: InputStream): String? {
        val tmp = File(ctx.cacheDir, "xc-wall-${System.nanoTime()}")
        try {
            var total = 0L
            tmp.outputStream().use { o -> val b = ByteArray(64 * 1024); while (true) { val n = i.read(b); if (n < 0) break; total += n; if (total > MAX) return "That file is over 25 MB"; o.write(b, 0, n) } }
            val head = ByteArray(16).also { h -> tmp.inputStream().use { it.read(h) } }
            val kind = kindOf(head) ?: return "That isn't a picture, GIF or video"
            if (kind == "video") {
                val ms = MediaMetadataRetriever().run { try { setDataSource(tmp.path); extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L } catch (_: Exception) { 0L } finally { runCatching { release() } } }
                if (ms <= 0) return "This phone can't play that video"
                if (ms > 15_500) return "The video must be 15 seconds or shorter"
            }
            tmp.copyTo(file(ctx, chat), true)
            sp(ctx).edit().putString("k_$chat", kind).remove("l_$chat").apply(); changed.value++
            return null
        } finally { tmp.delete() }
    }

    /** Null = it worked, else why not. */
    suspend fun fromUri(ctx: Context, chat: String, u: Uri): String? = withContext(Dispatchers.IO) {
        runCatching { val i = ctx.contentResolver.openInputStream(u); if (i == null) "Couldn't read that file" else i.use { take(ctx, chat, it) }   // take gives null when all went well
        }.getOrElse { ActLog.add("XC", "chat background: file not read: ${it.javaClass.simpleName} ${it.message?.take(100)}"); "Couldn't read that file" }
    }
    suspend fun fromLink(ctx: Context, chat: String, link: String): String? = withContext(Dispatchers.IO) {
        val u = link.trim()
        if (!u.startsWith("https://") && !u.startsWith("http://")) return@withContext "Paste a link that starts with https://"
        val real = runCatching { WebGifs.resolve(u) }.getOrNull() ?: u   // a Tenor or GIPHY page becomes its GIF
        runCatching {
            Api.http.newCall(Request.Builder().url(real).header("User-Agent", "Mozilla/5.0").build()).execute().use { r ->
                if (!r.isSuccessful) "The site didn't give the file (error ${r.code})" else { val i = r.body?.byteStream(); if (i == null) "That file is empty" else i.use { take(ctx, chat, it) } }
            }
        }.getOrDefault("Couldn't download that link").also { if (it == null && tenor.matches(real)) sp(ctx).edit().putString("l_$chat", real).apply() }
    }

    // ── 0.9.53: the same background for everyone in the chat ──
    // imgs/<chat>/wallv = "when;who;darkness;kind" (small, looked at when the chat opens) and imgs/<chat>/wall = the picture,
    // GIF or video itself (or the address of a Tenor GIF). The newest one wins, also over a background only you had.
    private val tenor = Regex("""https://(media\d*|c)\.tenor\.com/[\w./%-]{10,200}""")
    private const val MAX_SHARE = 4_500_000L
    fun forBoth(ctx: Context) = sp(ctx).getBoolean("both", true)
    fun setForBoth(ctx: Context, on: Boolean) { sp(ctx).edit().putBoolean("both", on).apply(); changed.value++ }

    private val bg = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)
    private val giving = kotlinx.coroutines.sync.Mutex()
    private const val LATER = "Couldn't send it yet. It's sent by itself when the internet is back"
    /** Work that goes on when the page that started it is left. */
    fun go(work: suspend () -> Unit) { bg.launch(Dispatchers.Main) { runCatching { work() }.onFailure { ActLog.add("XC", "chat background: ${it.javaClass.simpleName}") } } }
    /** Sends this chat's background to the others, whatever page is open. What can't go now is kept and sent later. */
    fun give(ctx: Context, chat: String, preset: Int = -1, done: (String?) -> Unit = {}) {
        val c = ctx.applicationContext; val mark = "$preset;${System.nanoTime()}"; sp(c).edit().putString("p_$chat", mark).apply()
        bg.launch {
            var told = false
            for (wait in listOf(0L, 3_000L, 8_000L, 20_000L, 60_000L)) {
                kotlinx.coroutines.delay(wait)
                val why = giving.withLock { if (sp(c).getString("p_$chat", null) != mark) return@launch; share(c, chat, preset).also { if (it != LATER && sp(c).getString("p_$chat", null) == mark) sp(c).edit().remove("p_$chat").apply() } }
                if (why != LATER) { if (!told || why == null) withContext(Dispatchers.Main) { done(why) }; return@launch }
                if (!told) { told = true; withContext(Dispatchers.Main) { done(why) } }
            }
        }
    }
    /** Backgrounds that couldn't be sent last time. */
    fun resume(ctx: Context) { bg.launch { kotlinx.coroutines.delay(12_000); sp(ctx).all.filterKeys { it.startsWith("p_") }.forEach { (k, v) -> give(ctx, k.drop(2), (v as? String)?.substringBefore(';')?.toIntOrNull() ?: -1) } } }

    /** Shows this phone's background to the others too ([preset] = one of the built-in ones, -1 = none). Null = done, else why not. */
    suspend fun share(ctx: Context, chat: String, preset: Int = -1): String? = withContext(Dispatchers.IO) {
        val me = Social.me; if (me.isBlank()) return@withContext "Sign in first"
        // Always later than the one that's there: two phones' clocks can be minutes apart, and the newest wins.
        val there = ((Social.get("imgs/$chat/wallv", quiet = true) as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content?.substringBefore(';')?.toLongOrNull() ?: 0L).coerceAtMost(System.currentTimeMillis() + 80_000_000L)
        val at = maxOf(System.currentTimeMillis(), there + 1); val kind = kind(ctx, chat); val f = file(ctx, chat)
        val link = sp(ctx).getString("l_$chat", null)
        val body = when {
            kind == null -> null
            link != null -> link
            kind == "img" -> {
                val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }; android.graphics.BitmapFactory.decodeFile(f.path, o)
                var n = 1; while (maxOf(o.outWidth, o.outHeight) / (n * 2) >= 1600) n *= 2
                val b = runCatching { if (android.os.Build.VERSION.SDK_INT >= 28) android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(f)) { d, _, _ -> d.setTargetSampleSize(n); d.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE }
                    else android.graphics.BitmapFactory.decodeFile(f.path, android.graphics.BitmapFactory.Options().apply { inSampleSize = n }) }.getOrNull() ?: return@withContext "Couldn't share this picture. Only you see it"
                val out = java.io.ByteArrayOutputStream(); b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, out); android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP)
            }
            f.length() > MAX_SHARE -> return@withContext "This file is over 4.5 MB, so only you see it"
            else -> android.util.Base64.encodeToString(f.readBytes(), android.util.Base64.NO_WRAP)
        }
        val info = Social.chats.value.firstOrNull { it.id == chat } ?: Social.chat(chat) ?: return@withContext LATER
        val shut = body?.let { XcE2e.sealValue(info, "wall", it) ?: run { ActLog.add("XC", "chat background: no chat key yet"); return@withContext LATER } }
        val ok = (if (shut == null) Social.send("DELETE", "imgs/$chat/wall", quiet = true) else put(chat, shut)) != null &&
            Social.send("PUT", "imgs/$chat/wallv", kotlinx.serialization.json.JsonPrimitive("$at;$me;${dim(ctx, chat)};${kind ?: if (preset >= 0) "p$preset" else "none"}"), quiet = true) != null
        if (!ok) { ActLog.add("XC", "chat background: couldn't be sent (${Social.lastCode}, ${(shut?.length ?: 0) / 1024} KB)"); return@withContext LATER }
        ActLog.add("XC", "chat background: sent (${kind ?: "preset"}, ${(shut?.length ?: 0) / 1024} KB)")
        sp(ctx).edit().putLong("a_$chat", at).apply()
        Social.chats.value.firstOrNull { it.id == chat }?.members?.keys?.filter { it != me }?.forEach { runCatching { Social.sendRaw(it, SocialMsg(t = "pic", item = chat, plan = "wall")) } }
        null
    }
    private const val PIECE = 700_000
    /** The picture in one go; when the cloud refuses its size, in pieces ("#count"). */
    private suspend fun put(chat: String, s: String): String? {
        fun p(v: String) = kotlinx.serialization.json.JsonPrimitive(v)
        Social.send("PUT", "imgs/$chat/wall", p(s), quiet = true)?.let { return it }
        if (s.length <= PIECE || Social.lastCode !in listOf(400, 401, 403, 413)) return null
        ActLog.add("XC", "chat background: refused whole (${Social.lastCode}), sent in pieces")
        s.chunked(PIECE).forEachIndexed { i, x -> Social.send("PUT", "imgs/$chat/wall$i", p(x), quiet = true) ?: return null }
        return Social.send("PUT", "imgs/$chat/wall", p("#${(s.length + PIECE - 1) / PIECE}"), quiet = true)
    }
    private suspend fun take(chat: String): String? {
        suspend fun g(k: String) = (Social.get("imgs/$chat/$k", quiet = true) as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content
        val w = g("wall") ?: return null; if (!w.startsWith("#")) return w
        return buildString { repeat(w.drop(1).toIntOrNull()?.takeIf { it in 1..12 } ?: return null) { append(g("wall$it") ?: return null) } }
    }
    /** Looks now and, when the picture or the chat's key isn't there yet, again a few times. */
    fun seek(ctx: Context, chat: String) { val c = ctx.applicationContext; bg.launch { for (w in listOf(0L, 4_000L, 17_000L, 40_000L, 90_000L)) { kotlinx.coroutines.delay(w); if (runCatching { look(c, chat) }.getOrDefault(false)) break } } }
    private val looking = kotlinx.coroutines.sync.Mutex()
    /** Takes the background somebody in this chat set for everyone, when it is newer than this phone's. */
    suspend fun look(ctx: Context, chat: String): Boolean = withContext(Dispatchers.IO) { looking.lock(); try {
        if (sp(ctx).contains("p_$chat")) return@withContext true   // yours is on its way
        val v = (Social.get("imgs/$chat/wallv", quiet = true) as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content?.split(';') ?: return@withContext Social.lastCode in 200..299
        val at = v.getOrNull(0)?.toLongOrNull() ?: return@withContext true; val kind = v.getOrNull(3).orEmpty()
        if (at <= sp(ctx).getLong("a_$chat", 0L) || at > System.currentTimeMillis() + 86_400_000L) return@withContext true
        if (kind == "none" || kind.startsWith("p")) { clear(ctx, chat); kind.drop(1).toIntOrNull()?.takeIf { kind.startsWith("p") }?.let { SocialXcStore.setWallpaper(chat, it) } }
        else {
            val shut = take(chat) ?: run { ActLog.add("XC", "shared background: not there yet (${Social.lastCode})"); return@withContext false }
            val b = XcE2e.openValue(Social.chats.value.firstOrNull { it.id == chat } ?: Social.chat(chat) ?: return@withContext false, v.getOrNull(1).orEmpty(), "wall", shut) ?: run { ActLog.add("XC", "shared background: this phone has no key for it yet"); return@withContext false }
            val why = if (b.startsWith("https://")) { if (tenor.matches(b)) fromLink(ctx, chat, b) else "not a Tenor address" } else runCatching { android.util.Base64.decode(b, android.util.Base64.NO_WRAP).inputStream().use { take(ctx, chat, it) } }.getOrDefault("broken")
            if (why != null) { ActLog.add("XC", "shared background: $why"); return@withContext false }
            v.getOrNull(2)?.toFloatOrNull()?.let { setDim(ctx, chat, it.coerceIn(0f, 0.85f)) }
        }
        sp(ctx).edit().putLong("a_$chat", at).apply(); changed.value++; ActLog.add("XC", "shared background: taken ($kind)"); true
    } finally { looking.unlock() } }
}

/** Draws the chat's own background (nothing when it has none). A video stands still in battery saver and stops with the chat. */
@Composable
internal fun XcWallView(chat: String) {
    val ctx = LocalContext.current
    val n by XcWalls.changed.collectAsState()
    LaunchedEffect(chat) { XcWalls.seek(ctx, chat) }
    val kind = remember(chat, n) { XcWalls.kind(ctx, chat) } ?: return
    val f = remember(chat) { XcWalls.file(ctx, chat) }
    val ver = remember(chat, n) { f.lastModified() }
    val dim = remember(chat, n) { XcWalls.dim(ctx, chat) }
    val saving = remember { (ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode == true }
    Box(Modifier.fillMaxSize()) {
        if (kind == "video" && !saving) key(ver) { VideoLoop(f, ver.toInt(), Modifier.fillMaxSize()) }
        else if (kind == "video") {
            val still by produceState<android.graphics.Bitmap?>(null, ver) { value = withContext(Dispatchers.IO) { runCatching { MediaMetadataRetriever().run { try { setDataSource(f.path); getFrameAtTime(0) } finally { runCatching { release() } } } }.getOrNull() } }
            still?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        } else AsyncImage(remember(ver) { ImageRequest.Builder(ctx).data(f).memoryCacheKey("wall_${chat}_$ver").diskCachePolicy(CachePolicy.DISABLED).build() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(XcColors.Bg.copy(alpha = dim)))
    }
}

/** 0.9.49: the picture loader that plays GIFs. Only Xstream's and Music's own screens set it, so in Xconnect opened from its
 *  own icon every GIF (backgrounds, chats) stood still. */
object XcImages {
    @Volatile var ready = false
    fun init(ctx: Context) {
        if (ready) return
        ready = true
        coil.Coil.setImageLoader(coil.ImageLoader.Builder(ctx.applicationContext).components {
            if (android.os.Build.VERSION.SDK_INT >= 28) add(coil.decode.ImageDecoderDecoder.Factory(enforceMinimumFrameDelay = true)) else add(coil.decode.GifDecoder.Factory(enforceMinimumFrameDelay = true))
            add(coil.decode.VideoFrameDecoder.Factory())
        }.crossfade(120).build())
    }
}
