package com.riccardopinato.phoneguard.service

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class FailureCleanupOwnershipTest {
    @Before
    @After
    fun resetStore() = AlarmStateStore.reset()

    @Test
    fun canceledFailureCannotStopNextCountdownInSameService() {
        val owner = FailureCleanupOwnership()
        AlarmStateStore.beginFreshPreArm(AlarmRuntimeState(phase = AlarmPhase.ARMING))
        AlarmStateStore.update(AlarmRuntimeState(phase = AlarmPhase.ERROR))
        val stale = owner.begin() // failAndStop schedules this callback.

        // The real disarm path invalidates before resetting; standby keeps
        // the same service/ownership object alive for the next activation.
        owner.invalidate()
        AlarmStateStore.reset()
        owner.invalidate()
        AlarmStateStore.beginFreshPreArm(AlarmRuntimeState(phase = AlarmPhase.ARMING))
        val next = AlarmStateStore.state.value

        assertFalse(owner.claim(stale, next.phase))
        assertEquals(AlarmPhase.ARMING, next.phase)
        assertEquals(next, AlarmStateStore.state.value)
    }

    @Test
    fun staleCallbackCannotClaimAnotherFailureWithSameErrorPhase() {
        val owner = FailureCleanupOwnership()
        val stale = owner.begin()
        owner.invalidate()
        val current = owner.begin()
        assertFalse(owner.claim(stale, AlarmPhase.ERROR))
        assertTrue(owner.claim(current, AlarmPhase.ERROR))
        assertFalse(owner.claim(current, AlarmPhase.ERROR))
    }

    @Test
    fun latestFailureReplacesEarlierTimerAndNormalCleanupStillRunsOnce() {
        val owner = FailureCleanupOwnership()
        val earlier = owner.begin()
        val latest = owner.begin()
        assertFalse(owner.claim(earlier, AlarmPhase.ERROR))
        assertTrue(owner.claim(latest, AlarmPhase.ERROR))
        assertFalse(owner.claim(latest, AlarmPhase.ERROR))
    }

    @Test
    fun noCleanupOnAnyNonErrorPhaseEvenWithCurrentTicket() {
        for (phase in AlarmPhase.entries.filter { it != AlarmPhase.ERROR }) {
            val owner = FailureCleanupOwnership()
            val ticket = owner.begin()
            assertFalse(owner.claim(ticket, phase))
            assertFalse(owner.claim(ticket, AlarmPhase.ERROR))
        }
    }

    @Test
    fun serviceTeardownInvalidatesPendingCleanup() {
        val owner = FailureCleanupOwnership()
        val pending = owner.begin()
        owner.invalidate()
        assertFalse(owner.claim(pending, AlarmPhase.ERROR))
    }
}
