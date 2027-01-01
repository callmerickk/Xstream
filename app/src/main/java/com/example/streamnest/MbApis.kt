package com.example.streamnest

import android.content.Context
import com.lagradost.cloudstream3.CsBridge
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MovieLoadResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * 0.9.83 (owner's rule, 1 Jan): MovieBox answers on ten addresses. Each is tried once (a search, the film's page, its links).
 * Three or more that work: every MovieBox plugin gets its own. Fewer: they all share the fastest. Tried again once a day, or
 * sooner after MovieBox found nothing for three titles.
 */
object MbApis {
    val HOSTS = listOf("apig.inmoviebox.com", "api.inmoviebox.com", "apii.inmoviebox.com", "api.aoneroom.com", "api7.aoneroom.com",
        "api6.aoneroom.com", "api5.aoneroom.com", "api4.aoneroom.com", "api4sg.aoneroom.com", "api3.aoneroom.com")
    class R(val host: String, val ms: Long, val found: Int, val links: Int, val why: String) { val ok get() = found > 0 }
    private const val DAY = 24 * 3600_000L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var prefs: android.content.SharedPreferences? = null
    @Volatile private var order: List<String> = emptyList()
    @Volatile private var running = false
    private val misses = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    fun init(ctx: Context) {
        if (prefs != null) return
        prefs = ctx.applicationContext.getSharedPreferences("mb_apis", Context.MODE_PRIVATE)
        order = prefs?.getString("order", "").orEmpty().split(',').filter { it in HOSTS }
    }
    private fun isMb(a: MainAPI) = a.name.contains("moviebox", true)
    private fun place(e: CsPluginEntry) = when { e.repo.contains("phisher98") -> 0; e.internalName.endsWith("IN") -> 1; else -> 2 }

    /** Which address [e] uses: its own when three or more work, else the fastest one. */
    fun hostFor(e: CsPluginEntry): String? = if (order.size >= 3) order[place(e) % order.size] else order.firstOrNull()
    fun apply(e: CsPluginEntry, reg: CsBridge.Registered) {
        if (BuildConfig.IS_TV) return
        val h = hostFor(e) ?: return
        reg.apis.filter { isMb(it) }.forEach { a -> runCatching { if (a.mainUrl != "https://$h") { a.mainUrl = "https://$h"; ActLog.add("PLUGIN", "${a.name} (${e.repo.substringAfter(".com/").substringBefore('/')}) uses $h") } } }
    }
    private fun applyAll() = CsPlugins.enabledEntries().forEach { e -> CsPlugins.loaded[e.key]?.let { apply(e, it) } }

    /** MovieBox had nothing for [title]; three different ones in a row: the addresses are tried again. */
    fun missed(title: String) { misses += title; if (misses.size >= 3 && System.currentTimeMillis() - (prefs?.getLong("at", 0L) ?: 0L) > 3600_000L) { misses.clear(); soon(0) } }
    fun found() = misses.clear()

    /** Once a day, when nothing is playing. */
    fun soon(waitMs: Long = 25_000) {
        if (BuildConfig.IS_TV || running) return
        scope.launch {
            delay(waitMs)
            if (waitMs > 0 && System.currentTimeMillis() - (prefs?.getLong("at", 0L) ?: 0L) < DAY) return@launch
            var n = 0
            while (PlayingSrc.open > 0 && n++ < 60) delay(30_000)
            test()
        }
    }

    /** Every address once, three at a time. */
    suspend fun test(log: (String) -> Unit = { ActLog.add("PLUGIN", it) }): List<R> = withContext(Dispatchers.IO) {
        if (running) return@withContext emptyList()
        running = true
        try {
            // A second copy of the plugin's class asks, so the one in use keeps its address while this runs.
            val e = CsPlugins.enabledEntries().filter { it.internalName.startsWith("MovieBoxProvider") && !it.repo.contains("phisher98") }.minByOrNull { place(it) } ?: run { log("MovieBox addresses: no plugin to ask with"); return@withContext emptyList() }
            val src = runCatching { CsPlugins.ensureLoaded(e) }.getOrNull()?.apis?.firstOrNull { isMb(it) } ?: return@withContext emptyList()
            val gate = Semaphore(3)
            val rs = HOSTS.map { h -> async { gate.withPermit { one(src, h) } } }.awaitAll()
            rs.forEach { log("MovieBox address ${it.host}: ${if (it.ok) "${it.ms} ms · ${it.found} results · ${it.links} links" else "no (${it.why})"}") }
            val withLinks = rs.filter { it.links > 0 }
            val good = (withLinks.ifEmpty { rs.filter { it.ok } }).sortedBy { it.ms }
            if (good.isNotEmpty()) {
                order = good.map { it.host }
                prefs?.edit()?.putString("order", order.joinToString(","))?.putLong("at", System.currentTimeMillis())?.apply()
                log("MovieBox: ${good.size} of ${HOSTS.size} addresses work" + (if (withLinks.isEmpty()) " for searching (none gave links to this plugin)" else "") + if (good.size >= 3) ", each plugin gets its own" else ", all plugins share ${good.first().host}")
                applyAll()
            } else log("MovieBox: no address answered, nothing changed")
            rs
        } finally { running = false }
    }

    private suspend fun one(src: MainAPI, h: String): R {
        val t0 = System.currentTimeMillis()
        val a = runCatching { src.javaClass.getDeclaredConstructor().apply { isAccessible = true }.newInstance() as MainAPI }.getOrElse { return R(h, 0, 0, 0, "can't make a copy") }
        a.mainUrl = "https://$h"
        return try {
            val l = withDeadline(9_000) { a.search("Inception", 1)?.items ?: a.search("Inception") } ?: return R(h, 0, 0, 0, "no answer in 9 s")
            val ms = System.currentTimeMillis() - t0
            val hit = l.firstOrNull { it.name.contains("inception", true) } ?: return R(h, ms, l.size, 0, "")
            val links = java.util.concurrent.atomic.AtomicInteger()
            runCatching {
                val p = withDeadline(10_000) { a.load(hit.url) }
                val d = (p as? MovieLoadResponse)?.dataUrl
                if (d != null) withDeadline(10_000) { a.loadLinks(d, false, {}, { links.incrementAndGet() }) }
            }
            R(h, ms, l.size, links.get(), "")
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (e: Throwable) { R(h, 0, 0, 0, e.javaClass.simpleName) }
    }
}
