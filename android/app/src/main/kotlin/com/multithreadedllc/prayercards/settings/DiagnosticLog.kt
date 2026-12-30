package com.multithreadedllc.prayercards.settings

import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private const val MAX_ENTRIES = 100

private val TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneOffset.UTC)

// UNIX_LINES, so that only a line feed starts a line.
private val ENTRY_END = Regex("^---(?:\n|\\z)", setOf(RegexOption.MULTILINE, RegexOption.UNIX_LINES))

/**
 * `diagnostics.log`, the file 1.7.2 wrote, in its entry format. The lock is per instance, so the
 * app has one. No function takes a message or a `Throwable`, because either can quote a prayer.
 */
class DiagnosticLog(directory: File) {
    val file: File = directory.resolve("diagnostics.log")

    private val lock = Any()

    fun hasEntries(): Boolean = file.isFile && file.canRead() && file.length() > 0

    /** Throws an [IOException] when the entry cannot be written. */
    fun log(category: String, lines: List<String>, at: Instant) {
        val entry = buildString {
            append("[${TIMESTAMP.format(at)}] [$category]\n")
            lines.forEach { append(it).append('\n') }
            append("---\n")
        }
        synchronized(lock) { file.appendText(entry) }
    }

    /** Keeps the newest entries, and leaves the file as it was when it cannot be rewritten. */
    fun trim() {
        synchronized(lock) {
            if (!file.isFile) return
            val temporary = File("${file.path}.tmp")
            try {
                // One character per byte, so that what is kept goes back as it was, UTF-8 or not.
                val text = file.readText(Charsets.ISO_8859_1)
                val ends = ENTRY_END.findAll(text).map { it.range.last + 1 }.toList()
                if (ends.size <= MAX_ENTRIES) return
                temporary.writeText(text.substring(ends[ends.size - MAX_ENTRIES - 1]), Charsets.ISO_8859_1)
                if (!temporary.renameTo(file)) temporary.delete()
            } catch (_: IOException) {
                temporary.delete()
            }
        }
    }
}
