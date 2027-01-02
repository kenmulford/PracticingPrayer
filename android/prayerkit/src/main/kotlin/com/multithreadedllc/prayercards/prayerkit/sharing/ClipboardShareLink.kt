package com.multithreadedllc.prayercards.prayerkit.sharing

import com.multithreadedllc.prayercards.prayerkit.sharing.InboundShareRoute.LinkKind

/** Finds an importable share link at the start of clipboard text. */
object ClipboardShareLink {
    private const val PREFIX = "https://$SHARE_HOST/share"

    fun importableURL(text: String?): String? {
        val trimmed = text?.dropWhile { it.isWhiteSpaceProperty() } ?: return null
        if (!trimmed.startsWith(PREFIX)) return null
        val candidate = trimmed.takeWhile { !it.isWhiteSpaceProperty() }
        val items = LinkParts(candidate).queryItems(plusIsSpace = false)
        fun has(name: String) =
            items.any { (key, value) -> key == name && !value.all { it.isWhiteSpaceProperty() } }
        val importable = when (InboundShareRoute(candidate)) {
            InboundShareRoute.Link(LinkKind.Request) -> has("d") || has("title")
            InboundShareRoute.Link(LinkKind.Card) -> has("d") || (has("title") && has("requests"))
            else -> false
        }
        return candidate.takeIf { importable }
    }
}
