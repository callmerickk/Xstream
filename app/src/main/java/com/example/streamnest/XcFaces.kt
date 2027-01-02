package com.example.streamnest

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.util.Base64
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.ByteArrayOutputStream
import java.io.File
import android.os.Build
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.repeatOnLifecycle

/*
 * 0.9.43: friends' profile pictures in Xconnect (lists, calls, notifications). A small square copy of your Xstream profile
 * picture (about 10 KB) is kept in each one-to-one chat you have with a friend (imgs/<chat>/av_<uid>, next to that chat's
 * photos), so only that friend can read it. "Profile picture" in You switches it off and takes it back.
 */
object XcFaces {
    private const val SIZE = 192
    private const val AGAIN = 12 * 3_600_000L
    val changed = MutableStateFlow(0)
    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences("xcFaces", Context.MODE_PRIVATE)
    private fun file(ctx: Context, uid: String) = File(File(ctx.applicationContext.filesDir, "xc-faces").apply { mkdirs() }, uid.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.ifBlank { "none" } + ".jpg")
    fun of(ctx: Context, uid: String): File? = if (uid.isBlank()) null else file(ctx, uid).takeIf { it.exists() && it.length() > 0 }

    fun bitmap(ctx: Context, uid: String): Bitmap? = of(ctx, uid)?.let { runCatching { BitmapFactory.decodeFile(it.path) }.getOrNull() }

    fun sharing(ctx: Context) = sp(ctx).getBoolean("share", true)
    fun setSharing(ctx: Context, on: Boolean) { sp(ctx).edit().putBoolean("share", on).apply(); changed.value++ }

    /** Xstream picked a profile: its picture is the one friends see. [kind] = Profile.avatar ("" = none).
     *  0.9.83 (C1): unless Xconnect has its own picture; Xstream's is kept for when you go back to it. */
    suspend fun mine(ctx: Context, src: File, kind: String, ver: Int) = withContext(Dispatchers.IO) {
        sp(ctx).edit().putString("xs", "${src.path}\n$kind\n$ver").apply()
        if (ownKind(ctx).isNotEmpty()) return@withContext
        apply(ctx, src, kind, ver)
    }

    // ── 0.9.83 (C1): Xconnect's own picture: a GIF, a link or one from the phone. Nothing chosen = the Xstream picture. ──
    private fun ownFile(ctx: Context) = File(File(ctx.applicationContext.filesDir, "xc-faces").apply { mkdirs() }, "own.bin")
    fun ownKind(ctx: Context) = sp(ctx).getString("ownKind", "").orEmpty()
    /** Bytes of a picture, GIF or short video: kept and shared as your Xconnect picture. Null = all went well, else why not. */
    suspend fun setOwn(ctx: Context, bytes: ByteArray): String? = withContext(Dispatchers.IO) {
        if (bytes.size > 15_000_000) return@withContext "That file is too big (15 MB at most)"
        val kind = when {
            bytes.size > 6 && String(bytes, 0, 6, Charsets.ISO_8859_1).startsWith("GIF8") -> "gif"
            bytes.size > 12 && (String(bytes, 4, 4, Charsets.ISO_8859_1) == "ftyp" || bytes[0] == 0x1A.toByte() && bytes[1] == 0x45.toByte()) -> "video"
            BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, it) }.outWidth > 0 -> "img"
            else -> return@withContext "That isn't a picture, GIF or video"
        }
        val f = ownFile(ctx); val part = File(f.path + ".part"); part.writeBytes(bytes)
        if (runCatching { square(part, kind) }.getOrNull() == null) { part.delete(); return@withContext "Couldn't open that picture" }
        part.renameTo(f)
        sp(ctx).edit().putString("ownKind", kind).putInt("ownVer", sp(ctx).getInt("ownVer", 0) + 1).apply()
        apply(ctx, f, kind, 1000 + sp(ctx).getInt("ownVer", 0)); null
    }
    private const val MAX_OWN = 15_000_000
    /** 0.9.84 (review): reads at most 15 MB and one byte more; a bigger file is refused without filling the memory. Null = too big. */
    private fun upTo15(input: java.io.InputStream): ByteArray? {
        val o = java.io.ByteArrayOutputStream(); val buf = ByteArray(64 * 1024)
        while (true) { val n = input.read(buf); if (n < 0) break; o.write(buf, 0, n); if (o.size() > MAX_OWN) return null }
        return o.toByteArray()
    }
    suspend fun ownFromUri(ctx: Context, u: android.net.Uri): String? = withContext(Dispatchers.IO) {
        val size = runCatching { ctx.contentResolver.query(u, arrayOf(android.provider.OpenableColumns.SIZE), null, null, null)?.use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else -1L } }.getOrNull() ?: -1L
        if (size > MAX_OWN) return@withContext "That file is too big (15 MB at most)"
        val got = runCatching { ctx.contentResolver.openInputStream(u)?.use { upTo15(it) ?: ByteArray(0) } }.getOrNull() ?: return@withContext "Couldn't read that file"
        if (got.isEmpty()) "That file is too big (15 MB at most)" else setOwn(ctx, got)
    }
    suspend fun ownFromLink(ctx: Context, link: String): String? = withContext(Dispatchers.IO) {
        val u = link.trim()
        if (!u.startsWith("https://") && !u.startsWith("http://")) return@withContext "Paste a link that starts with https://"
        val real = runCatching { WebGifs.resolve(u) }.getOrNull() ?: u   // a Tenor or GIPHY page becomes its GIF
        runCatching { Api.http.newCall(okhttp3.Request.Builder().url(real).header("User-Agent", "Mozilla/5.0").build()).execute().use { r ->
            val said = r.header("Content-Length")?.toLongOrNull() ?: -1L
            when {
                !r.isSuccessful -> "The site didn't give the file (error ${r.code})"
                said > MAX_OWN -> "That file is too big (15 MB at most)"
                else -> r.body?.byteStream()?.use { upTo15(it) }?.let { if (it.isEmpty()) "That file is empty" else setOwn(ctx, it) } ?: "That file is too big (15 MB at most)"
            } } }.getOrDefault("Couldn't download that link")
    }
    /** Back to the Xstream picture. */
    suspend fun clearOwn(ctx: Context) = withContext(Dispatchers.IO) {
        sp(ctx).edit().remove("ownKind").apply(); ownFile(ctx).delete()
        val xs = sp(ctx).getString("xs", null)?.split('\n')
        if (xs != null && xs.size == 3) apply(ctx, File(xs[0]), xs[1], xs[2].toIntOrNull() ?: 0) else apply(ctx, File(""), "", 0)
    }

    private suspend fun apply(ctx: Context, src: File, kind: String, ver: Int) = withContext(Dispatchers.IO) {
        val me = Social.me; if (me.isBlank()) return@withContext
        val stamp = if (kind.isEmpty() || !src.exists()) "" else "2:${src.name}:$ver:${src.length()}"
        if (sp(ctx).getString("stamp", null) == stamp && (stamp.isEmpty() || of(ctx, me) != null)) return@withContext
        val f = file(ctx, me)
        moving(ctx, me).delete()
        if (stamp.isNotEmpty() && kind != "img") runCatching { sheet(src, kind) }.getOrNull()?.let { moving(ctx, me).writeText(it) }
        if (stamp.isEmpty()) f.delete() else {
            val small = runCatching { square(src, kind) }.getOrNull() ?: return@withContext
            f.outputStream().use { small.compress(Bitmap.CompressFormat.JPEG, 82, it) }
        }
        sp(ctx).edit().putString("stamp", stamp).apply(); changed.value++
    }

    private fun square(src: File, kind: String): Bitmap? {
        val b = if (kind == "video") MediaMetadataRetriever().run { try { setDataSource(src.path); getFrameAtTime(0) } finally { runCatching { release() } } }
        else {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(src.path, o)
            var n = 1; while (minOf(o.outWidth, o.outHeight) / (n * 2) >= SIZE) n *= 2
            BitmapFactory.decodeFile(src.path, BitmapFactory.Options().apply { inSampleSize = n })
        } ?: return null
        val s = minOf(b.width, b.height)
        return Bitmap.createScaledBitmap(Bitmap.createBitmap(b, (b.width - s) / 2, (b.height - s) / 2, s, s), SIZE, SIZE, true)
    }

    // ── 0.9.53: a moving picture: up to 40 small frames in one JPEG ("frames;ms each;base64"). No video player per row, so a
    //    whole list of them stays smooth.
    const val CELL = 160; const val COLS = 8
    private fun moving(ctx: Context, uid: String) = File(file(ctx, uid).path + ".mov")
    class Sheet(val pic: Bitmap, val n: Int, val ms: Int)
    private val sheets = android.util.LruCache<String, Sheet>(12)
    fun sheetOf(s: String): Sheet? = runCatching {
        val (n, ms, b) = s.split(';', limit = 3); val raw = Base64.decode(b, Base64.NO_WRAP)
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(raw, 0, raw.size, o)
        val rows = (n.toInt() + COLS - 1) / COLS
        require(n.toInt() in 2..40 && ms.toInt() in 40..500 && o.outWidth == CELL * COLS && o.outHeight == CELL * rows)
        Sheet(BitmapFactory.decodeByteArray(raw, 0, raw.size, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 })!!, n.toInt(), ms.toInt())
    }.getOrNull()
    fun sheet(ctx: Context, uid: String): Sheet? {
        val f = moving(ctx, uid); if (!f.exists()) return null
        val k = "$uid:${f.lastModified()}:${f.length()}"
        return sheets.get(k) ?: sheetOf(f.readText())?.also { sheets.put(k, it) }
    }
    private fun sheet(src: File, kind: String): String? {
        val bytes = if (kind == "gif") src.readBytes() else null
        @Suppress("DEPRECATION") val gif = bytes?.let { android.graphics.Movie.decodeByteArray(it, 0, it.size) }?.takeIf { it.duration() > 0 && it.width() > 0 }
        val vid = if (gif == null) MediaMetadataRetriever().apply { setDataSource(src.path) } else null
        try {
            val dur = (gif?.let { @Suppress("DEPRECATION") it.duration() } ?: vid!!.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toIntOrNull() ?: 0).coerceAtMost(6_000)
            if (dur < 150) return null
            val n = (dur / 100).coerceIn(2, 40); val step = dur / n
            val out = Bitmap.createBitmap(CELL * COLS, CELL * ((n + COLS - 1) / COLS), Bitmap.Config.ARGB_8888); val c = android.graphics.Canvas(out); c.drawColor(android.graphics.Color.BLACK)
            val p = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
            for (i in 0 until n) {
                val b = if (gif != null) @Suppress("DEPRECATION") Bitmap.createBitmap(gif.width(), gif.height(), Bitmap.Config.ARGB_8888).also { gif.setTime(i * step); gif.draw(android.graphics.Canvas(it), 0f, 0f) }
                    else (if (Build.VERSION.SDK_INT >= 27) vid!!.getScaledFrameAtTime(i * step * 1000L, MediaMetadataRetriever.OPTION_CLOSEST, 480, 480) else vid!!.getFrameAtTime(i * step * 1000L, MediaMetadataRetriever.OPTION_CLOSEST)) ?: return null
                val s = minOf(b.width, b.height); val x = i % COLS * CELL; val y = i / COLS * CELL
                c.drawBitmap(b, android.graphics.Rect((b.width - s) / 2, (b.height - s) / 2, (b.width + s) / 2, (b.height + s) / 2), android.graphics.Rect(x, y, x + CELL, y + CELL), p); b.recycle()
            }
            val o = ByteArrayOutputStream(); out.compress(Bitmap.CompressFormat.JPEG, 74, o); out.recycle()
            return "$n;${step.coerceIn(40, 500)};${Base64.encodeToString(o.toByteArray(), Base64.NO_WRAP)}"
        } finally { runCatching { vid?.release() } }
    }

    /** While Xconnect is open: gives friends your picture when it's new, and gets theirs (at most twice a day). */
    suspend fun sync(ctx: Context) = withContext(Dispatchers.IO) {
        val me = Social.me; if (me.isBlank()) return@withContext
        val p = sp(ctx)
        val my = of(ctx, me).takeIf { sharing(ctx) }
        val stamp0 = if (my == null) "" else p.getString("stamp", "").orEmpty()
        val now = System.currentTimeMillis()
        for (c in Social.chats.value) {
            if (c.group) continue
            val uid = c.members.keys.firstOrNull { it != me } ?: continue
            if (!Social.isFriend(uid)) continue
            val stamp = if (stamp0.isNotEmpty() && XcE2e.on(c.id)) "$stamp0:e" else stamp0   // sent again, sealed, once the chat is encrypted
            if (p.getString("sent_${c.id}", "") != stamp && now - p.getLong("tried_${c.id}", 0L) > 10 * 60_000L) {
                p.edit().putLong("tried_${c.id}", now).apply()
                val ok = if (my == null) Social.send("DELETE", "imgs/${c.id}/av_$me", quiet = true)
                else Social.send("PUT", "imgs/${c.id}/av_$me", JsonPrimitive(XcE2e.sealValue(c, "face", Base64.encodeToString(my.readBytes(), Base64.NO_WRAP)) ?: continue), quiet = true)
                // 0.9.53: a GIF or video picture also goes as a small moving one (older apps don't look for it).
                val mov = my?.let { moving(ctx, me).takeIf { it.exists() } }
                if (ok != null) if (mov == null) Social.send("DELETE", "imgs/${c.id}/avm_$me", quiet = true) else if (Social.send("PUT", "imgs/${c.id}/avm_$me", JsonPrimitive(XcE2e.sealValue(c, "face", mov.readText()) ?: continue), quiet = true) == null) ActLog.add("SYNC", "profile picture: the moving one wasn't accepted")
                if (ok != null) { p.edit().putString("sent_${c.id}", stamp).remove("tried_${c.id}").apply(); Social.sendRaw(uid, SocialMsg(t = "pic", item = c.id)) }
                else ActLog.add("SYNC", "profile picture: couldn't be shared with a friend")
            }
            if (now - p.getLong("got_${c.id}", 0L) > AGAIN) fetch(ctx, c.id, uid)
        }
    }

    /** Gets [uid]'s picture from your chat with them. */
    suspend fun fetch(ctx: Context, chat: String, uid: String) = withContext(Dispatchers.IO) {
        val e = Social.get("imgs/$chat/av_$uid", quiet = true) ?: return@withContext
        sp(ctx).edit().putLong("got_$chat", System.currentTimeMillis()).apply()
        val f = file(ctx, uid)
        if (e is JsonNull) { moving(ctx, uid).delete(); if (f.delete()) changed.value++; return@withContext }
        val info = Social.chats.value.firstOrNull { it.id == chat } ?: Social.chat(chat) ?: return@withContext
        val bytes = runCatching { Base64.decode(XcE2e.openValue(info, uid, "face", (e as JsonPrimitive).contentOrNull ?: return@withContext) ?: return@withContext, Base64.NO_WRAP) }.getOrNull() ?: return@withContext
        if (bytes.size > 400_000 || BitmapFactory.decodeByteArray(bytes, 0, bytes.size) == null) return@withContext
        ByteArrayOutputStream().use { it.write(bytes); f.writeBytes(it.toByteArray()) }
        val mv = (Social.get("imgs/$chat/avm_$uid", quiet = true) as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull?.let { XcE2e.openValue(info, uid, "face", it) }
        if (mv != null && mv.length < 900_000 && sheetOf(mv) != null) moving(ctx, uid).writeText(mv) else moving(ctx, uid).delete()
        changed.value++
    }

    /** A friend changed their picture (told through the inbox). */
    internal suspend fun heard(ctx: Context, m: SocialMsg) {
        if (m.plan == "wall") { if ((Social.chats.value.firstOrNull { it.id == m.item } ?: Social.chat(m.item))?.members?.containsKey(m.from) == true) XcWalls.seek(ctx, m.item); return }
        if (Social.approved(m.from) && m.item == dmOf(m.from)) fetch(ctx, m.item, m.from)
    }
    /** The id of your one-to-one chat with [uid] (as in Social.dm). */
    fun dmOf(uid: String) = "dm_" + listOf(Social.me, uid).sorted().joinToString("_")
}

/** A friend's picture over their letter (nothing when they have none). */
@Composable
internal fun XcFace(uid: String) {
    if (uid.isBlank()) return
    val ctx = LocalContext.current
    val n by XcFaces.changed.collectAsState()
    val f = remember(uid, n) { XcFaces.of(ctx, uid) } ?: return
    val saving = remember { (ctx.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager)?.isPowerSaveMode == true }
    val sheet by androidx.compose.runtime.produceState<XcFaces.Sheet?>(null, uid, n) { value = if (saving) null else withContext(Dispatchers.IO) { XcFaces.sheet(ctx, uid) } }
    val sh = sheet
    if (sh != null) {
        val img = remember(sh) { sh.pic.asImageBitmap() }
        val at = remember(sh) { androidx.compose.runtime.mutableIntStateOf(0) }
        val life = androidx.lifecycle.compose.LocalLifecycleOwner.current
        androidx.compose.runtime.LaunchedEffect(sh, life) { life.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) { while (true) { kotlinx.coroutines.delay(sh.ms.toLong()); at.intValue = (at.intValue + 1) % sh.n } } }
        val c = XcFaces.CELL
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {   // only this drawing is done again for a new frame
            val i = at.intValue
            drawImage(img, androidx.compose.ui.unit.IntOffset(i % XcFaces.COLS * c, i / XcFaces.COLS * c), androidx.compose.ui.unit.IntSize(c, c), androidx.compose.ui.unit.IntOffset.Zero, androidx.compose.ui.unit.IntSize(size.width.toInt() + 1, size.height.toInt() + 1))
        }
        return
    }
    AsyncImage(
        remember(f, n) { ImageRequest.Builder(ctx).data(f).memoryCacheKey("face_${uid}_${f.lastModified()}").diskCachePolicy(CachePolicy.DISABLED).build() },
        null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
    )
}
