@file:Suppress("DEPRECATION") // The tests write the file as MAUI did, with security-crypto.

package com.multithreadedllc.prayercards.confidential

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.security.KeyStore
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PinRecordTests {
    @get:Rule
    val testName = TestName()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    // Each test's own file and master key alias, so the suite never holds a PIN.
    private val name get() = "PinRecordTests.${testName.methodName}"
    private val file get() = File(context.dataDir, "shared_prefs/$name.xml")
    private val backup get() = File("${file.path}.bak")

    @After
    fun removeTheFileAndItsKey() {
        context.deleteSharedPreferences(name)
        keyStore.deleteEntry(name)
    }

    private fun encryptedPreferences(): SharedPreferences = EncryptedSharedPreferences.create(
        context,
        name,
        MasterKey.Builder(context, name).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
    )

    private fun write(key: String, value: String) {
        assertTrue(encryptedPreferences().edit().putString(key, value).commit())
    }

    /** Puts bytes on disk that the next open reads, not the copy the process holds in memory. */
    private fun replaceStoredBytes(target: File, bytes: ByteArray) {
        context.deleteSharedPreferences(name)
        target.writeBytes(bytes)
    }

    private fun assertReadsNoPinAndLeavesTheFileUnchanged() {
        val before = file.readBytes()

        assertNull(PinRecord(context, name).read())

        assertArrayEquals(before, file.readBytes())
    }

    @Test
    fun readReturnsStoredString() {
        assertEquals("com.multithreadedllc.prayercards.microsoft.maui.essentials.preferences", PinRecord.service)
        assertEquals("confidential_access_pin", PinRecord.account)
        write("confidential_access_pin", "abc:def")
        val before = file.readBytes()

        assertEquals("abc:def", PinRecord(context, name).read())

        assertArrayEquals(before, file.readBytes())
    }

    @Test
    fun readReturnsNilWhenNotFound() {
        assertNull(PinRecord(context, name).read())

        assertFalse(file.exists())
        assertFalse(backup.exists())
        assertFalse(keyStore.containsAlias(name))
    }

    @Test
    fun readReturnsNilWhenTheFileHoldsNoPin() {
        write("another_key", "abc:def")

        assertReadsNoPinAndLeavesTheFileUnchanged()
    }

    @Test
    fun readThrowsOnOtherStatus() {
        write("confidential_access_pin", "abc:def")
        keyStore.deleteEntry(name)

        assertReadsNoPinAndLeavesTheFileUnchanged()
    }

    @Test
    fun readReturnsNilWhenTheStoredValueIsDamaged() {
        write("confidential_access_pin", "abc:def")
        val written = file.readText()
        // The two keysets are stored under names that start "__androidx_security_crypto_", so
        // the one other string is the PIN record.
        val value = Regex("<string name=\"(?!__androidx)[^\"]+\">([^<]+)</string>")
            .find(written)!!.groups[1]!!
        val middle = value.range.first + value.value.length / 2
        val damaged = written.replaceRange(middle, middle + 1, if (written[middle] == 'A') "B" else "A")
        assertNotEquals(written, damaged)
        replaceStoredBytes(file, damaged.encodeToByteArray())

        assertReadsNoPinAndLeavesTheFileUnchanged()
    }

    @Test
    fun readReturnsNilWhenTheFileIsCutShort() {
        write("confidential_access_pin", "abc:def")
        val written = file.readBytes()
        replaceStoredBytes(file, written.copyOf(written.size / 2))

        assertReadsNoPinAndLeavesTheFileUnchanged()
    }

    @Test
    fun readFindsARecordLeftInTheBackupCopy() {
        write("confidential_access_pin", "abc:def")
        val written = file.readBytes()
        replaceStoredBytes(backup, written)
        assertFalse(file.exists())

        assertEquals("abc:def", PinRecord(context, name).read())
    }
}
