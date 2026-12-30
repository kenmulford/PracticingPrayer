package com.multithreadedllc.prayercards.sharing

import java.io.File
import java.io.IOException

private const val EXTENSION = ".prayercard"
private const val PART_NAME = "writing.tmp"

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
        val target = directory.resolve(ShareItemBuilder.sanitizedFileName(title) + EXTENSION)
        if (!part.renameTo(target)) throw IOException("Cannot write ${target.path}")
        return target
    }
}
