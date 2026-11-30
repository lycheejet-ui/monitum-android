package com.monitum.app

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MonitumNavigationUiTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    @Before
    fun resetAppState() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Context>() as MonitumApplication
        app.container.database.clearAllTables()
        app.container.userPreferencesRepository.setOnboardingCompleted(false)
    }

    @Test
    fun onboardingAndFourLevelDrillDown_worksEndToEnd() {
        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.waitUntil(timeoutMillis = 15_000) {
                runCatching {
                    composeRule.onAllNodesWithText("进入 MONITUM").fetchSemanticsNodes().isNotEmpty()
                }.getOrDefault(false)
            }
            composeRule.onNodeWithText("进入 MONITUM").performClick()

            composeRule.waitUntil(timeoutMillis = 10_000) {
                composeRule.onAllNodesWithText("待排期").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("待排期").performClick()

            composeRule.waitUntil(timeoutMillis = 10_000) {
                composeRule.onAllNodesWithText("张某诉李某合同纠纷").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("张某诉李某合同纠纷").performClick()

            composeRule.waitUntil(timeoutMillis = 10_000) {
                composeRule.onAllNodesWithText("准备起诉材料").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("准备起诉材料").performClick()

            composeRule.waitUntil(timeoutMillis = 10_000) {
                composeRule.onAllNodes(hasTestTag("task_detail_list")).fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("task_detail_list")
                .performScrollToNode(hasText("收集合同"))
            composeRule.onNodeWithText("收集合同").assertIsDisplayed()

            composeRule.onNodeWithTag("task_detail_list")
                .performScrollToNode(hasTestTag("subtask_input"))
            composeRule.onNodeWithTag("subtask_input").performTextInput("复核诉讼费清单")
            composeRule.onNodeWithTag("subtask_add_button").performClick()

            composeRule.onNodeWithTag("task_detail_list")
                .performScrollToNode(hasText("复核诉讼费清单"))
            composeRule.onNodeWithText("复核诉讼费清单").assertIsDisplayed()
        }
    }
}
