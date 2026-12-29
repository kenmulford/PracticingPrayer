package com.multithreadedllc.prayercards.settings

import android.app.ApplicationExitInfo
import java.time.Instant

/** The versions an entry names, those of the process it is about. */
data class AppVersions(val appVersion: String, val build: String, val osVersion: String) {
    /** For the system to keep with this process, which it allows 128 bytes for. */
    fun encoded(): ByteArray = "$appVersion\n$build\n$osVersion".toByteArray()

    companion object {
        /** Null when nothing was stored, as for an exit of 1.7.2. */
        fun decoded(summary: ByteArray?): AppVersions? {
            val parts = summary?.decodeToString()?.split("\n")?.takeIf { it.size == 3 } ?: return null
            return AppVersions(parts[0], parts[1], parts[2])
        }
    }
}

/** The named lines an entry starts with. A value that is not there is left out. */
internal fun diagnosticLines(
    versions: AppVersions?,
    deviceType: String,
    vararg more: Pair<String, String>,
): List<String> = listOf(
    "App version" to versions?.appVersion,
    "Build" to versions?.build,
    "OS version" to versions?.osVersion,
    "Device type" to deviceType,
    *more,
).mapNotNull { (name, value) -> value?.takeIf { it.isNotEmpty() }?.let { "$name: $it" } }

/** What is read of one of the system's exit records. Its description is free text, so it is not. */
class ExitRecord(
    val reason: Int,
    val timestamp: Long,
    val status: Int,
    val stateSummary: ByteArray?,
    val traceLines: () -> List<String>,
)

/** The time of the newest exit that has an entry. */
interface LastRecordedExit {
    var timestamp: Long
}

private val RECORDED = setOf(ApplicationExitInfo.REASON_CRASH_NATIVE, ApplicationExitInfo.REASON_ANR)

// A Java or a native frame. A trace's other lines can hold free text, such as a thread's name.
private val FRAME = Regex("""at [^\s()"]+\([^()]*\)|(native: )?#\d+ pc [0-9a-f]+( .*)?""")

class DiagnosticRecorder(
    private val log: DiagnosticLog,
    private val deviceType: String,
    private val last: LastRecordedExit,
) {
    /**
     * Adds the native crashes and ANRs newer than the last one recorded, oldest first. What cannot
     * be read or written is left for the next launch.
     */
    fun record(exits: () -> List<ExitRecord>) {
        try {
            val newest = last.timestamp
            exits()
                .filter { it.timestamp > newest && it.reason in RECORDED }
                .sortedBy { it.timestamp }
                .forEach { exit ->
                    add(exit)
                    // After each, so that a failure at a later one does not add this one again.
                    last.timestamp = exit.timestamp
                }
        } catch (_: Exception) {
            // The app starts all the same, and the last recorded exit has not passed the failure.
        }
    }

    private fun add(exit: ExitRecord) {
        val versions = AppVersions.decoded(exit.stateSummary)
        val at = Instant.ofEpochMilli(exit.timestamp)
        if (exit.reason == ApplicationExitInfo.REASON_CRASH_NATIVE) {
            log.log("NativeCrash", diagnosticLines(versions, deviceType, "Signal" to "${exit.status}"), at)
        } else {
            val frames = frames(exit)
            val stack = if (frames.isEmpty()) frames else listOf("Call stack:") + frames
            log.log("ANR", diagnosticLines(versions, deviceType) + stack, at)
        }
    }

    /** The trace's frame lines, with a blank line between threads. */
    private fun frames(exit: ExitRecord): List<String> {
        val trace = try {
            exit.traceLines()
        } catch (_: Exception) {
            return emptyList()
        }
        val frames = mutableListOf<String>()
        var threadEnded = false
        for (line in trace.map { it.trim() }) {
            if (line.isEmpty()) {
                threadEnded = frames.isNotEmpty()
            } else if (FRAME.matches(line)) {
                if (threadEnded) frames += ""
                threadEnded = false
                frames += line
            }
        }
        return frames
    }
}
