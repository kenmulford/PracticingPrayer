package com.multithreadedllc.prayercards.prayerkit.backup

import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardTagRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.data.PrayerInteractionRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerRequestRecord
import com.multithreadedllc.prayercards.prayerkit.data.localDateTimeFromTicks
import com.multithreadedllc.prayercards.prayerkit.data.ticks
import com.multithreadedllc.prayercards.prayerkit.sharing.parseStrictJson
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.serialization.SerializationException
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
    val collections: List<HiddenCollection> = emptyList(),
) {
    fun toJSON(): String = buildJsonObject {
        put("SchemaVersion", schemaVersion)
        put("Cards", JsonArray(cards.map { it.json() }))
        put("Prayers", JsonArray(prayers.map { it.json() }))
        put("Interactions", JsonArray(interactions.map { it.json() }))
        put("TagJunctions", JsonArray(tagJunctions.map { it.json() }))
        // Left out when empty, so that such a payload is the one that every app writes.
        if (collections.isNotEmpty()) put("Collections", JsonArray(collections.map { it.json() }))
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
                    collections = optionalList("Collections", ::hiddenCollection),
                )
            }
    }
}

/** The name of a Hidden collection, whose row in the readable database holds a stand-in. */
data class HiddenCollection(val id: Long, val name: String)

// The message holds no date text, because a failure may be logged.
internal sealed class PayloadDateError(message: String) : Exception(message) {
    class Invalid : PayloadDateError("The date is not valid")
}

/** Ticks are wall-clock time with no zone, so no time zone is read. */
internal object PayloadDate {
    private const val FRACTION_DIGITS = 7

    // A formatter writes ASCII digits under every default locale, unless it is given another decimal style.
    private val format = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSSSSSS", Locale.ROOT)

    fun string(ticks: Long): String = format.format(localDateTimeFromTicks(ticks))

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
        // Counted from the first of the month, because iOS runs a day past the end of its month into the next.
        val firstOfMonth =
            LocalDateTime.of(year.toInt(), month.toInt(), 1, hour.toInt(), minute.toInt(), second.toInt())
        return firstOfMonth.plusDays(day - 1).ticks + fraction
    }
}

private fun parsed(json: String): JsonElement =
    parseStrictJson(json) ?: throw SerializationException("The payload is not JSON")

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

    fun <R> optionalList(name: String, decode: (JsonElement) -> R): List<R> =
        if (members[name].let { it == null || it == JsonNull }) emptyList() else list(name, decode)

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

private fun hiddenCollection(element: JsonElement): HiddenCollection =
    with(Members("HiddenCollection", element)) { HiddenCollection(id = long("Id"), name = text("Name")) }

private fun HiddenCollection.json() = buildJsonObject {
    put("Id", id)
    put("Name", name)
}

private fun PrayerCardTagRecord.json() = buildJsonObject {
    put("Id", id)
    put("PrayerCardId", prayerCardId)
    put("PrayerTagId", prayerTagId)
    prayerRequestId?.let { put("PrayerRequestId", it) }
    put("CreatedAt", PayloadDate.string(createdAtTicks))
}
