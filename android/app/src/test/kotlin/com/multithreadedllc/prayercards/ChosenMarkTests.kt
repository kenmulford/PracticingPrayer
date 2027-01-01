package com.multithreadedllc.prayercards

import org.junit.Assert.assertEquals
import org.junit.Test

class ChosenMarkTests {
    @Test
    fun belowAndroid14TheChosenItemHasTheOutlineAtAnyContrast() {
        listOf(24, 33).forEach { api ->
            listOf(-1f, 0f, 1f).forEach {
                assertEquals("API $api at $it", true, showsChosenBorder(isChosen = true, api, it))
            }
        }
    }

    @Test
    fun fromAndroid14TheOutlineShowsOnlyAtRaisedContrast() {
        listOf(34, 36).forEach { api ->
            listOf(-1f to false, 0f to false, 0.5f to true, 1f to true).forEach { (contrast, shows) ->
                assertEquals("API $api at $contrast", shows, showsChosenBorder(isChosen = true, api, contrast))
            }
        }
    }

    @Test
    fun anItemThatIsNotChosenNeverHasTheOutline() {
        listOf(33, 34).forEach { api ->
            assertEquals("API $api", false, showsChosenBorder(isChosen = false, api, 1f))
        }
    }
}
