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
    @Serializable data class Later(val id: String, val uid: String, val name: String, val text: String, val at: Long)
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
        val l = Later(System.nanoTime().toString(), p.uid, p.name, text.trim().take(1000), at); keep(ctx, all(ctx) + l); arm(ctx); return true
    }
    private fun intent(ctx: Context) = PendingIntent.getBroadcast(ctx, 9080, Intent(ctx, FriendPostReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    /** One alarm, for the next message. */
    fun arm(ctx: Context) {
        val next = all(ctx).minOfOrNull { it.at } ?: return
        runCatching { (ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, maxOf(next, System.currentTimeMillis() + 5_000L), intent(ctx)) }
    }
    /** Sends what is due. Without internet it stays and is tried again after five minutes. */
    suspend fun due(ctx: Context) = gate.withLock {
        val now = System.currentTimeMillis(); var failed = false
        for (l in all(ctx).filter { it.at <= now + 1_000L }) {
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
