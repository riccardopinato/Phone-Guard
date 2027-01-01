package com.riccardopinato.phoneguard.protection

import android.content.Context
import com.riccardopinato.phoneguard.R
import com.riccardopinato.phoneguard.pocket.calibration.CalibrationCollector
import com.riccardopinato.phoneguard.pocket.detection.SmartProtectionEngine
import com.riccardopinato.phoneguard.pocket.model.CalibrationProfile
import com.riccardopinato.phoneguard.pocket.model.DetectionDecision
import com.riccardopinato.phoneguard.pocket.model.GuardMode
import com.riccardopinato.phoneguard.pocket.model.GuardSettings
import com.riccardopinato.phoneguard.pocket.model.GuardState
import com.riccardopinato.phoneguard.pocket.model.SensorCapabilities
import com.riccardopinato.phoneguard.pocket.model.SensorSnapshot
import com.riccardopinato.phoneguard.pocket.sensor.SamplingMode
import com.riccardopinato.phoneguard.pocket.sensor.SensorController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class PocketProtectionController internal constructor(
    context: Context,
    private val scope: CoroutineScope,
    private val onDecision: (DetectionDecision) -> Unit,
    private val onMonitoringFailure: () -> Unit,
    sensorFactory: ((SensorSnapshot) -> Unit) -> SensorController
) {
    constructor(
        context: Context,
        scope: CoroutineScope,
        onDecision: (DetectionDecision) -> Unit,
        onMonitoringFailure: () -> Unit
    ) : this(context, scope, onDecision, onMonitoringFailure, { callback ->
        SensorController(context, callback)
    })
    private val appContext =
        context.applicationContext

    private val sensors = sensorFactory(::handleSnapshot)

    private var calibrationCollector:
        CalibrationCollector? = null

    private var calibrationJob: Job? = null

    private var engine:
        SmartProtectionEngine? = null

    val capabilities: SensorCapabilities
        get() = sensors.capabilities

    fun calibrate(
        mode: GuardMode,
        durationMs: Long = DEFAULT_CALIBRATION_MS,
        onComplete: (CalibrationProfile) -> Unit,
        onError: (String) -> Unit
    ) {
        stop()

        if (!capabilities.canRun(mode)) {
            onError(
                appContext.getString(
                    R.string.svc_sensors_insufficient,
                    mode.name
                )
            )
            return
        }

        calibrationCollector =
            CalibrationCollector(
                mode = mode,
                hasLightSensor =
                    capabilities.hasLight,
                hasGyroscopeSensor =
                    capabilities.hasGyroscope,
                hasAccelerometerSensor =
                    capabilities.hasAccelerometer,
                hasProximitySensor =
                    capabilities.hasProximity
            )

        if (!sensors.start(SamplingMode.NORMAL, requiredMode = mode)) {
            calibrationCollector = null
            onError(
                appContext.getString(
                    R.string.svc_sensors_insufficient,
                    mode.name
                )
            )
            return
        }

        calibrationJob =
            scope.launch {
                delay(durationMs)

                val collector =
                    calibrationCollector
                        ?: return@launch

                val evidenceReady =
                    collector.hasRequiredEvidence()

                val profile =
                    collector.build(
                        System.currentTimeMillis()
                    )

                calibrationCollector = null
                calibrationJob = null
                sensors.stop()

                if (!evidenceReady) {
                    onError(
                        appContext.getString(
                            R.string.svc_calibration_evidence_insufficient,
                            mode.name
                        )
                    )
                    return@launch
                }

                onComplete(profile)
            }
    }

    fun start(
        settings: GuardSettings,
        profile: CalibrationProfile
    ): Boolean {
        stop()

        if (!capabilities.canRun(settings.mode)) {
            return false
        }

        if (!sensors.start(
                SamplingMode.NORMAL,
                requiredMode = settings.mode,
                requiredProfile = profile
            )
        ) {
            return false
        }

        engine =
            SmartProtectionEngine(
                settings = settings,
                profile = profile
            )
        return true
    }

    fun currentState(): GuardState? =
        engine?.currentState()

    /** Probe the new rate before changing the engine's protected owner-check state. */
    fun prepareOwnerResume(): Boolean =
        engine?.currentState() == GuardState.OWNER_CHECK &&
            sensors.setSamplingMode(SamplingMode.NORMAL)

    fun ownerVerified(): DetectionDecision? {
        val active = engine ?: return null

        if (
            active.currentState() !=
            GuardState.OWNER_CHECK
        ) {
            return null
        }

        if (!sensors.hasActiveRegistration) return null
        return active.ownerVerified()
    }

    fun ownerCheckExpired(): DetectionDecision? {
        val active = engine ?: return null

        if (
            active.currentState() !=
            GuardState.OWNER_CHECK
        ) {
            return null
        }

        val decision =
            active.ownerCheckExpired()

        sensors.setSamplingMode(
            SamplingMode.ALERT
        )

        return decision
    }

    fun stop() {
        calibrationJob?.cancel()
        calibrationJob = null
        calibrationCollector = null
        engine = null
        sensors.stop()
    }

    private fun handleSnapshot(
        snapshot: SensorSnapshot
    ) {
        calibrationCollector?.add(snapshot)

        val activeEngine =
            engine ?: return

        val decision =
            activeEngine.process(snapshot)

        val samplingAccepted = when (decision.state) {
            GuardState.POCKET_CONFIRMED ->
                sensors.setSamplingMode(
                    SamplingMode.LOW_POWER
                )

            GuardState.REMOVAL_SUSPECTED,
            GuardState.OWNER_CHECK,
            GuardState.ALARM ->
                sensors.setSamplingMode(
                    SamplingMode.ALERT
                )

            GuardState.WAITING_FOR_POCKET ->
                sensors.setSamplingMode(
                    SamplingMode.NORMAL
                )

            else -> true
        }

        if (!samplingAccepted && decision.state != GuardState.OWNER_CHECK &&
            decision.state != GuardState.ALARM) {
            // Sensor failure cannot report ordinary protection. Existing owner
            // checks/alarms are delivered with their engine kept for expiry.
            engine = null
            onMonitoringFailure()
            return
        }
        onDecision(decision)
    }

    private companion object {
        const val DEFAULT_CALIBRATION_MS =
            1_500L
    }
}
