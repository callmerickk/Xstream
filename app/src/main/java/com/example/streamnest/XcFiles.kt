package com.example.streamnest

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import com.example.streamnest.xconnect.XcRich
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.InputStream
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/*
 * 0.9.83 (C2): any file in a chat, for 24 hours, on both sides. It is locked on this phone before it leaves (AES-GCM, a new
 * key for every file, in pieces of 1 MB so a 500 MB file never sits in memory), sent to the hub in pieces that go on where
 * they stopped after a cut, and the key goes only inside the chat's own message. The hub (H1) holds pieces it can't read and
 * deletes them after 24 hours. Opening a file gets it again (also from where it stopped), unlocks it and hands it to an app.
 *   locked file = 8 bytes (random, the start of every piece's nonce) + for each piece i: GCM(key, start + i, aad = i)
 */
object XcFiles {
    const val KEEP_MS = 24 * 3_600_000L
    const val MAX = 500L * 1024 * 1024
    private const val PLAIN = 1 shl 20
    private const val TAG = 16
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val rnd = SecureRandom()
    private val http by lazy { Api.http.newBuilder().connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS).readTimeout(60, java.util.concurrent.TimeUnit.SECONDS).writeTimeout(60, java.util.concurrent.TimeUnit.SECONDS).callTimeout(0, java.util.concurrent.TimeUnit.SECONDS).build() }
    private val RAW = "application/octet-stream".toMediaType()

    /** A file on its way out, shown at the end of the chat until its message is there. */
    data class Out(val key: Long, val chat: String, val name: String, val size: Long, val done: Float, val why: String? = null)
    val out = MutableStateFlow<List<Out>>(emptyList())
    /** Files being fetched: id -> 0..1. */
    val getting = MutableStateFlow<Map<String, Float>>(emptyMap())

    private fun toast(t: String) { android.os.Handler(android.os.Looper.getMainLooper()).post { XcToast.show(t) } }
    fun lockedSize(size: Long) = 8 + size + TAG * ((size + PLAIN - 1) / PLAIN).coerceAtLeast(1)
    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    private fun unb64(s: String) = Base64.decode(s, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    private fun nonce(start: ByteArray, i: Long) = ByteArray(12).also { start.copyInto(it, 0, 0, 8); for (k in 0 until 4) it[8 + k] = (i shr (24 - 8 * k)).toByte() }
    private fun aad(i: Long) = ByteArray(4) { k -> (i shr (24 - 8 * k)).toByte() }
    private fun cipher(mode: Int, key: ByteArray, start: ByteArray, i: Long) = Cipher.getInstance("AES/GCM/NoPadding").apply { init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce(start, i))); updateAAD(aad(i)) }

    /** The locked bytes from [from] on, in the order they go out (the same every time for the same key and start). */
    private fun locked(src: () -> InputStream, size: Long, key: ByteArray, start: ByteArray, from: Long, counted: (Long) -> Unit = {}, take: (ByteArray, Int) -> Boolean) {
        var at = from
        if (at < 8) { if (!take(start.copyOfRange(at.toInt(), 8), 8 - at.toInt())) return; at = 8 }
        val pieces = ((size + PLAIN - 1) / PLAIN).coerceAtLeast(1)
        var i = (at - 8) / (PLAIN + TAG)
        src().use { input ->
            var skip = i * PLAIN; while (skip > 0) { val n = input.skip(skip); if (n <= 0) { if (input.read() < 0) throw Shorter(); skip -= 1 } else skip -= n }
            val buf = ByteArray(PLAIN)
            while (i < pieces) {
                var got = 0; while (got < PLAIN) { val n = input.read(buf, got, PLAIN - got); if (n < 0) break; got += n }
                val want = if (i == pieces - 1) (size - i * PLAIN).toInt() else PLAIN
                if (got < want) throw Shorter()
                counted(got.toLong())
                val sealed = cipher(Cipher.ENCRYPT_MODE, key, start, i).doFinal(buf, 0, got)
                val pieceStart = 8 + i * (PLAIN + TAG); val drop = (at - pieceStart).toInt().coerceAtLeast(0)
                if (!take(if (drop == 0) sealed else sealed.copyOfRange(drop, sealed.size), sealed.size - drop)) return
                at = pieceStart + sealed.size; i++
            }
        }
    }

    private suspend fun ask(method: String, path: String, body: okhttp3.RequestBody? = null, range: Long = 0): okhttp3.Response? {
        val t = Cloud.token() ?: return null
        for (u in XcHub.roads(path)) {
            val r = runCatching { http.newCall(Request.Builder().url(u).header("Authorization", "Bearer $t").apply { if (range > 0) header("Range", "bytes=$range-") }.method(method, body).build()).execute() }.getOrNull() ?: continue
            if (r.code in 502..530) { r.close(); continue }
            return r
        }
        return null
    }

    /** Sends a file from the phone into a chat. [post] puts the finished message in the chat. */
    fun send(ctx: Context, chat: String, uri: Uri, post: suspend (String) -> Unit) {
        val app = ctx.applicationContext
        io.launch {
            val (name, size) = runCatching { app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c -> if (c.moveToFirst()) (c.getString(0) ?: "File") to c.getLong(1) else null } }.getOrNull() ?: ("File" to -1L)
            val k = System.nanoTime()
            fun show(done: Float, why: String? = null) = out.update { l -> l.filter { it.key != k } + Out(k, chat, name, size, done, why) }
            fun gone() = out.update { l -> l.filter { it.key != k } }
            if (size <= 0) { toast("Couldn't read that file"); return@launch }
            if (size > MAX) { toast("Files can be 500 MB at most"); return@launch }
            show(0f)
            val key = ByteArray(32).also(rnd::nextBytes); val start = ByteArray(8).also(rnd::nextBytes)
            val total = lockedSize(size)
            val made = ask("POST", "/api/xconnect/files", buildJsonObject { put("size", total) }.toString().toRequestBody("application/json".toMediaType()))
            val id = made?.use { r -> if (!r.isSuccessful) null else runCatching { Api.json.parseToJsonElement(r.body!!.string()).let { (it as kotlinx.serialization.json.JsonObject)["id"]!!.jsonPrimitive.content } }.getOrNull()
                .also { if (!r.isSuccessful) show(0f, when (r.code) { 413 -> "Too much at once: 2 GB for 24 hours"; 507 -> "The server is full right now"; 401 -> "Sign in again"; else -> "Couldn't send it" }) } }
            if (id == null) { if (made == null) show(0f, "No connection"); delay(4_000); gone(); return@launch }
            // Pieces of up to 4 MB; after a cut it asks where the hub got to and goes on from there.
            // 0.9.84 (review): every answer is checked. A refusal (401, 404, 413, 507 or no "have") stops at once with its
            // words; every round that brings nothing new counts, and after 6 such rounds it stops. A file that got shorter
            // while it was being sent stops too. So it can never hammer the hub.
            var have = 0L; var still = 0
            var stop: String? = null
            while (have < total && stop == null) {
                val before = have
                val pending = java.io.ByteArrayOutputStream(); var from = have; var read = 0L
                val result = runCatching {
                    locked({ app.contentResolver.openInputStream(uri) ?: throw java.io.IOException("gone") }, size, key, start, have, { read += it }) { b, n ->
                        pending.write(b, 0, n)
                        if (pending.size() >= 4 * 1024 * 1024) {
                            val piece = pending.toByteArray(); pending.reset()
                            val got = kotlinx.coroutines.runBlocking { putPiece(id, from, piece) }
                            have = got; show(have.toFloat() / total)
                            if (got != from + piece.size) return@locked false   // the hub is somewhere else: go on from there
                            from = got
                        }
                        true
                    }
                    if (pending.size() > 0 && from == have) have = putPiece(id, from, pending.toByteArray())
                }
                show(have.toFloat() / total)
                val err = result.exceptionOrNull()
                when {
                    err is Refused -> stop = words(err.code)
                    err is Shorter -> stop = "The file changed while it was being sent"
                    have >= total -> {}
                    have > before -> still = 0
                    ++still >= 6 -> stop = if (err == null) "Stopped: the server isn't taking more of it" else "Stopped: the connection keeps breaking"
                    else -> {
                        delay(2_000L * still)
                        val r = ask("GET", "/api/xconnect/files/$id/have")
                        if (r != null) r.use { x -> if (x.isSuccessful) haveOf(x)?.let { have = it } else if (x.code in listOf(401, 404)) stop = words(x.code) }
                    }
                }
            }
            if (stop != null) { show(have.toFloat() / total, stop); delay(6_000); gone(); return@launch }
            val fin = ask("POST", "/api/xconnect/files/$id/done", ByteArray(0).toRequestBody(null))
            val until = fin?.use { r -> if (!r.isSuccessful) -r.code.toLong() else runCatching { (Api.json.parseToJsonElement(r.body!!.string()) as kotlinx.serialization.json.JsonObject)["until"]?.jsonPrimitive?.longOrNull }.getOrNull() ?: 0L }
            if (until == null || until < 0) { show(1f, if (until != null) words((-until).toInt()) else "Couldn't finish sending it: no connection"); delay(6_000); gone(); return@launch }
            runCatching { post(XcRich.file(id, b64(key), size, name, if (until > 0) until else System.currentTimeMillis() + KEEP_MS)) }
            gone()
        }
    }

    private class Refused(val code: Int) : Exception("refused $code")
    private class Shorter : Exception("shorter")
    /** What a refusal means, in words. */
    private fun words(code: Int) = when (code) {
        401 -> "Sign in again to send files"
        404 -> "The server no longer has this file. Send it again"
        413 -> "Too much at once: 2 GB for 24 hours"
        429 -> "Too many files at once. Try again in a minute"
        507 -> "The server is full right now. Try again later"
        else -> "The server refused it (error $code)"
    }
    private fun haveOf(r: okhttp3.Response): Long? = runCatching { (Api.json.parseToJsonElement(r.body!!.string()) as kotlinx.serialization.json.JsonObject)["have"]?.jsonPrimitive?.longOrNull }.getOrNull()
    /** One piece. Returns where the hub got to (409 also says it). No connection = IOException; any other answer = Refused. */
    private suspend fun putPiece(id: String, at: Long, piece: ByteArray): Long {
        val r = ask("PUT", "/api/xconnect/files/$id?at=$at", piece.toRequestBody(RAW)) ?: throw java.io.IOException("cut")
        return r.use { x -> if (x.isSuccessful || x.code == 409) haveOf(x) ?: throw Refused(x.code) else throw Refused(x.code) }
    }

    private fun safe(name: String) = name.replace(Regex("""[\\/:*?"<>|\u0000-\u001f]"""), "_").trim().trimStart('.').ifBlank { "file" }.take(100)
    private fun place(ctx: Context, f: XcRich.FileRef) = File(File(ctx.cacheDir, "xc-files/${f.id}").apply { mkdirs() }, safe(f.name))
    fun here(ctx: Context, f: XcRich.FileRef): File? = place(ctx, f).takeIf { it.exists() && it.length() == f.size }

    /** Gets a file (from where it stopped), unlocks it and opens it with an app. */
    fun open(ctx: Context, f: XcRich.FileRef, at: Long) {
        val app = ctx.applicationContext
        tidy(app)
        here(app, f)?.let { show(app, it); return }
        if (System.currentTimeMillis() > f.endsAt(at)) { toast("Expired: files stay 24 hours"); return }
        if (f.id in getting.value) return
        io.launch {
            getting.update { it + (f.id to 0f) }
            try {
                val total = lockedSize(f.size)
                val part = File(place(app, f).parentFile, "locked.part")
                var tries = 0
                while (part.length() < total) {
                    val r = ask("GET", "/api/xconnect/files/${f.id}", range = part.length())
                    if (r == null) { if (++tries > 6) { toast("No connection. Try again"); return@launch }; delay(2_000L * tries); continue }
                    if (r.code == 404) { r.close(); toast("Expired: files stay 24 hours"); return@launch }
                    if (!r.isSuccessful) { r.close(); if (++tries > 6) { toast("Couldn't get the file"); return@launch }; delay(2_000L * tries); continue }
                    if (r.code == 200 && part.length() > 0) part.delete()   // the server started again from the beginning
                    runCatching { r.use { x -> x.body!!.byteStream().use { input -> java.io.FileOutputStream(part, true).use { o ->
                        val buf = ByteArray(64 * 1024); var last = 0L
                        while (true) { val n = input.read(buf); if (n < 0) break; o.write(buf, 0, n); val now = System.currentTimeMillis(); if (now - last > 250) { last = now; getting.update { it + (f.id to part.length().toFloat() / total) } } }
                    } } } }.onFailure { if (++tries > 6) { toast("The connection keeps breaking"); return@launch }; delay(2_000L * tries) }
                }
                val key = unb64(f.key); val dst = place(app, f); val tmp = File(dst.path + ".open")
                val ok = runCatching { part.inputStream().buffered().use { input -> tmp.outputStream().use { o ->
                    val start = ByteArray(8); require(input.read(start) == 8)
                    val pieces = ((f.size + PLAIN - 1) / PLAIN).coerceAtLeast(1); val buf = ByteArray(PLAIN + TAG)
                    for (i in 0 until pieces) {
                        val want = (if (i == pieces - 1) f.size - i * PLAIN else PLAIN.toLong()).toInt() + TAG
                        var got = 0; while (got < want) { val n = input.read(buf, got, want - got); require(n > 0); got += n }
                        o.write(cipher(Cipher.DECRYPT_MODE, key, start, i).doFinal(buf, 0, want))
                    }
                } } }.isSuccess
                part.delete()
                if (!ok || tmp.length() != f.size) { tmp.delete(); toast("That file couldn't be opened (it may be damaged)"); return@launch }
                tmp.renameTo(dst); withContext(Dispatchers.Main) { show(app, dst) }
            } finally { getting.update { it - f.id } }
        }
    }

    private fun show(ctx: Context, f: File) {
        val u = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".updates", f)
        val type = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase()) ?: "*/*"
        runCatching { ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW).setDataAndType(u, type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Open with").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { toast("No app on this phone opens this file") }
    }

    /** Unlocked copies older than 24 hours leave the phone too. */
    fun tidy(ctx: Context) = io.launch { File(ctx.cacheDir, "xc-files").listFiles()?.forEach { d -> if (System.currentTimeMillis() - d.lastModified() > KEEP_MS) d.deleteRecursively() } }
}
