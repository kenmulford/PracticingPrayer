package com.multithreadedllc.prayercards.prayerkit.data

import androidx.sqlite.SQLiteStatement

/** Dates stay raw ticks, so that a write returns the exact stored value. */
data class PrayerRequestRecord(
    override val id: Long,
    val prayerCardId: Long,
    val title: String,
    val details: String?,
    val canNotify: Boolean,
    val prayerFrequency: PrayerFrequency,
    val isAnswered: Boolean,
    val answeredAtTicks: Long?,
    val notifyHour: Long?,
    val notifyMinute: Long?,
    val notifyDayOfWeek: Long?,
    val notifyDayOfMonth: Long?,
    val notifyDateTicks: Long?,
    val isImported: Boolean?,
    val createdAtTicks: Long,
    val updatedAtTicks: Long,
) : DatabaseRecord(Companion) {
    /** Reads the current row of [row], finding each column by name. */
    constructor(row: SQLiteStatement) : this(
        id = row.requiredLong("Id", databaseTableName),
        prayerCardId = row.requiredLong("PrayerCardId", databaseTableName),
        title = row.requiredText("Title", databaseTableName),
        details = row.text("Details", databaseTableName),
        canNotify = row.flag("CanNotify", databaseTableName),
        prayerFrequency = row.prayerFrequency("PrayerFrequency", databaseTableName),
        isAnswered = row.flag("IsAnswered", databaseTableName),
        answeredAtTicks = row.ticks("AnsweredAt", databaseTableName),
        notifyHour = row.castLong("NotifyHour", databaseTableName),
        notifyMinute = row.castLong("NotifyMinute", databaseTableName),
        notifyDayOfWeek = row.long("NotifyDayOfWeek", databaseTableName),
        notifyDayOfMonth = row.long("NotifyDayOfMonth", databaseTableName),
        notifyDateTicks = row.ticks("NotifyDate", databaseTableName),
        isImported = row.boolean("IsImported", databaseTableName),
        createdAtTicks = row.requiredTicks("CreatedAt", databaseTableName),
        updatedAtTicks = row.requiredTicks("UpdatedAt", databaseTableName),
    )

    override val columnValues
        get() = listOf(
            "PrayerCardId" to prayerCardId,
            "Title" to title,
            "Details" to details,
            "CanNotify" to canNotify,
            "PrayerFrequency" to prayerFrequency.rawValue,
            "IsAnswered" to isAnswered,
            "AnsweredAt" to answeredAtTicks,
            "NotifyHour" to notifyHour,
            "NotifyMinute" to notifyMinute,
            "NotifyDayOfWeek" to notifyDayOfWeek,
            "NotifyDayOfMonth" to notifyDayOfMonth,
            "NotifyDate" to notifyDateTicks,
            "IsImported" to isImported,
            "CreatedAt" to createdAtTicks,
            "UpdatedAt" to updatedAtTicks,
        )

    companion object : RecordTable<PrayerRequestRecord>("PrayerRequest", { PrayerRequestRecord(it) })
}
