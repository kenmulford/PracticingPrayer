package com.multithreadedllc.prayercards.confidential

/** A UI test cannot answer the system's prompt, so it sets [testOutcome] in its place. */
class StubDeviceOwnerAuthenticator(private val outcome: DeviceOwnerAuthOutcome) : DeviceOwnerAuthenticating {
    override suspend fun authenticate(reason: Int): DeviceOwnerAuthOutcome = outcome

    companion object {
        /** Null leaves the system's own prompt in place. */
        @Volatile
        var testOutcome: DeviceOwnerAuthOutcome? = null
    }
}
