package com.multithreadedllc.prayercards.prayerkit

import org.junit.Assert.assertThrows
import org.junit.Test

class ModuleBoundaryTest {
    @Test
    fun androidUiFrameworkIsNotOnTheClasspath() {
        assertThrows(ClassNotFoundException::class.java) { Class.forName("android.view.View") }
    }

    @Test
    fun composeIsNotOnTheClasspath() {
        assertThrows(ClassNotFoundException::class.java) { Class.forName("androidx.compose.runtime.Composer") }
    }
}
