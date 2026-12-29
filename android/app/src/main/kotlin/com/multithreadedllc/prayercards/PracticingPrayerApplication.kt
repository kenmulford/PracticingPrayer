package com.multithreadedllc.prayercards

import android.app.Application
import com.multithreadedllc.prayercards.notifications.createReminderNotificationChannel

class PracticingPrayerApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        createReminderNotificationChannel(this)
    }
}
