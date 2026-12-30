package com.multithreadedllc.prayercards.sharing

import java.io.File
import java.io.IOException

private const val EXTENSION = ".prayercard"
private const val PART_NAME = "writing.tmp"

// What an Android file system holds in one name, in bytes of UTF-8.
private const val MAX_NAME_BYTES = 255

/** The body of a `.prayercard` file, named after [title]. */
class PrayerCardFile(val title: String, val data: ByteArray) {
    /**
     * Writes the file as the one `.prayercard` file of [directory], so that no earlier share stays
     * behind. Blocks, and throws [IOException] when the file cannot be written.
     */
    fun write(directory: File): File {
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Cannot make ${directory.path}")
        directory.listFiles { file -> file.name.endsWith(EXTENSION) }.orEmpty().forEach {
            if (!it.delete()) throw IOException("Cannot delete ${it.path}")
        }
        // Renamed into place, so that no half-written file ever has the name that is shared.
        val part = directory.resolve(PART_NAME)
        part.writeBytes(data)
        val name = ShareItemBuilder.sanitizedFileName(title).cutToUtf8Bytes(MAX_NAME_BYTES - EXTENSION.length)
        val target = directory.resolve(name + EXTENSION)
        if (!part.renameTo(target)) throw IOException("Cannot write ${target.path}")
        return target
    }
}

/** The longest start of this text that takes at most [limit] bytes of UTF-8 and splits no code point. */
private fun String.cutToUtf8Bytes(limit: Int): String {
    var bytes = 0
    var end = 0
    while (end < length) {
        val count = Character.charCount(codePointAt(end))
        bytes += substring(end, end + count).toByteArray().size
        if (bytes > limit) break
        end += count
    }
    return substring(0, end)
}
