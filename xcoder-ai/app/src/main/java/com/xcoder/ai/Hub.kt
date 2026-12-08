package com.xcoder.ai

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** Saved login (hub address + owner key) and the developer PIN, encrypted with the Android Keystore. */
object Store {
    private var prefs: android.content.SharedPreferences? = null
    fun init(ctx: Context) {
        if (prefs != null) return
        prefs = runCatching {
            val key = MasterKey.Builder(ctx).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
            EncryptedSharedPreferences.create(ctx, "xcoder_secure", key,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV, EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
        }.getOrElse { ctx.getSharedPreferences("xcoder_fallback", Context.MODE_PRIVATE) }
    }
    var hubUrl: String
        get() = prefs?.getString("hub", "").orEmpty()
        set(v) { prefs?.edit()?.putString("hub", v)?.apply() }
    var ownerKey: String
        get() = prefs?.getString("key", "").orEmpty()
        set(v) { prefs?.edit()?.putString("key", v)?.apply() }
    val loggedIn get() = hubUrl.isNotBlank() && ownerKey.isNotBlank()
    fun hasPin() = !prefs?.getString("pin", null).isNullOrBlank()
    fun setPin(pin: String) { prefs?.edit()?.putString("pin", sha(pin))?.apply() }
    fun pinOk(pin: String) = prefs?.getString("pin", null) == sha(pin)
    private fun sha(s: String) = MessageDigest.getInstance("SHA-256").digest(("xcoder:" + s).toByteArray()).joinToString("") { "%02x".format(it) }
}

class HubError(msg: String) : Exception(msg)

data class ModelInfo(val id: Int, val name: String, val provider: String, val strength: Int, val health: String, val ms: Int?, val limitPct: Int)
data class KeyInfo(val id: Int, val provider: String, val alias: String, val masked: String, val host: String, val status: String, val usesToday: Int)

/** The hub's /api/app routes (owner key). */
object Hub {
    private val http = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(0, TimeUnit.SECONDS).build()
    private val JSONT = "application/json; charset=utf-8".toMediaType()
    private fun base() = Store.hubUrl.trim().trimEnd('/').let { if (it.startsWith("http")) it else "https://$it" }
    private fun req(path: String) = Request.Builder().url(base() + path).header("Authorization", "Bearer " + Store.ownerKey.trim())

    private suspend fun call(path: String, method: String = "GET", body: JSONObject? = null): JSONObject = withContext(Dispatchers.IO) {
        val b = req(path).apply {
            when (method) {
                "POST" -> post((body ?: JSONObject()).toString().toRequestBody(JSONT))
                "DELETE" -> delete()
                else -> get()
            }
        }.build()
        http.newCall(b).execute().use { r ->
            val text = r.body?.string().orEmpty()
            val j = runCatching { JSONObject(text) }.getOrElse { JSONObject() }
            if (r.code == 401) throw HubError("The owner key wasn't accepted.")
            if (!r.isSuccessful) throw HubError(j.optString("error").ifBlank { "Hub answered ${r.code}" })
            j
        }
    }

    suspend fun models(): List<ModelInfo> {
        val a = call("/api/app/models").optJSONArray("models") ?: JSONArray()
        return (0 until a.length()).map { a.getJSONObject(it) }.map {
            ModelInfo(it.optInt("id"), it.optString("name"), it.optString("providerLabel"), it.optInt("strength"), it.optString("health"),
                if (it.isNull("ms")) null else it.optInt("ms"), it.optInt("limitPct"))
        }
    }
    suspend fun stats() = call("/api/app/stats")
    suspend fun server() = call("/api/app/server")
    suspend fun keys(): List<KeyInfo> {
        val a = call("/api/app/keys").optJSONArray("keys") ?: JSONArray()
        return (0 until a.length()).map { a.getJSONObject(it) }.map {
            KeyInfo(it.optInt("id"), it.optString("providerLabel"), it.optString("alias"), it.optString("masked"), it.optString("host"),
                it.optString("status"), it.optInt("usesToday"))
        }
    }
    suspend fun detect(key: String, host: String) = call("/api/app/keys/detect", "POST", JSONObject().put("key", key).put("host", host)).optString("label")
    suspend fun addKey(key: String, host: String) = call("/api/app/keys", "POST", JSONObject().put("key", key).put("host", host))
    suspend fun reveal(id: Int) = call("/api/app/keys/$id/reveal", "POST").optString("key")
    suspend fun deleteKey(id: Int) { call("/api/app/keys/$id", "DELETE") }

    /** Streams one answer. Events: model(name), note(text), text(delta), reset, done. */
    suspend fun chat(messages: List<Pair<String, String>>, mode: String, modelId: Int?, on: (String, String) -> Unit) = withContext(Dispatchers.IO) {
        val msgs = JSONArray().apply { messages.forEach { (r, c) -> put(JSONObject().put("role", r).put("content", c)) } }
        val body = JSONObject().put("messages", msgs).put("mode", mode).apply { if (modelId != null) put("modelId", modelId) }
        val r = http.newCall(req("/api/app/chat").post(body.toString().toRequestBody(JSONT)).build()).execute()
        r.use {
            if (it.code == 401) throw HubError("The owner key wasn't accepted.")
            if (!it.isSuccessful) throw HubError("Hub answered ${it.code}")
            val src = it.body?.source() ?: return@use
            while (true) {
                val line = src.readUtf8Line() ?: break
                if (!line.startsWith("data:")) continue
                val j = runCatching { JSONObject(line.removePrefix("data:").trim()) }.getOrNull() ?: continue
                when {
                    j.has("model") -> on("model", j.getJSONObject("model").optString("name"))
                    j.has("note") -> on("note", j.optString("note"))
                    j.has("t") -> on("text", j.optString("t"))
                    j.optBoolean("reset") -> on("reset", "")
                    j.optBoolean("done") -> { on("done", ""); break }
                }
            }
        }
    }
}
