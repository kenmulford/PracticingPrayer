package com.multithreadedllc.prayercards

import android.app.Application
import com.multithreadedllc.prayercards.notifications.createReminderNotificationChannel
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.reminders.SystemReminderCenter
import com.multithreadedllc.prayercards.settings.SharedPreferencesKeyValueStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob

class PracticingPrayerApplication : Application() {
    val services: AppServices by lazy {
        AppServices(
            databasePath = filesDir.resolve("prayer_app.db").path,
            scope = CoroutineScope(SupervisorJob()),
            preferences = AppPreferences(SharedPreferencesKeyValueStore.defaultFile(this)),
            reminderCenter = { prayerIds -> SystemReminderCenter(this, prayerIds) },
        )
    }

    override fun onCreate() {
        super.onCreate()
        createReminderNotificationChannel(this)
    }
}
