package com.multithreadedllc.prayercards.prayerkit.data

import androidx.sqlite.SQLiteStatement

/** Dates stay raw ticks, so that a write returns the exact stored value. */
data class UserColorRecord(
    override val id: Long,
    val hexValue: String,
    val isDefault: Boolean,
    val createdAtTicks: Long,
) : DatabaseRecord(Companion) {
    /** Reads the current row of [row], finding each column by name. */
    constructor(row: SQLiteStatement) : this(
        id = row.requiredLong("Id", databaseTableName),
        hexValue = row.requiredText("HexValue", databaseTableName),
        isDefault = row.flag("IsDefault", databaseTableName),
        createdAtTicks = row.requiredTicks("CreatedAt", databaseTableName),
    )

    override val columnValues
        get() = listOf(
            "HexValue" to hexValue,
            "IsDefault" to isDefault,
            "CreatedAt" to createdAtTicks,
        )

    companion object : RecordTable<UserColorRecord>("UserColor", { UserColorRecord(it) })
}
