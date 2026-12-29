package com.multithreadedllc.prayercards.prayerkit.sharing

object TextNormalization {
    fun normalizeQuotes(text: String): String =
        text.replace('\u2018', '\'').replace('\u2019', '\'').replace('\u201C', '"').replace('\u201D', '"')

    fun collapseWhitespace(text: String): String = buildString {
        var pending = false
        for (char in text) {
            if (char.isUnicodeWhitespace()) {
                pending = isNotEmpty()
            } else {
                if (pending) append(' ')
                pending = false
                append(char)
            }
        }
    }
}

// The Unicode White_Space characters by name, because `\s` and `Char.isWhitespace` do not match the
// same set on the JVM as on Android.
internal fun Char.isUnicodeWhitespace(): Boolean = when (this) {
    in '\u0009'..'\u000D', ' ', '\u0085', '\u00A0', '\u1680', in '\u2000'..'\u200A',
    '\u2028', '\u2029', '\u202F', '\u205F', '\u3000',
    -> true
    else -> false
}

internal fun String.isAllWhitespace(): Boolean = all { it.isUnicodeWhitespace() }
