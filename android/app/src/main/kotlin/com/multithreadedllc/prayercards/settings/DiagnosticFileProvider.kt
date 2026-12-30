package com.multithreadedllc.prayercards.settings

import androidx.core.content.FileProvider
import com.multithreadedllc.prayercards.R

/** Serves the copy of the diagnostic log that About shares, and no other file of the app. */
class DiagnosticFileProvider : FileProvider(R.xml.diagnostic_paths)
