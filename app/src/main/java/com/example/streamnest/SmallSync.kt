package com.example.streamnest

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/** A local copy of one place in the database, kept right by the stream's put / patch events. No Android in here (tested on its own). */
object DbTree {
    fun segs(path: String): List<String> = path.split("/").filter { it.isNotEmpty() }
    fun putAt(root: JsonElement, segs: List<String>, v: JsonElement): JsonElement {
        if (segs.isEmpty()) return v
        val o = ((root as? JsonObject) ?: JsonObject(emptyMap())).toMutableMap()
        val child = putAt(o[segs[0]] ?: JsonNull, segs.drop(1), v)
        if (child is JsonNull || (child is JsonObject && child.isEmpty())) o.remove(segs[0]) else o[segs[0]] = child
        return if (o.isEmpty()) JsonNull else JsonObject(o)
    }
    fun apply(tree: JsonElement, event: String, path: String, data: JsonElement): JsonElement =
        if (event == "patch" && data is JsonObject) data.entries.fold(tree) { acc, (k, v) -> putAt(acc, segs(path) + segs(k), v) }
        else putAt(tree, segs(path), data)
}

/**
 * Feature.smallSync: what the account's devices tell each other live, kept under users/<uid>/x (older versions ignore it):
 *   x/s/<field>          when a field last changed (a number). A device fetches only the fields that are newer than its own.
 *   x/pos/<profile>/<t>  your place in one title: a line of about 250 bytes, while you watch.
 *   x/live/<profile>     what plays right now.
 */
object SmallSync {
    /** "p/<pid>/prog" as one key. */
    fun stampKey(path: String) = path.replace('/', '|')
    fun pathOf(stamp: String) = stamp.replace('|', '/')

    private const val BAD = ".$#[]/~"
    /** A title's key as a database key (these may not hold . $ # [ ] /). */
    fun enc(key: String): String = buildString { key.forEach { if (it in BAD || it.code < 32 || it.code == 127) append('~').append("%04x".format(it.code)) else append(it) } }

    fun line(p: Progress, by: String): JsonObject = buildJsonObject {
        put("k", p.key); put("t", p.title); p.image?.let { put("i", it) }
        put("u", p.url); p.source?.let { put("s", it) }; p.addon?.let { put("a", it) }
        put("p", p.positionMs); put("d", p.durationMs); put("at", p.updated); put("by", by)
    }
    private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.num(k: String) = (this[k] as? JsonPrimitive)?.longOrNull
    fun by(e: JsonElement?): String? = (e as? JsonObject)?.str("by")
    /** null = not a whole line (then its sender sends it whole again within seconds). */
    fun parse(e: JsonElement?): Progress? {
        val o = e as? JsonObject ?: return null
        val at = o.num("at") ?: return null
        return Progress(o.str("k") ?: return null, o.str("t") ?: return null, o.str("i"), o.str("u").orEmpty(), emptyList(), o.num("p") ?: return null, o.num("d") ?: 0L, at,
            source = o.str("s"), addon = o.str("a"))
    }

    private fun base(k: String) = k.substringBefore(":")
    private fun series(k: String) = k.contains(":")
    /** This device's own subtitles / link stay when the other side didn't send any. */
    private fun keepLocal(new: Progress, old: Progress?): Progress = if (old == null) new else new.copy(
        url = new.url.ifBlank { old.url }, image = new.image ?: old.image,
        subs = if (new.subs.isEmpty() && (new.url.isBlank() || new.url == old.url)) old.subs else new.subs,
        source = new.source ?: old.source.takeIf { new.url.isBlank() || new.url == old.url }, addon = new.addon ?: old.addon.takeIf { new.url.isBlank() || new.url == old.url })

    /** Continue watching with [line] in it: one entry per series (the newest episode). The same list when nothing changes. */
    fun into(list: List<Progress>, line: Progress): List<Progress> {
        val same = list.filter { it.key == line.key || (series(line.key) && series(it.key) && base(it.key) == base(line.key)) }
        if (same.any { it.updated >= line.updated }) return list
        return listOf(keepLocal(line, same.firstOrNull { it.key == line.key })) + list.filter { it !in same }
    }
    fun into(eps: Map<String, Progress>, line: Progress): Map<String, Progress> {
        if (!series(line.key)) return eps
        val old = eps[line.key]
        if (old != null && old.updated >= line.updated) return eps
        return eps + (line.key to keepLocal(line, old))
    }

    /** A whole list from the cloud replaces this device's, except for the links / subtitles only this device has. */
    fun replace(remote: List<Progress>, local: List<Progress>): List<Progress> { val m = local.associateBy { it.key }; return remote.map { keepLocal(it, m[it.key]) } }
    fun replace(remote: Map<String, Progress>, local: Map<String, Progress>): Map<String, Progress> = remote.mapValues { (k, v) -> keepLocal(v, local[k]) }

    /** Both sides changed while apart: every title keeps its newest place. */
    fun merge(a: List<Progress>, b: List<Progress>): List<Progress> = b.fold(a) { acc, p -> into(acc, p) }.sortedByDescending { it.updated }
    fun merge(a: Map<String, Progress>, b: Map<String, Progress>): Map<String, Progress> = b.values.fold(a) { acc, p -> into(acc, p) }

    /** What goes to the cloud as a whole: no subtitle lists (looked up again when you play), links of old episodes left out. */
    fun slim(list: List<Progress>): List<Progress> = list.map { if (it.subs.isEmpty()) it else it.copy(subs = emptyList()) }
    fun slim(eps: Map<String, Progress>): Map<String, Progress> {
        val keep = eps.values.sortedByDescending { it.updated }.take(20).map { it.key }.toSet()
        return eps.mapValues { (k, v) -> v.copy(subs = emptyList(), url = if (k in keep) v.url else "") }
    }
}
