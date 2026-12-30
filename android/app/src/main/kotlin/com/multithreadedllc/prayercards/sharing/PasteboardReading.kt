package com.multithreadedllc.prayercards.sharing

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context

/** The clipboard. Android 10 and later give one to the focused app only. */
interface PasteboardReading {
    /** Reads the clip's description and never its contents, so that Android shows no paste notice. */
    fun hasPlainText(): Boolean

    fun string(): String?
}

internal object EmptyPasteboard : PasteboardReading {
    override fun hasPlainText() = false

    override fun string(): String? = null
}

class SystemPasteboard(context: Context) : PasteboardReading {
    private val clipboard = context.getSystemService(ClipboardManager::class.java)

    override fun hasPlainText() =
        clipboard.primaryClipDescription?.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) == true

    // Not `coerceToText`, which opens what a URI clip points at.
    override fun string() = clipboard.primaryClip?.getItemAt(0)?.text?.toString()
}
