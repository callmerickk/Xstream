package com.example.streamnest.xconnect

import com.example.streamnest.xc.XcProtocol
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.UUID

/*
 * Xconnect X3: an ON-PHONE stand-in for the hub's message relay and prekey directory. Main Claude's hub relay isn't
 * live yet (the hub has only /api/xconnect/turn, and its deploys are stuck), so this build keeps the relay on the phone:
 * it holds the same things the hub will (public prekeys, sealed messages until delivered, sealed files) and talks to
 * the screens through the same XcRelayApi. Nothing leaves the phone. The only account it can reach is the test contact
 * ([XcTestContact]), a second identity with its own keys that lives on this phone. When the hub relay lands, Xc.relay
 * and the directory point at it and this file goes.
 */
class XcLocalHub(root: File) : XcKeyDirectory {
    private val dir = File(root, "hub").apply { mkdirs() }
    private val files = File(dir, "files").apply { mkdirs() }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val boxes = HashMap<String, Box>()

    /** One account's inbox: sealed messages wait here until its phone is listening. */
    private inner class Box(val uid: String) {
        val flow = MutableSharedFlow<XcEvent>(extraBufferCapacity = 256)
        val pending = ArrayList<Pair<XcEvent, String?>>()   // event, relay id to confirm as delivered to its sender
        val events: Flow<XcEvent> = flow.onSubscription {
            val waiting = synchronized(pending) { pending.toList().also { pending.clear() } }
            waiting.forEach { (e, id) -> emit(e); if (id != null && e is XcEvent.Message) delivered(e.from, id) }
        }
        fun deliver(e: XcEvent, relayId: String?, from: String?) {
            if (flow.subscriptionCount.value > 0 && flow.tryEmit(e)) { if (relayId != null && from != null) delivered(from, relayId) }
            else synchronized(pending) { pending += e to relayId }
        }
    }

    private fun box(uid: String) = synchronized(boxes) { boxes.getOrPut(uid) { Box(uid) } }

    /** The hub tells the sender its message reached the other phone (grey ✓✓). */
    private fun delivered(sender: String, relayId: String) {
        scope.launch { delay(250); box(sender).deliver(XcEvent.Receipt(relayId, read = false), null, null) }
    }

    /** The relay as one account's phone sees it. */
    fun relayFor(uid: String): XcRelayApi = object : XcRelayApi {
        override suspend fun send(to: String, type: String, sealed: ByteArray): String {
            val id = UUID.randomUUID().toString()
            box(to).deliver(XcEvent.Message(uid, id, type, sealed, System.currentTimeMillis()), if (type == "msg") id else null, uid)
            return id
        }
        override fun events(): Flow<XcEvent> = box(uid).events
        override suspend fun upload(sealedFile: File): String = withContext(Dispatchers.IO) {
            val id = UUID.randomUUID().toString()
            sealedFile.copyTo(File(files, id), overwrite = true)
            id
        }
        override suspend fun download(id: String, out: File) = withContext(Dispatchers.IO) {
            require(id.matches(Regex("[0-9a-f-]{36}"))) { "bad file id" }
            File(files, id).copyTo(out, overwrite = true); Unit
        }
    }

    // ───────── prekey directory (public keys only) ─────────

    private fun keyFile(uid: String) = File(dir, "keys-" + MessageDigest.getInstance("SHA-256").digest(uid.toByteArray()).joinToString("") { "%02x".format(it) }.take(32))

    override suspend fun publish(uid: String, keys: XcPublishedKeys) = withContext(Dispatchers.IO) {
        synchronized(this@XcLocalHub) { write(uid, keys) }
    }

    override suspend fun fetch(uid: String): XcProtocol.Bundle? = withContext(Dispatchers.IO) {
        synchronized(this@XcLocalHub) {
            val k = read(uid) ?: return@synchronized null
            val opk = k.opks.firstOrNull()
            if (opk != null) write(uid, XcPublishedKeys(k.identitySign, k.identityDh, k.identitySig, k.spkId, k.spk, k.spkSig, k.opks.drop(1)))
            XcProtocol.Bundle(k.identitySign, k.identityDh, k.identitySig, k.spkId, k.spk, k.spkSig, opk?.first ?: -1, opk?.second ?: ByteArray(0))
        }
    }

    override suspend fun oneTimeLeft(uid: String): Int = withContext(Dispatchers.IO) { synchronized(this@XcLocalHub) { read(uid)?.opks?.size ?: 0 } }

    private fun write(uid: String, k: XcPublishedKeys) {
        val b = ByteArrayOutputStream(); val o = DataOutputStream(b)
        o.writeByte(1)
        for (x in listOf(k.identitySign, k.identityDh, k.identitySig)) { o.writeInt(x.size); o.write(x) }
        o.writeInt(k.spkId); o.writeInt(k.spk.size); o.write(k.spk); o.writeInt(k.spkSig.size); o.write(k.spkSig)
        o.writeInt(k.opks.size); k.opks.forEach { (id, pub) -> o.writeInt(id); o.writeInt(pub.size); o.write(pub) }
        o.flush()
        val f = keyFile(uid); val t = File(f.path + ".tmp")
        t.writeBytes(b.toByteArray()); if (!t.renameTo(f)) { f.delete(); t.renameTo(f) }
    }

    private fun read(uid: String): XcPublishedKeys? {
        val f = keyFile(uid); if (!f.exists()) return null
        return runCatching {
            val i = DataInputStream(ByteArrayInputStream(f.readBytes())); i.readByte()
            fun bytes() = ByteArray(i.readInt()).also { i.readFully(it) }
            val s = bytes(); val d = bytes(); val sig = bytes()
            val spkId = i.readInt(); val spk = bytes(); val spkSig = bytes()
            val n = i.readInt()
            XcPublishedKeys(s, d, sig, spkId, spk, spkSig, List(n) { i.readInt() to bytes() })
        }.getOrNull()
    }
}
