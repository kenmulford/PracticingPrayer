package com.multithreadedllc.prayercards.prayerkit.sharing

import java.io.ByteArrayOutputStream

internal const val SHARE_HOST = "practicingprayerapp.com"

/** Classifies a link the system hands the app: a share link, a `.prayercard` file, or neither. */
sealed interface InboundShareRoute {
    enum class LinkKind { Request, Card }

    data class Link(val kind: LinkKind) : InboundShareRoute

    data object File : InboundShareRoute

    data object Ignored : InboundShareRoute

    companion object {
        /** [fileName] is what a `content` link's provider calls the file, which its path need not hold. */
        operator fun invoke(link: String, fileName: String? = null): InboundShareRoute {
            val parts = LinkParts(link)
            return when (parts.scheme?.lowercase()) {
                "content", "file" -> {
                    val name = fileName?.takeUnless { it.isEmpty() } ?: parts.lastPathSegment
                    if (name.endsWith(".prayercard", ignoreCase = true)) File else Ignored
                }
                "https" -> when {
                    parts.host?.lowercase() != SHARE_HOST -> Ignored
                    else -> when (parts.path.removeSuffix("/")) {
                        "/share/r" -> Link(LinkKind.Request)
                        "/share/c" -> Link(LinkKind.Card)
                        else -> Ignored
                    }
                }
                else -> Ignored
            }
        }
    }
}

/**
 * A link split by hand, because `java.net.URI` and `java.net.URLDecoder` throw on links that the iOS
 * app accepts.
 */
internal class LinkParts(link: String) {
    val scheme: String?
    val host: String?
    val path: String
    val lastPathSegment: String
    private val query: String

    init {
        val beforeFragment = link.substringBefore('#')
        query = beforeFragment.substringAfter('?', "")
        var rest = beforeFragment.substringBefore('?')
        scheme = SCHEME.find(rest)?.groupValues?.get(1)
        if (scheme != null) rest = rest.substring(scheme.length + 1)
        var hostName: String? = null
        if (rest.startsWith("//")) {
            val authority = rest.substring(2).substringBefore('/')
            rest = rest.substring(2 + authority.length)
            val hostAndPort = authority.substringAfterLast('@')
            if (hostAndPort.substringAfter(':', "").all { it in '0'..'9' }) {
                hostName = percentDecoded(hostAndPort.substringBefore(':'))
            }
        }
        host = hostName
        path = percentDecoded(rest)
        // Split before decoding, so that an escaped slash stays part of its segment.
        lastPathSegment = percentDecoded(rest.trimEnd('/').substringAfterLast('/'))
    }

    /** The pairs that hold an `=`, in the order written. */
    fun queryItems(plusIsSpace: Boolean): List<Pair<String, String>> {
        fun read(part: String) = percentDecoded(if (plusIsSpace) part.replace('+', ' ') else part)
        return query.split('&').mapNotNull { pair ->
            val equals = pair.indexOf('=')
            if (equals < 0) null else read(pair.substring(0, equals)) to read(pair.substring(equals + 1))
        }
    }

    private companion object {
        val SCHEME = Regex("^([A-Za-z][A-Za-z0-9+.\\-]*):")
    }
}

/** [part] stays as written when an escape in it is malformed or its bytes are not UTF-8. */
private fun percentDecoded(part: String): String {
    if ('%' !in part) return part
    val bytes = ByteArrayOutputStream()
    var copied = 0
    var index = part.indexOf('%')
    while (index >= 0) {
        if (index + 2 >= part.length) return part
        val high = hexValue(part[index + 1])
        val low = hexValue(part[index + 2])
        if (high < 0 || low < 0) return part
        bytes.write(part.substring(copied, index).encodeToByteArray())
        bytes.write(high * 16 + low)
        copied = index + 3
        index = part.indexOf('%', copied)
    }
    bytes.write(part.substring(copied).encodeToByteArray())
    return try {
        bytes.toByteArray().decodeToString(throwOnInvalidSequence = true)
    } catch (_: CharacterCodingException) {
        part
    }
}

// Not `Character.digit`, which also reads digits outside ASCII.
private fun hexValue(char: Char): Int = when (char) {
    in '0'..'9' -> char - '0'
    in 'a'..'f' -> char - 'a' + 10
    in 'A'..'F' -> char - 'A' + 10
    else -> -1
}
