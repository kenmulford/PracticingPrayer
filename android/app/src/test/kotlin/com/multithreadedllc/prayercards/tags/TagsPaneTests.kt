package com.multithreadedllc.prayercards.tags

import androidx.compose.runtime.mutableStateOf
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import com.multithreadedllc.prayercards.AppTab
import com.multithreadedllc.prayercards.EditorRoute
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.Reset
import com.multithreadedllc.prayercards.TagsRoute
import com.multithreadedllc.prayercards.prayerkit.data.PrayerTagRecord
import com.multithreadedllc.prayercards.prayerkit.tags.TagSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun tags(vararg ids: Long) = TagRows.Loaded(
    ids.map { id ->
        TagSummary(
            PrayerTagRecord(
                id = id,
                name = "Tag $id",
                color = "#112233",
                isSystem = false,
                createdAtTicks = 0,
                updatedAtTicks = 0,
            ),
            prayerCount = 0,
        )
    },
)

/** The rules of the pair of Tags and the chosen tag's prayers, over the Tags stack. */
class TagsPaneTests {
    private val navigator = Navigator(
        selected = mutableStateOf<NavKey>(AppTab.Tags),
        stacks = AppTab.entries.associateWith { NavBackStack<NavKey>(it) },
        reset = mutableStateOf(Reset()),
    )

    private val stack get() = navigator.stack(AppTab.Tags)

    private fun chooseTagOneAndOpenPagesOverIt() {
        navigator.openTagFromList(1)
        navigator.open(TagsRoute.Prayer(5))
        navigator.open(TagsRoute.OpenedTag(2))
    }

    @Test
    fun choosingATagOpensItsPageOverTheList() {
        assertNull(navigator.openTagId)

        navigator.openTagFromList(1)

        assertEquals(listOf<NavKey>(AppTab.Tags, TagsRoute.TagPrayers(1)), stack)
        assertEquals(1L, navigator.openTagId)
        assertTrue(navigator.isOverTagsList(TagsRoute.TagPrayers(1)))
    }

    @Test
    fun choosingAnotherTagClosesThePagesOverTheLastOne() {
        chooseTagOneAndOpenPagesOverIt()
        assertEquals(1L, navigator.openTagId)
        assertFalse(navigator.isOverTagsList(TagsRoute.OpenedTag(2)))

        navigator.openTagFromList(3)

        assertEquals(listOf<NavKey>(AppTab.Tags, TagsRoute.TagPrayers(3)), stack)
    }

    @Test
    fun choosingTheOpenTagAgainChangesNothing() {
        chooseTagOneAndOpenPagesOverIt()
        val before = stack.toList()

        navigator.openTagFromList(1)

        assertEquals(before, stack)
    }

    @Test
    fun aDeletedOpenTagTakesEveryPageOffTheListAndLeavesAnEditor() {
        val editor = EditorRoute.TagEditor(tagId = 1)
        chooseTagOneAndOpenPagesOverIt()
        navigator.open(editor)

        navigator.closeGoneTag(tags(2, 3))

        assertEquals(listOf<NavKey>(AppTab.Tags, editor), stack)
        assertNull(navigator.openTagId)
    }

    @Test
    fun aDeletedOtherTagLeavesThePages() {
        chooseTagOneAndOpenPagesOverIt()
        val before = stack.toList()

        navigator.closeGoneTag(tags(1, 3))

        assertEquals(before, stack)
    }

    @Test
    fun aTagsReadThatFailedOrHasNotReturnedChangesNothing() {
        chooseTagOneAndOpenPagesOverIt()
        val before = stack.toList()

        navigator.closeGoneTag(TagRows.Failed)
        navigator.closeGoneTag(TagRows.Loading)

        assertEquals(before, stack)
    }
}
