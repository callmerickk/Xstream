package com.example.streamnest

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.Serializable

@Serializable enum class YtmKind { SONG, VIDEO, ALBUM, SINGLE, PLAYLIST, ARTIST, PODCAST, EPISODE }
enum class YtmStyle { SPEED_DIAL_GRID, QUICK_PICKS, SQUARE_CAROUSEL, WIDE_VIDEO_CAROUSEL, LIST, COMMUNITY_PLAYLIST, BIG_DISCOVER, EXPLORE_TILES, RANKED }

@Serializable data class YtmItem(
    val kind: YtmKind, val id: String, val title: String, val subtitle: String, val thumb: String?,
    val playlistId: String? = null, val params: String? = null, val durationMs: Long = 0,
    val explicit: Boolean = false, val hasVideo: Boolean = false, val counterpartId: String? = null,
)
/** 0.9.19: a cover for any song even when the answer had no picture (the video frame; HdImage then finds the album art). */
fun YtmItem.coverUrl(): String? = thumb?.takeIf { it.isNotBlank() }
    ?: if (kind == YtmKind.SONG || kind == YtmKind.VIDEO) "https://i.ytimg.com/vi/${id.removePrefix("yt:")}/hqdefault.jpg" else null

data class YtmShelf(val title: String, val strapline: String?, val style: YtmStyle, val items: List<YtmItem>, val moreBrowseId: String?)
data class YtmPage(val shelves: List<YtmShelf>, val items: List<YtmItem> = emptyList(), val continuation: String? = null, val title: String? = null,
    /** Mood chips (label, browse params) on Home. */ val chips: List<Pair<String, String>> = emptyList(), val header: YtmItem? = null)
data class YtmNext(val queue: List<YtmItem>, val continuation: String?, val lyricsBrowseId: String?, val relatedBrowseId: String?, val chips: List<Pair<String, String>>,
    /** song id → its other version (Song ↔ Video). */ val counterparts: Map<String, String> = emptyMap(), val title: String? = null)

object YtMusic {
    const val CLIENT_VERSION = "1.20241023.01.00"
    private const val TTL = 30L * 60L * 1000L
    private const val BASE = "https://music.youtube.com/youtubei/v1/"
    private data class Cached(val at: Long, val page: YtmPage)
    private val cache = ConcurrentHashMap<String, Cached>()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun JsonElement.obj() = this as? JsonObject
    private fun JsonElement.str() = (this as? JsonPrimitive)?.contentOrNull
    private fun JsonElement.arr() = this as? JsonArray
    private fun JsonObject.str(key: String) = this[key]?.str()
    private fun JsonObject.obj(key: String) = this[key]?.obj()
    private fun JsonObject.arr(key: String) = this[key]?.arr()
    private fun JsonObject.text(key: String) = textOf(this[key])

    private fun textOf(el: JsonElement?): String? {
        if (el == null) return null
        val o = el.obj()
        if (o != null) {
            o.str("simpleText")?.let { return it }
            o.arr("runs")?.mapNotNull { it.obj()?.str("text") }?.joinToString("")?.takeIf { it.isNotBlank() }?.let { return it }
            o.obj("text")?.let { return textOf(it) }
            // A column wrapper ({"musicResponsiveListItemFlexColumnRenderer": {"text": …}}): the artist line of Quick picks.
            o.obj("musicResponsiveListItemFlexColumnRenderer")?.let { return textOf(it) }
            o.obj("musicResponsiveListItemFixedColumnRenderer")?.let { return textOf(it) }
        }
        return el.str()
    }

    private fun walk(el: JsonElement, visit: (JsonObject) -> Unit) {
        when (el) {
            is JsonObject -> { visit(el); el.values.forEach { walk(it, visit) } }
            is JsonArray -> el.forEach { walk(it, visit) }
            else -> Unit
        }
    }

    /** 0.9.18: a song's own album art (googleusercontent, any size) when its video pictures are missing. */
    private val artCache = java.util.concurrent.ConcurrentHashMap<String, String>()
    /** 0.9.23: true when YouTube Music answered for this song and has no album art (so retrying is pointless). */
    fun knownNoArt(videoId: String) = artCache[videoId]?.isBlank() == true && noArtFresh(videoId)
    /** 0.9.23: "no album art" is believed for 10 minutes only, then YouTube Music is asked again. */
    private val noArtAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private fun noArtFresh(videoId: String) = System.currentTimeMillis() - (noArtAt[videoId] ?: 0L) < 10 * 60_000L
    suspend fun songArt(videoId: String): String? {
        artCache[videoId]?.let { if (it.isNotBlank()) return it; if (noArtFresh(videoId)) return null }
        val r = endpoint("next", buildJsonObject { put("videoId", videoId); put("isAudioOnly", true) })
            ?: run { MusicLog.add("cover: YouTube Music gave no answer for $videoId"); return null }
        // 0.9.21: only this song's own square album art, largest size; never artist avatars (ggpht)
        // and never another song's picture from elsewhere in the answer.
        var best: String? = null
        var bestW = -1
        walk(r) { o ->
            if (best == null && o.str("videoId") == videoId) o.obj("thumbnail")?.let { t ->
                walk(t) { x ->
                    val u = x.str("url") ?: return@walk
                    if (!u.contains(".googleusercontent.com/")) return@walk   // 0.9.59: also yt3.googleusercontent.com, where covers live now
                    val w = x.str("width")?.toIntOrNull() ?: 0
                    if (w > bestW) { bestW = w; best = u }
                }
            }
        }
        best = best?.let { Regex("=w\\d+-h\\d+.*$").replace(it, "") + "=w1200-h1200-l90-rj" }
        artCache[videoId] = best.orEmpty()
        if (best == null) noArtAt[videoId] = System.currentTimeMillis() else noArtAt.remove(videoId)
        MusicLog.add("cover: album art for $videoId ${if (best != null) "found" else "not found"}")
        return best
    }

    /** 0.9.16: forget every kept page (after signing in or out, so Home is the account's own at once). */
    fun clearCache() { cache.clear(); MusicLog.add("pages: kept copies cleared") }

    private suspend fun endpoint(endpoint: String, body: JsonObject, query: String = ""): JsonObject? = withContext(Dispatchers.IO) { runCatching {
        val visitor = YtDirect.visitorData()
        val ctx = buildJsonObject {
            putJsonObject("client") {
                put("clientName", "WEB_REMIX"); put("clientVersion", CLIENT_VERSION); put("hl", "en")
                put("gl", Locale.getDefault().country.ifBlank { "IN" })
                if (!visitor.isNullOrBlank()) put("visitorData", visitor)
            }
        }
        val request = buildJsonObject { put("context", ctx); body.forEach { (k, v) -> put(k, v) } }
        val req = Request.Builder().url(BASE + endpoint + "?prettyPrint=false" + query)
            .header("Origin", "https://music.youtube.com").header("Referer", "https://music.youtube.com/")
            .header("User-Agent", "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36")
            .header("X-Goog-Visitor-Id", visitor.orEmpty())
            .post(request.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .also { if (Feature.musicOrbit) YtmAuth.apply(it, MusicAccount.activeCookie()) }.build()
        YtDirect.http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) null else r.body?.string()?.let { json.parseToJsonElement(it).obj() }
        }
    }.onFailure { ActLog.add("MUSIC", "YouTube Music " + endpoint + ": " + it.message) }.getOrNull() }

    private fun context(browseId: String, continuation: String? = null, params: String? = null) = buildJsonObject {
        put("browseId", browseId)
        if (continuation != null) put("continuation", continuation)
        if (params != null) put("params", params)
    }

    private fun duration(text: String?): Long {
        if (text.isNullOrBlank()) return 0
        val parts = text.split(":").mapNotNull { it.toLongOrNull() }
        if (parts.isEmpty()) return 0
        var seconds = 0L
        parts.forEach { seconds = seconds * 60 + it }
        return seconds * 1000
    }

    private fun hd(url: String?, wide: Boolean = false): String? {
        if (url.isNullOrBlank()) return null
        if (Feature.musicFix1) return ytHd(url, wide)
        // Video frames: the 1280×720 picture (was a broken link: the old code kept "?sqp" in the path).
        if (url.contains("ytimg.com/vi/")) { val id = url.substringAfter("/vi/").substringBefore('/'); return "https://i.ytimg.com/vi/$id/hq720.jpg" }
        if (MusicImages.canSize(url))
            return url.substringBefore("=") + if (wide) "=w1280-h720" else "=w1080-h1080-l90-rj"
        return url
    }

    // musicFix1: only the item's own picture (never artist avatars or badges), and the largest one in it.
    private val ownThumbKeys = listOf("thumbnail", "thumbnailRenderer", "musicThumbnailRenderer", "croppedSquareThumbnailRenderer")
    private fun ownThumbArray(el: JsonElement?, depth: Int = 0): JsonArray? {
        val o = el as? JsonObject ?: return null
        o.arr("thumbnails")?.takeIf { it.isNotEmpty() }?.let { return it }
        if (depth >= 4) return null
        for (k in ownThumbKeys) ownThumbArray(o[k], depth + 1)?.let { return it }
        return null
    }
    private fun largestUrl(arr: JsonArray): String? {
        val all = arr.mapNotNull { it.obj() }.filter { !it.str("url").isNullOrBlank() }
        fun area(t: JsonObject) = ((t["width"] as? JsonPrimitive)?.longOrNull ?: 0L) * ((t["height"] as? JsonPrimitive)?.longOrNull ?: 0L)
        val best = all.filter { area(it) > 0 }.maxByOrNull { area(it) } ?: all.lastOrNull()
        return best?.str("url")
    }
    private fun thumb(o: JsonObject, wide: Boolean = false): String? {
        if (Feature.musicFix1) {
            val arr = ownThumbKeys.firstNotNullOfOrNull { k -> ownThumbArray(o[k], 1) }
            return hd(arr?.let { largestUrl(it) }, wide)
        }
        var result: String? = null
        walk(o) { x -> x.arr("thumbnails")?.forEach { t -> t.obj()?.str("url")?.let { result = it } } }
        return hd(result, wide)
    }

    private fun browseId(o: JsonObject): String? {
        var result: String? = null
        walk(o) { x -> if (result == null) result = x.obj("browseEndpoint")?.str("browseId") }
        return result
    }
    private fun videoId(o: JsonObject): String? {
        var result: String? = null
        walk(o) { x -> if (result == null) result = x.obj("watchEndpoint")?.str("videoId") ?: x.str("videoId") }
        return result
    }
    private fun playlistId(o: JsonObject): String? {
        var result: String? = null
        walk(o) { x -> if (result == null) result = x.obj("watchEndpoint")?.str("playlistId") ?: x.str("playlistId") }
        return result
    }
    private fun params(o: JsonObject): String? {
        var result: String? = null
        walk(o) { x -> if (result == null) result = x.obj("browseEndpoint")?.str("params") }
        return result
    }
    private fun strings(o: JsonObject): List<String> {
        val out = mutableListOf<String>()
        walk(o) { x ->
            x.str("simpleText")?.let { out += it }
            x.arr("runs")?.forEach { r -> r.obj()?.str("text")?.let { out += it } }
        }
        return out.distinct()
    }

    private fun videoType(o: JsonObject): String {
        var t = ""
        walk(o) { x -> if (t.isEmpty()) x.str("musicVideoType")?.let { t = it } }
        return t
    }

    private fun item(o: JsonObject): YtmItem? {
        // The item's own target: its navigationEndpoint first (an album card also holds a play button for its songs).
        val nav = o.obj("navigationEndpoint")
            ?: o.arr("flexColumns")?.firstNotNullOfOrNull { c -> var e: JsonObject? = null; walk(c) { x -> if (e == null) e = x.obj("navigationEndpoint") }; e }
        val navBrowse = nav?.obj("browseEndpoint")?.str("browseId")
        val navVideo = nav?.obj("watchEndpoint")?.str("videoId")
        val video = navVideo ?: if (navBrowse == null) (o.str("videoId") ?: o.obj("playlistItemData")?.str("videoId") ?: videoId(o)) else null
        val browse = navBrowse ?: if (video == null) browseId(o) else null
        val title = o.obj("title")?.let(::textOf)
            ?: o.arr("flexColumns")?.firstOrNull()?.let(::textOf)
            ?: strings(o).firstOrNull()?.takeIf { it.length in 1..180 } ?: return null
        val subtitle = o.obj("subtitle")?.let(::textOf)
            ?: o.obj("longBylineText")?.let(::textOf)
            ?: o.arr("flexColumns")?.drop(1)?.mapNotNull { textOf(it) }?.filter { it.isNotBlank() }?.joinToString(" • ")
            ?: ""
        val vt = videoType(o)
        val kind = when {
            video != null && (vt.contains("OMV") || vt.contains("UGC") || subtitle.startsWith("Video")) -> YtmKind.VIDEO
            video != null -> YtmKind.SONG
            browse?.startsWith("UC") == true -> YtmKind.ARTIST
            browse?.startsWith("MPRE") == true -> if (subtitle.startsWith("Single")) YtmKind.SINGLE else YtmKind.ALBUM
            browse?.startsWith("MPSP") == true -> YtmKind.PODCAST
            else -> YtmKind.PLAYLIST
        }
        val length = o.obj("lengthText")?.let(::textOf) ?: o.obj("duration")?.let(::textOf)
            ?: o.arr("fixedColumns")?.firstOrNull()?.let(::textOf)
        val id = video ?: browse ?: return null
        return YtmItem(kind, id, title, subtitle, thumb(o, kind == YtmKind.VIDEO), playlistId(o), params(o),
            duration(length), false, kind == YtmKind.VIDEO)
    }

    private val renderers = listOf("musicResponsiveListItemRenderer", "musicTwoRowItemRenderer", "musicVideoRenderer",
        "playlistPanelVideoRenderer", "musicMultiRowListItemRenderer", "musicNavigationButtonRenderer")

    /** Only real item cards (never their parent sections, which used to come out with the wrong titles). */
    private fun extractItems(root: JsonObject): List<YtmItem> {
        val out = LinkedHashMap<String, YtmItem>()
        walk(root) { o ->
            renderers.forEach { k -> o.obj(k)?.let { r -> item(r)?.let { out.putIfAbsent(it.kind.name + ":" + it.id, it) } } }
        }
        return out.values.toList()
    }

    private fun chips(root: JsonObject): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        walk(root) { o ->
            o.obj("chipCloudChipRenderer")?.let { c ->
                val label = c.obj("text")?.let(::textOf) ?: return@let
                val params = c.obj("navigationEndpoint")?.obj("browseEndpoint")?.str("params") ?: return@let
                out += label to params
            }
        }
        return out.distinctBy { it.first }
    }

    /** 0.9.19: the last page's sections and how each is drawn (logged once per load, to see what YouTube Music sent). */
    private val shapes = java.util.Collections.synchronizedList(mutableListOf<String>())
    private fun extractShelves(root: JsonObject): List<YtmShelf> {
        val shelves = mutableListOf<YtmShelf>()
        walk(root) { wrapper ->
            val key = listOf("musicCarouselShelfRenderer", "musicShelfRenderer", "musicImmersiveCarouselShelfRenderer", "gridRenderer", "musicPlaylistShelfRenderer")
                .firstOrNull { wrapper[it]?.obj() != null } ?: return@walk
            val o = wrapper.obj(key) ?: return@walk
            val title = o.obj("header")?.let { h ->
                h.obj("musicCarouselShelfBasicHeaderRenderer")?.obj("title")?.let(::textOf)
                    ?: h.obj("musicShelfHeaderRenderer")?.obj("title")?.let(::textOf)
                    ?: h.obj("gridHeaderRenderer")?.obj("title")?.let(::textOf)
            } ?: o.obj("title")?.let(::textOf) ?: (if (key == "gridRenderer" || key == "musicPlaylistShelfRenderer") "" else null) ?: return@walk
            val items = extractItems(o).distinctBy { it.id }
            if (items.isEmpty()) return@walk
            val wide = items.any { it.kind == YtmKind.VIDEO }
            // 0.9.19: draw each the way YouTube Music does: rows of songs in a carousel = paged 4-row grid (Song mixes,
            // Covers and remixes, Quick picks), "Trending" = numbered list, mixes for you = big cards.
            val rows = o.arr("contents")?.count { it.obj()?.obj("musicResponsiveListItemRenderer") != null || it.obj()?.obj("musicMultiRowListItemRenderer") != null } ?: 0
            val strap = o.obj("header")?.obj("musicCarouselShelfBasicHeaderRenderer")?.obj("strapline")?.let(::textOf)
            val songsOnly = items.all { it.kind == YtmKind.SONG || it.kind == YtmKind.VIDEO }
            val style = when {
                title.contains("trending", true) && songsOnly -> YtmStyle.RANKED
                title.contains("quick pick", true) || (key == "musicCarouselShelfRenderer" && rows >= 4) -> YtmStyle.QUICK_PICKS
                title.contains("community", true) -> YtmStyle.COMMUNITY_PLAYLIST
                title.contains("discover", true) || title.contains("mixed for you", true) -> YtmStyle.BIG_DISCOVER
                wide -> YtmStyle.WIDE_VIDEO_CAROUSEL
                key.contains("Shelf") && key != "musicCarouselShelfRenderer" -> YtmStyle.LIST
                else -> YtmStyle.SQUARE_CAROUSEL
            }
            shapes += "$title ($key${if (rows > 0) ", $rows rows" else ""} → ${style.name.lowercase()})"
            shelves += YtmShelf(title, strap?.uppercase(), style, items, browseId(o.obj("header") ?: o))
        }
        return shelves.distinctBy { it.title }
    }

    /** The PAGE's next-part token (0.9.16: the first token found used to be a single row's own, so Home stopped
     *  after its first sections). */
    private fun continuation(root: JsonObject): String? {
        fun fromList(o: JsonObject?): String? = o?.arr("continuations")?.firstNotNullOfOrNull { c ->
            c.obj()?.obj("nextContinuationData")?.str("continuation") ?: c.obj()?.obj("reloadContinuationData")?.str("continuation") }
        var token: String? = null
        walk(root) { o ->
            if (token == null) token = fromList(o.obj("sectionListRenderer")) ?: fromList(o.obj("sectionListContinuation"))
                ?: fromList(o.obj("musicPlaylistShelfRenderer")) ?: fromList(o.obj("musicPlaylistShelfContinuation"))
                ?: fromList(o.obj("gridRenderer")) ?: fromList(o.obj("gridContinuation"))
        }
        if (token == null) walk(root) { o ->   // newer answers: a continuation item at the end of the list
            if (token == null) token = o.obj("continuationItemRenderer")?.obj("continuationEndpoint")?.obj("continuationCommand")?.str("token")
        }
        return token
    }

    private suspend fun cached(key0: String, block: suspend () -> YtmPage): YtmPage {
        val key = (if (Feature.musicOrbit) YtmAuth.cacheScope() + "|" else "") + key0   // one copy per signed-in account
        cache[key]?.takeIf { System.currentTimeMillis() - it.at < TTL }?.let { MusicLog.add("page ${key.take(80)} (kept copy)"); return it.page }
        val t0 = System.currentTimeMillis()
        val page = block()
        val n = page.items.size + page.shelves.sumOf { it.items.size }
        MusicLog.add("page ${key.take(80)} loaded in ${System.currentTimeMillis() - t0} ms · ${page.shelves.size} rows, $n items" + if (n == 0) " · EMPTY (nothing found)" else "")   // 0.9.8
        cache[key] = Cached(System.currentTimeMillis(), page)
        return page
    }

    /** 0.9.21: songs YouTube said are removed (Video unavailable) are left out of Home and its hero card. */
    suspend fun home(continuation: String? = null, params: String? = null): YtmPage = homeAll(continuation, params).let { p ->
        if (YtDirect.removed.isEmpty()) p
        else p.copy(shelves = p.shelves.map { sh -> sh.copy(items = sh.items.filter { it.id !in YtDirect.removed }) }.filter { it.items.isNotEmpty() },
            items = p.items.filter { it.id !in YtDirect.removed })
    }
    private suspend fun homeAll(continuation: String? = null, params: String? = null): YtmPage = cached("home:" + continuation.orEmpty() + ":" + params.orEmpty()) {
        val r = withContext(Dispatchers.IO) {
            if (continuation != null) endpoint("browse", buildJsonObject { }, "&ctoken=$continuation&continuation=$continuation&type=next")
            else endpoint("browse", buildJsonObject { put("browseId", "FEmusic_home"); if (params != null) put("params", params) })
        } ?: return@cached YtmPage(emptyList())
        shapes.clear()
        val sh = extractShelves(r); val next = continuation(r)
        MusicLog.add("home ${if (continuation == null) "first part" else "next part"}: ${shapes.size} sections — ${shapes.joinToString("; ").take(900)} · more: ${if (next != null) "yes" else "no"}")
        YtmPage(sh, extractItems(r), next, chips = chips(r))
    }
    suspend fun explore(): YtmPage = browsePage("FEmusic_explore", "explore")
    suspend fun newReleases(): YtmPage = browsePage("FEmusic_new_releases", "new")
    suspend fun charts(country: String = Locale.getDefault().country.ifBlank { "IN" }): YtmPage = cached("charts:" + country) {
        val r = withContext(Dispatchers.IO) { endpoint("browse", buildJsonObject { put("browseId", "FEmusic_charts") }) }
            ?: return@cached YtmPage(emptyList())
        YtmPage(extractShelves(r), extractItems(r), title = "Charts")
    }
    suspend fun moods(): YtmPage = browsePage("FEmusic_moods_and_genres", "moods")
    suspend fun moodPage(params: String): YtmPage = cached("mood:" + params) {
        val r = withContext(Dispatchers.IO) { endpoint("browse", buildJsonObject { put("browseId", "FEmusic_moods_and_genres"); put("params", params) }) }
            ?: return@cached YtmPage(emptyList())
        YtmPage(extractShelves(r), extractItems(r))
    }
    private suspend fun browsePage(id: String, key: String): YtmPage = cached(key) {
        val r = withContext(Dispatchers.IO) { endpoint("browse", context(id)) } ?: return@cached YtmPage(emptyList())
        YtmPage(extractShelves(r), extractItems(r), continuation(r))
    }

    suspend fun searchSuggestions(q: String): List<String> = withContext(Dispatchers.IO) {
        val r = endpoint("music/get_search_suggestions", buildJsonObject { put("input", q) }) ?: return@withContext emptyList()
        strings(r).filter { it.isNotBlank() }.distinct().take(8)
    }
    /** musicSearch2: the text suggestions as whole lines (the search words of each, not its bold / plain pieces). */
    suspend fun suggestionTexts(q: String): List<String> = withContext(Dispatchers.IO) {
        val r = endpoint("music/get_search_suggestions", buildJsonObject { put("input", q) }) ?: return@withContext emptyList()
        val out = LinkedHashSet<String>()
        walk(r) { o ->
            o.obj("searchSuggestionRenderer")?.let { s ->
                val text = s.obj("navigationEndpoint")?.obj("searchEndpoint")?.str("query") ?: s.obj("suggestion")?.let(::textOf)
                text?.trim()?.takeIf { it.isNotEmpty() }?.let { out += it }
            }
        }
        if (out.isEmpty()) MusicLog.add("suggestions for \"${q.take(40)}\": no text rows in the answer")
        out.toList().take(10)
    }
    private val filters = mapOf("all" to null, "songs" to "EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D",
        "videos" to "EgWKAQIQAWoKEAkQBRAKEAMQBA%3D%3D", "albums" to "EgWKAQIYAWoKEAkQBRAKEAMQBA%3D%3D",
        "artists" to "EgWKAQIgAWoKEAkQBRAKEAMQBA%3D%3D", "playlists" to "EgWKAQIoAWoKEAkQBRAKEAMQBA%3D%3D")
    suspend fun search(q: String, filter: String = "all"): YtmPage = cached("search:" + filter + ":" + q.lowercase()) {
        val r = withContext(Dispatchers.IO) { endpoint("search", buildJsonObject {
            put("query", q); filters[filter.lowercase()]?.let { put("params", it) }
        }) } ?: return@cached YtmPage(emptyList())
        YtmPage(extractShelves(r), extractItems(r), continuation(r), q)
    }
    /**
     * musicSearch2: a search the way YouTube Music does it. [params] = the code of a chip (null = All). The answer's own
     * chips (label → code) come back in `chips`, and the "Top result" card (a song, album, artist...) in `header`.
     */
    suspend fun searchFull(q: String, params: String? = null): YtmPage = cached("searchfull:" + (params ?: "all") + ":" + q.lowercase()) {
        val r = withContext(Dispatchers.IO) { endpoint("search", buildJsonObject {
            put("query", q); if (params != null) put("params", params)
        }) } ?: return@cached YtmPage(emptyList())
        val chipList = mutableListOf<Pair<String, String>>()
        walk(r) { o ->
            o.obj("chipCloudChipRenderer")?.let { c ->
                val label = c.obj("text")?.let(::textOf) ?: return@let
                val code = c.obj("navigationEndpoint")?.obj("searchEndpoint")?.str("params") ?: return@let
                chipList += label to code
            }
        }
        var top: YtmItem? = null
        walk(r) { o ->
            if (top == null) o.obj("musicCardShelfRenderer")?.let { c ->
                // The card's own target is in its title; its song list (below the title) must not be mistaken for it.
                val nav = c.obj("title")?.arr("runs")?.firstNotNullOfOrNull { it.obj()?.obj("navigationEndpoint") }
                if (nav != null) {
                    val own = buildJsonObject {
                        c["title"]?.let { put("title", it) }; c["subtitle"]?.let { put("subtitle", it) }
                        c["thumbnail"]?.let { put("thumbnail", it) }; put("navigationEndpoint", nav)
                    }
                    top = item(own)
                }
            }
        }
        MusicLog.add("search \"${q.take(40)}\" ${if (params == null) "all" else "chip"}: ${chipList.size} chips, top result " +
            (top?.let { "\"${it.title.take(40)}\" (${it.kind.name.lowercase()})" } ?: "none"))
        YtmPage(extractShelves(r), extractItems(r), continuation(r), q, chipList.distinctBy { it.first }, top)
    }
    suspend fun browse(browseId: String): YtmPage = cached("browse:" + browseId) {
        val r = withContext(Dispatchers.IO) { endpoint("browse", context(browseId)) } ?: return@cached YtmPage(emptyList())
        var head: YtmItem? = null
        walk(r) { o ->
            if (head == null) listOf("musicImmersiveHeaderRenderer", "musicVisualHeaderRenderer", "musicDetailHeaderRenderer", "musicResponsiveHeaderRenderer")
                .firstNotNullOfOrNull { o.obj(it) }?.let { h ->
                    head = YtmItem(if (browseId.startsWith("UC")) YtmKind.ARTIST else YtmKind.ALBUM, browseId,
                        h.obj("title")?.let(::textOf) ?: "", listOfNotNull(h.obj("subtitle")?.let(::textOf), h.obj("secondSubtitle")?.let(::textOf)).joinToString(" • "),
                        thumb(h, browseId.startsWith("UC")))
                }
        }
        YtmPage(extractShelves(r), extractItems(r), continuation(r), head?.title ?: browseId, header = head)
    }

    /** 0.9.59: the album a song is from (the link in its own line of the queue answer), or null (e.g. a music video). */
    suspend fun albumOf(song: YtmItem): YtmItem? = withContext(Dispatchers.IO) {
        val vid = song.id.removePrefix("yt:")
        val r = endpoint("next", buildJsonObject { put("videoId", vid); put("isAudioOnly", true) }) ?: return@withContext null
        var id: String? = null; var name: String? = null
        walk(r) { o ->
            o.obj("playlistPanelVideoRenderer")?.takeIf { id == null && it.str("videoId") == vid }?.let { p ->
                walk(p) { x ->
                    val b = x.obj("navigationEndpoint")?.obj("browseEndpoint")?.str("browseId")
                    if (b?.startsWith("MPREb") == true) { if (id == null) id = b; if (name == null) name = x.str("text") }
                }
            }
        }
        MusicLog.add("album of \"${song.title}\": ${if (id != null) "found" else "none"}")
        id?.let { YtmItem(YtmKind.ALBUM, it, name ?: song.title, song.subtitle, song.thumb) }
    }
    suspend fun next(videoId: String, playlistId: String? = null, params: String? = null): YtmNext = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("videoId", videoId); if (playlistId != null) put("playlistId", playlistId); if (params != null) put("params", params)
        }
        val r = endpoint("next", body) ?: return@withContext YtmNext(emptyList(), null, null, null, emptyList())
        var lyrics: String? = null; var related: String? = null
        walk(r) { o ->
            val id = o.obj("browseEndpoint")?.str("browseId")
            if (id?.startsWith("MPLY") == true) lyrics = id
            if (id?.startsWith("MPTR") == true) related = id
        }
        val counterparts = HashMap<String, String>()
        walk(r) { o ->
            o.obj("playlistPanelVideoWrapperRenderer")?.let { w ->
                val a = w.obj("primaryRenderer")?.obj("playlistPanelVideoRenderer")?.str("videoId")
                val b = w.arr("counterpart")?.firstOrNull()?.obj()?.obj("counterpartRenderer")?.obj("playlistPanelVideoRenderer")?.str("videoId")
                if (a != null && b != null) { counterparts[a] = b; counterparts[b] = a }
            }
        }
        var title: String? = null
        walk(r) { o -> if (title == null) o.obj("playlistPanelRenderer")?.obj("title")?.let { title = textOf(it) } }
        val queue = LinkedHashMap<String, YtmItem>()
        walk(r) { o -> o.obj("playlistPanelVideoRenderer")?.let { p -> item(p)?.let { queue.putIfAbsent(it.id, it) } } }
        // Up next chips (All · Familiar · Popular · Discover · Deep cuts): each is the same radio asked again with its params.
        val qchips = mutableListOf<Pair<String, String>>()
        walk(r) { o ->
            o.obj("chipCloudChipRenderer")?.let { c ->
                val label = c.obj("text")?.let(::textOf) ?: return@let
                var pl: String? = null; var pr: String? = null
                walk(c) { x -> (x.obj("watchEndpoint") ?: x.obj("watchPlaylistEndpoint"))?.let { w -> if (pl == null) { pl = w.str("playlistId"); pr = w.str("params") } } }
                if (pl != null) qchips += label to "${pl}|${pr.orEmpty()}"
            }
        }
        YtmNext(queue.values.toList(), continuation(r), lyrics, related, qchips.distinctBy { it.first }, counterparts, title)
    }
    /**
     * musicSearch2: live suggestions for [q]: the text lines (whole search words) and the rich results (song, video,
     * album, artist with cover, read by the same item() as every other list). The layout of this answer is not
     * documented, so anything it can't read is skipped and the counts go to the log.
     */
    suspend fun suggestionsMixed(q: String): Pair<List<String>, List<YtmItem>> = withContext(Dispatchers.IO) {
        val r = endpoint("music/get_search_suggestions", buildJsonObject { put("input", q) })
            ?: return@withContext (emptyList<String>() to emptyList<YtmItem>())
        val texts = LinkedHashSet<String>()
        val rich = LinkedHashMap<String, YtmItem>()
        walk(r) { o ->
            o.obj("searchSuggestionRenderer")?.let { s ->
                val text = s.obj("navigationEndpoint")?.obj("searchEndpoint")?.str("query") ?: s.obj("suggestion")?.let(::textOf)
                text?.trim()?.takeIf { it.isNotEmpty() }?.let { texts += it }
            }
            o.obj("musicResponsiveListItemRenderer")?.let { x -> item(x)?.let { rich.putIfAbsent(it.kind.name + ":" + it.id, it) } }
        }
        MusicLog.add("suggestions for \"${q.take(40)}\": ${texts.size} text, ${rich.size} with cover" +
            if (texts.isEmpty() && rich.isEmpty()) " · nothing could be read from the answer" else "")
        texts.toList().take(8) to rich.values.toList().take(5)
    }
    // ───── 0.9.16: the signed-in account's library ─────
    /** All items of a library page, following its next parts (up to [max]). Fresh each time (no kept copy). */
    private suspend fun libraryAll(browseId: String, max: Int = 500): List<YtmItem> = withContext(Dispatchers.IO) {
        val out = LinkedHashMap<String, YtmItem>()
        var r = endpoint("browse", context(browseId)) ?: return@withContext emptyList()
        var guard = 0
        while (true) {
            extractItems(r).forEach { out.putIfAbsent(it.kind.name + ":" + it.id, it) }
            val c = continuation(r) ?: break
            if (out.size >= max || ++guard > 25) break
            r = endpoint("browse", buildJsonObject { }, "&ctoken=$c&continuation=$c&type=next") ?: break
        }
        out.values.toList()
    }
    suspend fun likedSongs(): List<YtmItem> = libraryAll("FEmusic_liked_videos").filter { it.kind == YtmKind.SONG || it.kind == YtmKind.VIDEO }
    suspend fun libraryPlaylists(): List<YtmItem> = libraryAll("FEmusic_liked_playlists", 200).filter { it.kind == YtmKind.PLAYLIST && !it.id.endsWith("LM") }
    suspend fun libraryAlbums(): List<YtmItem> = libraryAll("FEmusic_liked_albums", 200).filter { it.kind == YtmKind.ALBUM || it.kind == YtmKind.SINGLE }
    suspend fun libraryArtists(): List<YtmItem> = libraryAll("FEmusic_library_corpus_track_artists", 200).filter { it.kind == YtmKind.ARTIST }
    suspend fun historySongs(): List<YtmItem> = libraryAll("FEmusic_history", 200).filter { it.kind == YtmKind.SONG || it.kind == YtmKind.VIDEO }

    suspend fun lyrics(browseId: String): String = withContext(Dispatchers.IO) {
        val r = endpoint("browse", context(browseId)) ?: return@withContext ""
        strings(r).filter { it.isNotBlank() }.distinct().joinToString("\n")
    }
    /** A browse page that needs params too (a mood or genre). */
    suspend fun browseWith(browseId: String, params: String): YtmPage = cached("browse:$browseId:$params") {
        val r = withContext(Dispatchers.IO) { endpoint("browse", context(browseId, params = params)) } ?: return@cached YtmPage(emptyList())
        YtmPage(extractShelves(r), extractItems(r), continuation(r))
    }
    suspend fun related(browseId: String): YtmPage = browsePage(browseId, "related:" + browseId)
}


/** Any YouTube / YouTube Music picture at its sharp size (the first song of a radio used the small one). */
fun ytHd(url: String?, wide: Boolean = false, px: Int = 1080): String? {
    if (Feature.musicFix1) return MusicImages.hd(url, wide, px)
    if (url.isNullOrBlank()) return url
    if (url.contains("ytimg.com/vi/")) { val id = url.substringAfter("/vi/").substringBefore('/'); return "https://i.ytimg.com/vi/$id/hq720.jpg" }
    if (MusicImages.canSize(url)) return url.substringBefore("=") + if (wide) "=w1280-h720" else "=w1080-h1080-l90-rj"
    return url
}
