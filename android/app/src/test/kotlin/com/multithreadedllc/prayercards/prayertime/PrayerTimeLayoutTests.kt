package com.multithreadedllc.prayercards.prayertime

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import com.multithreadedllc.prayercards.FoldLayout
import org.junit.Assert.assertEquals
import org.junit.Test

class PrayerTimeLayoutTests {
    // The layout is read from the fold's direction and posture, never from where it lies.
    private val bounds = DpRect(left = 0.dp, top = 0.dp, right = 0.dp, bottom = 0.dp)

    private fun fold(runsTopToBottom: Boolean, isHalfFolded: Boolean) =
        FoldLayout.Fold(bounds, runsTopToBottom, isHalfFolded)

    @Test
    fun noFoldIsFlat() {
        assertEquals(PrayerTimeLayout.Flat, PrayerTimeLayout.pick(null))
    }

    @Test
    fun aFlatFoldIsFlatEitherWay() {
        assertEquals(PrayerTimeLayout.Flat, PrayerTimeLayout.pick(fold(runsTopToBottom = true, isHalfFolded = false)))
        assertEquals(PrayerTimeLayout.Flat, PrayerTimeLayout.pick(fold(runsTopToBottom = false, isHalfFolded = false)))
    }

    @Test
    fun aHalfFoldedUprightFoldIsHalfFoldedWide() {
        val upright = fold(runsTopToBottom = true, isHalfFolded = true)

        assertEquals(PrayerTimeLayout.HalfFoldedWide, PrayerTimeLayout.pick(upright))
    }

    @Test
    fun aHalfFoldedLevelFoldIsHalfFoldedTall() {
        val level = fold(runsTopToBottom = false, isHalfFolded = true)

        assertEquals(PrayerTimeLayout.HalfFoldedTall, PrayerTimeLayout.pick(level))
    }

    @Test
    fun theFlatCardIs24DpFromEachSideFrom600Dp() {
        assertEquals(16.dp, PrayerTimeLayout.Flat.cardMargin(0.dp))
        assertEquals(16.dp, PrayerTimeLayout.Flat.cardMargin(599.dp))
        assertEquals(24.dp, PrayerTimeLayout.Flat.cardMargin(600.dp))
    }

    @Test
    fun theFlatButtonsAreAtMost928DpFrom1200DpAnd688DpUnderIt() {
        assertEquals(688.dp, PrayerTimeLayout.Flat.maxButtonsWidth(0.dp))
        assertEquals(688.dp, PrayerTimeLayout.Flat.maxButtonsWidth(1199.dp))
        assertEquals(928.dp, PrayerTimeLayout.Flat.maxButtonsWidth(1200.dp))
    }

    @Test
    fun halfFoldedLimitsNoButtons() {
        listOf(PrayerTimeLayout.HalfFoldedWide, PrayerTimeLayout.HalfFoldedTall).forEach { layout ->
            assertEquals(Dp.Unspecified, layout.maxButtonsWidth(1280.dp))
        }
    }

    private fun book(left: Dp, right: Dp, isRtl: Boolean = false) = PrayerTimeBook.of(
        fold = DpRect(left, 0.dp, right, 900.dp),
        windowWidth = 840.dp,
        isRtl = isRtl,
        startInset = 0.dp,
        endInset = 0.dp,
    )

    @Test
    fun theBookHalvesMeetAtTheMiddleOfTheFoldFromEitherSide() {
        assertEquals(400.dp, book(left = 400.dp, right = 400.dp).startWidth)
        assertEquals(440.dp, book(left = 400.dp, right = 400.dp).otherWidth)
        assertEquals(440.dp, book(left = 400.dp, right = 400.dp, isRtl = true).startWidth)
    }

    @Test
    fun theBookKeeps20DpFromTheMiddleOfTheFoldOrStopsAtAWiderFoldsEdge() {
        assertEquals(20.dp, book(left = 420.dp, right = 420.dp).foldMargin)
        assertEquals(20.dp, book(left = 400.dp, right = 440.dp).foldMargin)
        assertEquals(30.dp, book(left = 390.dp, right = 450.dp).foldMargin)
    }

    @Test
    fun theCardBesideAnUprightFoldKeepsThePhonesMargin() {
        assertEquals(16.dp, PrayerTimeLayout.HalfFoldedWide.cardMargin(1280.dp))
    }

    @Test
    fun theCardAboveALevelFoldIs24DpFromEachSideFrom600Dp() {
        assertEquals(16.dp, PrayerTimeLayout.HalfFoldedTall.cardMargin(599.dp))
        assertEquals(24.dp, PrayerTimeLayout.HalfFoldedTall.cardMargin(600.dp))
    }

    @Test
    fun theHalvesStop20DpFromAFoldInTheMiddle() {
        assertEquals(PrayerTimeHalves(430.dp, 470.dp), PrayerTimeHalves.around(450.dp, 450.dp))
    }

    @Test
    fun theHalvesFollowAFoldOffTheMiddle() {
        assertEquals(PrayerTimeHalves(280.dp, 320.dp), PrayerTimeHalves.around(290.dp, 310.dp))
    }

    @Test
    fun aFoldWiderThan40DpHoldsNeitherHalf() {
        assertEquals(PrayerTimeHalves(420.dp, 480.dp), PrayerTimeHalves.around(420.dp, 480.dp))
    }

    @Test
    fun aCardsScreenTakesTheNewHeight() {
        val slot = PrayerCardSlot(PrayerTimeLayout.Flat, 600)
        val measured = PrayerCardSlot(PrayerTimeLayout.Flat, 700)

        assertEquals(measured, slot.taking(measured, isComplete = false))
    }

    @Test
    fun theEndScreenKeepsTheCardsHeightInTheSameLayout() {
        val slot = PrayerCardSlot(PrayerTimeLayout.Flat, 600)

        assertEquals(slot, slot.taking(PrayerCardSlot(PrayerTimeLayout.Flat, 700), isComplete = true))
    }

    @Test
    fun theEndScreenTakesTheNewHeightOfANewLayout() {
        val slot = PrayerCardSlot(PrayerTimeLayout.Flat, 600)
        val measured = PrayerCardSlot(PrayerTimeLayout.HalfFoldedTall, 700)

        assertEquals(measured, slot.taking(measured, isComplete = true))
    }
}
