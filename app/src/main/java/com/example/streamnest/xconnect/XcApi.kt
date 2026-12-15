package com.example.streamnest.xconnect

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.UUID

/*
 * Xconnect: the XcCrypto / XcRelay API from duet-xconnect.md, and [Xc], where the screens get them.
 * X3: DEBUG_FAKE is false, so [Xc.crypto] is [XcRealCrypto] over main Claude's core (xc/XcProtocol) and [Xc.store] is
 * [XcRealStore]. The relay is still on the phone ([XcLocalHub], Xc.LOCAL_RELAY) until the hub's relay is live.
 * The X1/X2 stand-ins ([FakeXcCrypto], [FakeXcRelay], FakeXcStore) stay below for DEBUG_FAKE = true.
 */

/** A file's key (the real one: AES-256-GCM, random). The fake only carries an id. */
class FileKey(val id: String, val bytes: ByteArray)

/** What [XcRelayApi.events] sends: a message, a receipt (delivered / read), typing, or a call signal. */
sealed class XcEvent {
    data class Message(val from: String, val id: String, val type: String, val sealed: ByteArray, val at: Long) : XcEvent()
    data class Receipt(val messageId: String, val read: Boolean) : XcEvent()
    data class Typing(val from: String, val typing: Boolean) : XcEvent()
    data class Call(val from: String, val sealed: ByteArray) : XcEvent()
}

interface XcCryptoApi {
    suspend fun ensureIdentity(ctx: Context)
    suspend fun seal(to: String, plain: ByteArray): ByteArray
    suspend fun open(from: String, sealed: ByteArray): ByteArray
    suspend fun sealGroup(groupId: String, plain: ByteArray): ByteArray
    suspend fun openGroup(groupId: String, from: String, sealed: ByteArray): ByteArray
    suspend fun sealFile(input: InputStream, out: OutputStream): FileKey
    suspend fun openFile(key: FileKey, input: InputStream, out: OutputStream)
    /** 60 digits, the same on both phones. */
    fun safetyNumber(otherUid: String): String
}

interface XcRelayApi {
    suspend fun send(to: String, type: String, sealed: ByteArray): String
    fun events(): Flow<XcEvent>
    suspend fun upload(sealedFile: File): String
    suspend fun download(id: String, out: File)
}

/** The one place the screens get the crypto and the relay from. */
object Xc {
    /** X3: false = the real XcCrypto (main Claude's core, xc/XcProtocol) with keys in the Android Keystore-wrapped vault.
     *  true = the X1/X2 stand-ins (no encryption), kept for building screens without keys. */
    const val DEBUG_FAKE = false
    /** X3: the hub's message relay isn't live yet, so the relay and prekey directory are on this phone ([XcLocalHub]) and
     *  the only account it reaches is the [XcTestContact]. Goes false when Xc.relay points at the hub. */
    const val LOCAL_RELAY = true

    /** The signed-in account (Cloud.user's uid). */
    @Volatile var myUid: String = ""

    private class Live(val uid: String, val crypto: XcRealCrypto, val relay: XcRelayApi, val store: XcRealStore)
    @Volatile private var live: Live? = null
    private var hub: XcLocalHub? = null
    private var contact: XcTestContact? = null

    val crypto: XcCryptoApi get() = if (DEBUG_FAKE) FakeXcCrypto else live?.crypto ?: NotReady.crypto
    val relay: XcRelayApi get() = if (DEBUG_FAKE) FakeXcRelay else live?.relay ?: NotReady.relay
    /** What the chat screens read and write: X3 = [XcRealStore] on the real crypto and relay. */
    val store: XcStore get() = if (DEBUG_FAKE) FakeXcStore else live?.store ?: NotReady

    /**
     * Opens this account's keys (made on first run) and chats. Called once the account is known; a different account
     * on the same phone gets its own keys and chats.
     */
    @Synchronized fun start(ctx: Context, uid: String, log: (String) -> Unit = {}) {
        myUid = uid
        if (DEBUG_FAKE || live?.uid == uid) return
        XcRealStore.logger = log
        val root = java.io.File(ctx.applicationContext.filesDir, "xconnect")
        val h = hub ?: XcLocalHub(root).also { hub = it }
        if (contact == null) {
            val cc = XcRealCrypto(XcVault(root, "test-contact"), com.example.streamnest.xc.XcTinkPrims.INSTANCE, XcTestContact.UID, h)
            contact = XcTestContact(cc, h.relayFor(XcTestContact.UID), java.io.File(ctx.applicationContext.cacheDir, "xc-test-contact")).also { it.start() }
        }
        val ns = "me-" + MessageDigest.getInstance("SHA-256").digest(uid.toByteArray()).joinToString("") { "%02x".format(it) }.take(24)
        val vault = XcVault(root, ns)
        val crypto = XcRealCrypto(vault, com.example.streamnest.xc.XcTinkPrims.INSTANCE, uid, h)
        val relay = h.relayFor(uid)
        val store = XcRealStore(crypto, relay, vault, java.io.File(root, "$ns-media"), crypto.identityChanged)
        live = Live(uid, crypto, relay, store)
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            runCatching { crypto.ensure() }.onFailure { log("Xconnect: keys couldn't be made: ${it.message}") }
            if (LOCAL_RELAY) store.ensureChat(XcTestContact.UID, XcTestContact.NAME, 0xFF7BE0FF, online = true)
        }
    }

    /** Before [start]: no chats, and anything sent fails with a clear reason. */
    private object NotReady : XcStore {
        private val none = kotlinx.coroutines.flow.MutableStateFlow<List<XcChat>>(emptyList())
        private val noMsgs = kotlinx.coroutines.flow.MutableStateFlow<List<XcMessage>>(emptyList())
        override val chats: kotlinx.coroutines.flow.StateFlow<List<XcChat>> = none
        override fun messages(chatId: String): kotlinx.coroutines.flow.StateFlow<List<XcMessage>> = noMsgs
        override suspend fun sendText(chatId: String, text: String, reply: XcQuote?) {}
        override suspend fun sendPhoto(chatId: String, file: File, caption: String, reply: XcQuote?) {}
        override suspend fun sendVoice(chatId: String, file: File, durationMs: Long, wave: List<Float>, reply: XcQuote?) {}
        override fun react(chatId: String, messageId: String, emoji: String) {}
        override fun opened(chatId: String) {}
        override fun closed(chatId: String) {}
        override fun toggleFavourite(chatId: String) {}
        override fun markVerified(chatId: String) {}
        override fun safetyNumber(chatId: String): String = ""
        val crypto = object : XcCryptoApi {
            private fun no(): Nothing = throw IllegalStateException("Xconnect isn't ready: sign in first")
            override suspend fun ensureIdentity(ctx: Context) = no()
            override suspend fun seal(to: String, plain: ByteArray): ByteArray = no()
            override suspend fun open(from: String, sealed: ByteArray): ByteArray = no()
            override suspend fun sealGroup(groupId: String, plain: ByteArray): ByteArray = no()
            override suspend fun openGroup(groupId: String, from: String, sealed: ByteArray): ByteArray = no()
            override suspend fun sealFile(input: InputStream, out: OutputStream): FileKey = no()
            override suspend fun openFile(key: FileKey, input: InputStream, out: OutputStream) = no()
            override fun safetyNumber(otherUid: String): String = ""
        }
        val relay = object : XcRelayApi {
            private fun no(): Nothing = throw IllegalStateException("Xconnect isn't ready: sign in first")
            override suspend fun send(to: String, type: String, sealed: ByteArray): String = no()
            override fun events(): Flow<XcEvent> = kotlinx.coroutines.flow.emptyFlow()
            override suspend fun upload(sealedFile: File): String = no()
            override suspend fun download(id: String, out: File) = no()
        }
    }
}

/**
 * STAND-IN, NOT ENCRYPTION. Wraps bytes in a marker so the screens have something to pass around. Must never ship
 * with DEBUG_FAKE off; the real XcCrypto (X3DH + Double Ratchet, sender keys, AES-256-GCM files) replaces it.
 */
object FakeXcCrypto : XcCryptoApi {
    private val MARK = "XCFAKE1:".toByteArray()

    override suspend fun ensureIdentity(ctx: Context) { /* the real one makes keys on first run; the fake has none */ }

    override suspend fun seal(to: String, plain: ByteArray): ByteArray = MARK + plain
    override suspend fun open(from: String, sealed: ByteArray): ByteArray = unmark(sealed)
    override suspend fun sealGroup(groupId: String, plain: ByteArray): ByteArray = MARK + plain
    override suspend fun openGroup(groupId: String, from: String, sealed: ByteArray): ByteArray = unmark(sealed)

    override suspend fun sealFile(input: InputStream, out: OutputStream): FileKey = withContext(Dispatchers.IO) {
        input.copyTo(out); FileKey(UUID.randomUUID().toString(), ByteArray(0))
    }
    override suspend fun openFile(key: FileKey, input: InputStream, out: OutputStream) = withContext(Dispatchers.IO) {
        input.copyTo(out); Unit
    }

    /** Same digits on both phones (both uids, sorted), so the sheet can be tried. Not a real safety number. */
    override fun safetyNumber(otherUid: String): String {
        val pair = listOf(Xc.myUid, otherUid).sorted().joinToString("|")
        val sb = StringBuilder()
        var round = 0
        while (sb.length < 60) {
            MessageDigest.getInstance("SHA-256").digest("$pair#$round".toByteArray()).forEach { b ->
                if (sb.length < 60) sb.append(((b.toInt() and 0xFF) % 10))
            }
            round++
        }
        return sb.toString()
    }

    private fun unmark(b: ByteArray): ByteArray =
        if (b.size >= MARK.size && b.copyOfRange(0, MARK.size).contentEquals(MARK)) b.copyOfRange(MARK.size, b.size) else b
}

/**
 * STAND-IN relay: nothing leaves the phone. A message you send comes back as "delivered" then "read"; files are kept in
 * the app's cache. The real XcRelay talks to the hub and only ever sees sealed bytes.
 */
object FakeXcRelay : XcRelayApi {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val flow = MutableSharedFlow<XcEvent>(extraBufferCapacity = 64)
    @Volatile var cacheDir: File? = null

    override suspend fun send(to: String, type: String, sealed: ByteArray): String {
        val id = UUID.randomUUID().toString()
        scope.launch {
            delay(700); flow.emit(XcEvent.Receipt(id, read = false))
            delay(1200); flow.emit(XcEvent.Receipt(id, read = true))
        }
        return id
    }

    override fun events(): Flow<XcEvent> = flow.asSharedFlow()

    override suspend fun upload(sealedFile: File): String = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        val dir = File(cacheDir ?: sealedFile.parentFile, "xc-fake").apply { mkdirs() }
        sealedFile.copyTo(File(dir, id), overwrite = true)
        id
    }

    override suspend fun download(id: String, out: File) = withContext(Dispatchers.IO) {
        val dir = File(cacheDir ?: out.parentFile, "xc-fake")
        File(dir, id).copyTo(out, overwrite = true); Unit
    }
}
