package com.example.streamnest

import android.content.Context
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request

/** One subtitle line on screen from [start] to [end] (ms). */
class XpCue(val start: Long, val end: Long, val text: String)

object XpressSubs {
    /** The lines of one subtitle track, or null when nothing came back. */
    suspend fun load(url: String): List<XpCue>? = withContext(Dispatchers.IO) {
        try {
            val u = url.toHttpUrlOrNull()?.newBuilder()?.removeAllQueryParameters("fmt")?.addQueryParameter("fmt", "json3")?.build() ?: return@withContext null
            val root = YtDirect.http.newCall(Request.Builder().url(u).header("Accept-Language", "en").build()).execute().use { r ->
                val body = r.body?.string().orEmpty()
                if (!r.isSuccessful || body.isBlank()) { ActLog.add("XPRESS", "subtitles · HTTP ${r.code}${if (body.isBlank()) " · empty" else ""}"); return@withContext null }
                Api.json.parseToJsonElement(body) as? JsonObject
            }
            val out = ArrayList<XpCue>()
            for (e in (root?.get("events") as? JsonArray).orEmpty()) {
                val o = e as? JsonObject ?: continue
                val words = (o["segs"] as? JsonArray)?.joinToString("") { ((it as? JsonObject)?.get("utf8") as? JsonPrimitive)?.contentOrNull.orEmpty() }?.trim().orEmpty()
                if (words.isEmpty()) continue
                val at = (o["tStartMs"] as? JsonPrimitive)?.longOrNull ?: continue
                out += XpCue(at, at + ((o["dDurationMs"] as? JsonPrimitive)?.longOrNull ?: 3_000L), words)
            }
            // Automatic subtitles overlap: a line ends when the next one starts.
            val l = out.sortedBy { it.start }
            l.mapIndexed { i, c -> val n = l.getOrNull(i + 1); if (n != null && n.start < c.end && n.start > c.start) XpCue(c.start, n.start, c.text) else c }.takeIf { it.isNotEmpty() }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { ActLog.add("XPRESS", "subtitles · ${e.javaClass.simpleName}"); null }
    }
    fun at(l: List<XpCue>, ms: Long): String? {
        var a = 0; var b = l.size - 1; var hit = -1
        while (a <= b) { val m = (a + b) / 2; if (l[m].start <= ms) { hit = m; a = m + 1 } else b = m - 1 }
        return l.getOrNull(hit)?.takeIf { ms < it.end }?.text
    }
}

/**
 * The small pictures YouTube keeps for the timeline: sheets of [cols] × [rows] tiles, one tile every few seconds.
 * The description is "address|sheet|sheet…"; the last sheet has the largest tiles.
 */
class XpressBoard private constructor(private val base: String, private val level: Int, val w: Int, val h: Int, private val count: Int, val cols: Int, val rows: Int, private val every: Long, private val name: String, private val sigh: String) {
    class Tile(val url: String, val x: Int, val y: Int)

    fun tile(ms: Long, dur: Long): Tile {
        val step = if (every > 0) every else (dur / count.coerceAtLeast(1)).coerceAtLeast(1)
        val i = (ms / step).toInt().coerceIn(0, (count - 1).coerceAtLeast(0))
        val per = cols * rows
        return Tile(base.replace("\$L", "$level").replace("\$N", name.replace("\$M", "${i / per}")) + "&sigh=" + sigh, i % per % cols, i % per / cols)
    }

    companion object {
        fun of(spec: String): XpressBoard? = runCatching {
            val p = spec.split('|')
            (p.size - 1 downTo 1).firstNotNullOfOrNull { n ->
                val a = p[n].split('#')
                if (a.size < 8) null else XpressBoard(p[0], n - 1, a[0].toInt(), a[1].toInt(), a[2].toInt(), a[3].toInt(), a[4].toInt(), a[5].toLong(), a[6], a[7]).takeIf { it.w > 0 && it.h > 0 && it.cols > 0 && it.rows > 0 && it.count > 0 }
            }
        }.getOrNull()

        suspend fun sheet(ctx: Context, url: String): ImageBitmap? = try {
            val r = coil.Coil.imageLoader(ctx).execute(coil.request.ImageRequest.Builder(ctx).data(url).size(coil.size.Size.ORIGINAL).allowHardware(false).build())
            (r.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap?.asImageBitmap()
        } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
    }
}
