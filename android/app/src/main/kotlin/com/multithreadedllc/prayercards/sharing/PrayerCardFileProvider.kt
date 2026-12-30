package com.multithreadedllc.prayercards.sharing

import android.net.Uri
import androidx.core.content.FileProvider
import com.multithreadedllc.prayercards.R

/** Serves the card file that a share writes, and no other file of the app. */
class PrayerCardFileProvider : FileProvider(R.xml.prayercard_paths) {
    // The system knows no type for the extension, and the receiving app asks for this one.
    override fun getType(uri: Uri): String = PRAYERCARD_TYPE
}

internal const val PRAYERCARD_TYPE = "application/x-prayercard"
