package com.riccardopinato.phoneguard

import android.content.Context
import android.hardware.Sensor
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.riccardopinato.phoneguard.data.CommittedSessionPreferences
import com.riccardopinato.phoneguard.data.SessionStateRepository
import com.riccardopinato.phoneguard.data.SessionTerminalEpochBackend
import com.riccardopinato.phoneguard.model.ProtectionMode
import com.riccardopinato.phoneguard.pocket.model.CalibrationProfile
import com.riccardopinato.phoneguard.pocket.model.GuardMode
import com.riccardopinato.phoneguard.pocket.model.GuardSettings
import com.riccardopinato.phoneguard.pocket.model.GuardState
import com.riccardopinato.phoneguard.pocket.model.SensorCapabilities
import com.riccardopinato.phoneguard.pocket.model.SensorSnapshot
import com.riccardopinato.phoneguard.pocket.sensor.SamplingMode
import com.riccardopinato.phoneguard.pocket.sensor.SensorBinding
import com.riccardopinato.phoneguard.pocket.sensor.SensorController
import com.riccardopinato.phoneguard.pocket.sensor.SensorFrameListener
import com.riccardopinato.phoneguard.pocket.sensor.SensorRegistrationPlatform
import com.riccardopinato.phoneguard.protection.PocketProtectionController
import com.riccardopinato.phoneguard.service.AlarmPhase
import com.riccardopinato.phoneguard.service.AlarmRuntimeState
import com.riccardopinato.phoneguard.service.PocketFailureAdmission
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PocketActiveSamplingFaultInstrumentedTest {
    private val profile = CalibrationProfile(
        mode = GuardMode.POCKET, createdAt = 1L, enterLux = 5f, exitLux = 12f,
        motionNoise = 0.03f, rotationNoise = 0.05f, sampleCount = 50,
        hasLightData = true, hasGyroscopeData = false
    )
    private val settings = GuardSettings(
        mode = GuardMode.POCKET, pocketStableMs = 50L, removalWindowMs = 1_600L
    )

    /** Only the platform edge is substituted. Actual Controller, engine,
     * registration admissions and production service gate execute unchanged. */
    private class FaultingPlatform : SensorRegistrationPlatform {
        val prox = SensorBinding(Sensor.TYPE_PROXIMITY, 10f)
        val light = SensorBinding(Sensor.TYPE_LIGHT, 1000f)
        val accel = SensorBinding(Sensor.TYPE_ACCELEROMETER, 20f)
        val gyro = SensorBinding(Sensor.TYPE_GYROSCOPE, 20f)
        val listeners = mutableListOf<SensorFrameListener>()
        val unregisters = mutableListOf<SensorFrameListener>()
        val rates = mutableListOf<Pair<Int, Int>>()
        var accept: (SensorBinding, Int) -> Boolean = { _, _ -> true }
        var unregisterHook: (SensorFrameListener) -> Unit = {}
        var registerHook: (SensorFrameListener, SensorBinding) -> Unit = { _, _ -> }
        var now = 0L
        override val capabilities = SensorCapabilities(
            hasProximity = true, hasLight = true, hasAccelerometer = true, hasGyroscope = true,
            proximityWakeUp = true, lightWakeUp = true, accelerometerWakeUp = true,
            gyroscopeWakeUp = true, hasFlash = false
        )
        override fun sensor(type: Int) = listOf(prox, light, accel, gyro).firstOrNull { it.type == type }
        override fun register(listener: SensorFrameListener, sensor: SensorBinding, period: Int): Boolean {
            if (listeners.none { it === listener }) listeners.add(listener)
            rates.add(sensor.type to period)
            registerHook(listener, sensor)
            return accept(sensor, period)
        }
        override fun unregister(listener: SensorFrameListener) {
            unregisters.add(listener)
            unregisterHook(listener)
        }
        fun emit(
            at: Long,
            sensor: SensorBinding,
            vararg values: Float,
            listener: SensorFrameListener = listeners.last()
        ) {
            now = at
            listener.onFrame(sensor, values)
        }
    }

    @Test
    fun actualControllerRejectsFalseAndThrowOnActiveRatesAndFencesOldCallbacks() {
        for (throwOnAlert in listOf(false, true)) {
            val platform = FaultingPlatform()
            val snapshots = mutableListOf<SensorSnapshot>()
            val controller = SensorController(platform, { platform.now }) { snapshots.add(it) }
            assertTrue(controller.start(SamplingMode.NORMAL, GuardMode.POCKET, profile))
            val first = platform.listeners.single()
            platform.emit(1L, platform.accel, 0f, 0f, 9.8f)
            assertEquals(1, snapshots.size)
            assertTrue(controller.setSamplingMode(SamplingMode.LOW_POWER))
            val second = platform.listeners.last()
            assertNotSame(first, second)
            val before = snapshots.size
            platform.emit(2L, platform.accel, 1f, 1f, 1f, listener = first)
            assertEquals(before, snapshots.size)

            platform.accept = { sensor, period ->
                if (sensor === platform.accel && period == 20_000) {
                    if (throwOnAlert) throw SecurityException("synthetic enrollment fault")
                    false
                } else true
            }
            assertFalse(controller.setSamplingMode(SamplingMode.ALERT))
            assertFalse(controller.hasActiveRegistration)
            val failedAttempt = platform.listeners.last()
            platform.emit(3L, platform.accel, 0f, 0f, 9.8f, listener = second)
            platform.emit(4L, platform.accel, 0f, 0f, 9.8f, listener = failedAttempt)
            assertEquals(before, snapshots.size)
            platform.accept = { _, _ -> true }
            assertTrue(controller.start(SamplingMode.NORMAL, GuardMode.POCKET, profile))
            val third = platform.listeners.last()
            assertNotSame(failedAttempt, third)
            platform.emit(5L, platform.accel, 0f, 0f, 9.8f, listener = failedAttempt)
            assertEquals(before, snapshots.size)
            platform.emit(6L, platform.accel, 0f, 0f, 9.8f, listener = third)
            assertEquals(before + 1, snapshots.size)
            controller.stop()
        }
    }

    @Test
    fun actualControllerRejectsLostCalibratedAuxiliaryRatherThanAcceptingPresentHardware() {
        for (loseGyro in listOf(false, true)) {
            val platform = FaultingPlatform()
            val controller = SensorController(platform, { platform.now }) { }
            val calibrated = profile.copy(hasGyroscopeData = loseGyro)
            assertTrue(controller.start(SamplingMode.NORMAL, GuardMode.POCKET, calibrated))
            val old = platform.listeners.single()
            platform.accept = { sensor, _ ->
                if (loseGyro) sensor !== platform.gyro else sensor !== platform.light
            }
            assertFalse(controller.setSamplingMode(SamplingMode.LOW_POWER))
            assertFalse(controller.hasActiveRegistration)
            assertTrue(platform.unregisters.any { it === old })
            assertTrue(platform.unregisters.any { it === platform.listeners.last() })
            controller.stop()
        }
    }

    @Test
    fun failedUnregisterRetainsExactCleanupAndRejectsNestedAndStaleFrames() {
        val platform = FaultingPlatform()
        var count = 0
        val controller = SensorController(platform, { platform.now }) { count++ }
        assertTrue(controller.start(SamplingMode.NORMAL, GuardMode.POCKET, profile))
        val old = platform.listeners.single()
        platform.unregisterHook = { listener ->
            platform.emit(1L, platform.prox, 0f, listener = listener)
            throw IllegalStateException("synthetic unregister fault")
        }
        assertFalse(controller.setSamplingMode(SamplingMode.LOW_POWER))
        assertEquals(1, platform.listeners.size)
        assertFalse(controller.hasActiveRegistration)
        assertEquals(0, count)
        assertFalse(controller.start(SamplingMode.NORMAL, GuardMode.POCKET, profile))
        assertEquals(listOf(old, old), platform.unregisters)
        assertEquals(0, count)
        platform.unregisterHook = {}
        assertTrue(controller.start(SamplingMode.NORMAL, GuardMode.POCKET, profile))
        assertSame(old, platform.unregisters.last())
        assertNotSame(old, platform.listeners.last())
        platform.emit(2L, platform.prox, 1f, listener = old)
        assertEquals(0, count)
        controller.stop()
    }

    @Test
    fun reentrantSamplingChangeDropsEnrollmentCallbacksAndRejectedOptionalSensor() {
        val platform = FaultingPlatform()
        lateinit var controller: SensorController
        var count = 0
        var last: SensorSnapshot? = null
        controller = SensorController(platform, { platform.now }) { snapshot ->
            count++
            last = snapshot
            if (count == 1) assertTrue(controller.setSamplingMode(SamplingMode.LOW_POWER))
        }
        assertTrue(controller.start(SamplingMode.NORMAL, GuardMode.POCKET, profile))
        val old = platform.listeners.single()
        platform.accept = { sensor, _ -> sensor !== platform.gyro }
        platform.registerHook = { listener, sensor ->
            // A synchronous platform callback before admission is stale.
            platform.emit(2L, sensor, 0f, 0f, 0f, listener = listener)
        }
        platform.emit(1L, platform.accel, 0f, 0f, 9.8f, listener = old)
        assertEquals(1, count)
        val current = platform.listeners.last()
        assertNotSame(old, current)
        platform.emit(3L, platform.gyro, 1f, 1f, 1f, listener = current)
        platform.emit(4L, platform.accel, 1f, 1f, 1f, listener = old)
        platform.emit(5L, SensorBinding(Sensor.TYPE_ACCELEROMETER, 20f), 1f, 1f, 1f, listener = current)
        assertEquals(1, count)
        platform.emit(6L, platform.accel, 0f, 0f, 9.8f, listener = current)
        assertEquals(2, count)
        assertFalse(requireNotNull(last).gyroscopeObserved)
        controller.stop()
    }

    private class FaultingTerminal : SessionTerminalEpochBackend {
        val ended = mutableSetOf<String>()
        var fail = false
        override fun isTerminal(epoch: String) = epoch in ended
        override fun commit(epoch: String): Boolean {
            if (fail) return false
            ended.add(epoch)
            return true
        }
    }

    /** Exercise the exact repository and production service admission callbacks,
     * without starting Android Service or real alarm audio. */
    private class ServiceFixture(context: Context, private val profile: CalibrationProfile) {
        val terminal = FaultingTerminal()
        var storageFails = false
        private var disk: Map<String, Any> = emptyMap()
        private val prefs = CommittedSessionPreferences(disk) { candidate ->
            if (storageFails) false else { disk = candidate.toMap(); true }
        }
        val repository = SessionStateRepository(context, terminal, prefs)
        var runtime = AlarmRuntimeState(phase = AlarmPhase.ARMED, mode = ProtectionMode.POCKET)
        var cleanups = 0
        var successes = 0
        val epoch: String
        init {
            assertTrue(repository.saveState(ProtectionMode.POCKET, AlarmPhase.ARMING))
            assertTrue(repository.saveState(
                ProtectionMode.POCKET, AlarmPhase.ARMED, GuardMode.POCKET,
                pocketCalibration = profile
            ))
            epoch = requireNotNull(repository.read()?.sessionEpoch)
        }
        fun warning(unavailable: Boolean) {
            runtime = PocketFailureAdmission.warningState(runtime, unavailable, "storage warning")
        }
        fun samplingFailure() {
            PocketFailureAdmission.samplingFailure(
                true, runtime.phase, epoch, repository::terminateCurrent,
                onWarning = { warning(true) },
                onDurableError = {
                    // Same admission point as the service's failAndStop call.
                    assertNull(repository.read())
                    cleanups++
                    runtime = runtime.copy(phase = AlarmPhase.ERROR)
                }
            )
        }
        fun ownerCheck() {
            assertTrue(repository.saveState(ProtectionMode.POCKET, AlarmPhase.OWNER_CHECK, GuardMode.POCKET))
            runtime = runtime.copy(phase = AlarmPhase.OWNER_CHECK, ownerCheckDeadline = 900L)
        }
        fun terminalOwnerAction(): Boolean {
            val admitted = PocketFailureAdmission.allowTerminal(
                epoch, setOf(AlarmPhase.OWNER_CHECK, AlarmPhase.TRIGGERED),
                repository::terminateCurrent, { warning(true) }
            )
            if (admitted) successes++
            return admitted
        }
        fun resumeOwner(): Boolean {
            val admitted = PocketFailureAdmission.allowOwnerResume(
                { repository.saveState(ProtectionMode.POCKET, AlarmPhase.ARMED, GuardMode.POCKET) },
                { warning(false) }
            )
            if (admitted) successes++
            return admitted
        }
    }

    private fun protect(platform: FaultingPlatform) {
        platform.emit(0L, platform.light, 2f)
        platform.emit(1L, platform.prox, 0f)
        platform.emit(100L, platform.accel, 0f, 0f, 9.8f)
    }

    private fun enterOwnerCheck(platform: FaultingPlatform) {
        platform.emit(200L, platform.light, 30f)
        platform.emit(210L, platform.prox, 10f)
        platform.emit(250L, platform.light, 40f)
        platform.emit(260L, platform.prox, 10f)
    }

    @Test
    fun realPocketLowPowerFailureRunsServiceDurableErrorOrRecoveryWarning() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        for (failTerminal in listOf(false, true)) {
            val platform = FaultingPlatform()
            val fixture = ServiceFixture(context, profile)
            fixture.terminal.fail = failTerminal
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
            val decisions = mutableListOf<GuardState>()
            val pocket = PocketProtectionController(
                context, scope, { decisions.add(it.state) }, fixture::samplingFailure,
                { callback -> SensorController(platform, { platform.now }, callback) }
            )
            try {
                assertTrue(pocket.start(settings, profile))
                platform.accept = { sensor, rate -> sensor !== platform.accel || rate != 120_000 }
                protect(platform)
                assertFalse(decisions.contains(GuardState.POCKET_CONFIRMED))
                assertNull(pocket.currentState())
                assertEquals(AlarmPhase.ERROR, fixture.runtime.phase)
                if (failTerminal) {
                    assertTrue(fixture.runtime.persistenceRecoveryRequired)
                    assertEquals(AlarmPhase.ARMED, fixture.repository.read()?.phase)
                    assertEquals(0, fixture.cleanups)
                } else {
                    assertNull(fixture.repository.read())
                    assertEquals(1, fixture.cleanups)
                }
            } finally { pocket.stop(); scope.cancel() }
        }
    }

    @Test
    fun ownerCheckRemainsLiveWhenSamplingResumeOrDurableResumeFailsAndExpiresToAlarm() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        for (failSampling in listOf(false, true)) {
            val platform = FaultingPlatform()
            val fixture = ServiceFixture(context, profile)
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
            val pocket = PocketProtectionController(
                context, scope,
                { decision ->
                    if (decision.state == GuardState.OWNER_CHECK && fixture.runtime.phase != AlarmPhase.OWNER_CHECK) {
                        fixture.ownerCheck()
                    }
                },
                fixture::samplingFailure,
                { callback -> SensorController(platform, { platform.now }, callback) }
            )
            try {
                assertTrue(pocket.start(settings, profile))
                protect(platform)
                assertEquals(GuardState.POCKET_CONFIRMED, pocket.currentState())
                enterOwnerCheck(platform)
                assertEquals(GuardState.OWNER_CHECK, pocket.currentState())
                assertEquals(AlarmPhase.OWNER_CHECK, fixture.repository.read()?.phase)
                val oldDeadline = fixture.runtime.ownerCheckDeadline
                if (failSampling) {
                    platform.accept = { sensor, rate -> sensor !== platform.accel || rate != 60_000 }
                    assertFalse(pocket.prepareOwnerResume())
                    fixture.terminal.fail = true
                    assertFalse(fixture.terminalOwnerAction())
                } else {
                    assertTrue(pocket.prepareOwnerResume())
                    fixture.storageFails = true
                    assertFalse(fixture.resumeOwner())
                }
                assertEquals(0, fixture.successes)
                assertEquals(0, fixture.cleanups)
                assertEquals(oldDeadline, fixture.runtime.ownerCheckDeadline)
                assertEquals(AlarmPhase.OWNER_CHECK, fixture.runtime.phase)
                assertTrue(fixture.runtime.persistenceRecoveryRequired)
                assertEquals(GuardState.OWNER_CHECK, pocket.currentState())
                assertEquals(AlarmPhase.OWNER_CHECK, fixture.repository.read()?.phase)
                // Existing service timeout calls this real engine path.
                assertEquals(GuardState.ALARM, pocket.ownerCheckExpired()?.state)
                val durableAlarmSaved = fixture.repository.saveState(
                    ProtectionMode.POCKET, AlarmPhase.TRIGGERED, GuardMode.POCKET,
                    triggeredAtWallClock = 900L
                )
                assertEquals(failSampling, durableAlarmSaved)
                assertEquals(
                    if (failSampling) AlarmPhase.TRIGGERED else AlarmPhase.OWNER_CHECK,
                    fixture.repository.read()?.phase
                )
                fixture.runtime = fixture.runtime.copy(phase = AlarmPhase.TRIGGERED, triggeredAt = 900L)
                fixture.terminal.fail = true
                assertFalse(fixture.terminalOwnerAction())
                assertEquals(AlarmPhase.TRIGGERED, fixture.runtime.phase)
                assertEquals(900L, fixture.runtime.triggeredAt ?: -1L)
                assertEquals(0, fixture.successes)
            } finally { pocket.stop(); scope.cancel() }
        }
    }
}
