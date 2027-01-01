package com.example.streamnest

import android.content.Context

/**
 * 0.9.49 (phone): which MovieBox source answers first on THIS phone. The fastest (timed to its first
 * link, last 8 titles) is asked first, the others 0.7 s apart while it has nothing. Every 15th title all are asked together,
 * so a source that got slow loses its place. MovieBoxIN leads until there are measurements.
 */
object MbSpeed {
    private const val MISS = 9_000L
    private var prefs: android.content.SharedPreferences? = null
    private val last = java.util.concurrent.ConcurrentHashMap<String, List<Long>>()
    private val counted = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    @Volatile private var titles = 0

    fun init(ctx: Context) {
        if (prefs != null) return
        val p = ctx.applicationContext.getSharedPreferences("mb_speed2", Context.MODE_PRIVATE); prefs = p
        titles = p.getInt("titles", 0)
        p.all.forEach { (k, v) -> if (k.startsWith("e_") && v is Int) empty[k.drop(2)] = v; if (k.startsWith("s_") && v is String) last[k.drop(2)] = v.split(',').mapNotNull { it.toLongOrNull() } }
    }
    fun isMb(e: CsPluginEntry) = e.internalName.contains("moviebox", true) || e.name.contains("moviebox", true)
    private fun avg(k: String): Long? = last[k]?.takeIf { it.isNotEmpty() }?.average()?.toLong()
    /** The place of each MovieBox plugin (0 = asked first); null while testing: all at once. */
    fun places(l: List<CsPluginEntry>, id: String): Map<String, Int>? {
        if (counted.add(id)) { titles++; prefs?.edit()?.putInt("titles", titles)?.apply() }
        if (l.isEmpty()) return null   // 0.9.56: never all at once any more
        return l.sortedWith(compareBy({ if ((empty[it.key] ?: 0) >= 3) 1 else 0 }, { if (it.repo.contains("phisher98")) 0 else 1 }, { avg(it.key) ?: if (it.internalName.endsWith("IN")) 2_500L else if (it.repo.contains("phisher98")) 3_000L else 3_500L }, { if (it.internalName.endsWith("IN")) 0 else 1 })).mapIndexed { i, e -> e.key to i }.toMap()
    }
    /** 0.9.84: answers in a row without a link (1 Jan: two of the three found every title and had no link for any). */
    private val empty = java.util.concurrent.ConcurrentHashMap<String, Int>()
    fun answered(e: CsPluginEntry, links: Int) {
        val n = if (links > 0) 0 else (empty[e.key] ?: 0) + 1
        empty[e.key] = n; prefs?.edit()?.putInt("e_" + e.key, n)?.apply()
        if (n == 3) ActLog.add("PLUGIN", "${e.name} (${e.repo.substringAfter(".com/").substringBefore('/')}): no link for 3 titles, asked last now")
    }
    /** [ms] to the first link; null = it had none. */
    fun note(e: CsPluginEntry, ms: Long?, id: String) {
        // A title none of them has says nothing about speed: a miss only counts when another one had it.
        val v = ms ?: run { if (hits[id].isNullOrEmpty()) return; MISS }
        if (ms != null) hits.getOrPut(id) { java.util.concurrent.ConcurrentHashMap.newKeySet() }.add(e.key)
        if (hits.size > 100) hits.clear()
        val n = (last[e.key].orEmpty() + v).takeLast(8); last[e.key] = n
        prefs?.edit()?.putString("s_" + e.key, n.joinToString(","))?.apply()
        ActLog.add("PLUGIN", "source speed · ${e.name} v${e.version} (${e.repo.substringAfter(".com/").substringBefore('/')}): ${ms?.let { "first link in $it ms" } ?: "nothing"} · average ${avg(e.key)} ms")
    }
    private val hits = java.util.concurrent.ConcurrentHashMap<String, MutableSet<String>>()
}
