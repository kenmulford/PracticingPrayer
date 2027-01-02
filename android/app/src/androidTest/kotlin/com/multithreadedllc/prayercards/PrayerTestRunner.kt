package com.multithreadedllc.prayercards

import android.app.Application
import android.content.Context
import android.os.Build
import android.os.Bundle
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
    private var isStoreCapture = false

    override fun newApplication(cl: ClassLoader?, className: String?, context: Context?): Application =
        super.newApplication(cl, TestPracticingPrayerApplication::class.java.name, context)

    override fun onCreate(arguments: Bundle?) {
        // Read before super.onCreate, which starts the thread that runs onStart.
        isStoreCapture = arguments?.getString("storeCapture") == "true"
        super.onCreate(arguments)
    }

    override fun onStart() {
        // A run killed before a test put its sizes back leaves them on the emulator, across boots too. A
        // physical device keeps its owner's settings.
        if (Build.HARDWARE == "ranchu") {
            // The store capture's script sets the size and density of each image before this run starts.
            val sizes = if (isStoreCapture) emptyList() else listOf("wm size reset", "wm density reset")
            // The text size last, because a change of size or density stores the size of text in use again.
            (sizes + "settings put system font_scale 1.0").forEach { shell(it) }
        }
        super.onStart()
    }
}
