package com.example.streamnest

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.example.streamnest.xconnect.XcCode
import com.example.streamnest.xconnect.XcStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/*
 * 0.9.45: the private space (claude/xconnect-private-space.md). Behind three taps on the Xconnect title and a 6-digit code:
 * chats dragged onto the title, and chats with people who came through the owner's private username (src/guest.js on the
 * server; they are drawn by the same web page she uses, so a feature is built once).
 * The private account is a random token kept sealed on this phone. The server doesn't know whose it is.
 */
data class PrivChat(val id: String, val peer: String, val me: String, val guest: String, val state: String, val unread: Int, val last: String, val at: Long, val online: Boolean)

/** Your friends' chats that you moved into the private space, as a store for the ordinary chat screen. */
object PrivFriends : XcStore by SocialXcStore { override val chats get() = SocialXcStore.hiddenChats }

object XcPriv {
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val chats = MutableStateFlow<List<PrivChat>>(emptyList())
    val changed = MutableStateFlow(0)
    /** False = the last look didn't get through, so the list may be old. */
    val reached = MutableStateFlow(true)
    /** The real space is open on screen: its messages don't also come as notifications. */
    @Volatile var open = false
    @Volatile private var app: Context? = null
    private var link: Job? = null
    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences("xcPriv", Context.MODE_PRIVATE)

    // ───────────── secrets: sealed with a key that never leaves the phone's Keystore ─────────────
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return (ks.getEntry("xcPriv", null) as? KeyStore.SecretKeyEntry)?.secretKey ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder("xcPriv", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
            generateKey()
        }
    }
    private fun seal(ctx: Context, name: String, v: String) {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()); updateAAD(name.toByteArray()) }
        val b = c.doFinal(v.toByteArray()); sp(ctx).edit().putString(name, Base64.encodeToString(c.iv + b, Base64.NO_WRAP)).apply()
    }
    private fun unseal(ctx: Context, name: String): String? = sp(ctx).getString(name, null)?.let { s -> runCatching {
        val b = Base64.decode(s, Base64.NO_WRAP)
        String(Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b, 0, 12)); updateAAD(name.toByteArray()) }.doFinal(b, 12, b.size - 12))
    }.getOrNull() }

    // ───────────── the code ─────────────
    fun hasCode(ctx: Context) = sp(ctx).contains("code")
    fun setCode(ctx: Context, code: String) { seal(ctx, "code", code); sp(ctx).edit().remove("bad").remove("till").apply() }
    /** Milliseconds until the next try is allowed (0 = now). Turning the clock back doesn't shorten it. */
    fun waitMs(ctx: Context): Long {
        val till = sp(ctx).getLong("till", 0L); if (till == 0L) return 0L
        val left = till - System.currentTimeMillis(); val most = XcCode.pauseMs(sp(ctx).getInt("bad", 0))
        return if (left > most) most else left.coerceAtLeast(0L)
    }
    fun enter(ctx: Context, typed: String): XcCode.Result {
        val r = XcCode.check(unseal(ctx, "code") ?: return XcCode.Result.Wrong, typed)
        if (r == XcCode.Result.Real) { good(ctx); return r }
        // The empty space counts as a wrong try too, or someone could find the digits one by one.
        val bad = sp(ctx).getInt("bad", 0) + 1; val pause = XcCode.pauseMs(bad)
        sp(ctx).edit().putInt("bad", bad).apply { if (pause > 0) putLong("till", System.currentTimeMillis() + pause) }.commit()
        return r
    }
    fun good(ctx: Context) = sp(ctx).edit().remove("bad").remove("till").apply()

    // ───────────── choices ─────────────
    fun mode(ctx: Context) = sp(ctx).getString("mode", "hid") ?: "hid"           // off · hid · full
    fun setMode(ctx: Context, m: String) { sp(ctx).edit().putString("mode", m).apply(); changed.value++ }
    fun finger(ctx: Context) = sp(ctx).getBoolean("finger", false)
    fun setFinger(ctx: Context, on: Boolean) { sp(ctx).edit().putBoolean("finger", on).apply(); changed.value++ }
    fun flip(ctx: Context) = sp(ctx).getBoolean("flip", true)
    fun setFlip(ctx: Context, on: Boolean) { sp(ctx).edit().putBoolean("flip", on).apply(); changed.value++ }
    fun shortcut(ctx: Context) = sp(ctx).getString("short", "").orEmpty()
    fun setShortcut(ctx: Context, name: String) { sp(ctx).edit().putString("short", name).apply(); changed.value++ }
    fun name(ctx: Context) = sp(ctx).getString("name", "").orEmpty()
    fun paused(ctx: Context) = sp(ctx).getBoolean("paused", false)

    // ───────────── the private account on the server ─────────────
    fun token(ctx: Context) = unseal(ctx, "token")
    private suspend fun account(ctx: Context): String? = token(ctx) ?: run {
        val (code, o) = XcHub.ask("POST", "/x/api/owner/new", Cloud.token() ?: return null)
        val t = o?.get("token")?.jsonPrimitive?.contentOrNull
        if (code != 200 || t == null) { ActLog.add("XC", "private space: the server answered $code"); null } else { seal(ctx, "token", t); start(ctx); t }
    }
    /** Null = saved, else why not. */
    suspend fun setName(ctx: Context, n: String): String? {
        val t = account(ctx) ?: return "The server isn't answering. Try again later"
        val (code, _) = XcHub.ask("POST", "/x/api/owner/name", t, buildJsonObject { put("name", n) })
        return when (code) { 200 -> { sp(ctx).edit().putString("name", n).apply(); changed.value++; null }; 409 -> "@$n is taken"; 0 -> "No internet. Try again"; else -> "Couldn't save it. Try again" }
    }
    suspend fun setPaused(ctx: Context, on: Boolean): Boolean { val ok = XcHub.ask("POST", "/x/api/owner/paused", token(ctx) ?: return false, buildJsonObject { put("on", on) }).first == 200; if (ok) { sp(ctx).edit().putBoolean("paused", on).apply(); changed.value++ }; return ok }
    suspend fun act(ctx: Context, chat: String, what: String, me: String = "", her: String = ""): Boolean {
        val t = token(ctx) ?: return false
        val ok = if (what == "delete") XcHub.ask("DELETE", "/x/api/chat/$chat", t).first == 200 else XcHub.ask("POST", "/x/api/chat/$chat/$what", t, buildJsonObject { put("me", me); put("her", her) }).first == 200
        refresh(ctx); return ok
    }
    suspend fun refresh(ctx: Context) {
        val (code, o) = XcHub.ask("GET", "/x/api/chats", token(ctx) ?: return)
        if (reached.value != (code == 200)) ActLog.add("XC", "private chats: ${if (code == 200) "the server answers again" else "no answer ($code)"}")
        reached.value = code == 200
        if (code == 401) { sp(ctx).edit().remove("token").remove("name").apply(); chats.value = emptyList(); return }
        val l = o?.get("chats")?.jsonArray ?: return
        chats.value = l.mapNotNull { e -> runCatching {
            val c = e.jsonObject; fun s(k: String) = c[k]?.jsonPrimitive?.contentOrNull.orEmpty()
            PrivChat(s("id"), s("peer"), s("me"), s("guest"), s("state"), c["unread"]?.jsonPrimitive?.intOrNull ?: 0, (c["msg"] as? JsonObject)?.let(::line).orEmpty(), c["last"]?.jsonPrimitive?.longOrNull ?: 0L, s("online") == "true" && ConnectLocal.showOnline)   // 0.9.83 (C4): both ways
        }.getOrNull() }
    }
    private fun line(m: JsonObject): String { fun s(k: String) = m[k]?.jsonPrimitive?.contentOrNull.orEmpty()
        val t = when (s("kind")) { "text", "note" -> s("text"); "gif" -> "GIF"; "sticker" -> "Sticker"; "photo" -> "Photo"; "video" -> "Video"; "voice" -> "Voice message"; "file" -> "File"; "call" -> "Call"; else -> "New message" }
        return if (s("who") == "o" && s("kind") != "note") "You: $t" else t }

    // ───────────── live, while the app runs ─────────────
    @Synchronized fun start(ctx: Context) {
        if (!Feature.xconnect || link?.isActive == true) return
        app = ctx.applicationContext
        if (!sp(ctx).contains("token")) return
        link = io.launch { listen() }
    }
    private val sse by lazy { Api.http.newBuilder().connectTimeout(8, java.util.concurrent.TimeUnit.SECONDS).readTimeout(70, java.util.concurrent.TimeUnit.SECONDS).build() }
    private suspend fun listen() {
        val ctx = app ?: return
        var wait = 2_000L
        while (currentJobActive()) {
            val t = token(ctx) ?: return
            runCatching { refresh(ctx) }
            runCatching {
                XcHub.open(sse, "/x/api/events", t)?.use { r ->
                    if (r.code == 401) { sp(ctx).edit().remove("token").remove("name").apply(); return }
                    val src = r.body?.source()?.takeIf { r.isSuccessful } ?: return@use
                    wait = 2_000L
                    while (true) { val l = src.readUtf8Line() ?: break; if (l.startsWith("data:")) runCatching { heard(ctx, Api.json.parseToJsonElement(l.drop(5).trim()).jsonObject) } }
                }
            }
            delay(wait); wait = (wait * 2).coerceAtMost(60_000L)
        }
    }
    private fun currentJobActive() = link?.isActive != false
    private suspend fun heard(ctx: Context, e: JsonObject) {
        fun s(k: String) = e[k]?.jsonPrimitive?.contentOrNull.orEmpty()
        val id = s("chat")
        when (s("t")) {
            "msg" -> { val m = e["m"]?.jsonObject ?: return; refresh(ctx)
                val who = m["who"]?.jsonPrimitive?.contentOrNull; val kind = m["kind"]?.jsonPrimitive?.contentOrNull
                if (who != "g" || kind == "note" || open) return
                XcHub.ask("POST", "/x/api/chat/$id/read", token(ctx) ?: return, buildJsonObject { put("id", m["id"]?.jsonPrimitive?.longOrNull ?: 0L); put("got", true) })
                XcPrivNotes.show(ctx, id, chats.value.firstOrNull { it.id == id }?.peer ?: "New chat", if (kind == "call") "Missed call" else line(m), call = false) }
            "call" -> if (s("a") == "ring" && !open) XcPrivNotes.show(ctx, id, chats.value.firstOrNull { it.id == id }?.peer ?: "Xconnect", if ((e["d"] as? JsonObject)?.get("video")?.jsonPrimitive?.contentOrNull == "true") "Video call. Tap to answer" else "Voice call. Tap to answer", call = true)
            "chat", "gone", "cleared", "online", "mine" -> refresh(ctx)
        }
    }

    // ───────────── hidden friends' chats ─────────────
    fun hidden(chat: String) = ConnectLocal.has("priv", chat)
    fun hiddenPeer(uid: String) = uid.isNotBlank() && Social.me.isNotBlank() && hidden(XcFaces.dmOf(uid))
    fun hide(ctx: Context, chat: String, on: Boolean) { ConnectLocal.init(ctx); if (hidden(chat) != on) ConnectLocal.toggle("priv", chat); if (on) XcChatNotes.cancel(ctx, chat); SocialXcStore.redo() }
}

/** Alerts from the private space: nothing, a plain reminder, or normal ones (also when you have your own shortcut). */
object XcPrivNotes {
    fun loud(ctx: Context) = XcPriv.mode(ctx) == "full" || (XcPriv.mode(ctx) == "hid" && XcPriv.shortcut(ctx).isNotBlank())
    private fun channel(ctx: Context, id: String, name: String) { if (Build.VERSION.SDK_INT >= 26) (ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(NotificationChannel(id, name, NotificationManager.IMPORTANCE_HIGH)) }
    fun screen(ctx: Context, chat: String) = Intent(ctx, XcPrivateActivity::class.java).setAction(Intent.ACTION_VIEW).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("open", chat)

    fun show(ctx: Context, chat: String, who: String, text: String, call: Boolean) = runCatching {
        if (XcPriv.mode(ctx) == "off") return@runCatching
        val loud = loud(ctx); val fl = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        if (loud) channel(ctx, "xc_chat", "Xconnect messages") else channel(ctx, "xc_remind", "Xconnect reminders")
        val go = if (loud) PendingIntent.getActivity(ctx, chat.hashCode(), screen(ctx, chat), fl)
            else PendingIntent.getActivity(ctx, 7300, Intent(ctx, XconnectActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), fl)
        val b = NotificationCompat.Builder(ctx, if (loud) "xc_chat" else "xc_remind").setSmallIcon(R.drawable.ic_stat_signal).setColor(0xFFE8323F.toInt()).setAutoCancel(true).setPriority(NotificationCompat.PRIORITY_HIGH).setContentIntent(go)
        // The plain one says nothing about a chat, also not in its category or on the lock screen.
        if (loud) b.setContentTitle(who).setContentText(text).setCategory(if (call) NotificationCompat.CATEGORY_CALL else NotificationCompat.CATEGORY_MESSAGE).setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
        else b.setContentTitle("Xconnect reminder").setContentText("Tap to open")
        if (call && loud) b.setTimeoutAfter(40_000)
        NotificationManagerCompat.from(ctx).notify(if (loud) "priv$chat".hashCode() else 7300, b.build())
    }.onFailure { ActLog.add("XC", "private alert failed: ${it.javaClass.simpleName}") }
    fun clear(ctx: Context) { val nm = NotificationManagerCompat.from(ctx); runCatching { nm.cancel(7300); XcPriv.chats.value.forEach { nm.cancel("priv${it.id}".hashCode()) } } }
}
