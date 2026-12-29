package com.multithreadedllc.prayercards.prayerkit.data

import java.text.Collator
import java.text.Normalizer
import java.util.Locale

/** The three orders that the iOS app sorts text by. */
object TextOrder {
    private val runPattern = Regex("[0-9]+|[^0-9]+")

    /** Swift's `localizedCaseInsensitiveCompare`. */
    fun localizedCaseInsensitive(locale: Locale = Locale.getDefault()): Comparator<String> {
        val collator = collator(locale, Collator.SECONDARY)
        return Comparator { a, b -> collator.compare(a, b) }
    }

    /** Swift's `localizedStandardCompare`, which compares a run of digits as a number. */
    fun localizedStandard(locale: Locale = Locale.getDefault()): Comparator<String> {
        val ignoringCase = collator(locale, Collator.SECONDARY)
        val withCase = collator(locale, Collator.TERTIARY)
        return Comparator { a, b ->
            compareRuns(a, b, ignoringCase).takeIf { it != 0 } ?: withCase.compare(a, b)
        }
    }

    /**
     * Swift's `compare(_:options: .caseInsensitive)`, which reads no locale and orders by composed
     * characters, so an accented "e" sorts after "z".
     */
    fun caseInsensitive(): Comparator<String> =
        Comparator { a, b -> composed(a).compareTo(composed(b), ignoreCase = true) }

    /** [text] in NFC, so that composed and decomposed letters compare as equal. */
    internal fun composed(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFC)

    private fun collator(locale: Locale, strength: Int): Collator =
        Collator.getInstance(locale).also {
            it.strength = strength
            it.decomposition = Collator.CANONICAL_DECOMPOSITION
        }

    private fun compareRuns(a: String, b: String, collator: Collator): Int {
        val left = runPattern.findAll(a).map { it.value }.toList()
        val right = runPattern.findAll(b).map { it.value }.toList()
        for ((x, y) in left.zip(right)) {
            val areNumbers = x[0] in '0'..'9' && y[0] in '0'..'9'
            val order = if (areNumbers) compareNumbers(x, y) else collator.compare(x, y)
            if (order != 0) return order
        }
        return left.size.compareTo(right.size)
    }

    // By length and then by digits, so that no run is too long to compare.
    private fun compareNumbers(a: String, b: String): Int {
        val left = a.trimStart('0')
        val right = b.trimStart('0')
        return compareValuesBy(left, right, { it.length }, { it })
    }
}
