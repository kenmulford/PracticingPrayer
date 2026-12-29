package com.multithreadedllc.prayercards.prayerkit.sharing

import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerRequestRecord
import kotlin.io.encoding.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

data class SharedPrayer(val title: String, val notes: String?)

sealed interface SharePayload {
    data class Request(val prayer: SharedPrayer) : SharePayload

    data class Card(val title: String, val requests: List<SharedPrayer>) : SharePayload
}

sealed interface ShareDecodeResult {
    data class Payload(val payload: SharePayload) : ShareDecodeResult

    data object NewerVersion : ShareDecodeResult

    data object Invalid : ShareDecodeResult

    data object Empty : ShareDecodeResult

    data object NotAShareLink : ShareDecodeResult
}

sealed interface ShareEncoding {
    data class Link(val url: String) : ShareEncoding

    /** Raw gzip JSON, the `.prayercard` file body. */
    class File(val data: ByteArray) : ShareEncoding {
        override fun equals(other: Any?) = other is File && data.contentEquals(other.data)

        override fun hashCode() = data.contentHashCode()
    }
}

/** Port of the MAUI `DeepLinkService` wire format; `contracts/share` holds the cross-platform fixtures. */
object ShareCodec {
    const val maxLinkLength = 1800

    /** Largest `.prayercard` file `decode(file)` accepts; callers check the size before reading it. */
    const val maxFileBytes = Gzip.maxShareBytes

    private const val BASE_URL = "https://$SHARE_HOST/share"

    private val payloadCharacters = (('A'..'Z') + ('a'..'z') + ('0'..'9') + '-' + '_' + '.').toSet()

    private class WireRequest(val title: String?, val notes: String?)

    private class WireCard(val title: String?, val requests: List<WireRequest?>?)

    private class WireTypeError : Exception()

    // Encode

    fun encode(payload: SharePayload): ShareEncoding {
        val gzip = Gzip.compress(json(payload))
        val path = when (payload) {
            is SharePayload.Request -> "r"
            is SharePayload.Card -> "c"
        }
        val link = "$BASE_URL/$path?v=2&d=z.${base64URL(gzip)}"
        return if (link.length <= maxLinkLength) ShareEncoding.Link(link) else ShareEncoding.File(gzip)
    }

    fun encode(request: PrayerRequestRecord): ShareEncoding =
        encode(SharePayload.Request(SharedPrayer(request.title, request.details)))

    fun encode(card: PrayerCardRecord, prayers: List<PrayerRequestRecord>): ShareEncoding =
        encode(SharePayload.Card(card.title, prayers.map { SharedPrayer(it.title, it.details) }))

    internal fun json(payload: SharePayload): ByteArray {
        fun text(value: String) = JsonPrimitive(TextNormalization.normalizeQuotes(value))
        // The keys are in the sorted order that Swift writes.
        fun wire(prayer: SharedPrayer) =
            JsonObject(mapOf("notes" to text(prayer.notes.orEmpty()), "title" to text(prayer.title)))
        val root = when (payload) {
            is SharePayload.Request -> wire(payload.prayer)
            is SharePayload.Card ->
                JsonObject(mapOf("requests" to JsonArray(payload.requests.map(::wire)), "title" to text(payload.title)))
        }
        return root.toString().encodeToByteArray()
    }

    // Decode

    fun decode(file: ByteArray): ShareDecodeResult = decodeJson(inflate(file)) { root ->
        if (root is JsonObject && "requests" in root) stageCard(wireCard(root)) else stageRequest(wireRequest(root))
    }

    fun decode(link: String): ShareDecodeResult {
        val parts = LinkParts(link)
        if (parts.host?.lowercase() != SHARE_HOST) return ShareDecodeResult.NotAShareLink

        // As `HttpUtility.ParseQueryString` reads it: `+` is a space, and the first of a repeated key wins.
        val query = parts.queryItems(plusIsSpace = true).asReversed().toMap()
        val version = query["v"]?.trim { it.isUnicodeWhitespace() }?.toLongOrNull()
        if (version != null && version > 2) return ShareDecodeResult.NewerVersion

        val path = parts.path.trimEnd('/')
        if (path != "/share/r" && path != "/share/c") return ShareDecodeResult.NotAShareLink
        val isRequest = path == "/share/r"

        val payload = query["d"]
        if (payload != null && !payload.isAllWhitespace()) {
            return decodeJson(decodePayload(payload)) { root ->
                if (isRequest) stageRequest(wireRequest(root)) else stageCard(wireCard(root))
            }
        }

        if (isRequest) {
            val title = query["title"]
            if (title == null || title.isAllWhitespace()) return ShareDecodeResult.NotAShareLink
            return stageRequest(WireRequest(title, query["notes"]))
        }
        val requests = query["requests"]
        if (requests == null || requests.isAllWhitespace()) return ShareDecodeResult.NotAShareLink
        return decodeJson(fromBase64URL(requests)) { root ->
            stageCard(WireCard(query["title"], wireRequests(root)))
        }
    }

    // Wire format

    private fun decodeJson(data: ByteArray?, stage: (JsonElement) -> ShareDecodeResult): ShareDecodeResult {
        val root = data?.let(::parse) ?: return ShareDecodeResult.Invalid
        return try {
            stage(root)
        } catch (_: WireTypeError) {
            ShareDecodeResult.Invalid
        }
    }

    private fun parse(data: ByteArray): JsonElement? =
        try {
            val text = data.decodeToString(throwOnInvalidSequence = true).removePrefix("\uFEFF")
            parseStrictJson(text)
        } catch (_: CharacterCodingException) {
            null
        }

    private fun string(element: JsonElement?): String? = when {
        element == null || element is JsonNull -> null
        element is JsonPrimitive && element.isString -> element.content
        else -> throw WireTypeError()
    }

    private fun wireRequest(element: JsonElement): WireRequest {
        val fields = element as? JsonObject ?: throw WireTypeError()
        return WireRequest(string(fields["title"]), string(fields["notes"]))
    }

    private fun wireRequests(element: JsonElement): List<WireRequest?> {
        val array = element as? JsonArray ?: throw WireTypeError()
        return array.map { if (it is JsonNull) null else wireRequest(it) }
    }

    private fun wireCard(element: JsonElement): WireCard {
        val fields = element as? JsonObject ?: throw WireTypeError()
        val requests = fields["requests"]?.takeUnless { it is JsonNull }
        return WireCard(string(fields["title"]), requests?.let(::wireRequests))
    }

    // Staging

    private fun stageRequest(request: WireRequest): ShareDecodeResult {
        val prayer = sharedPrayer(request) ?: return ShareDecodeResult.Empty
        return ShareDecodeResult.Payload(SharePayload.Request(prayer))
    }

    private fun stageCard(card: WireCard): ShareDecodeResult {
        val title = card.title
        if (title == null || title.isAllWhitespace()) return ShareDecodeResult.Empty
        val prayers = card.requests.orEmpty().mapNotNull { request -> request?.let(::sharedPrayer) }
        if (prayers.isEmpty()) return ShareDecodeResult.Empty
        return ShareDecodeResult.Payload(SharePayload.Card(TextNormalization.normalizeQuotes(title), prayers))
    }

    private fun sharedPrayer(request: WireRequest): SharedPrayer? {
        val title = request.title
        if (title == null || title.isAllWhitespace()) return null
        val notes = request.notes?.takeUnless { it.isEmpty() }
        return SharedPrayer(
            title = TextNormalization.normalizeQuotes(title),
            notes = notes?.let(TextNormalization::normalizeQuotes),
        )
    }

    // Helpers

    /** Drops trailing characters that messaging apps append when they URL-encode the fallback text into `d=`. */
    private fun decodePayload(payload: String): ByteArray? {
        val prefix = payload.takeWhile { it in payloadCharacters }
        if (!prefix.startsWith("z.")) return fromBase64URL(prefix)
        return fromBase64URL(prefix.removePrefix("z."))?.let(::inflate)
    }

    private fun inflate(data: ByteArray): ByteArray? =
        try {
            Gzip.decompress(data)
        } catch (_: GzipError) {
            null
        }

    internal fun base64URL(data: ByteArray): String =
        Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT).encode(data)

    private fun fromBase64URL(text: String): ByteArray? {
        val base64 = text.replace('-', '+').replace('_', '/')
        val padding = when (base64.length % 4) {
            2 -> "=="
            3 -> "="
            else -> ""
        }
        return try {
            Base64.decode(base64 + padding)
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}

// The depth `JSONSerialization` reads to on iOS.
private const val MAX_JSON_DEPTH = 512
private val jsonNumber = Regex("-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][+-]?[0-9]+)?")

/** [text] as JSON, or null when it is not. No failure is kept, because a parser's message quotes its input. */
internal fun parseStrictJson(text: String): JsonElement? =
    try {
        Json.parseToJsonElement(text).takeIf { isStrictJson(it, depth = 0) }
    } catch (_: Exception) {
        null
    } catch (_: StackOverflowError) {
        null
    }

// `parseToJsonElement` takes any bare word as a value, so each one is checked against JSON's literals.
private fun isStrictJson(element: JsonElement, depth: Int): Boolean = when (element) {
    is JsonObject -> depth < MAX_JSON_DEPTH && element.values.all { isStrictJson(it, depth + 1) }
    is JsonArray -> depth < MAX_JSON_DEPTH && element.all { isStrictJson(it, depth + 1) }
    is JsonPrimitive -> element.isString || element is JsonNull || element.content == "true" ||
        element.content == "false" || jsonNumber.matches(element.content)
}
