package com.multithreadedllc.prayercards.prayerkit.data

/** The `Id` of every prayer, answered and reminder-off rows included. */
fun PrayerDatabase.prayerIds(): List<Long> = read { connection ->
    connection.prepare("SELECT Id FROM ${PrayerRequestRecord.databaseTableName} ORDER BY Id").use { row ->
        buildList { while (row.step()) add(row.getLong(0)) }
    }
}
