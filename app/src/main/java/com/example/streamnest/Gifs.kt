package com.example.streamnest

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import androidx.compose.foundation.horizontalScroll
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** A GIF: what the grid plays and what the profile picture gets (the biggest there is). [side] = its shorter side, 0 = not known. */
data class GifHit(val id: String, val preview: String, val full: String, val side: Int = 0)

/** How big and how long a GIF really is, read from the file itself. */
data class GifFacts(val side: Int, val secs: Float) {
    companion object {
        fun of(f: java.io.File): GifFacts? = runCatching { java.io.RandomAccessFile(f, "r").use { r ->
            val b = ByteArray(minOf(r.length(), 26L * 1024 * 1024).toInt()); r.readFully(b)
            fun u(i: Int) = b[i].toInt() and 0xFF
            fun le(i: Int) = u(i) or (u(i + 1) shl 8)
            fun tag(i: Int, s: String) = i + s.length <= b.size && s.indices.all { b[i + it] == s[it].code.toByte() }
            when {
                tag(0, "GIF") -> {
                    var i = 13 + if (u(10) and 0x80 != 0) 3 shl ((u(10) and 7) + 1) else 0; var cs = 0
                    fun blocks() { while (i < b.size) { val n = u(i); i += n + 1; if (n == 0) break } }
                    while (i < b.size - 1) when (u(i)) {
                        0x21 -> { if (u(i + 1) == 0xF9 && i + 6 < b.size) { val d = le(i + 4); cs += if (d < 2) 10 else d }; i += 2; blocks() }
                        0x2C -> { val p = u(i + 9); i += 10 + (if (p and 0x80 != 0) 3 shl ((p and 7) + 1) else 0) + 1; blocks() }
                        else -> i = b.size
                    }
                    GifFacts(minOf(le(6), le(8)), cs / 100f)
                }
                tag(0, "RIFF") && tag(8, "WEBP") -> {
                    var i = 12; var ms = 0; var side = 0
                    while (i + 8 <= b.size) {
                        val n = le(i + 4) or (le(i + 6) shl 16)
                        if (tag(i, "VP8X")) side = minOf((le(i + 12) or (u(i + 14) shl 16)) + 1, (le(i + 15) or (u(i + 17) shl 16)) + 1)
                        if (tag(i, "ANMF")) ms += le(i + 20) or (u(i + 22) shl 16)
                        i += 8 + n + (n and 1)
                    }
                    GifFacts(side, ms / 1000f)
                }
                else -> GifFacts(0, 0f)   // a JPEG or PNG: a still picture
            }
        } }.getOrNull()
    }
    val quality get() = when { side >= 700 -> "HD"; side >= 460 -> "480p"; side >= 340 -> "360p"; side > 0 -> "small"; else -> "" }
}

object Giphy {
    /** Trending when [q] is blank. Null = the request failed. */
    suspend fun search(key: String, q: String): List<GifHit>? = runCatching {
        val base = if (q.isBlank()) "https://api.giphy.com/v1/gifs/trending?api_key=${enc(key)}&limit=30&rating=pg-13"
        else "https://api.giphy.com/v1/gifs/search?api_key=${enc(key)}&q=${enc(q)}&limit=30&rating=pg-13"
        val root = Api.json.parseToJsonElement(Api.get(base)).jsonObject
        root["data"]!!.jsonArray.mapNotNull { el ->
            val o = el.jsonObject
            val img = o["images"]?.jsonObject ?: return@mapNotNull null
            fun url(k: String) = (img[k] as? JsonObject)?.get("url")?.jsonPrimitive?.contentOrNull
            fun num(k: String, n: String) = (img[k] as? JsonObject)?.get(n)?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L
            // 0.9.78: the original, not the 200-pixel copy (that made every GIPHY picture blurry). Too heavy a one: the next below it.
            val full = url("original")?.takeIf { num("original", "size") in 1..18_000_000L } ?: url("downsized_large") ?: url("downsized") ?: url("fixed_height") ?: return@mapNotNull null
            val preview = url("downsized_medium")?.takeIf { num("downsized_medium", "size") in 1..4_000_000L } ?: url("downsized") ?: url("fixed_width") ?: full
            GifHit("g_" + (o["id"]?.jsonPrimitive?.contentOrNull ?: preview), preview, full, minOf(num("original", "width"), num("original", "height")).toInt())
        }
    }.getOrNull()

    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")
}

/** Keyless GIF search on Tenor's own search page: the real animated GIFs (small ones for the grid). */
object TenorWeb {
    private val rx = Regex("""https://media\d*\.tenor\.com/([A-Za-z0-9_-]{8,}?)(AAAA[A-Za-z0-9])/[A-Za-z0-9._%-]+\.gif""")
    suspend fun search(q: String): List<GifHit>? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        runCatching {
            val slug = q.ifBlank { "movie reaction" }.trim().lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
            val req = okhttp3.Request.Builder().url("https://tenor.com/search/$slug-gifs")
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36")
                .header("Accept-Language", "en-US,en;q=0.9").build()
            val html = Api.http.newCall(req).execute().use { r -> if (!r.isSuccessful) return@runCatching null; r.body?.string().orEmpty() }
            rx.findAll(html.replace("\\u002F", "/")).groupBy { it.groupValues[1] }.map { (id, ms) ->
                val urls = ms.map { it.value }.distinct()
                // The page often lists only the small copies; the same address with AAAAC is the original.
                val full = urls.firstOrNull { "AAAAC/" in it } ?: urls.first().replace(ms.first().groupValues[2] + "/", "AAAAC/")
                val small = urls.firstOrNull { "AAAAM/" in it } ?: urls.first()
                GifHit("t_$id", small, full)
            }.take(30)
        }.getOrNull()
    }
}

/**
 * GIF search without any key: a web image search limited to animated GIFs (safe search on), like Nuvio's picker.
 * Unofficial — if it ever stops answering, pasting a link and GIPHY (with a key) still work.
 */
object WebGifs {
    private val mRe = Regex("""\sm="(\{[^"]*\})"""")
    /** Three pages at once, the biggest pictures first. */
    suspend fun wide(q: String): List<GifHit>? = kotlinx.coroutines.coroutineScope {
        val p = listOf(0, 40, 80).map { n -> async { search(q, n) } }.awaitAll()
        if (p.all { it == null }) null else p.flatMap { it.orEmpty() }.distinctBy { it.full }.let { a -> a.filter { it.side >= 400 }.sortedByDescending { it.side.coerceAtMost(720) } + a.filter { it.side < 400 }.sortedByDescending { it.side } }
    }
    private val wRe = Regex("""expw=(\d+)"""); private val hRe = Regex("""exph=(\d+)"""); private val tRe = Regex("""(\d{2,4}) (?:x|×|&#215;) (\d{2,4})""")
    suspend fun search(q: String, first: Int = 0): List<GifHit>? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        runCatching {
            val qq = java.net.URLEncoder.encode((q.ifBlank { "movie reaction" }) + " gif", "UTF-8")
            val req = okhttp3.Request.Builder()
                .url("https://www.bing.com/images/async?q=$qq&first=$first&count=40&qft=+filterui:photo-animatedgif&adlt=strict&mmasync=1")
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36")
                .header("Accept-Language", "en-US,en;q=0.9").build()
            val html = Api.http.newCall(req).execute().use { r -> if (!r.isSuccessful) return@runCatching null; r.body?.string().orEmpty() }
            val found = mRe.findAll(html).toList()
            found.mapIndexedNotNull { n, mr ->
                // The size stands in the same card: in its link, or as "480 x 270".
                val card = html.substring((mr.range.first - 700).coerceAtLeast(if (n > 0) found[n - 1].range.last else 0), found.getOrNull(n + 1)?.range?.first ?: (mr.range.last + 2500).coerceAtMost(html.length))
                fun num(m: MatchResult?, g: Int = 1) = m?.groupValues?.get(g)?.toIntOrNull() ?: 0
                val side = minOf(num(wRe.find(card)), num(hRe.find(card))).takeIf { it > 0 } ?: tRe.find(card)?.let { minOf(num(it, 1), num(it, 2)) } ?: 0
                val js = mr.groupValues[1].replace("&quot;", "\"").replace("&amp;", "&")
                val o = runCatching { Api.json.parseToJsonElement(js).jsonObject }.getOrNull() ?: return@mapIndexedNotNull null
                val full = o["murl"]?.jsonPrimitive?.contentOrNull ?: return@mapIndexedNotNull null
                val thumb = o["turl"]?.jsonPrimitive?.contentOrNull ?: full
                if (!full.startsWith("http")) return@mapIndexedNotNull null
                // The grid plays the real GIF when the address is one (the search's own thumbnail is a still picture).
                val animated = full.substringBefore('?').lowercase().let { it.endsWith(".gif") || it.endsWith(".webp") }
                GifHit(full, if (animated) full else thumb, full, side)
            }.distinctBy { it.full }.take(40)
        }.getOrNull()
    }

    /** A pasted link as a picture link: Tenor / GIPHY pages become their GIF file; direct links stay as they are. */
    suspend fun resolve(link: String): String? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val u = link.trim()
        if (!u.startsWith("http")) return@withContext null
        val path = u.substringBefore('?').lowercase()
        if (path.endsWith(".gif") || path.endsWith(".webp") || path.endsWith(".png") || path.endsWith(".jpg") || path.endsWith(".jpeg") || path.endsWith(".mp4")) return@withContext u
        runCatching {
            val html = Api.http.newCall(okhttp3.Request.Builder().url(u).header("User-Agent", "Mozilla/5.0").build()).execute().use { it.body?.string().orEmpty() }
            Regex("""https://media[0-9]*\.(?:tenor|giphy)\.com/[^"'\s<>]+?\.gif""").find(html)?.value
                ?: Regex("""<meta[^>]+property="og:image"[^>]+content="([^"]+)"""").find(html)?.groupValues?.get(1)
        }.getOrNull()
    }
}

/** The web's and Tenor's big ones first, GIPHY's between them; what is known to be tiny is left out. */
internal fun mixGifs(web: List<GifHit>, tenor: List<GifHit>, giphy: List<GifHit>): List<GifHit> {
    val g = giphy.filter { it.side == 0 || it.side >= 320 }.sortedByDescending { it.side.coerceAtMost(720) }
    val moving = web.filter { h -> h.full.substringBefore('?').lowercase().let { it.endsWith(".gif") || it.endsWith(".webp") } }
    val w = if (moving.size + tenor.size + g.size >= 8) moving else web
    return (0 until maxOf(w.size, tenor.size, g.size)).flatMap { listOfNotNull(w.getOrNull(it), tenor.getOrNull(it), g.getOrNull(it)) }.distinctBy { it.full }
}

/**
 * Profile picture from a GIF search: type or tap a suggestion, tap a GIF to see it inside the round frame, then
 * "Use this GIF". Needs a free GIPHY key (Settings › Integrations), shared with your settings.
 */
@Composable
fun GifPicker(vm: AppViewModel, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val texts by vm.texts.collectAsStateWithLifecycle()
    val key = texts["giphyKey"].orEmpty().trim()
    val uri = LocalUriHandler.current
    var q by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<GifHit>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var sel by remember { mutableStateOf<GifHit?>(null) }
    var link by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    LaunchedEffect(q, key) {
        delay(if (q.isBlank()) 0 else 450) // wait for typing to pause
        loading = true
        // No key needed: the built-in GIF search; GIPHY results are added when you have a key.
        // Tenor, the web search and GIPHY (with a key) all at once; whatever answers fills the grid.
        val (tn, web, gi) = kotlinx.coroutines.coroutineScope {
            val a = async { TenorWeb.search(q) }; val b = async { WebGifs.search(q) }
            val c = async { if (key.isNotEmpty()) Giphy.search(key, q) else null }
            Triple(a.await(), b.await(), c.await())
        }
        failed = tn == null && web == null && gi == null
        hits = mixGifs(web.orEmpty(), tn.orEmpty(), gi.orEmpty())
        if (hits.isEmpty()) ActLog.add("GIF", "no results for \"$q\" (tenor ${tn?.size ?: "x"}, web ${web?.size ?: "x"}, giphy ${gi?.size ?: "-"})")
        loading = false
    }
    PremiumAlert(
        onDismissRequest = onDismiss,
        title = { Text("Choose a GIF") },
        text = {
            Column(Modifier.fillMaxWidth()) {

                // Preview in the round profile frame.
                Box(Modifier.fillMaxWidth().padding(bottom = 10.dp), Alignment.Center) {
                    Box(Modifier.size(140.dp).clip(CircleShape).background(Color(0xFF22252E)).border(2.dp, Color.White, CircleShape), Alignment.Center) {
                        val s = sel
                        if (s != null) AsyncImage(s.full, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        else Text("Tap a GIF", fontSize = 12.sp, color = Color(0xFF9AA3B5))
                    }
                }
                OutlinedTextField(q, { q = it.take(40) }, Modifier.fillMaxWidth().tvOkKeyboard(), singleLine = true, placeholder = { Text("Search GIFs") },
                    shape = RoundedCornerShape(12.dp), keyboardOptions = tvKeyboard())
                // Or paste any GIF link (Tenor, GIPHY or a direct .gif link).
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(link, { link = it.trim() }, Modifier.weight(1f).tvOkKeyboard(), singleLine = true, placeholder = { Text("…or paste a GIF link", fontSize = 13.sp) },
                        shape = RoundedCornerShape(12.dp), keyboardOptions = tvKeyboard())
                    TextButton({ scope.launch { val r = WebGifs.resolve(link); if (r != null) sel = GifHit(r, r, r) else Snack.show("That link isn't a picture") } }, enabled = link.startsWith("http")) { Text("Preview") }
                }
                Row(Modifier.padding(top = 8.dp).horizontalScroll(androidx.compose.foundation.rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("avengers", "anime", "cats", "reaction", "cars", "dance").forEach { c ->
                        Text(c, Modifier.clip(RoundedCornerShape(14.dp)).background(if (q == c) Color.White else Color(0x1FFFFFFF)).clickable { q = c }
                            .padding(horizontal = 10.dp, vertical = 5.dp), fontSize = 12.sp, color = if (q == c) Color.Black else Color.White)
                    }
                }
                Box(Modifier.fillMaxWidth().height(360.dp).padding(top = 10.dp)) {
                    when {
                        loading && hits.isEmpty() -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                        !loading && hits.isEmpty() && !failed -> Text("No GIFs for \"$q\" — try another word.", Modifier.align(Alignment.Center), fontSize = 13.sp, color = Color(0xFF9AA3B5))
                        failed -> Text("Couldn't search right now. Paste a GIF link instead.", Modifier.align(Alignment.Center), fontSize = 13.sp, color = Color(0xFFFF8A80))
                        // Two big tiles a row, each playing the full GIF (Tenor's tiny previews drop frames and looked
                        // sped up); the player keeps each frame's real time, so it moves like the film scene.
                        else -> LazyVerticalGrid(GridCells.Fixed(2), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(hits, key = { it.id }) { h ->
                                AsyncImage(if (h.id.startsWith("t_")) h.full else h.preview, null,
                                    Modifier.aspectRatio(1f).clip(RoundedCornerShape(10.dp)).background(Color(0xFF22252E))
                                        .then(if (sel?.id == h.id) Modifier.border(3.dp, Color.White, RoundedCornerShape(10.dp)) else Modifier)
                                        .clickable { sel = h },
                                    contentScale = ContentScale.Crop)
                            }
                        }
                    }
                }
                Text(if (key.isNotEmpty()) "GIFs from the web and GIPHY" else "GIFs from the web · add a GIPHY key in Integrations for more", Modifier.fillMaxWidth().padding(top = 6.dp), fontSize = 11.sp, color = Color(0xFF9AA3B5))
            }
        },
        confirmButton = { TextButton({ sel?.let { onPick(it.full) } }, enabled = sel != null) { Text("Use this GIF") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}
