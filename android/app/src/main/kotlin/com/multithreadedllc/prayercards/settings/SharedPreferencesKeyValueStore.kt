package com.multithreadedllc.prayercards.settings

import android.content.Context
import android.content.SharedPreferences
import com.multithreadedllc.prayercards.prayerkit.preferences.KeyValueStore

class SharedPreferencesKeyValueStore(private val preferences: SharedPreferences) : KeyValueStore {
    // The typed getters throw ClassCastException on a value stored with another type.
    override fun get(key: String): Any? = preferences.all[key]

    override fun putBoolean(key: String, value: Boolean) {
        preferences.edit().putBoolean(key, value).apply()
    }

    override fun putInt(key: String, value: Int) {
        preferences.edit().putInt(key, value).apply()
    }

    override fun putString(key: String, value: String) {
        preferences.edit().putString(key, value).apply()
    }

    companion object {
        /** The default SharedPreferences file, where MAUI 1.7.2 kept the settings. */
        fun defaultFile(context: Context) = SharedPreferencesKeyValueStore(
            context.getSharedPreferences("${context.packageName}_preferences", Context.MODE_PRIVATE),
        )
    }
}
