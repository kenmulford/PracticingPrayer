package com.multithreadedllc.prayercards.prayerkit.confidential

/** Secure storage in the place of the iOS Keychain, so the PIN record logic runs on the JVM. */
interface SecItemStore {
    fun copyData(service: String, account: String): SecItemResult

    fun update(service: String, account: String, data: ByteArray): SecItemResult

    fun add(service: String, account: String, data: ByteArray): SecItemResult
}

sealed interface SecItemResult {
    /** [data] holds what `copyData` read. From `update` and `add` this answer means the bytes were written. */
    class Found(val data: ByteArray?) : SecItemResult

    data object NotFound : SecItemResult

    class Failed(val cause: Throwable) : SecItemResult
}

// Adds only when there is nothing to update, so a failed update never writes a second item.
internal fun SecItemStore.updateOrAdd(service: String, account: String, data: ByteArray): SecItemResult {
    val updated = update(service, account, data)
    return if (updated == SecItemResult.NotFound) add(service, account, data) else updated
}

sealed class PinRecordError(message: String, cause: Throwable?) : Exception(message, cause) {
    class Keychain(cause: Throwable?) : PinRecordError("The PIN record storage failed", cause)
}

/** The PIN record under the names MAUI SecureStorage wrote it with, so an upgraded install keeps its PIN. */
class PinRecord(private val store: SecItemStore) {
    /**
     * The stored record, or null when there is none. One that cannot be read, or is not text, throws, so that
     * it is never taken for no PIN.
     */
    fun read(): String? = when (val result = store.copyData(service, account)) {
        is SecItemResult.Found -> result.data?.let {
            try {
                it.decodeToString(throwOnInvalidSequence = true)
            } catch (error: CharacterCodingException) {
                throw PinRecordError.Keychain(error)
            }
        }
        SecItemResult.NotFound -> null
        is SecItemResult.Failed -> throw PinRecordError.Keychain(result.cause)
    }

    fun write(record: String) {
        when (val result = store.updateOrAdd(service, account, record.encodeToByteArray())) {
            is SecItemResult.Found -> Unit
            SecItemResult.NotFound -> throw PinRecordError.Keychain(null)
            is SecItemResult.Failed -> throw PinRecordError.Keychain(result.cause)
        }
    }

    companion object {
        const val service = "com.multithreadedllc.prayercards.microsoft.maui.essentials.preferences"
        const val account = "confidential_access_pin"
    }
}
