package com.multithreadedllc.prayercards.prayerkit.confidential

import java.io.IOException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

private const val SERVICE = "com.multithreadedllc.prayercards.microsoft.maui.essentials.preferences"
private const val ACCOUNT = "confidential_access_pin"

private class FakeSecItemStore : SecItemStore {
    class Call(val service: String, val account: String, val data: ByteArray? = null)

    var copyResult: SecItemResult = SecItemResult.Found(null)
    var updateResult: SecItemResult = SecItemResult.Found(null)
    var addResult: SecItemResult = SecItemResult.Found(null)
    val copyCalls = mutableListOf<Call>()
    val updateCalls = mutableListOf<Call>()
    val addCalls = mutableListOf<Call>()

    override fun copyData(service: String, account: String): SecItemResult {
        copyCalls += Call(service, account)
        return copyResult
    }

    override fun update(service: String, account: String, data: ByteArray): SecItemResult {
        updateCalls += Call(service, account, data)
        return updateResult
    }

    override fun add(service: String, account: String, data: ByteArray): SecItemResult {
        addCalls += Call(service, account, data)
        return addResult
    }
}

class PinRecordTests {
    private val store = FakeSecItemStore()
    private val record = PinRecord(store)
    private val cause = IOException("locked")

    @Test
    fun readReturnsStoredString() {
        store.copyResult = SecItemResult.Found("abc:def".encodeToByteArray())

        assertEquals("abc:def", record.read())
        assertEquals(1, store.copyCalls.size)
        assertEquals(SERVICE, store.copyCalls[0].service)
        assertEquals(ACCOUNT, store.copyCalls[0].account)
    }

    @Test
    fun readReturnsNilWhenNotFound() {
        store.copyResult = SecItemResult.NotFound

        assertNull(record.read())
    }

    @Test
    fun readReturnsNilForAnItemWithoutBytes() {
        store.copyResult = SecItemResult.Found(null)

        assertNull(record.read())
    }

    @Test
    fun readThrowsForBytesThatAreNotUtf8() {
        store.copyResult = SecItemResult.Found(byteArrayOf(0x61, 0xC3.toByte(), 0x28))

        assertThrows(PinRecordError.Keychain::class.java) { record.read() }
    }

    @Test
    fun readThrowsOnOtherStatus() {
        store.copyResult = SecItemResult.Failed(cause)

        val error = assertThrows(PinRecordError.Keychain::class.java) { record.read() }

        assertSame(cause, error.cause)
    }

    @Test
    fun writeUpdatesExistingItem() {
        record.write("abc:def")

        assertEquals(1, store.updateCalls.size)
        assertEquals(SERVICE, store.updateCalls[0].service)
        assertEquals(ACCOUNT, store.updateCalls[0].account)
        assertArrayEquals("abc:def".encodeToByteArray(), store.updateCalls[0].data)
        assertEquals(0, store.addCalls.size)
    }

    @Test
    fun writeAddsWhenAbsent() {
        store.updateResult = SecItemResult.NotFound

        record.write("abc:def")

        assertEquals(1, store.addCalls.size)
        assertEquals(SERVICE, store.addCalls[0].service)
        assertEquals(ACCOUNT, store.addCalls[0].account)
        assertArrayEquals("abc:def".encodeToByteArray(), store.addCalls[0].data)
    }

    @Test
    fun writeThrowsOnUpdateFailure() {
        store.updateResult = SecItemResult.Failed(cause)

        val error = assertThrows(PinRecordError.Keychain::class.java) { record.write("abc:def") }

        assertSame(cause, error.cause)
        assertEquals(0, store.addCalls.size)
    }

    @Test
    fun writeThrowsOnAddFailure() {
        store.updateResult = SecItemResult.NotFound
        store.addResult = SecItemResult.Failed(cause)

        val error = assertThrows(PinRecordError.Keychain::class.java) { record.write("abc:def") }

        assertSame(cause, error.cause)
    }

    @Test
    fun writeThrowsWhenAddAnswersNotFound() {
        store.updateResult = SecItemResult.NotFound
        store.addResult = SecItemResult.NotFound

        val error = assertThrows(PinRecordError.Keychain::class.java) { record.write("abc:def") }

        assertNull(error.cause)
    }
}
