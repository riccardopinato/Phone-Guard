package com.riccardopinato.phoneguard.pocket.sensor

import com.riccardopinato.phoneguard.pocket.model.CalibrationProfile
import com.riccardopinato.phoneguard.pocket.model.GuardMode
import com.riccardopinato.phoneguard.pocket.model.SensorCapabilities
import org.junit.Assert.*
import org.junit.Test

class InitialRegistrationPolicyTest {
    private val present = SensorCapabilities(
        hasProximity = true, hasLight = true, hasAccelerometer = true, hasGyroscope = true,
        proximityWakeUp = true, lightWakeUp = true, accelerometerWakeUp = true,
        gyroscopeWakeUp = true, hasFlash = true
    )

    @Test
    fun presentButRejectedRequiredSensorsCannotAdmitProtectedMode() {
        val missingMotion = present.withAcceptedRegistrations(true, true, false, true)
        assertFalse(missingMotion.canRun(GuardMode.POCKET))
        assertFalse(missingMotion.canRun(GuardMode.BAG))
        assertFalse(missingMotion.accelerometerWakeUp)
        val missingProximity = present.withAcceptedRegistrations(false, true, true, true)
        assertFalse(missingProximity.canRun(GuardMode.POCKET))
        assertTrue(missingProximity.canRun(GuardMode.BAG))
        val noBagContext = present.withAcceptedRegistrations(true, false, true, false)
        assertFalse(noBagContext.canRun(GuardMode.BAG))
        assertTrue(noBagContext.canRun(GuardMode.POCKET))
    }

    @Test
    fun optionalSensorRejectionMaintainsEstablishedAlternatives() {
        assertTrue(present.withAcceptedRegistrations(true, false, true, false).canRun(GuardMode.POCKET))
        assertTrue(present.withAcceptedRegistrations(false, true, true, false).canRun(GuardMode.BAG))
        assertTrue(present.withAcceptedRegistrations(false, false, true, true).canRun(GuardMode.BAG))
        val absent = present.copy(hasProximity = false)
            .withAcceptedRegistrations(true, true, true, true)
        assertFalse(absent.canRun(GuardMode.POCKET))
        assertFalse(absent.proximityWakeUp)
    }

    @Test
    fun registrationBooleanAndOrdinaryPlatformRejectionAreNotSuccess() {
        assertTrue(initialRegistrationAccepted { true })
        assertFalse(initialRegistrationAccepted { false })
        assertFalse(initialRegistrationAccepted { throw SecurityException("registration denied") })
        assertFalse(initialRegistrationAccepted { throw IllegalArgumentException("bad sensor") })
    }

    private fun profile(mode: GuardMode, light: Boolean, gyro: Boolean) = CalibrationProfile(
        mode = mode, createdAt = 0L, enterLux = 2f, exitLux = 15f,
        motionNoise = 0.03f, rotationNoise = 0.05f, sampleCount = 10,
        hasLightData = light, hasGyroscopeData = gyro
    )

    @Test
    fun calibratedPocketCannotLoseSignalsUsedByItsDetector() {
        val primary = present.withAcceptedRegistrations(true, false, true, false)
        assertFalse(primary.canRunRegistered(GuardMode.POCKET, profile(GuardMode.POCKET, true, false)))
        assertFalse(primary.canRunRegistered(GuardMode.POCKET, profile(GuardMode.POCKET, false, true)))
        assertTrue(primary.canRunRegistered(GuardMode.POCKET, profile(GuardMode.POCKET, false, false)))
    }

    @Test
    fun calibratedBagRequiresItsSpecificAuxiliaryAndEveryDeclaredSignal() {
        val lightOnly = present.withAcceptedRegistrations(false, true, true, false)
        val gyroOnly = present.withAcceptedRegistrations(false, false, true, true)
        assertTrue(lightOnly.canRunRegistered(GuardMode.BAG, profile(GuardMode.BAG, true, false)))
        assertTrue(gyroOnly.canRunRegistered(GuardMode.BAG, profile(GuardMode.BAG, false, true)))
        assertFalse(lightOnly.canRunRegistered(GuardMode.BAG, profile(GuardMode.BAG, false, true)))
        assertFalse(gyroOnly.canRunRegistered(GuardMode.BAG, profile(GuardMode.BAG, true, false)))
        assertFalse(lightOnly.canRunRegistered(GuardMode.BAG, profile(GuardMode.BAG, true, true)))
        assertFalse(gyroOnly.canRunRegistered(GuardMode.BAG, profile(GuardMode.BAG, true, true)))
        assertFalse(present.canRunRegistered(GuardMode.BAG, profile(GuardMode.BAG, false, false)))
        assertTrue(present.canRunRegistered(GuardMode.BAG, profile(GuardMode.BAG, true, true)))
    }
}
