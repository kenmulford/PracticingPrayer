package com.multithreadedllc.prayercards.confidential

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.system.Os
import com.multithreadedllc.prayercards.prayerkit.confidential.PinRecord as PrayerKitPinRecord
import com.multithreadedllc.prayercards.prayerkit.confidential.SecItemResult
import com.multithreadedllc.prayercards.prayerkit.confidential.SecItemStore
import java.io.File
import java.io.FileOutputStream
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The app's own PIN record and attempt state, in the place of the iOS Keychain: one file for each service and
 * account, holding the IV and the AES-256-GCM ciphertext under a key in the Android Keystore. With no file yet,
 * the PIN record is moved from [oldRecord], the 1.7.2 file, by the first read. Every call blocks.
 *
 * [folder] is lazy because `Context.noBackupFilesDir` creates it, and building the store does no file work.
 * [keyAlias] is never the 1.7.2 master key's, which generating a key under it would replace.
 */
class SystemSecItemStore(
    private val folder: Lazy<File>,
    private val oldRecord: () -> String?,
    private val keyAlias: String = "com.multithreadedllc.prayercards.pin_record",
    private val readBack: (File) -> ByteArray = File::readBytes,
) : SecItemStore {
    // One lock for all three, so that a move cannot rename the old record over a newly set one.
    @Synchronized
    override fun copyData(service: String, account: String): SecItemResult = answer {
        val file = file(service, account)
        when {
            file.exists() -> SecItemResult.Found(open(file.readBytes()))
            account == PrayerKitPinRecord.account -> move(file)
            else -> SecItemResult.NotFound
        }
    }

    @Synchronized
    override fun update(service: String, account: String, data: ByteArray): SecItemResult = answer {
        val file = file(service, account)
        checkPinCanBeRead(file, account)
        if (!file.exists()) return@answer SecItemResult.NotFound
        save(file, data)
        SecItemResult.Found(null)
    }

    @Synchronized
    override fun add(service: String, account: String, data: ByteArray): SecItemResult = answer {
        val file = file(service, account)
        checkPinCanBeRead(file, account)
        // As the Keychain refuses a duplicate item.
        check(!file.exists()) { "The item is already stored" }
        save(file, data)
        SecItemResult.Found(null)
    }

    private inline fun answer(body: () -> SecItemResult): SecItemResult = try {
        body()
    } catch (error: Exception) {
        SecItemResult.Failed(error)
    }

    private fun file(service: String, account: String) = File(folder.value, "$service.$account")

    private fun move(file: File): SecItemResult {
        val data = oldRecord()?.encodeToByteArray() ?: return SecItemResult.NotFound
        try {
            save(file, data)
        } catch (_: Exception) {
            // Not moved, so the next read tries again. The 1.7.2 record is still the one to answer.
        }
        return SecItemResult.Found(data)
    }

    // A new PIN must never replace a record that could not be checked.
    private fun checkPinCanBeRead(file: File, account: String) {
        if (account != PrayerKitPinRecord.account) return
        if (file.exists()) open(file.readBytes()) else oldRecord()
    }

    // Only a copy that reads back equal gets the file's name, and a leftover temporary file is never read.
    private fun save(file: File, data: ByteArray) {
        val temporary = File("${file.path}.tmp")
        FileOutputStream(temporary).use {
            it.write(seal(data))
            it.fd.sync()
        }
        check(open(readBack(temporary)).contentEquals(data)) { "The stored item did not read back as written" }
        Os.rename(temporary.path, file.path)
    }

    private fun seal(data: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, keyToSealWith())
        val sealed = cipher.doFinal(data)
        return cipher.iv + sealed
    }

    private fun open(sealed: ByteArray): ByteArray {
        val key = checkNotNull(storedKey(keyStore())) { "The key of the stored item is gone" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        // A file too short to hold an IV fails here.
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, sealed, 0, IV_BYTES))
        return cipher.doFinal(sealed, IV_BYTES, sealed.size - IV_BYTES)
    }

    private fun keyStore() = KeyStore.getInstance(PROVIDER).apply { load(null) }

    private fun storedKey(keyStore: KeyStore) = keyStore.getKey(keyAlias, null) as SecretKey?

    private fun keyToSealWith(): SecretKey {
        val keyStore = keyStore()
        // Asked by name, because generating over a key that is there replaces it.
        if (keyStore.containsAlias(keyAlias)) return checkNotNull(storedKey(keyStore))
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        // No user authentication, so that the key works on a device with no screen lock.
        generator.init(
            KeyGenParameterSpec
                .Builder(keyAlias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(KEY_BITS)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val KEY_BITS = 256
        const val IV_BYTES = 12
        const val TAG_BITS = 128
    }
}
