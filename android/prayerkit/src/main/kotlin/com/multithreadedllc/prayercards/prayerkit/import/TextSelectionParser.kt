package com.multithreadedllc.prayercards.prayerkit.import

import com.multithreadedllc.prayercards.prayerkit.sharing.SharedPrayer
import com.multithreadedllc.prayercards.prayerkit.sharing.TextNormalization
import com.multithreadedllc.prayercards.prayerkit.sharing.isAllWhitespace
import com.multithreadedllc.prayercards.prayerkit.sharing.isUnicodeWhitespace
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

data class ParseResult(val prayers: List<SharedPrayer>, val suggestedCardTitle: String)

/** Turns selected or shared text into prayers and a card title, rule for rule as the iOS parser does. */
object TextSelectionParser {
    private const val TITLE_MAX_LENGTH = 100
    private const val SENTENCE_SHAPE_WORD_THRESHOLD = 6
    private const val TITLE_WORDS = 5
    private const val MIN_HEADER_LETTERS = 3
    private const val MAX_HEADER_LENGTH = 60
    private const val UPPERCASE_RATIO_THRESHOLD = 0.8
    private const val MAX_ACRONYM_LENGTH = 3
    private val clauseDelimiters = setOf(",", ";", ":", "\u2014", "-")

    private val lineSplitter = Regex("""\r\n|\r|\n""")
    private val blockSplitter = Regex("""(?:\r\n|\r|\n)[ \t]*(?:\r\n|\r|\n)+""")

    // Named classes, because `\s` and `\d` match other characters here than in `NSRegularExpression`.
    private val markerStripper =
        Regex("""^[\t\n\f\r\p{Z}]*(?:\p{Nd}+[\.\)]|[-*\x{2022}])[\t\n\f\r\p{Z}]*""")

    private val graphemeCluster = Regex("""\X""")

    private data class Line(val content: String, val hadMarker: Boolean)

    /** [dateFormatter] writes the month and day of the default card title. */
    fun parse(rawText: String, now: LocalDateTime, dateFormatter: DateTimeFormatter): ParseResult {
        val normalized = TextNormalization.normalizeQuotes(rawText)
        // `Regex.split` keeps trailing empty pieces, which the header rule counts.
        val blocks = blockSplitter.split(normalized)

        var headerTitle: String? = null
        val entries = mutableListOf<SharedPrayer>()

        blocks.forEachIndexed { index, block ->
            var blockLines = lineSplitter.split(block)
            if (index == 0) {
                val (extracted, linesToSkip) =
                    extractHeaderTitle(blockLines, contentFollowsExternally = blocks.size > 1)
                headerTitle = extracted
                blockLines = blockLines.drop(linesToSkip)
            }

            val contentLines = blockLines.mapNotNull { raw ->
                val marker = markerStripper.find(raw)
                val content = TextNormalization.collapseWhitespace(raw.substring(marker?.value?.length ?: 0))
                if (content.isEmpty()) null else Line(content, hadMarker = marker != null)
            }

            if (contentLines.size >= 2 && isSentenceShaped(contentLines[1].content) && !contentLines[1].hadMarker) {
                val details = contentLines.drop(1).joinToString("\n") { it.content }
                entries += SharedPrayer(capTitle(contentLines[0].content), details)
            } else {
                contentLines.mapTo(entries) { buildPrayer(it.content) }
            }
        }

        if (entries.isEmpty() && !normalized.isAllWhitespace()) {
            entries += buildPrayer(TextNormalization.collapseWhitespace(normalized))
        }
        return ParseResult(entries, headerTitle ?: ImportResolver.defaultCardTitle(now, dateFormatter))
    }

    // One element per character as a reader sees it, so no cut splits one.
    private fun characters(text: String): List<String> = graphemeCluster.findAll(text).map { it.value }.toList()

    private fun words(text: String): List<String> = buildList {
        val word = StringBuilder()
        for (character in characters(text)) {
            if (character != " ") {
                word.append(character)
            } else if (word.isNotEmpty()) {
                add(word.toString())
                word.clear()
            }
        }
        if (word.isNotEmpty()) add(word.toString())
    }

    private fun isLetter(character: String): Boolean = Character.isAlphabetic(character.codePointAt(0))

    private fun isCapital(character: String): Boolean = Character.isUpperCase(character.codePointAt(0))

    private fun isSentenceShaped(line: String): Boolean =
        characters(line).any { it in clauseDelimiters } || words(line).size > SENTENCE_SHAPE_WORD_THRESHOLD

    /** Consecutive ALL-CAPS header lines collapse to the last; a content line (or a later block) must follow. */
    private fun extractHeaderTitle(lines: List<String>, contentFollowsExternally: Boolean): Pair<String?, Int> {
        var headerEnd = -1
        var headerTrimmed: String? = null
        var sawContent = false
        for ((index, line) in lines.withIndex()) {
            val trimmed = line.trim { it.isUnicodeWhitespace() }
            if (trimmed.isEmpty()) continue
            if (isHeaderLine(trimmed)) {
                headerEnd = index
                headerTrimmed = trimmed
            } else {
                sawContent = true
                break
            }
        }
        if (headerTrimmed == null || !(sawContent || contentFollowsExternally)) return null to 0
        return titleCase(headerTrimmed) to headerEnd + 1
    }

    private fun isHeaderLine(trimmed: String): Boolean {
        val characters = characters(trimmed)
        if (characters.size !in MIN_HEADER_LETTERS..MAX_HEADER_LENGTH) return false
        if (markerStripper.containsMatchIn(trimmed)) return false
        val letters = characters.filter(::isLetter)
        return letters.size >= MIN_HEADER_LETTERS &&
            letters.count(::isCapital).toDouble() / letters.size >= UPPERCASE_RATIO_THRESHOLD
    }

    /** Title-cases each word; tokens of 3 letters or fewer that were all caps stay as written (NPM, FBC). */
    private fun titleCase(header: String): String = words(header).joinToString(" ") { word ->
        val characters = characters(word)
        if (characters.size <= MAX_ACRONYM_LENGTH && characters.all { isLetter(it) && isCapital(it) }) {
            word
        } else {
            capitalized(characters)
        }
    }

    private fun capitalized(word: List<String>): String = buildString {
        var startsWord = true
        for (character in word) {
            // One at a time, because iOS writes no final sigma and lowercasing a whole word does.
            val lower = character.lowercase()
            append(if (startsWord) lower.uppercase() else lower)
            startsWord = !(isLetter(lower) || lower == "'")
        }
    }

    /** Splits at the first clause delimiter, or takes the first 5 words past 6; the 100 limit applies on top. */
    private fun buildPrayer(text: String): SharedPrayer {
        val characters = characters(text)
        val delimiter = characters.indexOfFirst { it in clauseDelimiters }
        if (delimiter > 0) {
            val head = characters.take(delimiter).joinToString("").trimEnd { it.isUnicodeWhitespace() }
            return SharedPrayer(capTitle(head), text)
        }
        val words = words(text)
        if (words.size > SENTENCE_SHAPE_WORD_THRESHOLD) {
            return SharedPrayer(capTitle(words.take(TITLE_WORDS).joinToString(" ")), text)
        }
        val overflow = characters.drop(TITLE_MAX_LENGTH).joinToString("")
        return SharedPrayer(capTitle(text), overflow.ifEmpty { null })
    }

    private fun capTitle(title: String): String = characters(title).take(TITLE_MAX_LENGTH).joinToString("")
}
