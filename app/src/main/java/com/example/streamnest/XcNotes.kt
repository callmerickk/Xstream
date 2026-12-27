package com.example.streamnest

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Shader
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonPrimitive

/*
 * 0.9.43: Xconnect's message notifications: the friend's picture with the app's badge, their name and last messages, and
 * Reply, ❤️ and Mark as read (Android shows three buttons at most). One notification per chat.
 */
object XcChatNotes {
    private const val LOUD = "xc_chat"
    private const val QUIET = "xc_chat_own"
    const val REPLY = "com.example.streamnest.XC_REPLY"
    const val LOVE = "com.example.streamnest.XC_LOVE"
    const val READ = "com.example.streamnest.XC_READ"
    const val TEXT = "text"
    fun id(chat: String) = ("chat_$chat").hashCode()

    private fun channels(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(LOUD) == null) nm.createNotificationChannel(NotificationChannel(LOUD, "Xconnect messages", NotificationManager.IMPORTANCE_HIGH))
        if (nm.getNotificationChannel(QUIET) == null) nm.createNotificationChannel(NotificationChannel(QUIET, "Xconnect chats with their own sound", NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(null, null); enableVibration(true); description = "The app plays the sound you picked for the chat"
        })
    }

    /** [uid]'s picture as a circle, or their letter on their colour. */
    fun face(ctx: Context, uid: String, name: String): Bitmap {
        val n = 192
        val out = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888); val c = Canvas(out); val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val pic = XcFaces.bitmap(ctx, uid)
        if (pic != null) {
            p.shader = BitmapShader(Bitmap.createScaledBitmap(pic, n, n, true), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            c.drawCircle(n / 2f, n / 2f, n / 2f, p)
        } else {
            p.color = connectColor(uid).toInt(); c.drawCircle(n / 2f, n / 2f, n / 2f, p)
            p.color = 0xFF0B0D11.toInt(); p.textSize = n * 0.44f; p.textAlign = Paint.Align.CENTER; p.isFakeBoldText = true
            c.drawText(name.take(1).uppercase(), n / 2f, n / 2f - (p.ascent() + p.descent()) / 2f, p)
        }
        return out
    }

    private fun open(ctx: Context, chat: String) = Intent(ctx, XconnectActivity::class.java).setAction(Intent.ACTION_VIEW)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra("chatId", chat)

    private fun act(ctx: Context, what: String, chat: String, name: String, group: Boolean, answer: Boolean = false): PendingIntent {
        val i = Intent(ctx, XcNoteReceiver::class.java).setAction(what).putExtra("chat", chat).putExtra("name", name).putExtra("group", group)
        // A typed reply is added to the intent by Android, so that one has to be changeable; it only goes to this app's own receiver.
        val f = if (answer && Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else if (answer) 0 else PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getBroadcast(ctx, (what + chat).hashCode(), i, f or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    /** What the chat's notification shows now (null = none). */
    private fun shown(ctx: Context, chat: String): NotificationCompat.MessagingStyle? = runCatching {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.activeNotifications.firstOrNull { it.id == id(chat) }?.let { NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(it.notification) }
    }.getOrNull()

    /** A new message. [group]: the group's name ("" = one-to-one). */
    fun message(ctx: Context, m: SocialMsg) = runCatching {
        val chat = m.item; val group = m.title.isNotBlank()
        val who = m.fromName.ifBlank { "Friend" }; val face = IconCompat.createWithBitmap(face(ctx, m.from, who))
        val person = Person.Builder().setName(who).setKey(m.from).setIcon(face).build()
        val title = if (group) m.title else who
        val old = shown(ctx, chat)?.messages.orEmpty().takeLast(5)
        val style = NotificationCompat.MessagingStyle(me(ctx)).setGroupConversation(group).setConversationTitle(if (group) title else null)
        old.forEach { style.addMessage(it) }
        style.addMessage(m.aboutName.ifBlank { "New message" }, if (m.sent > 0) m.sent else System.currentTimeMillis(), person)
        val own = XcTones.has(ctx, "m_$chat") || XcTones.has(ctx, "m_all")
        show(ctx, chat, title, group, style, if (group) null else face(ctx, m.from, who), person, quiet = own, again = true)
        if (own) XcTones.message(ctx, chat)
    }.onFailure { ActLog.add("XC", "message notification failed: ${it.javaClass.simpleName}") }

    private fun me(ctx: Context) = Person.Builder().setName("You").setKey("me").apply { XcFaces.of(ctx, Social.me)?.let { setIcon(IconCompat.createWithBitmap(face(ctx, Social.me, "You"))) } }.build()

    private fun show(ctx: Context, chat: String, title: String, group: Boolean, style: NotificationCompat.MessagingStyle, pic: Bitmap?, person: Person?, quiet: Boolean, again: Boolean) {
        channels(ctx)
        // A conversation shortcut is what makes Android show the person's picture with the app's badge on it.
        val sid = "chat_$chat"
        if (person != null) runCatching {
            ShortcutManagerCompat.pushDynamicShortcut(ctx, ShortcutInfoCompat.Builder(ctx, sid).setLongLived(true).setShortLabel(title).setPerson(person).setRank(1)
                .apply { if (pic != null) setIcon(IconCompat.createWithBitmap(pic)) else setIcon(IconCompat.createWithResource(ctx, R.mipmap.ic_xconnect)) }.setIntent(open(ctx, chat)).build())
        }
        val reply = NotificationCompat.Action.Builder(0, "Reply", act(ctx, REPLY, chat, title, group, answer = true))
            .addRemoteInput(RemoteInput.Builder(TEXT).setLabel("Message").build()).setAllowGeneratedReplies(true)
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY).setShowsUserInterface(false).build()
        val read = NotificationCompat.Action.Builder(0, "Mark as read", act(ctx, READ, chat, title, group))
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ).setShowsUserInterface(false).build()
        val n = NotificationCompat.Builder(ctx, if (quiet) QUIET else LOUD).setSmallIcon(R.drawable.ic_stat_signal).setColor(0xFFE8323F.toInt())
            .setStyle(style).setShortcutId(sid).setCategory(NotificationCompat.CATEGORY_MESSAGE).setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(PendingIntent.getActivity(ctx, sid.hashCode(), open(ctx, chat), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .setAutoCancel(true).setShowWhen(true).setOnlyAlertOnce(!again).setSilent(!again)
            .apply { if (pic != null) setLargeIcon(pic) }
            .addAction(reply).addAction(0, "❤️", act(ctx, LOVE, chat, title, group)).addAction(read).build()
        NotificationManagerCompat.from(ctx).notify(id(chat), n)
    }

    /** Your reply shows under theirs (Android keeps a spinner on the button until the notification is posted again). */
    internal fun replied(ctx: Context, chat: String, title: String, group: Boolean, text: String, ok: Boolean) = runCatching {
        val style = shown(ctx, chat) ?: run { cancel(ctx, chat); return@runCatching }
        style.addMessage(if (ok) text else "Not sent: $text", System.currentTimeMillis(), null as Person?)
        val uid = if (group) "" else style.messages.lastOrNull { it.person?.key != null && it.person?.key != "me" }?.person?.key.orEmpty()
        show(ctx, chat, title, group, style, if (uid.isBlank()) null else face(ctx, uid, title), null, quiet = false, again = false)
    }

    fun cancel(ctx: Context, chat: String) { runCatching { NotificationManagerCompat.from(ctx).cancel(id(chat)) } }
}

/** The notification's Reply, ❤️ and Mark as read. */
class XcNoteReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val ctx = c.applicationContext
        val chat = i.getStringExtra("chat") ?: return
        val name = i.getStringExtra("name").orEmpty(); val group = i.getBooleanExtra("group", false)
        val what = i.action
        val text = RemoteInput.getResultsFromIntent(i)?.getCharSequence(XcChatNotes.TEXT)?.toString()?.trim().orEmpty()
        if (what == XcChatNotes.REPLY && text.isEmpty()) return
        if (what != XcChatNotes.REPLY) XcChatNotes.cancel(ctx, chat)
        val wait = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val ok = withTimeoutOrNull(9_000) {
                    Cloud.init(ctx); ConnectLocal.init(ctx)
                    if (Together.myName.isBlank()) Together.myName = ConnectLocal.myName
                    when (what) {
                        XcChatNotes.REPLY -> Social.chat(chat)?.let { Social.post(it, text) } == true
                        XcChatNotes.LOVE -> Social.chat(chat)?.let { info ->
                            val last = Social.lines(info).lastOrNull { it.from != Social.me && !it.system }
                            last != null && Social.send("PUT", "msgs/$chat/${last.id}/r/${Social.me}", JsonPrimitive("❤️")) != null
                        } == true
                        else -> true
                    }.also { if (it) { ConnectLocal.markRead(chat); Social.readChat(ctx, chat) } }
                } == true
                if (what == XcChatNotes.REPLY) XcChatNotes.replied(ctx, chat, name, group, text, ok)
                ActLog.add("XC", "notification ${what?.substringAfterLast('_')?.lowercase()}: ${if (ok) "done" else "failed"}")
            } finally { runCatching { wait.finish() } }
        }
    }
}
