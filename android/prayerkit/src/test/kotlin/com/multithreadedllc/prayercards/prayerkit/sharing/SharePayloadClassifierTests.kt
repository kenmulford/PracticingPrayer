package com.multithreadedllc.prayercards.prayerkit.sharing

import com.multithreadedllc.prayercards.prayerkit.sharing.SharePayloadClassifier.Result
import org.junit.Assert.assertEquals
import org.junit.Test

private fun classify(plain: String? = null, attributed: String? = null, bytes: ByteArray? = null): Result =
    SharePayloadClassifier.classify(plain, attributed, bytes)

private val limit = SharePayloadClassifier.maxPayloadBytes
private val oversized = Result.Failure(ImportBreadcrumbToken.Oversized)
private val unsupportedType = Result.Failure(ImportBreadcrumbToken.UnsupportedType)
private val emptyText = Result.Failure(ImportBreadcrumbToken.EmptyText)

class SharePayloadClassifierTests {
    @Test
    fun plainWinsOverAttributedAndBytes() {
        assertEquals(Result.Text("plain"), classify("plain", "attr", "bytes".toByteArray()))
    }

    @Test
    fun attributedUsedWithoutPlain() {
        assertEquals(Result.Text("attr"), classify(attributed = "attr", bytes = "bytes".toByteArray()))
    }

    @Test
    fun bytesDecodedAsUTF8() {
        assertEquals(Result.Text("Jos\u00E9"), classify(bytes = "Jos\u00E9".toByteArray()))
    }

    @Test
    fun allNilIsUnsupportedType() {
        assertEquals(unsupportedType, classify())
    }

    @Test
    fun whitespaceOnlyIsEmptyText() {
        assertEquals(emptyText, classify(" \n\t "))
    }

    @Test
    fun bytesOverCapAreOversized() {
        val bytes = ByteArray(limit + 1) { 0x61 }
        assertEquals(262_145, bytes.size)
        assertEquals(oversized, classify(bytes = bytes))
    }

    // From PendingImportWriterTests: the classifier composes and measures, as the iOS writer does.
    @Test
    fun nfdWrittenAsNFC() {
        assertEquals(Result.Text("Jos\u00E9"), classify("Jose\u0301"))
    }

    @Test
    fun oversizedAfterNormalizationWritesNothing() {
        assertEquals(oversized, classify("a".repeat(limit + 1)))
    }

    // cases the Swift suites do not hold
    @Test
    fun exactlyTheLimitIsAccepted() {
        val text = "a".repeat(limit)
        assertEquals(Result.Text(text), classify(text))
        assertEquals(Result.Text(text), classify(bytes = text.toByteArray()))
    }

    @Test
    fun theLimitCountsTheComposedForm() {
        val decomposed = "e\u0301".repeat(limit / 2)
        assertEquals(Result.Text("\u00E9".repeat(limit / 2)), classify(decomposed))
        assertEquals(oversized, classify(decomposed + "a"))
    }

    @Test
    fun bytesOverCapAreRefusedBeforeTheyAreDecoded() {
        assertEquals(oversized, classify(bytes = ByteArray(limit + 1) { 0xFF.toByte() }))
    }

    @Test
    fun invalidUtf8IsUnsupportedType() {
        assertEquals(unsupportedType, classify(bytes = byteArrayOf(0x61, 0xC3.toByte())))
    }

    @Test
    fun noBreakSpacesAreEmptyText() {
        assertEquals(emptyText, classify("\u00A0\u2007\u202F"))
    }

    @Test
    fun zeroWidthSpacesAreEmptyText() {
        assertEquals(emptyText, classify("\u200B"))
        assertEquals(emptyText, classify(" \u200B\r\n\u200B\t"))
    }

    @Test
    fun joinersAndAByteOrderMarkInAStringAreText() {
        for (text in listOf("\u200C", "\u200D", "\u2060", "\uFEFF")) {
            assertEquals(Result.Text(text), classify(text))
        }
    }

    @Test
    fun blankTextOverTheLimitIsEmptyText() {
        assertEquals(emptyText, classify(" ".repeat(limit + 1)))
    }

    @Test
    fun byteOrderMarkIsDroppedFromBytes() {
        val mark = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        assertEquals(Result.Text("Mom"), classify(bytes = mark + "Mom".toByteArray()))
        assertEquals(emptyText, classify(bytes = mark))
    }
}
