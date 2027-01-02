package com.riccardopinato.phoneguard

import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.riccardopinato.phoneguard.ui.screens.OnboardingScreen
import com.riccardopinato.phoneguard.ui.theme.PhoneGuardTheme
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OnboardingLayoutInstrumentedTest {
    @get:Rule val rule = createComposeRule()

    private val italianContext by lazy {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        target.createConfigurationContext(
            Configuration(target.resources.configuration).apply {
                setLocale(Locale.ITALIAN)
            }
        )
    }

    private fun text(id: Int) = italianContext.getString(id)

    private fun mount(completions: AtomicInteger) {
        rule.setContent {
            val original = LocalContext.current
            val configuration = remember {
                Configuration(original.resources.configuration).apply {
                    setLocale(Locale.ITALIAN)
                    fontScale = 2f
                }
            }
            val localized = remember(configuration) {
                original.createConfigurationContext(configuration)
            }
            val deviceDensity = LocalDensity.current.density
            CompositionLocalProvider(
                LocalContext provides localized,
                LocalConfiguration provides configuration,
                LocalDensity provides Density(deviceDensity, 2f)
            ) {
                PhoneGuardTheme(dynamicColor = false) {
                    Box(Modifier.requiredSize(280.dp, 300.dp)) {
                        OnboardingScreen(onCompleted = { completions.incrementAndGet() })
                    }
                }
            }
        }
    }

    @Test
    fun allItalianPagesAndActionsRemainReachableInShortLargeFontViewport() {
        val completions = AtomicInteger()
        mount(completions)
        assertEquals("CONTINUA", text(R.string.common_continue))
        assertEquals("Salta", text(R.string.common_skip))
        assertEquals("INIZIA", text(R.string.common_start))
        val titles = listOf(
            R.string.onboarding_1_title,
            R.string.onboarding_2_title,
            R.string.onboarding_3_title,
            R.string.onboarding_4_title
        )
        titles.forEachIndexed { index, id ->
            rule.onNodeWithText(text(id)).performScrollTo().assertIsDisplayed()
            val action = if (index == titles.lastIndex) R.string.common_start
                else R.string.common_continue
            if (index < titles.lastIndex) {
                rule.onNodeWithText(text(R.string.common_skip))
                    .performScrollTo().assertIsDisplayed()
            }
            rule.onNodeWithText(text(action)).performScrollTo().assertIsDisplayed().performClick()
            rule.runOnIdle {
                assertEquals(if (index == titles.lastIndex) 1 else 0, completions.get())
            }
        }
    }

    @Test
    fun skipRemainsReachableInShortLargeFontViewport() {
        val completions = AtomicInteger()
        mount(completions)
        rule.onNodeWithText(text(R.string.onboarding_1_title))
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(text(R.string.common_skip))
            .performScrollTo().assertIsDisplayed().performClick()
        rule.runOnIdle { assertEquals(1, completions.get()) }
    }
}
