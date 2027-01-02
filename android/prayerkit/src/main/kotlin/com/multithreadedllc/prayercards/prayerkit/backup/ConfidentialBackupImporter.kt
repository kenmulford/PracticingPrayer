package com.multithreadedllc.prayercards.prayerkit.backup

import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.execute

/**
 * Puts the cards and the Hidden collection names from `confidential.enc` back into a restored database,
 * keeping the backup's ids. Both functions block, so call them off the main thread.
 */
object ConfidentialBackupImporter {
    fun decode(blob: ByteArray, passphrase: String): ConfidentialExportPayload =
        ConfidentialExportPayload.fromJSON(ConfidentialBackupCrypto.decrypt(blob, passphrase))

    /** One transaction, so a row that cannot be added leaves none behind and no name changed. */
    fun insert(payload: ConfidentialExportPayload, database: PrayerDatabase) {
        database.write { db ->
            payload.collections.forEach {
                db.execute("UPDATE CardBox SET Name = ? WHERE Id = ?", listOf(it.name, it.id))
            }
            payload.cards.forEach { it.insert(db) }
            payload.prayers.forEach { it.insert(db) }
            payload.interactions.forEach { it.insert(db) }
            payload.tagJunctions.forEach { it.insert(db) }
        }
    }
}
