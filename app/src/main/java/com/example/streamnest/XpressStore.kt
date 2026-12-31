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
    @Serializable private data class Data(val seen: List<XpSeen> = emptyList(),
        /** Searches made here, newest first. */
        val asked: List<String> = emptyList(),
        /** Shorts already shown: they never come again. */
        val shorts: List<String> = emptyList(),
        /** "Not interested": ids of videos and channels. */
        val hidden: List<String> = emptyList())
    private val file = File(File(ctx.filesDir, "xpress").apply { mkdirs() }, profileId.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".json")
    /** 0.9.82: the last Home page, shown at once the next time (on weak internet it was big grey boxes for long). */
    private val homeFile = File(File(ctx.filesDir, "xpress"), profileId.replace(Regex("[^A-Za-z0-9_-]"), "_") + "-home.json")
    fun savedHome(): List<XpItem> = runCatching { Api.json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(XpItem.serializer()), homeFile.readText()) }.getOrDefault(emptyList())
    fun saveHome(l: List<XpItem>) { runCatching { val t = File(homeFile.path + ".tmp"); t.writeText(Api.json.encodeToString(kotlinx.serialization.builtins.ListSerializer(XpItem.serializer()), l.take(40))); if (!t.renameTo(homeFile)) { homeFile.delete(); t.renameTo(homeFile) } } }
    private val start = runCatching { Api.json.decodeFromString(Data.serializer(), file.readText()) }.getOrDefault(Data())
    val seen = MutableStateFlow(start.seen)
    val asked = MutableStateFlow(start.asked)
    val hidden = MutableStateFlow(start.hidden.toSet())
    private val shorts = LinkedHashSet(start.shorts)

    fun seen(v: XpItem, pos: Long, dur: Long) {
        seen.value = (listOf(XpSeen(v, pos, dur, System.currentTimeMillis())) + seen.value.filter { it.item.id != v.id }).take(200)
        save()
    }
    private fun save() {
        val d = Data(seen.value, asked.value, synchronized(shorts) { shorts.toList().takeLast(3_000) }, hidden.value.toList().takeLast(500))
        io.launch { synchronized(this@XpressStore) {
            runCatching { val t = File(file.path + ".tmp"); t.writeText(Api.json.encodeToString(Data.serializer(), d)); if (!t.renameTo(file)) { file.delete(); t.renameTo(file) } }
        } }
    }
    /** Started and not finished, newest first: "Pick where you left off". */
    fun going(l: List<XpSeen> = seen.value) = l.filter { it.item.kind == XpKind.VIDEO && it.dur > 0 && it.pos > 10_000 && it.pos < it.dur * 0.95 }
    /** Taken out of "Pick where you left off"; they stay in "Watched in Xpress" and start from the beginning again. */
    fun forgetPlace(ids: Set<String>) { seen.value = seen.value.map { if (it.item.id in ids) it.copy(pos = 0) else it }; save() }
    fun drop(id: String) { seen.value = seen.value.filter { it.item.id != id }; save() }

    fun ask(q: String) { val t = q.trim(); if (t.isEmpty()) return; asked.value = (listOf(t) + asked.value.filter { !it.equals(t, true) }).take(60); save() }
    fun unask(q: String) { asked.value = asked.value - q; save() }
    fun clearAsked() { asked.value = emptyList(); save() }

    fun shortNew(id: String) = synchronized(shorts) { id !in shorts }
    fun shortShown(id: String) { if (synchronized(shorts) { shorts.add(id) }) save() }
    fun hide(id: String) { if (id.isNotEmpty()) { hidden.value = hidden.value + id; save() } }

    /** Where to continue: not for the first 10 s or the last part (95 %). */
    fun place(id: String): Long = seen.value.firstOrNull { it.item.id == id }?.let { if (it.pos < 10_000 || (it.dur > 0 && it.pos > it.dur * 0.95)) 0L else it.pos } ?: 0L
    fun clear() { seen.value = emptyList(); save() }

    /** How subtitles look: "size|yellow|box". */
    private val prefs = ctx.getSharedPreferences("xpress", Context.MODE_PRIVATE)
    internal fun subStyle(): SubStyle = runCatching { prefs.getString("subs", null)!!.split('|').let { SubStyle(it[0].toFloat(), it[1] == "1", it[2] == "1") } }.getOrDefault(SubStyle())
    internal fun subStyle(s: SubStyle) { prefs.edit().putString("subs", "${s.size}|${if (s.yellow) 1 else 0}|${if (s.box) 1 else 0}").apply() }

    /** The quality every video opens in: [XpressPlayer.MAX], [XpressPlayer.AUTO] or a size (720). */
    var quality: Int get() = prefs.getInt("quality", XpressPlayer.MAX); set(v) { prefs.edit().putInt("quality", v).apply() }

    /** What's up next starts by itself. */
    var autoplay: Boolean get() = prefs.getBoolean("autoplay", true); set(v) { prefs.edit().putBoolean("autoplay", v).apply() }
    /** Leaving with a video playing opens the phone's small window. */
    var smallWindow: Boolean get() = prefs.getBoolean("window", true); set(v) { prefs.edit().putBoolean("window", v).apply() }
    /** The sound goes on when Xpress is minimised. */
    var background: Boolean get() = prefs.getBoolean("background", true); set(v) { prefs.edit().putBoolean("background", v).apply() }

    /** Which marked parts are skipped by themselves (see [XpressSkips.Kinds]); empty = none. */
    var skips: Set<String> get() = prefs.getStringSet("skips", null)?.toSet() ?: XpressSkips.Start; set(v) { prefs.edit().putStringSet("skips", HashSet(v)).apply() }

    companion object {
        /** A profile's last watched videos, without opening its store (the profile page). */
        fun peek(ctx: Context, profileId: String): List<XpSeen> = runCatching { Api.json.decodeFromString(Data.serializer(), File(File(ctx.filesDir, "xpress"), profileId.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".json").readText()).seen }.getOrDefault(emptyList())
 private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO) }
}
