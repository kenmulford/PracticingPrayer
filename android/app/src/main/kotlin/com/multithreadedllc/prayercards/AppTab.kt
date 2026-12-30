package com.multithreadedllc.prayercards

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

/** The destinations, in the order of the navigation bar. Each is also the key of its first screen. */
@Serializable
enum class AppTab(
    @param:StringRes val label: Int,
    @param:DrawableRes val icon: Int,
    @param:StringRes val title: Int = label,
) : NavKey {
    Home(R.string.home, R.drawable.ic_home),
    Cards(R.string.cards, R.drawable.ic_cards_stack, title = R.string.collections),
    Prayers(R.string.prayers, R.drawable.ic_format_list_bulleted),
    Tags(R.string.tags, R.drawable.ic_sell),
    Settings(R.string.settings, R.drawable.ic_settings),
}

sealed interface HomeRoute : NavKey {
    @Serializable
    data object Overdue : HomeRoute

    @Serializable
    data object Unanswered : HomeRoute

    @Serializable
    data object ActiveCards : HomeRoute

    @Serializable
    data object AnsweredOnThisDay : HomeRoute

    @Serializable
    data class Prayer(val id: Long) : HomeRoute

    @Serializable
    data class Card(val id: Long) : HomeRoute

    @Serializable
    data class TagPrayers(val id: Long) : HomeRoute
}

sealed interface CardsRoute : NavKey {
    @Serializable
    data class Collection(val id: Long) : CardsRoute

    @Serializable
    data class Card(val id: Long) : CardsRoute

    @Serializable
    data class Prayer(val id: Long) : CardsRoute

    @Serializable
    data class TagPrayers(val id: Long) : CardsRoute
}

sealed interface PrayersRoute : NavKey {
    @Serializable
    data class Prayer(val id: Long) : PrayersRoute

    @Serializable
    data class Card(val id: Long) : PrayersRoute

    @Serializable
    data class TagPrayers(val id: Long) : PrayersRoute
}

sealed interface TagsRoute : NavKey {
    /** The page of the tag chosen in the list. */
    @Serializable
    data class TagPrayers(val id: Long) : TagsRoute

    /** A tag's page opened over another page. */
    @Serializable
    data class OpenedTag(val id: Long) : TagsRoute

    @Serializable
    data class Prayer(val id: Long) : TagsRoute

    @Serializable
    data class Card(val id: Long) : TagsRoute
}

sealed interface SettingsRoute : NavKey {
    @Serializable
    data object AppSettings : SettingsRoute

    @Serializable
    data object Collections : SettingsRoute

    @Serializable
    data object Backup : SettingsRoute

    @Serializable
    data object Help : SettingsRoute

    @Serializable
    data object About : SettingsRoute
}

/** The editors, which any destination can open. A null ID means a new item or no preset. */
sealed interface EditorRoute : NavKey {
    @Serializable
    data class PrayerEditor(val prayerId: Long?, val cardId: Long?) : EditorRoute

    @Serializable
    data class CardEditor(val cardId: Long?, val collectionId: Long?) : EditorRoute

    @Serializable
    data class CollectionEditor(val collectionId: Long?) : EditorRoute

    @Serializable
    data class TagEditor(val tagId: Long?) : EditorRoute

    @Serializable
    data object QuickAdd : EditorRoute

    /** What was shared, checked before it is saved. [draftId] names the draft that holds its text. */
    @Serializable
    data class ConfirmImport(val draftId: String) : EditorRoute
}
