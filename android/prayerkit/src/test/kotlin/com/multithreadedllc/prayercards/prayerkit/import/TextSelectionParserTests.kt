package com.multithreadedllc.prayercards.prayerkit.import

import com.multithreadedllc.prayercards.prayerkit.sharing.SharedPrayer
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private val fixedNow: LocalDateTime = LocalDateTime.of(2026, 5, 1, 12, 0)
private val enUS = DateTimeFormatter.ofPattern("MMM d", Locale.US)

private const val FAMILY = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67\u200D\uD83D\uDC66"

private fun parse(text: String): ParseResult = TextSelectionParser.parse(text, fixedNow, enUS)

private fun titles(result: ParseResult) = result.prayers.map { it.title }

class TextSelectionParserTests {
    // markers
    @Test
    fun numberedListStripsMarkers() {
        val r = parse("1. Mom\n2. Dad\n3. Sister")
        assertEquals(listOf("Mom", "Dad", "Sister"), titles(r))
    }

    @Test
    fun numberedListWithCloseParen() {
        val r = parse("1) Mom\n2) Dad")
        assertEquals(2, r.prayers.size)
        assertEquals("Mom", r.prayers[0].title)
    }

    @Test
    fun bulletedList() {
        val r = parse("- Mom\n- Dad\n* Sister\n\u2022 Brother")
        assertEquals(4, r.prayers.size)
        assertEquals("Mom", r.prayers[0].title)
        assertEquals("Sister", r.prayers[2].title)
        assertEquals("Brother", r.prayers[3].title)
    }

    @Test
    fun mixedMarkers() {
        val r = parse("1. Alpha\n- Beta\n2. Gamma")
        assertEquals(listOf("Alpha", "Beta", "Gamma"), titles(r))
    }

    // line endings
    @Test
    fun crLfLineEndings() {
        assertEquals(listOf("Mom", "Dad"), titles(parse("1. Mom\r\n2. Dad")))
    }

    @Test
    fun crOnlyLineEndings() {
        assertEquals(listOf("Mom", "Dad"), titles(parse("1. Mom\r2. Dad")))
    }

    // quotes and white space
    @Test
    fun smartQuotesNormalized() {
        val r = parse("1. Mom\u2019s surgery\n2. \u201CDad\u201D")
        assertEquals("Mom's surgery", r.prayers[0].title)
        assertEquals("\"Dad\"", r.prayers[1].title)
    }

    @Test
    fun trimsAndCollapsesWhitespace() {
        val r = parse("1.   Mom    surgery   \n2.\tDad job")
        assertEquals("Mom surgery", r.prayers[0].title)
        assertEquals("Dad job", r.prayers[1].title)
    }

    // single-paragraph fallback
    @Test
    fun noMarkersLongLineSynthesizesTitle() {
        val input = "Please pray for my family during this difficult time."
        val r = parse(input)
        assertEquals(1, r.prayers.size)
        assertEquals("Please pray for my family", r.prayers[0].title)
        assertEquals(input, r.prayers[0].notes)
    }

    @Test
    fun onlyMarkersNoContentFallsBackToSingleParagraph() {
        assertEquals(1, parse("1.\n2.\n3.").prayers.size)
    }

    // title cap
    @Test
    fun titleOver100CharsOverflowsIntoNotes() {
        val r = parse("1. " + "a".repeat(150))
        assertEquals(1, r.prayers.size)
        assertEquals(100, r.prayers[0].title.length)
        assertEquals(50, r.prayers[0].notes?.length)
    }

    @Test
    fun titleExactly100CharsNoOverflow() {
        val r = parse("1. " + "a".repeat(100))
        assertEquals(100, r.prayers[0].title.length)
        assertNull(r.prayers[0].notes)
    }

    @Test
    fun titleOneOverMaxOverflowsOneChar() {
        val r = parse("a".repeat(101))
        assertEquals(1, r.prayers.size)
        assertEquals(100, r.prayers[0].title.length)
        assertEquals(1, r.prayers[0].notes?.length)
    }

    @Test
    fun titleAtMaxKeepsWholeText() {
        val r = parse("a".repeat(100))
        assertEquals(1, r.prayers.size)
        assertEquals(100, r.prayers[0].title.length)
        assertNull(r.prayers[0].notes)
    }

    // suggested card title
    @Test
    fun suggestedCardTitleIsImportedMonthDay() {
        assertEquals("Imported May 1", parse("1. Mom").suggestedCardTitle)
    }

    // ALL-CAPS header
    @Test
    fun allCapsHeaderBecomesCardTitleAndIsExcluded() {
        val r = parse("MISSIONS OUTREACH\nPray for the missionaries.")
        assertEquals("Missions Outreach", r.suggestedCardTitle)
        assertEquals(1, r.prayers.size)
        assertEquals("Pray for the missionaries.", r.prayers[0].title)
    }

    @Test
    fun twoConsecutiveAllCapsHeadersUsesLast() {
        val r = parse("CORPORATE PRAYER\nMISSIONS OUTREACH\n  Pray for our Campus Outreach staff.")
        assertEquals("Missions Outreach", r.suggestedCardTitle)
        assertEquals(1, r.prayers.size)
        assertTrue(r.prayers[0].title.startsWith("Pray for our Campus"))
    }

    @Test
    fun noHeaderFallsBackToImportedMonthDay() {
        val r = parse("Mom needs prayer.\nDad's surgery on Friday.")
        assertEquals("Imported May 1", r.suggestedCardTitle)
        assertEquals(2, r.prayers.size)
    }

    @Test
    fun allCapsListWithNoFollowUpContentIsNotAHeader() {
        val r = parse("MOM\nDAD\nSISTER")
        assertEquals("Imported May 1", r.suggestedCardTitle)
        assertEquals(listOf("MOM", "DAD", "SISTER"), titles(r))
    }

    @Test
    fun headerWithListMarkerIsNotAHeader() {
        val r = parse("1. MISSIONS OUTREACH\nPray for staff.")
        assertEquals("Imported May 1", r.suggestedCardTitle)
        assertEquals(2, r.prayers.size)
        assertEquals("MISSIONS OUTREACH", r.prayers[0].title)
    }

    @Test
    fun veryShortAllCapsLineIsNotAHeader() {
        val r = parse("OK\nPray for us.")
        assertEquals("Imported May 1", r.suggestedCardTitle)
        assertEquals(2, r.prayers.size)
    }

    @Test
    fun longAllCapsLineIsNotAHeader() {
        val r = parse(
            "PLEASE PRAY FOR ALL OUR MISSIONARIES SERVING IN MANY DIFFERENT COUNTRIES THIS WEEK\nDetails follow.",
        )
        assertEquals("Imported May 1", r.suggestedCardTitle)
        assertEquals(2, r.prayers.size)
    }

    @Test
    fun headerWithBlankLineBeforeContentStillDetects() {
        val r = parse("MISSIONS OUTREACH\n\nPray for staff.")
        assertEquals("Missions Outreach", r.suggestedCardTitle)
        assertEquals(1, r.prayers.size)
        assertEquals("Pray for staff.", r.prayers[0].title)
    }

    @Test
    fun headerWithEmbeddedDigitsStillDetects() {
        val r = parse("WEEK 2 PRAYERS\nPray for the team.")
        assertEquals("Week 2 Prayers", r.suggestedCardTitle)
        assertEquals(1, r.prayers.size)
    }

    @Test
    fun onlyHeaderNoContentKeepsLineAsPrayer() {
        val r = parse("MISSIONS OUTREACH")
        assertEquals("Imported May 1", r.suggestedCardTitle)
        assertEquals(1, r.prayers.size)
        assertEquals("MISSIONS OUTREACH", r.prayers[0].title)
    }

    @Test
    fun headerWithAcronymPreservesShortUppercaseTokens() {
        assertEquals("NPM Prayer Night", parse("NPM PRAYER NIGHT\nPray for the team.").suggestedCardTitle)
    }

    @Test
    fun headerWithMultipleAcronymsPreservesAll() {
        assertEquals("FBC NPM Retreat", parse("FBC NPM RETREAT\nDetails below.").suggestedCardTitle)
    }

    @Test
    fun headerWithFourCharTokenTitleCasesIt() {
        assertEquals("Baby Dedication", parse("BABY DEDICATION\nPray for the family.").suggestedCardTitle)
    }

    // rule 6
    @Test
    fun shortLineNoDelimiterKeepsFullLineAsTitle() {
        val r = parse("1. Pray for Mom's surgery on Friday")
        assertEquals(1, r.prayers.size)
        assertEquals("Pray for Mom's surgery on Friday", r.prayers[0].title)
        assertNull(r.prayers[0].notes)
    }

    @Test
    fun longLineNoDelimiterTakesFirstFiveWords() {
        val r = parse("1. Pray for Mom's surgery on Friday this week")
        assertEquals(1, r.prayers.size)
        assertEquals("Pray for Mom's surgery on", r.prayers[0].title)
        assertEquals("Pray for Mom's surgery on Friday this week", r.prayers[0].notes)
    }

    @Test
    fun lineWithCommaSplitsAtComma() {
        val r = parse("1. Sis is graduating from college this weekend, please pray")
        assertEquals(1, r.prayers.size)
        assertEquals("Sis is graduating from college this weekend", r.prayers[0].title)
        assertEquals("Sis is graduating from college this weekend, please pray", r.prayers[0].notes)
    }

    @Test
    fun lineWithColonSplitsAtColon() {
        val r = parse("1. Aunt Susan: hip replacement next month")
        assertEquals("Aunt Susan", r.prayers[0].title)
        assertEquals("Aunt Susan: hip replacement next month", r.prayers[0].notes)
    }

    @Test
    fun lineWithEmDashSplitsAtEmDash() {
        val r = parse("1. Mom \u2014 surgery on Friday")
        assertEquals(1, r.prayers.size)
        assertEquals("Mom", r.prayers[0].title)
        assertEquals("Mom \u2014 surgery on Friday", r.prayers[0].notes)
    }

    @Test
    fun veryShortLineKeepsAsTitle() {
        val r = parse("1. Quick prayer")
        assertEquals(1, r.prayers.size)
        assertEquals("Quick prayer", r.prayers[0].title)
        assertNull(r.prayers[0].notes)
    }

    // blank-line blocks
    @Test
    fun blankLineSeparatedNameAndDetailsProducesOnePrayerPerBlock() {
        val r = parse(
            "Jim\nLooking for a new job, praying for interviews this week.\n\n" +
                "Frank\nWife is due this week with their third child.\n\n" +
                "John\nRecovering from surgery, please pray for healing.",
        )
        assertEquals(3, r.prayers.size)
        assertEquals("Jim", r.prayers[0].title)
        assertEquals("Looking for a new job, praying for interviews this week.", r.prayers[0].notes)
        assertEquals("Frank", r.prayers[1].title)
        assertEquals("Wife is due this week with their third child.", r.prayers[1].notes)
        assertEquals("John", r.prayers[2].title)
        assertEquals("Recovering from surgery, please pray for healing.", r.prayers[2].notes)
    }

    @Test
    fun blankLineBlocksPreserveParagraphBreaksInNotes() {
        val r = parse("Frank\nWife is due this week with their third child.\nThey are nervous and tired.")
        assertEquals(1, r.prayers.size)
        assertEquals("Frank", r.prayers[0].title)
        assertEquals("Wife is due this week with their third child.\nThey are nervous and tired.", r.prayers[0].notes)
    }

    @Test
    fun allCapsListNoBlankLinesStillOnePerLine() {
        assertEquals(listOf("MOM", "DAD", "SISTER"), titles(parse("MOM\nDAD\nSISTER")))
    }

    @Test
    fun twoLineBlockShortSecondLineDoesNotFold() {
        assertEquals(listOf("Mom", "Dad"), titles(parse("Mom\nDad")))
    }

    @Test
    fun twoLineBlockLongSecondLineFolds() {
        val r = parse("Frank\nWife is due this week with their third child.")
        assertEquals(1, r.prayers.size)
        assertEquals("Frank", r.prayers[0].title)
        assertEquals("Wife is due this week with their third child.", r.prayers[0].notes)
    }

    @Test
    fun twoLineBlockSecondLineWithClauseDelimiterFolds() {
        val r = parse("Frank\nWife is due, third child")
        assertEquals(1, r.prayers.size)
        assertEquals("Frank", r.prayers[0].title)
        assertEquals("Wife is due, third child", r.prayers[0].notes)
    }

    @Test
    fun aCutAtAClauseMarkKeepsAZeroWidthSpace() {
        assertEquals(listOf("Mom\u200B"), titles(parse("Mom\u200B, surgery")))
    }

    @Test
    fun allCapsHeaderInFirstBlockStillExtracted() {
        val r = parse("MISSIONS OUTREACH\n\nPray for staff.")
        assertEquals("Missions Outreach", r.suggestedCardTitle)
        assertEquals(1, r.prayers.size)
        assertEquals("Pray for staff.", r.prayers[0].title)
    }

    @Test
    fun trailingBlankLinesIgnored() {
        val r = parse("Jim\nDetails about Jim's situation, lots of words here.\n\n\n")
        assertEquals(1, r.prayers.size)
        assertEquals("Jim", r.prayers[0].title)
        assertEquals("Details about Jim's situation, lots of words here.", r.prayers[0].notes)
    }

    @Test
    fun leadingBlankLinesIgnored() {
        val r = parse("\n\nJim\nDetails about Jim's situation, lots of words here.")
        assertEquals(1, r.prayers.size)
        assertEquals("Jim", r.prayers[0].title)
        assertEquals("Details about Jim's situation, lots of words here.", r.prayers[0].notes)
    }

    // share-import list regression
    @Test
    fun shareImportThreeBlocksTitlePlusDetails() {
        val r = parse(
            "Jim\nLooking for a new job, praying for interviews this week.\n\n" +
                "Frank\nWife is due this week with their third child. Praying for safe delivery!\n\n" +
                "John\nWork has been so busy he hasn't been focused on his family. " +
                "He needs strength to work toward better work/life balance.",
        )
        assertEquals(3, r.prayers.size)
        assertEquals("Jim", r.prayers[0].title)
        assertEquals("Looking for a new job, praying for interviews this week.", r.prayers[0].notes)
        assertEquals("Frank", r.prayers[1].title)
        assertEquals("Wife is due this week with their third child. Praying for safe delivery!", r.prayers[1].notes)
        assertEquals("John", r.prayers[2].title)
        assertEquals(
            "Work has been so busy he hasn't been focused on his family. " +
                "He needs strength to work toward better work/life balance.",
            r.prayers[2].notes,
        )
    }

    @Test
    fun shareImportContiguousNumberedListSentenceShapedItems() {
        val r = parse(
            "\n\n" +
                "1. Lorem ipsum dolor sit amet, consectetur adipiscing elit. Aliquam pharetra ipsum in metus " +
                "finibus pulvinar. Nunc ac elementum elit. Sed consequat lorem ante, eu gravida.\n" +
                "2. Lorem ipsum dolor sit amet, consectetur adipiscing elit. Nulla quis arcu eleifend, accumsan " +
                "felis vel, porta erat. Nulla molestie arcu eu nisl tristique, sed porta.",
        )
        assertEquals(2, r.prayers.size)
        listOf("1.", "2.").forEachIndexed { index, marker ->
            val prayer = r.prayers[index]
            assertTrue(prayer.title.startsWith("Lorem ipsum dolor sit amet"))
            val notes = requireNotNull(prayer.notes)
            assertTrue(notes.startsWith("Lorem ipsum dolor sit amet, consectetur adipiscing elit."))
            assertFalse(notes.contains(marker))
        }
    }

    @Test
    fun shareImportNumberedListLine2OverSixWords() {
        val r = parse("1. Mom\n2. James is interviewing on Tuesday this week\n3. Youth retreat")
        assertEquals(3, r.prayers.size)
        assertEquals("Mom", r.prayers[0].title)
        assertEquals("James is interviewing on Tuesday", r.prayers[1].title)
        assertEquals("James is interviewing on Tuesday this week", r.prayers[1].notes)
        assertEquals("Youth retreat", r.prayers[2].title)
    }

    @Test
    fun shareImportNumberedListLine2HasComma() {
        val r = parse("1. Aunt Mary, surgery\n2. James, job\n3. Retreat")
        assertEquals(3, r.prayers.size)
        assertEquals("Aunt Mary", r.prayers[0].title)
        assertEquals("Aunt Mary, surgery", r.prayers[0].notes)
        assertEquals("James", r.prayers[1].title)
        assertEquals("James, job", r.prayers[1].notes)
        assertEquals("Retreat", r.prayers[2].title)
    }

    @Test
    fun shareImportMixedOrderedAndUnordered() {
        val r = parse("1. foo\n- bar\n2. baz")
        assertEquals(listOf("foo", "bar", "baz"), titles(r))
    }

    @Test
    fun twoLineBlockLine1MarkerLine2SentenceShapedIsPerLine() {
        val r = parse("1. Mom\n2. James is interviewing on Tuesday this week")
        assertEquals(2, r.prayers.size)
        assertEquals("Mom", r.prayers[0].title)
        assertEquals("James is interviewing on Tuesday", r.prayers[1].title)
    }

    @Test
    fun titleDetailsFoldWithTrailingBulletStillFolds() {
        val r = parse("Frank\nWife is due this week with their third child.\n- praise for safe delivery")
        assertEquals(1, r.prayers.size)
        assertEquals("Frank", r.prayers[0].title)
        val notes = requireNotNull(r.prayers[0].notes)
        assertTrue(notes.contains("Wife is due this week"))
        assertTrue(notes.contains("praise for safe delivery"))
    }

    // cases the Swift suite does not hold
    @Test
    fun emptyOrBlankTextGivesNoPrayersAndTheDefaultTitle() {
        for (text in listOf("", " \t\r\n\r\n ", "\u00A0\u0085\u2028\u3000")) {
            assertEquals(ParseResult(emptyList(), "Imported May 1"), parse(text))
        }
    }

    @Test
    fun cutAtTheLimitKeepsAFamilyEmojiWhole() {
        val head = "a".repeat(99) + FAMILY
        val r = parse(head + "bc")
        assertEquals(SharedPrayer(head, "bc"), r.prayers.single())
    }

    @Test
    fun cutAtTheLimitKeepsASurrogatePairWhole() {
        val head = "a".repeat(99) + "\uD83D\uDE4F"
        val r = parse(head + "b")
        assertEquals(SharedPrayer(head, "b"), r.prayers.single())
    }

    @Test
    fun aHundredEmojiTitleIsNotCut() {
        val text = FAMILY.repeat(100)
        assertEquals(SharedPrayer(text, null), parse(text).prayers.single())
    }

    @Test
    fun longHeadBeforeADelimiterKeepsTheWholeLineInTheDetails() {
        val line = "a".repeat(120) + ", please pray"
        assertEquals(SharedPrayer("a".repeat(100), line), parse(line).prayers.single())
    }

    @Test
    fun longFirstLineOfAFoldedBlockIsCutAndNotKept() {
        val details = "Wife is due this week with their third child."
        val r = parse("a".repeat(120) + "\n" + details)
        assertEquals(SharedPrayer("a".repeat(100), details), r.prayers.single())
    }

    @Test
    fun nonAsciiDigitAndNoBreakSpaceMarkersAreStripped() {
        assertEquals(listOf("Mom", "Dad"), titles(parse("\u0661. Mom\n\u00A0\u00A0-\u00A0Dad")))
    }

    @Test
    fun loneHeaderFollowedByABlankLineIsBothTitleAndPrayer() {
        val r = parse("MISSIONS OUTREACH\n\n")
        assertEquals(ParseResult(listOf(SharedPrayer("MISSIONS OUTREACH", null)), "Missions Outreach"), r)
    }

    @Test
    fun headerTitleIgnoresTheDeviceLanguage() {
        val device = Locale.getDefault()
        Locale.setDefault(Locale.forLanguageTag("tr-TR"))
        try {
            assertEquals("Missions Ministry", parse("MISSIONS MINISTRY\nPray for staff.").suggestedCardTitle)
        } finally {
            Locale.setDefault(device)
        }
    }

    @Test
    fun headerTitleCasesGreekWithoutAFinalSigmaAsIosDoes() {
        val r = parse("\u039F\u0394\u039F\u03A3\nPray for staff.")
        assertEquals("\u039F\u03B4\u03BF\u03C3", r.suggestedCardTitle)
    }

    // A single CRLF matches the blank-line pattern as two line ends, as it does on iOS.
    @Test
    fun aSingleCrLfSeparatesBlocksSoNothingFolds() {
        assertEquals(2, parse("Frank\r\nWife is due this week with their third child.").prayers.size)
    }

    // web addresses
    @Test
    fun addressAloneIsTitledWhole() {
        val address = "https://example.com/some/page?x=1"
        assertEquals(SharedPrayer(address, null), parse(address).prayers.single())
    }

    @Test
    fun wordsBeforeAnAddressStayInTheTitle() {
        val line = "Great article https://example.com/a"
        assertEquals(SharedPrayer(line, null), parse(line).prayers.single())
    }

    @Test
    fun noDelimiterInsideAnAddressSplitsTheLine() {
        val lines = listOf(
            "http://example.com:8080/a-b,c;d",
            "HTTPS://example.com/a-b",
            "www.my-site.com/a-b",
            "https://youtu.be/abc-",
            "https://example.com/a\u2014b",
            "see www.my-site.com/a-b",
            "see (WWW.my-site.com/a-b)",
            "(https://example.com/a-b)",
        )
        for (line in lines) {
            assertEquals(SharedPrayer(line, null), parse(line).prayers.single())
        }
    }

    @Test
    fun wwwInsideAWordDoesNotStartAnAddress() {
        val line = "awww.so-cute"
        assertEquals(SharedPrayer("awww.so", line), parse(line).prayers.single())
    }

    @Test
    fun punctuationAtTheEndOfAnAddressSplitsTheLine() {
        for (delimiter in listOf(",", ";", ":", "\u2014")) {
            val line = "See https://example.com/a$delimiter please pray"
            assertEquals(SharedPrayer("See https://example.com/a", line), parse(line).prayers.single())
        }
    }

    @Test
    fun delimiterOutsideAnAddressStillSplitsTheLine() {
        val before = "Great article: https://example.com/a"
        assertEquals(SharedPrayer("Great article", before), parse(before).prayers.single())
        val after = "https://example.com/a - worth reading"
        assertEquals(SharedPrayer("https://example.com/a", after), parse(after).prayers.single())
    }

    @Test
    fun longLineWithAnAddressTakesFirstFiveWords() {
        val line = "please read this good article today https://example.com/a"
        assertEquals(SharedPrayer("please read this good article", line), parse(line).prayers.single())
    }

    @Test
    fun cutAddressIsKeptWholeInTheDetails() {
        val address = "https://example.com/" + "a".repeat(100)
        assertEquals(SharedPrayer(address.take(100), address), parse(address).prayers.single())
    }

    @Test
    fun cutAddressOnTheFirstLineOfAFoldedBlockLeadsTheDetails() {
        val address = "https://example.com/" + "a".repeat(100)
        val second = "Wife is due this week with their third child."
        val third = "They are nervous and tired."
        val r = parse("$address\n$second\n$third")
        assertEquals(SharedPrayer(address.take(100), "$address\n$second\n$third"), r.prayers.single())
    }

    @Test
    fun addressLineUnderANameLineFolds() {
        for (address in listOf("http://example.com/a", "https://example.com/a")) {
            val r = parse("Great article\n$address")
            assertEquals(SharedPrayer("Great article", address), r.prayers.single())
        }
    }
}
