package com.multithreadedllc.prayercards.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/** The text styles of an index card that the Material scale has no name for. */
@Immutable
data class IndexCardTypography(
    val cardName: TextStyle,
    val openedCardName: TextStyle,
)

internal val PracticingPrayerTypography = Typography()

private fun nameStyle(size: TextUnit) =
    TextStyle(fontWeight = FontWeight.Bold, fontSize = size, lineHeight = 1.3.em)

internal val CardTypography = IndexCardTypography(
    cardName = nameStyle(18.sp),
    openedCardName = nameStyle(22.sp),
)
