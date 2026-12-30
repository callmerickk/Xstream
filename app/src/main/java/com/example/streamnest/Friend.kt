package com.example.streamnest

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/*
 * Aiden and June (0.9.78): who you talk to, how they answer (as they think, sentence by sentence) and what they remember.
 */
object Friend {
    /** June instead of Aiden: her name, face and voice everywhere. */
    fun june(texts: Map<String, String>? = Public.vm?.texts?.value) = texts?.get("friend") == "june"
    fun pick(vm: AppViewModel, june: Boolean) { vm.setText("friend", if (june) "june" else "aiden"); ActLog.add("AI", if (june) "June now" else "Aiden now") }

    // ── what they remember ──
    fun facts(vm: AppViewModel): List<String> = vm.store("friend_facts")?.let { runCatching { Api.json.decodeFromString<List<String>>(it) }.getOrNull() } ?: emptyList()
    fun remember(vm: AppViewModel, f: String) {
        val t = cleanSpoken(f).take(80); if (t.length < 4 || facts(vm).any { it.equals(t, true) }) return
        vm.storePut("friend_facts", Api.json.encodeToString((facts(vm) + t).takeLast(20)))
    }
    fun forget(vm: AppViewModel, f: String) = vm.storePut("friend_facts", Api.json.encodeToString(facts(vm) - f))

    // ── the hub: it keeps the keys, so none is needed in the app ──
    private const val HUB = "https://130-210-108-240.sslip.io/api/xconnect/friend/"
    @Volatile private var hubBack = 0L   // not asked before this time
    fun hub() = Cloud.user.value != null && System.currentTimeMillis() >= hubBack
    private val http by lazy { Api.http.newBuilder().connectTimeout(4, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).callTimeout(40, TimeUnit.SECONDS).build() }
    private fun rest(code: Int) { hubBack = System.currentTimeMillis() + when (code) { 404, 501 -> 30 * 60_000L; 429 -> 60_000L; else -> 5 * 60_000L } }

    /**
     * An answer that arrives piece by piece; [onText] gets everything so far. The hub first, then the key in Integrations.
     * null = neither could, the caller uses the old way.
     */
    suspend fun stream(vm: AppViewModel, system: String, history: List<Pair<String, String>>, user: String, onText: (String) -> Unit): String? = withContext(Dispatchers.IO) {
        val t0 = System.currentTimeMillis()
        fun kotlinx.serialization.json.JsonObjectBuilder.talk() = putJsonArray("messages") {
            addJsonObject { put("role", "system"); put("content", system) }
            history.forEach { (q, a) -> addJsonObject { put("role", "user"); put("content", q) }; addJsonObject { put("role", "assistant"); put("content", a) } }
            addJsonObject { put("role", "user"); put("content", user) }
        }
        suspend fun read(req: Request, who: String, piece: (JsonObject) -> String?): String? {
            val call = http.newCall(req); val out = StringBuilder(); var first = 0L
            val job = currentCoroutineContext()[kotlinx.coroutines.Job]?.invokeOnCompletion { call.cancel() }
            try {
                call.execute().use { r ->
                    if (!r.isSuccessful) { ActLog.add("AI", "$who: ${r.code}"); if (who == "hub") rest(r.code); return null }
                    val src = r.body?.source() ?: return null
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val line = src.readUtf8Line() ?: break
                        if (!line.startsWith("data:")) continue
                        val d = line.substring(5).trim(); if (d == "[DONE]") break
                        val o = runCatching { Api.json.parseToJsonElement(d).jsonObject }.getOrNull() ?: continue
                        if (o["error"] != null) { if (out.isEmpty()) return null; break }
                        val p = piece(o) ?: continue
                        if (first == 0L) first = System.currentTimeMillis() - t0
                        out.append(p); onText(out.toString())
                    }
                }
            } finally { job?.dispose() }
            ActLog.add("AI", "$who: first words after $first ms, all after ${System.currentTimeMillis() - t0} ms")
            return out.toString().takeIf { it.isNotBlank() }
        }
        val json = "application/json".toMediaType()
        if (hub()) try {
            val token = Cloud.token()
            if (token != null) read(Request.Builder().url(HUB + "chat").header("Authorization", "Bearer $token").post(buildJsonObject { talk(); put("max", 420) }.toString().toRequestBody(json)).build(), "hub") { it["t"]?.jsonPrimitive?.contentOrNull }?.let { return@withContext it }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { currentCoroutineContext().ensureActive(); rest(0); ActLog.add("AI", "hub: ${e.javaClass.simpleName}") }
        val p = vm.aiProvider(); val key = vm.aiKey(p)
        if (key.isEmpty() || !vm.aiReady()) return@withContext null
        try {
            val model = vm.aiModel(p)
            val body = buildJsonObject {
                put("model", model); put("temperature", 0.7); put("stream", true); put("max_tokens", 1200)
                if (p.id == "groq" && model.contains("gpt-oss")) put("reasoning_effort", "low")
                talk()
            }
            read(Request.Builder().url(p.url).header("Authorization", "Bearer $key").post(body.toString().toRequestBody(json)).build(), p.id) {
                it["choices"]?.jsonArray?.firstOrNull()?.jsonObject?.get("delta")?.jsonObject?.get("content")?.jsonPrimitive?.contentOrNull
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { currentCoroutineContext().ensureActive(); ActLog.add("AI", "${p.id}: ${e.javaClass.simpleName}"); null }
    }

    /** Hears with the hub (used when the phone has no speech service of its own). Stops by itself after a short silence. */
    @android.annotation.SuppressLint("MissingPermission")
    suspend fun hear(level: (Float) -> Unit): String? = withContext(Dispatchers.IO) {
        val token = (if (hub()) Cloud.token() else null) ?: return@withContext null
        val rate = 16_000; val size = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT).coerceAtLeast(3200)
        val rec = runCatching { AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size * 2) }.getOrNull()?.takeIf { it.state == AudioRecord.STATE_INITIALIZED } ?: return@withContext null
        val pcm = java.io.ByteArrayOutputStream()
        try {
            rec.startRecording(); val b = ShortArray(800); var spoke = 0; var quiet = 0; var floor = 400f; var n = 0
            while (n < 20 * 15) {   // 15 seconds at most, 50 ms at a time
                currentCoroutineContext().ensureActive()
                val k = rec.read(b, 0, b.size); if (k <= 0) break; n++
                var s = 0.0; for (i in 0 until k) { s += b[i] * b[i].toDouble(); pcm.write(b[i].toInt() and 0xFF); pcm.write((b[i].toInt() shr 8) and 0xFF) }
                val loud = kotlin.math.sqrt(s / k).toFloat(); level((loud / 4000f).coerceIn(0f, 1f))
                if (loud > floor * 2.6f + 220f) { spoke++; quiet = 0 } else { quiet++; floor = floor * 0.95f + loud * 0.05f }
                if (spoke > 5 && quiet > 14) break
                if (spoke <= 5 && n > 20 * 6) return@withContext ""
            }
        } finally { runCatching { rec.stop() }; rec.release(); level(0f) }
        val a = pcm.toByteArray(); val h = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        h.put("RIFF".toByteArray()).putInt(36 + a.size).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16).put("data".toByteArray()).putInt(a.size)
        runCatching {
            http.newCall(Request.Builder().url(HUB + "hear").header("Authorization", "Bearer $token").post((h.array() + a).toRequestBody("audio/wav".toMediaType())).build()).execute().use { r ->
                if (!r.isSuccessful) { rest(r.code); null } else Api.json.parseToJsonElement(r.body?.string().orEmpty()).jsonObject["text"]?.jsonPrimitive?.contentOrNull?.trim()
            }
        }.getOrNull()
    }

    // ── voices: Google's own names say nothing, these are known ──
    private val hers = listOf("ahp", "cxx", "ena", "enc", "iob", "iog", "sfg", "tpc", "tpf", "gba", "gbc", "gbg", "fis", "hia", "hic", "cfn", "female")
    private val his = listOf("end", "ene", "iol", "iom", "tpd", "rjs", "gbb", "gbd", "hid", "hie", "-male", "#male")
    /** The best voice of a man or a woman for [hindi] or English; null = this phone has none that is known. */
    fun voice(all: List<Voice>, hindi: Boolean, june: Boolean): Voice? {
        val marks = if (june) hers else his
        fun known(v: Voice) = v.name.lowercase().let { n -> marks.any { m -> n.contains("-x-$m") || n.contains("-$m-") || (m.length > 3 && n.contains(m)) } }
        val ok = all.filter { v -> known(v) && runCatching { v.features?.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) != true }.getOrDefault(true) }
        val order = compareBy<Voice>({ it.quality }, { if (it.isNetworkConnectionRequired) 0 else 1 }, { -it.latency })
        fun of(l: String, c: String?) = ok.filter { it.locale.language == l && (c == null || it.locale.country == c) }.maxWithOrNull(order)
        return if (hindi) of("hi", null) else of("en", "IN") ?: of("en", "US") ?: of("en", "GB") ?: of("en", null)
    }
}

/** The words as mouth shapes, each with the time it starts at (ms, at normal speed). */
internal class Visemes(text: String) {
    val at: IntArray; val shape: Array<String?>; val total: Int
    /** When letter [i] is said. */
    private val when_: IntArray
    init {
        val a = ArrayList<Int>(); val s = ArrayList<String?>(); val w = IntArray(text.length + 1); var t = 0
        text.forEachIndexed { i, ch ->
            val c = ch.lowercaseChar(); val two = text.substring(i, minOf(i + 2, text.length)).lowercase()
            val (v, l) = when {
                c in "mbpमबपभफ" -> "mbp" to 78
                c in "fvव" -> "fv" to 78
                c in "ouwqउऊओऔोौुू" -> "oh" to (if (c == 'w') 70 else 100)
                c in "aआअा" -> "ah" to 112
                c in "eiyइईएऐिीेै" -> (if (two == "ee" || two == "ea" || c == 'i') "grin" else "eh") to 92
                c in "szcjxसशजच" -> "grin" to 58
                c.isLetter() && c !in "h" -> "eh" to 58
                c == ',' -> "" to 170
                c in ".!?।…" -> "" to 260
                else -> null to (if (c == ' ') 34 else 20)
            }
            w[i] = t; a += t; s += v; t += l
        }
        w[text.length] = t; at = a.toIntArray(); shape = s.toTypedArray(); total = t; when_ = w
    }
    fun timeOf(i: Int) = when_[i.coerceIn(0, when_.size - 1)]
    fun mouth(t: Float): String { if (t < 0f || t > total) return ""; var i = at.binarySearch(t.toInt()).let { if (it < 0) -it - 2 else it }; while (i >= 0) { shape.getOrNull(i)?.let { return it }; i-- }; return "" }
}
