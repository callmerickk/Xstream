package com.example.streamnest

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.security.MessageDigest

/**
 * 0.9.84 (B6, hub H3): Music without Google ("guest") still knows you after Xstream is installed again on the same phone.
 * The hub keeps a small list of song ids (how often each was played, liked or not) and artist ids, under an id made on
 * this phone: Android's own random number for this app on this phone, hashed (it stays the same after a reinstall, says
 * nothing about the person and differs in every other app). No name, no phone number, no account. On by default;
 * Music settings › "Remember my taste on this phone" turns it off and deletes the list on the hub at once.
 * Signed in with Google, YouTube Music keeps the taste itself and nothing is sent.
 */
object GuestTaste {
    private const val PATH = "/api/xconnect/taste/"
    private val JSONT = "application/json; charset=utf-8".toMediaType()
    private val http by lazy { Api.http.newBuilder().connectTimeout(7, java.util.concurrent.TimeUnit.SECONDS).callTimeout(15, java.util.concurrent.TimeUnit.SECONDS).build() }
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("guest-taste", 0)

    fun on(ctx: Context) = prefs(ctx).getBoolean("on", true)
    private fun guest() = YtmAuth.cacheScope() == "anon"

    private fun id(ctx: Context): String {
        val a = runCatching { android.provider.Settings.Secure.getString(ctx.contentResolver, android.provider.Settings.Secure.ANDROID_ID) }.getOrNull().orEmpty()
        val seed = a.ifBlank { prefs(ctx).getString("seed", null) ?: java.util.UUID.randomUUID().toString().also { prefs(ctx).edit().putString("seed", it).apply() } }
        return MessageDigest.getInstance("SHA-256").digest("xs-taste:$seed".toByteArray()).joinToString("") { "%02x".format(it) }.take(32)
    }

    private suspend fun ask(method: String, ctx: Context, body: String? = null): Pair<Int, String?> = withContext(Dispatchers.IO) {
        val t = Cloud.token()
        for (u in XcHub.roads(PATH + id(ctx))) {
            val r = runCatching {
                http.newCall(Request.Builder().url(u).apply { if (t != null) header("Authorization", "Bearer $t") }
                    .method(method, body?.toRequestBody(JSONT)).build()).execute()
            }.getOrNull() ?: continue
            if (r.code in 502..530) { r.close(); continue }
            return@withContext r.use { it.code to it.body?.string() }
        }
        0 to null
    }

    /** Sends the list when it changed (at most every 10 minutes), when Music goes to the background. */
    suspend fun save(ctx: Context) {
        if (!on(ctx) || !guest()) return
        val lib = MusicLibraryStore.active()
        val liked = lib.liked.filter { it.kind == YtmKind.SONG || it.kind == YtmKind.VIDEO }.map { it.id.removePrefix("yt:") }.toSet()
        val counts = lib.playCounts.mapKeys { it.key.removePrefix("yt:") }
        val songs = (counts.entries.sortedByDescending { it.value }.map { it.key } + liked + lib.history.map { it.item.id.removePrefix("yt:") })
            .distinct().filter { SONG.matches(it) }.take(100)
        if (songs.isEmpty()) return
        val artists = lib.subscriptions.filter { it.kind == YtmKind.ARTIST }.map { it.id }.filter { ARTIST.matches(it) }.distinct().take(40)
        val body = buildJsonObject {
            put("s", buildJsonArray { songs.forEach { s -> add(buildJsonArray { add(JsonPrimitive(s)); add(JsonPrimitive((counts[s] ?: 1).coerceIn(1, 999))); add(JsonPrimitive(if (s in liked) 1 else 0)) }) } })
            put("a", buildJsonArray { artists.forEach { add(JsonPrimitive(it)) } })
        }.toString()
        val p = prefs(ctx); val h = body.hashCode()
        if (p.getInt("sent", 0) == h || System.currentTimeMillis() - p.getLong("at", 0) < 10 * 60_000L) return
        val (code, _) = ask("PUT", ctx, body)
        if (code == 200) p.edit().putInt("sent", h).putLong("at", System.currentTimeMillis()).apply()
        MusicLog.add("Guest taste: ${if (code == 200) "kept on the hub (${songs.size} songs, ${artists.size} artists)" else "not sent ($code)"}")
    }

    /**
     * After a new install: a guest whose Music is still empty gets the list back, once. Only the ids come back; the songs'
     * names and covers are looked up again (a few at a time). True when something was restored.
     */
    suspend fun restore(ctx: Context): Boolean {
        val p = prefs(ctx)
        if (!on(ctx) || !guest() || p.getBoolean("asked", false)) return false
        val lib = MusicLibraryStore.active()
        if (lib.history.isNotEmpty() || lib.liked.isNotEmpty()) { p.edit().putBoolean("asked", true).apply(); return false }
        val (code, text) = ask("GET", ctx)
        if (code == 404 || code == 200) p.edit().putBoolean("asked", true).apply()
        if (code != 200 || text == null) return false
        val o = runCatching { Api.json.parseToJsonElement(text) as kotlinx.serialization.json.JsonObject }.getOrNull() ?: return false
        val s = (o["s"] as? JsonArray).orEmpty().mapNotNull { e -> runCatching { val a = e.jsonArray; Triple(a[0].jsonPrimitive.content, a[1].jsonPrimitive.intOrNull ?: 1, a[2].jsonPrimitive.intOrNull == 1) }.getOrNull() }
            .filter { SONG.matches(it.first) }.take(60)
        val a = (o["a"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.filter { ARTIST.matches(it) }.take(20)
        val gate = Semaphore(4)
        val songs = coroutineScope { s.map { (vid, n, l) -> async { gate.withPermit { runCatching { YtMusic.next(vid).queue.firstOrNull { it.id.removePrefix("yt:") == vid } }.getOrNull()?.let { Triple(it, n, l) } } } }.awaitAll().filterNotNull() }
        val artists = coroutineScope { a.map { id -> async { gate.withPermit { runCatching { YtMusic.browse(id).header }.getOrNull()?.takeIf { it.title.isNotBlank() }?.copy(kind = YtmKind.ARTIST, id = id) } } }.awaitAll().filterNotNull() }
        if (songs.isEmpty() && artists.isEmpty()) return false
        val ok = MusicLibraryStore.restoreTaste(ctx, songs, artists)
        MusicLog.add("Guest taste: ${if (ok) "back after a new install (${songs.size} songs, ${artists.size} artists)" else "not used: Music already has songs"}")
        return ok
    }

    /** The switch: off deletes the list on the hub at once. */
    suspend fun set(ctx: Context, v: Boolean) {
        prefs(ctx).edit().putBoolean("on", v).remove("sent").remove("at").apply()
        if (!v) { val (code, _) = ask("DELETE", ctx); MusicLog.add("Guest taste: ${if (code == 204 || code == 404) "deleted on the hub" else "delete not reached ($code), tried again next time"}"); if (code != 204 && code != 404) prefs(ctx).edit().putBoolean("del", true).apply() else prefs(ctx).edit().remove("del").apply() }
    }

    /** A delete that didn't get through is tried again when Music opens. */
    suspend fun retry(ctx: Context) { if (!on(ctx) && prefs(ctx).getBoolean("del", false)) set(ctx, false) }

    private val SONG = Regex("^[A-Za-z0-9_-]{11}$")
    private val ARTIST = Regex("^UC[A-Za-z0-9_-]{22}$")
}
