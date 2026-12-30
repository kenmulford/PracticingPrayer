package com.multithreadedllc.prayercards.settings

import com.multithreadedllc.prayercards.R
import org.junit.Assert.assertEquals
import org.junit.Test

class FaqItemTests {
    @Test
    fun fourteenEntriesInTheOrderOfTheHelpPage() {
        assertEquals(listOf(1, 2, 3, 4, 5, 14) + (6..13), FaqItem.all.map { it.id })
    }

    @Test
    fun eachEntryHoldsItsOwnQuestionAndAnswer() {
        val expected = listOf(
            R.string.faq_1_question to R.string.faq_1_answer,
            R.string.faq_2_question to R.string.faq_2_answer,
            R.string.faq_3_question to R.string.faq_3_answer,
            R.string.faq_4_question to R.string.faq_4_answer,
            R.string.faq_5_question to R.string.faq_5_answer,
            R.string.faq_14_question to R.string.faq_14_answer,
            R.string.faq_6_question to R.string.faq_6_answer,
            R.string.faq_7_question to R.string.faq_7_answer,
            R.string.faq_8_question to R.string.faq_8_answer,
            R.string.faq_9_question to R.string.faq_9_answer,
            R.string.faq_10_question to R.string.faq_10_answer,
            R.string.faq_11_question to R.string.faq_11_answer,
            R.string.faq_12_question to R.string.faq_12_answer,
            R.string.faq_13_question to R.string.faq_13_answer,
        )

        assertEquals(expected, FaqItem.all.map { it.question to it.answer })
    }
}
