package com.multithreadedllc.prayercards.prayerkit.data

import androidx.sqlite.SQLiteStatement

/** Dates stay raw ticks, so that a write returns the exact stored value. */
data class PrayerTagRecord(
    override val id: Long,
    val name: String,
    val color: String?,
    val isSystem: Boolean?,
    val createdAtTicks: Long,
    val updatedAtTicks: Long,
) : DatabaseRecord(Companion) {
    /** Reads the current row of [row], finding each column by name. */
    constructor(row: SQLiteStatement) : this(
        id = row.requiredLong("Id", databaseTableName),
        name = row.requiredText("Name", databaseTableName),
        color = row.text("Color", databaseTableName),
        isSystem = row.boolean("IsSystem", databaseTableName),
        createdAtTicks = row.requiredTicks("CreatedAt", databaseTableName),
        updatedAtTicks = row.requiredTicks("UpdatedAt", databaseTableName),
    )

    override val columnValues
        get() = listOf(
            "Name" to name,
            "Color" to color,
            "IsSystem" to isSystem,
            "CreatedAt" to createdAtTicks,
            "UpdatedAt" to updatedAtTicks,
        )

    companion object : RecordTable<PrayerTagRecord>("PrayerTag", { PrayerTagRecord(it) })
}
