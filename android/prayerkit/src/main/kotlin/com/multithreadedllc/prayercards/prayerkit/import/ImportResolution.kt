package com.multithreadedllc.prayercards.prayerkit.import

import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.sharing.SharedPrayer

sealed interface ImportTarget {
    data object NewCard : ImportTarget

    data class ExistingCard(val id: Long) : ImportTarget
}

data class ImportResolution(
    val target: ImportTarget,
    val toImport: List<SharedPrayer>,
    val alreadyOnCard: List<SharedPrayer> = emptyList(),
    val lookupError: ImportResolverError? = null,
) {
    val isEmpty: Boolean get() = toImport.isEmpty() && alreadyOnCard.isEmpty()

    val hasNothingToSave: Boolean
        get() = toImport.all { prayer -> prayer.title.all { PrayerStore.isWhiteSpace(it) } }

    val isAllDuplicates: Boolean get() = alreadyOnCard.isNotEmpty() && hasNothingToSave

    /** Throws [IndexOutOfBoundsException] for an index outside [alreadyOnCard]. */
    fun moveToImport(index: Int): ImportResolution = copy(
        toImport = toImport + alreadyOnCard[index],
        alreadyOnCard = alreadyOnCard.filterIndexed { position, _ -> position != index },
    )
}
