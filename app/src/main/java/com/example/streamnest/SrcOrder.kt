package com.example.streamnest

import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * 0.9.48 (phone, owner's rule of 28 Dec 2026): a title's original language. An English title starts in
 * English; every other title in Hindi, else (Indian) its original, (foreign) English.
 */
object OrigLang {
    /** The title on screen (IMDb id); set together with LangPick.current. */
    @Volatile var title: String? = null
    private val of = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val asked = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val indian = setOf("hi", "ta", "te", "ml", "kn", "bn", "mr", "pa", "gu", "or", "as", "ur", "bh", "sa")
    private var prefs: android.content.SharedPreferences? = null
    fun learn(id: String, code: String?) {
        val t = id.substringBefore(':'); val c = code?.takeIf { it.length == 2 }?.let { if (it == "cn") "zh" else it } ?: return
        if (of.put(t, c) != c) prefs?.edit()?.putString(t, c)?.apply()
    }
    fun open(id: String) { title = id.substringBefore(':') }
    fun openTitle(): String? = title
    /** "en", "hi", "ko"… of the title on screen; null = not known (yet). */
    fun code(): String? = title?.let { of[it] }
    fun name(): String? = code()?.let { c -> QsLanguages.keys.firstOrNull { langCodeOf(it) == c } ?: langName(c) }

    suspend fun load(vm: AppViewModel, id: String, waitMs: Long = 2_500) {
        val t = id.substringBefore(':')
        if (prefs == null) prefs = vm.appContext.getSharedPreferences("orig_lang", android.content.Context.MODE_PRIVATE)
        if (!t.startsWith("tt") || of.containsKey(t)) return
        prefs?.getString(t, null)?.let { of[t] = it; return }
        val now = System.currentTimeMillis()
        if (now - (asked[t] ?: 0L) < 60_000) return
        val key = vm.tmdbKey().ifEmpty { return }
        withTimeoutOrNull(waitMs) {
            runCatching {
                val f = Api.json.parseToJsonElement(Api.get("https://api.themoviedb.org/3/find/$t?api_key=$key&external_source=imdb_id")) as JsonObject
                val o = listOf("movie_results", "tv_results").firstNotNullOfOrNull { k -> (f[k] as? JsonArray)?.firstOrNull() as? JsonObject }
                asked[t] = now
                o?.get("original_language")?.jsonPrimitive?.contentOrNull.let { learn(t, it) }
            }
        }
    }

    /** The languages a play starts in, best first; [others] (your own order) follow. */
    fun order(others: List<String>): List<String> {
        val c = code(); val n = name()
        val first = when {
            c == null || n == null -> listOf("original", "english")
            c == "en" -> listOf("english", "original")
            // 28 Dec 2026, owner: anything that isn't English starts in Hindi.
            c in indian -> listOf("hindi", n, "original", "english")
            else -> listOf("hindi", "english", n, "original")
        }
        return (first + others).distinct()
    }
    /** "original" and the original language's own name are the same thing. */
    fun same(langs: List<String>): List<String> {
        val n = name() ?: return langs
        return when { "original" in langs && n !in langs -> langs + n; n in langs && "original" !in langs -> langs + "original"; else -> langs }
    }
}

/**
 * 0.9.48 (phone): the one order every play follows. MovieBox (every plugin and addon that has it) → VegaMovies / RogMovies →
 * 4KHDHub → Netflix-type → HDHub4U → the rest → Nuvio (Purstream) last.
 */
object SrcOrder {
    /** How long the top three have before a backup may turn the light green. */
    const val BACKUP_MS = 4_000L
    /** …and a copy that doesn't say its quality, or below 720p. */
    const val WEAK_MS = 9_000L
    private const val HD_ALONE_MS = 6_000L

    fun is4kHub(n: String) = n.lowercase().replace(" ", "").contains("4khdhub")
    fun isTop(name: String) = name.contains("moviebox", true) || isVegaName(name) || is4kHub(name) || MultiAsk.isMultiName(name)   // 0.9.83

    fun fastHls(s: StreamItem) = !BuildConfig.IS_TV && MultiAsk.isMultiName(s.addonName) && s.isPlaylist()

    fun tier(s: StreamItem): Int = when {
        s.addonName.startsWith("Nuvio · ") || s.addonName.contains("purstream", true) -> 7
        s.isMovieBox() -> 0
        // 0.9.83: a streaming playlist from StreamPlay / CineStream shows its picture in about half a second.
        fastHls(s) -> if (Ranker.score(s) < 0) 5 else if (MultiAsk.isFav(s)) 0 else 1
        s.isVega() || AddonFirst.isCnc(s) && AddonFirst.isRocky(s) -> 1
        is4kHub(s.addonName) -> 2
        s.isOtt() -> 3
        s.addonName.contains("hdhub", true) -> 4
        else -> 5
    }
    /** Watch next is looked up early: the HD files first, MovieBox as their backup. */
    fun tier(s: StreamItem, hd: Boolean): Int = tier(s).let { if (!hd) it else when (it) { 0 -> 2; 1 -> 0; 2 -> 1; else -> it } }

    /** 0 = a language this play should start in (or several), 1 = the name doesn't say, 2 = one of your others, 3 = another. */
    fun lang(vm: AppViewModel, s: StreamItem): Int {
        // What the playlist itself says beats the copy's name.
        val real = ManifestPeek.of(s.stream.url)?.langs?.takeIf { it.isNotEmpty() }?.map { c -> QsLanguages.keys.firstOrNull { langCodeOf(it) == c } ?: langName(c) ?: c }
        val l = OrigLang.same(real ?: s.languages())
        val want = LangPick.current?.let { listOf(it) } ?: OrigLang.order(emptyList())
        return when {
            want.first() in l || "multi" in l || (want.first() == "original" || want.first() == "english") && l.any { it in want } -> 0
            l.any { it in want } -> 2   // e.g. Telugu when Hindi is wanted: after the wait, or when nothing else is there
            l.isEmpty() -> if (tier(s) == 7) 3 else 1
            l.any { it in vm.userLangs() } -> 2
            else -> 3
        }
    }
    /** No quality named (or below 720p): never the first choice. Playlists of MovieBox / Netflix-type sources adapt. */
    fun weak(s: StreamItem): Boolean = s.effectiveRes() < 720 && !((s.isMovieBox() || s.isOtt() || fastHls(s)) && s.effectiveRes() == 0)

    /** The links that may start [waited] ms after the title was asked: only those of the best source there. */
    fun now(vm: AppViewModel, list: List<StreamItem>, waited: Long, done: Boolean, hd: Boolean = false): List<StreamItem> {
        // 0.9.84: Play4u and Vidly get up to 2.6 s before any other source than MovieBox starts.
        // 0.9.85 (owner): no more waiting for them. The first playlist starts; Play4u fades in when it is there.
        val hold = false
        val ok = list.filter { s ->
            val t = tier(s, hd); val l = lang(vm, s)
            when {
                done -> true
                weak(s) || l == 3 -> waited >= WEAK_MS
                l == 2 && t == 0 && l == 2 && (ManifestPeek.of(s.stream.url)?.langs?.contains(OrigLang.code()) ?: (OrigLang.name() in s.languages())) -> waited >= 2_200   // no Hindi so far: the original
                t > 2 || l == 2 -> waited >= BACKUP_MS
                hd && t == 2 -> waited >= HD_ALONE_MS
                s.effectiveRes() > 1200 -> waited >= BACKUP_MS   // a 2160p file needs 5 s to get ready
                // The MovieBox plugin before the CNCVerse add-on's copy of it, unless that one is sure to be right already.
                t == 0 && AddonFirst.isCnc(s) -> waited >= 2_500 || !ManifestPeek.of(s.stream.url)?.langs.isNullOrEmpty()
                t == 0 -> true
                hold -> false
                else -> waited >= 1_200 || fastHls(s)
            }
        }
        fun cost(s: StreamItem) = listOf(lang(vm, s) / 2, if (weak(s)) 1 else 0, tier(s, hd))
        val best = ok.map { cost(it) }.minWithOrNull(compareBy<List<Int>>({ it[0] }, { it[1] }, { it[2] })) ?: return emptyList()
        return ok.filter { cost(it) == best }.sortedWith(compareBy({ lang(vm, it) }, { MultiAsk.favRank(it) }, { -Ranker.score(it) }))   // 0.9.83: then the one measured fastest
    }
    /** [c] is worth replacing [cur] on the title page (before Play): a better source, in a language as good. */
    fun better(vm: AppViewModel, c: StreamItem, cur: StreamItem, hd: Boolean): Boolean =
        !hd && MultiAsk.isFav(c) && !MultiAsk.isFav(cur) && !cur.isMovieBox() && !weak(c) && Ranker.score(c) >= 0 && lang(vm, c) <= lang(vm, cur) ||
        !weak(c) && tier(c, hd) <= 2 && (tier(c, hd) < tier(cur, hd) || weak(cur) || lang(vm, c) < lang(vm, cur)) && lang(vm, c) <= lang(vm, cur) &&
            !(!hd && tier(cur) <= 2 && !weak(cur) && lang(vm, cur) <= 1)
}
