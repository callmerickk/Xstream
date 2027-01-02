package com.example.streamnest

import android.content.Context
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lagradost.cloudstream3.AnimeLoadResponse
import com.lagradost.cloudstream3.CsBridge
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MovieLoadResponse
import com.lagradost.cloudstream3.MovieSearchResponse
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvSeriesLoadResponse
import com.lagradost.cloudstream3.TvSeriesSearchResponse
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** "Instant Download" links (one-time download pages, mostly 403 / broken for players): left out everywhere. */
// "Instant Download" and "10Gbps" links are download-only: they never play in a player.
// "V-Cloud (Download)", "Download" servers and Google Drive download links are files to save, not to stream: hidden too.
private val instantRx = Regex("(?i)instant[\\s(\\[_-]*download|10\\s*gbps|\\(\\s*download\\s*\\)|\\bdownload\\b")
private val downloadHost = Regex("(?i)video-downloads\\.googleusercontent\\.com|drive\\.google\\.com|drive\\.usercontent\\.google\\.com")
fun isInstantDownloadName(vararg texts: String?): Boolean = texts.any { it != null && instantRx.containsMatchIn(it) }
fun isDownloadHost(url: String?): Boolean = url != null && downloadHost.containsMatchIn(url.substringBefore('?'))
fun StreamItem.isInstantDownload(): Boolean = isInstantDownloadName(stream.name, stream.title, stream.description, stream.behaviorHints?.filename) || isDownloadHost(stream.url)
/** Play manually shows Full HD and up (and files that don't say): 480p / 720p only play when nothing else can. */
fun StreamItem.manualOk(): Boolean = !isInstantDownload() && effectiveRes() !in 1..720

/** Runs [block] off the caller with a hard deadline: plugins sometimes block a thread (not cancellable), so on
 *  timeout the work is abandoned instead of waited for. */
internal suspend fun <T> withDeadline(ms: Long, block: suspend () -> T): T? {
    val d = CoroutineScope(Dispatchers.IO + kotlinx.coroutines.SupervisorJob()).async { block() }
    // 0.9.52: also stopped when the caller is (you left the title): five 14 s searches went on behind the next one.
    return try { withTimeoutOrNull(ms) { d.await() } } finally { d.cancel() }
}

/** One server's links for one title, grouped like CloudStream shows them: qualities, audio and subtitles together. */
data class CsGroup(val provider: String, val source: String, val type: String, val qualities: List<String>, val audios: List<String>, val subs: Int, val links: Int, val firstMs: Long, val playMs: Long? = null, val playErr: String? = null,
    /** Where the file lies · why there is nothing, in plain words. */ val storage: String = "", val why: String? = null)
data class CsTitleResult(val title: String, val provider: String, val ok: Boolean, val summary: String, val groups: List<CsGroup>, val totalMs: Long, val plugin: String = "")

/**
 * Source Test › CloudStream: for each chosen title and each switched-on plugin provider — search, match (name, year,
 * type, IMDb id when the plugin gives one), load, pick the episode, collect the links (with the time each arrived),
 * read every HLS playlist (qualities, audio, subtitles), and optionally play the best link to its first picture.
 * Every step is written to a log you can save, copy or share.
 */
object CsTester {
    val running = MutableStateFlow(false)
    val step = MutableStateFlow("")
    val results = MutableStateFlow<List<CsTitleResult>>(emptyList())
    val logFile = MutableStateFlow<File?>(null)
    private var job: Job? = null
    private var lastTitles: List<TestTitle> = emptyList()
    /** One player at a time; the searches run three at a time. */
    private val playing = kotlinx.coroutines.sync.Mutex()
    private val testScope = CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Default)
    private val buf = StringBuilder()
    private fun w(s: String) { synchronized(buf) { buf.append(SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date())).append("  ").append(s).append('\n') } }

    fun stop() { job?.cancel(); job = null; running.value = false; step.value = "Stopped" }

    fun start(scope: CoroutineScope, ctx: Context, vm: AppViewModel, manual: Meta?, playTest: Boolean, only: Set<String>? = null) {
        if (running.value) return
        running.value = true; if (only == null) results.value = emptyList() else results.value = results.value.filter { it.plugin !in only }; synchronized(buf) { buf.setLength(0) }
        // Own scope, off the main thread: plugins parse pages here, and the test keeps going if you leave the screen.
        job = testScope.launch {
            CsBridge.sink = { w("    · $it") }
            try { run(ctx, vm, manual, playTest, only) } catch (e: Throwable) { w("STOPPED: ${e.javaClass.simpleName}: ${e.message}") }
            finally {
                CsBridge.sink = null
                logFile.value = writeLog(ctx)
                running.value = false; step.value = "Done"
                SourceTester.releaseTestSurface()
            }
        }
    }

    private suspend fun run(ctx: Context, vm: AppViewModel, manual: Meta?, playTest: Boolean, only: Set<String>?) {
        w("${Brand.NAME} ${BuildConfig.VERSION_NAME} · CloudStream plugin test · ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} · Android ${android.os.Build.VERSION.RELEASE}")
        step.value = "Reading repositories…"
        if (CsPlugins.catalog.value.isEmpty()) CsPlugins.refresh()?.let { w("Repositories: $it") }
        val entries = CsPlugins.enabledEntries()
        w("Plugins switched on: " + entries.joinToString { "${it.name} v${it.version}" }.ifEmpty { "none" })
        w(TmdbAuth.label(TmdbAuth.check(vm.tmdbKey())) + " (titles come from the Home rows when TMDB can't be used)")
        // Load every plugin, timing each.
        for (e in entries) {
            step.value = "Loading ${e.name}…"
            val t0 = SystemClock.elapsedRealtime()
            runCatching { CsPlugins.ensureLoaded(e) }
                .onSuccess { r -> w("LOAD ${e.name}: ${SystemClock.elapsedRealtime() - t0} ms · providers: ${r.apis.joinToString { "${it.name} (${it.mainUrl})" }} · link readers: ${r.extractors.joinToString { it.name }}") }
                .onFailure { t -> w("LOAD ${e.name}: FAILED ${t.javaClass.simpleName}: ${t.message}" + (t.cause?.let { " ← ${it.javaClass.simpleName}: ${it.message}" } ?: "")) }
        }
        val providers = CsPlugins.providers()
        if (providers.isEmpty()) { w("No provider loaded — nothing to test."); return }
        val titles = if (only != null && lastTitles.isNotEmpty()) lastTitles else if (manual != null) listOf(TestTitle(manual.id.substringBefore(":"), manual.type, manual.name, manual.releaseInfo?.take(4), manual.id.substringBefore(":") + if (manual.type == "series") ":1:1" else "", "${manual.name} (picked)"))
        else buildList {
            for (tv in listOf(false, false, true, true)) { step.value = "Picking titles…"; SourceTester.pickOne(vm, tv, map { it.imdb }.toSet())?.let { add(it) } }
        }
        lastTitles = titles
        w("Titles: " + titles.joinToString { it.label })
        if (titles.isEmpty()) { w("No titles to test: TMDB didn't answer and Home has no rows yet. Open Home once, then run the test again."); return }
        val all = providers.filter { (e, a) -> !MultiAsk.twin(a) && !PluginSources.browseShelf(a.name) && !PluginSources.musicOnly(a) && (only == null || label(a, e) in only) }
        for (t in titles) kotlinx.coroutines.coroutineScope {
            val gate = kotlinx.coroutines.sync.Semaphore(3)
            all.forEach { (e, api) -> launch {
                gate.acquire()
                try {
                    step.value = "${api.name} · ${t.name}"
                    val r = testOne(ctx, vm, api, e, t, playTest).copy(plugin = label(api, e))
                    synchronized(results) { results.value = results.value + r }
                } finally { gate.release() }
            } }
        }
        w("")
        w("SUMMARY")
        results.value.groupBy { it.provider }.forEach { (p, rs) ->
            val ok = rs.count { it.ok }
            w("  $p: ${ok}/${rs.size} titles with links · avg ${rs.filter { it.ok }.map { it.totalMs }.average().takeIf { !it.isNaN() }?.toLong() ?: 0} ms to links")
        }
    }

    /** The provider's name; two plugins with the same name are told apart by who makes them. */
    private fun label(a: MainAPI, e: CsPluginEntry): String =
        if (a.name.contains("moviebox", true)) a.name + " (" + e.repo.substringAfter(".com/").substringBefore('/') + (if (e.internalName.endsWith("IN")) ", IN" else "") + ")" else a.name

    /** A site's title without the year, quality, language and file details ("Movie (2019) WEB-DL [Hindi…] 1080p…" → "Movie"). */
    fun cleanTitle(raw: String): String {
        var t = raw.replace(Regex("(?i)^download\\s+"), "")
        val parenYear = Regex("\\(\\s*(19|20)\\d{2}").containsMatchIn(t)
        val cut = listOfNotNull(Regex("\\(\\s*(19|20)\\d{2}"), Regex("\\[|\\{|\\|"), if (parenYear) null else Regex("(?i)\\b(19|20)\\d{2}\\b"),
            Regex("(?i)\\b(season|s\\d{1,2}e?\\d*|complete|web[- ]?series|dual audio|hindi|english|bluray|web-?dl|webrip|hdtc|hdrip|\\d{3,4}p|4k)\\b"))
            .mapNotNull { it.find(t)?.range?.first }.filter { it > 0 }.minOrNull()
        if (cut != null) t = t.substring(0, cut)
        return t.replace("&", " and ").trim(' ', '-', '–', ':', '.')
    }
    private fun words(s: String) = s.lowercase().replace(Regex("[^a-z0-9 ]"), " ").split(" ").filter { it.isNotBlank() && it !in setOf("the", "a", "an", "of", "and") }
    private fun norm(s: String) = s.lowercase().replace(Regex("[^a-z0-9]"), "")
    private fun similarity(a: String, b: String): Double {
        val x = norm(cleanTitle(a)); val y = norm(b.replace("&", " and "))
        if (x.isEmpty() || y.isEmpty()) return 0.0
        if (x == y) return 1.0
        val wa = words(cleanTitle(a)).toSet(); val wb = words(b).toSet()
        if (wa.isEmpty() || wb.isEmpty()) return 0.0
        val jac = wa.intersect(wb).size.toDouble() / wa.union(wb).size
        return jac * 0.9
    }
    private fun yearOf(r: SearchResponse): Int? = (r as? MovieSearchResponse)?.year ?: (r as? TvSeriesSearchResponse)?.year
        ?: Regex("\\b(19|20)\\d{2}\\b").find(r.name)?.value?.toIntOrNull()

    private suspend fun testOne(ctx: Context, vm: AppViewModel, api: MainAPI, e: CsPluginEntry, t: TestTitle, playTest: Boolean): CsTitleResult {
        val series = t.type == "series"
        val season = t.videoId.split(":").getOrNull(1)?.toIntOrNull()
        val episode = t.videoId.split(":").getOrNull(2)?.toIntOrNull()
        w("")
        w("== ${api.name} (${e.name}) · ${t.label}${if (series) " · S${season}E${episode}" else ""}")
        val t0 = SystemClock.elapsedRealtime()
        fun ms() = SystemClock.elapsedRealtime() - t0
        fun fail(why: String) = CsTitleResult(t.name, api.name, false, why, emptyList(), ms()).also { w("  ✗ $why (${ms()} ms)") }
        // 1. Search
        val q = t.name.substringBefore(" (").trim()
        if (MultiAsk.isMulti(api)) {
            val year = t.year?.take(4)?.toIntOrNull()
            MultiAsk.open(vm, t.imdb, q, year, series)
            val d = MultiAsk.data(api, q, year, series, season, episode) ?: return fail("the title's TMDB number isn't known")
            return fromData(ctx, vm, api, t, playTest, d, t0)
        }
        val found = try { withDeadline(30_000) { try { api.search(q, 1)?.items ?: api.search(q) } catch (x: NotImplementedError) { api.search(q) } } }
            catch (x: Throwable) { return fail("search error ${x.javaClass.simpleName}: ${x.message?.take(160)}") }
        if (found == null) {
            // Nothing back: is the site even reachable from here?
            val probe = runCatching { withTimeoutOrNull(10_000) { com.lagradost.cloudstream3.app.get(api.mainUrl) } }.getOrNull()
            return fail("search gave nothing back · ${api.mainUrl} answers " + (probe?.let { "${it.code}${if (it.url.trimEnd('/') != api.mainUrl.trimEnd('/')) " (moved to ${it.url})" else ""}" } ?: "nothing (unreachable)"))
        }
        w("  search \"$q\": ${found.size} results in ${ms()} ms" + found.take(5).joinToString("") { "\n     · ${it.name} [${it.type}${yearOf(it)?.let { y -> ", $y" } ?: ""}] ${it.url.take(90)}" })
        val wantYear = t.year?.take(4)?.toIntOrNull()
        val scored = found.map { r ->
            var sc = similarity(r.name, q)
            val y = yearOf(r)
            // Movies: the year must fit. Series: sites show the season's year, so it only helps when it matches.
            if (wantYear != null && y != null) sc += when { kotlin.math.abs(y - wantYear) <= 1 -> 0.2; series -> 0.0; else -> -0.4 }
            // Season pages ("… Season 3 …"): the right season wins, others drop.
            if (series) Regex("(?i)season\\s*(\\d+)|\\bS(\\d{1,2})\\b").find(r.name)?.let { m ->
                val n = (m.groupValues[1].ifEmpty { m.groupValues[2] }).toIntOrNull()
                if (n != null) sc += if (n == (season ?: 1)) 0.25 else -0.6
            }
            val isSeries = r.type in setOf(TvType.TvSeries, TvType.Anime, TvType.AsianDrama, TvType.Cartoon, TvType.Documentary) || Regex("(?i)season|web series|episode").containsMatchIn(r.name)
            val typeKnown = r.type != null && !(r.type == TvType.Movie && Regex("(?i)season|web series").containsMatchIn(r.name))
            if (typeKnown) sc += if (isSeries == series) 0.05 else -0.2
            r to sc
        }.sortedByDescending { it.second }
        scored.take(3).forEach { (r, sc) -> w("     score ${"%.2f".format(sc)} · \"${cleanTitle(r.name)}\" (${yearOf(r) ?: "no year"})") }
        val best = scored.firstOrNull()?.takeIf { it.second >= 0.7 } ?: return fail("no matching result (best: ${scored.firstOrNull()?.let { "${cleanTitle(it.first.name)} ${"%.2f".format(it.second)}" } ?: "none"})")
        w("  match: ${best.first.name} (score ${"%.2f".format(best.second)})")
        // 2. Load
        val t1 = SystemClock.elapsedRealtime()
        val lr: LoadResponse = try { withDeadline(30_000) { api.load(best.first.url) } } catch (x: Throwable) { return fail("load error ${x.javaClass.simpleName}: ${x.message?.take(160)}") }
            ?: return fail("load: nothing in 30 s (a request the plugin made hung — see the http lines above)")
        val imdb = lr.syncData["imdb"]
        w("  load: ${lr.javaClass.simpleName} \"${lr.name}\" ${lr.year ?: ""} in ${SystemClock.elapsedRealtime() - t1} ms" + (imdb?.let { " · IMDb $it ${if (it == t.imdb) "✓ same title" else "✗ different from ${t.imdb}"}" } ?: ""))
        if (imdb != null && imdb.startsWith("tt") && imdb != t.imdb) return fail("another title: ${lr.name} ($imdb)")
        val data: String = when (lr) {
            is MovieLoadResponse -> lr.dataUrl
            // A movie that the site keeps as a one-episode "series": play that episode.
            is TvSeriesLoadResponse -> if (!series && lr.episodes.isNotEmpty()) { w("    movie kept as ${lr.episodes.size} episode(s): using the first"); lr.episodes.first().data } else {
                w("    episodes: ${lr.episodes.size} · seasons: ${lr.episodes.mapNotNull { it.season }.distinct().sorted().joinToString()}")
                (lr.episodes.firstOrNull { (it.season ?: 1) == (season ?: 1) && it.episode == (episode ?: 1) } ?: lr.episodes.firstOrNull { it.episode == (episode ?: 1) && it.season == null })?.data
                    ?: return fail("episode S${season}E${episode} not found")
            }
            is AnimeLoadResponse -> lr.episodes.values.flatten().firstOrNull { it.episode == (episode ?: 1) }?.data ?: return fail("episode not found")
            else -> return fail("unknown page type ${lr.javaClass.simpleName}")
        }
        return fromData(ctx, vm, api, t, playTest, data, t0)
    }

    /** The links of one title from one provider, read and played. */
    private suspend fun fromData(ctx: Context, vm: AppViewModel, api: MainAPI, t: TestTitle, playTest: Boolean, data: String, t0: Long): CsTitleResult {
        fun ms() = SystemClock.elapsedRealtime() - t0
        fun fail(why: String) = CsTitleResult(t.name, api.name, false, why, emptyList(), ms()).also { w("  ✗ $why (${ms()} ms)") }
        // 3. Links
        val t2 = SystemClock.elapsedRealtime()
        val links = java.util.concurrent.CopyOnWriteArrayList<Pair<Long, ExtractorLink>>()
        val subs = java.util.concurrent.CopyOnWriteArrayList<SubtitleFile>()
        var skipped = 0
        val ok = try {
            withDeadline(45_000) { MultiAsk.links(api, data, all = true, sub = { subs += it }, link = { l ->
                // "Instant Download" links are left out everywhere.
                if (isInstantDownloadName(l.name, l.source)) skipped++ else links += (SystemClock.elapsedRealtime() - t2) to l
            }) }
        } catch (x: Throwable) { w("  loadLinks error ${x.javaClass.simpleName}: ${x.message?.take(200)}"); false }
        if (skipped > 0) w("  left out $skipped \"Instant Download\" link(s)")
        w("  loadLinks: ${links.size} links, ${subs.size} subtitles in ${SystemClock.elapsedRealtime() - t2} ms" + (if (ok == null) " (stopped at 45 s)" else ""))
        links.forEach { (at, l) ->
            w("    +${at}ms ${l.source} · ${l.name} · ${com.lagradost.cloudstream3.utils.Qualities.getStringByInt(l.quality).ifEmpty { "?" }} · ${l.type} · ${hostOf(l.url)}" +
                (if (l.referer.isNotBlank()) " · referer ${hostOf(l.referer)}" else "") + (if (l.headers.isNotEmpty()) " · headers ${l.headers.keys.joinToString()}" else ""))
        }
        subs.take(8).forEach { w("    sub: ${it.lang} · ${hostOf(it.url)}") }
        // Sites inside the plugin that gave nothing, as the plugin itself reports them.
        val quiet = if (!MultiAsk.isMulti(api)) emptyList() else Regex("Provider (\\S+) (stopped after|failed, retrying:|failed:) ?([^\\n]*)").findAll(synchronized(buf) { buf.toString() }.substringAfterLast("== ${api.name} (")).map { m ->
            CsGroup(api.name, m.groupValues[1], "", emptyList(), emptyList(), 0, 0, 0, why = if (m.groupValues[2].startsWith("stopped")) (if (m.groupValues[3].startsWith("no links")) "It gave no links" else "No answer in time") else plainWhy(m.groupValues[3]).let { if (it.length > 60) "Didn't work" else it })
        }.distinctBy { it.source.lowercase() }.filter { q -> links.none { it.second.source.equals(q.source, true) } }.toList()
        if (links.isEmpty()) return fail("no links").copy(groups = quiet)
        // 4. Group per server; read HLS playlists.
        val groups = links.groupBy { if (it.second.source.equals(MultiAsk.BINGE, true)) SrcMemo.key(api.name, it.second.name).substringAfter('|').ifBlank { it.second.source } else it.second.source }.map { (src, ls) ->
            val first = ls.minOf { it.first }
            val hls = ls.firstOrNull { it.second.type == ExtractorLinkType.M3U8 }?.second
            val probe = hls?.let { probeHls(it) }
            val qs = (ls.map { com.lagradost.cloudstream3.utils.Qualities.getStringByInt(it.second.quality) }.filter { it.isNotBlank() } + probe?.first.orEmpty()).distinct()
            probe?.let { (v, a, s) -> w("    HLS ${src}: qualities ${v.joinToString().ifEmpty { "?" }} · audio ${a.joinToString().ifEmpty { "one" }} · subtitles ${s.joinToString().ifEmpty { "none" }}") }
            CsGroup(api.name, src, ls.map { it.second.type.name }.distinct().joinToString("/"), qs, probe?.second.orEmpty().ifEmpty { said(ls.map { it.second.name }) }, subs.size + (probe?.third?.size ?: 0), ls.size, first, storage = storageOf(hostOf((hls ?: ls.first().second).url)))
        }.toMutableList()
        // 5. Play the best link of each server to its first picture.
        if (playTest) groups.indices.forEach { i ->
            val g = groups[i]
            val best = links.map { it.second }.filter { it.source == g.source || (g.source.startsWith(MultiAsk.BINGE, true) && it.source.equals(MultiAsk.BINGE, true) && SrcMemo.key(api.name, it.name).substringAfter('|') == g.source) }.maxByOrNull { it.quality } ?: return@forEach
            step.value = "Playing ${g.source} · ${t.name}"
            val item = StreamItem(api.name, StreamInfo(url = best.url, name = "${api.name} · ${best.name}",
                behaviorHints = BehaviorHints(proxyHeaders = ProxyHeaders(best.getAllHeaders().takeIf { it.isNotEmpty() }))))
            StreamHeaders.remember(item)
            val (ff, err) = playing.withLock { withTimeoutOrNull(45_000) { withContext(Dispatchers.Main) { SourceTester.firstPicture(ctx, vm, best.url, null) } } } ?: (null to "no picture in 45 s")
            w("    PLAY ${g.source}: " + (ff?.let { "first picture in $it ms" } ?: "failed: $err · ${linkCheck(best.url, best.getAllHeaders())}"))
            groups[i] = g.copy(playMs = ff, playErr = err)
            SrcMemo.note(SrcMemo.key(api.name, g.source), ff, best.type == ExtractorLinkType.M3U8, best.quality.coerceAtLeast(0), emptyList())
        }
        val total = ms()
        w("  ✓ ${groups.size} server(s), first link after ${links.minOf { it.first }} ms of loadLinks · total ${total} ms")
        return CsTitleResult(t.name, api.name, true, "${links.size} links · ${groups.size} servers", groups + quiet, total)
    }

    /** Languages a link's own name gives ("Vidly • Multi-Dub (Hindi/English)"). */
    private fun said(names: List<String>) = names.flatMap { n -> QsLanguages.keys.filter { Regex("(?i)\\b$it\\b").containsMatchIn(n) } }.distinct().map { langLabel(it) }

    private fun hostOf(u: String) = runCatching { java.net.URI(u).host?.removePrefix("www.") }.getOrNull() ?: u.take(30)

    /** Reads an HLS master playlist: (qualities, audio languages, subtitle languages). */
    private suspend fun probeHls(l: ExtractorLink): Triple<List<String>, List<String>, List<String>>? = withContext(Dispatchers.IO) {
        runCatching {
            val req = okhttp3.Request.Builder().url(l.url).apply { l.getAllHeaders().forEach { (k, v) -> header(k, v) }; if (l.headers.keys.none { it.equals("user-agent", true) }) header("user-agent", com.lagradost.cloudstream3.USER_AGENT) }.build()
            val text = Api.http.newCall(req).execute().use { it.body?.string().orEmpty() }
            if (!text.contains("#EXTM3U")) return@runCatching null
            val v = Regex("RESOLUTION=\\d+x(\\d+)").findAll(text).map { "${it.groupValues[1]}p" }.distinct().toList()
            fun media(type: String) = Regex("#EXT-X-MEDIA:[^\\n]*TYPE=$type[^\\n]*").findAll(text).map { m ->
                Regex("NAME=\"([^\"]+)\"").find(m.value)?.groupValues?.get(1) ?: Regex("LANGUAGE=\"([^\"]+)\"").find(m.value)?.groupValues?.get(1) ?: "?"
            }.distinct().toList()
            Triple(v, media("AUDIO"), media("SUBTITLES"))
        }.getOrNull()
    }

    private fun writeLog(ctx: Context): File? = runCatching {
        val d = File(ctx.filesDir, "source-tests").apply { mkdirs() }
        File(d, "streamx-cloudstream-test-${SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())}.txt").apply { writeText(synchronized(buf) { buf.toString() }) }
    }.getOrNull()
}

/** The CloudStream plugin list: repositories, each plugin with a switch and its state. */
@Composable
fun CsPluginList(vm: AppViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { CsPlugins.init(ctx); if (CsPlugins.catalog.value.isEmpty()) CsPlugins.refresh() }
    val repos by CsPlugins.repos.collectAsStateWithLifecycle()
    val cat by CsPlugins.catalog.collectAsStateWithLifecycle()
    val on by CsPlugins.enabled.collectAsStateWithLifecycle()
    val st by CsPlugins.status.collectAsStateWithLifecycle()
    var newRepo by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf<String?>(null) }
    var showAll by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Repositories", Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text("Refresh", Modifier.clip(RoundedCornerShape(12.dp)).background(Color(0x1FFFFFFF)).clickable { msg = "Refreshing…"; scope.launch { msg = CsPlugins.refresh() ?: "Up to date" } }
                .padding(horizontal = 12.dp, vertical = 6.dp), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        msg?.let { Text(it, fontSize = 12.sp, color = Muted) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(newRepo, { newRepo = it.trim() }, Modifier.weight(1f), singleLine = true, placeholder = { Text("Add a repository link (repo.json)", fontSize = 13.sp) }, shape = RoundedCornerShape(12.dp))
            Text("Add", Modifier.padding(start = 8.dp).clip(RoundedCornerShape(12.dp)).background(Accent).clickable(enabled = newRepo.startsWith("http")) {
                CsPlugins.addRepo(newRepo); newRepo = ""; scope.launch { msg = CsPlugins.refresh() ?: "Added" }
            }.padding(horizontal = 14.dp, vertical = 12.dp), fontWeight = FontWeight.Bold)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (showAll) "All plugins" else "Switched on and your picks", Modifier.weight(1f), fontSize = 12.sp, color = Muted)
            Text(if (showAll) "Show fewer" else "Show all ${cat.size}", Modifier.clickable { showAll = !showAll }.padding(6.dp), fontSize = 12.sp, color = Accent, fontWeight = FontWeight.Bold)
        }
        repos.forEach { r ->
            val list = cat.filter { it.repo == r.url }.filter { showAll || it.key in on }
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(glassy(Color(0xFF15161C))).border(1.dp, Color(0x14FFFFFF), RoundedCornerShape(16.dp)).padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(r.name.ifBlank { r.url.substringAfter("githubusercontent.com/").substringBefore("/") }, Modifier.weight(1f), fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Text("${cat.count { it.repo == r.url }} plugins", fontSize = 11.sp, color = Muted)
                    Text("  Remove", Modifier.clickable { CsPlugins.removeRepo(r.url) }, fontSize = 11.sp, color = Color(0xFFFF8A80))
                }
                list.forEach { p ->
                    Row(Modifier.padding(top = 8.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(p.name + "  v${p.version}" + (p.language?.let { " · $it" } ?: ""), fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                            Text(st[p.key] ?: (if (p.status == 0) "Marked down by its author" else p.tvTypes.joinToString(" · ")), fontSize = 11.sp, color = if (st[p.key]?.startsWith("Error") == true) Color(0xFFFF8A80) else Muted)
                        }
                        Switch(p.key in on, { v ->
                            CsPlugins.setEnabled(p.key, v)
                            if (v) scope.launch { runCatching { CsPlugins.ensureLoaded(p) }.onFailure { t -> CsPlugins.status.value = CsPlugins.status.value + (p.key to "Error: ${t.javaClass.simpleName}: ${t.message?.take(80)}") } }
                        })
                    }
                    // Plugins with their own settings screen.
                    val plug = CsPlugins.loaded[p.key]?.plugin as? com.lagradost.cloudstream3.plugins.Plugin
                    if (plug?.openSettings != null) Text("Settings", Modifier.padding(top = 2.dp).clickable { CsSettingsActivity.open(ctx, p.key) }, fontSize = 12.sp, color = Accent, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

/** Source Test › CloudStream tab. */
@Composable
fun CsTestTab(vm: AppViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val running by CsTester.running.collectAsStateWithLifecycle()
    val stepText by CsTester.step.collectAsStateWithLifecycle()
    val res by CsTester.results.collectAsStateWithLifecycle()
    val lf by CsTester.logFile.collectAsStateWithLifecycle()
    var play by remember { mutableStateOf(true) }
    var warm by remember { mutableStateOf(vm.store("csWarm") == "yes") }
    var manual by remember { mutableStateOf<Meta?>(null) }
    var msg by remember { mutableStateOf<String?>(null) }
    val filter = remember { CsTestFilter() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 120.dp)) {
        item { Text("CloudStream plugins run on ${Brand.NAME}'s own CloudStream library. Play uses the ones switched on here.", Modifier.padding(16.dp), fontSize = 12.5.sp, color = Muted) }
        item { CsPluginList(vm) }
        item {
            Column(Modifier.padding(16.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(glassy(Color(0xFF15161C))).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Test", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically) { Text("Play the best link of each server", Modifier.weight(1f), fontSize = 13.sp); Switch(play, { play = it }) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text("Keep plugins warm", fontSize = 13.sp); Text("Load them and wake their servers when ${Brand.NAME} opens", fontSize = 11.sp, color = Muted) }
                    Switch(warm, { warm = it; vm.storePut("csWarm", if (it) "yes" else "no") })
                }
                Text("One title (optional):", fontSize = 12.sp, color = Muted)
                if (manual != null) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(manual!!.name + " · " + manual!!.type, Modifier.weight(1f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text("Clear", Modifier.clickable { manual = null }.padding(6.dp), fontSize = 12.sp, color = Accent)
                } else TitleSearchBox(vm) { manual = it }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(if (running) "Stop" else if (manual != null) "Test this title" else "Test 2 movies + 2 series",
                        Modifier.clip(RoundedCornerShape(14.dp)).background(if (running) Color(0xFF3A3A42) else Accent)
                            .clickable { if (running) CsTester.stop() else CsTester.start(scope, ctx, vm, manual, play) }.padding(horizontal = 16.dp, vertical = 11.dp), fontWeight = FontWeight.Bold)
                    if (!running) Text("Warm now", Modifier.clip(RoundedCornerShape(14.dp)).background(Color(0x1FFFFFFF)).clickable {
                        msg = "Warming…"; scope.launch { val sb = StringBuilder(); CsPlugins.warmAll { sb.appendLine(it) }; msg = sb.toString().trim().ifEmpty { "Nothing switched on" } }
                    }.padding(horizontal = 16.dp, vertical = 11.dp), fontWeight = FontWeight.SemiBold)
                }
                if (!running) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    val failed = res.filter { r -> !r.ok || r.groups.none { it.playMs != null } }.map { it.plugin }.toSet()
                    if (failed.isNotEmpty()) Text("Retest failed", Modifier.clip(RoundedCornerShape(14.dp)).background(Color(0x1FFFFFFF)).clickable { CsTester.start(scope, ctx, vm, null, play, failed) }.padding(horizontal = 14.dp, vertical = 11.dp), fontWeight = FontWeight.SemiBold)
                    Text("Test MovieBox APIs", Modifier.clip(RoundedCornerShape(14.dp)).background(Color(0x1FFFFFFF)).clickable {
                        msg = "Testing 10 addresses…"; scope.launch { val sb = StringBuilder(); MbApis.test { sb.appendLine(it); ActLog.add("PLUGIN", it) }; msg = sb.toString().trim().ifEmpty { "No MovieBox plugin is switched on" } }
                    }.padding(horizontal = 14.dp, vertical = 11.dp), fontWeight = FontWeight.SemiBold)
                }
                if (running) Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Accent); Text("  $stepText", fontSize = 12.sp) }
                msg?.let { Text(it, fontSize = 11.5.sp, color = Muted, fontFamily = FontFamily.Monospace) }
            }
        }
        csTestResults(res, filter, running) { only -> CsTester.start(scope, ctx, vm, null, play, only) }
        lf?.let { f ->
            item {
                Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Save" to { msg = SourceTester.saveToDownloads(ctx, f) ?: "Saved to Downloads: ${f.name}" },
                        "Copy" to { runCatching { (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("log", f.readText().takeLast(200_000))) }; msg = "Log copied" },
                        "Share" to { SourceTester.shareLog(ctx, f) }).forEach { (n, a) ->
                        Text(n, Modifier.clip(RoundedCornerShape(12.dp)).background(Color(0x1FFFFFFF)).clickable { a() }.padding(horizontal = 14.dp, vertical = 9.dp), fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

/** Reads an HLS master playlist: (qualities, audio names, subtitle names). Null = not a playlist / unreachable. */
internal suspend fun probeHlsMaster(url: String, headers: Map<String, String>): Triple<List<String>, List<String>, List<String>>? = withContext(Dispatchers.IO) {
    runCatching {
        val req = okhttp3.Request.Builder().url(url).apply {
            headers.forEach { (k, v) -> header(k, v) }
            if (headers.keys.none { it.equals("user-agent", true) }) header("user-agent", com.lagradost.cloudstream3.USER_AGENT)
        }.build()
        val text = Api.http.newCall(req).execute().use { it.body?.string().orEmpty() }
        if (!text.contains("#EXTM3U")) return@runCatching null
        val v = Regex("RESOLUTION=\\d+x(\\d+)").findAll(text).map { "${it.groupValues[1]}p" }.distinct().toList()
        fun media(type: String) = Regex("#EXT-X-MEDIA:[^\\n]*TYPE=$type[^\\n]*").findAll(text).map { m ->
            Regex("NAME=\"([^\"]+)\"").find(m.value)?.groupValues?.get(1) ?: Regex("LANGUAGE=\"([^\"]+)\"").find(m.value)?.groupValues?.get(1) ?: "?"
        }.distinct().toList()
        Triple(v, media("AUDIO"), media("SUBTITLES"))
    }.getOrNull()
}


/** What the server says about a link (first 2 bytes): status, type, size, ranges — for play failures. */
internal suspend fun linkCheck(url: String, headers: Map<String, String>): String = withContext(Dispatchers.IO) {
    runCatching {
        val req = okhttp3.Request.Builder().url(url).header("Range", "bytes=0-1").apply {
            headers.forEach { (k, v) -> header(k, v) }
            if (headers.keys.none { it.equals("user-agent", true) }) header("user-agent", com.lagradost.cloudstream3.USER_AGENT)
        }.build()
        Api.http.newBuilder().callTimeout(15, java.util.concurrent.TimeUnit.SECONDS).build().newCall(req).execute().use { r ->
            val len = r.header("Content-Range")?.substringAfter('/')?.toLongOrNull() ?: r.header("Content-Length")?.toLongOrNull()
            "server: ${r.code} · ${r.header("Content-Type") ?: "no type"} · ${len?.let { "%.2f GB".format(it / 1e9) } ?: "size ?"} · ranges ${if (r.code == 206) "yes" else "no"}" +
                (if (r.request.url.host != java.net.URI(url).host) " · via ${r.request.url.host}" else "")
        }
    }.getOrElse { "server check failed: ${it.javaClass.simpleName}: ${it.message?.take(80)}" }
}
