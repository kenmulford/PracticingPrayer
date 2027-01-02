package com.multithreadedllc.prayercards.prayerkit.backup

import com.multithreadedllc.prayercards.prayerkit.backupFile
import com.multithreadedllc.prayercards.prayerkit.data.localDateTimeFromTicks
import com.multithreadedllc.prayercards.prayerkit.data.ticks
import java.time.LocalDateTime
import java.util.Locale
import java.util.TimeZone
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

private val lists = listOf("Cards", "Prayers", "Interactions", "TagJunctions")

private val requiredMembers = mapOf(
    "Cards" to listOf(
        "Id", "Title", "CanNotify", "PrayerFrequency", "IsAnswered", "IsFavorite", "CreatedAt", "UpdatedAt",
    ),
    "Prayers" to listOf(
        "Id", "PrayerCardId", "Title", "CanNotify", "PrayerFrequency", "IsAnswered", "CreatedAt", "UpdatedAt",
    ),
    "Interactions" to listOf("Id", "PrayerId", "InteractionType", "InteractionAt", "CreatedAt", "UpdatedAt"),
    "TagJunctions" to listOf("Id", "PrayerCardId", "PrayerTagId", "CreatedAt"),
)

private val optionalMembers = mapOf(
    "Cards" to listOf("IsSystem", "IsImported", "ProtectionMode", "BoxId", "PreArchiveBoxId", "SystemKey"),
    "Prayers" to listOf(
        "Details", "NotifyHour", "NotifyMinute", "NotifyDayOfWeek", "NotifyDayOfMonth", "NotifyDate",
        "IsImported", "AnsweredAt",
    ),
    "TagJunctions" to listOf("PrayerRequestId"),
)

private fun fixtureText() = backupFile("payload.json").readText()

private val fixture: JsonObject by lazy { Json.parseToJsonElement(fixtureText()).jsonObject }

/** The fixture with [member] of the first row of [list] set to [value], or left out when it is null. */
private fun edited(list: String, member: String, value: JsonElement?): String {
    val rows = fixture.getValue(list).jsonArray
    val first = rows[0].jsonObject
    val row = JsonObject(if (value == null) first - member else first + (member to value))
    return JsonObject(fixture + (list to JsonArray(listOf(row) + rows.drop(1)))).toString()
}

private fun editedRoot(member: String, value: JsonElement?): String =
    JsonObject(if (value == null) fixture - member else fixture + (member to value)).toString()

private fun withoutNulls(element: JsonElement): JsonElement = when (element) {
    is JsonObject -> JsonObject(element.filterValues { it != JsonNull }.mapValues { withoutNulls(it.value) })
    is JsonArray -> JsonArray(element.map(::withoutNulls))
    else -> element
}

private fun assertRejected(json: String, label: String = json) {
    val error = assertThrows(label, SerializationException::class.java) {
        ConfidentialExportPayload.fromJSON(json)
    }
    // Every text in the fixture and in the inputs below that stands for a private one.
    for (secret in listOf("Synthetic", "SECRET", "Prayed", "2026-")) {
        assertFalse("$label: ${error.message}", error.message.orEmpty().contains(secret))
    }
    assertNull(label, error.cause)
}

private fun ticksOf(year: Int, month: Int, day: Int, hour: Int, minute: Int, second: Int, fraction: Long = 0) =
    LocalDateTime.of(year, month, day, hour, minute, second).ticks + fraction

class ConfidentialExportPayloadTests {
    @Test
    fun toJSONWritesTheFixtureWithoutItsNullMembers() {
        val written = ConfidentialExportPayload.fromJSON(fixtureText()).toJSON()

        assertEquals(withoutNulls(fixture), Json.parseToJsonElement(written))
    }

    @Test
    fun datesAreWrittenWithSevenFractionDigits() {
        val ticks = listOf(
            0L,
            1L,
            ticksOf(1969, 12, 31, 23, 59, 59, 9_999_999),
            ticksOf(1970, 1, 1, 0, 0, 0),
            ticksOf(2000, 2, 29, 12, 0, 0, 10_000),
            ticksOf(2100, 3, 1, 0, 0, 0),
            ticksOf(2026, 3, 14, 9, 26, 53, 5_897_932),
            3_155_378_975_999_999_999,
        )

        for (value in ticks) {
            val date = localDateTimeFromTicks(value)
            val expected = listOf(date.year to 4, date.monthValue to 2, date.dayOfMonth to 2)
                .joinToString("-") { (field, width) -> field.toString().padStart(width, '0') } + "T" +
                listOf(date.hour, date.minute, date.second).joinToString(":") { it.toString().padStart(2, '0') } +
                "." + (date.nano / 100).toString().padStart(7, '0')

            assertEquals(expected, PayloadDate.string(value))
            assertEquals(expected, value, PayloadDate.ticks(expected))
        }
        assertEquals("0001-01-01T00:00:00.0000000", PayloadDate.string(0))
    }

    @Test
    fun everyDayOfFourCenturiesConvertsBothWays() {
        var date = LocalDateTime.of(1800, 1, 1, 0, 0)
        while (date.year < 2201) {
            val text = "${date.toLocalDate()}T00:00:00.0000000"

            assertEquals(text, PayloadDate.string(date.ticks))
            assertEquals(text, date.ticks, PayloadDate.ticks(text))
            date = date.plusDays(1)
        }
    }

    @Test
    fun datesDoNotDependOnTheDefaultTimeZoneOrLocale() {
        // Each of these clock times is skipped by one of the zones below.
        val skipped = mapOf(
            "2026-03-08T02:30:00.0000000" to ticksOf(2026, 3, 8, 2, 30, 0),
            "2026-10-04T02:15:00.0000000" to ticksOf(2026, 10, 4, 2, 15, 0),
            "2011-12-30T12:00:00.0000000" to ticksOf(2011, 12, 30, 12, 0, 0),
        )
        val zone = TimeZone.getDefault()
        val locale = Locale.getDefault()
        try {
            for (id in listOf("UTC", "America/New_York", "Australia/Lord_Howe", "Pacific/Apia")) {
                TimeZone.setDefault(TimeZone.getTimeZone(id))
                for (tag in listOf("en-US", "ar-EG-u-nu-arab", "fa-IR", "th-TH-u-nu-thai")) {
                    Locale.setDefault(Locale.forLanguageTag(tag))
                    for ((text, ticks) in skipped) {
                        assertEquals("$id $tag", text, PayloadDate.string(ticks))
                        assertEquals("$id $tag", ticks, PayloadDate.ticks(text))
                    }
                }
            }
        } finally {
            TimeZone.setDefault(zone)
            Locale.setDefault(locale)
        }
    }

    @Test
    fun readsEveryAcceptedDateForm() {
        val whole = ticksOf(2026, 3, 14, 9, 26, 53)
        val forms = mapOf(
            "2026-03-14T09:26:53" to whole,
            "2026-03-14 09:26:53" to whole,
            "2026-03-14T09:26:53Z" to whole,
            "2026-03-14T09:26:53+05:30" to whole,
            "2026-03-14T09:26:53-05:00" to whole,
            "2026-03-14T09:26:53.5" to whole + 5_000_000,
            "2026-03-14T09:26:53.000001" to whole + 10,
            "2026-03-14T09:26:53.5897932" to whole + 5_897_932,
            "2026-03-14T09:26:53.589793299999" to whole + 5_897_932,
            "2026-03-14 09:26:53.1234567Z" to whole + 1_234_567,
            "2026-03-14T09:26:53.12345678+01:00" to whole + 1_234_567,
            // As iOS does, a day past the end of its month runs into the next one.
            "2026-02-31T00:00:00" to ticksOf(2026, 3, 3, 0, 0, 0),
            // No tick is earlier than year 1, so year 0 is held at the first one.
            "0000-03-14T09:26:53" to 0L,
        )

        for ((text, ticks) in forms) assertEquals(text, ticks, PayloadDate.ticks(text))
    }

    @Test
    fun rejectsTextThatIsNotADate() {
        val invalid = listOf(
            "",
            "2026-03-14",
            "2026-03-14T09:26",
            "2026-3-14T09:26:53",
            "2026/03/14T09:26:53",
            "2026-03-14X09:26:53",
            "2026-03-14T09.26.53",
            "2026-00-14T09:26:53",
            "2026-13-14T09:26:53",
            "2026-03-00T09:26:53",
            "2026-03-32T09:26:53",
            "2026-03-14T24:00:00",
            "2026-03-14T09:60:53",
            "2026-03-14T09:26:60",
            "2026-03-14T09:26:53.",
            "2026-03-14T09:26:53.Z",
            "\u0662\u0660\u0662\u0666-03-14T09:26:53",
            "+026-03-14T09:26:53",
        )

        for (text in invalid) {
            assertThrows(text, PayloadDateError.Invalid::class.java) { PayloadDate.ticks(text) }
        }
    }

    @Test
    fun readsAbsentAndNullOptionalMembersAsNull() {
        for ((list, members) in optionalMembers) {
            for (member in members) {
                val absent = ConfidentialExportPayload.fromJSON(edited(list, member, null))
                val isNull = ConfidentialExportPayload.fromJSON(edited(list, member, JsonNull))

                assertEquals("$list.$member", absent, isNull)
                val written = Json.parseToJsonElement(absent.toJSON()).jsonObject
                assertFalse("$list.$member", member in written.getValue(list).jsonArray[0].jsonObject)
            }
        }
    }

    @Test
    fun ignoresMembersItDoesNotKnow() {
        val expected = ConfidentialExportPayload.fromJSON(fixtureText())
        val extra = Json.parseToJsonElement("""{"a":[1.5e3,"x",null,true],"b":{}}""")

        for (list in lists) {
            assertEquals(list, expected, ConfidentialExportPayload.fromJSON(edited(list, "Extra", extra)))
        }
        assertEquals(expected, ConfidentialExportPayload.fromJSON(editedRoot("Extra", extra)))
    }

    @Test
    fun readsAnAbsentOrNullCollectionsMemberAsNone() {
        for (value in listOf(null, JsonNull)) {
            val payload = ConfidentialExportPayload.fromJSON(editedRoot("Collections", value))

            assertEquals(emptyList<HiddenCollection>(), payload.collections)
            assertFalse("Collections" in Json.parseToJsonElement(payload.toJSON()).jsonObject)
        }
    }

    @Test
    fun writesAndReadsCollections() {
        val json = """[{"Id":3,"Name":"Synthetic hidden"}]"""
        val payload = ConfidentialExportPayload.fromJSON(editedRoot("Collections", Json.parseToJsonElement(json)))

        assertEquals(listOf(HiddenCollection(3, "Synthetic hidden")), payload.collections)
        val written = Json.parseToJsonElement(payload.toJSON()).jsonObject
        assertEquals(Json.parseToJsonElement(json), written["Collections"])
    }

    @Test
    fun rejectsACollectionThatIsNotValid() {
        val invalid = listOf(
            "{}",
            "[1]",
            """[{"Name":"SECRET"}]""",
            """[{"Id":3}]""",
            """[{"Id":"3","Name":"SECRET"}]""",
            """[{"Id":3,"Name":1}]""",
        )

        for (json in invalid) {
            assertRejected(editedRoot("Collections", Json.parseToJsonElement(json)), json)
        }
    }

    @Test
    fun rejectsTextThatIsNotJSON() {
        val empty = """"Cards":[],"Prayers":[],"Interactions":[],"TagJunctions":[]"""
        val inputs = listOf(
            "",
            "SECRET",
            """{"SchemaVersion":1,"Cards":[{"Title":"SECRET""",
            """{"SchemaVersion":1,$empty} SECRET""",
            """{"SchemaVersion":1,$empty,}""",
            """{SchemaVersion:1,$empty}""",
            """{"SchemaVersion":1,$empty,"Extra":SECRET}""",
            """{"SchemaVersion":1,$empty,"Extra":[{"a":01}]}""",
            """{"SchemaVersion":01,$empty}""",
        )

        for (json in inputs) assertRejected(json)
    }

    @Test
    fun rejectsAnAbsentOrNullRequiredMember() {
        for (member in lists + "SchemaVersion") {
            assertRejected(editedRoot(member, null), "no $member")
            assertRejected(editedRoot(member, JsonNull), "null $member")
        }
        for ((list, members) in requiredMembers) {
            for (member in members) {
                assertRejected(edited(list, member, null), "no $list.$member")
                assertRejected(edited(list, member, JsonNull), "null $list.$member")
            }
        }
    }

    @Test
    fun rejectsAValueOfTheWrongType() {
        val number = JsonPrimitive(1)
        val quoted = JsonPrimitive("1")
        val boolean = JsonPrimitive(true)
        val rows = listOf(
            Triple("Cards", "Id", quoted),
            Triple("Cards", "Id", boolean),
            Triple("Cards", "Id", JsonPrimitive(1.5)),
            Triple("Cards", "Title", number),
            Triple("Cards", "Title", JsonObject(emptyMap())),
            Triple("Cards", "CanNotify", number),
            Triple("Cards", "CanNotify", JsonPrimitive("true")),
            Triple("Cards", "IsSystem", JsonPrimitive("false")),
            Triple("Cards", "BoxId", quoted),
            Triple("Cards", "SystemKey", boolean),
            Triple("Cards", "PrayerFrequency", quoted),
            Triple("Cards", "ProtectionMode", quoted),
            Triple("Cards", "CreatedAt", number),
            Triple("Prayers", "Details", number),
            Triple("Prayers", "NotifyHour", JsonArray(emptyList())),
            Triple("Prayers", "NotifyDate", number),
            Triple("Interactions", "InteractionType", number),
            Triple("TagJunctions", "PrayerRequestId", quoted),
        )

        for ((list, member, value) in rows) assertRejected(edited(list, member, value), "$list.$member $value")
        assertRejected(editedRoot("SchemaVersion", quoted))
        assertRejected(editedRoot("Cards", JsonObject(emptyMap())))
        assertRejected(editedRoot("Cards", JsonArray(listOf(number))))
        assertRejected("[]")
        assertRejected("1")
        assertRejected("null")
    }

    @Test
    fun rejectsAnUnknownEnumNumber() {
        for (list in listOf("Cards", "Prayers")) {
            for (raw in listOf(-1, 5)) {
                assertRejected(edited(list, "PrayerFrequency", JsonPrimitive(raw)), "$list frequency $raw")
            }
        }
        for (raw in listOf(-1, 3)) {
            assertRejected(edited("Cards", "ProtectionMode", JsonPrimitive(raw)), "protection $raw")
        }
    }

    @Test
    fun rejectsAnInvalidDate() {
        val members = listOf(
            "Cards" to "CreatedAt",
            "Cards" to "UpdatedAt",
            "Prayers" to "NotifyDate",
            "Prayers" to "AnsweredAt",
            "Interactions" to "InteractionAt",
            "TagJunctions" to "CreatedAt",
        )

        for ((list, member) in members) {
            assertRejected(edited(list, member, JsonPrimitive("SECRET")), "$list.$member")
        }
    }

    @Test
    fun errorNamesTheRecordAndTheMember() {
        val error = assertThrows(SerializationException::class.java) {
            ConfidentialExportPayload.fromJSON(edited("Cards", "Title", null))
        }

        assertEquals("PrayerCardRecord.Title is not valid", error.message)
    }
}
