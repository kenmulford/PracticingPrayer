package com.multithreadedllc.prayercards.sharing

/** What one share sends. [title] names it in the share sheet. */
data class ShareItem(val title: String, val content: Content) {
    sealed interface Content {
        data class Text(val text: String) : Content

        /** What is too long for a link. */
        data class File(val file: PrayerCardFile) : Content
    }
}
