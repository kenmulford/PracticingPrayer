package com.multithreadedllc.prayercards

import android.app.Application
import android.content.Context
import androidx.test.runner.AndroidJUnitRunner

/** The app under test, whose tour stays out of the way of every test that starts on Home. */
class TestPracticingPrayerApplication : PracticingPrayerApplication() {
    override val isOnboardingSuppressed = true

    /** Set by a test whose activity needs services of its own, and set null again as it ends. */
    @Volatile
    var replacement: AppServices? = null

    override val services: AppServices get() = replacement ?: super.services
}

class PrayerTestRunner : AndroidJUnitRunner() {
    override fun newApplication(cl: ClassLoader?, className: String?, context: Context?): Application =
        super.newApplication(cl, TestPracticingPrayerApplication::class.java.name, context)
}
