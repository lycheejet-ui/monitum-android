package com.monitum.app

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.monitum.app.data.preferences.ColorThemePalette
import com.monitum.app.data.preferences.ThemeMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MultiThemeSystemUiTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    @Before
    fun resetState() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Context>() as MonitumApplication
        app.container.userPreferencesRepository.setAppLockEnabled(false)
        app.container.userPreferencesRepository.setOnboardingCompleted(true)
        app.container.userPreferencesRepository.setColorTheme(ColorThemePalette.SAGE_FOCUS, notifyBackup = false)
        app.container.userPreferencesRepository.setThemeMode(ThemeMode.LIGHT, notifyBackup = false)
        app.container.userPreferencesRepository.setUseDynamicColor(true, notifyBackup = false)
    }

    @Test
    fun colorThemePreview_cancelDoesNotSave_applyPersistsAcrossRecreationAndDisablesDynamicColor() {
        val app = ApplicationProvider.getApplicationContext<Context>() as MonitumApplication

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            composeRule.waitUntil(timeoutMillis = 15_000) {
                composeRule.onAllNodesWithContentDescription("设置").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithContentDescription("设置").performClick()

            composeRule.waitUntil(timeoutMillis = 10_000) {
                composeRule.onAllNodesWithText("配色主题").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("settings_color_theme_item").performClick()

            composeRule.waitUntil(timeoutMillis = 10_000) {
                composeRule.onAllNodesWithText("实时工作区预览").fetchSemanticsNodes().isNotEmpty()
            }

            // 1. Preview Mist Slate + Dark Mode preview, then tap Cancel -> saved preferences must NOT change
            composeRule.onNodeWithTag("theme_preview_mode_dark").performClick()
            composeRule.onNodeWithTag("theme_card_MIST_SLATE").performScrollTo().performClick()
            composeRule.onNodeWithTag("theme_cancel_button").performClick()

            val afterCancel = runBlocking { app.container.userPreferencesRepository.preferences.first() }
            assertEquals(ColorThemePalette.SAGE_FOCUS, afterCancel.colorTheme)
            assertEquals(ThemeMode.LIGHT, afterCancel.themeMode)

            // 2. Re-enter, select Mineral Stone, and tap Apply -> persists AND turns off useDynamicColor
            composeRule.waitUntil(timeoutMillis = 10_000) {
                composeRule.onAllNodesWithText("配色主题").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("settings_color_theme_item").performClick()
            composeRule.waitUntil(timeoutMillis = 10_000) {
                composeRule.onAllNodesWithText("实时工作区预览").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("theme_card_MINERAL_STONE").performScrollTo().performClick()
            composeRule.onNodeWithTag("theme_apply_button").performClick()

            composeRule.waitUntil(timeoutMillis = 5_000) {
                runBlocking {
                    val p = app.container.userPreferencesRepository.preferences.first()
                    p.colorTheme == ColorThemePalette.MINERAL_STONE && !p.useDynamicColor
                }
            }

            val afterApply = runBlocking { app.container.userPreferencesRepository.preferences.first() }
            assertEquals(ColorThemePalette.MINERAL_STONE, afterApply.colorTheme)
            assertFalse(afterApply.useDynamicColor)
            assertEquals(ThemeMode.LIGHT, afterApply.themeMode)

            // 3. Recreate activity -> chosen theme stays intact
            scenario.recreate()
            composeRule.waitUntil(timeoutMillis = 10_000) {
                composeRule.onAllNodesWithText("配色主题").fetchSemanticsNodes().isNotEmpty() ||
                    composeRule.onAllNodesWithContentDescription("设置").fetchSemanticsNodes().isNotEmpty()
            }
            val afterRecreate = runBlocking { app.container.userPreferencesRepository.preferences.first() }
            assertEquals(ColorThemePalette.MINERAL_STONE, afterRecreate.colorTheme)
        }
    }
}
