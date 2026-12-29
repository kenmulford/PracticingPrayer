package com.multithreadedllc.prayercards.prayerkit.backup

import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase

/**
 * Puts the cards from `confidential.enc` back into a restored database, keeping the backup's ids.
 * Both functions block, so call them off the main thread.
 */
object ConfidentialBackupImporter {
    fun decode(blob: ByteArray, passphrase: String): ConfidentialExportPayload =
        ConfidentialExportPayload.fromJSON(ConfidentialBackupCrypto.decrypt(blob, passphrase))

    /** One transaction, so a row that cannot be added leaves none behind. */
    fun insert(payload: ConfidentialExportPayload, database: PrayerDatabase) {
        database.write { db ->
            payload.cards.forEach { it.insert(db) }
            payload.prayers.forEach { it.insert(db) }
            payload.interactions.forEach { it.insert(db) }
            payload.tagJunctions.forEach { it.insert(db) }
        }
    }
}
