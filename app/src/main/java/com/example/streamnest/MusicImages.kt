package com.example.streamnest

import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import java.util.concurrent.ConcurrentHashMap

/** musicFix1 · the accent colour of the Music look. Default #E50914; the look code can set it. */
object MusicFix1 {
    val accent: Color get() = MusicLook.current.value.accent
}

/** musicFix1 · sharp YouTube pictures: address rules and the video-frame fallback chain. */
object MusicImages {
    // i.ytimg.com, i1..i9.ytimg.com, /vi/ and /vi_webp/, with or without "?sqp=..."
    private val frame = Regex("^https?://i[1-9]?\\.ytimg\\.com/vi(?:_webp)?/([^/?#]+)/")
    // 0.9.59: every Google picture server that takes a size after "=" (lh3-lh6, yt3 .googleusercontent.com, yt3.ggpht.com).
    private val sized = Regex("^https?://[a-z0-9-]+\\.(?:googleusercontent|ggpht)\\.com/", RegexOption.IGNORE_CASE)
    /** 0.9.59: YouTube Music moved covers to yt3.googleusercontent.com. Only lh3 and yt3.ggpht were sized up, so list covers stayed 60-226 px. */
    fun canSize(url: String?): Boolean = url != null && sized.containsMatchIn(url)

    /** "yt3.googleusercontent.com w1200-h1200-l90-rj": which picture a song really shows, for the log. */
    fun tag(url: String?): String {
        if (url.isNullOrBlank()) return "no picture"
        val host = url.substringAfter("://").substringBefore('/')
        return host + " " + (if (canSize(url)) url.substringAfter('=', "no size") else url.substringBefore('?').substringAfterLast('/')).take(30)
    }

    /** Frame addresses that already answered "not found" (so a scrolled-back card doesn't ask again). */
    val bad: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** The chain for a video frame: maxresdefault -> hq720 -> sddefault -> hqdefault. Null when [url] is not a video frame. */
    fun frames(url: String?): List<String>? {
        val id = url?.let { frame.find(it)?.groupValues?.get(1) } ?: return null
        return listOf("maxresdefault", "hq720", "sddefault", "hqdefault").map { "https://i.ytimg.com/vi/$id/$it.jpg" }
    }

    fun startStep(chain: List<String>): Int {
        val i = chain.indexOfFirst { it !in bad }
        return if (i < 0) chain.lastIndex else i
    }

    /** What ytHd() / hd() return. Video frames stay at hq720 here (notification and widget pictures); [HdImage] walks the chain. */
    fun hd(url: String?, wide: Boolean, px: Int): String? {
        if (url.isNullOrBlank()) return url
        frames(url)?.let { return it[1] }
        if (canSize(url))
            return url.substringBefore("=") + if (wide) "=w1280-h720" else "=w$px-h$px-l90-rj"
        return url
    }
}

/**
 * A YouTube picture at display time: the address goes through ytHd() (so old saved small addresses become sharp), and a
 * video frame that is missing (404) falls back maxresdefault -> hq720 -> sddefault -> hqdefault. Crops the middle.
 * With the switch off it is the plain image, as before.
 */
@Composable
fun HdImage(url: String?, description: String?, modifier: Modifier = Modifier, wide: Boolean = false, px: Int = 1080, artist: String = "") {
    val chain = remember(url) { if (Feature.musicFix1) MusicImages.frames(url) else null }
    var step by remember(url) { mutableIntStateOf(chain?.let { MusicImages.startStep(it) } ?: 0) }
    // All sizes failed: show the address we were given (never an empty, blurry placeholder).
    var givenUp by remember(url) { mutableStateOf(false) }
    // 0.9.16: a size that failed for a network reason (the very first pictures, many at once) is tried again twice
    // before the next, smaller size. Stepping down at once is why the first poster stayed blurry.
    var tries by remember(url) { mutableIntStateOf(0) }
    if (url.isNullOrBlank()) return
    val base = when {
        !Feature.musicFix1 -> url
        givenUp -> url
        chain != null -> chain[step.coerceIn(0, chain.lastIndex)]
        else -> ytHd(url, wide, px)
    }
    // 0.9.18/0.9.19: a song whose big video pictures are missing (maxres and hq720 not found) would end on hqdefault,
    // a small 480×360 frame with black bars, blown up = the blurry posters. Square covers then use the song's own
    // album art from YouTube Music at full size instead (also when every size failed = the black tiles).
    var albumArt by remember(url) { mutableStateOf<String?>(null) }
    val wantArt = chain != null && (givenUp || (!wide && step >= 2))
    if (wantArt) androidx.compose.runtime.LaunchedEffect(url, wantArt) {
        val id = url.substringAfter("/vi/").substringAfter("/vi_webp/").substringBefore('/')
        albumArt = runCatching { YtMusic.songArt(id) }.getOrNull()?.let { MusicImages.hd(it, wide, px.coerceAtLeast(544)) }
            // 0.9.26: no album art on YouTube Music (music videos): the iTunes cover, else the small frame stays.
            ?: if (!wide && !description.isNullOrBlank()) runCatching { ItunesArt.cover(description, artist, null) }.getOrNull() else null
    }
    // A picture that isn't a video frame and fails: try the address exactly as given once (never stay black).
    var raw by remember(url) { mutableStateOf(false) }
    val model = albumArt ?: if (raw) url else if (tries > 0) "$base#r$tries" else base   // the part after # never reaches the server
    // 0.9.21: sd/hq frames are 4:3 with black bars above and below the 16:9 picture. In a square cover, zoom 4/3 so
    // the square is cut from the picture itself (no bars). Wide covers already cut them with Crop.
    val barred = albumArt == null && !wide && (model?.contains("/sddefault") == true || model?.contains("/hqdefault") == true)
    androidx.compose.foundation.layout.Box(modifier.then(androidx.compose.ui.Modifier.clipToBounds())) {
    // 0.9.31: decode at the asked size (px), not at the laid-out size: the cover ring lays cards out small and scales
    // them up with graphicsLayer, so Coil decoded tiny bitmaps that were then blown up (the blocky, blurry posters).
    val ictx = androidx.compose.ui.platform.LocalContext.current
    val req = remember(model, px) { coil.request.ImageRequest.Builder(ictx).data(model).size(px).precision(coil.size.Precision.EXACT).crossfade(180).build() }
    AsyncImage(req, description, androidx.compose.ui.Modifier.matchParentSize().then(if (barred) androidx.compose.ui.Modifier.graphicsLayer { scaleX = 1.34f; scaleY = 1.34f } else androidx.compose.ui.Modifier), contentScale = ContentScale.Crop, onError = {
        if (chain == null && !raw && base != url) { raw = true; MusicLog.add("cover: sized picture failed, using the original address") }
        if (chain != null && !givenUp) {
            // Only a real "not found" marks a size as missing for good. A network hiccup (slow first load, the
            // first song picked) used to mark every size bad, so that song stayed on the small blurry picture.
            val notFound = (it.result.throwable as? coil.network.HttpException)?.response?.code == 404
            if (notFound) { if (MusicImages.bad.size > 500) MusicImages.bad.clear(); MusicImages.bad.add(chain[step.coerceIn(0, chain.lastIndex)]) }
            if (!notFound && tries < 2) { tries++; MusicLog.add("cover: ${base.orEmpty().substringAfterLast('/')} failed (network), trying it again") }
            else {
                tries = 0
                if (step < chain.lastIndex) {
                    MusicLog.add("cover: ${base.orEmpty().substringAfterLast('/')} ${if (notFound) "not found" else "failed"}, trying the next size")
                    step++
                } else { givenUp = true; MusicLog.add("cover: no size found for ${base.orEmpty().substringAfter("/vi/").substringBefore('/')}, using the original") }
            }
        }
    })
    }
}
