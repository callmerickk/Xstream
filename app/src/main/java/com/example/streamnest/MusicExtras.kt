package com.example.streamnest

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

// ───────────── 0.9.85 Music extras: wake up with a song, your month, sound per earbuds ─────────────

/** Wake up with a song: an alarm that plays the song you chose, starting quietly and rising over a minute. */
object MusicWake {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("music-wake", 0)
    fun at(ctx: Context): Long = prefs(ctx).getLong("at", 0L).takeIf { it > System.currentTimeMillis() } ?: 0L
    fun song(ctx: Context): YtmItem? = runCatching { Api.json.decodeFromString(YtmItem.serializer(), prefs(ctx).getString("song", null)!!) }.getOrNull()
    private fun intent(ctx: Context) = PendingIntent.getBroadcast(ctx, 9085, Intent(ctx, MusicWakeReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    /** Sets it for the next [h]:[m]. False when the phone only allows a time that may be a few minutes late. */
    fun set(ctx: Context, h: Int, m: Int, song: YtmItem): Boolean {
        val t = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, m); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0); if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1) }.timeInMillis
        prefs(ctx).edit().putLong("at", t).putString("song", Api.json.encodeToString(YtmItem.serializer(), song)).apply()
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val exact = android.os.Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        runCatching {
            if (exact) am.setAlarmClock(AlarmManager.AlarmClockInfo(t, PendingIntent.getActivity(ctx, 9086, Intent(ctx, MusicActivity::class.java), PendingIntent.FLAG_IMMUTABLE)), intent(ctx))
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, intent(ctx))
        }
        MusicLog.add("wake up with a song: set${if (exact) "" else " (the phone may let it be a few minutes late)"}")
        return exact
    }
    fun off(ctx: Context) { prefs(ctx).edit().remove("at").apply(); runCatching { (ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(intent(ctx)) } }
    fun label(t: Long): String = SimpleDateFormat("h:mm a", Locale.ENGLISH).format(Date(t))

    /** At the time: the song starts with the sound low and rises to where the phone's music volume was. */
    fun ring(ctx: Context) {
        val s = song(ctx) ?: return
        prefs(ctx).edit().remove("at").apply()
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val goal = am.getStreamVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(am.getStreamMaxVolume(AudioManager.STREAM_MUSIC) / 3)
        runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, 1, 0) }
        MusicPlayer.playList(ctx, listOf(s), 0, "Wake up")
        MusicLog.add("wake up with a song: playing")
        CoroutineScope(Dispatchers.Main).launch {
            for (v in 2..goal) { delay(60_000L / goal.coerceAtLeast(1)); runCatching { if (am.getStreamVolume(AudioManager.STREAM_MUSIC) < v) am.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0) } }
        }
    }
}

class MusicWakeReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) { runCatching { MusicWake.ring(c.applicationContext) } }
}

/** The alarm's row in Music settings. */
@Composable
fun MusicWakeRow(sub: Color) {
    val ctx = LocalContext.current
    var at by remember { mutableStateOf(MusicWake.at(ctx)) }
    val song = remember(at) { MusicWake.song(ctx) }
    Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(if (at > 0) "Alarm at ${MusicWake.label(at)}" else "Wake up with a song", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
            Text(if (at > 0) song?.title.orEmpty() else "The song you played last", fontSize = 12.sp, color = sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(if (at > 0) "Off" else "Set", Modifier.clip(RoundedCornerShape(50)).background(Color(0x26FFFFFF)).clickable {
            if (at > 0) { MusicWake.off(ctx); at = 0L; return@clickable }
            val last = MusicLibraryStore.active().history.firstOrNull()?.item
            if (last == null) { android.widget.Toast.makeText(ctx, "Play a song first", android.widget.Toast.LENGTH_SHORT).show(); return@clickable }
            val c = Calendar.getInstance()
            android.app.TimePickerDialog(ctx, { _, h, m -> val exact = MusicWake.set(ctx, h, m, last); at = MusicWake.at(ctx); if (!exact) android.widget.Toast.makeText(ctx, "This phone may play it a few minutes late", android.widget.Toast.LENGTH_LONG).show() }, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), false).show()
        }.padding(horizontal = 16.dp, vertical = 8.dp), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White)
    }
}

/** Your month: a short film of what this profile played this month, one card after the other. */
object MusicMonth {
    class Story(val month: String, val plays: Int, val songs: Int, val top: List<Pair<YtmItem, Int>>, val artists: List<Pair<String, Int>>)
    fun story(): Story? {
        val lib = MusicLibraryStore.active()
        val c = Calendar.getInstance().apply { set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0) }
        val month = lib.history.filter { it.playedAt >= c.timeInMillis && (it.item.kind == YtmKind.SONG || it.item.kind == YtmKind.VIDEO) }
        if (month.isEmpty()) return null
        val top = month.map { it.item to (lib.playCounts[it.item.id] ?: 1) }.sortedByDescending { it.second }.take(5)
        val artists = month.groupBy { artist(it.item) }.filterKeys { it.isNotBlank() }.map { (a, l) -> a to l.sumOf { lib.playCounts[it.item.id] ?: 1 } }.sortedByDescending { it.second }.take(3)
        return Story(SimpleDateFormat("MMMM", Locale.ENGLISH).format(Date()), month.sumOf { lib.playCounts[it.item.id] ?: 1 }, month.size, top, artists)
    }
    private fun artist(i: YtmItem) = i.subtitle.substringAfter("Song • ").substringAfter("Video • ").substringBefore(" • ").substringBefore(",").substringBefore(" & ").trim()
}

@Composable
fun MusicMonthFilm(onClose: () -> Unit) {
    val s = remember { MusicMonth.story() }
    var page by remember { mutableIntStateOf(0) }
    val pages = 4
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF2A1630), Color(0xFF0E0A12)))).clickable { if (page < pages - 1) page++ else onClose() }) {
            if (s == null) { Text("Play some songs this month first. Your month comes together from them.", Modifier.align(Alignment.Center).padding(32.dp), fontSize = 20.sp, color = Color.White); return@Box }
            LaunchedEffect(page) { delay(4_500); if (page < pages - 1) page++ }
            // The bars on top: how far the film is.
            Row(Modifier.statusBarsPadding().padding(12.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                repeat(pages) { i -> Box(Modifier.weight(1f).size(height = 3.dp, width = 1.dp).clip(RoundedCornerShape(2.dp)).background(if (i <= page) Color.White else Color(0x4DFFFFFF))) }
            }
            val k = remember(page) { Animatable(0f) }; LaunchedEffect(page) { k.animateTo(1f, tween(700)) }
            Column(Modifier.align(Alignment.Center).padding(28.dp).graphicsLayer { alpha = k.value; translationY = (1f - k.value) * 60f }, horizontalAlignment = Alignment.CenterHorizontally) {
                when (page) {
                    0 -> { Text("Your ${s.month}", fontSize = 40.sp, fontWeight = FontWeight.ExtraBold, color = Color.White); Text("${s.plays} plays · ${s.songs} songs", Modifier.padding(top = 10.dp), fontSize = 18.sp, color = Color(0xCCFFFFFF)) }
                    1 -> { val (t, n) = s.top.first(); AsyncImage(t.coverUrl(), t.title, Modifier.size(240.dp).clip(RoundedCornerShape(28.dp)), contentScale = ContentScale.Crop)
                        Text("Your song of the month", Modifier.padding(top = 20.dp), fontSize = 15.sp, color = Color(0xB3FFFFFF)); Text(t.title, fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis); Text("$n plays", fontSize = 16.sp, color = Color(0xCCFFFFFF)) }
                    2 -> { Text("Who you played most", fontSize = 15.sp, color = Color(0xB3FFFFFF)); s.artists.forEachIndexed { i, (a, n) -> Text("${i + 1}. $a", Modifier.padding(top = 12.dp), fontSize = (30 - i * 4).sp, fontWeight = FontWeight.Bold, color = Color.White); Text("$n plays", fontSize = 13.sp, color = Color(0x99FFFFFF)) } }
                    else -> { Text("Your top songs", fontSize = 15.sp, color = Color(0xB3FFFFFF)); s.top.forEachIndexed { i, (t, n) -> Row(Modifier.padding(top = 12.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("${i + 1}", Modifier.padding(end = 12.dp), fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, color = Color.White); AsyncImage(t.coverUrl(), null, Modifier.size(52.dp).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Crop)
                        Column(Modifier.padding(start = 12.dp).weight(1f)) { Text(t.title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis); Text("$n plays", fontSize = 12.sp, color = Color(0x99FFFFFF)) } } } }
                }
            }
        }
    }
}

/** Sound per earbuds: each pair of headphones gets back the music volume it had last time. */
object MusicEarbuds {
    private var on = false
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("music-earbuds", 0)
    private fun key(d: AudioDeviceInfo) = "v_" + (d.productName?.toString().orEmpty().ifBlank { "type${d.type}" }).take(60)
    private val heads = setOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET) + (if (android.os.Build.VERSION.SDK_INT >= 31) setOf(AudioDeviceInfo.TYPE_BLE_HEADSET) else emptySet())
    private fun current(am: AudioManager) = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).lastOrNull { it.type in heads }
    /** Called when Music starts; listens only while the extra is on. */
    fun start(ctx: Context) {
        if (on || !Extras.on(ctx, "earbuds")) return
        on = true
        val app = ctx.applicationContext; val am = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        am.registerAudioDeviceCallback(object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) {
                if (!Extras.on(app, "earbuds")) return
                val d = added.lastOrNull { it.isSink && it.type in heads } ?: return
                val v = prefs(app).getInt(key(d), -1); if (v < 0) return
                main.postDelayed({ runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0) }; MusicLog.add("earbuds: their own volume back") }, 1_200)
            }
        }, main)
        // Whatever the volume is set to while a pair is in use is theirs.
        app.contentResolver.registerContentObserver(android.provider.Settings.System.CONTENT_URI, true, object : android.database.ContentObserver(main) {
            override fun onChange(self: Boolean) {
                if (!Extras.on(app, "earbuds")) return
                val d = current(am) ?: return
                prefs(app).edit().putInt(key(d), am.getStreamVolume(AudioManager.STREAM_MUSIC)).apply()
            }
        })
    }
}
