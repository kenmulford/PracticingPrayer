package com.multithreadedllc.prayercards.prayerkit.confidential

import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.io.encoding.Base64

/**
 * Salted PBKDF2-HMAC-SHA256 PIN hashing, wire-compatible with the MAUI and iOS apps.
 * Record format: "<base64 salt>:<base64 hash>", 16-byte salt, 32-byte hash, 100,000 rounds,
 * password bytes are the PIN's UTF-8 encoding.
 */
object PinHasher {
    private const val SALT_SIZE_BYTES = 16
    private const val ITERATIONS = 100_000
    private const val PRF = "HmacSHA256"

    fun hash(pin: String): String {
        val salt = ByteArray(SALT_SIZE_BYTES).also { SecureRandom().nextBytes(it) }
        return "${Base64.encode(salt)}:${Base64.encode(derive(pin.encodeToByteArray(), salt))}"
    }

    fun verify(pin: String, storedRecord: String?): Boolean {
        // SecretKeySpec throws on an empty key.
        if (pin.isEmpty() || storedRecord == null) return false
        val parts = storedRecord.split(':', limit = 2)
        if (parts.size != 2) return false
        val (salt, expected) = try {
            parts.map { Base64.decode(it) }
        } catch (_: IllegalArgumentException) {
            return false
        }
        if (salt.isEmpty()) return false
        return constantTimeEquals(derive(pin.encodeToByteArray(), salt), expected)
    }

    // Written over Mac because Android has PBKDF2WithHmacSHA256 only from API 26. The 32-byte
    // hash is exactly one PBKDF2 block, so only block 1 is derived (RFC 8018, section 5.2).
    internal fun derive(passwordBytes: ByteArray, salt: ByteArray, rounds: Int = ITERATIONS): ByteArray {
        val mac = Mac.getInstance(PRF)
        mac.init(SecretKeySpec(passwordBytes, PRF))
        mac.update(salt)
        var round = mac.doFinal(byteArrayOf(0, 0, 0, 1))
        val derived = round.copyOf()
        repeat(rounds - 1) {
            round = mac.doFinal(round)
            for (i in derived.indices) derived[i] = (derived[i].toInt() xor round[i].toInt()).toByte()
        }
        return derived
    }

    private fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean {
        if (a.size != b.size) return false
        var diff = 0
        for (i in a.indices) diff = diff or (a[i].toInt() xor b[i].toInt())
        return diff == 0
    }
}
