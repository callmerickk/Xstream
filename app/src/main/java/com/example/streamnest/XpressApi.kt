package com.example.streamnest

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.Locale
import java.util.concurrent.TimeUnit

@Serializable enum class XpKind { VIDEO, SHORT, CHANNEL, PLAYLIST, POST }

/** One thing on a page: a video, a Short, a channel or a playlist. [meta] = "1.3M views · 2 days ago". */
@Serializable data class XpItem(
    val kind: XpKind, val id: String, val title: String, val thumb: String = "",
    val channel: String = "", val channelId: String = "", val avatar: String = "",
    val meta: String = "", val badge: String = "", val live: Boolean = false,
    /** A channel's post: its pictures, a poll's answers, the video or playlist it shows. */
    val pics: List<String> = emptyList(), val choices: List<String> = emptyList(), val link: XpItem? = null,
)
/** [sorts]: ways to sort this page (Latest, Popular, Oldest) with the token that asks for each. */
data class XpPage(val items: List<XpItem>, val next: String? = null, val title: String = "", val avatar: String = "", val sorts: List<Pair<String, String>> = emptyList())
/** One row of a channel's own Home. [list] = the playlist behind it, if any. */
data class XpShelf(val title: String, val items: List<XpItem>, val list: String = "")
/** A channel: who it is, the tabs it really has (name, what to ask for) and its Home. */
data class XpChannel(val title: String, val avatar: String, val banner: String, val facts: String, val about: String, val tabs: List<Pair<String, String>>, val featured: XpItem?, val shelves: List<XpShelf>)
/** What the watch page shows under the video. */
data class XpInfo(val title: String, val views: String, val date: String, val channel: String, val channelId: String,
    val avatar: String, val subs: String, val about: String, val related: List<XpItem>,
    val likes: String = "", val chapters: List<XpChapter> = emptyList(), val talk: String? = null)
/** What stands on a Short. [talk] asks for its comments. */
data class XpShort(val title: String, val channel: String, val channelId: String, val avatar: String, val likes: String, val comments: String, val talk: String?)
data class XpChapter(val at: Long, val title: String)
data class XpComment(val id: String, val name: String, val avatar: String, val text: String, val date: String, val likes: String, val replies: String)
data class XpTalk(val list: List<XpComment>, val next: String?, val count: String)

/**
 * Xpress: YouTube's own pages (home, search, channels, playlists, the watch page) read as data and turned into [XpItem]s.
 * Signed in (the same Google sign-in as Music, kept per profile on this phone) the pages are the account's own.
 * Advert slots are not read. Words you search for and cookies are never written to the log.
 */
object XpressApi {
    const val ORIGIN = "https://www.youtube.com"
    private const val VERSION = "2.20261215.01.00"
    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    private val jsonType = "application/json; charset=utf-8".toMediaType()
    private val http by lazy { YtDirect.http.newBuilder().callTimeout(15, TimeUnit.SECONDS).build() }

    // Search filters (YouTube's own "sp" values, checked 29 Dec 2026).
    const val VIDEOS = "EgIQAQ=="
    const val SHORTS = "EgIQCQ=="
    const val CHANNELS = "EgIQAg=="
    const val PLAYLISTS = "EgIQAw=="
    const val LIVE = "EgJAAQ=="
    /** This week's videos, most watched first. */
    private const val WEEK_TOP = "CAMSBAgDEAE="
    const val CHANNEL_VIDEOS = "EgZ2aWRlb3PyBgQKAjoA"
    const val CHANNEL_SHORTS = "EgZzaG9ydHPyBgUKA5oBAA=="

    // ───────────── requests ─────────────

    private suspend fun call(endpoint: String, body: Map<String, String>, extra: Map<String, JsonElement> = emptyMap()): JsonObject? = withContext(Dispatchers.IO) {
        val cookie = MusicAccount.activeCookie()
        val hash = cookie?.let { YtmAuth.sapisidHash(it, origin = ORIGIN) }
        val json = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", "WEB"); put("clientVersion", VERSION); put("hl", "en")
                    put("gl", Locale.getDefault().country.ifBlank { "IN" })
                }
            }
            body.forEach { (k, v) -> put(k, v) }; extra.forEach { (k, v) -> put(k, v) }
        }
        val req = Request.Builder().url("$ORIGIN/youtubei/v1/$endpoint?prettyPrint=false")
            .header("User-Agent", UA).header("Origin", ORIGIN).header("Accept-Language", "en")
            .header("X-YouTube-Client-Name", "1").header("X-YouTube-Client-Version", VERSION)
            .apply {
                if (cookie != null && hash != null) {
                    header("Cookie", cookie); header(Api.OWN_COOKIE, cookie)
                    header("Authorization", hash); header("X-Origin", ORIGIN); header("X-Goog-AuthUser", "0")
                }
            }
            .post(json.toString().toRequestBody(jsonType)).build()
        try {
            http.newCall(req).execute().use { r ->
                if (!r.isSuccessful) { ActLog.add("XPRESS", "page $endpoint · HTTP ${r.code}"); null }
                else r.body?.string()?.let { Api.json.parseToJsonElement(it) as? JsonObject }
            }
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            ActLog.add("XPRESS", "page $endpoint · ${e.javaClass.simpleName} ${e.message?.take(80)}"); null
        }
    }

    /** A page and, with its [XpPage.next], the pages after it. null = it couldn't be read (offline, refused). */
    private suspend fun page(what: String, endpoint: String, body: Map<String, String>): XpPage? {
        val t0 = System.currentTimeMillis()
        val root = call(endpoint, body) ?: return null
        val out = withContext(Dispatchers.Default) {
            val items = ArrayList<XpItem>()
            collect(root, items)
            XpPage(items.distinctBy { it.kind.name + it.id }, nextToken(root)?.let { "$endpoint|$it" }, pageTitle(root), pageAvatar(root), sorts(root).map { (n, t) -> n to "$endpoint|$t" })
        }
        ActLog.add("XPRESS", "$what · ${out.items.size} items${if (out.next != null) " · more" else ""} · ${System.currentTimeMillis() - t0} ms")
        return out
    }

    /** The next part of any page. */
    suspend fun more(token: String): XpPage? = if (token.startsWith("radio|")) token.split('|').let { radio(it[1], it[2]) } else page("more", token.substringBefore('|'), mapOf("continuation" to token.substringAfter('|')))

    suspend fun search(q: String, filter: String = ""): XpPage? =
        page("search${if (filter.isEmpty()) "" else " (filter)"}", "search", if (filter.isEmpty()) mapOf("query" to q) else mapOf("query" to q, "params" to filter))

    suspend fun weekTop(q: String): XpPage? = page("top this week", "search", mapOf("query" to q, "params" to WEEK_TOP))

    /** Signed in: "FEwhat_to_watch" (Home), "FEsubscriptions", "FEhistory", "VLWL" (Watch later), "VLLL" (Liked), "FEplaylist_aggregation". */
    suspend fun browse(id: String): XpPage? = page(id.take(24), "browse", mapOf("browseId" to id))
    suspend fun playlist(id: String): XpPage? = if (id.startsWith("RD")) radio(id) else browse(if (id.startsWith("VL")) id else "VL$id")

    // ───────────── Shorts ─────────────

    /**
     * YouTube's own Shorts feed, the one its app and site scroll through (signed in: the account's own). [from] = start with
     * this Short and go on with what YouTube puts after it.
     */
    suspend fun shorts(from: XpItem? = null): XpPage? {
        val first = ArrayList<XpItem>()
        val token = if (from != null) { first += from; seed(from.id) } else {
            val r = call("reel/reel_item_watch", mapOf("params" to "CA8%3D", "inputType" to "REEL_WATCH_INPUT_TYPE_SEEDLESS"), mapOf("disablePlayerResponse" to JsonPrimitive(true))) ?: return null
            reel(r["replacementEndpoint"])?.let(first::add)
            r.s("sequenceContinuation") ?: first.firstOrNull()?.let { seed(it.id) } ?: return null
        }
        val p = reels(mapOf("sequenceParams" to token)) ?: return if (first.isEmpty()) null else XpPage(first)
        return p.copy(items = (first + p.items).distinctBy { it.id })
    }
    suspend fun moreShorts(token: String): XpPage? = reels(mapOf("continuation" to token))
    /** "After this Short": its id as YouTube packs it. */
    private fun seed(id: String) = android.util.Base64.encodeToString(byteArrayOf(0x0a, id.length.toByte()) + id.toByteArray(), android.util.Base64.NO_WRAP)
    private fun reel(e: JsonElement?): XpItem? {
        val o = find(e, "reelWatchEndpoint") as? JsonObject ?: return null
        val id = o.s("videoId") ?: return null
        return XpItem(XpKind.SHORT, id, "", picture(o["thumbnail"]).ifEmpty { "https://i.ytimg.com/vi/$id/oardefault.jpg" })
    }
    private suspend fun reels(body: Map<String, String>): XpPage? {
        val root = call("reel/reel_watch_sequence", body) ?: return null
        // Adverts between Shorts come without a video of their own and are left out.
        val l = (root["entries"] as? JsonArray).orEmpty().mapNotNull { e -> (e as? JsonObject)?.get("command")?.takeIf { find(it, "adClientParams") == null }?.let(::reel) }
        ActLog.add("XPRESS", "Shorts feed · ${l.size} more")
        return XpPage(l, (find(root["continuationEndpoint"], "token") as? JsonPrimitive)?.contentOrNull)
    }
    /** Who made a Short, its words and numbers. */
    suspend fun short(id: String): XpShort? {
        val root = call("reel/reel_item_watch", mapOf("params" to "CAUwAg%3D%3D"), mapOf("disablePlayerResponse" to JsonPrimitive(true), "playerRequest" to buildJsonObject { put("videoId", id) })) ?: return null
        return withContext(Dispatchers.Default) {
            val over = root["overlay"]; val bar = find(over, "reelChannelBarViewModel") as? JsonObject
            fun button(e: JsonElement?, icon: String): String {
                when (e) {
                    is JsonObject -> { if (e.s("iconName") == icon) return e.s("title").orEmpty(); for (v in e.values) button(v, icon).let { if (it.isNotEmpty()) return it } }
                    is JsonArray -> for (v in e) button(v, icon).let { if (it.isNotEmpty()) return it }
                    else -> {}
                }
                return ""
            }
            val talk = (root["engagementPanels"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.o("engagementPanelSectionListRenderer") }.firstOrNull { it.s("targetId")?.contains("comments") == true }
            XpShort(text((find(over, "shortsVideoTitleViewModel") as? JsonObject)?.get("text")).trim(), text(bar?.get("channelName")), channelIn(bar).orEmpty(), picture(find(bar, "avatarViewModel")),
                button(over, "EMPTY_HEART").takeIf { t -> t.any(Char::isDigit) }.orEmpty(), button(over, "SHORTS_COMMENT").takeIf { t -> t.any(Char::isDigit) }.orEmpty(), (find(talk, "token") as? JsonPrimitive)?.contentOrNull)
        }
    }

    /** Signed in: puts a video into the account's own Watch later. true = YouTube said yes. */
    suspend fun watchLater(id: String): Boolean {
        val add = JsonArray(listOf(buildJsonObject { put("addedVideoId", id); put("action", "ACTION_ADD_VIDEO") }))
        return call("browse/edit_playlist", mapOf("playlistId" to "WL"), mapOf("actions" to add))?.s("status") == "STATUS_SUCCEEDED"
    }

    /** A mix ("My Mix", "Mix - …"): YouTube only gives it beside a video, about 25 at a time; [after] = the last one we have. */
    private suspend fun radio(id: String, after: String = ""): XpPage? {
        val root = call("next", if (after.isEmpty()) mapOf("playlistId" to id) else mapOf("playlistId" to id, "videoId" to after)) ?: return null
        val list = root.o("contents")?.o("twoColumnWatchNextResults")?.o("playlist")?.o("playlist")
        val items = ArrayList<XpItem>()
        withContext(Dispatchers.Default) { list?.get("contents")?.let { collect(it, items) } }
        ActLog.add("XPRESS", "mix · ${items.size} videos${if (after.isEmpty()) "" else " (more)"}")
        return XpPage(items.distinctBy { it.id }, items.lastOrNull()?.takeIf { it.id != after }?.let { "radio|$id|${it.id}" }, list?.s("title").orEmpty())
    }
    /** The tabs Xpress can show. The rest (Store, Playables) has nothing to watch. */
    private val known = setOf("Videos", "Shorts", "Live", "Releases", "Podcasts", "Courses", "Playlists", "Posts", "Search")

    suspend fun about(id: String): XpChannel? {
        val root = call("browse", mapOf("browseId" to id)) ?: return null
        return withContext(Dispatchers.Default) {
            val head = find(root["header"], "pageHeaderViewModel") as? JsonObject
            val meta = root.o("metadata")?.o("channelMetadataRenderer")
            val name = meta?.s("title") ?: pageTitle(root); val face = pageAvatar(root)
            val tabs = (find(root["contents"], "tabs") as? JsonArray).orEmpty().mapNotNull { e -> (e as? JsonObject)?.let { it.o("tabRenderer") ?: it.o("expandableTabRenderer") } }
            fun mine(l: List<XpItem>) = l.map { if (it.channel.isEmpty()) it.copy(channel = name, channelId = id, avatar = face) else it }.distinctBy { it.kind.name + it.id }
            var star: XpItem? = null
            val rows = ArrayList<XpShelf>()
            fun walk(e: JsonElement) {
                when (e) {
                    is JsonArray -> e.forEach(::walk)
                    is JsonObject -> for ((k, v) in e) {
                        val o = v as? JsonObject
                        when {
                            o == null -> walk(v)
                            k == "channelVideoPlayerRenderer" -> o.s("videoId")?.let { vid -> star = XpItem(XpKind.VIDEO, vid, text(o["title"]), "https://i.ytimg.com/vi/$vid/hq720.jpg", name, id, face, listOf(text(o["viewCountText"]), text(o["publishedTimeText"])).filter { it.isNotEmpty() }.joinToString(" · ")) }
                            k == "shelfRenderer" || k == "reelShelfRenderer" || k == "richShelfRenderer" -> {
                                val l = ArrayList<XpItem>(); (o["content"] ?: o["contents"] ?: o["items"])?.let { collect(it, l) }
                                val to = (find(o["title"], "browseId") as? JsonPrimitive)?.contentOrNull.orEmpty()
                                if (l.isNotEmpty()) rows += XpShelf(text(o["title"]), mine(l), to.takeIf { it.startsWith("VL") }.orEmpty())
                            }
                            else -> walk(o)
                        }
                    }
                    else -> {}
                }
            }
            tabs.firstOrNull { it.s("title") == "Home" }?.get("content")?.let(::walk)
            val facts = (find(head?.get("metadata"), "metadataRows") as? JsonArray).orEmpty().flatMap { r -> ((r as? JsonObject)?.get("metadataParts") as? JsonArray).orEmpty().map { text((it as? JsonObject)?.get("text")).trim() } }.filter { it.isNotEmpty() }.joinToString(" · ")
            XpChannel(name, face, picture(head?.get("banner")), facts, meta?.s("description").orEmpty().trim(),
                tabs.mapNotNull { t -> val n = t.s("title").orEmpty(); val ask = t.o("endpoint")?.o("browseEndpoint")?.s("params"); if (n in known && ask != null) n to ask else null }, star, rows)
                .also { ActLog.add("XPRESS", "channel · ${it.tabs.size} tabs · ${it.shelves.size} rows") }
        }
    }

    /** One tab of a channel; [query] = search inside it. Its own videos carry its name and picture, for the player. */
    suspend fun channelTab(id: String, ask: String, c: XpChannel?, query: String = ""): XpPage? =
        page("channel tab", "browse", mapOf("browseId" to id, "params" to ask) + if (query.isEmpty()) emptyMap() else mapOf("query" to query))?.let { p -> own(p, id, c?.title ?: p.title, c?.avatar ?: p.avatar) }
    fun own(p: XpPage, id: String, name: String, face: String) = p.copy(items = p.items.map { if (it.channel.isEmpty()) it.copy(channel = name, channelId = id, avatar = face) else it })

    private fun sorts(root: JsonObject): List<Pair<String, String>> {
        val bar = find(root["contents"], "chipBarViewModel") ?: return emptyList()
        return ((bar as? JsonObject)?.get("chips") as? JsonArray).orEmpty().mapNotNull { e ->
            val c = (e as? JsonObject)?.o("chipViewModel") ?: return@mapNotNull null
            (text(c["text"]).ifEmpty { return@mapNotNull null }) to ((find(c, "token") as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null)
        }.let { if (it.size < 2) emptyList() else it }
    }

    suspend fun suggestions(q: String): List<String> = withContext(Dispatchers.IO) {
        try {
            val url = "https://suggestqueries.google.com/complete/search".toHttpUrl().newBuilder()
                .addQueryParameter("client", "firefox").addQueryParameter("ds", "yt").addQueryParameter("hl", "en").addQueryParameter("q", q).build()
            http.newCall(Request.Builder().url(url).header("User-Agent", UA).build()).execute().use { r ->
                val a = r.body?.string()?.let { Api.json.parseToJsonElement(it) as? JsonArray }
                (a?.getOrNull(1) as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty().take(10)
            }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() }
    }

    suspend fun info(videoId: String): XpInfo? {
        val root = call("next", mapOf("videoId" to videoId)) ?: return null
        return withContext(Dispatchers.Default) {
            val two = root.o("contents")?.o("twoColumnWatchNextResults")
            val pri = find(two, "videoPrimaryInfoRenderer") as? JsonObject
            val sec = find(two, "videoSecondaryInfoRenderer") as? JsonObject
            val owner = find(sec, "videoOwnerRenderer") as? JsonObject
            val related = ArrayList<XpItem>()
            two?.get("secondaryResults")?.let { collect(it, related) }
            val views = pri?.o("viewCount")?.o("videoViewCountRenderer")
            XpInfo(
                title = text(pri?.get("title")), views = text(views?.get("shortViewCount")).ifEmpty { text(views?.get("viewCount")) },
                date = text(pri?.get("relativeDateText")).ifEmpty { text(pri?.get("dateText")) },
                channel = text(owner?.get("title")), channelId = channelIn(owner?.get("title")) ?: channelIn(owner?.get("navigationEndpoint")).orEmpty(),
                avatar = picture(owner?.get("thumbnail")), subs = text(owner?.get("subscriberCountText")),
                about = text(sec?.get("attributedDescription")).ifEmpty { text(sec?.get("description")) },
                related = related.filter { it.id != videoId }.distinctBy { it.kind.name + it.id },
                likes = ((find(find(root, "segmentedLikeDislikeButtonViewModel"), "defaultButtonViewModel") as? JsonObject)?.o("buttonViewModel")?.s("title")).orEmpty().takeIf { t -> t.any(Char::isDigit) }.orEmpty(),
                chapters = chapters(root), talk = talkToken(two),
            )
        }
    }

    private fun chapters(root: JsonObject): List<XpChapter> {
        val maps = (find(root, "markersMap") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val m = maps.firstOrNull { it.s("key")?.contains("DESCRIPTION") == true && it.o("value")?.get("chapters") != null } ?: maps.firstOrNull { it.o("value")?.get("chapters") != null }
        return (m?.o("value")?.get("chapters") as? JsonArray).orEmpty().mapNotNull { e ->
            val c = (e as? JsonObject)?.o("chapterRenderer") ?: return@mapNotNull null
            XpChapter(c.s("timeRangeStartMillis")?.toLongOrNull() ?: return@mapNotNull null, text(c["title"]))
        }.distinctBy { it.at }.sortedBy { it.at }.let { if (it.size < 2) emptyList() else it }
    }

    // ───────────── comments (reading) ─────────────

    private fun talkToken(e: JsonElement?): String? {
        when (e) {
            is JsonObject -> {
                if (e.s("sectionIdentifier") == "comment-item-section") (find(e, "token") as? JsonPrimitive)?.contentOrNull?.let { return it }
                for (v in e.values) talkToken(v)?.let { return it }
            }
            is JsonArray -> for (v in e) talkToken(v)?.let { return it }
            else -> {}
        }
        return null
    }

    suspend fun talk(token: String): XpTalk? {
        val root = call("next", mapOf("continuation" to token)) ?: return null
        return withContext(Dispatchers.Default) {
            val out = ArrayList<XpComment>()
            fun walk(e: JsonElement) {
                when (e) {
                    is JsonObject -> for ((k, v) in e) {
                        val o = v as? JsonObject
                        if (k == "commentEntityPayload" && o != null) {
                            val p = o.o("properties"); val a = o.o("author"); val t = o.o("toolbar")
                            val words = text(p?.get("content"))
                            if (words.isNotEmpty()) out += XpComment(p?.s("commentId") ?: "${out.size}", a?.s("displayName").orEmpty(), a?.s("avatarThumbnailUrl").orEmpty(), words, p?.s("publishedTime").orEmpty(),
                                t?.s("likeCountNotliked").orEmpty().trim(), t?.s("replyCount").orEmpty().trim())
                        } else walk(v)
                    }
                    is JsonArray -> e.forEach(::walk)
                    else -> {}
                }
            }
            root["frameworkUpdates"]?.let(::walk)
            XpTalk(out.distinctBy { it.id }, nextToken(root), text(find(root, "countText")).filter { it.isDigit() || it == ',' || it == '.' })
        }
    }

    // ───────────── Home without an account ─────────────

    /**
     * YouTube has no Home for people who aren't signed in, so Xpress mixes its own: this week's most watched videos about the
     * channels you watched last here, then general topics. [next] of the first page = "mix|1", "mix|2"…
     */
    private val general = listOf("trending songs", "official trailer", "comedy", "cricket highlights", "tech review", "vlog", "gaming", "street food", "news today", "documentary", "podcast", "science explained")

    /** [turn]: how often the page was pulled down to refresh; each turn mixes other topics. */
    suspend fun mix(n: Int, watched: List<String>, turn: Int = 0): XpPage? = coroutineScope {
        val dice = kotlin.random.Random(turn)
        val mine = watched.distinct().let { if (turn == 0) it else it.take(15).shuffled(dice) }.take(6)
        val general = if (turn == 0) XpressApi.general else XpressApi.general.shuffled(dice)
        val topics = (if (n == 0) mine.take(3) + general.take(3) else mine.drop(3 * n).take(2) + general.drop(3 * n).take(3))
        if (topics.isEmpty()) return@coroutineScope XpPage(emptyList())
        val shorts = async { if (n == 0) search("trending shorts", SHORTS)?.items.orEmpty().filter { it.kind == XpKind.SHORT }.take(12) else emptyList() }
        val lists = topics.map { t -> async { weekTop(t)?.items } }.awaitAll()
        if (lists.all { it == null }) return@coroutineScope null
        val ls = lists.map { it.orEmpty().filter { v -> v.kind == XpKind.VIDEO } }
        val out = ArrayList<XpItem>()
        for (i in 0 until (ls.maxOfOrNull { it.size } ?: 0).coerceAtMost(8)) ls.forEach { l -> l.getOrNull(i)?.let(out::add) }
        val s = shorts.await()
        val mixed = out.distinctBy { it.id }
        XpPage(if (s.isEmpty()) mixed else mixed.take(3) + s + mixed.drop(3), if (3 * (n + 1) < general.size) "mix|${n + 1}" else null)
    }

    // ───────────── reading YouTube's answers ─────────────

    private fun JsonObject.o(k: String) = this[k] as? JsonObject
    private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull

    private fun text(e: JsonElement?): String {
        val o = e as? JsonObject ?: return (e as? JsonPrimitive)?.contentOrNull.orEmpty()
        o.s("simpleText")?.let { return it }
        o.s("content")?.let { return it }
        (o["runs"] as? JsonArray)?.let { a -> return a.joinToString("") { (it as? JsonObject)?.s("text").orEmpty() } }
        return ""
    }

    /** First value under [key], anywhere inside. */
    private fun find(e: JsonElement?, key: String): JsonElement? {
        when (e) {
            is JsonObject -> { e[key]?.let { return it }; for (v in e.values) find(v, key)?.let { return it } }
            is JsonArray -> for (v in e) find(v, key)?.let { return it }
            else -> {}
        }
        return null
    }

    /** The largest picture in {"thumbnails": […]} or {"sources": […]}. */
    private fun picture(e: JsonElement?): String {
        val a = (find(e, "thumbnails") ?: find(e, "sources")) as? JsonArray ?: return ""
        val best = a.mapNotNull { it as? JsonObject }.filter { it.s("url") != null }.maxByOrNull { (it["width"] as? JsonPrimitive)?.intOrNull ?: 0 }
        return best?.s("url").orEmpty().let { if (it.startsWith("//")) "https:$it" else it }
    }

    private fun channelIn(e: JsonElement?): String? = (find(e, "browseId") as? JsonPrimitive)?.contentOrNull?.takeIf { it.startsWith("UC") }

    private val skip = setOf("adSlotRenderer", "engagementPanels", "header", "topbar", "frameworkUpdates", "responseContext", "overlay")

    private fun collect(e: JsonElement, out: MutableList<XpItem>) {
        when (e) {
            is JsonArray -> e.forEach { collect(it, out) }
            is JsonObject -> for ((k, v) in e) {
                if (k in skip) continue
                val o = v as? JsonObject
                when {
                    o == null -> collect(v, out)
                    k == "videoRenderer" || k == "compactVideoRenderer" || k == "gridVideoRenderer" || k == "playlistVideoRenderer" || k == "playlistPanelVideoRenderer" -> video(o)?.let(out::add)
                    k == "lockupViewModel" -> lockup(o)?.let(out::add)
                    k == "shortsLockupViewModel" -> short(o)?.let(out::add)
                    k == "channelRenderer" -> channelCard(o)?.let(out::add)
                    k == "playlistRenderer" || k == "gridPlaylistRenderer" -> list(o)?.let(out::add)
                    k == "backstagePostRenderer" -> post(o)?.let(out::add)
                    else -> collect(o, out)
                }
            }
            else -> {}
        }
    }

    private fun video(o: JsonObject): XpItem? {
        val id = o.s("videoId") ?: return null
        val title = text(o["title"]).ifEmpty { return null }
        val by = o["ownerText"] ?: o["longBylineText"] ?: o["shortBylineText"]
        val live = (o["badges"]?.toString()?.contains("LIVE_NOW") == true) || (o["thumbnailOverlays"]?.toString()?.contains("\"style\":\"LIVE\"") == true)
        val length = text(o["lengthText"])
        return XpItem(XpKind.VIDEO, id, title, picture(o["thumbnail"]), text(by), channelIn(by).orEmpty(), picture(o["channelThumbnailSupportedRenderers"]),
            listOf(text(o["shortViewCountText"]).ifEmpty { text(o["viewCountText"]) }, text(o["publishedTimeText"])).filter { it.isNotEmpty() }.joinToString(" · "),
            if (live) "LIVE" else length, live)
    }

    private fun lockup(o: JsonObject): XpItem? {
        val id = o.s("contentId") ?: return null
        val type = o.s("contentType").orEmpty()
        val meta = o.o("metadata")?.o("lockupMetadataViewModel") ?: return null
        val title = text(meta["title"]).ifEmpty { return null }
        val rows = ((meta.o("metadata")?.o("contentMetadataViewModel")?.get("metadataRows")) as? JsonArray).orEmpty().map { r ->
            ((r as? JsonObject)?.get("metadataParts") as? JsonArray).orEmpty().map { text((it as? JsonObject)?.get("text")).trim() }.filter { it.isNotEmpty() }
        }.filter { it.isNotEmpty() }
        val badge = text((find(o["contentImage"], "thumbnailBadgeViewModel") as? JsonObject)?.get("text"))
        val thumb = picture(o["contentImage"])
        return when {
            type.endsWith("_VIDEO") -> {
                val named = rows.size > 1
                XpItem(XpKind.VIDEO, id, title, thumb, if (named) rows[0].joinToString(" · ") else "", channelIn(meta).orEmpty(), picture(meta["image"]),
                    (if (named) rows.drop(1) else rows).flatten().joinToString(" · "), badge, badge.equals("LIVE", true))
            }
            type.endsWith("_SHORT") -> XpItem(XpKind.SHORT, id, title, thumb, meta = rows.flatten().joinToString(" · "))
            // Playlists, albums, podcasts, courses, shows: all are lists of videos.
            listOf("PL", "OL", "RD", "UU", "LL", "WL", "FL").any { id.startsWith(it) } || type.endsWith("_PLAYLIST") || type.endsWith("_PODCAST") -> XpItem(XpKind.PLAYLIST, id, title, thumb,
                rows.firstOrNull()?.firstOrNull().orEmpty().takeIf { r -> r != "Playlist" && r != "Podcast" && r != "Album" && !r.startsWith("View full") }.orEmpty(),
                meta = if (id.startsWith("RD")) "Mix for you" else type.substringAfterLast('_').lowercase().replaceFirstChar { it.uppercase() }, badge = badge)
            else -> null
        }
    }

    private fun short(o: JsonObject): XpItem? {
        val id = ((o.o("onTap")?.let { find(it, "reelWatchEndpoint") } as? JsonObject)?.s("videoId")) ?: o.s("entityId")?.substringAfter("shorts-shelf-item-", "")?.ifEmpty { null } ?: return null
        val over = o.o("overlayMetadata")
        val title = text(over?.get("primaryText")).ifEmpty { o.s("accessibilityText").orEmpty() }
        return XpItem(XpKind.SHORT, id, title, picture(o["thumbnailViewModel"] ?: o["thumbnail"]).ifEmpty { "https://i.ytimg.com/vi/$id/hqdefault.jpg" }, meta = text(over?.get("secondaryText")))
    }

    private fun list(o: JsonObject): XpItem? {
        val id = o.s("playlistId") ?: return null
        val n = o.s("videoCount") ?: text(o["videoCountText"]).filter { it.isDigit() }
        return XpItem(XpKind.PLAYLIST, id, text(o["title"]).ifEmpty { return null }, picture(o["thumbnailRenderer"] ?: o["thumbnails"] ?: o["thumbnail"]), text(o["shortBylineText"]), meta = if (id.startsWith("OL")) "Album" else "Playlist", badge = if (n.isEmpty()) "" else if (n == "1") "1 video" else "$n videos")
    }

    private fun post(o: JsonObject): XpItem? {
        val id = o.s("postId") ?: return null
        val a = o.o("backstageAttachment")
        val pics = (a?.o("postMultiImageRenderer")?.get("images") as? JsonArray)?.map { picture(it) } ?: listOfNotNull(a?.o("backstageImageRenderer")?.let { picture(it) })
        val asks = ((a?.o("pollRenderer") ?: a?.o("quizRenderer"))?.get("choices") as? JsonArray).orEmpty().map { text((it as? JsonObject)?.get("text")) }.filter { it.isNotEmpty() }
        val inside = ArrayList<XpItem>(); if (a != null) collect(a, inside)
        val likes = text(o["voteCount"])
        return XpItem(XpKind.POST, id, text(o["contentText"]), channel = text(o["authorText"]), avatar = picture(o["authorThumbnail"]),
            meta = listOf(text(o["publishedTimeText"]), if (likes.isEmpty() || likes == "0") "" else "$likes likes").filter { it.isNotEmpty() }.joinToString(" · "), pics = pics.filter { it.isNotEmpty() }, choices = asks, link = inside.firstOrNull())
    }

    private fun channelCard(o: JsonObject): XpItem? {
        val id = o.s("channelId") ?: return null
        // YouTube puts "@name" and the subscribers in swapped fields: keep the one with a number.
        val subs = listOf(text(o["videoCountText"]), text(o["subscriberCountText"])).firstOrNull { it.contains("subscriber", true) }.orEmpty()
        return XpItem(XpKind.CHANNEL, id, text(o["title"]), picture(o["thumbnail"]), meta = subs)
    }

    /** The token of the page's own "load more" row: the one standing after other rows, never one inside a panel. */
    private fun nextToken(e: JsonElement): String? {
        var last: String? = null
        fun walk(x: JsonElement) {
            when (x) {
                is JsonObject -> for ((k, v) in x) if (k !in skip) walk(v)
                is JsonArray -> x.forEach { i ->
                    val c = (i as? JsonObject)?.o("continuationItemRenderer")
                    if (c != null) { if (x.size > 1) (find(c["continuationEndpoint"], "token") as? JsonPrimitive)?.contentOrNull?.let { last = it } } else walk(i)
                }
                else -> {}
            }
        }
        walk(e)
        return last
    }

    private fun pageTitle(root: JsonObject): String {
        val m = root.o("metadata")
        return (m?.o("channelMetadataRenderer") ?: m?.o("playlistMetadataRenderer"))?.s("title").orEmpty()
    }
    private fun pageAvatar(root: JsonObject): String = picture(root.o("metadata")?.o("channelMetadataRenderer")?.get("avatar"))
}
