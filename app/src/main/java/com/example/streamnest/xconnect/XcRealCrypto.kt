package com.example.streamnest.xconnect

import android.content.Context
import com.example.streamnest.xc.XcPrims
import com.example.streamnest.xc.XcProtocol
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.UUID

/*
 * Xconnect X3 (duet-xconnect.md): the real XcCrypto. It keeps the keys and the sessions; every bit of cryptography is
 * main Claude's core (xc/XcProtocol.java: X3DH, Double Ratchet, sender keys, chunked AES-GCM files, safety numbers) on
 * Google Tink's X25519 / Ed25519 (xc/XcTinkPrims.java). Nothing here is home-made crypto: this file only decides which
 * key goes where, and keeps them in [XcBlobs] (on the phone: XcVault, files wrapped by an Android Keystore key).
 *
 * Wire format of a sealed 1:1 message (what the relay carries):
 *   1 | signPub(32) | dhPub(32) | ephemeral(32) | spkId(4) | opkId(4) | ratchet message   (until they have answered)
 *   2 | ratchet message                                                                      (after that)
 * The ratchet message is XcProtocol.Session.encrypt's output (header 40 bytes + AES-GCM body).
 */

/** Named byte blobs kept for one identity. On the phone: [XcVault] (Keystore-wrapped files). */
interface XcBlobs {
    fun read(name: String): ByteArray?
    fun write(name: String, bytes: ByteArray)
    fun delete(name: String)
}

/** What a phone publishes so others can start a chat with it while it is offline. One-time prekeys are handed out once. */
class XcPublishedKeys(
    val identitySign: ByteArray, val identityDh: ByteArray, val identitySig: ByteArray,
    val spkId: Int, val spk: ByteArray, val spkSig: ByteArray,
    val opks: List<Pair<Int, ByteArray>>,
)

/** The prekey directory (main Claude's hub when it lands; [XcLocalHub] on the phone until then). */
interface XcKeyDirectory {
    suspend fun publish(uid: String, keys: XcPublishedKeys)
    /** Their bundle with one one-time prekey taken off the pile (opkId = -1 when none is left); null = unknown uid. */
    suspend fun fetch(uid: String): XcProtocol.Bundle?
    suspend fun oneTimeLeft(uid: String): Int
}

class XcRealCrypto(
    private val blobs: XcBlobs,
    private val p: XcPrims,
    val uid: String,
    private val dir: XcKeyDirectory,
) : XcCryptoApi {
    private val lock = Mutex()
    private var me: XcProtocol.Identity? = null
    private var spk: XcProtocol.PreKey? = null
    private var opks: MutableMap<Int, XcProtocol.PreKey> = LinkedHashMap()
    private var nextOpkId = 1
    private val safety = HashMap<String, String>()
    private val _identityChanged = MutableSharedFlow<String>(extraBufferCapacity = 16)
    /** A peer's identity key changed (their safety number is new): the store shows it in the chat. */
    val identityChanged: SharedFlow<String> = _identityChanged.asSharedFlow()

    private class Rec(
        var session: XcProtocol.Session,
        /** The X3DH header we still put on every message, until they have answered (then null). */
        var pre: ByteArray?,
        /** The starter's ephemeral key, on the answering side: a repeated first message reuses this session. */
        var baseEph: ByteArray?,
    )

    override suspend fun ensureIdentity(ctx: Context) = ensure()

    /** Keys made on first run (identity, signed prekey, 20 one-time prekeys), then published to the directory. */
    suspend fun ensure() = lock.withLock { withContext(Dispatchers.Default) { loadOrCreate() } }

    private suspend fun loadOrCreate() {
        if (me != null) return
        val idBytes = blobs.read("identity")
        if (idBytes != null) {
            val i = DataInputStream(ByteArrayInputStream(idBytes))
            i.readByte()
            me = XcProtocol.Identity(rb(i)!!, rb(i)!!, rb(i)!!, rb(i)!!)
            spk = XcProtocol.PreKey(i.readInt(), rb(i)!!, rb(i)!!)
            nextOpkId = i.readInt()
            val n = i.readInt()
            opks = LinkedHashMap<Int, XcProtocol.PreKey>().also { m -> repeat(n) { val k = XcProtocol.PreKey(i.readInt(), rb(i)!!, rb(i)!!); m[k.id] = k } }
        } else {
            me = XcProtocol.Identity.create(p)
            spk = XcProtocol.PreKey.create(p, 1)
            opks = LinkedHashMap()
            repeat(20) { val k = XcProtocol.PreKey.create(p, nextOpkId++); opks[k.id] = k }
            saveKeys()
        }
        publish()
    }

    private fun saveKeys() {
        val b = ByteArrayOutputStream(); val o = DataOutputStream(b)
        val id = me!!; val s = spk!!
        o.writeByte(1)
        for (x in listOf(id.signPriv, id.signPub, id.dhPriv, id.dhPub)) wb(o, x)
        o.writeInt(s.id); wb(o, s.priv); wb(o, s.pub)
        o.writeInt(nextOpkId)
        o.writeInt(opks.size)
        opks.values.forEach { k -> o.writeInt(k.id); wb(o, k.priv); wb(o, k.pub) }
        o.flush(); blobs.write("identity", b.toByteArray())
    }

    private suspend fun publish() {
        val id = me!!; val s = spk!!
        val b = XcProtocol.Bundle.of(p, id, s, null)
        dir.publish(uid, XcPublishedKeys(id.signPub, id.dhPub, b.identitySig, s.id, s.pub, b.spkSig, opks.values.map { it.id to it.pub }))
    }

    /** Keeps at least 5 one-time prekeys in the directory. */
    private suspend fun topUp() {
        if (opks.size >= 5 && runCatching { dir.oneTimeLeft(uid) }.getOrDefault(5) >= 5) return
        repeat(20 - opks.size.coerceAtMost(20)) { val k = XcProtocol.PreKey.create(p, nextOpkId++); opks[k.id] = k }
        saveKeys(); publish()
    }

    // ───────── 1:1 ─────────

    override suspend fun seal(to: String, plain: ByteArray): ByteArray = lock.withLock {
        withContext(Dispatchers.Default) {
            loadOrCreate()
            val id = me!!
            val rec = loadRec(to) ?: run {
                val bundle = dir.fetch(to) ?: throw IllegalStateException("$to has no Xconnect keys yet")
                val start = XcProtocol.x3dhStart(p, id, bundle)   // checks the bundle's signatures
                noteIdentity(to, XcProtocol.concat(bundle.identitySign, bundle.identityDh))
                val pre = XcProtocol.concat(id.signPub, id.dhPub, start.ephemeralPub, int4(start.spkId), int4(start.opkId))
                Rec(XcProtocol.Session.starter(p, start.sk, start.ad, bundle.spk), pre, null)
            }
            val body = rec.session.encrypt(p, plain)
            saveRec(to, rec)
            val pre = rec.pre
            if (pre != null) XcProtocol.concat(byteArrayOf(1), pre, body) else XcProtocol.concat(byteArrayOf(2), body)
        }
    }

    override suspend fun open(from: String, sealed: ByteArray): ByteArray = lock.withLock {
        withContext(Dispatchers.Default) {
            loadOrCreate()
            val id = me!!
            require(sealed.isNotEmpty()) { "empty message" }
            when (sealed[0].toInt()) {
                1 -> {
                    require(sealed.size > 1 + 104) { "first message too short" }
                    var o = 1
                    fun take(n: Int) = sealed.copyOfRange(o, o + n).also { o += n }
                    val theirSign = take(32); val theirDh = take(32); val eph = take(32)
                    val spkId = readInt(take(4)); val opkId = readInt(take(4))
                    val body = sealed.copyOfRange(o, sealed.size)
                    val old = loadRec(from)
                    if (old != null && old.baseEph?.contentEquals(eph) == true) {
                        // They sent more before hearing back from us: same session.
                        val plain = old.session.decrypt(p, body); saveRec(from, old); return@withContext plain
                    }
                    val s = spk!!
                    if (spkId != s.id) throw SecurityException("that signed prekey is gone")
                    val opk = if (opkId >= 0) opks[opkId] ?: throw SecurityException("that one-time prekey was used already") else null
                    val sk = XcProtocol.x3dhAnswer(p, id, s, opk, theirDh, eph)
                    val ad = XcProtocol.concat(theirSign, theirDh, id.signPub, id.dhPub)
                    val session = XcProtocol.Session.answerer(sk, ad, s)
                    val plain = session.decrypt(p, body)   // a forged first message fails here and changes nothing
                    if (opk != null) { opks.remove(opk.id); saveKeys() }
                    noteIdentity(from, XcProtocol.concat(theirSign, theirDh))
                    saveRec(from, Rec(session, null, eph))
                    topUp()
                    plain
                }
                2 -> {
                    val rec = loadRec(from) ?: throw SecurityException("no session with $from")
                    val plain = rec.session.decrypt(p, sealed.copyOfRange(1, sealed.size))
                    rec.pre = null   // they have the session: plain messages from now on
                    saveRec(from, rec)
                    plain
                }
                else -> throw SecurityException("unknown message kind ${sealed[0]}")
            }
        }
    }

    private fun recName(peer: String) = "s-" + h(peer)

    private fun loadRec(peer: String): Rec? {
        val b = blobs.read(recName(peer)) ?: return null
        return runCatching {
            val i = DataInputStream(ByteArrayInputStream(b)); i.readByte()
            Rec(XcProtocol.Session.load(rb(i)!!), rb(i), rb(i))
        }.getOrNull()
    }

    private fun saveRec(peer: String, r: Rec) {
        val b = ByteArrayOutputStream(); val o = DataOutputStream(b)
        o.writeByte(1); wb(o, r.session.save()); wb(o, r.pre); wb(o, r.baseEph); o.flush()
        blobs.write(recName(peer), b.toByteArray())
    }

    /** Remembers their identity key (for the safety number); a different one from before is reported. */
    private fun noteIdentity(peer: String, pub: ByteArray) {
        val name = "id-" + h(peer)
        val old = blobs.read(name)
        if (old != null && old.contentEquals(pub)) return
        blobs.write(name, pub)
        synchronized(safety) { safety.remove(peer) }
        if (old != null) _identityChanged.tryEmit(peer)
    }

    // ───────── groups (sender keys; X5 builds the group chats on these) ─────────

    private fun skName(groupId: String, from: String) = "g-" + h("$groupId\u0000$from")

    private fun loadSk(name: String): XcProtocol.SenderKey? = blobs.read(name)?.let { b ->
        val i = DataInputStream(ByteArrayInputStream(b)); i.readByte()
        XcProtocol.SenderKey().apply { iteration = i.readInt(); chain = rb(i); signPub = rb(i); signPriv = rb(i) }
    }

    private fun saveSk(name: String, k: XcProtocol.SenderKey) {
        val b = ByteArrayOutputStream(); val o = DataOutputStream(b)
        o.writeByte(1); o.writeInt(k.iteration); wb(o, k.chain); wb(o, k.signPub); wb(o, k.signPriv); o.flush()
        blobs.write(name, b.toByteArray())
    }

    private suspend fun ownSenderKey(groupId: String): XcProtocol.SenderKey {
        val name = skName(groupId, uid)
        return loadSk(name) ?: XcProtocol.SenderKey.create(p).also { saveSk(name, it) }
    }

    /** What the group's members need to read your group messages; send it to each of them with [seal]. */
    suspend fun senderKeyDistribution(groupId: String): ByteArray = lock.withLock { withContext(Dispatchers.Default) { ownSenderKey(groupId).distribution() } }

    /** A member's sender key, after [open] of the message that carried it. */
    suspend fun acceptSenderKey(groupId: String, from: String, distribution: ByteArray) = lock.withLock {
        withContext(Dispatchers.Default) { saveSk(skName(groupId, from), XcProtocol.SenderKey.fromDistribution(distribution)) }
    }

    override suspend fun sealGroup(groupId: String, plain: ByteArray): ByteArray = lock.withLock {
        withContext(Dispatchers.Default) {
            val k = ownSenderKey(groupId)
            k.encrypt(p, groupId.toByteArray(), plain).also { saveSk(skName(groupId, uid), k) }
        }
    }

    override suspend fun openGroup(groupId: String, from: String, sealed: ByteArray): ByteArray = lock.withLock {
        withContext(Dispatchers.Default) {
            val name = skName(groupId, from)
            val k = loadSk(name) ?: throw SecurityException("no sender key from $from in this group yet")
            k.decrypt(p, groupId.toByteArray(), sealed).also { saveSk(name, k) }
        }
    }

    // ───────── files ─────────

    override suspend fun sealFile(input: InputStream, out: OutputStream): FileKey = withContext(Dispatchers.IO) {
        FileKey(UUID.randomUUID().toString(), XcProtocol.sealFile(p, input, out))
    }

    override suspend fun openFile(key: FileKey, input: InputStream, out: OutputStream) = withContext(Dispatchers.IO) {
        XcProtocol.openFile(key.bytes, input, out)
    }

    // ───────── safety numbers ─────────

    /** 60 digits from both identity keys and uids; "" until a message has been exchanged with them. */
    override fun safetyNumber(otherUid: String): String {
        synchronized(safety) { safety[otherUid]?.let { return it } }
        val mine = me ?: return ""
        val theirs = blobs.read("id-" + h(otherUid)) ?: return ""
        val n = runCatching { XcProtocol.safetyNumber(mine.publicBytes(), uid, theirs, otherUid) }.getOrDefault("")
        if (n.isNotEmpty()) synchronized(safety) { safety[otherUid] = n }
        return n
    }

    private companion object {
        fun h(s: String): String = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }.take(32)
        fun int4(v: Int) = byteArrayOf((v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())
        fun readInt(b: ByteArray) = ((b[0].toInt() and 0xFF) shl 24) or ((b[1].toInt() and 0xFF) shl 16) or ((b[2].toInt() and 0xFF) shl 8) or (b[3].toInt() and 0xFF)
        fun wb(o: DataOutputStream, b: ByteArray?) { if (b == null) { o.writeInt(-1); return }; o.writeInt(b.size); o.write(b) }
        fun rb(i: DataInputStream): ByteArray? { val n = i.readInt(); if (n < 0) return null; return ByteArray(n).also { i.readFully(it) } }
    }
}
