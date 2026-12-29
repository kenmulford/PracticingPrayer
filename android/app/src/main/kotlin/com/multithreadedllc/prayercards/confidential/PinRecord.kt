@file:Suppress("DEPRECATION") // security-crypto is the only safe reader of the file MAUI wrote (D8).

package com.multithreadedllc.prayercards.confidential

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.multithreadedllc.prayercards.prayerkit.confidential.PinRecord as PrayerKitPinRecord
import java.io.File

/** The PIN record in the file MAUI SecureStorage wrote, so an upgraded install keeps its PIN. */
class PinRecord(private val context: Context, private val name: String = service) {
    /** The stored record, or null when there is none or the file cannot be read. Blocks. */
    fun read(): String? {
        // MasterKey and EncryptedSharedPreferences both create what is missing.
        val file = File(context.dataDir, "shared_prefs/$name.xml")
        if (!file.exists() && !File("${file.path}.bak").exists()) return null
        // MAUI cleared the file on a failed read. It is left as it is here, so that a passing
        // Keystore failure cannot cost the PIN.
        return try {
            // create() writes new keysets into a file that holds none, which would overwrite a
            // file too damaged to parse.
            val stored = context.getSharedPreferences(name, Context.MODE_PRIVATE)
            if (!keysets.all(stored::contains)) return null
            val masterKey = MasterKey.Builder(context, name)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context,
                name,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            ).getString(account, null)
        } catch (_: Exception) {
            null
        }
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
