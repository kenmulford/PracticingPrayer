package com.multithreadedllc.prayercards.prayerkit.tags

import androidx.sqlite.execSQL
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerTagRecord
import com.multithreadedllc.prayercards.prayerkit.data.UserColorRecord
import com.multithreadedllc.prayercards.prayerkit.data.ticks
import com.multithreadedllc.prayercards.prayerkit.withContractCopy
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

private val now: LocalDateTime = LocalDateTime.of(2027, 1, 15, 8, 30, 15)

private fun withFreshCopy(body: (PrayerDatabase) -> Unit) =
    withContractCopy("fresh-install.db") { copy -> PrayerDatabase(copy.path).use(body) }

private fun PrayerDatabase.execute(vararg statements: String) = write { connection ->
    statements.forEach { connection.execSQL(it) }
}

private fun PrayerDatabase.allColors() = read { UserColorRecord.fetchAll(it) }.sortedBy { it.id }

private fun PrayerDatabase.allTags() = read { PrayerTagRecord.fetchAll(it) }.sortedBy { it.id }

private fun PrayerDatabase.addTag(name: String, color: String) = execute(
    "INSERT INTO PrayerTag (Name, Color, IsSystem, CreatedAt, UpdatedAt) VALUES ('$name', '$color', 0, 1, 1)",
)

/** A refused delete leaves every color and tag as it was. */
private fun <E : Throwable> assertRefused(
    database: PrayerDatabase,
    error: Class<E>,
    id: Long,
    replacementHex: String,
) {
    val colors = database.allColors()
    val tags = database.allTags()

    assertThrows(error) { UserColorStore(database).deleteColor(id, replacementHex, now) }

    assertEquals(colors, database.allColors())
    assertEquals(tags, database.allTags())
}

class UserColorStoreTests {
    @Test
    fun colorsListByCreationTimeThenId() = withFreshCopy { database ->
        database.execute(
            "DELETE FROM UserColor",
            "INSERT INTO UserColor (Id, HexValue, IsDefault, CreatedAt) VALUES " +
                "(1, '#000001', 0, 3), (2, '#000002', 1, 1), (3, '#000003', 0, 1)",
        )
        val store = UserColorStore(database)

        assertEquals(listOf(2L, 3L, 1L), store.colors().map { it.id })
        assertEquals(listOf(3L, 1L), store.customColors().map { it.id })

        database.execute("DELETE FROM UserColor")

        assertEquals(emptyList<UserColorRecord>(), store.colors())
        assertEquals(emptyList<UserColorRecord>(), store.customColors())
    }

    @Test
    fun saveUppercasesAndIsNotDefault() = withFreshCopy { database ->
        val saved = UserColorStore(database).saveColor("#aabbcc", now)

        assertEquals(UserColorRecord(saved.id, "#AABBCC", false, now.ticks), saved)
        assertEquals(saved, database.allColors().last())
    }

    @Test
    fun saveExistingHexReturnsExistingRow() = withFreshCopy { database ->
        val existing = database.allColors().first()

        val saved = UserColorStore(database).saveColor(existing.hexValue.lowercase(), now)

        assertEquals(existing, saved)
        assertEquals(8, database.allColors().size)
    }

    @Test
    fun customColorsEmptyOnFreshInstall() = withFreshCopy { database ->
        assertEquals(emptyList<UserColorRecord>(), UserColorStore(database).customColors())
    }

    @Test
    fun deleteReassignsTagsThenRemoves() = withFreshCopy { database ->
        val store = UserColorStore(database)
        val custom = store.saveColor("#AABBCC", now)
        val replacement = database.allColors().first()
        database.addTag("Mine", "#aabbcc")
        database.addTag("Ours", "#AaBbCc")
        val untouched = database.allTags().filterNot { it.name == "Mine" || it.name == "Ours" }

        store.deleteColor(custom.id, replacement.hexValue.lowercase(), now)

        val (moved, others) = database.allTags().partition { it.name == "Mine" || it.name == "Ours" }
        assertEquals(List(2) { replacement.hexValue }, moved.map { it.color })
        assertEquals(List(2) { now.ticks }, moved.map { it.updatedAtTicks })
        assertEquals(untouched, others)
        assertTrue(database.allColors().none { it.id == custom.id })
    }

    @Test
    fun deleteUnusedColorRemovesOnlyColor() = withFreshCopy { database ->
        val store = UserColorStore(database)
        val colors = database.allColors()
        val custom = store.saveColor("#AABBCC", now)
        val tags = database.allTags()

        store.deleteColor(custom.id, "#B84040", now)

        assertEquals(tags, database.allTags())
        assertEquals(colors, database.allColors())
    }

    @Test
    fun aDeleteThatFailsPartwayKeepsTheColorAndTheTags() = withFreshCopy { database ->
        val custom = UserColorStore(database).saveColor("#AABBCC", now)
        database.addTag("Mine", "#AABBCC")
        database.execute("CREATE TRIGGER fail BEFORE DELETE ON UserColor BEGIN SELECT RAISE(ABORT, 'refused'); END")

        assertRefused(database, RuntimeException::class.java, custom.id, "#B84040")
    }

    @Test
    fun deleteDefaultThrows() = withFreshCopy { database ->
        val default = database.allColors().first()

        assertRefused(database, UserColorError.DefaultColor::class.java, default.id, "#B35A20")
    }

    @Test
    fun deleteMissingIdThrows() = withFreshCopy { database ->
        assertRefused(database, UserColorError.NotFound::class.java, 999, "#B84040")
    }

    @Test
    fun replacementSameAsDeletedThrows() = withFreshCopy { database ->
        val custom = UserColorStore(database).saveColor("#AABBCC", now)
        // A second row of the same color, so that only the comparison of the two colors refuses it.
        database.execute("INSERT INTO UserColor (HexValue, IsDefault, CreatedAt) VALUES ('#aabbcc', 0, 1)")

        assertRefused(database, UserColorError.InvalidReplacement::class.java, custom.id, "#aabbcc")
    }

    @Test
    fun replacementMissingThrows() = withFreshCopy { database ->
        val custom = UserColorStore(database).saveColor("#AABBCC", now)

        assertRefused(database, UserColorError.InvalidReplacement::class.java, custom.id, "#123456")
    }

    @Test
    fun aRowThatCannotBeReadStillKeepsTheDefaultsOut() = withFreshCopy { database ->
        database.execute("DELETE FROM UserColor", "INSERT INTO UserColor (Id) VALUES (1)")

        UserColorStore(database).seedDefaults(now)

        database.read { connection ->
            connection.prepare("SELECT COUNT(*) FROM UserColor").use {
                it.step()
                assertEquals(1L, it.getLong(0))
            }
        }
    }

    @Test
    fun seedDefaultsOnlyWhenEmpty() = withFreshCopy { database ->
        val store = UserColorStore(database)
        val untouched = database.allColors()
        assertEquals(UserColorStore.defaultPaletteHexValues, untouched.map { it.hexValue })
        store.seedDefaults(now)
        assertEquals(untouched, database.allColors())

        database.execute("DELETE FROM UserColor")
        store.seedDefaults(now)
        store.seedDefaults(now.plusDays(1))

        val seeded = database.allColors()
        assertEquals(UserColorStore.defaultPaletteHexValues, seeded.map { it.hexValue })
        assertEquals(List(8) { true }, seeded.map { it.isDefault })
        assertEquals(List(8) { now.ticks }, seeded.map { it.createdAtTicks })
    }
}
