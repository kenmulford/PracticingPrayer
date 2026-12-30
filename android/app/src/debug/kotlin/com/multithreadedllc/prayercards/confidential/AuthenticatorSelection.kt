package com.multithreadedllc.prayercards.confidential

/** [system], or the stub while a test has set an outcome, asked at each prompt. */
fun selectedAuthenticator(system: DeviceOwnerAuthenticating): DeviceOwnerAuthenticating =
    object : DeviceOwnerAuthenticating by system {
        override suspend fun authenticate(reason: Int): DeviceOwnerAuthOutcome =
            (StubDeviceOwnerAuthenticator.testOutcome?.let(::StubDeviceOwnerAuthenticator) ?: system)
                .authenticate(reason)
    }
