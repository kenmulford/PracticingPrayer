package com.multithreadedllc.prayercards.prayerkit.sharing

import com.multithreadedllc.prayercards.prayerkit.data.TextOrder

enum class ImportBreadcrumbToken { Oversized, UnsupportedType, EmptyText }

/** Picks the shared text from whatever representation the host app delivered. */
object SharePayloadClassifier {
    const val maxPayloadBytes = 262_144

    sealed interface Result {
        data class Text(val text: String) : Result

        data class Failure(val token: ImportBreadcrumbToken) : Result
    }

    fun classify(plainString: String?, attributedString: String?, rawBytes: ByteArray?): Result {
        val text = plainString ?: attributedString ?: run {
            if (rawBytes == null) return Result.Failure(ImportBreadcrumbToken.UnsupportedType)
            if (rawBytes.size > maxPayloadBytes) return Result.Failure(ImportBreadcrumbToken.Oversized)
            try {
                // Foundation drops a byte order mark as it decodes, and Kotlin keeps it.
                rawBytes.decodeToString(throwOnInvalidSequence = true).removePrefix("\uFEFF")
            } catch (_: CharacterCodingException) {
                return Result.Failure(ImportBreadcrumbToken.UnsupportedType)
            }
        }
        if (text.isAllWhitespace()) return Result.Failure(ImportBreadcrumbToken.EmptyText)
        // So composed and decomposed text make one prayer.
        val composed = TextOrder.composed(text)
        if (composed.encodeToByteArray().size > maxPayloadBytes) {
            return Result.Failure(ImportBreadcrumbToken.Oversized)
        }
        return Result.Text(composed)
    }
}
