package com.multithreadedllc.prayercards.prayerkit.backup

import com.multithreadedllc.prayercards.prayerkit.confidential.PinHasher
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

// No message holds the passphrase or the decrypted text, because a failure may be logged.
sealed class ConfidentialBackupError(message: String) : Exception(message) {
    class TruncatedBlob : ConfidentialBackupError("The encrypted data is too short")

    class UnsupportedVersion : ConfidentialBackupError("The encrypted data has an unknown version")

    class InvalidIterations : ConfidentialBackupError("The encrypted data has an invalid round count")

    class AuthenticationFailed : ConfidentialBackupError("The encrypted data could not be opened")
}

/**
 * AES-256-GCM + PBKDF2-SHA256 envelope, byte-compatible with the MAUI and iOS apps.
 * Blob: [0] version, [1..4] LE Int32 iterations, [5..20] salt, [21..32] nonce, [33..48] tag,
 * [49..] ciphertext. Both functions block, so call them off the main thread.
 */
object ConfidentialBackupCrypto {
    const val formatVersion: Byte = 1
    const val defaultIterations = 100_000

    // The count is read from the file, so without a bound a crafted one stalls the restore.
    const val maxIterations = 1_000_000

    private const val SALT_SIZE = 16
    private const val NONCE_SIZE = 12
    private const val TAG_SIZE = 16
    private const val ITERATIONS_OFFSET = 1
    private const val SALT_OFFSET = 5
    private const val NONCE_OFFSET = SALT_OFFSET + SALT_SIZE
    private const val TAG_OFFSET = NONCE_OFFSET + NONCE_SIZE
    private const val CIPHERTEXT_OFFSET = TAG_OFFSET + TAG_SIZE

    fun encrypt(plaintextJSON: String, passphrase: String, iterations: Int = defaultIterations): ByteArray {
        require(iterations in 1..maxIterations) { "The round count is out of range" }
        val random = SecureRandom()
        val salt = ByteArray(SALT_SIZE).also(random::nextBytes)
        val nonce = ByteArray(NONCE_SIZE).also(random::nextBytes)
        val sealed = cipher(Cipher.ENCRYPT_MODE, deriveKey(passphrase, salt, iterations), nonce)
            .doFinal(plaintextJSON.encodeToByteArray())

        val header = ByteBuffer.allocate(SALT_OFFSET).order(ByteOrder.LITTLE_ENDIAN)
            .put(formatVersion)
            .putInt(iterations)
            .array()
        // Java appends the tag to the ciphertext, and the blob holds it in front.
        val tagStart = sealed.size - TAG_SIZE
        return header + salt + nonce + sealed.copyOfRange(tagStart, sealed.size) + sealed.copyOfRange(0, tagStart)
    }

    fun decrypt(blob: ByteArray, passphrase: String): String {
        if (blob.size < CIPHERTEXT_OFFSET) throw ConfidentialBackupError.TruncatedBlob()
        if (blob[0] != formatVersion) throw ConfidentialBackupError.UnsupportedVersion()
        val iterations = ByteBuffer.wrap(blob).order(ByteOrder.LITTLE_ENDIAN).getInt(ITERATIONS_OFFSET)
        if (iterations !in 1..maxIterations) throw ConfidentialBackupError.InvalidIterations()

        val key = deriveKey(passphrase, blob.copyOfRange(SALT_OFFSET, NONCE_OFFSET), iterations)
        val sealed = blob.copyOfRange(CIPHERTEXT_OFFSET, blob.size) + blob.copyOfRange(TAG_OFFSET, CIPHERTEXT_OFFSET)
        return try {
            cipher(Cipher.DECRYPT_MODE, key, blob.copyOfRange(NONCE_OFFSET, TAG_OFFSET))
                .doFinal(sealed)
                .decodeToString()
        } catch (_: GeneralSecurityException) {
            throw ConfidentialBackupError.AuthenticationFailed()
        }
    }

    private fun cipher(mode: Int, key: SecretKeySpec, nonce: ByteArray): Cipher =
        Cipher.getInstance("AES/GCM/NoPadding").apply { init(mode, key, GCMParameterSpec(TAG_SIZE * 8, nonce)) }

    private fun deriveKey(passphrase: String, salt: ByteArray, iterations: Int): SecretKeySpec {
        // SecretKeySpec refuses an empty key. One zero byte is the same HMAC key (RFC 2104, section 2).
        val password = passphrase.encodeToByteArray().let { if (it.isEmpty()) ByteArray(1) else it }
        return SecretKeySpec(PinHasher.derive(password, salt, iterations), "AES")
    }
}
