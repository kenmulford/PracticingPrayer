package com.multithreadedllc.prayercards.prayerkit.preferences

/** The settings storage, named without SharedPreferences so that this module runs on the JVM. */
interface KeyValueStore {
    /** The stored value with the type it was stored as, or null when the key is not stored. */
    fun get(key: String): Any?

    fun putBoolean(key: String, value: Boolean)

    fun putInt(key: String, value: Int)

    fun putString(key: String, value: String)
}
