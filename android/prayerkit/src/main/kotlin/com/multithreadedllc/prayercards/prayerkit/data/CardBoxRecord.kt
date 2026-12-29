package com.multithreadedllc.prayercards.prayerkit.data

import androidx.sqlite.SQLiteStatement

/** A collection. Dates stay raw ticks, so that a write returns the exact stored value. */
data class CardBoxRecord(
    override val id: Long,
    val name: String,
    val isSystem: Boolean,
    val systemKey: String?,
    val sortOrder: Long,
    val protectAllCards: Boolean,
    val cardProtectionMode: CardProtectionMode,
    val createdAtTicks: Long,
    val updatedAtTicks: Long,
) : DatabaseRecord(Companion) {
    /** Reads the current row of [row], finding each column by name. */
    constructor(row: SQLiteStatement) : this(
        id = row.requiredLong("Id", databaseTableName),
        name = row.requiredText("Name", databaseTableName),
        isSystem = row.flag("IsSystem", databaseTableName),
        systemKey = row.text("SystemKey", databaseTableName),
        sortOrder = row.long("SortOrder", databaseTableName) ?: 0L,
        protectAllCards = row.flag("ProtectAllCards", databaseTableName),
        cardProtectionMode = row.cardProtectionMode("CardProtectionMode", databaseTableName),
        createdAtTicks = row.requiredTicks("CreatedAt", databaseTableName),
        updatedAtTicks = row.requiredTicks("UpdatedAt", databaseTableName),
    )

    override val columnValues
        get() = listOf(
            "Name" to name,
            "IsSystem" to isSystem,
            "SystemKey" to systemKey,
            "SortOrder" to sortOrder,
            "ProtectAllCards" to protectAllCards,
            "CardProtectionMode" to cardProtectionMode.rawValue,
            "CreatedAt" to createdAtTicks,
            "UpdatedAt" to updatedAtTicks,
        )

    companion object : RecordTable<CardBoxRecord>("CardBox", { CardBoxRecord(it) })
}
