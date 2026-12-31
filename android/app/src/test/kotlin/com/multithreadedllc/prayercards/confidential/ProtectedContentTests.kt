package com.multithreadedllc.prayercards.confidential

import androidx.compose.runtime.mutableStateOf
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.sqlite.execSQL
import com.multithreadedllc.prayercards.AppTab
import com.multithreadedllc.prayercards.CardsRoute
import com.multithreadedllc.prayercards.EditorRoute
import com.multithreadedllc.prayercards.HomeRoute
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.PrayersRoute
import com.multithreadedllc.prayercards.Reset
import com.multithreadedllc.prayercards.SettingsRoute
import com.multithreadedllc.prayercards.TagsRoute
import com.multithreadedllc.prayercards.cards.MemoryKeyValueStore
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import java.io.File
import java.time.LocalDateTime
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val MISSING = 987_654L

class ProtectedContentTests {
    private val now = LocalDateTime.of(2026, 3, 10, 9, 0)

    // Gradle runs a module's tests from the module's directory.
    private val file = File.createTempFile("protected", ".db").also {
        File("../../contracts/db/long-upgraded.db").copyTo(it, overwrite = true)
    }
    private val database = PrayerDatabase(file.path)
    private val content = ProtectedContent(database)

    private val locked = collection("Content Locked", CardProtectionMode.LockedVisible)
    private val hidden = collection("Content Hidden", CardProtectionMode.Hidden)
    private val card = card("Open card")

    // Protected by its collection alone.
    private val lockedCard = card("Shut card", locked)
    private val prayer = prayer("Open prayer", card)
    private val lockedPrayer = prayer("Shut prayer", lockedCard)

    @After
    fun closeDatabase() {
        database.close()
        file.delete()
    }

    @Test
    fun protectedAndMissingCardsAndPrayersAreHidden() {
        assertFalse(content.hidesCard(card))
        assertTrue(content.hidesCard(lockedCard))
        assertTrue(content.hidesCard(MISSING))
        assertFalse(content.hidesPrayer(prayer))
        assertTrue(content.hidesPrayer(lockedPrayer))
        assertTrue(content.hidesPrayer(MISSING))
        assertFalse(content.hidesAnyPrayer(listOf(prayer)))
        assertTrue(content.hidesAnyPrayer(listOf(prayer, lockedPrayer)))
    }

    @Test
    fun aLockLeavesAnArchivedPrayerOpenUnlessItIsProtected() {
        run("UPDATE PrayerCard SET BoxId = (SELECT Id FROM CardBox WHERE SystemKey = 'archived') WHERE Id = $card")
        assertFalse(content.hidesPrayer(prayer))

        run("UPDATE PrayerCard SET ProtectionMode = 1 WHERE Id = $card")
        assertTrue(content.hidesPrayer(prayer))
    }

    @Test
    fun onlyAHiddenOrAMissingCollectionIsHidden() {
        assertFalse(content.hidesCollection(locked))
        assertTrue(content.hidesCollection(hidden))
        assertTrue(content.hidesCollection(MISSING))
    }

    @Test
    fun whatCannotBeReadIsHidden() {
        database.close()

        for (unreadable in listOf(content, ProtectedContent(database = null))) {
            assertTrue(unreadable.hidesCard(card))
            assertTrue(unreadable.hidesPrayer(prayer))
            assertTrue(unreadable.hidesAnyPrayer(listOf(prayer)))
            assertTrue(unreadable.hidesCollection(locked))
        }
    }

    @Test
    fun onlyTheRoutesThatShowProtectedContentAreHidden() {
        assertTrue(content.hides(HomeRoute.Card(lockedCard)))
        assertFalse(content.hides(HomeRoute.Overdue))
        assertTrue(content.hides(CardsRoute.Prayer(lockedPrayer)))
        assertFalse(content.hides(CardsRoute.Card(card)))
        assertTrue(content.hides(PrayersRoute.Card(lockedCard)))
        assertTrue(content.hides(TagsRoute.Prayer(lockedPrayer)))
        assertFalse(content.hides(PrayersRoute.TagPrayers(MISSING)))
        assertFalse(content.hides(TagsRoute.OpenedTag(MISSING)))
        assertFalse(content.hides(CardsRoute.Collection(hidden)))
        assertFalse(content.hides(AppTab.Cards))
    }

    @Test
    fun aSavedCollectionPageComesBackOnlyForANormalCollectionAndForLooseCards() {
        val normal = CollectionStore(database).create("Content Normal", now, isSessionUnlocked = true).id

        assertFalse(content.hidesSaved(CardsRoute.Collection(normal)))
        assertFalse(content.hidesSaved(CardsRoute.Collection(0)))
        assertTrue(content.hidesSaved(CardsRoute.Collection(locked)))
        assertTrue(content.hidesSaved(CardsRoute.Collection(hidden)))
        assertTrue(content.hidesSaved(CardsRoute.Collection(MISSING)))
    }

    @Test
    fun aSavedEditorComesBackOnlyWhenWhatItNamesMayShow() {
        assertFalse(content.hidesSaved(EditorRoute.PrayerEditor(prayerId = prayer, cardId = null)))
        assertTrue(content.hidesSaved(EditorRoute.PrayerEditor(prayerId = lockedPrayer, cardId = null)))
        assertTrue(content.hidesSaved(EditorRoute.PrayerEditor(prayerId = null, cardId = lockedCard)))
        assertFalse(content.hidesSaved(EditorRoute.PrayerEditor(prayerId = null, cardId = null)))
        assertFalse(content.hidesSaved(EditorRoute.CardEditor(cardId = card, collectionId = null)))
        assertTrue(content.hidesSaved(EditorRoute.CardEditor(cardId = lockedCard, collectionId = null)))
        assertTrue(content.hidesSaved(EditorRoute.CardEditor(cardId = null, collectionId = locked)))
        assertFalse(content.hidesSaved(EditorRoute.CardEditor(cardId = null, collectionId = null)))
        assertTrue(content.hidesSaved(EditorRoute.CollectionEditor(collectionId = locked)))
        assertFalse(content.hidesSaved(EditorRoute.CollectionEditor(collectionId = null)))
    }

    @Test
    fun theRestoreCheckCutsEachStackAtItsFirstPageThatMayNotComeBack() = runBlocking {
        val normal = CollectionStore(database).create("Content Normal", now, isSessionUnlocked = true).id
        val navigator = navigator()
        navigator.open(HomeRoute.Overdue)
        navigator.open(HomeRoute.Card(card))
        navigator.open(HomeRoute.Card(lockedCard))
        navigator.open(HomeRoute.Prayer(prayer))
        navigator.select(AppTab.Cards)
        navigator.open(CardsRoute.Collection(normal))
        navigator.open(CardsRoute.Card(card))
        navigator.open(CardsRoute.Collection(locked))
        navigator.open(CardsRoute.Card(card))
        navigator.select(AppTab.Prayers)
        navigator.open(PrayersRoute.TagPrayers(MISSING))
        navigator.open(PrayersRoute.Prayer(prayer))
        navigator.open(PrayersRoute.Prayer(lockedPrayer))
        navigator.select(AppTab.Tags)
        navigator.open(TagsRoute.OpenedTag(MISSING))
        navigator.open(TagsRoute.Card(MISSING))
        navigator.open(TagsRoute.Card(card))
        navigator.select(AppTab.Settings)
        navigator.open(SettingsRoute.About)

        navigator.closeSavedPages(content)

        assertEquals(
            listOf<NavKey>(AppTab.Home, HomeRoute.Overdue, HomeRoute.Card(card)),
            navigator.stack(AppTab.Home),
        )
        assertEquals(
            listOf<NavKey>(AppTab.Cards, CardsRoute.Collection(normal), CardsRoute.Card(card)),
            navigator.stack(AppTab.Cards),
        )
        assertEquals(
            listOf<NavKey>(AppTab.Prayers, PrayersRoute.TagPrayers(MISSING), PrayersRoute.Prayer(prayer)),
            navigator.stack(AppTab.Prayers),
        )
        assertEquals(listOf<NavKey>(AppTab.Tags, TagsRoute.OpenedTag(MISSING)), navigator.stack(AppTab.Tags))
        assertEquals(listOf<NavKey>(AppTab.Settings, SettingsRoute.About), navigator.stack(AppTab.Settings))
        assertEquals(AppTab.Settings, navigator.tab)
    }

    @Test
    fun theRestoreCheckTakesEveryRecordPageWhenNothingCanBeRead() = runBlocking {
        val navigator = navigator()
        navigator.open(HomeRoute.Card(card))
        navigator.select(AppTab.Cards)
        navigator.open(CardsRoute.Collection(0))
        navigator.open(CardsRoute.Collection(locked))
        navigator.select(AppTab.Prayers)
        navigator.open(PrayersRoute.Prayer(prayer))
        navigator.select(AppTab.Tags)
        navigator.open(TagsRoute.OpenedTag(MISSING))
        navigator.open(TagsRoute.Prayer(prayer))
        database.close()

        navigator.closeSavedPages(content)

        assertEquals(listOf<NavKey>(AppTab.Home), navigator.stack(AppTab.Home))
        assertEquals(listOf<NavKey>(AppTab.Cards, CardsRoute.Collection(0)), navigator.stack(AppTab.Cards))
        assertEquals(listOf<NavKey>(AppTab.Prayers), navigator.stack(AppTab.Prayers))
        assertEquals(listOf<NavKey>(AppTab.Tags, TagsRoute.OpenedTag(MISSING)), navigator.stack(AppTab.Tags))
    }

    private fun navigator() = Navigator(
        selected = mutableStateOf<NavKey>(AppTab.Home),
        stacks = AppTab.entries.associateWith { NavBackStack<NavKey>(it) },
        reset = mutableStateOf(Reset()),
    )

    private fun collection(name: String, mode: CardProtectionMode): Long {
        val store = CollectionStore(database)
        val id = store.create(name, now, isSessionUnlocked = true).id
        store.setProtection(id, protectAllCards = true, mode, now, ownerVerified = true)
        return id
    }

    private fun card(title: String, boxId: Long = 0): Long =
        CardMutations(database, AppPreferences(MemoryKeyValueStore())).create(CardDraft(title, boxId), now).id

    private fun prayer(title: String, cardId: Long): Long =
        PrayerStore(database).create(PrayerDraft(cardId, title), now)

    private fun run(sql: String) = database.write { it.execSQL(sql) }
}
