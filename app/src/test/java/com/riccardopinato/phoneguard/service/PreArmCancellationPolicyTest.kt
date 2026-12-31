package com.riccardopinato.phoneguard.service

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PreArmCancellationPolicyTest {
    @Before
    @After
    fun resetStore() = AlarmStateStore.reset()

    private fun fresh(): String {
        AlarmStateStore.beginFreshPreArm(AlarmRuntimeState(phase = AlarmPhase.ARMING))
        return requireNotNull(AlarmStateStore.state.value.preArmCancellationId)
    }

    private fun eligible(id: String?): Boolean =
        PreArmCancellationPolicy.canCancel(AlarmStateStore.state.value, id)

    @Test
    fun sameFreshIdSurvivesCountdownCalibrationAndPreparatoryError() {
        val id = fresh()
        assertTrue(eligible(id))
        AlarmStateStore.update(AlarmRuntimeState(phase = AlarmPhase.ARMING, countdownSeconds = 2))
        assertEquals(id, AlarmStateStore.state.value.preArmCancellationId)
        assertTrue(eligible(id))
        AlarmStateStore.update(AlarmRuntimeState(phase = AlarmPhase.CALIBRATING))
        assertTrue(eligible(id))
        AlarmStateStore.update(AlarmRuntimeState(phase = AlarmPhase.ERROR))
        assertTrue(eligible(id))
    }

    @Test
    fun protectedPhasesRejectEvenTheMatchingPreviousFreshId() {
        for (phase in listOf(AlarmPhase.ARMED, AlarmPhase.OWNER_CHECK, AlarmPhase.TRIGGERED)) {
            AlarmStateStore.reset()
            val id = fresh()
            AlarmStateStore.update(AlarmRuntimeState(phase = phase))
            assertNull(AlarmStateStore.state.value.preArmCancellationId)
            assertFalse(eligible(id))
            assertFalse(PreArmCancellationPolicy.canCancel(
                AlarmRuntimeState(phase = phase, preArmCancellationId = id), id))
        }
    }

    @Test
    fun staleOrMissingIdCannotCancelNewFreshActivation() {
        val old = fresh()
        AlarmStateStore.reset()
        val current = fresh()
        assertNotEquals(old, current)
        assertFalse(eligible(old))
        assertFalse(eligible(null))
        assertFalse(eligible(""))
        assertTrue(eligible(current))
    }

    @Test
    fun restoredCalibrationOrErrorHasNoUnauthenticatedCancellationId() {
        AlarmStateStore.update(AlarmRuntimeState(phase = AlarmPhase.CALIBRATING))
        assertNull(AlarmStateStore.state.value.preArmCancellationId)
        assertFalse(eligible(null))
        AlarmStateStore.update(AlarmRuntimeState(phase = AlarmPhase.ERROR))
        assertNull(AlarmStateStore.state.value.preArmCancellationId)
        assertFalse(eligible("stale"))
    }

    @Test
    fun previouslyProtectedRecalibrationCannotRegainFreshId() {
        val old = fresh()
        AlarmStateStore.update(AlarmRuntimeState(phase = AlarmPhase.ARMED))
        AlarmStateStore.update(AlarmRuntimeState(phase = AlarmPhase.CALIBRATING, preArmCancellationId = old))
        assertNull(AlarmStateStore.state.value.preArmCancellationId)
        assertFalse(eligible(old))
        AlarmStateStore.update(AlarmRuntimeState(phase = AlarmPhase.ERROR))
        assertFalse(eligible(old))
    }

    @Test
    fun resetClearsEligibilityAndPublishedId() {
        assertNull(AlarmStateStore.state.value.preArmCancellationId)
        val id = fresh()
        assertNotNull(AlarmStateStore.state.value.preArmCancellationId)
        assertTrue(eligible(id))
        AlarmStateStore.reset()
        assertEquals(AlarmPhase.DISARMED, AlarmStateStore.state.value.phase)
        assertFalse(eligible(id))
    }
}
