package com.multithreadedllc.prayercards.prayerkit.backup

import com.multithreadedllc.prayercards.prayerkit.backupFile
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardTagRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.data.PrayerInteractionRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerRequestRecord
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

private fun passphrase(): String = backupFile("passphrase.txt").readText().trim()

private fun fixturePayload() = ConfidentialExportPayload.fromJSON(backupFile("payload.json").readText())

private const val SAMPLE = """{"SchemaVersion":1,"Cards":[],"Prayers":[]}"""
private const val PHRASE = "correct horse battery staple"

private fun encrypted(plaintext: String = SAMPLE, passphrase: String = PHRASE, iterations: Int = 1) =
    ConfidentialBackupCrypto.encrypt(plaintext, passphrase, iterations)

private inline fun <reified E : ConfidentialBackupError> assertRejected(
    blob: ByteArray,
    passphrase: String = PHRASE,
    message: String = "",
) {
    assertThrows(message, E::class.java) { ConfidentialBackupCrypto.decrypt(blob, passphrase) }
}

/** Every optional member is set on the first row of each list and null on the second. */
private fun everyMemberPayload() = ConfidentialExportPayload(
    cards = listOf(
        PrayerCardRecord(
            id = Long.MAX_VALUE,
            title = "Quotes \" backslash \\ newline \n emoji \uD83D\uDE00",
            canNotify = true,
            prayerFrequency = PrayerFrequency.Yearly,
            isAnswered = true,
            isFavorite = true,
            isSystem = true,
            isImported = true,
            protectionMode = CardProtectionMode.LockedVisible,
            boxId = 7,
            preArchiveBoxId = 8,
            systemKey = "key",
            createdAtTicks = 639_090_772_135_897_932,
            updatedAtTicks = 1,
        ),
        PrayerCardRecord(
            id = 2,
            title = "",
            canNotify = false,
            prayerFrequency = PrayerFrequency.OneTime,
            isAnswered = false,
            isFavorite = false,
            isSystem = null,
            isImported = null,
            protectionMode = null,
            boxId = null,
            preArchiveBoxId = null,
            systemKey = null,
            createdAtTicks = 0,
            updatedAtTicks = 3_155_378_975_999_999_999,
        ),
    ),
    prayers = listOf(
        PrayerRequestRecord(
            id = 10,
            prayerCardId = 2,
            title = "Set",
            details = "",
            canNotify = true,
            prayerFrequency = PrayerFrequency.Monthly,
            isAnswered = true,
            answeredAtTicks = 639_090_772_135_897_933,
            notifyHour = 23,
            notifyMinute = 59,
            notifyDayOfWeek = 6,
            notifyDayOfMonth = -1,
            notifyDateTicks = 639_090_772_135_897_934,
            isImported = false,
            createdAtTicks = 639_090_772_135_897_935,
            updatedAtTicks = 639_090_772_135_897_936,
        ),
        PrayerRequestRecord(
            id = 11,
            prayerCardId = 2,
            title = "Unset",
            details = null,
            canNotify = false,
            prayerFrequency = PrayerFrequency.Daily,
            isAnswered = false,
            answeredAtTicks = null,
            notifyHour = null,
            notifyMinute = null,
            notifyDayOfWeek = null,
            notifyDayOfMonth = null,
            notifyDateTicks = null,
            isImported = null,
            createdAtTicks = 639_090_772_135_897_937,
            updatedAtTicks = 639_090_772_135_897_938,
        ),
    ),
    interactions = listOf(PrayerInteractionRecord(100, 10, "Prayed", 2, 3, 4)),
    tagJunctions = listOf(PrayerCardTagRecord(200, 0, 3, 10, 5), PrayerCardTagRecord(201, 2, 3, null, 6)),
    collections = listOf(HiddenCollection(7, "Quotes \" and emoji \uD83D\uDE00")),
)

class ConfidentialBackupCryptoTests {
    @Test
    fun decryptsMauiFixture() {
        val blob = backupFile("maui/confidential.enc").readBytes()
        val decrypted = ConfidentialBackupCrypto.decrypt(blob, passphrase())
        val payload = fixturePayload()

        assertEquals(payload, ConfidentialExportPayload.fromJSON(decrypted))
        assertEquals(payload, ConfidentialExportPayload.fromJSON(payload.toJSON()))
    }

    @Test
    fun decryptsNativeFixture() {
        val blob = backupFile("native/confidential.enc").readBytes()
        val decrypted = ConfidentialBackupCrypto.decrypt(blob, passphrase())

        assertEquals(fixturePayload(), ConfidentialExportPayload.fromJSON(decrypted))
    }

    @Test
    fun roundTripReturnsOriginalString() {
        val blob = ConfidentialBackupCrypto.encrypt(SAMPLE, PHRASE)

        assertEquals(SAMPLE, ConfidentialBackupCrypto.decrypt(blob, PHRASE))
    }

    @Test
    fun blobHoldsVersionRoundsSaltNonceTagAndCiphertext() {
        val text = "Pray for Zoë \uD83D\uDE4F"
        val blob = ConfidentialBackupCrypto.encrypt(text, PHRASE)

        assertEquals(1, blob[0].toInt())
        assertEquals(100_000, ByteBuffer.wrap(blob, 1, 4).order(ByteOrder.LITTLE_ENDIAN).int)
        assertEquals(49 + text.encodeToByteArray().size, blob.size)
    }

    @Test
    fun decryptUsesTheStoredRoundCount() {
        for (rounds in listOf(1, 2, 1000)) {
            val blob = encrypted(iterations = rounds)

            assertEquals(rounds, ByteBuffer.wrap(blob, 1, 4).order(ByteOrder.LITTLE_ENDIAN).int)
            assertEquals(SAMPLE, ConfidentialBackupCrypto.decrypt(blob, PHRASE))
        }
    }

    @Test
    fun twoEncryptsDiffer() {
        val first = ConfidentialBackupCrypto.encrypt(SAMPLE, "shared-passphrase-1234")
        val second = ConfidentialBackupCrypto.encrypt(SAMPLE, "shared-passphrase-1234")

        assertFalse(first.contentEquals(second))
        // The salt and the nonce are each new.
        assertFalse(first.copyOfRange(5, 21).contentEquals(second.copyOfRange(5, 21)))
        assertFalse(first.copyOfRange(21, 33).contentEquals(second.copyOfRange(21, 33)))
    }

    @Test
    fun payloadKeepsEveryIdNullAndTick() {
        val payload = everyMemberPayload()

        val blob = encrypted(payload.toJSON())

        assertEquals(payload, ConfidentialExportPayload.fromJSON(ConfidentialBackupCrypto.decrypt(blob, PHRASE)))
    }

    @Test
    fun emptyPayloadRoundTrips() {
        val empty = ConfidentialExportPayload(
            cards = emptyList(),
            prayers = emptyList(),
            interactions = emptyList(),
            tagJunctions = emptyList(),
        )

        val blob = ConfidentialBackupCrypto.encrypt(empty.toJSON(), "empty-payload-passphrase")
        val json = ConfidentialBackupCrypto.decrypt(blob, "empty-payload-passphrase")

        assertEquals(empty, ConfidentialExportPayload.fromJSON(json))
    }

    @Test
    fun wrongPassphraseThrows() {
        val blob = ConfidentialBackupCrypto.encrypt(SAMPLE, PHRASE)

        assertRejected<ConfidentialBackupError.AuthenticationFailed>(blob, "wrong passphrase entirely")
        assertRejected<ConfidentialBackupError.AuthenticationFailed>(blob, "")
    }

    @Test
    fun emptyPassphraseOpensOnlyItsOwnBlob() {
        val blob = encrypted(passphrase = "")

        assertArrayEquals(SAMPLE.toByteArray(), ConfidentialBackupCrypto.decrypt(blob, "").toByteArray())
        assertRejected<ConfidentialBackupError.AuthenticationFailed>(blob)
    }

    @Test
    fun flippedCiphertextByteThrows() {
        val blob = encrypted()

        // The first and last byte of the salt, the nonce, the tag and the ciphertext.
        for (index in listOf(5, 20, 21, 32, 33, 48, 49, blob.size - 1)) {
            val changed = blob.copyOf().also { it[index] = (it[index].toInt() xor 0xFF).toByte() }

            assertRejected<ConfidentialBackupError.AuthenticationFailed>(changed, message = "byte $index")
        }
    }

    @Test
    fun shortBlobThrows() {
        assertRejected<ConfidentialBackupError.TruncatedBlob>(ByteArray(48))
        assertRejected<ConfidentialBackupError.TruncatedBlob>(ByteArray(0))
        assertRejected<ConfidentialBackupError.TruncatedBlob>(encrypted().copyOf(48))
    }

    @Test
    fun versionTwoThrows() {
        val blob = encrypted()

        for (version in listOf(0, 2, 255)) {
            blob[0] = version.toByte()
            assertRejected<ConfidentialBackupError.UnsupportedVersion>(blob, message = "version $version")
        }
    }

    @Test
    fun nonPositiveIterationsThrow() {
        val blob = encrypted()

        for (iterations in listOf(0, -1, Int.MIN_VALUE)) {
            ByteBuffer.wrap(blob, 1, 4).order(ByteOrder.LITTLE_ENDIAN).putInt(iterations)
            assertRejected<ConfidentialBackupError.InvalidIterations>(blob, message = "$iterations")
        }
    }

    // Deriving a key with `Int.MAX_VALUE` rounds takes far longer than the timeout.
    @Test(timeout = 30_000)
    fun iterationsAboveTheLimitThrowBeforeAKeyIsDerived() {
        val blob = encrypted()

        for (iterations in listOf(1_000_001, Int.MAX_VALUE)) {
            ByteBuffer.wrap(blob, 1, 4).order(ByteOrder.LITTLE_ENDIAN).putInt(iterations)
            assertRejected<ConfidentialBackupError.InvalidIterations>(blob, message = "$iterations")
        }
    }

    @Test
    fun theHighestRoundCountDecrypts() {
        assertEquals(SAMPLE, ConfidentialBackupCrypto.decrypt(encrypted(iterations = 1_000_000), PHRASE))
    }

    @Test
    fun encryptRefusesARoundCountThatDecryptRefuses() {
        for (iterations in listOf(0, 1_000_001)) {
            assertThrows("$iterations", IllegalArgumentException::class.java) { encrypted(iterations = iterations) }
        }
    }

    @Test
    fun passphraseGate() {
        assertFalse(PassphrasePolicy.meetsMinimumLength("a".repeat(11)))
        assertTrue(PassphrasePolicy.meetsMinimumLength("a".repeat(12)))
        assertTrue(PassphrasePolicy.meetsMinimumLength("\uD83D\uDE00".repeat(6)))
    }

    @Test
    fun writeNativeFixture() {
        assumeTrue(System.getenv("PP_WRITE_BACKUP_FIXTURES") == "1")
        val blob = ConfidentialBackupCrypto.encrypt(fixturePayload().toJSON(), passphrase())
        backupFile("native/confidential.enc").writeBytes(blob)
    }
}
