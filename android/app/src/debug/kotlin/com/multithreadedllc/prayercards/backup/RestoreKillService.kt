package com.multithreadedllc.prayercards.backup

import android.app.Service
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import com.multithreadedllc.prayercards.prayerkit.backup.BackupArchive
import java.io.File

/**
 * For the device test of a process that ends between the two moves of a swap. It runs in a process of
 * its own, which it ends once the live database has moved aside.
 */
class RestoreKillService : Service() {
    override fun onBind(intent: Intent): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val folder = intent?.getStringExtra(EXTRA_FOLDER)?.let(::File) ?: return START_NOT_STICKY
        // After this returns, because Android delivers a start again whose process ended during it.
        Handler(Looper.getMainLooper()).post { swapAndEnd(folder) }
        return START_NOT_STICKY
    }

    private fun swapAndEnd(folder: File) {
        BackupArchive.swapIn(folder.resolve(COPY_NAME), folder.resolve("prayer_app.db")) { from, to ->
            from.renameTo(to).also { Process.killProcess(Process.myPid()) }
        }
    }

    companion object {
        const val EXTRA_FOLDER = "folder"

        /** The database in the folder that the swap would move into place. */
        const val COPY_NAME = "copy.db"
    }
}
