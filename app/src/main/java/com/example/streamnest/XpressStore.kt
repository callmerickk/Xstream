package com.example.streamnest

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import java.io.File

@Serializable data class XpSeen(val item: XpItem, val pos: Long = 0, val dur: Long = 0, val at: Long = 0)

/** What one profile watched in Xpress (newest first, at most 200) and where it stopped. Kept on this phone only. */
class XpressStore(ctx: Context, profileId: String) {
    @Serializable private data class Data(val seen: List<XpSeen> = emptyList())
    private val file = File(File(ctx.filesDir, "xpress").apply { mkdirs() }, profileId.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".json")
    val seen = MutableStateFlow(runCatching { Api.json.decodeFromString(Data.serializer(), file.readText()).seen }.getOrDefault(emptyList()))

    fun seen(v: XpItem, pos: Long, dur: Long) {
        val list = (listOf(XpSeen(v, pos, dur, System.currentTimeMillis())) + seen.value.filter { it.item.id != v.id }).take(200)
        seen.value = list
        io.launch { synchronized(this@XpressStore) {
            runCatching { val t = File(file.path + ".tmp"); t.writeText(Api.json.encodeToString(Data.serializer(), Data(seen.value))); if (!t.renameTo(file)) { file.delete(); t.renameTo(file) } }
        } }
    }
    /** Where to continue: not for the first 10 s or the last part (95 %). */
    fun place(id: String): Long = seen.value.firstOrNull { it.item.id == id }?.let { if (it.pos < 10_000 || (it.dur > 0 && it.pos > it.dur * 0.95)) 0L else it.pos } ?: 0L
    fun clear() { seen.value = emptyList(); io.launch { synchronized(this@XpressStore) { file.delete() } } }

    /** How subtitles look: "size|yellow|box". */
    private val prefs = ctx.getSharedPreferences("xpress", Context.MODE_PRIVATE)
    internal fun subStyle(): SubStyle = runCatching { prefs.getString("subs", null)!!.split('|').let { SubStyle(it[0].toFloat(), it[1] == "1", it[2] == "1") } }.getOrDefault(SubStyle())
    internal fun subStyle(s: SubStyle) { prefs.edit().putString("subs", "${s.size}|${if (s.yellow) 1 else 0}|${if (s.box) 1 else 0}").apply() }

    /** The quality every video opens in: [XpressPlayer.MAX], [XpressPlayer.AUTO] or a size (720). */
    var quality: Int get() = prefs.getInt("quality", XpressPlayer.MAX); set(v) { prefs.edit().putInt("quality", v).apply() }

    /** Which marked parts are skipped by themselves (see [XpressSkips.Kinds]); empty = none. */
    var skips: Set<String> get() = prefs.getStringSet("skips", null)?.toSet() ?: XpressSkips.Start; set(v) { prefs.edit().putStringSet("skips", HashSet(v)).apply() }

    companion object {
        /** A profile's last watched videos, without opening its store (the profile page). */
        fun peek(ctx: Context, profileId: String): List<XpSeen> = runCatching { Api.json.decodeFromString(Data.serializer(), File(File(ctx.filesDir, "xpress"), profileId.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".json").readText()).seen }.getOrDefault(emptyList())
 private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO) }
}
