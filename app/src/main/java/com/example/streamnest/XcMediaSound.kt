package com.example.streamnest

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.projection.MediaProjection
import android.os.Build
import java.nio.ByteBuffer
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * The sound of a shared screen (a film, a song, a game), apart from the voices: taken on the sharer's phone (Android 10 and
 * newer; an app can forbid it), sent as stereo AAC over the call's own encrypted line and played on the friend's phone as
 * media. It gets quieter while someone talks and comes back when they stop.
 */
internal object XcMediaSound {
    private const val RATE = 48_000; private const val FRAME = 1024 * 4   // 1024 stereo samples of 16 bits
    private fun format() = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, RATE, 2)

    // ───────── the sharer's side ─────────
    @Volatile private var taking: Any? = null
    fun take(p: MediaProjection?, send: (ByteArray) -> Unit) {
        stopTaking()
        if (p == null || Build.VERSION.SDK_INT < 29) { ActLog.add("ROOM", "call · media sound: needs Android 10"); return }
        val me = Any(); taking = me
        Thread({ runCatching { run(p, me, send) }.onFailure { ActLog.add("ROOM", "call · media sound couldn't start: ${it.javaClass.simpleName} ${it.message?.take(80)}") } }, "xc-media-out").start()
    }
    fun stopTaking() { taking = null }

    @android.annotation.SuppressLint("MissingPermission") @androidx.annotation.RequiresApi(29)
    private fun run(p: MediaProjection, me: Any, send: (ByteArray) -> Unit) {
        val rec = AudioRecord.Builder()
            .setAudioPlaybackCaptureConfig(AudioPlaybackCaptureConfiguration.Builder(p).addMatchingUsage(AudioAttributes.USAGE_MEDIA).addMatchingUsage(AudioAttributes.USAGE_GAME).addMatchingUsage(AudioAttributes.USAGE_UNKNOWN).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_IN_STEREO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setBufferSizeInBytes(maxOf(AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT), FRAME * 6)).build()
        var enc: MediaCodec? = null
        try {
            enc = encoder(); rec.startRecording(); ActLog.add("ROOM", "call · media sound on")
            val pcm = ByteArray(FRAME); val s = Sender(enc, send); var quiet = 0; var heard = false
            while (taking === me) {
                var n = 0; while (n < FRAME && taking === me) { val k = rec.read(pcm, n, FRAME - n); if (k <= 0) return; n += k }
                // Nothing plays: nothing is sent (after a second, so a pause in a film isn't cut).
                quiet = if (loud(pcm) > 6) 0 else quiet + 1
                if (quiet == 0 && !heard) { heard = true; ActLog.add("ROOM", "call · media sound: something plays") }
                if (quiet < 48) s.put(pcm)
            }
        } finally { runCatching { rec.stop() }; rec.release(); runCatching { enc?.stop() }; enc?.release(); ActLog.add("ROOM", "call · media sound off") }
    }
    private fun loud(b: ByteArray): Int { var m = 0; var i = 0; while (i + 1 < b.size) { val v = kotlin.math.abs((b[i + 1].toInt() shl 8) or (b[i].toInt() and 0xFF)); if (v > m) m = v; i += 16 }; return m }

    fun encoder(): MediaCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
        configure(format().apply { setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC); setInteger(MediaFormat.KEY_BIT_RATE, 160_000); setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, FRAME) }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); start() }
    class Sender(private val c: MediaCodec, private val send: (ByteArray) -> Unit) {
        private var t = 0L; private val i = MediaCodec.BufferInfo()
        fun put(pcm: ByteArray) {
            val k = c.dequeueInputBuffer(20_000); if (k >= 0) { c.getInputBuffer(k)!!.apply { clear(); put(pcm) }; c.queueInputBuffer(k, 0, pcm.size, t, 0); t += 21_333 }
            while (true) { val o = c.dequeueOutputBuffer(i, 0); if (o < 0) { if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) continue; break }
                if (i.size > 0 && i.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) { val b = ByteArray(i.size); c.getOutputBuffer(o)!!.apply { position(i.offset) }.get(b); send(b) }
                c.releaseOutputBuffer(o, false) }
        }
    }

    // ───────── the friend's side ─────────
    private val box = ArrayBlockingQueue<ByteArray>(64)
    @Volatile private var playing: Thread? = null
    /** True while the friend's media is heard here. */
    @Volatile var hearing = false; private set
    fun play(b: ByteArray) {
        if (b.size !in 2..4096) return
        while (!box.offer(b)) box.poll()
        synchronized(this) { if (playing?.isAlive != true) playing = Thread({ runCatching { speak() }.onFailure { ActLog.add("ROOM", "call · friend's media sound: ${it.javaClass.simpleName} ${it.message?.take(80)}") }; hearing = false }, "xc-media-in").also { it.start() } }
    }
    fun stop() { stopTaking(); playing?.interrupt(); box.clear() }

    fun decoder(): MediaCodec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
        configure(format().apply { setByteBuffer("csd-0", ByteBuffer.wrap(byteArrayOf(0x11, 0x90.toByte()))) }, null, null, 0); start() }   // AAC-LC, 48 kHz, stereo

    private fun speak() {
        val out = AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setBufferSizeInBytes(maxOf(AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT), FRAME * 5)).setTransferMode(AudioTrack.MODE_STREAM).build()
        val dec = decoder(); val i = MediaCodec.BufferInfo(); var t = 0L; var vol = 1f; var talkedAt = 0L
        try {
            // A small store first, so an uneven line isn't heard as gaps.
            var w = 0; while (box.size < 5 && w++ < 20) Thread.sleep(20)
            out.play(); hearing = true; ActLog.add("ROOM", "call · friend's media sound on")
            while (true) {
                val b = box.poll(5, TimeUnit.SECONDS) ?: break
                if (box.size > 24) repeat(box.size - 8) { box.poll() }   // too far behind: catches up with the picture
                val k = dec.dequeueInputBuffer(20_000); if (k >= 0) { dec.getInputBuffer(k)!!.apply { clear(); put(b) }; dec.queueInputBuffer(k, 0, b.size, t, 0); t += 21_333 }
                val now = System.currentTimeMillis(); if (Call.someoneTalks()) talkedAt = now
                val want = if (!Call.hearOn.value) 0f else if (Call.duckOn.value && now - talkedAt < 900) 0.25f else 1f
                vol = if (want < vol) maxOf(want, vol - 0.09f) else minOf(want, vol + 0.03f); out.setVolume(vol)
                while (true) { val o = dec.dequeueOutputBuffer(i, 0); if (o < 0) { if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) continue; break }
                    if (i.size > 0) out.write(dec.getOutputBuffer(o)!!.apply { position(i.offset); limit(i.offset + i.size) }, i.size, AudioTrack.WRITE_BLOCKING)
                    dec.releaseOutputBuffer(o, false) }
            }
        } catch (_: InterruptedException) {
        } finally { hearing = false; runCatching { out.stop() }; out.release(); runCatching { dec.stop() }; dec.release(); ActLog.add("ROOM", "call · friend's media sound off") }
    }
}
