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

    /** Xstream picked a profile: its picture is the one friends see. [kind] = Profile.avatar ("" = none). */
    suspend fun mine(ctx: Context, src: File, kind: String, ver: Int) = withContext(Dispatchers.IO) {
        val me = Social.me; if (me.isBlank()) return@withContext
        val stamp = if (kind.isEmpty() || !src.exists()) "" else "${src.name}:$ver:${src.length()}"
        if (sp(ctx).getString("stamp", null) == stamp && (stamp.isEmpty() || of(ctx, me) != null)) return@withContext
        val f = file(ctx, me)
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

    /** While Xconnect is open: gives friends your picture when it's new, and gets theirs (at most twice a day). */
    suspend fun sync(ctx: Context) = withContext(Dispatchers.IO) {
        val me = Social.me; if (me.isBlank()) return@withContext
        val p = sp(ctx)
        val my = of(ctx, me).takeIf { sharing(ctx) }
        val stamp = if (my == null) "" else p.getString("stamp", "").orEmpty()
        val now = System.currentTimeMillis()
        for (c in Social.chats.value) {
            if (c.group) continue
            val uid = c.members.keys.firstOrNull { it != me } ?: continue
            if (!Social.isFriend(uid)) continue
            if (p.getString("sent_${c.id}", "") != stamp && now - p.getLong("tried_${c.id}", 0L) > 10 * 60_000L) {
                p.edit().putLong("tried_${c.id}", now).apply()
                val ok = if (my == null) Social.send("DELETE", "imgs/${c.id}/av_$me", quiet = true)
                else Social.send("PUT", "imgs/${c.id}/av_$me", JsonPrimitive(Base64.encodeToString(my.readBytes(), Base64.NO_WRAP)), quiet = true)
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
        if (e is JsonNull) { if (f.delete()) changed.value++; return@withContext }
        val bytes = runCatching { Base64.decode((e as JsonPrimitive).contentOrNull ?: return@withContext, Base64.NO_WRAP) }.getOrNull() ?: return@withContext
        if (bytes.size > 400_000 || BitmapFactory.decodeByteArray(bytes, 0, bytes.size) == null) return@withContext
        ByteArrayOutputStream().use { it.write(bytes); f.writeBytes(it.toByteArray()) }
        changed.value++
    }

    /** A friend changed their picture (told through the inbox). */
    internal suspend fun heard(ctx: Context, m: SocialMsg) {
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
    AsyncImage(
        remember(f, n) { ImageRequest.Builder(ctx).data(f).memoryCacheKey("face_${uid}_${f.lastModified()}").diskCachePolicy(CachePolicy.DISABLED).build() },
        null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
    )
}
