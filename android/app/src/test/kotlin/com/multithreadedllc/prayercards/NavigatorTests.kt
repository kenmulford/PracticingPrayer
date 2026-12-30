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

    @Test
    fun aCutTakesTheFirstHiddenPageAndAllOverItFromEachDestinationButSettings() {
        navigator.open(HomeRoute.Overdue)
        navigator.open(HomeRoute.Card(1))
        navigator.open(EditorRoute.CardEditor(cardId = 1, collectionId = null))
        navigator.select(AppTab.Cards)
        navigator.open(CardsRoute.Collection(3))
        navigator.open(CardsRoute.Card(2))
        navigator.select(AppTab.Settings)
        navigator.open(SettingsRoute.About)

        navigator.cut(setOf(HomeRoute.Card(1)), count = 1)

        assertEquals(listOf<NavKey>(AppTab.Home, HomeRoute.Overdue), navigator.stack(AppTab.Home))
        assertEquals(
            listOf<NavKey>(AppTab.Cards, CardsRoute.Collection(3), CardsRoute.Card(2)),
            navigator.stack(AppTab.Cards),
        )
        assertEquals(listOf<NavKey>(AppTab.Settings, SettingsRoute.About), navigator.stack(AppTab.Settings))
        assertEquals(1, navigator.lockCount)
    }

    @Test
    fun aLockOfAnUnlockedSessionClosesTheCollectionsPageAlsoFromUnderItsEditor() {
        val editor = EditorRoute.CollectionEditor(collectionId = null)
        navigator.select(AppTab.Settings)
        navigator.open(SettingsRoute.Collections)
        navigator.open(editor)

        navigator.onSessionUnlocked(false)
        assertEquals(3, navigator.stack(AppTab.Settings).size)

        navigator.onSessionUnlocked(true)
        navigator.onSessionUnlocked(false)

        assertEquals(listOf<NavKey>(AppTab.Settings, editor), navigator.stack(AppTab.Settings))
    }
}
