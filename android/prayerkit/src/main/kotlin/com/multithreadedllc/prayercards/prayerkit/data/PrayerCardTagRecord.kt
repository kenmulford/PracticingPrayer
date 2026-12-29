package com.multithreadedllc.prayercards.prayerkit.data

import androidx.sqlite.SQLiteStatement

/** Dates stay raw ticks, so that a write returns the exact stored value. */
data class PrayerCardTagRecord(
    override val id: Long,
    val prayerCardId: Long,
    val prayerTagId: Long,
    val prayerRequestId: Long?,
    val createdAtTicks: Long,
) : DatabaseRecord(Companion) {
    /** Reads the current row of [row], finding each column by name. */
    constructor(row: SQLiteStatement) : this(
        id = row.requiredLong("Id", databaseTableName),
        prayerCardId = row.requiredLong("PrayerCardId", databaseTableName),
        prayerTagId = row.requiredLong("PrayerTagId", databaseTableName),
        prayerRequestId = row.long("PrayerRequestId", databaseTableName),
        createdAtTicks = row.requiredTicks("CreatedAt", databaseTableName),
    )

    override val columnValues
        get() = listOf(
            "PrayerCardId" to prayerCardId,
            "PrayerTagId" to prayerTagId,
            "PrayerRequestId" to prayerRequestId,
            "CreatedAt" to createdAtTicks,
        )

    companion object : RecordTable<PrayerCardTagRecord>("PrayerCardTag", { PrayerCardTagRecord(it) })
}
