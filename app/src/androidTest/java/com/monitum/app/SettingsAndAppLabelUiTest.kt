package com.monitum.app

import android.content.Context
import android.content.res.Configuration
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.monitum.app.data.preferences.TerminologyMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class SettingsAndAppLabelUiTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    @Before
    fun resetOnboarding() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Context>() as MonitumApplication
        app.container.database.clearAllTables()
        app.container.userPreferencesRepository.setOnboardingCompleted(false)
        app.container.userPreferencesRepository.setTerminologyMode(TerminologyMode.GENERAL)
    }

    @Test
    fun terminologyOptions_renderHorizontallyWithMatchingDimensions_andToggleSelection() {
        val app = ApplicationProvider.getApplicationContext<Context>() as MonitumApplication
        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.waitUntil(timeoutMillis = 15_000) {
                runCatching {
                    composeRule.onAllNodesWithText("进入 MONITUM").fetchSemanticsNodes().isNotEmpty()
                }.getOrDefault(false)
            }
            composeRule.onNodeWithText("进入 MONITUM").performClick()

            composeRule.waitUntil(timeoutMillis = 10_000) {
                composeRule.onAllNodesWithContentDescription("设置").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithContentDescription("设置").performClick()

            composeRule.waitUntil(timeoutMillis = 10_000) {
                composeRule.onAllNodesWithText("术语与语言").fetchSemanticsNodes().isNotEmpty()
            }

            val generalNode = composeRule.onNodeWithTag("terminology_option_GENERAL").assertIsDisplayed()
            val legalNode = composeRule.onNodeWithTag("terminology_option_LEGAL").assertIsDisplayed()

            val generalBounds = generalNode.fetchSemanticsNode().boundsInRoot
            val legalBounds = legalNode.fetchSemanticsNode().boundsInRoot

            assertTrue("通用 layout must be horizontal, got $generalBounds", generalBounds.width > generalBounds.height * 2f)
            assertTrue("律政 layout must be horizontal, got $legalBounds", legalBounds.width > legalBounds.height * 2f)
            assertTrue(
                "Both categories must match width cleanly (diff=${abs(generalBounds.width - legalBounds.width)})",
                abs(generalBounds.width - legalBounds.width) < 4f
            )
            assertTrue(
                "Both categories should share aligned left edges",
                abs(generalBounds.left - legalBounds.left) < 4f
            )
            assertTrue("律政 must sit below 通用 in consistent rows", legalBounds.top > generalBounds.bottom)

            legalNode.performClick()
            composeRule.waitUntil(timeoutMillis = 5_000) {
                runBlocking {
                    app.container.userPreferencesRepository.preferences.first().terminologyMode == TerminologyMode.LEGAL
                }
            }
            assertEquals(
                TerminologyMode.LEGAL,
                runBlocking { app.container.userPreferencesRepository.preferences.first().terminologyMode }
            )

            generalNode.performClick()
            composeRule.waitUntil(timeoutMillis = 5_000) {
                runBlocking {
                    app.container.userPreferencesRepository.preferences.first().terminologyMode == TerminologyMode.GENERAL
                }
            }
            assertEquals(
                TerminologyMode.GENERAL,
                runBlocking { app.container.userPreferencesRepository.preferences.first().terminologyMode }
            )
        }
    }

    @Test
    fun launcherLabel_isMonitum_andPackageIdPreserved() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("com.monitum.app", context.packageName)
        assertEquals("Monitum", context.getString(R.string.app_name))
        assertEquals(
            "Monitum",
            context.packageManager.getApplicationLabel(context.applicationInfo).toString()
        )

        val zhConfig = Configuration(context.resources.configuration).apply { setLocale(Locale.SIMPLIFIED_CHINESE) }
        assertEquals("Monitum", context.createConfigurationContext(zhConfig).getString(R.string.app_name))

        val enConfig = Configuration(context.resources.configuration).apply { setLocale(Locale.ENGLISH) }
        assertEquals("Monitum", context.createConfigurationContext(enConfig).getString(R.string.app_name))
    }
}
