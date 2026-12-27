package com.example.streamnest

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/** 0.9.41: Xconnect's small sounds, made from two or three soft notes (no sound files). Chat sounds stay quiet when the
 *  phone is on silent or vibrate; call sounds play where the call plays. */
object XcSound {
    private const val RATE = 44_100
    private class Note(val hz: Double, val ms: Int)

    fun camOn(ctx: Context) = play(ctx, true, Note(523.0, 110), Note(784.0, 180))
    fun camOff(ctx: Context) = play(ctx, true, Note(784.0, 110), Note(494.0, 180))
    fun sent(ctx: Context) = play(ctx, false, Note(620.0, 55), Note(880.0, 90))
    fun got(ctx: Context) = play(ctx, false, Note(740.0, 70), Note(560.0, 110))

    private fun play(ctx: Context, call: Boolean, vararg notes: Note) {
        if (!call && (ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager)?.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
        Thread({
            runCatching {
                val pcm = ArrayList<Short>()
                notes.forEach { n ->
                    val len = RATE * n.ms / 1000
                    for (i in 0 until len) {
                        val a = minOf(1.0, i / (RATE * 0.006)) * exp(-4.0 * i / len) * minOf(1.0, (len - i) / (RATE * 0.004))
                        pcm += (sin(2 * PI * n.hz * i / RATE) * a * (if (call) 0.32 else 0.16) * Short.MAX_VALUE).toInt().toShort()
                    }
                }
                val data = pcm.toShortArray()
                val t = AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(if (call) AudioAttributes.USAGE_VOICE_COMMUNICATION_SIGNALLING else AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                    .setAudioFormat(AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(data.size * 2).build()
                try { t.write(data, 0, data.size); t.play(); Thread.sleep(data.size * 1000L / RATE + 120) } finally { t.release() }
            }
        }, "xc-sound").apply { isDaemon = true }.start()
    }
}
