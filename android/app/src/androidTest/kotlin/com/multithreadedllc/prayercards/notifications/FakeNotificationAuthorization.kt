package com.multithreadedllc.prayercards.notifications

import android.app.Activity
import android.content.Context
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.core.app.ActivityOptionsCompat
import com.multithreadedllc.prayercards.prayerkit.reminders.NotificationPermissionStatus

/** Answers as the test sets it, which is allowed unless it says otherwise. */
class FakeNotificationAuthorization(
    var current: NotificationPermissionStatus = NotificationPermissionStatus.Authorized,
) : NotificationAuthorization {
    override fun status(activity: Activity): NotificationPermissionStatus = current

    override fun showsRationale(activity: Activity): Boolean = false

    override fun recordRequest(context: Context) = Unit
}

/** Takes each permission request in the system's place, so that no dialog shows. */
class PermissionRequests : ActivityResultRegistryOwner {
    val launched = mutableListOf<String>()
    private var requestCode = 0

    override val activityResultRegistry: ActivityResultRegistry = object : ActivityResultRegistry() {
        override fun <I, O> onLaunch(
            requestCode: Int,
            contract: ActivityResultContract<I, O>,
            input: I,
            options: ActivityOptionsCompat?,
        ) {
            this@PermissionRequests.requestCode = requestCode
            launched += input as String
        }
    }

    /** Call on the main thread. */
    fun answer(granted: Boolean) {
        activityResultRegistry.dispatchResult(requestCode, granted)
    }
}
