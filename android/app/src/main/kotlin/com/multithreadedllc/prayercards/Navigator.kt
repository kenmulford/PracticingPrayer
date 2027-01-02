package com.multithreadedllc.prayercards

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSerializable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.serialization.NavKeySerializer
import com.multithreadedllc.prayercards.cards.CardsPlace
import com.multithreadedllc.prayercards.cards.CardsState
import com.multithreadedllc.prayercards.cards.CollectionProtection
import com.multithreadedllc.prayercards.tags.TagRows
import java.util.UUID
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

/** Tells apart what this process saved, because the database generation restarts at zero with it. */
private val PROCESS = UUID.randomUUID().toString()

/**
 * The last rise of the database generation that the stacks were cleared for, and the count of those
 * clearings.
 */
@Serializable
internal data class Reset(val process: String = "", val generation: Int = 0, val epoch: Int = 0)

/** The count of locks that the stacks are cut for, and whether the session was last seen unlocked. */
@Serializable
internal data class SeenLock(val process: String = "", val count: Int = 0, val isUnlocked: Boolean = false)

/** What Cards holds beside its stack, as IDs and flags only. */
@Serializable
internal data class CardsHeld(
    /** The collection that two panes show, chosen or filled in. */
    val collectionId: Long? = null,
    /** The collections last listed with [collectionId] among them, in their order. */
    val listedIds: List<Long> = emptyList(),
    val place: CardsPlace = CardsPlace(),
    /** Whether Cards was last laid out in two panes, which a new activity must know too. */
    val isInTwoPanes: Boolean = false,
)

/** One back stack for each destination and the destination that shows, all of which survive process death. */
class Navigator internal constructor(
    private val selected: MutableState<NavKey>,
    private val stacks: Map<AppTab, NavBackStack<NavKey>>,
    private val reset: MutableState<Reset>,
    private val seenLock: MutableState<SeenLock> = mutableStateOf(SeenLock()),
    private val cardsHeld: MutableState<CardsHeld> = mutableStateOf(CardsHeld()),
) {
    /** The destination that shows. */
    val tab: AppTab get() = selected.value as AppTab

    /**
     * Changes when the database is replaced. It is part of each entry's content key, so the state
     * that a screen saved before the change is dropped.
     */
    internal val epoch: Int get() = reset.value.epoch

    private var pendingTop by mutableStateOf<AppTab?>(null)

    /** What the two panes of Prayers tell each other. */
    internal val prayersPanes = PaneLink()

    /** The prayer whose pages are over the Prayers list, the first of them that there is. */
    internal val openPrayerId: Long?
        get() = stacks.getValue(AppTab.Prayers).firstNotNullOfOrNull { (it as? PrayersRoute.Prayer)?.id }

    /** What the two panes of Tags tell each other. */
    internal val tagsPanes = PaneLink()

    /** The tag chosen in the Tags list, whose page lies on the list. */
    internal val openTagId: Long?
        get() = (stacks.getValue(AppTab.Tags).getOrNull(1) as? TagsRoute.TagPrayers)?.id

    /** What the two panes of Cards tell each other. */
    internal val cardsPanes = PaneLink()

    /** What the panes of [key]'s destination tell each other, or null for a destination with one pane. */
    internal fun panesOf(key: NavKey): PaneLink? = when (key) {
        is CardsRoute -> cardsPanes
        is PrayersRoute -> prayersPanes
        is TagsRoute -> tagsPanes
        else -> null
    }

    /** The collection whose page is open, which is the page directly on Collections. */
    internal val openCollectionId: Long? get() = (cardsPages().firstOrNull() as? CardsRoute.Collection)?.id

    /** The card whose pages are over Collections or the open collection, the first of them that there is. */
    internal val openCardId: Long?
        get() = cardsPages().firstNotNullOfOrNull { (it as? CardsRoute.Card)?.id }

    /** Whether [key]'s page is the open card's own, and not one that was opened from it. */
    internal fun isOpenCardPage(key: NavKey): Boolean {
        val pages = cardsPages()
        val card = pages.indexOfFirst { it is CardsRoute.Card }
        return card >= 0 && pages.lastIndexOf(key) == card
    }

    internal val heldCollectionId: Long? get() = cardsHeld.value.collectionId

    internal val cardsPlace: CardsPlace get() = cardsHeld.value.place

    /** Whether the second pane of Cards, with no collection on it, has none to open. Not before the first read. */
    internal var hasNoCollectionToOpen by mutableStateOf(false)
        private set

    /** The person did something on Cards, which makes a collection that the app filled in their own choice. */
    internal fun cardsTapped() {
        cardsHeld.value = cardsHeld.value.copy(place = cardsPlace.personTapped())
    }

    /** Shows the collection [id] in place of every page of Cards, or keeps them when it is open already. */
    internal fun openCollection(id: Long) {
        if (isEditing(AppTab.Cards)) return
        hold(id)
        cardsTapped()
        if (openCollectionId == id) return
        closeAllCardsPages()
        stacks.getValue(AppTab.Cards).add(CardsRoute.Collection(id))
    }

    /**
     * Shows the card [id] over the open collection in place of the open card's pages, or keeps them when they
     * are that card's.
     */
    internal fun openCollectionCard(id: Long) {
        if (isEditing(AppTab.Cards)) return
        cardsTapped()
        if (openCardId == id) return
        closeCardPages()
        stacks.getValue(AppTab.Cards).add(CardsRoute.Card(id))
    }

    /**
     * Shows the card [id] of a search result with no collection open, because the collection that is open
     * can be another card's.
     */
    internal fun openFoundCard(id: Long) {
        if (isEditing(AppTab.Cards)) return
        if (openCollectionId == null && openCardId == id) return
        closeAllCardsPages()
        stacks.getValue(AppTab.Cards).add(CardsRoute.Card(id))
    }

    /**
     * Selects Cards and shows the saved card [cardId] over its collection [collectionId], in place of every
     * page of Cards.
     */
    internal fun openSavedCard(cardId: Long, collectionId: Long) {
        if (isEditing(AppTab.Cards)) return
        // Not through select, which cuts the stack of a destination that shows already.
        selected.value = AppTab.Cards
        closeAllCardsPages()
        hold(collectionId)
        cardsTapped()
        val stack = stacks.getValue(AppTab.Cards)
        stack.add(CardsRoute.Collection(collectionId))
        stack.add(CardsRoute.Card(cardId))
    }

    /** Takes the open card's page off Cards, with every page that was opened from it. */
    internal fun closeCardPages() {
        val pages = cardsPages()
        val card = pages.indexOfFirst { it is CardsRoute.Card }
        if (card < 0) return
        val closed = pages.drop(card).toSet()
        stacks.getValue(AppTab.Cards).removeAll { it in closed }
        cardsTapped()
    }

    /** The open card and the pages opened from it. */
    internal fun openCardPages(): List<CardsRoute> = cardsPages().dropWhile { it !is CardsRoute.Card }

    /** Takes the collection [id], when it is the open one, off Cards with every page over it, and leaves an editor. */
    internal fun closeCollection(id: Long) {
        if (openCollectionId == id) closeAllCardsPages()
    }

    /**
     * Writes on Cards the collection that the second pane shows while Collections is alone there, and closes the
     * open one once no card is left. [read] is a read of every card, which no search or tag filter narrows.
     */
    internal fun fillCollectionPane(read: CardsState) {
        if (openCardId != null) return
        val stack = stacks.getValue(AppTab.Cards)
        // An editor over the pages keeps them as they are.
        if (stack.lastOrNull() is EditorRoute) return
        if (read is CardsState.Failed && stack.size == 1) hasNoCollectionToOpen = true
        if (read !is CardsState.Loaded) return
        val hasCards = read.list.totalMatchCount > 0
        val rows = if (hasCards) {
            CollectionProtection.rootSections(read.list.sections, read.isSessionUnlocked).let { it.user + it.system }
        } else {
            emptyList()
        }
        if (!hasCards) closeAllCardsPages()
        val held = cardsHeld.value
        val listedIds = rows.map { it.boxId }
        if (stack.size > 1) {
            if (held.collectionId in listedIds) cardsHeld.value = held.copy(listedIds = listedIds)
            return
        }
        val pick = CollectionProtection.selection(rows, held.listedIds, held.collectionId, read.isSessionUnlocked)
        cardsHeld.value = held.copy(
            collectionId = pick,
            listedIds = if (pick == null) held.listedIds else listedIds,
            place = if (pick == held.collectionId) held.place else held.place.appSelectedCollection(),
        )
        if (pick != null) stack.add(CardsRoute.Collection(pick))
        hasNoCollectionToOpen = pick == null
    }

    /** Whether one pane follows two, so that the stack of Cards is not yet what one pane shows. */
    internal fun awaitsFold(isOnePane: Boolean): Boolean = isOnePane && cardsHeld.value.isInTwoPanes

    internal fun laidOutInTwoPanes() {
        cardsHeld.value = cardsHeld.value.copy(isInTwoPanes = true)
    }

    /** Cuts Cards to what one pane shows after two, and keeps the stack for a null [shown]. */
    internal fun foldCards(shown: CardsPlace.Shown?) {
        val stack = stacks.getValue(AppTab.Cards)
        val held = heldCollectionId
        when (shown) {
            CardsPlace.Shown.Collection -> if (held != null) {
                val collection = CardsRoute.Collection(held)
                stack.removeAll { it is CardsRoute && it != collection }
                // Under an editor that is open.
                if (collection !in stack) stack.add(1, collection)
            }
            CardsPlace.Shown.List -> {
                closeAllCardsPages()
                hold(null)
            }
            CardsPlace.Shown.Page, null -> Unit
        }
        cardsHeld.value = cardsHeld.value.copy(isInTwoPanes = false)
    }

    private fun hold(collectionId: Long?) {
        cardsHeld.value = cardsHeld.value.copy(collectionId = collectionId)
    }

    /** Opens [mergedId] in place of the open card when a merge took that one, or nothing for a null [mergedId]. */
    internal fun replaceMergedCard(replaced: Set<Long>, mergedId: Long?) {
        val open = openCardId ?: return
        if (open !in replaced) return
        closeCardPages()
        if (mergedId == null) return
        val stack = stacks.getValue(AppTab.Cards)
        val editor = stack.indexOfFirst { it is EditorRoute }
        stack.add(if (editor < 0) stack.size else editor, CardsRoute.Card(mergedId))
    }

    private fun cardsPages(): List<CardsRoute> = stacks.getValue(AppTab.Cards).filterIsInstance<CardsRoute>()

    // An editor over the pages stays.
    private fun closeAllCardsPages() {
        stacks.getValue(AppTab.Cards).removeAll { it is CardsRoute }
    }

    /** The page that Settings shows beside its list: the first one over it, or App Settings with none. */
    internal val chosenSettingsPage: SettingsRoute
        get() = stacks.getValue(AppTab.Settings).firstNotNullOfOrNull { it as? SettingsRoute }
            ?: SettingsRoute.AppSettings

    // What another process saved says nothing now, because the session's count restarts at zero with it.
    private val seen: SeenLock
        get() = seenLock.value.takeIf { it.process == PROCESS } ?: SeenLock(PROCESS)

    /** The count of locks that the stacks are cut for. */
    internal val lockCount: Int get() = seen.count

    internal fun stack(destination: AppTab): List<NavKey> = stacks.getValue(destination)

    /** Whether an editor is on top of the destination that shows. */
    internal val showsEditor: Boolean get() = isEditing(tab)

    // A row's tap or an unlock can arrive after an editor opened, and a page put over it would hide what was
    // typed, so no page opens over one.
    private fun isEditing(destination: AppTab) = stacks.getValue(destination).lastOrNull() is EditorRoute

    /** Whether any destination holds a key that [matches]. */
    internal fun holds(matches: (NavKey) -> Boolean): Boolean = stacks.values.any { it.any(matches) }

    /** Opens a page or an editor over the screens of the destination that shows. */
    fun open(key: NavKey) {
        if (key !is EditorRoute && showsEditor) return
        // A second tap can arrive before the screen that the first one opened covers its row.
        val stack = stacks.getValue(tab)
        if (stack.lastOrNull() != key) stack.add(key)
    }

    /**
     * Shows [prayer]'s page over the Prayers list in place of the pages there, or keeps them when they are
     * that prayer's.
     */
    internal fun openFromList(prayer: PrayersRoute.Prayer) {
        if (isEditing(AppTab.Prayers) || openPrayerId == prayer.id) return
        closePrayerPages()
        stacks.getValue(AppTab.Prayers).add(prayer)
    }

    /** Shows [page] over the Settings list in place of the pages there, or keeps them when it is among them. */
    internal fun openFromSettingsList(page: SettingsRoute) {
        val stack = stacks.getValue(AppTab.Settings)
        if (isEditing(AppTab.Settings) || page in stack) return
        cutToFirstScreen(AppTab.Settings)
        stack.add(page)
    }

    /** Takes every page off the Prayers list when the prayer [id], which is gone, is the open one. */
    internal fun closeDeletedPrayer(id: Long) {
        if (openPrayerId == id) closePrayerPages()
    }

    /** Whether [key]'s page lies on the Prayers list itself. */
    internal fun isOverPrayersList(key: NavKey): Boolean = stacks.getValue(AppTab.Prayers).lastIndexOf(key) == 1

    // An editor over the pages stays.
    private fun closePrayerPages() {
        stacks.getValue(AppTab.Prayers).removeAll { it is PrayersRoute }
    }

    /**
     * Shows the page of the tag [id] over the Tags list in place of the pages there, or keeps them when they
     * are that tag's.
     */
    internal fun openTagFromList(id: Long) {
        if (isEditing(AppTab.Tags) || openTagId == id) return
        closeTagPages()
        stacks.getValue(AppTab.Tags).add(TagsRoute.TagPrayers(id))
    }

    /**
     * Takes every page off the Tags list when a read that worked no longer holds the open tag. The tag's own
     * page cannot do it while another page is over it.
     */
    internal fun closeGoneTag(rows: TagRows) {
        val open = openTagId ?: return
        if (rows is TagRows.Loaded && rows.tags.none { it.tag.id == open }) closeTagPages()
    }

    /** Whether [key]'s page lies on the Tags list itself. */
    internal fun isOverTagsList(key: NavKey): Boolean = stacks.getValue(AppTab.Tags).lastIndexOf(key) == 1

    // An editor over the pages stays.
    private fun closeTagPages() {
        stacks.getValue(AppTab.Tags).removeAll { it is TagsRoute }
    }

    /** Shows [destination], or returns it to the top of its first screen when it already shows. */
    fun select(destination: AppTab) {
        if (destination != tab) {
            selected.value = destination
            return
        }
        cutToFirstScreen(destination)
        // One pane shows Collections now, as after Back, so no collection stays chosen.
        if (destination == AppTab.Cards && !cardsHeld.value.isInTwoPanes) hold(null)
        pendingTop = destination
    }

    /** Takes [key]'s page off its destination, wherever it sits, because a screen can be on top of it by then. */
    fun close(key: NavKey) {
        stacks.values.forEach { stack -> stack.removeAll { it == key } }
        // A card's page closes after the person deleted or archived it, which uncovers the collection.
        if (key is CardsRoute.Card) cardsTapped()
    }

    /** The keys that a lock can take away, which are those of every destination but Settings. */
    internal fun lockableKeys(): Set<NavKey> =
        stacks.filterKeys { it != AppTab.Settings }.values.flatMapTo(mutableSetOf()) { it }

    /** Takes the first of [hidden] off each destination, with every screen over it, for the lock [count]. */
    internal fun cut(hidden: Set<NavKey>, count: Int) {
        remove(hidden)
        seenLock.value = seen.copy(count = count)
    }

    /** As [cut], for pages that no lock of this process takes away. */
    internal fun remove(hidden: Set<NavKey>) {
        stacks.filterKeys { it != AppTab.Settings }.values.forEach { stack ->
            val first = stack.indexOfFirst { it in hidden }
            // Never the first screen, which shows no card or prayer of its own.
            if (first > 0) while (stack.size > first) stack.removeAt(stack.lastIndex)
        }
    }

    /**
     * A lock of an unlocked session closes the Collections page, also from under an editor that it
     * opened, which stays or closes by its own rule.
     */
    internal fun onSessionUnlocked(isUnlocked: Boolean) {
        if (seen.isUnlocked && !isUnlocked) close(SettingsRoute.Collections)
        seenLock.value = seen.copy(isUnlocked = isUnlocked)
    }

    // NavDisplay calls goBack once for each page that the previous scene lacks, which for a collection beside
    // Collections is two. The first call leaves for Home and the second must take nothing off Home.
    private var spareBack = false

    /**
     * Goes up one screen, or to Home from another destination's first screen, or from a collection that two
     * panes show beside Collections, whose pages stay.
     */
    fun goBack() {
        if (spareBack) {
            spareBack = false
            return
        }
        val stack = stacks.getValue(tab)
        val isCards = tab == AppTab.Cards
        val isBesideList = isCards && cardsHeld.value.isInTwoPanes &&
            stack.size == 2 && stack.last() is CardsRoute.Collection
        when {
            isBesideList -> {
                spareBack = true
                selected.value = AppTab.Home
            }
            stack.size > 1 -> {
                val left = stack.removeAt(stack.lastIndex)
                if (isCards) leftCardsPage(left)
            }
            else -> selected.value = AppTab.Home
        }
    }

    // In one pane, Back to Collections leaves no collection chosen.
    private fun leftCardsPage(left: NavKey) {
        if (left is CardsRoute.Card) cardsTapped()
        val isResult = left is CardsRoute.Card && stacks.getValue(AppTab.Cards).size == 1
        if (!cardsHeld.value.isInTwoPanes && (left is CardsRoute.Collection || isResult)) hold(null)
    }

    /** Goes up from [from]'s page, and does nothing once it left the top, as after a second tap. */
    fun goBack(from: NavKey) {
        if (stacks.getValue(tab).lastOrNull() == from) goBack()
    }

    internal fun isScrollToTopPending(destination: AppTab) = pendingTop == destination

    internal fun scrollToTopStarted() {
        pendingTop = null
    }

    /** Whether the stacks are cleared for [generation], so that no screen made before it can still show. */
    internal fun isClearedFor(generation: Int): Boolean {
        val last = reset.value
        return generation <= if (last.process == PROCESS) last.generation else 0
    }

    /** Clears every stack when [generation] rose in this process since the last clearing. */
    internal fun onDatabaseGeneration(generation: Int) {
        if (isClearedFor(generation)) return
        AppTab.entries.forEach(::cutToFirstScreen)
        selected.value = AppTab.Home
        pendingTop = null
        cardsHeld.value = CardsHeld()
        hasNoCollectionToOpen = false
        reset.value = Reset(PROCESS, generation, reset.value.epoch + 1)
    }

    private fun cutToFirstScreen(destination: AppTab) {
        val stack = stacks.getValue(destination)
        while (stack.size > 1) stack.removeAt(stack.lastIndex)
    }
}

@Composable
internal fun rememberNavigator(): Navigator {
    val selected = rememberSerializable(stateSerializer = NavKeySerializer<NavKey>()) {
        mutableStateOf<NavKey>(AppTab.Home)
    }
    val stacks = AppTab.entries.associateWith { rememberNavBackStack(it) }
    val reset = rememberSerializable(stateSerializer = Reset.serializer()) { mutableStateOf(Reset()) }
    val seenLock = rememberSerializable(stateSerializer = SeenLock.serializer()) { mutableStateOf(SeenLock()) }
    val cardsHeld = rememberSerializable(stateSerializer = CardsHeld.serializer()) { mutableStateOf(CardsHeld()) }
    return remember(selected, reset, seenLock, cardsHeld) { Navigator(selected, stacks, reset, seenLock, cardsHeld) }
}

/**
 * Runs [scrollToTop] once after [destination] was tapped again, also when the screen composes after
 * the tap. A destination's first screen calls it with the action that shows its first item and
 * expands its top bar.
 */
@Composable
fun ScrollToTopEffect(navigator: Navigator, destination: AppTab, scrollToTop: suspend () -> Unit) {
    val latest by rememberUpdatedState(scrollToTop)
    LaunchedEffect(navigator, destination) {
        snapshotFlow { navigator.isScrollToTopPending(destination) }.filter { it }.collect {
            navigator.scrollToTopStarted()
            // Apart from the collection, because a touch that stops the scroll cancels its coroutine.
            launch { latest() }
        }
    }
}
