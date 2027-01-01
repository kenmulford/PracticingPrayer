package com.multithreadedllc.prayercards.cards

import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.prayerkit.cards.CardListItem
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import org.junit.Assert.assertEquals
import org.junit.Test

/** The words of `strings.xml` that a card uses. */
private val words = CardWords(
    string = {
        when (it) {
            R.string.protected_label -> "Protected"
            R.string.unlock_to_see_prayers -> "Unlock to see prayers"
            R.string.protected_locked -> "Protected, locked"
            R.string.collection_card_no_active_prayers -> "No active prayers"
            R.string.no_prayers_yet -> "No prayers yet"
            R.string.favorite -> "Favorite"
            R.string.hidden -> "Hidden"
            else -> error("No word for $it")
        }
    },
    plural = { id, count ->
        val one = count == 1
        when (id) {
            R.plurals.more_prayers -> "… and $count more ${if (one) "prayer" else "prayers"}"
            R.plurals.active_prayer_count -> "$count active ${if (one) "prayer" else "prayers"}"
            else -> error("No word for $id")
        }
    },
)

internal fun listItem(
    title: String,
    id: Long = 1,
    active: Int = 0,
    previews: List<String> = emptyList(),
    hasAnswered: Boolean = false,
    isFavorite: Boolean = false,
    isMasked: Boolean = false,
) = CardListItem(
    card = PrayerCardRecord(
        id = id,
        title = title,
        canNotify = false,
        prayerFrequency = PrayerFrequency.Weekly,
        isAnswered = false,
        isFavorite = isFavorite,
        isSystem = false,
        isImported = false,
        protectionMode = null,
        boxId = null,
        preArchiveBoxId = null,
        systemKey = null,
        createdAtTicks = 0,
        updatedAtTicks = 0,
    ),
    activePrayerCount = active.takeUnless { isMasked },
    previewTitles = previews,
    hasAnsweredPrayers = hasAnswered.takeUnless { isMasked },
    isMasked = isMasked,
)

class CollectionCardContentTests {
    private fun content(item: CardListItem) = CollectionCardContent.of(item, words)

    private fun secondary(text: String) = CollectionCardContent.Line(text, isSecondary = true)

    @Test
    fun aMaskedCardTakesNothingFromItsRecord() {
        // What the record would give, were it read.
        val item = listItem(
            "Sarah Mitchell",
            previews = listOf("Healing"),
            isFavorite = true,
            isMasked = true,
        )

        val content = content(item)

        assertEquals(
            CollectionCardContent(
                isLocked = true,
                name = "Protected",
                isFavorite = false,
                count = null,
                lines = listOf(secondary("Unlock to see prayers")),
                voiceOverLabel = "Protected, locked",
            ),
            content,
        )
        assertEquals(content, CollectionCardContent.of(item, words, isHidden = true))
        assertEquals(
            emptyList<CardRowAction>(),
            CardRowActionModel(isFavorite = true, isArchived = false, isSystem = false, isMasked = item.isMasked)
                .menuActions,
        )
    }

    @Test
    fun aHiddenCardIsMarkedAndReadAsHiddenBeforeFavorite() {
        val item = listItem("Card", active = 3, previews = listOf("a", "b"), isFavorite = true)

        val content = CollectionCardContent.of(item, words, isHidden = true)

        assertEquals(true, content.isHidden)
        assertEquals("Card, Hidden, Favorite, 3 active prayers, a, b", content.voiceOverLabel)
        assertEquals(false, content(item).isHidden)
    }

    @Test
    fun aCardShowsItsFirstTwoPrayersAndThenHowManyMore() {
        val cases = listOf(
            Triple(1, listOf("Rest"), null),
            Triple(2, listOf("Healing", "Rest"), null),
            Triple(3, listOf("Healing", "Rest"), "… and 1 more prayer"),
            Triple(4, listOf("Healing", "Rest"), "… and 2 more prayers"),
        )
        for ((count, previews, more) in cases) {
            val content = content(listItem("Card", active = count, previews = previews, hasAnswered = true))

            assertEquals(count, content.count)
            assertEquals(
                previews.map { CollectionCardContent.Line(it) } + listOfNotNull(more?.let(::secondary)),
                content.lines,
            )
        }
    }

    @Test
    fun aCardWithNoActivePrayerSaysWhichKindOfEmptyItIs() {
        for ((hasAnswered, note) in listOf(false to "No prayers yet", true to "No active prayers")) {
            val content = content(listItem("Card", hasAnswered = hasAnswered))

            assertEquals(0, content.count)
            assertEquals(listOf(secondary(note)), content.lines)
            assertEquals("Card, $note", content.voiceOverLabel)
        }
    }

    @Test
    fun theLabelReadsTheNameTheCountAndTheShownPrayers() {
        val content = content(listItem("Card", active = 1, previews = listOf("a")))

        assertEquals("Card, 1 active prayer, a", content.voiceOverLabel)
    }

    @Test
    fun theLabelSaysFavoriteAndLeavesOutHowManyMore() {
        val content = content(listItem("Card", active = 3, previews = listOf("a", "b"), isFavorite = true))

        assertEquals(true, content.isFavorite)
        assertEquals("Card, Favorite, 3 active prayers, a, b", content.voiceOverLabel)
    }

    @Test
    fun aFavoriteWithNoPrayerIsReadAsOne() {
        val content = content(listItem("Card", isFavorite = true))

        assertEquals("Card, Favorite, No prayers yet", content.voiceOverLabel)
    }

    @Test
    fun aHiddenFavoriteWithNoActivePrayerIsReadWithBothMarks() {
        val item = listItem("Card", hasAnswered = true, isFavorite = true)

        val content = CollectionCardContent.of(item, words, isHidden = true)

        assertEquals("Card, Hidden, Favorite, No active prayers", content.voiceOverLabel)
    }
}
