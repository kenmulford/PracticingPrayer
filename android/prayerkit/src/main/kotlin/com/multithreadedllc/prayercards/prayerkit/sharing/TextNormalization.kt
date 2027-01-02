package com.multithreadedllc.prayercards.prayerkit.sharing

object TextNormalization {
    fun normalizeQuotes(text: String): String =
        text.replace('\u2018', '\'').replace('\u2019', '\'').replace('\u201C', '"').replace('\u201D', '"')

    fun collapseWhitespace(text: String): String = buildString {
        var pending = false
        for (char in text) {
            if (char.isWhiteSpaceProperty()) {
                pending = isNotEmpty()
            } else {
                if (pending) append(' ')
                pending = false
                append(char)
            }
        }
    }.trim { it.isUnicodeWhitespace() }
}

// The set iOS `CharacterSet.whitespacesAndNewlines` holds, for every blank test and end trim. It is the
// Unicode White_Space characters and U+200B.
fun Char.isUnicodeWhitespace(): Boolean = this == '\u200B' || isWhiteSpaceProperty()

// The Unicode White_Space characters, for where iOS uses `Character.isWhitespace` or `\s`. By name, because
// `\s` and `Char.isWhitespace` do not match the same set on the JVM as on Android.
internal fun Char.isWhiteSpaceProperty(): Boolean = when (this) {
    in '\u0009'..'\u000D', ' ', '\u0085', '\u00A0', '\u1680', in '\u2000'..'\u200A',
    '\u2028', '\u2029', '\u202F', '\u205F', '\u3000',
    -> true
    else -> false
}

internal fun String.isAllWhitespace(): Boolean = all { it.isUnicodeWhitespace() }
