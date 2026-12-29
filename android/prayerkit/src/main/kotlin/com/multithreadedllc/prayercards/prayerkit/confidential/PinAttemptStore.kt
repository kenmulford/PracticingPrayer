package com.multithreadedllc.prayercards.prayerkit.confidential

import java.time.Instant
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

data class PinAttemptState(
    val failures: Int,
    val lockedUntil: Instant?,
    /** Lockout length and the boot-relative monotonic reading when it was armed; they outlast wall-clock changes. */
    val lockSeconds: Double? = null,
    val armedMonotonic: Double? = null,
    /** The boot that [armedMonotonic] was read in; the reading means nothing in any other. */
    val armedBootCount: Int? = null,
) {
    companion object {
        val cleared = PinAttemptState(failures = 0, lockedUntil = null)
    }
}

sealed class PinAttemptStoreError(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class Keychain(cause: Throwable?) : PinAttemptStoreError("The attempt record storage failed", cause)

    // Never given a cause, because a JSON parser's message quotes the stored text.
    class Malformed : PinAttemptStoreError("The attempt record cannot be read")
}

/** The failed-attempt counter in secure storage, beside the PIN record, so it survives a restart. */
class PinAttemptStore(private val store: SecItemStore) {
    fun read(): PinAttemptState = when (val result = store.copyData(service, account)) {
        is SecItemResult.Found -> decode(result.data ?: throw PinAttemptStoreError.Malformed())
        SecItemResult.NotFound -> PinAttemptState.cleared
        is SecItemResult.Failed -> throw PinAttemptStoreError.Keychain(result.cause)
    }

    fun write(state: PinAttemptState) {
        when (val result = store.updateOrAdd(service, account, encode(state))) {
            is SecItemResult.Found -> Unit
            SecItemResult.NotFound -> throw PinAttemptStoreError.Keychain(null)
            is SecItemResult.Failed -> throw PinAttemptStoreError.Keychain(result.cause)
        }
    }

    // The keys and the whole-second UTC date are the form the iOS app stores, which has no armedBootCount.
    private fun encode(state: PinAttemptState): ByteArray = buildJsonObject {
        put("failures", state.failures)
        put("lockedUntil", state.lockedUntil?.truncatedTo(ChronoUnit.SECONDS)?.toString())
        state.lockSeconds?.let { put("lockSeconds", it) }
        state.armedMonotonic?.let { put("armedMonotonic", it) }
        state.armedBootCount?.let { put("armedBootCount", it) }
    }.toString().encodeToByteArray()

    private fun decode(data: ByteArray): PinAttemptState {
        val record = try {
            Json.parseToJsonElement(data.decodeToString(throwOnInvalidSequence = true)) as? JsonObject
        } catch (_: CharacterCodingException) {
            null
        } catch (_: SerializationException) {
            null
        } ?: throw PinAttemptStoreError.Malformed()
        return PinAttemptState(
            failures = record.optional("failures", ::integer) ?: throw PinAttemptStoreError.Malformed(),
            lockedUntil = record.optional("lockedUntil") { if (it.isString) date(it.content) else null },
            lockSeconds = record.optional("lockSeconds", ::number),
            armedMonotonic = record.optional("armedMonotonic", ::number),
            armedBootCount = record.optional("armedBootCount", ::integer),
        )
    }

    // Null for a key that is absent or JSON null. A value that [convert] refuses makes the record malformed.
    private fun <T : Any> JsonObject.optional(key: String, convert: (JsonPrimitive) -> T?): T? {
        val element = this[key]
        if (element == null || element == JsonNull) return null
        return (element as? JsonPrimitive)?.let(convert) ?: throw PinAttemptStoreError.Malformed()
    }

    private fun integer(value: JsonPrimitive): Int? = if (value.isString) null else value.intOrNull

    private fun number(value: JsonPrimitive): Double? =
        if (value.isString) null else value.doubleOrNull?.takeIf { it.isFinite() }

    private fun date(text: String): Instant? = try {
        Instant.parse(text)
    } catch (_: DateTimeParseException) {
        null
    }

    companion object {
        const val service = PinRecord.service
        const val account = "confidential_pin_attempts"
    }
}
