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
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.InputStream

/** 0.9.45: a chat's own background: a picture, a GIF or a silent video of up to 15 s. Kept on this phone, only you see it. */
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
            sp(ctx).edit().putString("k_$chat", kind).apply(); changed.value++
            return null
        } finally { tmp.delete() }
    }

    /** Null = it worked, else why not. */
    suspend fun fromUri(ctx: Context, chat: String, u: Uri): String? = withContext(Dispatchers.IO) {
        runCatching { ctx.contentResolver.openInputStream(u)?.use { take(ctx, chat, it) } ?: "Couldn't read that file" }.getOrDefault("Couldn't read that file")
    }
    suspend fun fromLink(ctx: Context, chat: String, link: String): String? = withContext(Dispatchers.IO) {
        val u = link.trim()
        if (!u.startsWith("https://") && !u.startsWith("http://")) return@withContext "Paste a link that starts with https://"
        val real = runCatching { WebGifs.resolve(u) }.getOrNull() ?: u   // a Tenor or GIPHY page becomes its GIF
        runCatching {
            Api.http.newCall(Request.Builder().url(real).header("User-Agent", "Mozilla/5.0").build()).execute().use { r ->
                if (!r.isSuccessful) "The site didn't give the file (error ${r.code})" else r.body?.byteStream()?.use { take(ctx, chat, it) } ?: "That file is empty"
            }
        }.getOrDefault("Couldn't download that link")
    }
}

/** Draws the chat's own background (nothing when it has none). A video stands still in battery saver and stops with the chat. */
@Composable
internal fun XcWallView(chat: String) {
    val ctx = LocalContext.current
    val n by XcWalls.changed.collectAsState()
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
