package com.example.streamnest

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * 0.9.85 (batch D): the 16 extras. Each has its own switch here (or is a button where it is used) and all are off until
 * someone turns them on, so nothing changes for anyone who doesn't. One place for all four apps (they read it from any of
 * their screens); each app's settings shows its own four.
 */
object Extras {
    class Item(val app: String, val key: String, val name: String, val line: String)
    val all = listOf(
        Item("xstream", "bedtime", "Bedtime mode", "In the player's sleep timer: darker, then it stops after the episode"),
        Item("xstream", "pick", "Pick together", "Two of you swipe on one phone; the film you both like wins"),
        Item("xstream", "surprise", "Surprise me", "Shake the phone on Home: one film starts"),
        Item("xstream", "clips", "Scene clips", "A button in the player: send the last 15 seconds as a link to that moment"),
        Item("music", "sing", "Sing along", "In Lyrics: the music goes down, the words get big"),
        Item("music", "wake", "Wake up with a song", "An alarm that starts a song quietly and lets it rise"),
        Item("music", "month", "Your month", "A short film of what you played this month"),
        Item("music", "earbuds", "Sound per earbuds", "Each pair of earbuds gets back its own volume"),
        Item("xpress", "vsearch", "Search inside a video", "Find a word in what is said and jump to it (videos with captions)"),
        Item("xpress", "offline", "Learn offline", "Save a playlist's videos for the bus"),
        Item("xpress", "quiet", "Quiet hours", "Shorts stop at the time you set"),
        Item("xpress", "askvid", "Ask the video", "Answers from what was said in it (videos with captions)"),
        Item("xconnect", "later", "Send later", "Hold the send button: it goes at the time you pick"),
        Item("xconnect", "stickers", "Your own stickers", "Make a sticker from a photo"),
        Item("xconnect", "v2t", "Voice to text", "A Text button on voice notes; the sound is sent to turn it into words"),
        Item("xconnect", "memory", "Memory of the day", "One photo a day from your chat, in a row you can look back on"),
    )
    /** Ticks whenever a switch moves, so open screens follow at once. */
    val changed = MutableStateFlow(0)
    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("extras", 0)
    fun on(ctx: Context, key: String) = prefs(ctx).getBoolean(key, false)
    fun set(ctx: Context, key: String, v: Boolean) { prefs(ctx).edit().putBoolean(key, v).apply(); changed.value++ }
    fun str(ctx: Context, key: String) = prefs(ctx).getString("v_$key", null)
    fun put(ctx: Context, key: String, v: String?) { prefs(ctx).edit().apply { if (v == null) remove("v_$key") else putString("v_$key", v) }.apply(); changed.value++ }
}

/** The extras of one app (or all of them), each with its switch. */
@Composable
fun ExtrasList(app: String?, ink: Color = Color.White, sub: Color = Color(0xB3FFFFFF)) {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Extras.all.filter { app == null || it.app == app }.forEach { e ->
            val on = remember(tick) { Extras.on(ctx, e.key) }
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable { Extras.set(ctx, e.key, !on); tick++ }.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(e.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = ink)
                    Text(e.line, fontSize = 13.sp, color = sub)
                }
                Switch(on, { Extras.set(ctx, e.key, it); tick++ })
            }
        }
    }
}

/** A small panel to put the list in, where a screen has no card of its own. */
@Composable
fun ExtrasCard(app: String?) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Color(0x14FFFFFF)).padding(vertical = 6.dp)) { ExtrasList(app) }
}
