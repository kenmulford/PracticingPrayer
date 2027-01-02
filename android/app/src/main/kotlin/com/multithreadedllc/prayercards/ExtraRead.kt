package com.multithreadedllc.prayercards

/**
 * What [read] takes from the extras of an intent, which any app can fill, and null when it throws. Below
 * API 33 one value of a class that the app cannot load fails every read of the extras.
 */
internal fun <T> readExtra(read: () -> T): T? = try {
    read()
} catch (_: RuntimeException) {
    null
}
