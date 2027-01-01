package com.lagradost.cloudstream3.extractors.helper

import android.util.Base64
import org.json.JSONObject
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** The common "password" AES text format of JavaScript players: {"ct": base64, "iv": hex, "s": hex salt}, key made with MD5. */
object AesHelper {
    private fun hex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    private fun keyAndIv(pass: ByteArray, salt: ByteArray): Pair<ByteArray, ByteArray> {
        val md = MessageDigest.getInstance("MD5")
        var block = ByteArray(0); var all = ByteArray(0)
        while (all.size < 48) { md.reset(); md.update(block); md.update(pass); md.update(salt); block = md.digest(); all += block }
        return all.copyOfRange(0, 32) to all.copyOfRange(32, 48)
    }

    suspend fun cryptoAESHandler(data: String, pass: ByteArray, encrypt: Boolean = true, padding: Boolean = true): String? = runCatching {
        val mode = if (padding) "AES/CBC/PKCS5Padding" else "AES/CBC/NoPadding"
        val c = Cipher.getInstance(mode)
        if (encrypt) {
            val salt = ByteArray(8).also { java.security.SecureRandom().nextBytes(it) }
            val (k, iv) = keyAndIv(pass, salt)
            c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(k, "AES"), IvParameterSpec(iv))
            JSONObject().put("ct", Base64.encodeToString(c.doFinal(data.toByteArray()), Base64.NO_WRAP)).put("iv", hex(iv)).put("s", hex(salt)).toString()
        } else {
            val o = JSONObject(data)
            val (k, iv) = keyAndIv(pass, hex(o.getString("s")))
            c.init(Cipher.DECRYPT_MODE, SecretKeySpec(k, "AES"), IvParameterSpec(o.optString("iv").takeIf { it.length == 32 }?.let { hex(it) } ?: iv))
            String(c.doFinal(Base64.decode(o.getString("ct"), Base64.DEFAULT)))
        }
    }.getOrNull()
}
