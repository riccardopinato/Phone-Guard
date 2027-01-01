package com.riccardopinato.phoneguard.pocket.sensor

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.SystemClock
import com.riccardopinato.phoneguard.pocket.model.CalibrationProfile
import com.riccardopinato.phoneguard.pocket.model.GuardMode
import com.riccardopinato.phoneguard.pocket.model.SensorCapabilities
import com.riccardopinato.phoneguard.pocket.model.SensorSnapshot

enum class SamplingMode {
    LOW_POWER,
    NORMAL,
    ALERT
}

class SensorController internal constructor(
    private val platform: SensorRegistrationPlatform,
    private val elapsedNow: () -> Long,
    private val onSnapshot: (SensorSnapshot) -> Unit
) {
    constructor(context: Context, onSnapshot: (SensorSnapshot) -> Unit) : this(
        AndroidSensorRegistrationPlatform(context),
        SystemClock::elapsedRealtime,
        onSnapshot
    )

    private val proximity = platform.sensor(Sensor.TYPE_PROXIMITY)
    private val light = platform.sensor(Sensor.TYPE_LIGHT)
    private val accelerometer = platform.sensor(Sensor.TYPE_ACCELEROMETER)
    private val gyroscope = platform.sensor(Sensor.TYPE_GYROSCOPE)

    private val motionDetector = MotionDetector()
    private val rotationDetector = RotationDetector()

    private var currentLux: Float? =
        if (light == null) null else Float.POSITIVE_INFINITY
    private var proximityNear: Boolean? = null
    private val registration = RegistrationEpochGate<SensorFrameListener, SensorBinding>()
    private var cleanupPending: SensorFrameListener? = null
    private var admittedMode: GuardMode? = null
    private var admittedProfile: CalibrationProfile? = null

    val hasActiveRegistration: Boolean
        @Synchronized get() = registration.isActive
    private var samplingMode = SamplingMode.NORMAL
    private var accelerometerObserved = false
    private var proximityObserved = false
    private var lightObserved = false
    private var gyroscopeObserved = false

    val capabilities = platform.capabilities

    @Synchronized
    fun start(
        mode: SamplingMode = SamplingMode.NORMAL,
        requiredMode: GuardMode? = null,
        requiredProfile: CalibrationProfile? = null
    ): Boolean {
        if (!retryCleanup()) return false
        if (registration.isActive) {
            // A new profile/mode cannot inherit a prior admission.
            if (admittedMode != requiredMode || admittedProfile != requiredProfile) {
                stop()
                if (!retryCleanup()) return false
            } else {
                return setSamplingMode(mode)
            }
        }
        admittedMode = requiredMode
        admittedProfile = requiredProfile
        samplingMode = mode
        return enrollCurrent(preserveObservations = false)
    }

    @Synchronized
    fun stop() {
        val previous = registration.invalidate()
        admittedMode = null
        admittedProfile = null
        if (previous != null) {
            check(cleanupPending == null)
            cleanupPending = previous
        }
        retryCleanup()
        resetObservations()
    }

    private fun retryCleanup(): Boolean {
        val listener = cleanupPending ?: return true
        return try {
            platform.unregister(listener)
            cleanupPending = null
            true
        } catch (_: RuntimeException) {
            // Keep the exact old listener, never re-use it for a new attempt.
            false
        }
    }

    private fun resetObservations() {
        motionDetector.reset()
        rotationDetector.reset()
        currentLux = if (light == null) null else Float.POSITIVE_INFINITY
        proximityNear = null
        accelerometerObserved = false
        proximityObserved = false
        lightObserved = false
        gyroscopeObserved = false
    }

    @Synchronized
    fun setSamplingMode(value: SamplingMode): Boolean {
        if (!registration.isActive) return false
        if (samplingMode == value) return true
        // Disallow old callbacks before platform cleanup, including failed cleanup.
        val previous = registration.invalidate() ?: return false
        check(cleanupPending == null)
        cleanupPending = previous
        if (!retryCleanup()) {
            resetObservations()
            return false
        }
        samplingMode = value
        return enrollCurrent(preserveObservations = true)
    }

    private fun enrollCurrent(preserveObservations: Boolean): Boolean {
        check(!registration.isActive && cleanupPending == null)
        // Every attempt has distinct identity, even after a failed registration.
        val listener = object : SensorFrameListener {
            override fun onFrame(sensor: SensorBinding, values: FloatArray) {
                handleFrame(this, sensor, values)
            }
        }
        val acceptedSensors = mutableListOf<SensorBinding>()
        fun register(sensor: SensorBinding?, period: Int): Boolean {
            if (sensor == null) return false
            val accepted = initialRegistrationAccepted {
                platform.register(listener, sensor, period)
            }
            if (accepted) acceptedSensors.add(sensor)
            return accepted
        }
        val proximityAccepted = register(proximity, SensorManager.SENSOR_DELAY_NORMAL)
        val lightAccepted = register(light, SensorManager.SENSOR_DELAY_NORMAL)
        val periodUs = when (samplingMode) {
            SamplingMode.LOW_POWER -> 120_000
            SamplingMode.NORMAL -> 60_000
            SamplingMode.ALERT -> 20_000
        }
        val accelerometerAccepted = register(accelerometer, periodUs)
        val gyroscopeAccepted = register(gyroscope, periodUs)
        val accepted = capabilities.withAcceptedRegistrations(
            proximity = proximityAccepted,
            light = lightAccepted,
            accelerometer = accelerometerAccepted,
            gyroscope = gyroscopeAccepted
        )
        val mode = admittedMode
        if (mode != null && !accepted.canRunRegistered(mode, admittedProfile)) {
            cleanupPending = listener
            retryCleanup()
            resetObservations()
            return false
        }
        if (!preserveObservations) resetObservations()
        // Retain genuine detector continuity across a rate change, but never
        // deliver a last sample from a sensor rejected by the current attempt.
        if (!lightAccepted) {
            lightObserved = false
            currentLux = null
        } else if (!lightObserved) {
            currentLux = Float.POSITIVE_INFINITY
        }
        if (!proximityAccepted) {
            proximityObserved = false
            proximityNear = null
        }
        if (!accelerometerAccepted) {
            accelerometerObserved = false
            motionDetector.reset()
        }
        if (!gyroscopeAccepted) {
            gyroscopeObserved = false
            rotationDetector.reset()
        }
        registration.admit(listener, acceptedSensors)
        return true
    }

    @Synchronized
    private fun handleFrame(listener: SensorFrameListener, sensor: SensorBinding, values: FloatArray) {
        if (!registration.admits(listener, sensor)) return
        val now = elapsedNow()

        when (sensor.type) {
            Sensor.TYPE_LIGHT -> {
                val lux = values.firstOrNull() ?: return
                lightObserved = true
                currentLux = lux
            }

            Sensor.TYPE_PROXIMITY -> {
                val distance = values.firstOrNull() ?: return
                proximityObserved = true
                proximityNear = distance < sensor.maximumRange
            }

            Sensor.TYPE_ACCELEROMETER -> {
                if (values.size < 3) return
                accelerometerObserved = true
                motionDetector.update(
                    values[0], values[1], values[2], now
                )
            }

            Sensor.TYPE_GYROSCOPE -> {
                if (values.size < 3) return
                gyroscopeObserved = true
                rotationDetector.update(
                    values[0], values[1], values[2], now
                )
            }

            else -> return
        }
        // No post-dispatch mutation: onSnapshot may synchronously invalidate
        // this epoch by requesting another sampling mode or stopping protection.
        if (!registration.admits(listener, sensor)) return
        onSnapshot(
            SensorSnapshot(
                lux = currentLux,
                proximityNear = proximityNear,
                motionScore = motionDetector.current(now),
                rotationScore = rotationDetector.current(now),
                timestampMs = now,
                accelerometerObserved = accelerometerObserved,
                proximityObserved = proximityObserved,
                lightObserved = lightObserved,
                gyroscopeObserved = gyroscopeObserved
            )
        )
    }

    companion object {
        fun detectCapabilities(context: Context): SensorCapabilities {
            val manager =
                context.getSystemService(Context.SENSOR_SERVICE) as SensorManager

            fun sensor(type: Int): Sensor? =
                manager.getDefaultSensor(type, true)
                    ?: manager.getDefaultSensor(type)

            val proximity = sensor(Sensor.TYPE_PROXIMITY)
            val light = sensor(Sensor.TYPE_LIGHT)
            val accelerometer = sensor(Sensor.TYPE_ACCELEROMETER)
            val gyroscope = sensor(Sensor.TYPE_GYROSCOPE)

            return SensorCapabilities(
                hasProximity = proximity != null,
                hasLight = light != null,
                hasAccelerometer = accelerometer != null,
                hasGyroscope = gyroscope != null,
                proximityWakeUp = proximity?.isWakeUpSensor == true,
                lightWakeUp = light?.isWakeUpSensor == true,
                accelerometerWakeUp = accelerometer?.isWakeUpSensor == true,
                gyroscopeWakeUp = gyroscope?.isWakeUpSensor == true,
                hasFlash = detectFlash(context)
            )
        }

        private fun detectFlash(context: Context): Boolean {
            return runCatching {
                val cameraManager =
                    context.getSystemService(CameraManager::class.java)

                cameraManager.cameraIdList.any { id ->
                    cameraManager.getCameraCharacteristics(id)
                        .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                }
            }.getOrDefault(false)
        }
    }
}
