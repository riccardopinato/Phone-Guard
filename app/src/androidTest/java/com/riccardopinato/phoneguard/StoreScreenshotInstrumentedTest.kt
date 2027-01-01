package com.riccardopinato.phoneguard

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class StoreScreenshotInstrumentedTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val app = inst.targetContext
    private fun show(label: String, scroll: Boolean = false) {
        rule.waitUntil(20_000L) { rule.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
        val node = rule.onNodeWithText(label)
        if (scroll) node.performScrollTo()
        node.assertIsDisplayed()
    }
    private fun tap(label: String, scroll: Boolean = false) {
        rule.waitUntil(20_000L) { rule.onAllNodes(hasText(label) and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        val node = rule.onNode(hasText(label) and hasClickAction())
        if (scroll) node.performScrollTo()
        node.assertIsDisplayed().assertIsEnabled().performClick()
    }
    private fun capture(file: String) {
        rule.waitForIdle()
        inst.waitForIdleSync()
        val state = android.os.ParcelFileDescriptor.AutoCloseInputStream(
            inst.uiAutomation.executeShellCommand("settings get global airplane_mode_on; settings get global wifi_on; cmd wifi status")
        ).bufferedReader().use { it.readText().lineSequence().map { line -> line.trim() }.toList() }
        check(state.getOrNull(0) == "1" && state.getOrNull(1) in setOf("0", "3") && "Wifi is disabled" in state) { "Emulator offline state changed" }
        val root = requireNotNull(inst.uiAutomation.rootInActiveWindow)
        check(root.packageName?.toString() == app.packageName) { "Unexpected foreground window" }
        val nodes = java.util.ArrayDeque<android.view.accessibility.AccessibilityNodeInfo>()
        nodes.add(root)
        val forbidden = Regex("^(Conferma PIN|Autorizza notifiche|Salvataggio non confermato|Sessione non avviata|Test Ad|Test ad|AdChoices|Privacy choices|Consent required|Manage your privacy preferences|Le tue scelte sulla privacy|Lettura dello storico…|Lettura dello storico in corso…)$", RegexOption.IGNORE_CASE)
        val emailPattern = Regex("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")
        var count = 0
        while (nodes.isNotEmpty()) {
            check(++count <= 2048) { "Accessibility tree too large" }
            val node = nodes.removeFirst()
            val label = node.text?.toString().orEmpty().trim()
            val desc = node.contentDescription?.toString().orEmpty().trim()
            check(!node.isPassword && node.className?.toString() != "android.webkit.WebView") { "Unexpected secure or web overlay" }
            check(!forbidden.matches(label) && !forbidden.matches(desc)) { "Unexpected dialog or ad state" }
            check(!emailPattern.containsMatchIn(label) && !emailPattern.containsMatchIn(desc)) { "Unexpected address" }
            check(!label.startsWith("Storico non disponibile") && !label.startsWith("Storico non aggiornato") && !label.startsWith("Aggiornamento storico")) { "History not current" }
            for (i in 0 until node.childCount) node.getChild(i)?.let { nodes.add(it) }
        }
        val bitmap = requireNotNull(inst.uiAutomation.takeScreenshot())
        try {
            check(bitmap.width == 1080 && bitmap.height == 1920)
            val dir = File(app.filesDir, "store-screens")
            check(dir.exists() || dir.mkdirs())
            File(dir, "$file.png").outputStream().use { out ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out))
            }
        } finally { bitmap.recycle() }
    }
    private fun emulatorOnly() {
        check(Build.HARDWARE.contains("ranchu") || Build.HARDWARE.contains("goldfish"))
        check(!File(app.filesDir, "store-screens").exists())
    }

    @Test fun captureActualScreens() {
        emulatorOnly()
        fun txt(id: Int) = app.getString(id)
        check(txt(R.string.common_continue) == "CONTINUA")
        ActivityScenario.launch(MainActivity::class.java).use {
            show(txt(R.string.onboarding_1_title))
            capture("01-onboarding")
            repeat(3) { tap(txt(R.string.common_continue)) }
            tap(txt(R.string.common_start))
            show(txt(R.string.home_status_unprotected))
            capture("02-home")
            tap(txt(R.string.home_open_auto_guard), scroll = true)
            show(txt(R.string.auto_guard_title))
            capture("03-auto-guard")
            tap(txt(R.string.common_back))
            tap(txt(R.string.nav_profile))
            show(txt(R.string.diagnostics_title), scroll = true)
            capture("04-profile")
            tap(txt(R.string.protection_check_action), scroll = true)
            show(txt(R.string.protection_center_title))
            capture("05-protection-check")
            tap(txt(R.string.common_back))
            tap(txt(R.string.info_privacy), scroll = true)
            show(txt(R.string.about_title), scroll = true)
            rule.onNodeWithText(txt(R.string.about_account_title)).assertExists()
            capture("06-privacy")
        }
    }
}
