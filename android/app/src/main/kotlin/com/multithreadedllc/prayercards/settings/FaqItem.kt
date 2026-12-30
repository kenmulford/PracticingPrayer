package com.multithreadedllc.prayercards.settings

import androidx.annotation.StringRes
import com.multithreadedllc.prayercards.R

/** A question of the Help page and its answer. The IDs are those of iOS. */
data class FaqItem(
    val id: Int,
    @param:StringRes val question: Int,
    @param:StringRes val answer: Int,
) {
    companion object {
        val all = listOf(
            FaqItem(1, R.string.faq_1_question, R.string.faq_1_answer),
            FaqItem(2, R.string.faq_2_question, R.string.faq_2_answer),
            FaqItem(3, R.string.faq_3_question, R.string.faq_3_answer),
            FaqItem(4, R.string.faq_4_question, R.string.faq_4_answer),
            FaqItem(5, R.string.faq_5_question, R.string.faq_5_answer),
            FaqItem(14, R.string.faq_14_question, R.string.faq_14_answer),
            FaqItem(6, R.string.faq_6_question, R.string.faq_6_answer),
            FaqItem(7, R.string.faq_7_question, R.string.faq_7_answer),
            FaqItem(8, R.string.faq_8_question, R.string.faq_8_answer),
            FaqItem(9, R.string.faq_9_question, R.string.faq_9_answer),
            FaqItem(10, R.string.faq_10_question, R.string.faq_10_answer),
            FaqItem(11, R.string.faq_11_question, R.string.faq_11_answer),
            FaqItem(12, R.string.faq_12_question, R.string.faq_12_answer),
            FaqItem(13, R.string.faq_13_question, R.string.faq_13_answer),
        )
    }
}
