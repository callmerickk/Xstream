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
 * Xconnect X1: the shapes of the XcCrypto / XcRelay API from duet-xconnect.md, so the screens can be built before the
 * real core lands (main Claude delivers it on branch xconnect-core). Nothing in this file encrypts anything.
 *
 * DEBUG_FAKE = true: every call goes to [FakeXcCrypto] / [FakeXcRelay] (on the phone only, no network, no keys).
 * When xconnect-core lands (X3), [Xc.crypto] / [Xc.relay] return adapters over the real objects and DEBUG_FAKE goes false.
 * These live in their own package so the real XcCrypto / XcRelay / FileKey / XcEvent names never clash.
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
    /** true until xconnect-core lands: stand-ins only. The app shows "Test build: stand-in encryption" while it is on. */
    const val DEBUG_FAKE = true

    /** The signed-in account (Cloud.user's uid); the fake safety number needs it. */
    @Volatile var myUid: String = ""

    val crypto: XcCryptoApi get() = FakeXcCrypto
    val relay: XcRelayApi get() = FakeXcRelay
    /** X2: what the chat screens read and write. Made-up chats on the phone until X3 builds it on the real core. */
    val store: XcStore get() = FakeXcStore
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
