@file:Suppress("DEPRECATION") // The tests write the file as MAUI did, with security-crypto.

package com.multithreadedllc.prayercards.confidential

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.io.File
import java.security.KeyStore
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue

internal fun androidKeyStore(): KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

/** A file as MAUI SecureStorage wrote it, under a test's own name, which is also its master key alias. */
internal class OldPinFile(private val context: Context, val name: String) {
    val file = File(context.dataDir, "shared_prefs/$name.xml")
    val backup = File("${file.path}.bak")

    private fun encryptedPreferences(): SharedPreferences = EncryptedSharedPreferences.create(
        context,
        name,
        MasterKey.Builder(context, name).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
    )

    private fun preferences() = context.getSharedPreferences(name, Context.MODE_PRIVATE)

    fun write(key: String, value: String) {
        assertTrue(encryptedPreferences().edit().putString(key, value).commit())
    }

    /** Puts bytes on disk that the next open reads, not the copy the process holds in memory. */
    fun replaceStoredBytes(bytes: ByteArray, target: File = file) {
        context.deleteSharedPreferences(name)
        target.writeBytes(bytes)
    }

    /** What 1.7.2 left after it cleared a file it could not open: no entry, not even a keyset. */
    fun removeEveryEntry() {
        assertTrue(preferences().edit().clear().commit())
    }

    fun removeOneKeyset() {
        assertTrue(preferences().edit().remove("__androidx_security_crypto_encrypted_prefs_key_keyset__").commit())
    }

    fun cutShort() {
        val written = file.readBytes()
        replaceStoredBytes(written.copyOf(written.size / 2))
    }

    fun damageValue() = damage(group = 2)

    fun damageName() = damage(group = 1)

    // The two keysets are stored under names that start "__androidx_security_crypto_", so the one
    // other string is the record.
    private fun damage(group: Int) {
        val written = file.readText()
        val part = Regex("<string name=\"((?!__androidx)[^\"]+)\">([^<]+)</string>")
            .find(written)!!.groups[group]!!
        val middle = part.range.first + part.value.length / 2
        val damaged = written.replaceRange(middle, middle + 1, if (written[middle] == 'A') "B" else "A")
        assertNotEquals(written, damaged)
        replaceStoredBytes(damaged.encodeToByteArray())
    }

    fun deleteMasterKey() = androidKeyStore().deleteEntry(name)

    fun remove() {
        context.deleteSharedPreferences(name)
        deleteMasterKey()
    }
}
