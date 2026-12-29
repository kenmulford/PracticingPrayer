package com.multithreadedllc.prayercards.prayerkit.data

import androidx.sqlite.SQLiteStatement

/** Dates stay raw ticks, so that a write returns the exact stored value. */
data class PrayerInteractionRecord(
    override val id: Long,
    val prayerId: Long,
    val interactionType: String,
    val interactionAtTicks: Long,
    val createdAtTicks: Long,
    val updatedAtTicks: Long,
) : DatabaseRecord(Companion) {
    /** Reads the current row of [row], finding each column by name. */
    constructor(row: SQLiteStatement) : this(
        id = row.requiredLong("Id", databaseTableName),
        prayerId = row.requiredLong("PrayerId", databaseTableName),
        interactionType = row.requiredText("InteractionType", databaseTableName),
        interactionAtTicks = row.requiredTicks("InteractionAt", databaseTableName),
        createdAtTicks = row.requiredTicks("CreatedAt", databaseTableName),
        updatedAtTicks = row.requiredTicks("UpdatedAt", databaseTableName),
    )

    override val columnValues
        get() = listOf(
            "PrayerId" to prayerId,
            "InteractionType" to interactionType,
            "InteractionAt" to interactionAtTicks,
            "CreatedAt" to createdAtTicks,
            "UpdatedAt" to updatedAtTicks,
        )

    companion object : RecordTable<PrayerInteractionRecord>("PrayerInteraction", { PrayerInteractionRecord(it) })
}
