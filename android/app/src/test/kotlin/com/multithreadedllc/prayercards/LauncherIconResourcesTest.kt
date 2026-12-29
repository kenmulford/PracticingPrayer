package com.multithreadedllc.prayercards

import java.io.File
import java.nio.ByteBuffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

// Gradle runs these tests in the module folder, android/app.
class LauncherIconResourcesTest {
    private val res = File("src/main/res")

    private fun pixelSize(png: File): Pair<Int, Int> {
        // A PNG holds its width and height at bytes 16 to 23.
        val header = ByteBuffer.wrap(png.readBytes(), 16, 8)
        return header.int to header.int
    }

    @Test
    fun eachBitmapIconHasThePixelSizeOfItsDensity() {
        val sides = mapOf("mdpi" to 48, "hdpi" to 72, "xhdpi" to 96, "xxhdpi" to 144, "xxxhdpi" to 192)
        for ((density, side) in sides) {
            assertEquals(density, side to side, pixelSize(File(res, "mipmap-$density/ic_launcher.png")))
        }
    }

    @Test
    fun theInAppArtworkIsTheIosFileByteForByte() {
        assertArrayEquals(
            File("../../ios/PrayerApp/Assets.xcassets/AboutIcon.imageset/AboutIcon.png").readBytes(),
            File(res, "drawable-nodpi/app_artwork.png").readBytes(),
        )
    }
}
