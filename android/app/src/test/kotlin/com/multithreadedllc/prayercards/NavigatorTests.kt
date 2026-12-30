package com.multithreadedllc.prayercards

import androidx.compose.runtime.mutableStateOf
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
    fun anotherRowOfThePrayersListReplacesThePagesOverItAndTheSameRowKeepsThem() {
        navigator.select(AppTab.Prayers)
        navigator.openFromList(PrayersRoute.Prayer(1))
        navigator.open(PrayersRoute.Card(5))

        navigator.openFromList(PrayersRoute.Prayer(1))

        assertEquals(
            listOf<NavKey>(AppTab.Prayers, PrayersRoute.Prayer(1), PrayersRoute.Card(5)),
            navigator.stack(AppTab.Prayers),
        )
        assertEquals(1L, navigator.openPrayerId)

        navigator.openFromList(PrayersRoute.Prayer(2))

        assertEquals(listOf<NavKey>(AppTab.Prayers, PrayersRoute.Prayer(2)), navigator.stack(AppTab.Prayers))
    }

    @Test
    fun onlyThePageDirectlyOverThePrayersListIsOverIt() {
        navigator.select(AppTab.Prayers)
        navigator.openFromList(PrayersRoute.Prayer(1))
        navigator.open(PrayersRoute.Card(5))

        assertEquals(true, navigator.isOverPrayersList(PrayersRoute.Prayer(1)))
        assertEquals(false, navigator.isOverPrayersList(PrayersRoute.Card(5)))
    }

    @Test
    fun aDeletedOpenPrayerTakesItsPagesOffTheListAndLeavesAnEditor() {
        val editor = EditorRoute.PrayerEditor(prayerId = 1, cardId = null)
        navigator.select(AppTab.Prayers)
        navigator.openFromList(PrayersRoute.Prayer(1))
        navigator.open(PrayersRoute.Card(5))
        navigator.open(editor)

        navigator.closeDeletedPrayer(2)
        assertEquals(4, navigator.stack(AppTab.Prayers).size)

        navigator.closeDeletedPrayer(1)

        assertEquals(listOf<NavKey>(AppTab.Prayers, editor), navigator.stack(AppTab.Prayers))
        assertNull(navigator.openPrayerId)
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
