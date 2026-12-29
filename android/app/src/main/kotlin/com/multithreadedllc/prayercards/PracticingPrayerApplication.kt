package com.multithreadedllc.prayercards

import android.app.Application
import com.multithreadedllc.prayercards.notifications.createReminderNotificationChannel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob

class PracticingPrayerApplication : Application() {
    val services: AppServices by lazy {
        AppServices(
            databasePath = filesDir.resolve("prayer_app.db").path,
            scope = CoroutineScope(SupervisorJob()),
        )
    }

    override fun onCreate() {
        super.onCreate()
        createReminderNotificationChannel(this)
    }
}
