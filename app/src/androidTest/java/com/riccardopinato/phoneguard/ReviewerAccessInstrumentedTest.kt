package com.riccardopinato.phoneguard

import android.Manifest
import android.app.ActivityManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.core.content.ContextCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.riccardopinato.phoneguard.charging.ChargingStateMonitor
import com.riccardopinato.phoneguard.data.EventHistoryHealth
import com.riccardopinato.phoneguard.data.SecurityHealth
import com.riccardopinato.phoneguard.model.AlarmEventType
import com.riccardopinato.phoneguard.model.PreAlarmStyle
import com.riccardopinato.phoneguard.model.ProtectionMode
import com.riccardopinato.phoneguard.service.AlarmPhase
import com.riccardopinato.phoneguard.service.AlarmStateStore
import com.riccardopinato.phoneguard.service.ProtectionForegroundService
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Reviewer access, not sensor/physical alarm certification. Run only on a
 * disposable Android API 33+ emulator; the battery is simulated as connected
 * and all audible/vibration/flash outputs are disabled for the charging mode.
 * The user's PIN and onboarding completion are created only through the UI.
 */
@RunWith(AndroidJUnit4::class)
class ReviewerAccessInstrumentedTest {
    @get:Rule val rule = createEmptyComposeRule()

    @Test
    fun freshOnboardingPersonalPinAndChargingArmDisarmAreAccessible() {
        assumeTrue(
            "Disposable Android emulator required (never modify a physical device)",
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                (Build.HARDWARE.contains("ranchu") || Build.HARDWARE.contains("goldfish"))
        )
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = ApplicationProvider.getApplicationContext<PhoneGuardApp>()
        val container = app.container
        val repository = container.settingsRepository
        val before = runBlocking { repository.settings.first() }
        val charging = ProtectionMode.CHARGING
        val beforeProfile = before.alarmProfile(charging)
        val pin = "4826" // disposable, user-chosen test PIN; not a shared credential

        fun text(id: Int, vararg args: Any) = app.getString(id, *args)
        fun waitForText(label: String) {
            rule.waitUntil(15_000L) {
                rule.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty()
            }
        }
        fun tap(label: String, scroll: Boolean = false) {
            waitForText(label)
            val node = rule.onNode(hasText(label) and hasClickAction())
            if (scroll) node.performScrollTo()
            node.assertIsDisplayed().assertIsEnabled().performClick()
        }
        fun enterPin(label: String) {
            rule.onNode(hasText(label) and hasSetTextAction()).performTextInput(pin)
        }
        fun shell(command: String): String =
            ParcelFileDescriptor.AutoCloseInputStream(
                instrumentation.uiAutomation.executeShellCommand(command)
            ).bufferedReader().use { it.readText() }
        val activityManager = requireNotNull(app.getSystemService(ActivityManager::class.java))
        @Suppress("DEPRECATION")
        fun protectionServiceRunning(): Boolean =
            activityManager.getRunningServices(Int.MAX_VALUE).any {
                it.service.className == ProtectionForegroundService::class.java.name
            }
        fun stopProtectionServiceAndAwaitTeardown() {
            app.stopService(Intent(app, ProtectionForegroundService::class.java))
            instrumentation.waitForIdleSync()
            val until = SystemClock.elapsedRealtime() + 10_000L
            while ((protectionServiceRunning() ||
                    AlarmStateStore.state.value.phase != AlarmPhase.DISARMED) &&
                SystemClock.elapsedRealtime() < until) {
                SystemClock.sleep(100L)
                instrumentation.waitForIdleSync()
            }
            assertTrue("Service must be absent before resetting simulated power", !protectionServiceRunning())
            assertEquals(AlarmPhase.DISARMED, AlarmStateStore.state.value.phase)
        }

        // Emulator hardware alone does not establish a disposable account.
        // Fail without touching any settings, PIN, session, battery or service
        // if this instrumentation process contains a pre-existing security state.
        assertEquals(SecurityHealth.NO_PIN, runBlocking {
            container.securityRepository.securityHealth.first()
        })
        assertNull(container.sessionStateRepository.read())
        assertEquals(AlarmPhase.DISARMED, AlarmStateStore.state.value.phase)
        assertTrue("No pre-existing protection service", !protectionServiceRunning())
        assertTrue("No existing standby protection", !before.autoArmCharging && !before.adaptiveAutoGuardEnabled)
        assertTrue("No existing biometric configuration", !before.biometricEnabled)
        assertEquals(EventHistoryHealth.READY, container.eventRepository.historyHealth.value)
        assertTrue("No pre-existing event history", container.eventRepository.events.value.isEmpty())

        var simulatedPowerTouched = false
        try {
            // Recreate first-run onboarding; no positive PIN or state seed.
            runBlocking {
                repository.setOnboardingCompleted(false)
                repository.setChargingAutoArm(false)
                repository.setAdaptiveAutoGuardEnabled(false)
                repository.setBiometricEnabled(false)
                repository.setSelectedMode(ProtectionMode.TABLE)
                repository.setCountdown(3)
                repository.setSoundEnabled(charging, false)
                repository.setVibrationEnabled(charging, false)
                repository.setFlashEnabled(charging, false)
                repository.setAlarmVolumePercent(charging, 0)
                repository.setPreAlarmStyle(charging, PreAlarmStyle.SILENT)
                val safe = repository.settings.first().alarmProfile(charging)
                assertTrue(!safe.soundEnabled && !safe.vibrationEnabled && !safe.flashEnabled)
            }

            // This is an Android permission fixture, not evidence that the actual
            // system permission dialog was exercised by a reviewer.
            if (ContextCompat.checkSelfPermission(app, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED) {
                instrumentation.uiAutomation.grantRuntimePermission(
                    app.packageName,
                    Manifest.permission.POST_NOTIFICATIONS
                )
            }
            assertEquals(
                PackageManager.PERMISSION_GRANTED,
                ContextCompat.checkSelfPermission(app, Manifest.permission.POST_NOTIFICATIONS)
            )

            // Charging mode has no motion-sensor prerequisite. Keep USB power
            // connected throughout the test; reset only after service teardown.
            simulatedPowerTouched = true
            shell("dumpsys battery set usb 1")
            val deadline = SystemClock.elapsedRealtime() + 5_000L
            while (!ChargingStateMonitor(app).isPowerConnected() &&
                SystemClock.elapsedRealtime() < deadline) {
                SystemClock.sleep(100L)
            }
            assertTrue("Simulated external power must be connected", ChargingStateMonitor(app).isPowerConnected())

            ActivityScenario.launch(MainActivity::class.java).use {
                repeat(3) { tap(text(R.string.common_continue)) }
                tap(text(R.string.common_start))
                waitForText(text(R.string.home_status_unprotected))
                rule.onNodeWithText(text(R.string.home_status_unprotected)).assertIsDisplayed()

                // Select actual mode via UI; first arm opens the fresh local PIN dialog.
                tap(charging.label, scroll = true)
                val arm = text(R.string.home_manual_arm, charging.label)
                tap(arm, scroll = true)
                waitForText(text(R.string.pin_set_title))
                enterPin(text(R.string.common_pin))
                enterPin(text(R.string.pin_confirm))
                tap(text(R.string.common_save))
                rule.waitUntil(15_000L) {
                    rule.onAllNodesWithText(text(R.string.pin_set_title)).fetchSemanticsNodes().isEmpty()
                }
                assertEquals(SecurityHealth.READY, runBlocking {
                    container.securityRepository.securityHealth.first()
                })

                // The screen collects PIN readiness separately from the repository.
                // Wait for the visible requirement to disappear before retrying arm.
                rule.waitUntil(15_000L) {
                    rule.onAllNodesWithText(text(R.string.pin_required_title)).fetchSemanticsNodes().isEmpty()
                }

                // A fresh countdown is cancelable without re-entering the PIN.
                // Keep the 15-second countdown long enough for a deterministic
                // observed runtime token, not a race against test automation.
                runBlocking { repository.setCountdown(15) }
                tap(arm, scroll = true)
                rule.waitUntil(10_000L) {
                    val current = AlarmStateStore.state.value
                    current.phase == AlarmPhase.ARMING && current.preArmCancellationId != null
                }
                val canceledId = requireNotNull(AlarmStateStore.state.value.preArmCancellationId)
                instrumentation.runOnMainSync {
                    ProtectionForegroundService.cancelPreArm(app, canceledId)
                }
                rule.waitUntil(15_000L) {
                    AlarmStateStore.state.value.phase == AlarmPhase.DISARMED && !protectionServiceRunning()
                }
                assertNull(container.sessionStateRepository.read())
                rule.waitUntil(15_000L) {
                    container.eventRepository.events.value.any { it.type == AlarmEventType.CANCELED }
                }
                waitForText(text(R.string.home_status_unprotected))

                // New activation still requires the ordinary authenticated
                // disarm. Inject only the old synthetic command, bypassing
                // the sender-side optimization to exercise service admission.
                runBlocking { repository.setCountdown(10) }
                tap(arm, scroll = true)
                rule.waitUntil(10_000L) {
                    val current = AlarmStateStore.state.value
                    current.phase == AlarmPhase.ARMING &&
                        current.preArmCancellationId != null &&
                        current.preArmCancellationId != canceledId
                }
                instrumentation.runOnMainSync {
                    app.startService(
                        Intent(app, ProtectionForegroundService::class.java)
                            .setAction("com.riccardopinato.phoneguard.action.CANCEL_PRE_ARM")
                            .putExtra("pre_arm_cancellation_id", canceledId)
                    )
                }
                // Observe actual service state, never inject an armed state.
                rule.waitUntil(25_000L) {
                    AlarmStateStore.state.value.phase == AlarmPhase.ARMED &&
                        AlarmStateStore.state.value.mode == charging
                }
                assertNull(AlarmStateStore.state.value.preArmCancellationId)
                rule.waitUntil(5_000L) {
                    container.sessionStateRepository.read()?.phase == AlarmPhase.ARMED
                }
                val disarm = text(R.string.action_disarm, charging.label.uppercase())
                tap(disarm, scroll = true)
                waitForText(text(R.string.disable_unlock_title))
                enterPin(text(R.string.common_pin))
                tap(text(R.string.disable_unlock_confirm))
                rule.waitUntil(15_000L) {
                    AlarmStateStore.state.value.phase == AlarmPhase.DISARMED
                }
                waitForText(text(R.string.home_status_unprotected))
                assertNull(runBlocking { container.sessionStateRepository.read() })
                // History writes use a separate asynchronous repository scope.
                // Observe both real records before successful route cleanup.
                rule.waitUntil(15_000L) {
                    val types = container.eventRepository.events.value.map { it.type }
                    AlarmEventType.ARMED in types && AlarmEventType.DISARMED in types
                }

                // Discover optional modes without arming them. This is navigation
                // only: accessory, proximity, motion, etc. remain physical-QA gates.
                for (mode in ProtectionMode.entries) {
                    tap(mode.label, scroll = true)
                    rule.waitUntil(10_000L) {
                        runBlocking { repository.settings.first().selectedMode == mode }
                    }
                }
                tap(text(R.string.home_open_auto_guard), scroll = true)
                waitForText(text(R.string.auto_guard_title))
                rule.onNodeWithText(text(R.string.auto_guard_standby_disclaimer)).assertExists()
                rule.onNodeWithText(text(R.string.auto_guard_consent)).assertExists()
                // Do not turn on standby or trigger optional activity recognition.
                tap(text(R.string.common_back))

                tap(text(R.string.nav_profile))
                waitForText(text(R.string.diagnostics_title))
                rule.onNodeWithText(text(R.string.biometric_title)).assertExists()
                tap(text(R.string.protection_check_action), scroll = true)
                waitForText(text(R.string.protection_center_title))
                waitForText(text(R.string.protection_check_notifications))
                rule.onNodeWithText(text(R.string.protection_check_notifications)).assertExists()
                tap(text(R.string.common_back))
                tap(text(R.string.info_privacy), scroll = true)
                waitForText(text(R.string.about_account_title))
                rule.onNodeWithText(text(R.string.about_account_text)).assertExists()
            }
        } finally {
            // If teardown does not complete, leave the simulated power and
            // silent fixture in place instead of risking an armed power alarm.
            // Observe service absence + actual runtime state, never reset it
            // manually as a substitute for onDestroy.
            stopProtectionServiceAndAwaitTeardown()
            try {
                container.sessionStateRepository.clear()
                runBlocking {
                    container.securityRepository.clearPin()
                    repository.setChargingAutoArm(false)
                    repository.setAdaptiveAutoGuardEnabled(false)
                    repository.setBiometricEnabled(false)
                    // The initial history was verified empty; remove only test events.
                    withTimeout(5_000L) { container.eventRepository.clear().join() }
                }
                assertTrue(container.eventRepository.events.value.isEmpty())
                assertEquals(EventHistoryHealth.READY, container.eventRepository.historyHealth.value)
                assertEquals(SecurityHealth.NO_PIN, runBlocking {
                    container.securityRepository.securityHealth.first()
                })
            } finally {
                try {
                    if (simulatedPowerTouched) shell("dumpsys battery reset")
                } finally {
                    runBlocking {
                        repository.setOnboardingCompleted(before.onboardingCompleted)
                        repository.setSelectedMode(before.selectedMode)
                        repository.setCountdown(before.countdownSeconds)
                        repository.setSoundEnabled(charging, beforeProfile.soundEnabled)
                        repository.setVibrationEnabled(charging, beforeProfile.vibrationEnabled)
                        repository.setFlashEnabled(charging, beforeProfile.flashEnabled)
                        repository.setAlarmVolumePercent(charging, beforeProfile.alarmVolumePercent)
                        repository.setPreAlarmStyle(charging, beforeProfile.preAlarmStyle)
                        // No prior PIN existed. Leave biometric and standby
                        // disabled; restoring them could create invalid state.
                    }
                }
            }
        }
    }
}
