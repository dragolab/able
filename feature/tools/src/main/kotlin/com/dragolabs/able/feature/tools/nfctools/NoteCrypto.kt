package com.dragolabs.able.feature.tools.nfctools

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * NFC-003 (idea from NFC Archiver, MIT): data encrypted on the phone with AES-256-GCM, key
 * derived from the user's password with PBKDF2-HMAC-SHA256 (210,000 iterations). Layout:
 * `ABLE1 | salt(16) | iv(12) | ciphertext+tag`. The password is never stored.
 */
internal object NoteCrypto {
    private val magic = "ABLE1".toByteArray()
    private const val ITERATIONS = 210_000
    private const val HEADER = 5 + 16 + 12

    /** Bytes added by [encryptBytes] on top of the plain data. */
    const val OVERHEAD = HEADER + 16

    private fun key(password: CharArray, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, ITERATIONS, 256)
        return SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES")
    }

    fun encryptBytes(data: ByteArray, password: String): ByteArray {
        val rnd = SecureRandom()
        val salt = ByteArray(16).also(rnd::nextBytes)
        val iv = ByteArray(12).also(rnd::nextBytes)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key(password.toCharArray(), salt), GCMParameterSpec(128, iv))
        return magic + salt + iv + c.doFinal(data)
    }

    /** Plain bytes, or null when the password is wrong or the payload is not Able's. */
    fun decryptBytes(data: ByteArray, password: String): ByteArray? = runCatching {
        if (data.size <= HEADER || !data.copyOfRange(0, magic.size).contentEquals(magic)) return null
        val salt = data.copyOfRange(magic.size, magic.size + 16)
        val iv = data.copyOfRange(magic.size + 16, HEADER)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(password.toCharArray(), salt), GCMParameterSpec(128, iv))
        c.doFinal(data, HEADER, data.size - HEADER)
    }.getOrNull()

    fun encrypt(text: String, password: String): ByteArray = encryptBytes(text.toByteArray(), password)

    /** Plain text, or null when the password is wrong or the payload is not an Able note. */
    fun decrypt(data: ByteArray, password: String): String? = decryptBytes(data, password)?.decodeToString()
}
