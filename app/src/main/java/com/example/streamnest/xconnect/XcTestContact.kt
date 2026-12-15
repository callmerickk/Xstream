package com.example.streamnest.xconnect

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.util.UUID

/*
 * Xconnect X3: the test contact. Until the hub relay is live, nobody else can be reached, so this second account lives
 * on the phone with its OWN identity, prekeys and sessions (its own vault folder). Everything you send it really is
 * sealed with your keys, carried by the relay as sealed bytes, and opened with ITS keys; it answers the same way.
 * It reads your message, types, and answers; a photo or voice note comes back re-sealed with a new file key.
 */
class XcTestContact(
    private val crypto: XcRealCrypto,
    private val relay: XcRelayApi,
    private val work: File,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val sendLock = Mutex()
    private var started = false

    fun start() {
        if (started) return
        started = true
        work.mkdirs()
        scope.launch {
            crypto.ensure()
            relay.events().collect { e ->
                if (e !is XcEvent.Message) return@collect
                // Opened here, in arrival order; read receipts, typing and reactions need nothing more.
                val j = runCatching { Json.parseToJsonElement(String(crypto.open(e.from, e.sealed))).jsonObject }
                    .getOrElse { XcRealStore.logger("Xconnect test contact couldn't open a message: ${it.message}"); return@collect }
                if (e.type == "msg") scope.launch { runCatching { answer(e.from, j) }.onFailure { XcRealStore.logger("Xconnect test contact: ${it.message}") } }
            }
        }
    }

    private suspend fun send(to: String, type: String, j: JsonObject) = sendLock.withLock { relay.send(to, type, crypto.seal(to, j.toString().toByteArray())) }

    private suspend fun answer(from: String, j: JsonObject) {
        val id = (j["id"] as? JsonPrimitive)?.content ?: return
        val text = (j["text"] as? JsonPrimitive)?.content.orEmpty()
        val file = j["file"] as? JsonObject
        delay(700)
        send(from, "read", buildJsonObject { put("t", "read"); put("ids", buildJsonArray { add(JsonPrimitive(id)) }) })
        delay(500)
        send(from, "typing", buildJsonObject { put("t", "typing"); put("on", true) })
        delay(1_400)
        val reply = buildJsonObject { put("id", id); put("who", "You"); put("what", if (file != null) "📎 ${(file["kind"] as? JsonPrimitive)?.content ?: "file"}" else text.take(80)) }
        val myId = UUID.randomUUID().toString()
        val out = if (file != null) {
            val back = runCatching { echoFile(file) }.getOrNull()
            buildJsonObject {
                put("t", "msg"); put("id", myId); put("reply", reply)
                if (back != null) {
                    put("text", "Opened it with my own keys. Here it is back, sealed again with a new file key.")
                    put("file", back)
                } else put("text", "I got it, but the file couldn't be opened on my side.")
            }
        } else buildJsonObject {
            put("t", "msg"); put("id", myId); put("reply", reply)
            put("text", "Got it, opened with my own keys: “${text.take(200)}”. This answer was sealed with the Double Ratchet on my side.")
        }
        send(from, "msg", out)
    }

    /** Downloads your sealed file, opens it, seals it again with a fresh key and uploads it: what a real phone would send back. */
    private suspend fun echoFile(f: JsonObject): JsonObject = withContext(Dispatchers.IO) {
        val fid = (f["id"] as? JsonPrimitive)?.content ?: error("no file id")
        val key = XcRealStore.unhex((f["k"] as? JsonPrimitive)?.content ?: error("no key"))
        val sealed = File(work, "in-${UUID.randomUUID()}"); val plain = File(work, "plain-${UUID.randomUUID()}"); val again = File(work, "out-${UUID.randomUUID()}")
        try {
            relay.download(fid, sealed)
            sealed.inputStream().use { i -> plain.outputStream().use { o -> crypto.openFile(FileKey(fid, key), i, o) } }
            val k2 = plain.inputStream().use { i -> again.outputStream().use { o -> crypto.sealFile(i, o) } }
            val up = relay.upload(again)
            JsonObject(f + mapOf("id" to JsonPrimitive(up), "k" to JsonPrimitive(XcRealStore.hex(k2.bytes))))
        } finally { sealed.delete(); plain.delete(); again.delete() }
    }

    companion object {
        const val UID = "xc-test-contact"
        const val NAME = "Test contact"
    }
}
