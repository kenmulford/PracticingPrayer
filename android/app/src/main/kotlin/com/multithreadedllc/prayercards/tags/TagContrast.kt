package com.multithreadedllc.prayercards.tags

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.multithreadedllc.prayercards.prayerkit.tags.UserColorStore

private val SixHexDigits = Regex("#?([0-9a-fA-F]{6})")

/** The 24 bits of `#RRGGBB`, with the `#` optional. Any other text has none. */
internal fun rgbOf(hex: String): Int? = SixHexDigits.matchEntire(hex)?.groupValues?.get(1)?.toInt(16)

private fun parsedColor(hex: String): Color? = rgbOf(hex)?.let { Color(0xFF000000 or it.toLong()) }

/** The tag's color, or the first default palette color when none is saved or it cannot be read. */
fun tagColor(hex: String?): Color =
    hex?.let(::parsedColor) ?: parsedColor(UserColorStore.defaultPaletteHexValues.first())!!

/** The color of a mark drawn on a tag color. Black and white tie at a relative luminance of 0.179. */
fun tagMarkColor(hex: String?): Color =
    if (tagColor(hex).luminance() > 0.179f) Color.Black else Color.White
