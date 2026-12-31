package com.example.streamnest

import android.content.Context
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.PlaybackParameters
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * 0.9.32: Sound (the player's bottom capsule): equaliser presets, bass, loudness, speed, skip silence and a sleep timer.
 * Effects sit on the player's audio session (android.media.audiofx), so they also apply to downloads and the room.
 */
object MusicSound {
    data class State(val preset: String = "Normal", val bass: Float = 0f, val loud: Float = 0f, val speed: Float = 1f, val skipSilence: Boolean = false)
    val state = MutableStateFlow(State())
    val presets = linkedMapOf(
        // gains in millibels for 5 bands (low → high); devices with other band counts are mapped by position
        "Normal" to intArrayOf(0, 0, 0, 0, 0),
        "Bass boost" to intArrayOf(600, 350, 0, 0, 100),
        "Vocal" to intArrayOf(-150, 0, 350, 300, 100),
        "Treble" to intArrayOf(0, 0, 0, 300, 550),
        "Bollywood" to intArrayOf(400, 150, 200, 250, 300),
        "Party" to intArrayOf(500, 250, -100, 250, 450),
        "Night" to intArrayOf(-200, 0, 150, 0, -300),
    )
    private var player: ExoPlayer? = null
    /** 0.9.85 (Sing along, an extra): the band where voices sit goes far down while it is on; the rest stays. */
    @Volatile var sing = false; private set
    fun setSing(v: Boolean) { sing = v; apply(null, state.value, save = false) }
    private val singGains = intArrayOf(0, -900, -1500, -900, 0)
    private var eq: Equalizer? = null
    private var bb: BassBoost? = null
    private var le: LoudnessEnhancer? = null
    private var session = 0

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("music", Context.MODE_PRIVATE)

    /** Called by the music service once the player exists, and when its audio session changes. */
    fun attach(ctx: Context, p: ExoPlayer) {
        player = p
        val pr = prefs(ctx)
        state.value = State(pr.getString("snd_preset", "Normal") ?: "Normal", pr.getFloat("snd_bass", 0f), pr.getFloat("snd_loud", 0f),
            pr.getFloat("snd_speed", 1f), pr.getBoolean("snd_skip", false))
        rebind(p.audioSessionId)
        apply(ctx, state.value, save = false)
    }

    fun rebind(sessionId: Int) {
        if (sessionId == 0 || sessionId == session) return
        release()
        session = sessionId
        eq = runCatching { Equalizer(0, sessionId) }.getOrNull()
        bb = runCatching { BassBoost(0, sessionId) }.getOrNull()
        le = runCatching { LoudnessEnhancer(sessionId) }.getOrNull()
        apply(null, state.value, save = false)
    }

    private fun release() { runCatching { eq?.release() }; runCatching { bb?.release() }; runCatching { le?.release() }; eq = null; bb = null; le = null; session = 0 }

    fun apply(ctx: Context?, s: State, save: Boolean = true) {
        state.value = s
        runCatching {
            val e = eq
            if (e != null) {
                val gains = if (sing) singGains else presets[s.preset] ?: presets.getValue("Normal")
                val n = e.numberOfBands.toInt(); val range = e.bandLevelRange
                for (b in 0 until n) {
                    val src = gains[((b.toFloat() / (n - 1).coerceAtLeast(1)) * (gains.size - 1)).toInt().coerceIn(0, gains.size - 1)]
                    e.setBandLevel(b.toShort(), src.coerceIn(range[0].toInt(), range[1].toInt()).toShort())
                }
                e.enabled = sing || s.preset != "Normal"
            }
        }
        runCatching { bb?.let { if (it.strengthSupported) it.setStrength((s.bass * 1000).toInt().toShort()); it.enabled = s.bass > 0.01f } }
        runCatching { le?.let { it.setTargetGain((s.loud * 900).toInt()); it.enabled = s.loud > 0.01f } }
        runCatching { player?.let { it.playbackParameters = PlaybackParameters(s.speed); it.skipSilenceEnabled = s.skipSilence } }
        if (save && ctx != null) prefs(ctx).edit().putString("snd_preset", s.preset).putFloat("snd_bass", s.bass).putFloat("snd_loud", s.loud)
            .putFloat("snd_speed", s.speed).putBoolean("snd_skip", s.skipSilence).apply()
        MusicLog.add("sound: ${s.preset} · bass ${(s.bass * 100).toInt()}% · loud ${(s.loud * 100).toInt()}% · ${s.speed}× · skip silence ${if (s.skipSilence) "on" else "off"}")
    }
}

/** The Sound panel (smoky glass, like the Up next tray). 0.9.59: opens and closes like the tray and follows the finger. */
@Composable
fun SoundSheet(open: Boolean, onClose: () -> Unit) = MusicSheet(open, onClose) {
    val ctx = LocalContext.current
    val s by MusicSound.state.collectAsState()
    fun set(n: MusicSound.State) = MusicSound.apply(ctx, n)
        Column(Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(top = 8.dp, bottom = 20.dp)) {
            Text("Sound", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Text("Shapes every song, downloads and rooms included", fontSize = 12.5.sp, color = Color(0x99FFFFFF))
            Label("Equaliser")
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(MusicSound.presets.keys.toList()) { p -> Chip(p, p == s.preset) { set(s.copy(preset = p)) } }
            }
            Label("Bass  ${(s.bass * 100).toInt()}%")
            Slider(s.bass, { set(s.copy(bass = it)) }, colors = sliderColors())
            Label("Loudness  ${(s.loud * 100).toInt()}%")
            Slider(s.loud, { set(s.copy(loud = it)) }, colors = sliderColors())
            Label("Speed")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0.75f, 1f, 1.25f, 1.5f).forEach { v -> Chip(if (v == 1f) "Normal" else "${v}×", s.speed == v) { set(s.copy(speed = v)) } }
            }
            Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Skip silence", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                    Text("Jumps over quiet gaps in songs", fontSize = 12.sp, color = Color(0x99FFFFFF))
                }
                Switch(s.skipSilence, { set(s.copy(skipSilence = it)) }, colors = SwitchDefaults.colors(checkedTrackColor = Color(0xFFE50914)))
            }
            Label("Fade between songs")
            val fade by MusicFade.sec.collectAsState()
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0, 3, 5, 8).forEach { v -> Chip(if (v == 0) "Off" else "$v s", fade == v) { MusicFade.set(ctx, v) } }
            }
            Label("Sleep timer")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(15, 30, 45, 60).forEach { m -> Chip("$m min", false) { MusicPlayer.sleepIn(m * 60_000L); Snack.show("Music stops in $m minutes") } }
            }
        }
}

@Composable private fun Label(t: String) = Text(t, Modifier.padding(top = 16.dp, bottom = 6.dp), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color(0xCCFFFFFF))
@Composable private fun Chip(t: String, on: Boolean, onClick: () -> Unit) =
    Text(t, Modifier.clip(RoundedCornerShape(50)).background(if (on) Color.White else Color(0x1FFFFFFF)).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (on) Color.Black else Color.White)
@Composable private fun sliderColors() = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color(0xFFE50914), inactiveTrackColor = Color(0x33FFFFFF))
