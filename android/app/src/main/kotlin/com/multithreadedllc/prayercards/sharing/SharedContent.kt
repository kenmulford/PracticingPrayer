package com.multithreadedllc.prayercards.sharing

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import java.io.IOException

/** The bytes of the file at [link], at most `ShareCodec.maxFileBytes` of them. It blocks. */
internal fun ContentResolver.readSharedFile(link: String): ByteArray =
    (openInputStream(Uri.parse(link)) ?: throw IOException("The file could not be opened"))
        .use(InboundShareHandler::readCapped)

/** What the app that holds a `content` file calls it, or null. It blocks. */
internal fun ContentResolver.displayName(uri: Uri): String? {
    if (uri.scheme != ContentResolver.SCHEME_CONTENT) return null
    return query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        val column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (column >= 0 && cursor.moveToFirst()) cursor.getString(column) else null
    }
}
