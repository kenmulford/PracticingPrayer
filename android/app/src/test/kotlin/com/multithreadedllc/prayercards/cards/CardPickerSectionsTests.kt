package com.multithreadedllc.prayercards.cards

import com.multithreadedllc.prayercards.prayerkit.cards.CardList
import com.multithreadedllc.prayercards.prayerkit.cards.CardListItem
import com.multithreadedllc.prayercards.prayerkit.cards.CardSection
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import org.junit.Assert.assertEquals
import org.junit.Test

private fun card(id: Long, title: String, isMasked: Boolean = false) = CardListItem(
    card = PrayerCardRecord(
        id = id,
        title = title,
        canNotify = false,
        prayerFrequency = PrayerFrequency.Weekly,
        isAnswered = false,
        isFavorite = false,
        isSystem = false,
        isImported = false,
        protectionMode = null,
        boxId = null,
        preArchiveBoxId = null,
        systemKey = null,
        createdAtTicks = 0,
        updatedAtTicks = 0,
    ),
    activePrayerCount = null,
    previewTitles = emptyList(),
    hasAnsweredPrayers = null,
    isMasked = isMasked,
)

private fun box(id: Long, mode: CardProtectionMode = CardProtectionMode.Unprotected) = CardBoxRecord(
    id = id,
    name = "Sections box $id",
    isSystem = false,
    systemKey = null,
    sortOrder = 0,
    protectAllCards = mode != CardProtectionMode.Unprotected,
    cardProtectionMode = mode,
    createdAtTicks = 0,
    updatedAtTicks = 0,
)

private val LOOSE = CardSection(boxId = 0, box = null, cards = listOf(card(1, "In Loose")))
private val HIDDEN = CardSection(
    boxId = 1,
    box = box(1, CardProtectionMode.Hidden),
    // A card's own lock outranks its collection, so `cardList` keeps it, masked.
    cards = listOf(card(2, "Protected", isMasked = true)),
)
private val LOCKED = CardSection(
    boxId = 2,
    box = box(2, CardProtectionMode.LockedVisible),
    cards = listOf(card(3, "Protected", isMasked = true)),
)
private val OPEN = CardSection(boxId = 3, box = box(3), cards = listOf(card(4, "In Open")))
private val EMPTY = CardSection(boxId = 4, box = box(4), cards = emptyList())

private val LIST = CardList(listOf(LOOSE, HIDDEN, LOCKED, OPEN, EMPTY), totalMatchCount = 4)

class CardPickerSectionsTests {
    @Test
    fun theCardPickerLeavesOutAHiddenCollectionAndMarksALockedOne() {
        val sections = pickerSections(LIST, isSessionUnlocked = false)

        assertEquals(listOf(LOOSE, LOCKED, OPEN), sections.map { it.section })
        assertEquals(listOf(false, true, false), sections.map { it.isLocked })
    }

    @Test
    fun theCardPickerShowsEveryCollectionUnmarkedWhileUnlocked() {
        val sections = pickerSections(LIST, isSessionUnlocked = true)

        assertEquals(listOf(LOOSE, HIDDEN, LOCKED, OPEN), sections.map { it.section })
        assertEquals(listOf(false, false, false, false), sections.map { it.isLocked })
    }

    @Test
    fun aCollectionWithNoCardHasNoSection() {
        val list = CardList(listOf(LOOSE.copy(cards = emptyList()), EMPTY), totalMatchCount = 0)

        assertEquals(emptyList<PickerSection>(), pickerSections(list, isSessionUnlocked = false))
        assertEquals(emptyList<PickerSection>(), pickerSections(list, isSessionUnlocked = true))
    }
}
