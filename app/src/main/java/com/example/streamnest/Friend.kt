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

    // ── who answers: Groq directly (the key in Integrations), then our server, then another provider ──
    // 0.9.79: the server was asked only at its own address, which some phone networks can't reach. The short address goes first.
    private val HUBS = listOf(XcHub.INVITE + "/api/xc/friend/", XcHub.URL + "/api/xconnect/friend/")
    @Volatile private var way = 0
    @Volatile private var hubBack = 0L   // not asked before this time
    fun hub() = Cloud.user.value != null && System.currentTimeMillis() >= hubBack
    private val groq get() = AiProviders.first { it.id == "groq" }
    private fun groqKey(vm: AppViewModel) = if (isOn(vm.texts.value["aiOn"] ?: "yes")) vm.aiKey(groq) else ""
    fun ready(vm: AppViewModel) = groqKey(vm).isNotEmpty() || hub() || vm.aiReady()
    /** Groq counts its free limit for each model: a used up one rests, the next one answers. */
    private val rest = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private fun awake(m: String) = System.currentTimeMillis() >= (rest[m] ?: 0L)
    /** Why nobody answered: "net", "limit", "key" or "". */
    @Volatile var why = ""; private set
    private val http by lazy { Api.http.newBuilder().connectTimeout(4, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).callTimeout(40, TimeUnit.SECONDS).build() }
    private fun hubRests(code: Int) { hubBack = System.currentTimeMillis() + when (code) { 404, 501 -> 30 * 60_000L; 429, 503 -> 60_000L; else -> 2 * 60_000L } }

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
        /** The text, or null; [refused] hears the answer's code when it is not 200. */
        suspend fun read(req: Request, who: String, refused: (okhttp3.Response) -> Unit, piece: (JsonObject) -> String?): String? {
            val call = http.newCall(req); val out = StringBuilder(); var first = 0L
            val job = currentCoroutineContext()[kotlinx.coroutines.Job]?.invokeOnCompletion { call.cancel() }
            try {
                call.execute().use { r ->
                    if (!r.isSuccessful) { ActLog.add("AI", "$who: ${r.code}"); refused(r); return null }
                    val src = r.body?.source() ?: return null
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val line = src.readUtf8Line() ?: break
                        if (!line.startsWith("data:")) continue
                        val d = line.substring(5).trim(); if (d == "[DONE]") break
                        val o = runCatching { Api.json.parseToJsonElement(d).jsonObject }.getOrNull() ?: continue
                        if (o["error"] != null) { ActLog.add("AI", "$who: stopped in the middle"); if (out.isEmpty()) return null; break }
                        val p = piece(o) ?: continue
                        if (first == 0L) first = System.currentTimeMillis() - t0
                        out.append(p); onText(out.toString())
                    }
                }
            } finally { job?.dispose() }
            ActLog.add("AI", "$who: first words after $first ms, all after ${System.currentTimeMillis() - t0} ms")
            return out.toString().takeIf { it.isNotBlank() }
        }
        val json = "application/json".toMediaType(); why = ""
        fun failed(who: String, e: Exception) { if (why.isEmpty()) why = "net"; ActLog.add("AI", "$who: ${e.javaClass.simpleName}") }
        suspend fun provider(p: AiProvider, key: String, model: String): String? = try {
            val body = buildJsonObject {
                put("model", model); put("temperature", 0.85); put("stream", true); put("max_tokens", 900)
                if (p.id == "groq" && model.contains("gpt-oss")) put("reasoning_effort", "low")
                talk()
            }
            read(Request.Builder().url(p.url).header("Authorization", "Bearer $key").post(body.toString().toRequestBody(json)).build(), if (p.id == "groq") "groq ${model.substringAfterLast('/')}" else p.id, { r ->
                why = when (r.code) { 429 -> "limit"; 401, 403 -> "key"; else -> why }
                val wait = r.header("retry-after")?.toDoubleOrNull()?.times(1000)?.toLong() ?: 60_000L
                rest[model] = System.currentTimeMillis() + when (r.code) { 429 -> wait.coerceIn(2_000L, 6 * 3600_000L); 401, 403 -> 10 * 60_000L; 400, 404 -> 30 * 60_000L; else -> 20_000L }
            }) { it["choices"]?.jsonArray?.firstOrNull()?.jsonObject?.get("delta")?.jsonObject?.get("content")?.jsonPrimitive?.contentOrNull }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { currentCoroutineContext().ensureActive(); failed(p.id, e); null }

        // 1. Groq itself: the shortest way.
        val gk = groqKey(vm)
        if (gk.isNotEmpty()) for (m in listOf(vm.aiModel(groq), "openai/gpt-oss-120b", "openai/gpt-oss-20b").distinct()) {
            if (!awake(m)) continue
            provider(groq, gk, m)?.let { return@withContext it }
            if (why == "net" || why == "key") break
        }
        // 2. Our server, with its own Groq accounts.
        if (hub()) {
            val token = Cloud.token()
            if (token == null) ActLog.add("AI", "hub: no sign-in") else for (k in 0..1) {
                val n = (way + k) % 2; var code = 0
                val got = try {
                    read(Request.Builder().url(HUBS[n] + "chat").header("Authorization", "Bearer $token").post(buildJsonObject { talk(); put("max", 420) }.toString().toRequestBody(json)).build(), if (n == 0) "hub" else "hub (own address)", { code = it.code }) { it["t"]?.jsonPrimitive?.contentOrNull }
                } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { currentCoroutineContext().ensureActive(); failed("hub", e); null }
                if (got != null) { way = n; return@withContext got }
                if (code == 429 || code == 503) { why = "limit"; hubRests(code); break }
                if (k == 1) hubRests(code)
            }
        }
        // 3. Another provider you chose in Integrations.
        val p = vm.aiProvider(); val key = vm.aiKey(p)
        if (p.id == "groq" || key.isEmpty() || !vm.aiReady()) null else provider(p, key, vm.aiModel(p))
    }

    // ── hearing ──
    fun hears(vm: AppViewModel) = (groqKey(vm).isNotEmpty() && awake(EAR)) || hub()
    private const val EAR = "whisper-large-v3-turbo"

    /**
     * Records you until a short silence (or until [done] says you tapped) and writes down what you said.
     * "" = nothing was said, null = this way doesn't work now (the phone's own recogniser is used then).
     */
    @android.annotation.SuppressLint("MissingPermission")
    suspend fun hear(vm: AppViewModel, done: () -> Boolean, heard: () -> Unit, level: (Float) -> Unit): String? = withContext(Dispatchers.IO) {
        val rate = 16_000; val size = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT).coerceAtLeast(3200)
        val rec = runCatching { AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size * 2) }.getOrNull()?.takeIf { it.state == AudioRecord.STATE_INITIALIZED } ?: run { ActLog.add("AI", "ear: the mic did not open"); return@withContext null }
        val pcm = java.io.ByteArrayOutputStream()
        try {
            rec.startRecording(); val b = ShortArray(800); var spoke = 0; var quiet = 0; var floor = 400f; var n = 0; var none = 0
            while (n < 20 * 15) {   // 15 seconds at most, 50 ms at a time
                currentCoroutineContext().ensureActive()
                val k = rec.read(b, 0, b.size); if (k <= 0) { ActLog.add("AI", "ear: the mic gave nothing ($k)"); return@withContext null }; n++; if (SurfTest.voiceIn && n in 8..40) for (z in 0 until k) b[z] = (9000 * kotlin.math.sin(z * 0.3)).toInt().toShort(); if (SurfTest.voiceIn && n !in 8..40) for (z in 0 until k) b[z] = (z % 9).toShort(); if (done()) break
                var s = 0.0; for (i in 0 until k) { s += b[i] * b[i].toDouble(); pcm.write(b[i].toInt() and 0xFF); pcm.write((b[i].toInt() shr 8) and 0xFF) }
                val loud = kotlin.math.sqrt(s / k).toFloat(); level((loud / 4000f).coerceIn(0f, 1f))
                if (loud > floor * 2.6f + 220f) { spoke++; quiet = 0 } else { quiet++; floor = floor * 0.95f + loud * 0.05f }
                if (loud < 1f) { if (++none == 30) { ActLog.add("AI", "ear: only silence from the mic, another app may hold it"); return@withContext null } } else none = 0
                if (spoke > 5 && quiet > 14) break
                if (spoke <= 5 && n > 20 * 6) return@withContext ""
            }
        } finally { runCatching { rec.stop() }; rec.release(); level(0f) }
        heard()
        val a = pcm.toByteArray(); if (a.size < 8_000) return@withContext ""
        val h = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        h.put("RIFF".toByteArray()).putInt(36 + a.size).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16).put("data".toByteArray()).putInt(a.size)
        val wav = h.array() + a; val t0 = System.currentTimeMillis()
        suspend fun ask(who: String, req: Request, refused: (Int) -> Unit): String? = try {
            http.newCall(req).execute().use { r ->
                if (!r.isSuccessful) { ActLog.add("AI", "ear $who: ${r.code}"); refused(r.code); null }
                else Api.json.parseToJsonElement(r.body?.string().orEmpty()).jsonObject["text"]?.jsonPrimitive?.contentOrNull?.trim()?.also { ActLog.add("AI", "ear $who: ${it.length} letters after ${System.currentTimeMillis() - t0} ms") }
            }
        } catch (e: Exception) { currentCoroutineContext().ensureActive(); ActLog.add("AI", "ear $who: ${e.javaClass.simpleName}"); null }
        val gk = groqKey(vm)
        if (gk.isNotEmpty() && awake(EAR)) ask("groq", Request.Builder().url("http://10.0.2.2:8077/transcriptions").header("Authorization", "Bearer $gk").post(
            okhttp3.MultipartBody.Builder().setType(okhttp3.MultipartBody.FORM).addFormDataPart("model", EAR).addFormDataPart("temperature", "0").addFormDataPart("file", "a.wav", wav.toRequestBody("audio/wav".toMediaType())).build()).build()) { rest[EAR] = System.currentTimeMillis() + if (it == 429) 60_000L else 10 * 60_000L }?.let { return@withContext it }
        val token = (if (hub()) Cloud.token() else null) ?: return@withContext null
        for (k in 0..1) { val n = (way + k) % 2; var code = 0
            ask("hub", Request.Builder().url(HUBS[n] + "hear").header("Authorization", "Bearer $token").post(wav.toRequestBody("audio/wav".toMediaType())).build()) { code = it }?.let { way = n; return@withContext it }
            if (code == 429 || code == 503) break }
        null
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
    /** The letter that is being said at [t]. */
    fun letterAt(t: Float): Float { if (at.isEmpty()) return 0f; val i = at.binarySearch(t.toInt()).let { if (it < 0) -it - 2 else it }.coerceIn(0, at.size - 1); val a = at[i]; val b = if (i + 1 < at.size) at[i + 1] else total; return i + ((t - a) / (b - a).coerceAtLeast(1)).coerceIn(0f, 1f) }
    /** The voice can be slower than the estimate: the mouth goes on with the last words until the voice really stops. */
    fun mouth(t0: Float): String { if (t0 < 0f || total < 200) return ""; val back = minOf(1_500, total - 60); val t = if (t0 < total - 300) t0 else (total - 300 - back) + ((t0 - (total - 300 - back)) % back).let { if (it < 0) 0f else it }; var i = at.binarySearch(t.toInt()).let { if (it < 0) -it - 2 else it }; while (i >= 0) { shape.getOrNull(i)?.let { return it }; i-- }; return "" }
}
