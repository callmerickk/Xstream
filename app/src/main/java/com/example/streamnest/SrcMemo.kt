package com.example.streamnest

import android.content.Context
import android.net.ConnectivityManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.ConcurrentHashMap

/** How one source did: [k] = "plugin|site inside it", nothing else that could say what was watched. */
@Serializable
data class SrcStat(
    val k: String, val n: Int = 0, val ok: Int = 0, /** average time to the first picture */ val ms: Int = 0,
    val hls: Boolean = false, val res: Int = 0, val lang: List<String> = emptyList(), /** day number of the last result */ val d: Int = 0,
)

/**
 * 0.9.83 (owner): which source works and which one doesn't, known to every account. Each phone counts its own results and
 * sends them as NAMES AND NUMBERS only: plugin, site inside it, played / failed, speed, playlist or file, highest quality,
 * languages. Never a link, an address, a title or a file name. The owner's phone adds all reports up once a day and
 * publishes the sum with the shared ranking, which every phone reads when it opens.
 */
object SrcMemo {
    private val mine = ConcurrentHashMap<String, SrcStat>()
    private val all = ConcurrentHashMap<String, SrcStat>()
    private val dirty: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private var ctx: Context? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = "application/json".toMediaType()
    private const val TAG = "mem|"
    private const val KEEP_DAYS = 21
    private fun prefs() = ctx?.getSharedPreferences("src_memo", Context.MODE_PRIVATE)
    private fun today() = (System.currentTimeMillis() / 86_400_000L).toInt()

    /** What the first test runs (1 Jan 2027) measured: a start until the phones' own results are in. played/tested, ms. */
    private val seed = listOf(
        Triple("Vidrock", 3 to 3, 400), Triple("Cyneva", 3 to 2, 620), Triple("Cno", 3 to 3, 760), Triple("MoverNerds", 2 to 2, 660), Triple("Play4u", 3 to 3, 1550),
        Triple("SweetFox", 2 to 2, 1630), Triple("FrameX", 3 to 3, 1700), Triple("XPass [VXR 1]", 3 to 3, 230), Triple("XPass [VIP 1]", 3 to 2, 1500), Triple("Vumeto", 3 to 3, 2980),
        Triple("VidNest", 3 to 0, 0), Triple("XPass [TIK 1]", 3 to 0, 0), Triple("XPass [FIL 1]", 3 to 0, 0), Triple("XPass [FIL 2]", 3 to 0, 0), Triple("XPass [FIL 3]", 3 to 0, 0),
        Triple("XPass [MOL 1]", 3 to 0, 0), Triple("XPass [LUL 1]", 3 to 0, 0), Triple("XPass [WIS 1]", 3 to 0, 0), Triple("XPass [VRK 1]", 3 to 0, 0),
    ).associate { (n, c, ms) -> "StreamPlay|$n".let { it to SrcStat(it, c.first, c.second, ms, hls = true) } }

    fun init(c: Context) {
        if (ctx != null || BuildConfig.IS_TV) return
        ctx = c.applicationContext
        runCatching { Api.json.decodeFromString<List<SrcStat>>(prefs()?.getString("mine", null) ?: "[]").filter { today() - it.d <= KEEP_DAYS }.forEach { mine[it.k] = it } }
        runCatching { take(Api.json.decodeFromString<List<SrcStat>>(prefs()?.getString("all", null) ?: "[]"), false) }
        scope.launch { delay(45_000); sumUp() }
    }

    private val hide = Regex("(?i)\\b((19|20)\\d{2}|s\\d{1,2}e\\d{1,3}|\\d{3,4}p|4k|hdr\\d*|hevc|x26[45]|web-?dl|webrip|bluray|mkv|mp4)\\b")
    /** "plugin|site". Only plugins with many sites inside have the second part; a name that looks like a file's is left out. */
    fun key(plugin: String, site: String?): String {
        val p = plugin.removePrefix("CloudStream · ").replace('|', ' ').trim().take(30)
        val s = site?.takeIf { MultiAsk.isMultiName(p) }?.replace('|', ' ')?.let { if (it.startsWith(MultiAsk.BINGE, true)) it.replace(Regex("(?i)\\b(\\d{3,4}p?|4k|auto|hls)\\b"), "") else it }?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
        return p + "|" + when { s.isEmpty() || s == p -> ""; s.length > 28 || hide.containsMatchIn(s) || s.count { it == '.' } > 1 -> "other"; else -> s }
    }
    private fun key(s: StreamItem) = key(s.addonName, s.stream.name?.substringBefore('\n'))

    private fun online(): Boolean = runCatching { (ctx?.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager)?.activeNetwork != null }.getOrDefault(true)

    /** One result. [ms] = time to the first picture, null = it didn't play. */
    fun note(k: String, ms: Long?, hls: Boolean, res: Int, langs: Collection<String>) {
        if (ctx == null || BuildConfig.IS_TV || (ms == null && !online())) return
        mine.compute(k) { _, o ->
            val x = (o ?: SrcStat(k)).let { if (it.n >= 40) it.copy(n = it.n / 2, ok = it.ok / 2) else it }   // old results weigh less and less
            val good = ms != null
            x.copy(n = x.n + 1, ok = x.ok + if (good) 1 else 0, ms = if (ms != null) ((x.ms.toLong() * x.ok + ms.coerceAtMost(60_000)) / (x.ok + 1)).toInt() else x.ms,
                hls = hls, res = maxOf(x.res, if (good) res else 0), lang = if (good) (x.lang + langs.filter { it.length in 2..14 }).distinct().take(12) else x.lang, d = today())
        }
        dirty += k
        save()
    }
    fun note(s: StreamItem?, ms: Long?) { val i = s ?: return; if (i.addonName.startsWith("CloudStream")) note(key(i), ms, i.isPlaylist(), i.effectiveRes(), if (ms == null) emptyList() else ManifestPeek.of(i.stream.url)?.langs.orEmpty()) }

    private var saving = false
    private fun save() {
        if (saving) return; saving = true
        scope.launch {
            delay(20_000); saving = false
            runCatching { prefs()?.edit()?.putString("mine", Api.json.encodeToString(mine.values.toList()))?.apply() }
            send()
        }
    }

    /** -200 never plays · 0 not known · up to about 75 quick and sure. */
    fun score(s: StreamItem): Double? = if (ctx == null || !s.addonName.startsWith("CloudStream")) null else score(key(s))
    fun score(k: String): Double? {
        val a = mine[k]; val b = all[k] ?: seed[k]
        // What this phone saw counts double: an address can be refused in one network and fine in another.
        val n = (a?.n ?: 0) * 2 + (b?.n ?: 0); if (n < 2) return null
        val ok = (a?.ok ?: 0) * 2 + (b?.ok ?: 0)
        if (ok == 0) return if (n >= 3) -200.0 else -20.0
        val ms = ((a?.ms ?: 0).toLong() * (a?.ok ?: 0) * 2 + (b?.ms ?: 0).toLong() * (b?.ok ?: 0)) / ok
        return 100.0 * ok / n - 25 - ms.coerceAtMost(5_000) / 100.0
    }

    fun take(l: List<SrcStat>, keep: Boolean = true) {
        if (l.isEmpty()) return
        all.clear(); l.forEach { all[it.k] = it }
        if (keep) runCatching { prefs()?.edit()?.putString("all", Api.json.encodeToString(l))?.apply() }
    }

    fun shared(): List<SrcStat> = all.values.toList()

    // ── Cloud: reports/<account>/<number> as before, one per source; the sum in sourceRanks/memo ──
    @Volatile private var refused = false
    private suspend fun send() {
        if (refused || dirty.isEmpty()) return
        val last = prefs()?.getLong("sent", 0) ?: 0
        if (System.currentTimeMillis() - last < 15 * 60_000L) return
        val uid = Cloud.user.value?.uid ?: return
        val t = Cloud.token() ?: return
        prefs()?.edit()?.putLong("sent", System.currentTimeMillis())?.apply()
        var n = 0
        for (k in dirty.toList().take(25)) {
            val s = mine[k] ?: continue
            val r = FailReport(TAG + k, k.replace('|', ' ').trim(), s.n, "ok=${s.ok};ms=${s.ms};hls=${if (s.hls) 1 else 0};res=${s.res};lang=${s.lang.joinToString(",")};d=${s.d}".take(160), System.currentTimeMillis(), "")
            val code = runCatching { Api.http.newCall(Request.Builder().url(XNs.url("reports/$uid/m${Integer.toHexString(k.hashCode())}", t))
                .put(Api.json.encodeToString(r).toRequestBody(json)).build()).execute().use { it.code } }.getOrNull() ?: break
            if (code == 401 || code == 403) { refused = true; ActLog.add("APP", "source memory: the cloud refused it ($code)"); return }
            if (code in 200..299) { dirty -= k; n++ }
        }
        if (n > 0) ActLog.add("APP", "source memory: $n result(s) shared (names and numbers only)")
    }

    private fun parse(r: FailReport): SrcStat? {
        if (!r.key.startsWith(TAG)) return null
        val m = r.reason.split(';').associate { it.substringBefore('=') to it.substringAfter('=', "") }
        return SrcStat(r.key.removePrefix(TAG), r.count, m["ok"]?.toIntOrNull() ?: 0, m["ms"]?.toIntOrNull() ?: 0, m["hls"] == "1", m["res"]?.toIntOrNull() ?: 0,
            m["lang"].orEmpty().split(',').filter { it.isNotBlank() }, m["d"]?.toIntOrNull() ?: 0)
    }
    fun isMemo(key: String) = key.startsWith(TAG)

    /** The owner's phone, once a day: every account's results added up and published for everyone. */
    private suspend fun sumUp() = withContext(Dispatchers.IO) {
        val c = ctx ?: return@withContext
        val uid = Cloud.user.value?.uid ?: return@withContext
        if (c.getSharedPreferences("access", Context.MODE_PRIVATE).getString("ownerUid", null) != uid) return@withContext
        if (System.currentTimeMillis() - (prefs()?.getLong("summed", 0) ?: 0) < 20 * 3_600_000L) return@withContext
        val t = Cloud.token() ?: return@withContext
        runCatching {
            val body = XNs.read("reports", t) ?: return@runCatching
            val rows = Api.json.decodeFromString<Map<String, Map<String, FailReport>>>(body).values.flatMap { it.values }.mapNotNull { parse(it) }.filter { today() - it.d <= KEEP_DAYS }
            if (rows.isEmpty()) return@runCatching
            val sum = rows.groupBy { it.k }.map { (k, l) ->
                val ok = l.sumOf { it.ok }
                SrcStat(k, l.sumOf { it.n }, ok, if (ok == 0) 0 else (l.sumOf { it.ms.toLong() * it.ok } / ok).toInt(), l.any { it.hls }, l.maxOf { it.res }, l.flatMap { it.lang }.distinct().take(12), l.maxOf { it.d })
            }.sortedByDescending { it.n }.take(400)
            val code = Api.http.newCall(Request.Builder().url(XNs.url("sourceRanks", t)).patch("{\"author\":\"\",\"memo\":${Api.json.encodeToString(sum)}}".toRequestBody(json)).build()).execute().use { it.code }
            if (code in 200..299) { prefs()?.edit()?.putLong("summed", System.currentTimeMillis())?.apply(); take(sum) }
            ActLog.add("APP", "source memory: ${sum.size} sources added up for everyone ($code)")
        }.onFailure { ActLog.add("APP", "source memory: adding up failed (${it.javaClass.simpleName})") }
    }
}
