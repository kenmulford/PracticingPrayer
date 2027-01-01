package com.multithreadedllc.prayercards

import com.multithreadedllc.prayercards.prayerkit.data.PrayerTagRecord
import com.multithreadedllc.prayercards.tags.selectedNames
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.w3c.dom.Element

// Gradle runs these tests in the module folder, android/app.
class ResultAnnouncementTests {
    private val strings = DocumentBuilderFactory.newInstance()
        .newDocumentBuilder()
        .parse(File("src/main/res/values/strings.xml"))

    private fun named(tag: String, name: String): Element {
        val nodes = strings.getElementsByTagName(tag)
        return (0 until nodes.length).map { nodes.item(it) as Element }.single { it.getAttribute("name") == name }
    }

    private fun string(name: String, argument: String? = null): String {
        val text = named("string", name).textContent
        return if (argument == null) text else text.format(argument)
    }

    /** The plural that English takes for [count]. */
    private fun counted(name: String, count: Int): String {
        val items = named("plurals", name).getElementsByTagName("item")
        val quantity = if (count == 1) "one" else "other"
        return (0 until items.length).map { items.item(it) as Element }
            .single { it.getAttribute("quantity") == quantity }
            .textContent
            .format(count)
    }

    private fun text(
        count: Int,
        unit: String = "card_count",
        emptyTitle: String = string("no_matching_cards"),
        filteredBy: String? = null,
    ) = ResultAnnouncement.text(true, count, counted(unit, count), emptyTitle, filteredBy)

    @Test
    fun aListThatIsNotNarrowedSaysNothing() {
        assertNull(ResultAnnouncement.text(false, 5, counted("card_count", 5), string("no_matching_cards"), null))
        assertNull(ResultAnnouncement.text(false, 0, counted("card_count", 0), string("no_matching_cards"), "x"))
    }

    @Test
    fun matchesAreCountedInTheListsUnit() {
        assertEquals("1 card", text(1))
        assertEquals("5 cards", text(5))
        assertEquals("1 prayer", text(1, unit = "prayer_count"))
        assertEquals("4 prayers", text(4, unit = "prayer_count"))
    }

    @Test
    fun noMatchSaysTheTitleOfTheEmptyState() {
        assertEquals("No Matching Cards", text(0))
        assertEquals(
            "No Matching Prayers",
            text(0, unit = "prayer_count", emptyTitle = string("no_matching_prayers")),
        )
        assertEquals("No Results for “peace”", text(0, emptyTitle = string("no_results_for", "peace")))
    }

    @Test
    fun theChosenTagsEndTheMessageInTheOrderOfTheFilterSheet() {
        val tags = listOf("Work", "Church", "Family").mapIndexed { index, name ->
            PrayerTagRecord(index + 1L, name, "#1E7870", isSystem = false, createdAtTicks = 0, updatedAtTicks = 0)
        }
        val filteredBy = string("filtered_by", selectedNames(setOf(3L, 1L), tags).joinToString())

        assertEquals("5 cards. Filtered by Work, Family", text(5, filteredBy = filteredBy))
        assertEquals("No Matching Cards. Filtered by Work, Family", text(0, filteredBy = filteredBy))
    }
}
