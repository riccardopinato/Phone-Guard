package com.riccardopinato.phoneguard.pocket.sensor

import com.riccardopinato.phoneguard.pocket.model.CalibrationProfile
import com.riccardopinato.phoneguard.pocket.model.GuardMode
import com.riccardopinato.phoneguard.pocket.model.SensorCapabilities

/** Presence is not registration: Android may reject a discovered sensor. */
internal fun initialRegistrationAccepted(enroll: () -> Boolean): Boolean =
    try {
        enroll()
    } catch (_: RuntimeException) {
        false
    }

/** Reuse the established per-mode admission rules with confirmed registration. */
internal fun SensorCapabilities.withAcceptedRegistrations(
    proximity: Boolean,
    light: Boolean,
    accelerometer: Boolean,
    gyroscope: Boolean
): SensorCapabilities = copy(
    hasProximity = hasProximity && proximity,
    hasLight = hasLight && light,
    hasAccelerometer = hasAccelerometer && accelerometer,
    hasGyroscope = hasGyroscope && gyroscope,
    proximityWakeUp = hasProximity && proximity && proximityWakeUp,
    lightWakeUp = hasLight && light && lightWakeUp,
    accelerometerWakeUp = hasAccelerometer && accelerometer && accelerometerWakeUp,
    gyroscopeWakeUp = hasGyroscope && gyroscope && gyroscopeWakeUp
)

/** A calibrated detector must retain every signal it will use. For BAG, at
 * least one calibrated auxiliary signal is needed, not merely a present one. */
internal fun SensorCapabilities.canRunRegistered(
    mode: GuardMode,
    profile: CalibrationProfile?
): Boolean {
    if (!canRun(mode)) return false
    if (profile == null) return true
    if (profile.hasLightData && !hasLight) return false
    if (profile.hasGyroscopeData && !hasGyroscope) return false
    return mode != GuardMode.BAG || profile.hasLightData || profile.hasGyroscopeData
}
