package com.multithreadedllc.prayercards.confidential

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.multithreadedllc.prayercards.prayerkit.confidential.PinRecordError
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PinRecordTests {
    @get:Rule
    val testName = TestName()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    // Each test's own file and master key alias, so the suite never holds a PIN.
    private val name get() = "PinRecordTests.${testName.methodName}"
    private val old get() = OldPinFile(context, name)

    @After
    fun removeTheFileAndItsKey() {
        old.remove()
    }

    private fun assertReadsNoPinAndLeavesTheFileUnchanged() {
        val before = old.file.readBytes()

        assertNull(PinRecord(context, name).read())

        assertArrayEquals(before, old.file.readBytes())
    }

    private fun assertThrowsAndLeavesTheFileUnchanged() {
        val before = old.file.readBytes()

        assertThrows(PinRecordError.Keychain::class.java) { PinRecord(context, name).read() }

        assertArrayEquals(before, old.file.readBytes())
    }

    @Test
    fun readReturnsStoredString() {
        assertEquals("com.multithreadedllc.prayercards.microsoft.maui.essentials.preferences", PinRecord.service)
        assertEquals("confidential_access_pin", PinRecord.account)
        old.write("confidential_access_pin", "abc:def")
        val before = old.file.readBytes()

        assertEquals("abc:def", PinRecord(context, name).read())

        assertArrayEquals(before, old.file.readBytes())
    }

    @Test
    fun readReturnsNilWhenNotFound() {
        assertNull(PinRecord(context, name).read())

        assertFalse(old.file.exists())
        assertFalse(old.backup.exists())
        assertFalse(androidKeyStore().containsAlias(name))
    }

    @Test
    fun readReturnsNilWhenTheFileHoldsNoPin() {
        old.write("another_key", "abc:def")

        assertReadsNoPinAndLeavesTheFileUnchanged()
    }

    @Test
    fun readReturnsNilWhenTheFileHoldsNoEntry() {
        old.write("confidential_access_pin", "abc:def")
        old.removeEveryEntry()

        assertReadsNoPinAndLeavesTheFileUnchanged()
    }

    @Test
    fun readThrowsOnOtherStatus() {
        old.write("confidential_access_pin", "abc:def")
        old.deleteMasterKey()

        assertThrowsAndLeavesTheFileUnchanged()

        assertFalse("the read made a new master key", androidKeyStore().containsAlias(name))
    }

    @Test
    fun readThrowsWhenTheStoredValueIsDamaged() {
        old.write("confidential_access_pin", "abc:def")
        old.damageValue()

        assertThrowsAndLeavesTheFileUnchanged()
    }

    @Test
    fun readThrowsWhenTheStoredNameIsDamaged() {
        old.write("confidential_access_pin", "abc:def")
        old.damageName()

        assertThrowsAndLeavesTheFileUnchanged()
    }

    @Test
    fun readThrowsWhenTheFileIsCutShort() {
        old.write("confidential_access_pin", "abc:def")
        old.cutShort()

        assertThrowsAndLeavesTheFileUnchanged()
    }

    @Test
    fun readThrowsWhenTheFileIsEmpty() {
        old.write("confidential_access_pin", "abc:def")
        old.replaceStoredBytes(ByteArray(0))

        assertThrowsAndLeavesTheFileUnchanged()
    }

    @Test
    fun readThrowsWhenAKeysetIsMissing() {
        old.write("confidential_access_pin", "abc:def")
        old.removeOneKeyset()

        assertThrowsAndLeavesTheFileUnchanged()
    }

    @Test
    fun readFindsARecordLeftInTheBackupCopy() {
        old.write("confidential_access_pin", "abc:def")
        val written = old.file.readBytes()
        old.replaceStoredBytes(written, target = old.backup)
        assertFalse(old.file.exists())

        assertEquals("abc:def", PinRecord(context, name).read())
    }
}
