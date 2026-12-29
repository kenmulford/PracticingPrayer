package com.multithreadedllc.prayercards.reminders

import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReminderReceiversTests {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val packageName = context.packageName

    @Test
    fun theUpdateBroadcastReachesTheRebuildReceiverWhichIsNotExported() {
        val matches = context.packageManager.queryBroadcastReceivers(
            Intent(Intent.ACTION_MY_PACKAGE_REPLACED).setPackage(packageName),
            0,
        )

        assertEquals(
            listOf("$packageName.reminders.ReminderRebuildReceiver"),
            matches.map { it.activityInfo.name },
        )
        assertFalse(matches.single().activityInfo.exported)
    }

    @Test
    fun theAlarmReceiverIsDeclaredAndNotExported() {
        val info = context.packageManager.getReceiverInfo(
            ComponentName(packageName, "$packageName.reminders.ReminderAlarmReceiver"),
            PackageManager.GET_META_DATA,
        )

        assertFalse(info.exported)
    }
}
