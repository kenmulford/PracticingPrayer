package com.multithreadedllc.prayercards.prayerkit.data

import androidx.sqlite.SQLiteStatement

/** Dates stay raw ticks, so that a write returns the exact stored value. */
data class PrayerCardRecord(
    override val id: Long,
    val title: String,
    val canNotify: Boolean,
    val prayerFrequency: PrayerFrequency,
    val isAnswered: Boolean,
    val isFavorite: Boolean,
    val isSystem: Boolean?,
    val isImported: Boolean?,
    val protectionMode: CardProtectionMode?,
    val boxId: Long?,
    val preArchiveBoxId: Long?,
    val systemKey: String?,
    val createdAtTicks: Long,
    val updatedAtTicks: Long,
) : DatabaseRecord(Companion) {
    /** Reads the current row of [row], finding each column by name. */
    constructor(row: SQLiteStatement) : this(
        id = row.requiredLong("Id", databaseTableName),
        title = row.requiredText("Title", databaseTableName),
        canNotify = row.flag("CanNotify", databaseTableName),
        prayerFrequency = row.prayerFrequency("PrayerFrequency", databaseTableName),
        isAnswered = row.flag("IsAnswered", databaseTableName),
        isFavorite = row.flag("IsFavorite", databaseTableName),
        isSystem = row.boolean("IsSystem", databaseTableName),
        isImported = row.boolean("IsImported", databaseTableName),
        protectionMode = row.optionalCardProtectionMode("ProtectionMode", databaseTableName),
        boxId = row.long("BoxId", databaseTableName),
        preArchiveBoxId = row.long("PreArchiveBoxId", databaseTableName),
        systemKey = row.text("SystemKey", databaseTableName),
        createdAtTicks = row.requiredTicks("CreatedAt", databaseTableName),
        updatedAtTicks = row.requiredTicks("UpdatedAt", databaseTableName),
    )

    override val columnValues
        get() = listOf(
            "Title" to title,
            "CanNotify" to canNotify,
            "PrayerFrequency" to prayerFrequency.rawValue,
            "IsAnswered" to isAnswered,
            "IsFavorite" to isFavorite,
            "IsSystem" to isSystem,
            "IsImported" to isImported,
            "ProtectionMode" to protectionMode?.rawValue,
            "BoxId" to boxId,
            "PreArchiveBoxId" to preArchiveBoxId,
            "SystemKey" to systemKey,
            "CreatedAt" to createdAtTicks,
            "UpdatedAt" to updatedAtTicks,
        )

    companion object : RecordTable<PrayerCardRecord>("PrayerCard", { PrayerCardRecord(it) })
}
