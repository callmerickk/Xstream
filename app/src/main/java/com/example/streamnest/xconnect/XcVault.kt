package com.example.streamnest.xconnect

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.nio.ByteBuffer
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Xconnect X3: where the keys, sessions and chats are kept on the phone. Each blob is a file in the app's private
 * storage, sealed with AES-256-GCM by a key that lives in the Android Keystore (it never leaves the Keystore, and the
 * files are unreadable without it). One folder per identity ([ns]).
 */
class XcVault(root: File, ns: String) : XcBlobs {
    private val dir = File(root, ns).apply { mkdirs() }

    private fun file(name: String): File {
        require(name.matches(Regex("[A-Za-z0-9._-]{1,80}"))) { "bad blob name" }
        return File(dir, "$name.xcv")
    }

    override fun read(name: String): ByteArray? {
        val f = file(name); if (!f.exists()) return null
        val b = ByteBuffer.wrap(f.readBytes())
        val iv = ByteArray(b.get().toInt() and 0xFF).also { b.get(it) }
        val body = ByteArray(b.remaining()).also { b.get(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
        c.updateAAD(name.toByteArray())
        return c.doFinal(body)
    }

    override fun write(name: String, bytes: ByteArray) {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())   // the Keystore picks a fresh IV
        c.updateAAD(name.toByteArray())
        val body = c.doFinal(bytes)
        val iv = c.iv
        val f = file(name); val t = File(f.path + ".tmp")
        t.writeBytes(byteArrayOf(iv.size.toByte()) + iv + body)
        if (!t.renameTo(f)) { f.delete(); t.renameTo(f) }
    }

    override fun delete(name: String) { file(name).delete() }

    private companion object {
        const val ALIAS = "xconnect.vault.v1"
        @Volatile var cached: SecretKey? = null

        @Synchronized fun key(): SecretKey {
            cached?.let { return it }
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            val k = (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
                init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build())
                generateKey()
            }
            cached = k
            return k
        }
    }
}
