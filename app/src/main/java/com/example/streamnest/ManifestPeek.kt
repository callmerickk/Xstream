package com.example.streamnest

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request

/**
 * 0.9.52 (phone): a streaming playlist says which languages it has and how long it is. Read before anything is opened: a
 * Tamil-only copy named "original + english", or a clip of a few seconds, used to be found out only after the player had
 * loaded it (3 s each, then the next one).
 */
object ManifestPeek {
    /** [langs]: two-letter codes of its sound tracks (empty = it doesn't say); [ms]: its length, 0 = not said. */
    class Info(val langs: Set<String>, val ms: Long, val at: Long = System.currentTimeMillis())
    private val known = java.util.concurrent.ConcurrentHashMap<String, Info>()
    private val good: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    /** Read, and really a playlist. */
    fun good(url: String) = url in good
    fun of(url: String?): Info? = url?.let { known[it] }
    fun asked(url: String?): Boolean = url == null || known.containsKey(url)

    /** Reads the playlists among [l] that weren't read yet, all at once, at most [waitMs]. */
    suspend fun ask(l: List<StreamItem>, waitMs: Long = 900) {
        if (BuildConfig.IS_TV) return
        val todo = l.filter { it.isPlaylist() && !asked(it.stream.url) }.mapNotNull { it.stream.url }.distinct().take(6)
        if (todo.isEmpty()) return
        if (known.size > 400) known.clear()
        withTimeoutOrNull(waitMs) { coroutineScope { todo.map { u -> async { read(u)?.let { known[u] = it; good += u } } }.forEach { it.await() } } }
        // One that didn't answer in time is judged by its name, as before.
        todo.forEach { known.putIfAbsent(it, Info(emptySet(), 0)) }
    }

    /** The same connections as everything else, but never longer than a second. */
    private val client by lazy { Api.http.newBuilder().callTimeout(1_000, java.util.concurrent.TimeUnit.MILLISECONDS).build() }
    private suspend fun read(url: String): Info? = withContext(Dispatchers.IO) {
        runCatching {
            val b = Request.Builder().url(url)
            val h = StreamHeaders.forUrl(url)
            h.forEach { (k, v) -> b.header(k, v) }
            if (h.keys.none { it.equals("User-Agent", true) }) b.header("User-Agent", PlayerUserAgent)
            client.newCall(b.build()).execute().use { r -> if (!r.isSuccessful) null else r.peekBody(400_000).string().let { t -> if ("#EXTM3U" in t || "<MPD" in t) parse(t) else null } }
        }.getOrNull()
    }

    private val adaptation = Regex("<AdaptationSet\\b[^>]*>.*?</AdaptationSet>", RegexOption.DOT_MATCHES_ALL)
    private val hlsAudio = Regex("#EXT-X-MEDIA:[^\\n]*TYPE=AUDIO[^\\n]*")
    fun parse(t: String): Info {
        val langs = HashSet<String>()
        var ms = 0L
        if ("<MPD" in t) {
            adaptation.findAll(t).forEach { m ->
                val head = m.value.substringBefore('>')
                if (!Regex("(contentType|mimeType)=\"audio").containsMatchIn(m.value)) return@forEach
                Regex("\\blang=\"([^\"]+)\"").find(head)?.groupValues?.get(1)?.let { code(it) }?.let { langs += it }
            }
            Regex("mediaPresentationDuration=\"PT(?:(\\d+)H)?(?:(\\d+)M)?(?:([\\d.]+)S)?\"").find(t)?.let { d ->
                val (hh, mm, ss) = d.destructured
                ms = ((hh.toLongOrNull() ?: 0) * 3600 + (mm.toLongOrNull() ?: 0) * 60) * 1000 + ((ss.toDoubleOrNull() ?: 0.0) * 1000).toLong()
            }
        } else hlsAudio.findAll(t).forEach { m -> Regex("LANGUAGE=\"([^\"]+)\"").find(m.value)?.groupValues?.get(1)?.let { code(it) }?.let { langs += it } }
        return Info(langs, ms)
    }
    private val three = mapOf("hin" to "hi", "eng" to "en", "tam" to "ta", "tel" to "te", "mal" to "ml", "kan" to "kn", "ben" to "bn", "mar" to "mr", "pan" to "pa",
        "jpn" to "ja", "kor" to "ko", "spa" to "es", "fre" to "fr", "fra" to "fr", "ger" to "de", "deu" to "de", "chi" to "zh", "zho" to "zh", "rus" to "ru",
        "ita" to "it", "por" to "pt", "ara" to "ar", "tur" to "tr", "urd" to "ur", "guj" to "gu")
    fun code(l: String): String? {
        val x = l.lowercase().substringBefore('-').substringBefore('_').trim()
        return when { x.isEmpty() || x == "und" || x == "mul" || x == "zxx" -> null; x.length == 2 -> x; else -> three[x] }
    }
}

/**
 * 0.9.52 (phone): plugins that send a clip of a few seconds (or a 1 MB file) in place of the title. Two titles in a row with
 * nothing better from it: the plugin is switched off, with a note; it can be switched on again in Settings.
 */
object ClipWatch {
    private val from = java.util.concurrent.ConcurrentHashMap<String, CsPluginEntry>()
    private val clips = java.util.concurrent.ConcurrentHashMap<String, MutableSet<String>>()
    private val good = java.util.concurrent.ConcurrentHashMap<String, MutableSet<String>>()
    fun note(e: CsPluginEntry, l: List<StreamItem>) { if (from.size > 3000) from.clear(); l.forEach { s -> s.stream.url?.let { from[it] = e } } }
    fun owner(url: String?): String? = url?.let { from[it] }?.let { label(it) }
    private fun label(e: CsPluginEntry) = "${e.name} v${e.version} (${e.repo.substringAfter(".com/").substringBefore('/')})"
    fun ok(url: String, title: String) { from[url]?.let { good.getOrPut(it.key) { java.util.concurrent.ConcurrentHashMap.newKeySet() } += title } }
    fun clip(url: String, title: String, why: String) {
        val e = from[url] ?: return
        val c = clips.getOrPut(e.key) { java.util.concurrent.ConcurrentHashMap.newKeySet() }
        if (!c.add(title)) return
        ActLog.add("PLUGIN", "source speed · ${label(e)} sent a clip, not the title ($why) · ${c.size} title(s) so far")
        if (c.size >= 2 && good[e.key].orEmpty().size < c.size) {
            CsPlugins.setEnabled(e.key, false)
            ActLog.add("PLUGIN", "plugins changed (keeps sending clips) · off: ${label(e)}")
            Snack.show("${label(e)} keeps sending 1 MB clips: switched off")
        }
    }
}

/**
 * 0.9.52 (phone): the title you're most likely to open next (the card at rest in front, the top search result, a poster you
 * hold) has its MovieBox link and languages looked up quietly: one title at a time, no video loaded, never while something plays.
 */
object LookAhead {
    @Volatile private var job: kotlinx.coroutines.Job? = null
    @Volatile private var last: String? = null
    private val done = java.util.concurrent.ConcurrentHashMap<String, Long>()
    fun peek(vm: AppViewModel, m: Meta, restMs: Long = 900) = peek(vm, listOf(m), restMs)
    /** Several, one after the other (the posters in view): a new call, or opening a title, replaces what is left. */
    fun peek(vm: AppViewModel, list: List<Meta>, restMs: Long = 900) {
        if (BuildConfig.IS_TV || PlayingSrc.open > 0 || !vm.pluginMode()) return
        val now = System.currentTimeMillis()
        val todo = list.filter { it.id.startsWith("tt") }.distinctBy { it.id }.map { m ->
            m to (if (m.type != "series") m.id else vm.progress.value.firstOrNull { it.key.startsWith(m.id + ":") }?.key ?: "${m.id}:1:1")
        }.filter { (_, id) -> now - (done[id] ?: 0L) > 20 * 60_000L }.take(8)
        if (todo.isEmpty()) return
        val key = todo.joinToString { it.second }
        if (last == key && job?.isActive == true) return
        job?.cancel(); last = key; only = null
        job = vm.viewModelScope.launch {
            kotlinx.coroutines.delay(restMs)
            AfterPlayer.settled()
            for ((m, id) in todo) {
                AppFront.await()
                if (PlayingSrc.open > 0 || only != null) return@launch
                nowId = id
                try { one(vm, m, id) } finally { nowId = null }
                kotlinx.coroutines.delay(300)
            }
        }
    }
    /** A title page opened: only its own look-up goes on. */
    fun opened(id: String) { only = id; if (nowId != id) { job?.cancel(); last = null } }
    @Volatile private var only: String? = null
    @Volatile private var nowId: String? = null

    private suspend fun one(vm: AppViewModel, m: Meta, id: String) {
        val t0 = System.currentTimeMillis()
        PluginSources.noteMeta(m)
        val l = withContext(Dispatchers.IO) {
            val lang = async { OrigLang.load(vm, id) }
            val r = withTimeoutOrNull(9_000) {
                var got: List<StreamItem> = emptyList()
                PluginSources.modeStreams(vm, m.type, id, setOf(MB_ANY), null).firstOrNull { (x, d) -> got = x; d || x.any { it.isPlaylist() } }
                got
            }.orEmpty()
            lang.await(); r
        }
        if (l.isNotEmpty()) ManifestPeek.ask(l)
        done[id] = System.currentTimeMillis()
        ActLog.add("TITLE", "looked ahead · ${m.name} · ${l.size} links in ${System.currentTimeMillis() - t0} ms")
    }
}
