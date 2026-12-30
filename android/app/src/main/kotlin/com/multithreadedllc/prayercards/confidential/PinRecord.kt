@file:Suppress("DEPRECATION") // security-crypto is the only safe reader of the file MAUI wrote (D8).

package com.multithreadedllc.prayercards.confidential

import android.content.Context
import android.util.Xml
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.multithreadedllc.prayercards.prayerkit.confidential.PinRecord as PrayerKitPinRecord
import com.multithreadedllc.prayercards.prayerkit.confidential.PinRecordError
import java.io.File
import java.security.KeyStore
import org.xmlpull.v1.XmlPullParser

/** The PIN record in the file MAUI SecureStorage wrote, so an upgraded install keeps its PIN. */
class PinRecord(private val context: Context, private val name: String = service) {
    /**
     * The stored record, or null when there is no file, the file holds no entry or it holds no PIN. Throws
     * [PinRecordError.Keychain] for a file that cannot be read. Blocks.
     *
     * MAUI cleared the file on a failed read. It is left as it is here, so that a passing Keystore
     * failure cannot cost the PIN.
     */
    fun read(): String? = try {
        stored()
    } catch (error: Exception) {
        throw PinRecordError.Keychain(error)
    }

    private fun stored(): String? {
        val file = File(context.dataDir, "shared_prefs/$name.xml")
        // SharedPreferences reads the backup of a write that never finished in place of the file.
        val onDisk = sequenceOf(File("${file.path}.bak"), file).firstOrNull { it.exists() } ?: return null
        // 1.7.2 leaves a file like this after it clears one it cannot open.
        if (entryCount(onDisk) == 0) return null

        // MasterKey and EncryptedSharedPreferences both create what is missing, and create() writes new
        // keysets into a file that holds none.
        val entries = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        check(keysets.all(entries::contains)) { "The 1.7.2 file does not hold both keysets" }
        check(KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.containsAlias(name)) {
            "The 1.7.2 master key is gone"
        }
        val masterKey = MasterKey.Builder(context, name)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        val decrypted = EncryptedSharedPreferences.create(
            context,
            name,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
        decrypted.getString(account, null)?.let { return it }
        // A damaged name reads as no PIN, so every entry has to decrypt before that is the answer.
        decrypted.all
        return null
    }

    // SharedPreferences answers a file it cannot parse as an empty one, so only a parse here tells them apart.
    private fun entryCount(file: File): Int = file.inputStream().use { stream ->
        val parser = Xml.newPullParser()
        parser.setInput(stream, null)
        var entries = 0
        var isWhole = false
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType == XmlPullParser.START_TAG && parser.depth == 2) entries++
            if (parser.eventType == XmlPullParser.END_TAG && parser.depth == 1) isWhole = parser.name == "map"
        }
        check(isWhole) { "The 1.7.2 file is cut short or not well formed" }
        entries
    }

    companion object {
        /** MAUI SecureStorage's file name, which is also its master key alias. */
        const val service = PrayerKitPinRecord.service
        const val account = PrayerKitPinRecord.account

        private val keysets = listOf(
            "__androidx_security_crypto_encrypted_prefs_key_keyset__",
            "__androidx_security_crypto_encrypted_prefs_value_keyset__",
        )
    }
}
