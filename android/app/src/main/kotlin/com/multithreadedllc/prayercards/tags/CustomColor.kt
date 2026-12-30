package com.multithreadedllc.prayercards.tags

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.multithreadedllc.prayercards.prayerkit.tags.UserColorStore

private val SixHexDigits = Regex("#?([0-9a-fA-F]{6})")

/** A color's hue in degrees, and its saturation and brightness from 0 to 1. */
internal data class Hsv(val hue: Double, val saturation: Double, val brightness: Double)

/** Reads `#RRGGBB`, with the `#` optional. Any other text has no color. */
internal fun hsvOf(hex: String): Hsv? {
    val rgb = SixHexDigits.matchEntire(hex)?.groupValues?.get(1)?.toInt(16) ?: return null
    val red = (rgb shr 16 and 0xFF) / 255.0
    val green = (rgb shr 8 and 0xFF) / 255.0
    val blue = (rgb and 0xFF) / 255.0
    val value = maxOf(red, green, blue)
    val delta = value - minOf(red, green, blue)
    val saturation = if (value == 0.0) 0.0 else delta / value
    val sector = when {
        delta == 0.0 -> 0.0
        value == red -> 60 * (((green - blue) / delta) % 6)
        value == green -> 60 * ((blue - red) / delta + 2)
        else -> 60 * ((red - green) / delta + 4)
    }
    return Hsv(if (sector < 0) sector + 360 else sector, saturation, value)
}

/**
 * The color that the custom color dialog edits. [hex] is the text of the Hex field, which may not be a
 * color yet. The other three are the sliders, which hold the last color that was one.
 */
internal data class CustomColor(val hex: String, val hue: Float, val saturation: Float, val brightness: Float) {
    val isValid: Boolean get() = hsvOf(hex) != null

    /** The color that the sliders hold, as `#RRGGBB`. */
    val shownHex: String get() = "#%06X".format(Color.hsv(hue, saturation, brightness).toArgb() and 0xFFFFFF)

    /** [text] typed into Hex. A gray has no hue and black has no saturation either, so those stay. */
    fun typed(text: String): CustomColor {
        val digits = text.trimStart('#')
        val color = hsvOf(digits) ?: return copy(hex = digits)
        return CustomColor(
            hex = digits,
            hue = if (color.saturation == 0.0) hue else color.hue.toFloat(),
            saturation = if (color.brightness == 0.0) saturation else color.saturation.toFloat(),
            brightness = color.brightness.toFloat(),
        )
    }

    /** A slider move, which writes Hex and is not read back from it, so that a dragged thumb does not jump. */
    fun slid(
        hue: Float = this.hue,
        saturation: Float = this.saturation,
        brightness: Float = this.brightness,
    ): CustomColor {
        val moved = CustomColor(hex, hue, saturation, brightness)
        return moved.copy(hex = moved.shownHex.drop(1))
    }

    companion object {
        /** The color of [hex], or the first default palette color when there is none to read. */
        fun opening(hex: String?): CustomColor {
            val start = hex?.takeIf { hsvOf(it) != null } ?: UserColorStore.defaultPaletteHexValues.first()
            return CustomColor("", 0f, 0f, 0f).typed(start.uppercase())
        }
    }
}
