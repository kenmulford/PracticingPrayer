package com.multithreadedllc.prayercards.prayerkit.data

data class RowCounts(val cards: Int, val prayers: Int, val tags: Int, val collections: Int)

fun PrayerDatabase.rowCounts(): RowCounts = read { connection ->
    fun count(table: String): Int = connection.prepare("SELECT COUNT(*) FROM $table").use {
        it.step()
        it.getInt(0)
    }
    RowCounts(
        cards = count("PrayerCard"),
        prayers = count(PrayerRequestRecord.databaseTableName),
        tags = count("PrayerTag"),
        collections = count("CardBox"),
    )
}
