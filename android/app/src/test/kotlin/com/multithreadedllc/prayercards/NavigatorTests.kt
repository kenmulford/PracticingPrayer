package com.multithreadedllc.prayercards

import androidx.compose.runtime.mutableStateOf
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import com.multithreadedllc.prayercards.cards.CardsPlace
import com.multithreadedllc.prayercards.cards.CardsState
import com.multithreadedllc.prayercards.cards.LOOSE_CARDS_ID
import com.multithreadedllc.prayercards.collections.collection
import com.multithreadedllc.prayercards.prayerkit.cards.CardList
import com.multithreadedllc.prayercards.prayerkit.cards.CardSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
    fun aRowOfTheSettingsListReplacesThePageOverItAndTheChosenRowKeepsIt() {
        navigator.select(AppTab.Settings)
        assertEquals(SettingsRoute.AppSettings, navigator.chosenSettingsPage)

        navigator.openFromSettingsList(SettingsRoute.Help)
        navigator.openFromSettingsList(SettingsRoute.Help)

        assertEquals(listOf<NavKey>(AppTab.Settings, SettingsRoute.Help), navigator.stack(AppTab.Settings))
        assertEquals(SettingsRoute.Help, navigator.chosenSettingsPage)

        navigator.openFromSettingsList(SettingsRoute.AppSettings)

        assertEquals(listOf<NavKey>(AppTab.Settings, SettingsRoute.AppSettings), navigator.stack(AppTab.Settings))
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

    private fun cards(vararg pages: NavKey): List<NavKey> = listOf(AppTab.Cards, *pages)

    private fun read(vararg collectionIds: Long, cardCount: Int = 1) = CardsState.Loaded(
        CardList(
            collectionIds.map { CardSection(boxId = it, box = collection(it, "Collection $it"), cards = emptyList()) },
            totalMatchCount = cardCount,
        ),
    )

    private fun inTwoPanes() {
        navigator.select(AppTab.Cards)
        navigator.laidOutInTwoPanes()
    }

    @Test
    fun aCollectionThatTheAppFillsInIsNotThePersonsAndLeavesWithOnePane() {
        inTwoPanes()

        navigator.fillCollectionPane(read(7, 8))

        assertEquals(cards(CardsRoute.Collection(7)), navigator.stack(AppTab.Cards))
        assertTrue(navigator.cardsPlace.isCollectionAutomatic)

        navigator.foldCards(CardsPlace.Shown.List)

        assertEquals(cards(), navigator.stack(AppTab.Cards))
        assertNull(navigator.heldCollectionId)
    }

    @Test
    fun theNextCollectionTakesThePlaceOfADeletedOneAndTheLastCardsDeleteLeavesNone() {
        inTwoPanes()
        navigator.openCollection(8)
        navigator.fillCollectionPane(read(7, 8, 9))

        navigator.closeCollection(8)
        navigator.fillCollectionPane(read(7, 9))

        assertEquals(cards(CardsRoute.Collection(9)), navigator.stack(AppTab.Cards))
        assertTrue(navigator.cardsPlace.isCollectionAutomatic)

        navigator.fillCollectionPane(read(7, 9, cardCount = 0))

        assertEquals(cards(), navigator.stack(AppTab.Cards))
        assertNull(navigator.heldCollectionId)
    }

    @Test
    fun aFailedReadChangesNoOpenCollection() {
        inTwoPanes()
        navigator.openCollection(8)

        navigator.fillCollectionPane(CardsState.Failed)

        assertEquals(cards(CardsRoute.Collection(8)), navigator.stack(AppTab.Cards))
        assertFalse(navigator.hasNoCollectionToOpen)
    }

    @Test
    fun backFromCollectionsBesideACollectionGoesHomeAndKeepsBothPanes() {
        navigator.open(HomeRoute.Overdue)
        inTwoPanes()
        navigator.openCollection(8)

        // NavDisplay asks once for each of the two pages that the previous scene lacks.
        navigator.goBack()
        navigator.goBack()

        assertEquals(AppTab.Home, navigator.tab)
        assertEquals(listOf<NavKey>(AppTab.Home, HomeRoute.Overdue), navigator.stack(AppTab.Home))
        assertEquals(cards(CardsRoute.Collection(8)), navigator.stack(AppTab.Cards))
        assertEquals(8L, navigator.heldCollectionId)

        navigator.goBack()

        assertEquals(listOf<NavKey>(AppTab.Home), navigator.stack(AppTab.Home))
    }

    @Test
    fun backToCollectionsInOnePaneLeavesNoCollectionChosen() {
        navigator.select(AppTab.Cards)
        navigator.openCollection(8)

        navigator.goBack()

        assertEquals(cards(), navigator.stack(AppTab.Cards))
        assertNull(navigator.heldCollectionId)

        navigator.openCollection(8)
        navigator.openFoundCard(3)
        navigator.goBack()

        assertNull(navigator.heldCollectionId)
    }

    @Test
    fun aResultsCardInTwoPanesClosesToTheCollectionThatWasOpen() {
        inTwoPanes()
        navigator.openCollection(8)

        navigator.openFoundCard(3)
        navigator.goBack()
        navigator.fillCollectionPane(read(7, 8))

        assertEquals(cards(CardsRoute.Collection(8)), navigator.stack(AppTab.Cards))
        assertFalse(navigator.cardsPlace.isCollectionAutomatic)
    }

    @Test
    fun aCollectionThatGoesTakesEveryPageOverItAndLeavesAnEditor() {
        val editor = EditorRoute.PrayerEditor(prayerId = null, cardId = 3)
        navigator.select(AppTab.Cards)
        navigator.openCollection(8)
        navigator.openCollectionCard(3)
        navigator.open(editor)

        navigator.closeCollection(8)

        assertEquals(cards(editor), navigator.stack(AppTab.Cards))
    }

    @Test
    fun anotherCardsRowReplacesTheOpenCardAndItsPagesAndTheOpenCardsRowKeepsThem() {
        navigator.select(AppTab.Cards)
        navigator.openCollection(7)
        navigator.openCollectionCard(3)
        navigator.open(CardsRoute.Prayer(5))

        navigator.openCollectionCard(3)
        val kept = navigator.stack(AppTab.Cards).toList()
        navigator.openCollectionCard(4)

        assertEquals(cards(CardsRoute.Collection(7), CardsRoute.Card(3), CardsRoute.Prayer(5)), kept)
        assertEquals(cards(CardsRoute.Collection(7), CardsRoute.Card(4)), navigator.stack(AppTab.Cards))
    }

    @Test
    fun anotherCollectionsRowReplacesTheOpenCollectionAndWhatIsOverIt() {
        navigator.openCollection(7)
        navigator.openCollectionCard(3)

        navigator.openCollection(8)

        assertEquals(cards(CardsRoute.Collection(8)), navigator.stack(AppTab.Cards))
    }

    @Test
    fun aSearchResultOpensItsCardWithNoCollection() {
        navigator.select(AppTab.Cards)
        navigator.openCollection(7)
        navigator.openCollectionCard(3)

        navigator.openFoundCard(3)
        val opened = navigator.stack(AppTab.Cards).toList()
        navigator.open(CardsRoute.Prayer(5))
        navigator.openFoundCard(3)

        assertEquals(cards(CardsRoute.Card(3)), opened)
        assertEquals(cards(CardsRoute.Card(3), CardsRoute.Prayer(5)), navigator.stack(AppTab.Cards))
    }

    @Test
    fun aSavedCardOpensOnCardsOverItsCollectionAndBackGoesToThatCollection() {
        navigator.select(AppTab.Tags)
        navigator.openTagFromList(2)

        navigator.openSavedCard(cardId = 3, collectionId = 7)

        assertEquals(AppTab.Cards, navigator.tab)
        assertEquals(cards(CardsRoute.Collection(7), CardsRoute.Card(3)), navigator.stack(AppTab.Cards))
        assertEquals(7L, navigator.heldCollectionId)
        assertEquals(listOf<NavKey>(AppTab.Tags, TagsRoute.TagPrayers(2)), navigator.stack(AppTab.Tags))

        navigator.goBack()

        assertEquals(cards(CardsRoute.Collection(7)), navigator.stack(AppTab.Cards))
        assertEquals(AppTab.Cards, navigator.tab)
    }

    @Test
    fun aSavedCardTakesThePlaceOfEveryPageOnCardsAsThePersonsOwnChoice() {
        navigator.select(AppTab.Cards)
        navigator.fillCollectionPane(read(8))
        navigator.openCollectionCard(4)
        navigator.open(CardsRoute.Prayer(5))
        navigator.fillCollectionPane(read(8))

        navigator.openSavedCard(cardId = 3, collectionId = LOOSE_CARDS_ID)

        assertEquals(
            cards(CardsRoute.Collection(LOOSE_CARDS_ID), CardsRoute.Card(3)),
            navigator.stack(AppTab.Cards),
        )
        assertFalse(navigator.cardsPlace.isCollectionAutomatic)
    }

    @Test
    fun onTwoPanesBackFromTheSavedCardLeavesItsCollectionBesideCollections() {
        navigator.laidOutInTwoPanes()
        navigator.openSavedCard(cardId = 3, collectionId = 7)

        navigator.goBack()

        assertEquals(cards(CardsRoute.Collection(7)), navigator.stack(AppTab.Cards))
        assertEquals(7L, navigator.heldCollectionId)
        assertEquals(AppTab.Cards, navigator.tab)
    }

    @Test
    fun aSavedCardChangesNothingOverAnEditorOnCards() {
        val editor = EditorRoute.CardEditor(cardId = null, collectionId = null)
        navigator.select(AppTab.Cards)
        navigator.openCollection(7)
        navigator.open(editor)

        navigator.openSavedCard(cardId = 3, collectionId = 8)

        assertEquals(cards(CardsRoute.Collection(7), editor), navigator.stack(AppTab.Cards))
        assertEquals(7L, navigator.heldCollectionId)
    }

    @Test
    fun closingTheCardTakesEveryPageOpenedFromItAndLeavesTheCollectionAndAnEditor() {
        val editor = EditorRoute.PrayerEditor(prayerId = null, cardId = 3)
        navigator.select(AppTab.Cards)
        navigator.openCollection(7)
        navigator.openCollectionCard(3)
        navigator.open(CardsRoute.Prayer(5))
        navigator.open(editor)

        navigator.closeCardPages()

        assertEquals(cards(CardsRoute.Collection(7), editor), navigator.stack(AppTab.Cards))
    }

    @Test
    fun onlyThePageOfTheOpenCardItselfIsTheOpenCardsPage() {
        navigator.select(AppTab.Cards)
        navigator.openCollectionCard(3)

        assertTrue(navigator.isOpenCardPage(CardsRoute.Card(3)))
        navigator.open(CardsRoute.Prayer(5))
        assertFalse(navigator.isOpenCardPage(CardsRoute.Prayer(5)))
        // The card opened again from its prayer is a page over the open card's.
        navigator.open(CardsRoute.Card(3))
        assertFalse(navigator.isOpenCardPage(CardsRoute.Card(3)))
        assertFalse(navigator.isOpenCardPage(HomeRoute.Card(3)))
    }

    @Test
    fun aMergeThatTookTheOpenCardOpensTheNewOneInItsPlace() {
        navigator.openCollection(7)
        navigator.openCollectionCard(3)

        navigator.replaceMergedCard(replaced = setOf(4, 5), mergedId = 40)
        val untouched = navigator.stack(AppTab.Cards).toList()
        navigator.replaceMergedCard(replaced = setOf(3, 4), mergedId = 40)

        assertEquals(cards(CardsRoute.Collection(7), CardsRoute.Card(3)), untouched)
        assertEquals(cards(CardsRoute.Collection(7), CardsRoute.Card(40)), navigator.stack(AppTab.Cards))
    }

    @Test
    fun aMergeThatMayNotOpenItsCardClosesTheOneItTook() {
        navigator.openCollection(7)
        navigator.openCollectionCard(3)

        navigator.replaceMergedCard(replaced = setOf(3, 4), mergedId = null)

        assertEquals(cards(CardsRoute.Collection(7)), navigator.stack(AppTab.Cards))
    }

    @Test
    fun aPageThatArrivesAfterAnEditorOpenedIsNotPutOverIt() {
        val editor = EditorRoute.QuickAdd
        navigator.open(editor)

        navigator.open(HomeRoute.Card(1))

        assertEquals(listOf<NavKey>(AppTab.Home, editor), navigator.stack(AppTab.Home))
    }

    @Test
    fun aListRowTappedAsAnEditorOpensPutsNothingOverIt() {
        val editor = EditorRoute.PrayerEditor(prayerId = null, cardId = null)
        navigator.select(AppTab.Prayers)
        navigator.open(editor)
        navigator.openFromList(PrayersRoute.Prayer(1))
        navigator.select(AppTab.Tags)
        navigator.open(editor)
        navigator.openTagFromList(2)
        navigator.select(AppTab.Settings)
        navigator.open(SettingsRoute.Collections)
        navigator.open(editor)
        navigator.openFromSettingsList(SettingsRoute.Help)

        assertEquals(listOf<NavKey>(AppTab.Prayers, editor), navigator.stack(AppTab.Prayers))
        assertEquals(listOf<NavKey>(AppTab.Tags, editor), navigator.stack(AppTab.Tags))
        assertEquals(
            listOf<NavKey>(AppTab.Settings, SettingsRoute.Collections, editor),
            navigator.stack(AppTab.Settings),
        )
    }

    @Test
    fun aCardOrCollectionThatOpensAfterAnEditorChangesNothingUnderIt() {
        val editor = EditorRoute.CardEditor(cardId = null, collectionId = null)
        navigator.select(AppTab.Cards)
        navigator.openCollection(7)
        navigator.open(editor)

        navigator.openCollection(8)
        navigator.openCollectionCard(3)
        navigator.openFoundCard(4)

        assertEquals(cards(CardsRoute.Collection(7), editor), navigator.stack(AppTab.Cards))
        assertEquals(7L, navigator.heldCollectionId)
    }

    @Test
    fun aMergeThatEndsUnderAnEditorPutsTheNewCardBelowIt() {
        val editor = EditorRoute.CardEditor(cardId = null, collectionId = 7)
        navigator.select(AppTab.Cards)
        navigator.openCollection(7)
        navigator.openCollectionCard(3)
        navigator.open(editor)

        navigator.replaceMergedCard(replaced = setOf(3, 4), mergedId = 40)

        assertEquals(cards(CardsRoute.Collection(7), CardsRoute.Card(40), editor), navigator.stack(AppTab.Cards))
    }
}
