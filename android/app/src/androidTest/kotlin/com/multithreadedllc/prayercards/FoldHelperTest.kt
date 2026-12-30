package com.multithreadedllc.prayercards

import androidx.compose.ui.test.assertIsSelected
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.window.layout.FoldingFeature
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FoldHelperTest {
    private val foldable = FoldHelper()
    private val app = SeededAppRule()

    // The helper is outside the app's rule, so that it flattens the device after the app has closed.
    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(foldable).around(app)

    @Test
    fun theAppReportsEachOfTheFourFoldStates() {
        app.awaitHome().assertIsSelected()

        val closed = foldable.hold(Posture.Closed)
        assertNull(closed.fold)
        assertTrue("${closed.widthDp} dp wide", closed.widthDp < 600)

        assertEquals(FoldingFeature.State.FLAT, foldable.hold(Posture.Flat).fold?.state)

        val upright = foldable.hold(Posture.Upright).fold
        assertEquals(FoldingFeature.State.HALF_OPENED, upright?.state)
        assertEquals(FoldingFeature.Orientation.VERTICAL, upright?.orientation)

        val level = foldable.hold(Posture.Level).fold
        assertEquals(FoldingFeature.State.HALF_OPENED, level?.state)
        assertEquals(FoldingFeature.Orientation.HORIZONTAL, level?.orientation)
    }
}
