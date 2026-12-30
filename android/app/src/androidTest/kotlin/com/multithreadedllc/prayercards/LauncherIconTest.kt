package com.multithreadedllc.prayercards

import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Pixels per dp of the 108 dp layers as these tests draw them. */
private const val SCALE = 10
private const val SIDE = 108 * SCALE

@RunWith(AndroidJUnit4::class)
class LauncherIconTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun launcherIconId(): Int {
        val id = context.resources.getIdentifier("ic_launcher", "mipmap", context.packageName)
        assertNotEquals("there is no mipmap/ic_launcher", 0, id)
        return id
    }

    private fun adaptiveIcon(): AdaptiveIconDrawable {
        val icon = context.getDrawable(launcherIconId())
        assertTrue("$icon", icon is AdaptiveIconDrawable)
        return icon as AdaptiveIconDrawable
    }

    /** The ARGB pixels of the layers drawn over each other on a transparent canvas. */
    private fun draw(vararg layers: Drawable): IntArray {
        val bitmap = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        for (layer in layers) {
            layer.setBounds(0, 0, SIDE, SIDE)
            layer.draw(canvas)
        }
        return IntArray(SIDE * SIDE).also { bitmap.getPixels(it, 0, SIDE, 0, 0, SIDE, SIDE) }
    }

    private fun painted(pixels: IntArray) = pixels.indices.filter { Color.alpha(pixels[it]) > 0 }

    private fun assertInsideTheSafeZone(pixels: IntArray) {
        val farthest = painted(pixels).maxOf {
            hypot(it % SIDE + 0.5 - SIDE / 2, it / SIDE + 0.5 - SIDE / 2) / SCALE
        }
        assertTrue("a pixel is $farthest dp from the center", farthest <= 33.0)
    }

    private fun assertColor(expected: String, pixels: IntArray, x: Double, y: Double) {
        val actual = pixels[(y * SCALE).roundToInt() * SIDE + (x * SCALE).roundToInt()]
        val wanted = Color.parseColor(expected)
        val off = maxOf(
            abs(Color.alpha(actual) - Color.alpha(wanted)),
            abs(Color.red(actual) - Color.red(wanted)),
            abs(Color.green(actual) - Color.green(wanted)),
            abs(Color.blue(actual) - Color.blue(wanted)),
        )
        assertTrue("at ($x, $y) dp: #${Integer.toHexString(actual)}, not $expected", off <= 6)
    }

    /** How many separate shapes the painted pixels form. */
    private fun shapeCount(pixels: IntArray): Int {
        val unseen = painted(pixels).toHashSet()
        var count = 0
        while (unseen.isNotEmpty()) {
            val queue = ArrayDeque(listOf(unseen.first()))
            unseen.remove(queue.first())
            while (queue.isNotEmpty()) {
                val at = queue.removeLast()
                // The pixels are one row after another, so the first and last of a row are not neighbors.
                val left = if (at % SIDE == 0) -1 else at - 1
                val right = if (at % SIDE == SIDE - 1) -1 else at + 1
                for (next in intArrayOf(left, right, at - SIDE, at + SIDE)) {
                    if (unseen.remove(next)) queue.add(next)
                }
            }
            count++
        }
        return count
    }

    @Test
    fun theApplicationAndTheLauncherAliasShowTheIcon() {
        val id = launcherIconId()
        val alias = ComponentName(context.packageName, "crc6425c6d21f3599989c.MainActivity")

        assertEquals(id, context.applicationInfo.icon)
        assertEquals(id, context.packageManager.getActivityInfo(alias, 0).iconResource)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun theBackgroundIsTheGreenRadialGradientOverTheWholeCanvas() {
        val pixels = draw(adaptiveIcon().background)

        assertEquals(0, pixels.count { Color.alpha(it) != 255 })
        assertColor("#8A9E74", pixels, 54.0, 46.8)
        assertColor("#70835E", pixels, 36.0, 46.8)
        assertColor("#566847", pixels, 90.0, 46.8)
        assertColor("#566847", pixels, 1.0, 1.0)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun theForegroundArtworkIs48DpWideInsideTheSafeZone() {
        val pixels = draw(adaptiveIcon().foreground)

        val columns = painted(pixels).map { it % SIDE }
        val width = (columns.max() - columns.min() + 1).toDouble() / SCALE
        assertEquals(48.0, width, 0.25)
        assertInsideTheSafeZone(pixels)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun theColorIconShowsTheHandsSleevesAndShadowOnTheGreen() {
        val icon = adaptiveIcon()
        val pixels = draw(icon.background, icon.foreground)

        // A front hand, the back hands between them, both sleeves and the shadow below a sleeve.
        assertColor("#EAC855", pixels, 49.7, 51.2)
        assertColor("#D3A02A", pixels, 53.9, 51.2)
        assertColor("#FEFEFD", pixels, 33.6, 70.5)
        assertColor("#FEFEFD", pixels, 74.1, 70.5)
        assertColor("#434F36", pixels, 33.6, 76.0)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun theThemedLayerIsTwoHandsAndTwoSleevesInOneColorWithGapsBetweenThem() {
        val monochrome = adaptiveIcon().monochrome
        assertNotNull("there is no monochrome layer", monochrome)
        val pixels = draw(monochrome!!)

        val colors = pixels.filter { Color.alpha(it) == 255 }.toSet()
        assertEquals("$colors", 1, colors.size)
        assertEquals(4, shapeCount(pixels))
        assertInsideTheSafeZone(pixels)
    }

    @Test
    fun theNotificationIconIsTheThemedHandsInOneColorFillingItsCanvas() {
        val icon = checkNotNull(context.getDrawable(R.drawable.ic_notification))
        val side = (24 * context.resources.displayMetrics.density).roundToInt()
        assertEquals(side to side, icon.intrinsicWidth to icon.intrinsicHeight)
        val pixels = draw(icon)

        val colors = pixels.filter { Color.alpha(it) == 255 }.toSet()
        assertEquals("$colors", 1, colors.size)
        assertEquals(4, shapeCount(pixels))
        val columns = painted(pixels).map { it % SIDE }
        val rows = painted(pixels).map { it / SIDE }
        val span = maxOf(columns.max() - columns.min(), rows.max() - rows.min()) + 1
        assertTrue("$span of $SIDE pixels", span >= SIDE - SCALE)
    }
}
