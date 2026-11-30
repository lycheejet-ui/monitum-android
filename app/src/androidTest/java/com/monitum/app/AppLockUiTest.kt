package com.monitum.app

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.monitum.app.data.preferences.UserPreferences
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppLockUiTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    @Before
    fun setupLockedApp() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Context>() as MonitumApplication
        app.container.database.clearAllTables()
        app.container.userPreferencesRepository.setOnboardingCompleted(true)
        val group = app.container.repository.createGroup("绝密合规律政组")
        val list = app.container.repository.createList(group.id, "绝密并购案件清单")
        app.container.repository.createTask(list.id, "绝对不可在锁屏泄露的任务标题")

        app.container.userPreferencesRepository.setAppLockEnabled(true)
        app.container.userPreferencesRepository.setAppLockOnColdStart(true)
        app.container.appLockManager.lockNow(resetUnlockedInSession = true)
    }

    @After
    fun cleanup() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Context>() as MonitumApplication
        app.container.userPreferencesRepository.setAppLockEnabled(false)
        app.container.appLockManager.onPreferencesUpdated(
            UserPreferences(hasCompletedOnboarding = true, appLockEnabled = false)
        )
    }

    @Test
    fun whenLocked_privateTaskAndGroupContentAreNotMounted_andUnlockRevealsWorkspace() {
        val app = ApplicationProvider.getApplicationContext<Context>() as MonitumApplication
        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.waitUntil(timeoutMillis = 15_000) {
                composeRule.onAllNodesWithTag("app_lock_overlay").fetchSemanticsNodes().isNotEmpty()
            }

            composeRule.onNodeWithTag("app_lock_overlay").assertIsDisplayed()
            composeRule.onNodeWithTag("app_lock_unlock_button").assertIsDisplayed()

            // Private content MUST NOT leak into semantics while locked
            assertTrue(composeRule.onAllNodesWithText("绝密合规律政组").fetchSemanticsNodes().isEmpty())
            assertTrue(composeRule.onAllNodesWithText("绝密并购案件清单").fetchSemanticsNodes().isEmpty())
            assertTrue(composeRule.onAllNodesWithText("绝对不可在锁屏泄露的任务标题").fetchSemanticsNodes().isEmpty())

            // Simulate system BiometricPrompt callback succeeding
            app.container.appLockManager.onUnlockSucceeded()

            composeRule.waitUntil(timeoutMillis = 10_000) {
                composeRule.onAllNodesWithTag("app_lock_overlay").fetchSemanticsNodes().isEmpty() &&
                    composeRule.onAllNodesWithText("绝密合规律政组").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("绝密合规律政组").assertIsDisplayed()
        }
    }
}
