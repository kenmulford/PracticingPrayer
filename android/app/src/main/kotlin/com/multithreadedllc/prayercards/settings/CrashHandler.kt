package com.multithreadedllc.prayercards.settings

import java.time.Instant

/**
 * Records an uncaught exception's classes and frames, never a message, and then hands it on to
 * [previous], which ends the process.
 */
class CrashHandler(
    private val log: DiagnosticLog,
    private val versions: AppVersions,
    private val deviceType: String,
    private val previous: Thread.UncaughtExceptionHandler?,
    private val clock: () -> Instant = Instant::now,
) : Thread.UncaughtExceptionHandler {
    override fun uncaughtException(thread: Thread, error: Throwable) {
        try {
            val fields = diagnosticLines(versions, deviceType, "Exception type" to error.javaClass.name)
            log.log("Crash", fields + stack(error), clock())
        } catch (_: Throwable) {
            // A failed write must not replace the crash being handled.
        } finally {
            previous?.uncaughtException(thread, error)
        }
    }

    private fun stack(error: Throwable): List<String> {
        val lines = mutableListOf("Call stack:")
        val seen = mutableListOf<Throwable>()
        var next: Throwable? = error
        while (next != null && seen.none { it === next }) {
            if (seen.isNotEmpty()) lines += "Caused by: ${next.javaClass.name}"
            next.stackTrace.mapTo(lines) { "at $it" }
            seen += next
            next = next.cause
        }
        return lines
    }
}
