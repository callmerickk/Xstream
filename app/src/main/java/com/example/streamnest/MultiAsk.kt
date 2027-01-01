package com.example.streamnest

import android.content.Context
import com.lagradost.cloudstream3.CsBridge
import com.lagradost.cloudstream3.MainAPI
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

/**
 * 0.9.83 (owner's idea): CineStream and StreamPlay ask dozens of sites each. They know a title by its TMDB / IMDb number, so
 * they are asked for the links at once: no search, no page, no guessing by name. Each link keeps the name of the site inside
 * the plugin it came from. They run on the phone like every plugin, a few sites at a time.
 */
object MultiAsk {
    private const val CINE = "com.megix.CineStreamProvider"
    private const val PLAY = "com.phisher98.StreamPlay"
    const val CINE_PLUGIN = "CineStream"
    const val PLAY_PLUGIN = "StreamPlay"

    fun isMulti(api: MainAPI): Boolean = api.javaClass.name.let { it == CINE || it == PLAY }
    fun isMultiName(name: String): Boolean = name.removePrefix("CloudStream · ").let { it == CINE_PLUGIN || it == PLAY_PLUGIN }
    /** The other catalogues these two plugins bring (anime, Trakt, Simkl…): they ask the same sites again. */
    fun twin(api: MainAPI): Boolean = !isMulti(api) && api.javaClass.name.let { it.startsWith("com.megix.Cine") || it.startsWith("com.phisher98.StreamPlay") }

    // ── what a title is ──
    private class Facts(val imdb: String) {
        @Volatile var tmdb: Int? = null
        @Volatile var lang: String = ""
        @Volatile var countries: List<String> = emptyList()
        @Volatile var cartoon = false
        val ready = CompletableDeferred<Unit>()
    }
    private val facts = java.util.concurrent.ConcurrentHashMap<String, Facts>()
    private val byName = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private fun nameKey(name: String, year: Int?, series: Boolean) = "${name.trim().lowercase()}|$year|$series"

    /** Called when a title is asked for: which IMDb number the name stands for, and TMDB's number (looked up once). */
    fun open(vm: AppViewModel, id: String, name: String, year: Int?, series: Boolean) {
        val imdb = id.substringBefore(':')
        if (!imdb.startsWith("tt")) return
        if (byName.size > 300) byName.clear()
        byName[nameKey(name, year, series)] = imdb
        if (facts.size > 300) facts.clear()
        val f = Facts(imdb)
        if (facts.putIfAbsent("$imdb|$series", f) != null) return
        scope.launch {
            try {
                val key = vm.tmdbKey()
                if (key.isNotEmpty()) runCatching {
                    val o = Api.json.parseToJsonElement(Api.get("https://api.themoviedb.org/3/find/$imdb?api_key=$key&external_source=imdb_id")) as JsonObject
                    val r = (o[if (series) "tv_results" else "movie_results"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return@runCatching
                    f.lang = (r["original_language"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                    f.countries = (r["origin_country"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
                    f.cartoon = (r["genre_ids"] as? JsonArray)?.any { (it as? JsonPrimitive)?.intOrNull == 16 } == true
                    f.tmdb = (r["id"] as? JsonPrimitive)?.intOrNull
                    OrigLang.learn(imdb, f.lang)
                }
            } finally { f.ready.complete(Unit); if (f.tmdb == null) facts.remove("$imdb|$series", f) }
        }
    }

    /** A title whose TMDB answer is known already. */
    fun known(imdb: String, name: String, year: Int?, series: Boolean, tmdb: Int, lang: String, countries: List<String> = emptyList()) {
        byName[nameKey(name, year, series)] = imdb
        facts["$imdb|$series"] = Facts(imdb).also { it.tmdb = tmdb; it.lang = lang; it.countries = countries; it.ready.complete(Unit) }
    }

    /** What the plugin's own page would have handed to its link search; null = the title's number isn't known. */
    suspend fun data(api: MainAPI, name: String, year: Int?, series: Boolean, season: Int?, episode: Int?): String? {
        val imdb = byName[nameKey(name, year, series)] ?: return null
        val f = facts["$imdb|$series"]
        if (f != null) withTimeoutOrNull(2_500) { f.ready.await() }
        val tmdb = f?.tmdb
        val lang = f?.lang.orEmpty()
        val indian = lang in INDIAN || "IN" in f?.countries.orEmpty()
        val asian = lang in ASIAN
        val anime = f?.cartoon == true && lang == "ja"
        return if (api.javaClass.name == CINE) buildJsonObject {
            put("title", name); put("id", imdb); put("imdb_id", imdb); tmdb?.let { put("tmdbId", it) }
            put("tvtype", if (series) "series" else "movie"); year?.let { put("year", it.toString()) }
            if (series) { put("season", season ?: 1); put("episode", episode ?: 1); put("imdbSeason", season ?: 1); put("imdbEpisode", episode ?: 1) }
            put("isAnime", anime); put("isBollywood", indian); put("isAsian", asian && !anime); put("isCartoon", f?.cartoon == true && !anime); put("isKitsu", false)
        }.toString() else {
            if (tmdb == null) return null
            buildJsonObject {
                put("id", tmdb); put("imdbId", imdb); put("type", if (series) "tv" else "movie")
                if (series) { put("season", season ?: 1); put("episode", episode ?: 1) }
                put("title", name); put("orgTitle", name); year?.let { put("year", it); put("airedYear", it) }
                put("isAnime", anime); put("isAsian", asian && !anime); put("isBollywood", indian); put("isCartoon", f?.cartoon == true && !anime); put("isMovie", !series)
            }.toString()
        }
    }

    // ── which sites inside ──
    /**
     * Left off: 4KHDHub and HDHub4u (asked directly already, owner), torrents (the player can't play them), and sites whose
     * reader works its way through a bot check or keeps a hidden browser open.
     */
    private val cineOff = listOf("p_4khdhub", "p_hdhub4u", "p_torrentio", "p_torrentsdb", "p_animetosho", "p_animetoshohttp", "p_hexa", "p_bollywood", "p_primesrc")
    private val playOff = listOf("4khdhub", "hdhub4u", "HexaSU", "anichi", "anidap", "anilight", "enma", "Atlantic", "catflix", "flicx", "XDMovies", "gramcinema", "animetosho", "anisuge", "aniwaves")
    /** …and a site you already have as its own plugin. */
    private val own = listOf(Triple("vega", listOf("p_vegamovies", "p_rogmovies"), listOf("vegamovies", "Rogmovies")), Triple("moviebox", listOf("p_moviebox"), listOf("moviebox")),
        Triple("bollyflix", listOf("p_bollyflix"), listOf("bollyflix")), Triple("moviesdrive", listOf("p_moviesdrive"), listOf("moviesdrive")),
        Triple("uhdmovies", listOf("p_uhdmovies"), listOf("uhdmovies")), Triple("movies4u", listOf("p_movies4u"), listOf("Movies4u")))

    /** Before either plugin loads: a few sites at a time, a short wait for each, and the sites above off. Your own changes in its settings stay. */
    fun prepare(ctx: Context, e: CsPluginEntry) = runCatching {
        val mine = ctx.getSharedPreferences("multi_ask", Context.MODE_PRIVATE)
        val names = CsPlugins.enabledEntries().map { it.internalName.lowercase() }
        when (e.internalName) {
            CINE_PLUGIN -> {
                val off = cineOff + own.filter { o -> names.any { o.first in it } }.flatMap { it.second }
                val done = mine.getStringSet("cine", emptySet()).orEmpty()
                val todo = off - done
                val p = ctx.getSharedPreferences("cs_keys", Context.MODE_PRIVATE).edit()
                todo.forEach { p.putString(it, "false") }
                if ("limits" !in done) p.putString("ScrapeConcurrency", "8")
                p.commit(); mine.edit().putStringSet("cine", done + off + "limits").apply()
            }
            PLAY_PLUGIN -> {
                val off = playOff + own.filter { o -> names.any { o.first in it } }.flatMap { it.third }
                val done = mine.getStringSet("play", emptySet()).orEmpty()
                val sp = ctx.getSharedPreferences("StreamPlay", Context.MODE_PRIVATE)
                val p = sp.edit().putStringSet("disabled_providers", sp.getStringSet("disabled_providers", emptySet()).orEmpty() + (off - done))
                if ("limits2" !in done) p.putInt("provider_concurrency", 10).putInt("provider_timeout_sec", 14).putInt("struggling_timeout_sec", 8)
                p.commit(); mine.edit().putStringSet("play", done + off + "limits2").apply()
            }
        }
    }.onFailure { ActLog.add("PLUGIN", "${e.name}: its settings weren't written (${it.javaClass.simpleName})") }

    /** StreamPlay opens a hidden browser page for one anime site while it loads: closed again (that site is off). */
    fun loaded(ctx: Context, e: CsPluginEntry, reg: CsBridge.Registered) {
        if (e.internalName != PLAY_PLUGIN) return
        favSwitch(ctx, reg)
        scope.launch {
            repeat(3) {
                delay(2_500)
                withContext(Dispatchers.Main) {
                    runCatching {
                        val c = reg.plugin.javaClass.classLoader!!.loadClass("com.phisher98.EnmaDecryptor")
                        val f = c.getDeclaredField("webView").apply { isAccessible = true }
                        (f.get(null) as? android.webkit.WebView)?.let { w -> w.stopLoading(); w.destroy(); f.set(null, null); ActLog.add("PLUGIN", "StreamPlay: its hidden page closed") }
                    }
                }
            }
        }
    }

    // ── Play4u, Vidly and BingeAPI (the owner's favourites): playlists with several qualities and languages ──
    /**
     * Inside StreamPlay they wait behind dozens of other sites, and its time limit cut BingeAPI off in the middle of its
     * servers (it opens them one after the other). So they are asked by themselves, at once, each with its own time.
     * Play4u: one page, one playlist with Hindi and English inside, and two mirrors of it.
     */
    const val PLAY4U = "Play4u"
    const val VIDLY = "Vidly"
    const val BINGE = "BingeAPI"
    private val favIds = setOf("play4u", "vidly", "bingeapi")
    fun isFav(s: StreamItem): Boolean = isMultiName(s.addonName) && s.stream.name.orEmpty().let { it.startsWith(PLAY4U, true) || it.startsWith(VIDLY, true) || it.startsWith(BINGE, true) }
    /** Among the favourites: several languages in one playlist first. */
    fun favRank(s: StreamItem): Int = if (!isFav(s)) 3 else s.stream.name.orEmpty().let { if (it.startsWith(PLAY4U, true)) 0 else if (it.startsWith(VIDLY, true)) 1 else 2 }
    private fun favCalls(loader: ClassLoader?): Pair<Any, List<java.lang.reflect.Method>>? = runCatching {
        val c = loader!!.loadClass("com.phisher98.StreamPlayExtractor")
        val inst = c.getField("INSTANCE").get(null)
        val ms = listOf("invokePlay4u" to 6, "invokeVidly" to 6, "invokeBingeApi" to 7).map { (n, k) -> c.methods.first { it.name == n && it.parameterTypes.size == k } }
        inst to ms
    }.getOrNull()

    /** All links of a title from [api]; for StreamPlay the two favourites start at the same moment as the rest. */
    suspend fun links(api: MainAPI, data: String, sub: (com.lagradost.cloudstream3.SubtitleFile) -> Unit, link: (com.lagradost.cloudstream3.utils.ExtractorLink) -> Unit): Boolean {
        val fav = if (api.javaClass.name == PLAY) favCalls(api.javaClass.classLoader) else null
        if (fav == null) return api.loadLinks(data, false, sub, link)
        return kotlinx.coroutines.coroutineScope {
            val d = Api.json.parseToJsonElement(data) as JsonObject
            fun n(k: String) = (d[k] as? JsonPrimitive)?.intOrNull
            val both: (Any?) -> Unit = { x -> when (x) { is com.lagradost.cloudstream3.SubtitleFile -> sub(x); is com.lagradost.cloudstream3.utils.ExtractorLink -> link(x) } }
            fav.second.forEach { m ->
                launch(Dispatchers.IO) {
                    val name = when (m.name) { "invokePlay4u" -> PLAY4U; "invokeVidly" -> VIDLY; else -> BINGE }
                    val got = java.util.concurrent.atomic.AtomicInteger()
                    val cb: (Any?) -> Unit = { if (it is com.lagradost.cloudstream3.utils.ExtractorLink) got.incrementAndGet(); both(it) }
                    val t0 = System.currentTimeMillis()
                    var why = ""
                    for (round in 0..1) {
                        try {
                            withTimeoutOrNull(20_000) {
                                kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn<Any?> { c ->
                                    try { if (name == PLAY4U) m.invoke(fav.first, (d["imdbId"] as? JsonPrimitive)?.contentOrNull, n("season"), n("episode"), cb, cb, c)
                                        else if (name == VIDLY) m.invoke(fav.first, n("id"), n("season"), n("episode"), cb, cb, c)
                                        else m.invoke(fav.first, n("id"), (d["imdbId"] as? JsonPrimitive)?.contentOrNull, n("season"), n("episode"), cb, cb, c)
                                    } catch (e: java.lang.reflect.InvocationTargetException) { throw e.targetException }
                                }
                            } ?: run { why = "stopped after 20 s" }
                        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Throwable) { why = e.message?.take(80) ?: e.javaClass.simpleName }
                        if (got.get() > 0 || System.currentTimeMillis() - t0 > 8_000) break
                        if (round == 0) delay(1_200)   // one refusal isn't the end: it often answers the second time
                    }
                    ActLog.add("CSPLAY", "$name: ${got.get()} link(s) in ${System.currentTimeMillis() - t0} ms" + if (why.isNotEmpty()) " · $why" else "")
                    if (got.get() == 0) CsBridge.sink?.invoke("[W/StreamPlay] Provider $name stopped after ${if (why.isEmpty()) "no links" else why}")
                }
            }
            api.loadLinks(data, false, sub, link)
        }
    }

    /** Asked directly → off in StreamPlay's own round; if a new version of the plugin has them no more where they were: back on. */
    private fun favSwitch(ctx: Context, reg: CsBridge.Registered) = runCatching {
        val sp = ctx.getSharedPreferences("StreamPlay", Context.MODE_PRIVATE); val mine = ctx.getSharedPreferences("multi_ask", Context.MODE_PRIVATE)
        val off = sp.getStringSet("disabled_providers", emptySet()).orEmpty()
        val direct = favCalls(reg.plugin.javaClass.classLoader) != null
        if (direct && !off.containsAll(favIds)) sp.edit().putStringSet("disabled_providers", off + favIds).commit()
        if (!direct && mine.getBoolean("fav", false)) sp.edit().putStringSet("disabled_providers", off - favIds).commit()
        mine.edit().putBoolean("fav", direct).apply()
        ActLog.add("PLUGIN", "StreamPlay: Play4u, Vidly and BingeAPI ${if (direct) "are asked directly" else "aren't where they were: asked with the others"}")
    }

    private val INDIAN = setOf("hi", "ta", "te", "ml", "kn", "bn", "mr", "pa", "gu", "or", "as", "ur", "bh", "sa")
    private val ASIAN = setOf("ko", "zh", "cn", "th", "ja", "tl", "id", "vi")
}
