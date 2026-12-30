package com.example.streamnest

import android.content.Context
import com.lagradost.cloudstream3.LiveStreamLoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.MovieLoadResponse
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Xstream Live 1.0.11: Live TV from every CloudStream live plugin.
 *
 * Repositories: the community list (recloudstream/cs-repos repos-db.json) plus Xstream's own. Every plugin whose
 * tvTypes has "Live" is read (its main page = its channel list). Channels with the same name from different plugins
 * become ONE channel with several sources; Play tries them one after another (best first, by how they did before)
 * and hands the player the links of every source that answered, in that order, as fallbacks.
 * Separate from the movie plugins: nothing here switches a plugin on for films, and LiveLock is not touched.
 */
object LiveTv {
    private const val REPOS_DB = "https://raw.githubusercontent.com/recloudstream/cs-repos/master/repos-db.json"
    private const val TTL = 6 * 3600_000L

    @Serializable data class Src(val plugin: String, val pluginName: String, val api: String, val url: String, val page: String = "")
    @Serializable data class Channel(val id: String, val name: String, val logo: String? = null, val group: String, val lang: String? = null, val sources: List<Src>)
    @Serializable private data class Saved(val at: Long, val entries: List<CsPluginEntry>, val channels: List<Channel>)
    @Serializable private data class Stat(var ok: Int = 0, var fail: Int = 0, var ms: Long = 0)

    data class Reading(val running: Boolean = false, val done: Int = 0, val total: Int = 0, val failed: Int = 0, val note: String = "")

    val channels = MutableStateFlow<List<Channel>>(emptyList())
    val reading = MutableStateFlow(Reading())
    val favourites = MutableStateFlow<List<String>>(emptyList())
    val recent = MutableStateFlow<List<String>>(emptyList())
    /** channel id → what Play is doing now ("Source 2 of 4 · PlayFy"). */
    val trying = MutableStateFlow<Map<String, String>>(emptyMap())

    private val entries = ConcurrentHashMap<String, CsPluginEntry>()
    private val stats = ConcurrentHashMap<String, Stat>()
    private var prefs: android.content.SharedPreferences? = null
    private lateinit var dir: File
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val refreshLock = Mutex()

    fun init(ctx: Context) {
        if (prefs != null) return
        CsPlugins.init(ctx)
        StreamHeaders.init(ctx)
        dir = File(ctx.filesDir, "livetv").apply { mkdirs() }
        val p = ctx.getSharedPreferences("livetv", Context.MODE_PRIVATE); prefs = p
        favourites.value = p.getString("fav", "")!!.split('\n').filter { it.isNotBlank() }
        recent.value = p.getString("recent", "")!!.split('\n').filter { it.isNotBlank() }
        runCatching { Api.json.decodeFromString<Map<String, Stat>>(p.getString("stats", "") ?: "") }.getOrNull()?.let { stats.putAll(it) }
        runCatching { Api.json.decodeFromString<Saved>(File(dir, "channels.json").readText()) }.getOrNull()?.let { s ->
            s.entries.forEach { entries[it.key] = it }
            channels.value = s.channels
        }
    }

    fun toggleFavourite(id: String) {
        val now = favourites.value.let { if (id in it) it - id else listOf(id) + it }
        favourites.value = now; prefs?.edit()?.putString("fav", now.joinToString("\n"))?.apply()
    }
    private fun noteRecent(id: String) {
        val now = (listOf(id) + recent.value.filter { it != id }).take(20)
        recent.value = now; prefs?.edit()?.putString("recent", now.joinToString("\n"))?.apply()
    }
    private fun saveStats() { prefs?.edit()?.putString("stats", Api.json.encodeToString(stats.toMap()))?.apply() }

    // ───────────── names and groups ─────────────

    private val noise = Regex("(?i)\\b(hd|fhd|uhd|sd|4k|8k|hevc|h265|1080p?|720p?|480p?|60fps|50fps|backup|live|tv ?hd|multi|feed|link ?\\d+|server ?\\d+)\\b")
    fun norm(name: String): String {
        val n = name.lowercase().replace(Regex("[\\[(\\{][^\\])}]*[\\])}]"), " ").replace(noise, " ")
            .replace("&", "and").replace(Regex("[^a-z0-9]"), "")
        return n.ifEmpty { name.lowercase().replace(Regex("[^a-z0-9]"), "") }
    }

    private fun groupOf(name: String, page: String): String {
        val t = "$page $name".lowercase()
        return when {
            Regex("sport|cricket|football|soccer|nba|nfl|nhl|ufc|wwe|boxing|f1|motogp|tennis|ppv|match|league|espn|tsn|willow|ten ?\\d").containsMatchIn(t) -> "Sports"
            Regex("news|aaj tak|ndtv|cnn|bbc|al jazeera|sky news|republic|times now").containsMatchIn(t) -> "News"
            Regex("kid|cartoon|anime|pogo|nick|disney junior|cbeebies|toon").containsMatchIn(t) -> "Kids"
            Regex("movie|cinema|film|hbo|cinemax|star gold|max\\b|zee cinema|sony max").containsMatchIn(t) -> "Movies"
            Regex("music|radio|fm\\b|mtv|9xm|b4u music").containsMatchIn(t) -> "Music"
            Regex("documentar|discovery|nat ?geo|history|animal planet|tlc|dmax").containsMatchIn(t) -> "Documentary"
            Regex("relig|devotion|bhakti|aastha|sanskar|islam|quran|god").containsMatchIn(t) -> "Devotional"
            else -> "Entertainment"
        }
    }
    val GROUPS = listOf("Sports", "News", "Entertainment", "Movies", "Kids", "Music", "Documentary", "Devotional")

    fun langName(code: String?): String? = when (code?.lowercase()) {
        null, "", "none" -> null
        "en" -> "English"; "hi" -> "Hindi"; "ta" -> "Tamil"; "te" -> "Telugu"; "ml" -> "Malayalam"; "bn" -> "Bengali"
        "ur" -> "Urdu"; "ar" -> "Arabic"; "it" -> "Italian"; "de" -> "German"; "es", "mx", "co" -> "Spanish"; "tr" -> "Turkish"
        "id" -> "Indonesian"; "fr" -> "French"; "pt" -> "Portuguese"
        else -> code.uppercase()
    }

    // ───────────── reading the plugins ─────────────

    private suspend fun json(url: String) = runCatching { Api.json.parseToJsonElement(Api.get(url)) }.getOrNull()

    /** Every live plugin of every repository (status 0 = marked dead by its author: left out). */
    private suspend fun livePlugins(): List<CsPluginEntry> = coroutineScope {
        val db = (json(REPOS_DB) as? JsonArray)?.mapNotNull { el ->
            (el as? JsonObject)?.get("url")?.jsonPrimitive?.contentOrNull ?: runCatching { el.jsonPrimitive.contentOrNull }.getOrNull()
        }.orEmpty()
        val repos = (db + CsPlugins.defaultRepos + CsPlugins.repos.value.map { it.url }).distinct()
            .filter { it.startsWith("https://") && !it.contains("MegaRepo", true) }
        val gate = Semaphore(6)
        repos.map { r -> async { gate.withPermit { withTimeoutOrNull(30_000) { pluginsOf(r) }.orEmpty() } } }.awaitAll().flatten()
            .distinctBy { it.url }
    }

    private suspend fun pluginsOf(repo: String): List<CsPluginEntry> {
        val o = json(repo) as? JsonObject ?: return emptyList()
        val lists = (o["pluginLists"] as? JsonArray)?.mapNotNull { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }.orEmpty()
        val out = ArrayList<CsPluginEntry>()
        for (l in lists) (json(l) as? JsonArray)?.mapNotNull { it as? JsonObject }?.forEach { p ->
            fun s(k: String) = runCatching { p[k]?.jsonPrimitive?.contentOrNull }.getOrNull()
            val types = (p["tvTypes"] as? JsonArray)?.mapNotNull { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }.orEmpty()
            val status = runCatching { p["status"]?.jsonPrimitive?.intOrNull }.getOrNull() ?: 1
            if ("Live" !in types || status == 0) return@forEach
            val internal = s("internalName") ?: s("name") ?: return@forEach
            out += CsPluginEntry(repo, s("name") ?: internal, internal, s("url") ?: return@forEach,
                runCatching { p["version"]?.jsonPrimitive?.intOrNull }.getOrNull() ?: 0, status, s("language"), types, s("iconUrl"), s("description"))
        }
        return out
    }

    /** Shows what was saved before at once, then reads every plugin again when it is older than 6 hours (or [force]). */
    fun refresh(ctx: Context, force: Boolean = false) {
        init(ctx)
        val age = System.currentTimeMillis() - (runCatching { File(dir, "channels.json").lastModified() }.getOrDefault(0L))
        if (!force && channels.value.isNotEmpty() && age < TTL) return
        if (reading.value.running) return
        scope.launch { refreshLock.withLock { readAll() } }
    }

    private suspend fun readAll() {
        val t0 = System.currentTimeMillis()
        reading.value = Reading(true, note = "Finding live sources…")
        val list = livePlugins()
        ActLog.add("LIVETV", "${list.size} live plugins found in ${System.currentTimeMillis() - t0} ms")
        if (list.isEmpty()) { reading.value = Reading(false, note = "Couldn't reach the plugin lists. Check the internet and try again."); return }
        list.forEach { entries[it.key] = it }
        reading.value = Reading(true, 0, list.size)
        val found = ConcurrentHashMap<String, MutableList<Pair<Src, Pair<String?, String?>>>>() // id → (source, logo, lang)
        val names = ConcurrentHashMap<String, String>()
        val pageOf = ConcurrentHashMap<String, String>()
        val gate = Semaphore(3)
        var done = 0; var failed = 0
        val lock = Mutex()
        var lastEmit = 0L
        coroutineScope {
            list.map { e ->
                async {
                    gate.withPermit {
                        val p0 = System.currentTimeMillis()
                        val got = withTimeoutOrNull(40_000) { runCatching { channelsOf(e) }.onFailure { ActLog.add("LIVETV", "${e.name}: ${it.javaClass.simpleName} ${it.message?.take(80) ?: ""}") }.getOrNull() }
                        if (got == null) ActLog.add("LIVETV", "${e.name}: gave up after ${System.currentTimeMillis() - p0} ms")
                        else ActLog.add("LIVETV", "${e.name}: ${got.size} channels in ${System.currentTimeMillis() - p0} ms")
                        got?.forEach { (src, r) ->
                            val id = norm(r.name)
                            if (id.isEmpty()) return@forEach
                            names.putIfAbsent(id, r.name.trim())
                            if (src.page.isNotBlank()) pageOf.putIfAbsent(id, src.page)
                            found.getOrPut(id) { java.util.Collections.synchronizedList(ArrayList()) }.add(src to (r.posterUrl to e.language))
                        }
                        lock.withLock {
                            done++; if (got.isNullOrEmpty()) failed++
                            reading.value = Reading(true, done, list.size, failed)
                            val now = System.currentTimeMillis()
                            if (now - lastEmit > 1_500 || done == list.size) { lastEmit = now; channels.value = build(found, names, pageOf) }
                        }
                    }
                }
            }.awaitAll()
        }
        val all = build(found, names, pageOf)
        channels.value = all
        runCatching { File(dir, "channels.json").writeText(Api.json.encodeToString(Saved(System.currentTimeMillis(), list, all))) }
        ActLog.add("LIVETV", "read ${list.size} plugins (${failed} gave nothing): ${all.size} channels, ${all.sumOf { it.sources.size }} sources, in ${(System.currentTimeMillis() - t0) / 1000} s")
        reading.value = Reading(false, list.size, list.size, failed)
    }

    private fun build(found: Map<String, List<Pair<Src, Pair<String?, String?>>>>, names: Map<String, String>, pageOf: Map<String, String>): List<Channel> =
        found.mapNotNull { (id, l0) ->
            val l = synchronized(l0) { l0.toList() }
            if (l.isEmpty()) return@mapNotNull null
            val name = names[id] ?: return@mapNotNull null
            Channel(id, name, l.firstNotNullOfOrNull { it.second.first?.takeIf { u -> u.startsWith("http") } }, groupOf(name, pageOf[id] ?: ""),
                l.firstNotNullOfOrNull { it.second.second?.takeIf { c -> c.isNotBlank() && c != "none" } }, l.map { it.first }.distinctBy { it.plugin + it.url })
        }.sortedWith(compareByDescending<Channel> { it.sources.size }.thenBy { it.name.lowercase() })

    /** One plugin's channels: the first page of each of its main-page rows (at most 12 rows, 400 channels). */
    private suspend fun channelsOf(e: CsPluginEntry): List<Pair<Src, SearchResponse>> {
        val reg = CsPlugins.ensureLoaded(e)
        val out = ArrayList<Pair<Src, SearchResponse>>()
        for (api in reg.apis) {
            val pages = runCatching { api.mainPage }.getOrDefault(emptyList()).take(12)
            val rows = coroutineScope {
                pages.map { pg ->
                    async {
                        withTimeoutOrNull(15_000) {
                            runCatching { api.getMainPage(1, MainPageRequest(pg.name, pg.data, pg.horizontalImages)) }.getOrNull()
                        }?.items.orEmpty().map { pg.name to it }
                    }
                }.awaitAll().flatten()
            }
            rows.forEach { (pageName, row) ->
                row.list.forEach { r -> if (out.size < 400) out += Src(e.key, e.name, api.name, r.url, row.name.ifBlank { pageName }) to r }
            }
        }
        return out
    }

    // ───────────── playing ─────────────

    /** Best first: sources that played before and fast, then untried ones, then ones that failed. */
    private fun ordered(c: Channel): List<Src> = c.sources.sortedWith(compareByDescending<Src> {
        val s = stats[it.plugin] ?: return@compareByDescending 0.0
        (s.ok - 2.0 * s.fail) - s.ms / 20_000.0
    })

    private suspend fun apiFor(s: Src): MainAPI? {
        val e = entries[s.plugin] ?: return null
        val reg = withTimeoutOrNull(20_000) { runCatching { CsPlugins.ensureLoaded(e) }.getOrNull() } ?: return null
        return reg.apis.firstOrNull { it.name == s.api } ?: reg.apis.firstOrNull()
    }

    private suspend fun linksOf(s: Src): List<StreamItem> {
        val api = apiFor(s) ?: return emptyList()
        val lr = withTimeoutOrNull(12_000) { runCatching { api.load(s.url) }.getOrNull() }
        val data = (lr as? LiveStreamLoadResponse)?.dataUrl ?: (lr as? MovieLoadResponse)?.dataUrl ?: s.url
        val links = java.util.Collections.synchronizedList(ArrayList<ExtractorLink>())
        withTimeoutOrNull(15_000) { runCatching { api.loadLinks(data, false, {}, { links += it }) } }
        return synchronized(links) { links.toList() }.distinctBy { it.url }.sortedByDescending { it.quality }.map { it.toItem(s.pluginName) }
    }

    private fun ExtractorLink.toItem(provider: String): StreamItem {
        val q = Qualities.getStringByInt(quality)
        val item = StreamItem("Live TV · $provider", StreamInfo(url = url, name = listOf(provider, q).filter { it.isNotBlank() }.joinToString("\n"),
            title = name, behaviorHints = BehaviorHints(filename = name, proxyHeaders = ProxyHeaders(getAllHeaders().takeIf { it.isNotEmpty() }))))
        StreamHeaders.remember(item)
        when (type) {
            ExtractorLinkType.M3U8 -> StreamType.remember(url, StreamType.HLS)
            ExtractorLinkType.DASH -> StreamType.remember(url, StreamType.DASH)
            else -> if (StreamType.quick(url) == null) StreamType.remember(url, StreamType.HLS)
        }
        return item
    }

    /**
     * Tries the channel's sources one after another (two at a time, so a slow one doesn't hold up the next). Returns as
     * soon as one answers, with every link found so far, best source first: the player falls back through them in order.
     */
    suspend fun resolve(c: Channel): List<StreamItem> = withContext(Dispatchers.IO) {
        val list = ordered(c)
        val t0 = System.currentTimeMillis()
        val got = ArrayList<Pair<Int, List<StreamItem>>>()
        val lock = Mutex()
        var tried = 0
        try {
            for (start in list.indices step 2) {
                val pair = list.subList(start, minOf(start + 2, list.size))
                coroutineScope {
                    pair.mapIndexed { k, s ->
                        async {
                            val i = start + k
                            trying.value = trying.value + (c.id to "Source ${i + 1} of ${list.size} · ${s.pluginName}")
                            val p0 = System.currentTimeMillis()
                            val l = runCatching { linksOf(s) }.getOrDefault(emptyList())
                            val ms = System.currentTimeMillis() - p0
                            stats.getOrPut(s.plugin) { Stat() }.apply { if (l.isNotEmpty()) { ok++; this.ms = if (this.ms == 0L) ms else (this.ms * 2 + ms) / 3 } else fail++ }
                            ActLog.add("LIVETV", "${c.name} · ${s.pluginName}: ${l.size} links in $ms ms")
                            lock.withLock { tried++; if (l.isNotEmpty()) got += i to l }
                        }
                    }.awaitAll()
                }
                if (got.isNotEmpty()) break
            }
        } finally { trying.value = trying.value - c.id; saveStats() }
        val all = got.sortedBy { it.first }.flatMap { it.second }
        ActLog.add("LIVETV", "${c.name}: ${if (all.isEmpty()) "no source answered" else "${all.size} links"} after $tried of ${list.size} sources, ${System.currentTimeMillis() - t0} ms")
        if (all.isNotEmpty()) noteRecent(c.id)
        all
    }

    /** One source only (picked by hand on the channel's card). */
    suspend fun resolveOne(c: Channel, s: Src): List<StreamItem> = withContext(Dispatchers.IO) {
        val p0 = System.currentTimeMillis()
        val l = runCatching { linksOf(s) }.getOrDefault(emptyList())
        ActLog.add("LIVETV", "${c.name} · ${s.pluginName} (picked): ${l.size} links in ${System.currentTimeMillis() - p0} ms")
        if (l.isNotEmpty()) noteRecent(c.id)
        l
    }
}
