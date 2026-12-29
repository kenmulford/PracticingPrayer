package com.multithreadedllc.prayercards.prayerkit.backup

object PassphrasePolicy {
    const val minLength = 12

    /** Counts UTF-16 units like C# `string.Length`, so a passphrase MAUI rejects is rejected here. */
    fun meetsMinimumLength(passphrase: String): Boolean = passphrase.length >= minLength
}
