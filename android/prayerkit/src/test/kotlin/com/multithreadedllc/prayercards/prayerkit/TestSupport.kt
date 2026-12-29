package com.multithreadedllc.prayercards.prayerkit

import com.multithreadedllc.prayercards.prayerkit.preferences.KeyValueStore
import java.io.File

// Gradle runs a module's tests from the module's directory.
internal fun contractDb(file: String) = File("../../contracts/db", file)

/** Runs [body] on a temporary copy of a fixture, so that no test opens the committed file. */
internal inline fun <T> withContractCopy(file: String, body: (File) -> T): T {
    val copy = File.createTempFile("pk_contract_", ".db")
    try {
        contractDb(file).copyTo(copy, overwrite = true)
        return body(copy)
    } finally {
        listOf("", "-journal", "-wal", "-shm").forEach { File(copy.path + it).delete() }
    }
}

/** A store in memory that records the keys it was asked to read and to write. */
internal class MapStore : KeyValueStore {
    val values = mutableMapOf<String, Any>()
    val readKeys = mutableSetOf<String>()
    val writtenKeys = mutableListOf<String>()

    override fun get(key: String): Any? {
        readKeys += key
        return values[key]
    }

    override fun putBoolean(key: String, value: Boolean) = put(key, value)

    override fun putInt(key: String, value: Int) = put(key, value)

    override fun putString(key: String, value: String) = put(key, value)

    private fun put(key: String, value: Any) {
        writtenKeys += key
        values[key] = value
    }
}
