package com.multithreadedllc.prayercards.reminders

import android.content.ComponentName
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.test.platform.app.InstrumentationRegistry
import com.multithreadedllc.prayercards.shell

/** Never taken back by a test, because Android stops the app as it revokes the access. */
fun allowExactAlarms() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    val packageName = InstrumentationRegistry.getInstrumentation().targetContext.packageName
    shell("appops set $packageName SCHEDULE_EXACT_ALARM allow")
    // The grant's broadcast rebuilds the alarms, which would remove the ones a test sets meanwhile.
    awaitBroadcasts()
}

fun awaitBroadcasts() {
    shell("am wait-for-broadcast-idle --flush-broadcast-loopers")
}

/** One pending alarm of the app as `dumpsys alarm` prints it, because `AlarmManager` lists none. */
data class PendingAlarm(val fireAtMillis: Long, val details: String)

fun pendingAlarms(receiverClass: String): List<PendingAlarm> {
    val packageName = InstrumentationRegistry.getInstrumentation().targetContext.packageName
    return alarmsTagged(ComponentName(packageName, receiverClass).flattenToShortString())
}

/** The backup alarm of the record, which Android tags by its intent's action and not by its receiver. */
fun pendingBackupAlarms(recordName: String): List<PendingAlarm> = alarmsTagged(backupAlarmAction(recordName))

private fun alarmsTagged(name: String): List<PendingAlarm> {
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    val packageName = instrumentation.targetContext.packageName
    val tag = "tag=*walarm*:$name"
    val lines = ParcelFileDescriptor.AutoCloseInputStream(
        instrumentation.uiAutomation.executeShellCommand("dumpsys alarm"),
    ).bufferedReader().use { it.readLines() }
    // The history sections name the receiver too, so only an entry of the pending list counts.
    val header = Regex(
        """^( *)(?:RTC|RTC_WAKEUP|ELAPSED|ELAPSED_WAKEUP) #\d+: Alarm\{\S+ type \d+ origWhen (\d+) .*""" +
            " ${Regex.escape(packageName)}\\}",
    )
    return lines.indices.mapNotNull { index ->
        val match = header.find(lines[index]) ?: return@mapNotNull null
        val indent = match.groupValues[1].length
        val details = lines.drop(index + 1).takeWhile { line -> line.indexOfFirst { it != ' ' } > indent }
        if (details.none { it.trim() == tag }) {
            null
        } else {
            PendingAlarm(match.groupValues[2].toLong(), details.joinToString("\n"))
        }
    }
}
