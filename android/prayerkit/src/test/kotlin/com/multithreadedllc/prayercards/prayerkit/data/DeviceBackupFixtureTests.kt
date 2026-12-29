package com.multithreadedllc.prayercards.prayerkit.data

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.driver.bundled.SQLITE_OPEN_READONLY
import java.io.File
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test

private const val VARIABLE = "PP_DEVICE_BACKUP_DB"

// Local-only. Failure messages carry the table name and error type only, and no cause, because
// errors can include column values.
class DeviceBackupFixtureTests {
    @Test
    fun deviceBackupDecodesEveryRow() {
        val path = System.getenv(VARIABLE)?.takeIf { it.isNotEmpty() && File(it).isFile }
        assumeTrue(path != null)
        val failures = mutableListOf<String>()

        fun check(table: String, read: () -> Unit) {
            try {
                read()
            } catch (error: Exception) {
                failures += "$VARIABLE: reading $table failed (${error.javaClass.simpleName})"
            }
        }

        // A file that does not open is reported under the first table, as the Swift test does.
        check("PrayerCard") {
            BundledSQLiteDriver().open(path!!, SQLITE_OPEN_READONLY).use { db ->
                check("PrayerCard") { PrayerCardRecord.fetchAll(db) }
                check("PrayerRequest") { PrayerRequestRecord.fetchAll(db) }
                check("PrayerTag") { PrayerTagRecord.fetchAll(db) }
                check("PrayerCardTag") { PrayerCardTagRecord.fetchAll(db) }
                check("PrayerInteraction") { PrayerInteractionRecord.fetchAll(db) }
                check("UserColor") { UserColorRecord.fetchAll(db) }
                check("CardBox") { CardBoxRecord.fetchAll(db) }
            }
        }

        if (failures.isNotEmpty()) fail(failures.joinToString("\n"))
    }
}
