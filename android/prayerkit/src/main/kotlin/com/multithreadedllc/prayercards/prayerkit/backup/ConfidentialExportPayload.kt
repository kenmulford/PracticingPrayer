package com.multithreadedllc.prayercards.prayerkit.backup

import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardTagRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.data.PrayerInteractionRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerRequestRecord
import com.multithreadedllc.prayercards.prayerkit.data.TicksDate
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The JSON inside `confidential.enc`, in the System.Text.Json shape MAUI writes: PascalCase keys,
 * enums as integers, dates as wall-clock ISO 8601.
 */
data class ConfidentialExportPayload(
    val schemaVersion: Long = 1,
    val cards: List<PrayerCardRecord>,
    val prayers: List<PrayerRequestRecord>,
    val interactions: List<PrayerInteractionRecord>,
    val tagJunctions: List<PrayerCardTagRecord>,
) {
    fun toJSON(): String = buildJsonObject {
        put("SchemaVersion", schemaVersion)
        put("Cards", JsonArray(cards.map { it.json() }))
        put("Prayers", JsonArray(prayers.map { it.json() }))
        put("Interactions", JsonArray(interactions.map { it.json() }))
        put("TagJunctions", JsonArray(tagJunctions.map { it.json() }))
    }.toString()

    companion object {
        /** Throws [SerializationException], which names no value of [json]. */
        fun fromJSON(json: String): ConfidentialExportPayload =
            with(Members("ConfidentialExportPayload", parsed(json))) {
                ConfidentialExportPayload(
                    schemaVersion = long("SchemaVersion"),
                    cards = list("Cards", ::card),
                    prayers = list("Prayers", ::prayer),
                    interactions = list("Interactions", ::interaction),
                    tagJunctions = list("TagJunctions", ::tagJunction),
                )
            }
    }
}

// The message holds no date text, because a failure may be logged.
internal sealed class PayloadDateError(message: String) : Exception(message) {
    class Invalid : PayloadDateError("The date is not valid")
}

/**
 * Ticks are wall-clock time with no zone, so this is integer math on the fields and reads no time
 * zone. No text is formatted by the default locale, which can write other digits.
 */
internal object PayloadDate {
    private const val TICKS_PER_SECOND = 10_000_000L
    private const val SECONDS_PER_DAY = 86_400L
    private const val FRACTION_DIGITS = 7

    fun string(ticks: Long): String {
        val sinceUnix = ticks - TicksDate.unixEpochTicks
        val seconds = sinceUnix.floorDiv(TICKS_PER_SECOND)
        val secondOfDay = seconds.mod(SECONDS_PER_DAY)
        val (year, month, day) = civil(seconds.floorDiv(SECONDS_PER_DAY))
        fun Long.digits(count: Int) = toString().padStart(count, '0')
        return "${year.digits(4)}-${month.digits(2)}-${day.digits(2)}T${(secondOfDay / 3600).digits(2)}:" +
            "${(secondOfDay % 3600 / 60).digits(2)}:${(secondOfDay % 60).digits(2)}." +
            sinceUnix.mod(TICKS_PER_SECOND).digits(FRACTION_DIGITS)
    }

    /** Reads `yyyy-MM-ddTHH:mm:ss` with 0 to 7 fraction digits; a trailing `Z` or `+hh:mm` is dropped. */
    fun ticks(text: String): Long {
        fun valid(condition: Boolean) {
            if (!condition) throw PayloadDateError.Invalid()
        }
        // Only ASCII digits, so no sign and no digit of another script.
        fun number(from: Int, until: Int): Long {
            var value = 0L
            for (index in from until until) {
                valid(text[index] in '0'..'9')
                value = value * 10 + (text[index] - '0')
            }
            return value
        }

        valid(
            text.length >= 19 && text[4] == '-' && text[7] == '-' && (text[10] == 'T' || text[10] == ' ') &&
                text[13] == ':' && text[16] == ':',
        )
        val year = number(0, 4)
        val month = number(5, 7)
        val day = number(8, 10)
        val hour = number(11, 13)
        val minute = number(14, 16)
        val second = number(17, 19)
        valid(month in 1..12 && day in 1..31 && hour < 24 && minute < 60 && second < 60)

        var fraction = 0L
        if (text.length > 19 && text[19] == '.') {
            val digits = text.drop(20).takeWhile { it in '0'..'9' }
            valid(digits.isNotEmpty())
            fraction = digits.take(FRACTION_DIGITS).padEnd(FRACTION_DIGITS, '0').toLong()
        }
        val seconds = days(year, month, day) * SECONDS_PER_DAY + hour * 3600 + minute * 60 + second
        return TicksDate.unixEpochTicks + seconds * TICKS_PER_SECOND + fraction
    }

    /** Days since 1970-01-01 for a proleptic Gregorian date. */
    private fun days(y: Long, m: Long, d: Long): Long {
        val year = if (m <= 2) y - 1 else y
        val era = year.floorDiv(400L)
        val yoe = year - era * 400
        val doy = (153 * (m + (if (m > 2) -3 else 9)) + 2) / 5 + d - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146_097 + doe - 719_468
    }

    private fun civil(days: Long): Triple<Long, Long, Long> {
        val z = days + 719_468
        val era = z.floorDiv(146_097L)
        val doe = z - era * 146_097
        val yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val day = doy - (153 * mp + 2) / 5 + 1
        val month = if (mp < 10) mp + 3 else mp - 9
        return Triple(yoe + era * 400 + (if (month <= 2) 1 else 0), month, day)
    }
}

private val literal = Regex("true|false|null|-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][+-]?[0-9]+)?")

// The parser's own message quotes the input, so it is replaced and not kept as the cause.
private fun parsed(json: String): JsonElement {
    fun notJson() = SerializationException("The payload is not JSON")
    val root = try {
        Json.parseToJsonElement(json)
    } catch (_: IllegalArgumentException) {
        throw notJson()
    }
    // The parser takes any unquoted word as a value, so each one is checked against JSON's literals.
    val pending = ArrayDeque(listOf(root))
    while (pending.isNotEmpty()) {
        when (val element = pending.removeLast()) {
            is JsonObject -> pending.addAll(element.values)
            is JsonArray -> pending.addAll(element)
            is JsonPrimitive -> if (!element.isString && !literal.matches(element.content)) throw notJson()
        }
    }
    return root
}

/**
 * The members of one JSON object. An error names [record] and the member and never a value, because
 * the JSON holds what the person protected.
 */
private class Members(private val record: String, element: JsonElement) {
    private val members = element as? JsonObject ?: throw SerializationException("$record is not an object")

    fun invalid(name: String) = SerializationException("$record.$name is not valid")

    private fun primitive(name: String): JsonPrimitive? = when (val value = members[name]) {
        null, JsonNull -> null
        is JsonPrimitive -> value
        else -> throw invalid(name)
    }

    /** A number or a boolean, which JSON writes without quotes. */
    private fun <T : Any> unquoted(name: String, convert: (String) -> T?): T? =
        primitive(name)?.let { value -> value.takeUnless { it.isString }?.content?.let(convert) ?: throw invalid(name) }

    fun optionalLong(name: String): Long? = unquoted(name, String::toLongOrNull)

    fun long(name: String): Long = optionalLong(name) ?: throw invalid(name)

    fun optionalBoolean(name: String): Boolean? = unquoted(name, String::toBooleanStrictOrNull)

    fun boolean(name: String): Boolean = optionalBoolean(name) ?: throw invalid(name)

    fun optionalText(name: String): String? =
        primitive(name)?.let { if (it.isString) it.content else throw invalid(name) }

    fun text(name: String): String = optionalText(name) ?: throw invalid(name)

    fun optionalTicks(name: String): Long? = optionalText(name)?.let {
        try {
            PayloadDate.ticks(it)
        } catch (_: PayloadDateError) {
            throw invalid(name)
        }
    }

    fun ticks(name: String): Long = optionalTicks(name) ?: throw invalid(name)

    fun <R> list(name: String, decode: (JsonElement) -> R): List<R> =
        (members[name] as? JsonArray ?: throw invalid(name)).map(decode)

    fun prayerFrequency(name: String): PrayerFrequency {
        val raw = long(name)
        return PrayerFrequency.entries.firstOrNull { it.rawValue == raw } ?: throw invalid(name)
    }

    fun optionalProtectionMode(name: String): CardProtectionMode? = optionalLong(name)?.let { raw ->
        CardProtectionMode.entries.firstOrNull { it.rawValue == raw } ?: throw invalid(name)
    }
}

private fun card(element: JsonElement): PrayerCardRecord = with(Members("PrayerCardRecord", element)) {
    PrayerCardRecord(
        id = long("Id"),
        title = text("Title"),
        canNotify = boolean("CanNotify"),
        prayerFrequency = prayerFrequency("PrayerFrequency"),
        isAnswered = boolean("IsAnswered"),
        isFavorite = boolean("IsFavorite"),
        isSystem = optionalBoolean("IsSystem"),
        isImported = optionalBoolean("IsImported"),
        protectionMode = optionalProtectionMode("ProtectionMode"),
        boxId = optionalLong("BoxId"),
        preArchiveBoxId = optionalLong("PreArchiveBoxId"),
        systemKey = optionalText("SystemKey"),
        createdAtTicks = ticks("CreatedAt"),
        updatedAtTicks = ticks("UpdatedAt"),
    )
}

private fun PrayerCardRecord.json() = buildJsonObject {
    put("Id", id)
    put("Title", title)
    put("CanNotify", canNotify)
    put("PrayerFrequency", prayerFrequency.rawValue)
    put("IsAnswered", isAnswered)
    put("IsFavorite", isFavorite)
    isSystem?.let { put("IsSystem", it) }
    isImported?.let { put("IsImported", it) }
    protectionMode?.let { put("ProtectionMode", it.rawValue) }
    boxId?.let { put("BoxId", it) }
    preArchiveBoxId?.let { put("PreArchiveBoxId", it) }
    systemKey?.let { put("SystemKey", it) }
    put("CreatedAt", PayloadDate.string(createdAtTicks))
    put("UpdatedAt", PayloadDate.string(updatedAtTicks))
}

private fun prayer(element: JsonElement): PrayerRequestRecord = with(Members("PrayerRequestRecord", element)) {
    PrayerRequestRecord(
        id = long("Id"),
        prayerCardId = long("PrayerCardId"),
        title = text("Title"),
        details = optionalText("Details"),
        canNotify = boolean("CanNotify"),
        prayerFrequency = prayerFrequency("PrayerFrequency"),
        isAnswered = boolean("IsAnswered"),
        answeredAtTicks = optionalTicks("AnsweredAt"),
        notifyHour = optionalLong("NotifyHour"),
        notifyMinute = optionalLong("NotifyMinute"),
        notifyDayOfWeek = optionalLong("NotifyDayOfWeek"),
        notifyDayOfMonth = optionalLong("NotifyDayOfMonth"),
        notifyDateTicks = optionalTicks("NotifyDate"),
        isImported = optionalBoolean("IsImported"),
        createdAtTicks = ticks("CreatedAt"),
        updatedAtTicks = ticks("UpdatedAt"),
    )
}

private fun PrayerRequestRecord.json() = buildJsonObject {
    put("Id", id)
    put("PrayerCardId", prayerCardId)
    put("Title", title)
    details?.let { put("Details", it) }
    put("CanNotify", canNotify)
    put("PrayerFrequency", prayerFrequency.rawValue)
    notifyHour?.let { put("NotifyHour", it) }
    notifyMinute?.let { put("NotifyMinute", it) }
    notifyDayOfWeek?.let { put("NotifyDayOfWeek", it) }
    notifyDayOfMonth?.let { put("NotifyDayOfMonth", it) }
    notifyDateTicks?.let { put("NotifyDate", PayloadDate.string(it)) }
    isImported?.let { put("IsImported", it) }
    put("IsAnswered", isAnswered)
    answeredAtTicks?.let { put("AnsweredAt", PayloadDate.string(it)) }
    put("CreatedAt", PayloadDate.string(createdAtTicks))
    put("UpdatedAt", PayloadDate.string(updatedAtTicks))
}

private fun interaction(element: JsonElement): PrayerInteractionRecord =
    with(Members("PrayerInteractionRecord", element)) {
        PrayerInteractionRecord(
            id = long("Id"),
            prayerId = long("PrayerId"),
            interactionType = text("InteractionType"),
            interactionAtTicks = ticks("InteractionAt"),
            createdAtTicks = ticks("CreatedAt"),
            updatedAtTicks = ticks("UpdatedAt"),
        )
    }

private fun PrayerInteractionRecord.json() = buildJsonObject {
    put("Id", id)
    put("PrayerId", prayerId)
    put("InteractionType", interactionType)
    put("InteractionAt", PayloadDate.string(interactionAtTicks))
    put("CreatedAt", PayloadDate.string(createdAtTicks))
    put("UpdatedAt", PayloadDate.string(updatedAtTicks))
}

private fun tagJunction(element: JsonElement): PrayerCardTagRecord =
    with(Members("PrayerCardTagRecord", element)) {
        PrayerCardTagRecord(
            id = long("Id"),
            prayerCardId = long("PrayerCardId"),
            prayerTagId = long("PrayerTagId"),
            prayerRequestId = optionalLong("PrayerRequestId"),
            createdAtTicks = ticks("CreatedAt"),
        )
    }

private fun PrayerCardTagRecord.json() = buildJsonObject {
    put("Id", id)
    put("PrayerCardId", prayerCardId)
    put("PrayerTagId", prayerTagId)
    prayerRequestId?.let { put("PrayerRequestId", it) }
    put("CreatedAt", PayloadDate.string(createdAtTicks))
}
