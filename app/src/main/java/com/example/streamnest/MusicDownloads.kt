package com.example.streamnest

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import okhttp3.Request
import java.io.File

/**
 * 0.9.26: songs saved on the phone (Download in the player). The audio is kept in the app's own storage
 * (filesDir/music_dl/<videoId>.audio) and the player plays that file instead of streaming. Shown on the Downloads page.
 */
object MusicDownloads {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val items = MutableStateFlow<List<YtmItem>>(emptyList())
    /** videoId → 0..1 while downloading. */
    val progress = MutableStateFlow<Map<String, Float>>(emptyMap())
    private var dir: File? = null

    private fun dir(ctx: Context) = dir ?: File(ctx.filesDir, "music_dl").also { it.mkdirs(); dir = it }
    private fun index(ctx: Context) = File(dir(ctx), "index.json")
    fun fileFor(ctx: Context, videoId: String): File? = File(dir(ctx), "${videoId.removePrefix("yt:")}.audio").takeIf { it.isFile && it.length() > 0 }
    /** For the player (any thread): the saved file of a song, or null. */
    fun saved(videoId: String): File? = dir?.let { File(it, "${videoId.removePrefix("yt:")}.audio") }?.takeIf { it.isFile && it.length() > 0 }

    fun load(ctx: Context) {
        dir(ctx)
        if (items.value.isNotEmpty()) return
        items.value = runCatching { Api.json.decodeFromString(ListSerializer(YtmItem.serializer()), index(ctx).readText()) }.getOrDefault(emptyList())
            .filter { fileFor(ctx, it.id) != null }
    }

    private fun save(ctx: Context) { runCatching { index(ctx).writeText(Api.json.encodeToString(ListSerializer(YtmItem.serializer()), items.value)) } }

    fun isSaved(ctx: Context, id: String) = fileFor(ctx, id) != null

    fun remove(ctx: Context, item: YtmItem) {
        fileFor(ctx, item.id)?.delete()
        items.value = items.value.filterNot { it.id == item.id }; save(ctx)
        MusicLog.add("download removed · \"${item.title}\"")
    }

    /** Download the song's audio (best quality) in 2 MB pieces. */
    fun download(ctx: Context, item: YtmItem) {
        load(ctx)
        val vid = item.id.removePrefix("yt:")
        if (fileFor(ctx, vid) != null) { Snack.show("Already downloaded"); return }
        if (progress.value.containsKey(vid)) return
        progress.value = progress.value + (vid to 0f)
        Snack.show("Downloading \"${item.title}\"…")
        scope.launch {
            val t0 = System.currentTimeMillis()
            val part = File(dir(ctx), "$vid.part")
            val ok = runCatching {
                val m = MusicChain.audio(vid, force = true)
                val url = m.hi ?: m.lo ?: error("no audio address")
                var total = -1L; var have = 0L
                part.outputStream().use { out ->
                    while (total < 0 || have < total) {
                        val end = have + 2 * 1024 * 1024 - 1
                        val rq = Request.Builder().url(url).header("User-Agent", m.ua).header("Range", "bytes=$have-$end").build()
                        LiveServer.http.newCall(rq).execute().use { r ->
                            if (!r.isSuccessful) error("HTTP ${r.code}")
                            if (total < 0) total = r.header("Content-Range")?.substringAfter('/')?.toLongOrNull() ?: r.body?.contentLength() ?: 0L
                            val bytes = r.body?.bytes() ?: ByteArray(0)
                            if (bytes.isEmpty()) error("empty piece")
                            out.write(bytes); have += bytes.size
                        }
                        if (total > 0) progress.value = progress.value + (vid to (have.toFloat() / total).coerceIn(0f, 1f))
                        if (total <= 0) break
                    }
                }
                part.renameTo(File(dir(ctx), "$vid.audio")) || error("couldn't save")
            }
            progress.value = progress.value - vid
            ok.onSuccess {
                items.value = listOf(item) + items.value.filterNot { it.id == item.id }; save(ctx)
                MusicLog.add("downloaded \"${item.title}\" · ${File(dir(ctx), "$vid.audio").length() / 1024} KB in ${System.currentTimeMillis() - t0} ms")
                Snack.show("Downloaded · play it offline from Downloads")
            }.onFailure {
                part.delete()
                MusicLog.add("download failed · \"${item.title}\" · ${it.message}")
                Snack.show("Couldn't download: ${it.message}")
            }
        }
    }
}
