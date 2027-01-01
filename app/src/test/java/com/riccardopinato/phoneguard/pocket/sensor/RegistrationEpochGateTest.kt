package com.riccardopinato.phoneguard.pocket.sensor

import org.junit.Assert.*
import org.junit.Test

class RegistrationEpochGateTest {
    private data class FakeSensor(val type: Int)

    @Test
    fun staleListenerAndEqualButDistinctSensorAreRejected() {
        val gate = RegistrationEpochGate<Any, FakeSensor>()
        val first = Any()
        val second = Any()
        val accepted = FakeSensor(1)
        val rejectedSameType = FakeSensor(1)
        gate.admit(first, listOf(accepted))
        assertTrue(gate.admits(first, accepted))
        assertFalse(gate.admits(first, rejectedSameType))
        assertSame(first, gate.invalidate())
        assertFalse(gate.isActive)
        assertFalse(gate.admits(first, accepted))
        gate.admit(second, listOf(accepted))
        assertFalse(gate.admits(first, accepted))
        assertTrue(gate.admits(second, accepted))
    }

    @Test
    fun admissionListIsSnapshotAndCannotExpandAfterCommit() {
        val gate = RegistrationEpochGate<Any, Any>()
        val epoch = Any()
        val accepted = Any()
        val rejected = Any()
        val inputs = mutableListOf(accepted)
        gate.admit(epoch, inputs)
        inputs.add(rejected)
        assertFalse(gate.admits(epoch, rejected))
        assertTrue(gate.admits(epoch, accepted))
    }

    @Test
    fun failedEnrollmentNeverAdmitsAndReentrantTransitionFencesOldDispatch() {
        val gate = RegistrationEpochGate<Any, Any>()
        val old = Any()
        val candidate = Any()
        val sensor = Any()
        gate.admit(old, listOf(sensor))
        assertTrue(gate.admits(old, sensor))
        assertSame(old, gate.invalidate())
        assertFalse(gate.admits(old, sensor))
        assertFalse(gate.admits(candidate, sensor))
        assertNull(gate.invalidate())
        gate.admit(candidate, listOf(sensor))
        assertFalse(gate.admits(old, sensor))
        assertTrue(gate.admits(candidate, sensor))
    }
}
