package com.riccardopinato.phoneguard

import android.content.Context
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.riccardopinato.phoneguard.data.SessionStateRepository
import com.riccardopinato.phoneguard.data.SessionTerminalEpochBackend
import com.riccardopinato.phoneguard.data.CommittedSessionPreferences
import com.riccardopinato.phoneguard.model.ProtectionMode
import com.riccardopinato.phoneguard.pocket.model.GuardMode
import com.riccardopinato.phoneguard.service.AlarmPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SessionStateRepositoryInstrumentedTest {

    @Test
    fun accessoryIdentityPersistsWithinBoot() {
        val context =
            ApplicationProvider
                .getApplicationContext<Context>()

        val repository =
            SessionStateRepository(
                context
            )

        repository.clear()

        try {
            repository.saveState(
                mode =
                    ProtectionMode.ACCESSORY,
                phase =
                    AlarmPhase.ARMED
            )

            repository
                .saveAccessoryFingerprints(
                    setOf(
                        "4|usb headset",
                        "8|train buds"
                    )
                )

            val restored =
                repository.read()

            assertNotNull(
                restored
            )

            assertEquals(
                setOf(
                    "4|usb headset",
                    "8|train buds"
                ),
                restored
                    ?.accessoryFingerprints
            )
        } finally {
            repository.clear()
        }
    }

    @Test
    fun triggeredTimestampSurvivesRepeatedRecoverySave() {
        val context =
            ApplicationProvider
                .getApplicationContext<Context>()

        val repository =
            SessionStateRepository(
                context
            )

        repository.clear()

        val originalTriggeredAt =
            System.currentTimeMillis() -
                30_000L

        try {
            repository.saveState(
                mode =
                    ProtectionMode.TABLE,
                phase =
                    AlarmPhase.TRIGGERED,
                triggeredAtWallClock =
                    originalTriggeredAt
            )

            repository.saveState(
                mode =
                    ProtectionMode.TABLE,
                phase =
                    AlarmPhase.TRIGGERED
            )

            val restored =
                repository.read()

            assertNotNull(
                restored
            )
            assertEquals(
                originalTriggeredAt,
                restored
                    ?.triggeredAtWallClock
            )
        } finally {
            repository.clear()
        }
    }

    @Test
    fun journeyPersistsWallAndMonotonicDeadlinesWithinBoot() {
        val context =
            ApplicationProvider
                .getApplicationContext<Context>()

        val repository =
            SessionStateRepository(
                context
            )

        repository.clear()

        val wallEnd =
            System.currentTimeMillis() +
                60_000L

        val elapsedEnd =
            SystemClock.elapsedRealtime() +
                60_000L

        try {
            repository.saveState(
                mode = ProtectionMode.JOURNEY,
                phase = AlarmPhase.ARMED,
                pocketGuardMode =
                    GuardMode.POCKET,
                journeyEndsAt = wallEnd,
                journeyEndsAtElapsedRealtime =
                    elapsedEnd
            )

            val restored =
                repository.read()

            assertNotNull(
                restored
            )

            assertEquals(
                wallEnd,
                restored?.journeyEndsAt
            )

            assertEquals(
                elapsedEnd,
                restored
                    ?.journeyEndsAtElapsedRealtime
            )
        } finally {
            repository.clear()
        }
    }

    private class FaultingTerminal : SessionTerminalEpochBackend {
        var fail = true
        val committed = mutableSetOf<String>()
        var attempts = 0

        override fun isTerminal(epoch: String): Boolean = epoch in committed

        override fun commit(epoch: String): Boolean {
            attempts++
            if (fail) return false
            committed.add(epoch)
            return true
        }
    }

    @Test
    fun failedActiveSamplingTerminalPreservesRecoverableEpochUntilDurableRetry() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val terminal = FaultingTerminal()
        val repository = SessionStateRepository(context, terminal)
        repository.clear()
        try {
            assertTrue(repository.saveState(ProtectionMode.POCKET, AlarmPhase.ARMING))
            assertTrue(repository.saveState(ProtectionMode.POCKET, AlarmPhase.ARMED, GuardMode.POCKET))
            val epoch = requireNotNull(repository.read()?.sessionEpoch)
            assertFalse(repository.terminateCurrent(epoch, setOf(AlarmPhase.ARMED)))
            val recreated = SessionStateRepository(context, terminal)
            assertEquals(AlarmPhase.ARMED, recreated.read()?.phase)
            assertEquals(epoch, recreated.read()?.sessionEpoch)
            terminal.fail = false
            assertTrue(recreated.terminateCurrent(epoch, setOf(AlarmPhase.ARMED)))
            assertNull(SessionStateRepository(context, terminal).read())
            assertFalse(recreated.saveState(ProtectionMode.POCKET, AlarmPhase.ARMED, GuardMode.POCKET))
            recreated.clearTerminated(epoch)
            assertTrue(recreated.saveState(ProtectionMode.POCKET, AlarmPhase.ARMING))
            val newEpoch = requireNotNull(recreated.read()?.sessionEpoch)
            assertNotEquals(epoch, newEpoch)
            assertFalse(recreated.terminateCurrent(epoch, setOf(AlarmPhase.ARMING)))
            assertEquals(newEpoch, recreated.read()?.sessionEpoch)
        } finally {
            repository.clear()
        }
    }

    @Test
    fun ordinarySamplingFailureCannotResolveGenuineOwnerCheckAndFailedAuthTerminalDoesNotClear() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val terminal = FaultingTerminal()
        val repository = SessionStateRepository(context, terminal)
        repository.clear()
        try {
            assertTrue(repository.saveState(ProtectionMode.BAG, AlarmPhase.ARMING))
            assertTrue(repository.saveState(ProtectionMode.BAG, AlarmPhase.OWNER_CHECK, GuardMode.BAG))
            val epoch = requireNotNull(repository.read()?.sessionEpoch)
            assertFalse(repository.terminateCurrent(epoch, setOf(AlarmPhase.ARMED)))
            assertEquals(0, terminal.attempts)
            assertFalse(repository.terminateCurrent(epoch, setOf(AlarmPhase.OWNER_CHECK)))
            assertEquals(AlarmPhase.OWNER_CHECK, SessionStateRepository(context, terminal).read()?.phase)
            terminal.fail = false
            assertTrue(repository.terminateCurrent(epoch, setOf(AlarmPhase.OWNER_CHECK)))
            assertNull(SessionStateRepository(context, terminal).read())
        } finally {
            repository.clear()
        }
    }

    @Test
    fun actualAtomicTerminalSurvivesFreshRepositoryWithoutClearingOldPrefs() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = SessionStateRepository(context)
        repository.clear()
        try {
            assertTrue(repository.saveState(ProtectionMode.JOURNEY, AlarmPhase.ARMING))
            assertTrue(repository.saveState(ProtectionMode.JOURNEY, AlarmPhase.ARMED, GuardMode.POCKET))
            val epoch = requireNotNull(repository.read()?.sessionEpoch)
            assertTrue(repository.terminateCurrent(epoch, setOf(AlarmPhase.ARMED)))
            assertNull(SessionStateRepository(context).read())
            assertTrue(repository.terminateCurrent(epoch, setOf(AlarmPhase.ARMED)))
            repository.clearTerminated(epoch)
            assertTrue(repository.saveState(ProtectionMode.JOURNEY, AlarmPhase.ARMING))
            assertNotEquals(epoch, repository.read()?.sessionEpoch)
        } finally {
            repository.clear()
        }
    }

    /** Mimics SharedPreferences: even a failed commit changes the memory map;
     * only successful writes advance durable disk state. */
    private class FaultingSessionPreferences {
        var fail = false
        var disk: Map<String, Any> = emptyMap()
        var memory: Map<String, Any> = emptyMap()

        fun openProcess() = CommittedSessionPreferences(disk) { candidate ->
            memory = candidate.toMap()
            if (fail) false else {
                disk = candidate.toMap()
                true
            }
        }
    }

    @Test
    fun terminalAIsNotLostWhenClearAndFreshBCommitFailBeforeProcessDeath() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val terminal = FaultingTerminal().apply { fail = false }
        val backing = FaultingSessionPreferences()
        val view = backing.openProcess()
        val repository = SessionStateRepository(context, terminal, view)
        assertTrue(repository.saveState(ProtectionMode.POCKET, AlarmPhase.ARMING))
        assertTrue(repository.saveState(ProtectionMode.POCKET, AlarmPhase.ARMED, GuardMode.POCKET))
        val a = requireNotNull(repository.read()?.sessionEpoch)
        assertTrue(repository.terminateCurrent(a, setOf(AlarmPhase.ARMED)))
        backing.fail = true
        repository.clearTerminated(a)
        assertEquals(emptyMap<String, Any>(), backing.memory)
        assertFalse(repository.saveState(ProtectionMode.BAG, AlarmPhase.ARMING))
        val uncommittedB = requireNotNull(backing.memory["session_epoch"] as? String)
        assertNotEquals(a, uncommittedB)
        assertFalse(repository.terminateCurrent(uncommittedB, setOf(AlarmPhase.ARMING)))
        assertTrue(terminal.isTerminal(a))
        assertNull(repository.read())
        // Fresh process reloads disk A, not the failed memory state B.
        val recreated = SessionStateRepository(context, terminal, backing.openProcess())
        assertNull(recreated.read())
        backing.fail = false
        assertTrue(recreated.saveState(ProtectionMode.BAG, AlarmPhase.ARMING))
        val actualB = requireNotNull(recreated.read()?.sessionEpoch)
        assertNotEquals(a, actualB)
        assertTrue(recreated.terminateCurrent(actualB, setOf(AlarmPhase.ARMING)))
        assertTrue(terminal.isTerminal(a))
        assertTrue(terminal.isTerminal(actualB))
        assertNull(recreated.read())
    }

    @Test
    fun failedOwnerResumeDoesNotPermitOrdinaryFailureToTerminateDurableOwnerCheck() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val terminal = FaultingTerminal().apply { fail = false }
        val backing = FaultingSessionPreferences()
        val view = backing.openProcess()
        val repository = SessionStateRepository(context, terminal, view)
        assertTrue(repository.saveState(ProtectionMode.POCKET, AlarmPhase.ARMING))
        assertTrue(repository.saveState(ProtectionMode.POCKET, AlarmPhase.OWNER_CHECK, GuardMode.POCKET))
        val epoch = requireNotNull(repository.read()?.sessionEpoch)
        backing.fail = true
        assertFalse(repository.saveState(ProtectionMode.POCKET, AlarmPhase.ARMED, GuardMode.POCKET))
        assertEquals(AlarmPhase.OWNER_CHECK, repository.read()?.phase)
        assertFalse(repository.terminateCurrent(epoch, setOf(AlarmPhase.ARMED)))
        assertEquals(0, terminal.attempts)
        assertEquals(
            AlarmPhase.OWNER_CHECK,
            SessionStateRepository(context, terminal, backing.openProcess()).read()?.phase
        )
        // Authenticated termination is a distinct allowed phase; no false
        // OWNER_VERIFIED event or ordinary ARMED phase was published first.
        assertTrue(repository.terminateCurrent(epoch, setOf(AlarmPhase.OWNER_CHECK)))
        assertNull(repository.read())
    }
}
