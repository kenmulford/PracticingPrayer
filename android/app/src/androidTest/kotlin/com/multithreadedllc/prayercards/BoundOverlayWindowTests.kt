package com.multithreadedllc.prayercards

import android.graphics.Rect
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.AnnotatedString
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import java.time.LocalDateTime
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L

/** The parameters of a window that binding it to one side of a fold changes, and where it lies. */
private data class WindowPlace(
    val gravity: Int,
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int,
    val fitInsetsTypes: Int,
    val layoutInScreen: Int,
    val onScreen: Rect,
)

/**
 * What a dialog's window keeps and gets back as the fold stops separating the screen, on the question that an
 * editor asks before it drops a change. A device without fold states skips each test.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class BoundOverlayWindowTests {
    private val testName = TestName()
    private val foldable = FoldHelper()
    private val app = SeededAppRule()
    private val compose = app.compose

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(testName).around(foldable).around(app)

    private val discard get() = hasText(app.string(R.string.discard_changes)) and hasClickAction()

    private val editor
        get() = SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, app.string(R.string.quick_add))

    @Test
    fun aDialogThatBecameSecureStaysSecureAsTheFoldStopsSeparating() {
        val fold = foldUpright()
        openChangedEditor()
        awaitSecure(false, windowOf(editor))
        val window = askToDiscardAtTheEnd(fold)
        assertFalse("the dialog opened secure", isSecure(window))

        protectACard()
        awaitSecure(true, window)
        stopSeparating(window)

        assertTrue("the dialog's window lost its secure flag", isSecure(window))
    }

    @Test
    fun aDialogThatStoppedBeingSecureStaysSoAsTheFoldStopsSeparating() {
        val fold = foldUpright()
        openChangedEditor()
        val card = protectACard()
        awaitSecure(true, windowOf(editor))
        val window = askToDiscardAtTheEnd(fold)
        assertTrue("the dialog did not open secure", isSecure(window))

        cards().delete(card)
        awaitSecure(false, window)
        stopSeparating(window)

        assertFalse("the dialog's window is secure again", isSecure(window))
    }

    @Test
    fun aDialogTakesBackItsPlaceAndSizeAsTheFoldStopsSeparating() {
        foldable.hold(Posture.Flat)
        openChangedEditor()
        askToDiscard()
        val unbound = placeOf(windowOf(discard))
        click(hasText(app.string(R.string.keep_editing)) and hasClickAction())
        compose.waitUntilDoesNotExist(discard, TIMEOUT_MILLIS)

        val window = askToDiscardAtTheEnd(foldUpright())
        assertNotEquals(unbound, placeOf(window))
        stopSeparating(window)

        compose.waitUntil("the window has the place of one never bound, $unbound", TIMEOUT_MILLIS) {
            placeOf(window) == unbound
        }
    }

    /** Returns where the fold lies, in the window of the app. */
    private fun foldUpright(): Rect = checkNotNull(foldable.hold(Posture.Upright).fold).bounds

    /** Opens Quick Add and sets its title with no focus, so that no keyboard covers the screen. */
    private fun openChangedEditor() {
        app.awaitHome()
        val quickAdd = app.string(R.string.quick_add)
        click((hasText(quickAdd) or hasContentDescription(quickAdd)) and hasClickAction())

        val inDialog = hasAnyAncestor(isDialog())
        val field = hasSetTextAction() and hasText(app.string(R.string.title)) and inDialog
        val list = hasScrollToNodeAction() and inDialog
        await(list)
        compose.onNode(list).performScrollToNode(field)
        compose.waitForIdle()
        compose.onNode(field).performSemanticsAction(SemanticsActions.SetText) {
            it(AnnotatedString("Typed ${testName.methodName}"))
        }
        compose.waitForIdle()
    }

    private fun askToDiscard() = click(hasContentDescription(app.string(R.string.close)) and hasClickAction())

    /** Returns the window of the question once it lies past [fold], as a window bound to that side does. */
    private fun askToDiscardAtTheEnd(fold: Rect): View {
        askToDiscard()
        await(discard)
        compose.waitUntil("the question is past $fold", TIMEOUT_MILLIS) {
            compose.onNode(discard).fetchSemanticsNode().positionOnScreen.x >= fold.right
        }
        return windowOf(discard)
    }

    /** Unfolds the device flat, where the fold no longer separates the screen, with [window] still open. */
    private fun stopSeparating(window: View) {
        assertFalse(checkNotNull(foldable.hold(Posture.Flat).fold).isSeparating)
        // A window bound to one side is placed from its top left, which a dialog's own window is not.
        compose.waitUntil("the window is unbound", TIMEOUT_MILLIS) {
            compose.runOnUiThread { window.windowParams().gravity != Gravity.TOP or Gravity.LEFT }
        }
        compose.waitForIdle()
        assertSame(window, windowOf(discard))
    }

    private fun await(matcher: SemanticsMatcher) = compose.waitUntilAtLeastOneExists(matcher, TIMEOUT_MILLIS)

    private fun click(matcher: SemanticsMatcher) {
        await(matcher)
        compose.onNode(matcher).performClick()
        compose.waitForIdle()
    }

    /** The root view of the window that holds [matcher]. */
    private fun windowOf(matcher: SemanticsMatcher): View {
        await(matcher)
        return (compose.onNode(matcher).fetchSemanticsNode().root as ViewRootForTest).view.rootView
    }

    private fun View.windowParams() = layoutParams as WindowManager.LayoutParams

    private fun isSecure(window: View): Boolean = compose.runOnUiThread {
        window.windowParams().flags and WindowManager.LayoutParams.FLAG_SECURE != 0
    }

    private fun awaitSecure(secure: Boolean, window: View) =
        compose.waitUntil("secure is $secure in the window", TIMEOUT_MILLIS) { isSecure(window) == secure }

    private fun placeOf(window: View): WindowPlace {
        compose.waitUntil("the window is laid out", TIMEOUT_MILLIS) { window.isLaidOut && window.width > 0 }
        return compose.runOnUiThread {
            val params = window.windowParams()
            val (left, top) = IntArray(2).also(window::getLocationOnScreen)
            WindowPlace(
                gravity = params.gravity,
                x = params.x,
                y = params.y,
                width = params.width,
                height = params.height,
                fitInsetsTypes = if (Build.VERSION.SDK_INT >= 30) params.fitInsetsTypes else 0,
                layoutInScreen = params.flags and WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                onScreen = Rect(left, top, left + window.width, top + window.height),
            )
        }
    }

    private fun cards(): CardMutations {
        val services = (compose.activity.application as PracticingPrayerApplication).services
        return CardMutations(checkNotNull(services.database), services.preferences)
    }

    /** Adds a protected card, which makes the app's windows secure, and returns its ID. */
    private fun protectACard(): Long = cards().create(
        CardDraft("Locked ${testName.methodName}", protectionMode = CardProtectionMode.LockedVisible),
        LocalDateTime.now(),
    ).id
}
