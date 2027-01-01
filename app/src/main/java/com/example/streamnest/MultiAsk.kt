package com.example.streamnest

import android.content.Context
import com.lagradost.cloudstream3.CsBridge
import com.lagradost.cloudstream3.MainAPI
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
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
        // 0.9.85 (phone): StreamPlay starts at once with the IMDb number (Play4u needs no more); the rest follows when TMDB answered.
        if (!BuildConfig.IS_TV && api.javaClass.name == PLAY && f != null && !f.ready.isCompleted) {
            later[idOf(imdb, season.takeIf { series }, episode)] = { withTimeoutOrNull(4_000) { f.ready.await() }; if (f.ready.isCompleted) data(api, name, year, series, season, episode) else null }
            return buildJsonObject { put("imdbId", imdb); if (series) { put("season", season ?: 1); put("episode", episode ?: 1) } }.toString()
        }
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
                if ("limits3" !in done) p.putInt("provider_concurrency", 6).putInt("provider_timeout_sec", 10).putInt("struggling_timeout_sec", 8)
                p.commit(); mine.edit().putStringSet("play", done + off + "limits3").apply()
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

    /** Titles whose favourites (Play4u, Vidly) are still answering: nothing else may turn the light green before them, for a moment. */
    private val favBusy = java.util.concurrent.ConcurrentHashMap<String, Int>()
    fun favPending(imdb: String?): Boolean = imdb != null && (favBusy[imdb] ?: 0) > 0
    /** Titles a wide search was asked for (a missing language): every site may run. */
    private val wide = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    fun widen(id: String) { wide += id.substringBefore(':') }

    /**
     * 0.9.84: the quick, steady sites of StreamPlay, asked only when neither Play4u nor Vidly has the title. All 74 at once (about
     * 250 requests in 10 s) made the player stutter and found little more. All of them run only in a wide search or the source test.
     */
    private val quickSites = setOf("vidrock", "cyneva", "cno", "movenerds", "sweetfox", "framextv")   // 0.9.85: vumeto, vidrift, vidlink hung 8 to 14 s on his phone
    private val allSites = ("uhdmovies hianime animetosho ReAnime anidream kickass animepahe anichi zokoanime aninami anikage anilight anikoto tokyoinsider anizone miruro anisuge aniwaves enma animo anidap kyren anipm " +
        "topmovies moviesmod bollyflix vegamovies Rogmovies multimovies zshow moviesdrive superstream vidsrcxyz vidzeeapi 4khdhub hdhub4u hdmovie2 moviebox vidrock vidlink kisskh dahmermovies vidfast HexaSU Hindmoviez " +
        "Movies4u M4uhd SubtitleAPI CineVood Filmyfiy 2Embed Dudefilms XDMovies Cinejoy Cinefreak Asiaflix Vidy Atlantic XPass LMScript framextv VidUp bingeapi vidstuck play4u moviezwap extraflix mxplayer cno movenerds " +
        "vivarium vidly citadel allmovieland sweetfox flystream flicx vumeto catflix mapple vidnest castle anv koianime cyneva vidrift anivault zenbu gramcinema").split(' ').toSet()
    private val siteLock = kotlinx.coroutines.sync.Mutex()
    /** Which sites StreamPlay asks in its next round (it reads the list at the start of each one). */
    private fun sites(ctx: Context, all: Boolean) {
        runCatching {
            val sp = ctx.getSharedPreferences("StreamPlay", Context.MODE_PRIVATE); val mine = ctx.getSharedPreferences("multi_ask", Context.MODE_PRIVATE)
            val now = sp.getStringSet("disabled_providers", emptySet()).orEmpty().toSet()
            // What you (or [prepare]) switched off stays off: kept apart from the short list set here.
            val quickSet = mine.getStringSet("quickSet", null)?.toSet()
            val base = if (quickSet != null && now == quickSet) mine.getStringSet("base", emptySet()).orEmpty().toSet() else now
            val next = if (all) base else base + (allSites - quickSites)
            if (next != now) sp.edit().putStringSet("disabled_providers", next).commit()
            mine.edit().putStringSet("base", base).apply { if (all) remove("quickSet") else putStringSet("quickSet", next) }.commit()
        }
    }

    private val later = java.util.concurrent.ConcurrentHashMap<String, suspend () -> String?>()
    private fun idOf(imdb: String, season: Int?, episode: Int?) = if (season != null) "$imdb:$season:${episode ?: 1}" else imdb

    /** 0.9.85: Play4u's answer for a title, asked the moment the page opens (or earlier, for Continue watching); good for 10 minutes. */
    private class Early(val at: Long, val links: kotlinx.coroutines.Deferred<List<com.lagradost.cloudstream3.utils.ExtractorLink>>)
    private val earlyOf = java.util.concurrent.ConcurrentHashMap<String, Early>()
    fun drop(id: String) { earlyOf.remove(id) }
    suspend fun early(id: String) {
        if (BuildConfig.IS_TV || !id.startsWith("tt")) return
        if (earlyOf[id]?.let { System.currentTimeMillis() - it.at < 10 * 60_000L } == true) return
        val e = CsPlugins.enabledEntries().firstOrNull { it.internalName == PLAY_PLUGIN } ?: return
        val api = runCatching { CsPlugins.ensureLoaded(e).apis.firstOrNull { it.javaClass.name == PLAY } }.getOrNull() ?: return
        val fav = favCalls(api.javaClass.classLoader) ?: return
        val p = id.split(":")
        val d = buildJsonObject { put("imdbId", p[0]); if (p.size > 2) { put("season", p[1].toIntOrNull() ?: 1); put("episode", p[2].toIntOrNull() ?: 1) } }
        synchronized(earlyOf) {
            if (earlyOf[id]?.let { System.currentTimeMillis() - it.at < 10 * 60_000L } == true) return
            if (earlyOf.size > 60) earlyOf.clear()
            earlyOf[id] = Early(System.currentTimeMillis(), scope.async(Dispatchers.IO) {
                val l = java.util.Collections.synchronizedList(ArrayList<com.lagradost.cloudstream3.utils.ExtractorLink>())
                runCatching { favourite(PLAY4U, fav.second.first { it.name == "invokePlay4u" }, fav.first, d, {}, { l += it }) }
                l.toList()
            })
        }
    }

    /** All links of a title from [api]; StreamPlay's favourites at once, the rest only as far as needed. [all] = the source test. */
    suspend fun links(api: MainAPI, data: String, all: Boolean = false, sub: (com.lagradost.cloudstream3.SubtitleFile) -> Unit, link: (com.lagradost.cloudstream3.utils.ExtractorLink) -> Unit): Boolean {
        if (!isMulti(api)) return api.loadLinks(data, false, sub, link)
        val d = Api.json.parseToJsonElement(data) as JsonObject
        fun str(k: String) = (d[k] as? JsonPrimitive)?.contentOrNull
        fun n(k: String) = (d[k] as? JsonPrimitive)?.intOrNull
        val imdb = str("imdbId") ?: str("imdb_id") ?: ""
        val id = if (n("season") != null) "$imdb:${n("season")}:${n("episode")}" else imdb
        val everything = all || BuildConfig.IS_TV || imdb in wide
        if (api.javaClass.name != PLAY) {
            // CineStream brings mostly files that need several seconds: only when nothing else has the title, or for a missing language.
            if (!everything) { val t0 = System.currentTimeMillis(); while (System.currentTimeMillis() - t0 < 8_000) { if (HeavyGate.playable(id)) return true; delay(300) } }
            return api.loadLinks(data, false, sub, link)
        }
        val fav = favCalls(api.javaClass.classLoader)
        // 0.9.85 (owner): the first answer starts the film. Play4u, Vidly, BingeAPI and the six quickest sites together, nobody waits for
        // another; all other sites only in a wide search, a refresh or the source test.
        return kotlinx.coroutines.coroutineScope {
            val calls = fav?.second.orEmpty()
            suspend fun run(m: java.lang.reflect.Method, name: String, dd: JsonObject) = favourite(name, m, fav!!.first, dd, sub, link)
            calls.firstOrNull { it.name == "invokePlay4u" }?.let { m -> launch(Dispatchers.IO) {
                val e = earlyOf[id]?.takeIf { !all && System.currentTimeMillis() - it.at < 10 * 60_000L }
                if (e != null) e.links.await().forEach(link) else run(m, PLAY4U, d)
            } }
            val full = (if (d["id"] == null) later.remove(id)?.invoke() else data) ?: return@coroutineScope true
            val dd = Api.json.parseToJsonElement(full) as JsonObject
            if (dd["id"] == null) return@coroutineScope true
            calls.filter { it.name != "invokePlay4u" }.forEach { m -> launch(Dispatchers.IO) { run(m, if (m.name == "invokeVidly") VIDLY else BINGE, dd) } }
            siteLock.lock(); try { sites(CsPlugins.context(), everything) } finally { siteLock.unlock() }
            api.loadLinks(full, false, sub, link)
        }
    }

    private suspend fun favourite(name: String, m: java.lang.reflect.Method, inst: Any, d: JsonObject, sub: (com.lagradost.cloudstream3.SubtitleFile) -> Unit, link: (com.lagradost.cloudstream3.utils.ExtractorLink) -> Unit) {
        fun n(k: String) = (d[k] as? JsonPrimitive)?.intOrNull
        val imdb = (d["imdbId"] as? JsonPrimitive)?.contentOrNull
        val got = java.util.concurrent.atomic.AtomicInteger()
        val cb: (Any?) -> Unit = { x -> when (x) { is com.lagradost.cloudstream3.SubtitleFile -> sub(x); is com.lagradost.cloudstream3.utils.ExtractorLink -> { got.incrementAndGet(); link(x) } } }
        val t0 = System.currentTimeMillis()
        var why = ""
        for (round in 0..1) {
            // No single request may hang: 15 s on one playlist (Vidly) or one page (BingeAPI) is what made them late.
            val quick = com.lagradost.nicehttp.QuickAsk(if (name == BINGE) 4_500 else 3_000)
            try {
                withTimeoutOrNull(if (name == BINGE) 15_000 else 7_000) {
                    withContext(quick) {
                        kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn<Any?> { c ->
                            try { when (name) {
                                PLAY4U -> m.invoke(inst, imdb, n("season"), n("episode"), cb, cb, c)
                                VIDLY -> m.invoke(inst, n("id"), n("season"), n("episode"), cb, cb, c)
                                else -> m.invoke(inst, n("id"), imdb, n("season"), n("episode"), cb, cb, c)
                            } } catch (e: java.lang.reflect.InvocationTargetException) { throw e.targetException }
                        }
                    }
                    Unit
                } ?: run { why = "stopped" }
            } catch (e: kotlinx.coroutines.CancellationException) {
                if (kotlin.coroutines.coroutineContext[kotlinx.coroutines.Job]?.isActive == false) throw e
                why = "stopped"
            } catch (e: Throwable) { why = e.message?.take(80) ?: e.javaClass.simpleName }
            if (got.get() > 0) break
            if (quick.lastCode == 404) { why = "doesn't have it"; break }
            if (round == 0) delay(500)
        }
        ActLog.add("CSPLAY", "$name: ${got.get()} link(s) in ${System.currentTimeMillis() - t0} ms" + if (why.isNotEmpty()) " · $why" else "")
        if (got.get() == 0) CsBridge.sink?.invoke("[W/StreamPlay] Provider $name stopped after no links${if (why.isEmpty()) "" else " ($why)"}")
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
