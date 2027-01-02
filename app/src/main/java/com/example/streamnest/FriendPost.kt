package com.example.streamnest

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** What Aiden or June wrote for you to someone in Xconnect. [at] = 0: now. Nothing is sent before you tap the button. */
class PostDraft(val to: String, val text: String, val at: Long)

/** 0.9.80: messages that go out later. They wait on this phone and are sent by it, sealed like every other message. */
internal object FriendPost {
    /** [hub]: 0.9.83 (H4) the sealed copy the hub holds (it sends it at the time, also when this phone is off); null = only this phone. */
    @Serializable data class Later(val id: String, val uid: String, val name: String, val text: String, val at: Long, val hub: String? = null)
    /** The phone's own copy of a message the hub holds goes only after this, and only once the hub says it didn't send it. */
    private const val BACKUP = 2 * 60_000L
    private fun dueAt(l: Later) = if (l.hub != null) l.at + BACKUP else l.at
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("friend_post", Context.MODE_PRIVATE)
    @Synchronized fun all(ctx: Context): List<Later> = runCatching { Api.json.decodeFromString<List<Later>>(prefs(ctx).getString("all", "[]")!!) }.getOrDefault(emptyList())
    @Synchronized private fun keep(ctx: Context, l: List<Later>) { prefs(ctx).edit().putString("all", Api.json.encodeToString(l)).commit() }
    private val gate = Mutex()

    fun parseTime(s: String): Long = runCatching { SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.ENGLISH).parse(s.trim().take(16))?.time }.getOrNull()?.takeIf { it > System.currentTimeMillis() + 20_000L } ?: 0L
    fun say(at: Long): String {
        val c = Calendar.getInstance(); val d = Calendar.getInstance().apply { timeInMillis = at }; val t = SimpleDateFormat("h:mm a", Locale.ENGLISH).format(Date(at))
        fun same() = c.get(Calendar.YEAR) == d.get(Calendar.YEAR) && c.get(Calendar.DAY_OF_YEAR) == d.get(Calendar.DAY_OF_YEAR)
        if (same()) return "today, $t"; c.add(Calendar.DAY_OF_YEAR, 1); if (same()) return "tomorrow, $t"
        return SimpleDateFormat("d MMM", Locale.ENGLISH).format(Date(at)) + ", $t"
    }
    /** true = sent (or waiting for its time). */
    suspend fun send(ctx: Context, p: Person, text: String, at: Long): Boolean {
        if (at <= System.currentTimeMillis()) return kotlinx.coroutines.withContext(Dispatchers.IO) { runCatching { Social.dm(p)?.let { Social.post(it, text) } == true }.getOrDefault(false) }
        val l = Later(System.nanoTime().toString(), p.uid, p.name, text.trim().take(1000), at, kotlinx.coroutines.withContext(Dispatchers.IO) { runCatching { toHub(p, text.trim().take(1000), at) }.getOrNull() })
        keep(ctx, all(ctx) + l); arm(ctx); return true
    }
    /** 0.9.83 (H4): an encrypted chat's message is sealed now and left with the hub, which sends it at its time. Never a
     *  chat without encryption (the hub must not see words). Null = the hub doesn't hold it; this phone sends it. */
    private suspend fun toHub(p: Person, text: String, at: Long): String? {
        val c = Social.dm(p) ?: return null
        if (!XcE2e.on(c.id)) return null
        val sealed = XcE2e.sealText(c, text)?.takeIf { XcE2e.sealed(it) } ?: return null
        val t = Cloud.token() ?: return null
        val (code, o) = XcHub.ask("POST", "/api/xconnect/later", t, kotlinx.serialization.json.buildJsonObject {
            put("chat", kotlinx.serialization.json.JsonPrimitive(c.id)); put("at", kotlinx.serialization.json.JsonPrimitive(at))
            put("text", kotlinx.serialization.json.JsonPrimitive(sealed)); put("n", kotlinx.serialization.json.JsonPrimitive(Social.myName)); put("title", kotlinx.serialization.json.JsonPrimitive(""))
        })
        val id = if (code == 200) (o?.get("id") as? kotlinx.serialization.json.JsonPrimitive)?.content else null
        ActLog.add("XC", "message for later: ${if (id != null) "the server holds it too" else "only on this phone ($code)"}")
        return id
    }
    /** What the hub did with its copy: "sent", "gone" (it won't send it), "wait", or "" (no answer). */
    private suspend fun hubState(id: String, takeBack: Boolean): String {
        val t = Cloud.token() ?: return ""
        val (code, o) = XcHub.ask(if (takeBack) "DELETE" else "GET", "/api/xconnect/later/$id", t)
        val v = (o?.get(if (takeBack) "was" else "state") as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()
        return when { code == 404 -> "gone"; code == 200 || code == 409 -> v; else -> "" }
    }
    private fun intent(ctx: Context) = PendingIntent.getBroadcast(ctx, 9080, Intent(ctx, FriendPostReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    /** One alarm, for the next message. */
    fun arm(ctx: Context) {
        val next = all(ctx).minOfOrNull { dueAt(it) } ?: return
        runCatching { (ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, maxOf(next, System.currentTimeMillis() + 5_000L), intent(ctx)) }
    }
    /** Sends what is due. Without internet it stays and is tried again after five minutes. */
    suspend fun due(ctx: Context) = gate.withLock {
        val now = System.currentTimeMillis(); var failed = false
        for (l in all(ctx).filter { dueAt(it) <= now + 1_000L }) {
            // 0.9.83 (H4): the hub had a copy. Sent by it: done. Still waiting there: taken back first, then sent from here.
            // No answer: asked again in five minutes; after six hours this phone sends it anyway.
            if (l.hub != null) {
                val st = withTimeoutOrNull(8_000) { runCatching { hubState(l.hub, takeBack = false) }.getOrDefault("") }.orEmpty()
                val take = if (st == "wait") withTimeoutOrNull(8_000) { runCatching { hubState(l.hub, takeBack = true) }.getOrDefault("") }.orEmpty() else st
                if (take == "sent") { keep(ctx, all(ctx).filter { it.id != l.id }); ActLog.add("XC", "message for later: sent by the server"); continue }
                if (take.isEmpty() && now - l.at < 6 * 3_600_000L) { failed = true; continue }
            }
            val ok = withTimeoutOrNull(8_000) { runCatching { Social.dm(Person(l.uid, l.name))?.let { Social.post(it, l.text) } == true }.getOrDefault(false) } == true
            if (ok) keep(ctx, all(ctx).filter { it.id != l.id }) else failed = true
            ActLog.add("XC", "message for later: ${if (ok) "sent" else "not sent yet"}")
        }
        if (failed) runCatching { (ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, now + 5 * 60_000L, intent(ctx)) } else arm(ctx)
    }
}

class FriendPostReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val ctx = c.applicationContext; val wait = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try { withTimeoutOrNull(9_500) { Cloud.init(ctx); ConnectLocal.init(ctx); if (Together.myName.isBlank()) Together.myName = ConnectLocal.myName; FriendPost.due(ctx) } } finally { runCatching { wait.finish() } }
        }
    }
}
