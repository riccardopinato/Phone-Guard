package com.riccardopinato.phoneguard.activation

import org.junit.Assert.assertEquals
import org.junit.Test

class ProtectionStartDispatchTest {
    @Test
    fun blockedAdmissionDoesNotDispatch() {
        val blocked = ActivationOutcome.Blocked(ActivationBlockReason.RECOVERY_PENDING)
        assertEquals(blocked, dispatchProtectionStart(blocked) { error("must not start") })
    }

    @Test
    fun admittedLaunchDispatchesExactlyOnce() {
        var calls = 0
        assertEquals(ActivationOutcome.Started, dispatchProtectionStart(ActivationOutcome.Started) { calls++ })
        assertEquals(1, calls)
    }

    @Test
    fun platformStateRejectionDoesNotReportStarted() {
        assertEquals(
            ActivationOutcome.Blocked(ActivationBlockReason.SERVICE_START_REJECTED),
            dispatchProtectionStart(ActivationOutcome.Started) { throw IllegalStateException("not allowed") }
        )
    }

    @Test
    fun platformSecurityRejectionDoesNotReportStarted() {
        assertEquals(
            ActivationOutcome.Blocked(ActivationBlockReason.SERVICE_START_REJECTED),
            dispatchProtectionStart(ActivationOutcome.Started) { throw SecurityException("not permitted") }
        )
    }

    @Test(expected = java.util.concurrent.CancellationException::class)
    fun coroutineCancellationIsNotMappedToPlatformRejection() {
        dispatchProtectionStart(ActivationOutcome.Started) {
            throw java.util.concurrent.CancellationException("cancelled")
        }
    }

    @Test(expected = UnsupportedOperationException::class)
    fun unexpectedProgrammingErrorIsNotHidden() {
        dispatchProtectionStart(ActivationOutcome.Started) { throw UnsupportedOperationException("unexpected") }
    }
}
