package com.multithreadedllc.prayercards.prayerkit.confidential

import java.io.File
import kotlin.io.encoding.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PinHasherTests {
    private class PinFixture(val pin: String, val record: String, val swiftRecord: String) {
        companion object {
            // Gradle runs a module's tests in the module's directory.
            fun load(): PinFixture {
                val json = Json.parseToJsonElement(File("../../contracts/pin/pin-record.json").readText()).jsonObject
                fun value(key: String) = json.getValue(key).jsonPrimitive.content
                return PinFixture(value("pin"), value("record"), value("swiftRecord"))
            }
        }
    }

    private val salt = ByteArray(16) { it.toByte() }

    @Test
    fun verifiesMauiRecord() {
        val f = PinFixture.load()
        assertTrue(PinHasher.verify(f.pin, f.record))
    }

    @Test
    fun verifiesSwiftRecord() {
        val f = PinFixture.load()
        assertTrue(PinHasher.verify(f.pin, f.swiftRecord))
    }

    @Test
    fun freshHashVerifies() {
        assertTrue(PinHasher.verify("123456", PinHasher.hash("123456")))
    }

    @Test
    fun freshHashIsTwoPaddedBase64PartsWithARandomSalt() {
        // 16 bytes are 24 characters and 32 bytes are 44, padding included and with no line break.
        val format = Regex("[A-Za-z0-9+/]{22}==:[A-Za-z0-9+/]{43}=")
        val first = PinHasher.hash("123456")
        val second = PinHasher.hash("123456")

        assertTrue(format.matches(first))
        assertTrue(format.matches(second))
        assertNotEquals(first.substringBefore(':'), second.substringBefore(':'))
        assertTrue(PinHasher.verify("123456", first))
        assertTrue(PinHasher.verify("123456", second))
    }

    @Test
    fun wrongPinIsFalse() {
        val f = PinFixture.load()
        assertFalse(PinHasher.verify("654321", f.record))
    }

    @Test
    fun emptyPinIsFalse() {
        val f = PinFixture.load()
        assertFalse(PinHasher.verify("", f.record))
    }

    @Test
    fun missingRecordIsFalse() {
        assertFalse(PinHasher.verify("123456", null))
    }

    @Test
    fun recordWithoutColonIsFalse() {
        assertFalse(PinHasher.verify("123456", "not-a-valid-record"))
    }

    @Test
    fun emptySaltOrHashIsFalse() {
        // The hash is the right one for an empty salt, so only the empty salt can refuse it.
        val unsalted = Base64.encode(PinHasher.derive("123456".encodeToByteArray(), ByteArray(0)))

        assertFalse(PinHasher.verify("123456", ":$unsalted"))
        assertFalse(PinHasher.verify("123456", "${Base64.encode(salt)}:"))
        assertFalse(PinHasher.verify("123456", ":"))
    }

    @Test
    fun invalidBase64IsFalse() {
        assertFalse(PinHasher.verify("123456", "!!!:@@@"))
        assertFalse(PinHasher.verify("123456", "${Base64.encode(salt)}:@@@"))
        assertFalse(PinHasher.verify("123456", "a:b:c"))
    }

    @Test
    fun nonAsciiPinUsesUtf8Bytes() {
        val pin = "١٢٣٤٥٦"
        val derived = PinHasher.derive(pin.encodeToByteArray(), salt)
        val record = "${Base64.encode(salt)}:${Base64.encode(derived)}"

        // Python's hashlib.pbkdf2_hmac over the same bytes and salt, 100,000 rounds.
        assertEquals("uShjjcGf2DuWL+66YtW0VkveSlt6d+xoIsZfc6t2fHg=", Base64.encode(derived))
        assertTrue(PinHasher.verify(pin, record))
        assertTrue(PinHasher.verify(pin, PinHasher.hash(pin)))
    }

    @Test
    fun printsSwiftRecordWhenRegenerating() {
        if (System.getenv("PIN_FIXTURE_REGEN") != "1") return
        println("KOTLIN_RECORD=${PinHasher.hash(PinFixture.load().pin)}")
    }
}
