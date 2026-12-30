package com.multithreadedllc.prayercards

import androidx.compose.runtime.mutableStateOf
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import org.junit.Assert.assertEquals
import org.junit.Test

class NavigatorTests {
    private val navigator = Navigator(
        selected = mutableStateOf<NavKey>(AppTab.Home),
        stacks = AppTab.entries.associateWith { NavBackStack<NavKey>(it) },
        reset = mutableStateOf(Reset()),
    )

    @Test
    fun aSecondTapDoesNotOpenTheSameScreenTwice() {
        navigator.open(HomeRoute.Card(1))
        navigator.open(HomeRoute.Card(1))

        assertEquals(listOf<NavKey>(AppTab.Home, HomeRoute.Card(1)), navigator.stack(AppTab.Home))
    }
}
