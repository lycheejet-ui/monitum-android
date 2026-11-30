package com.monitum.app

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkflowTemplateUiTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    @Before
    fun resetState() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Context>() as MonitumApplication
        app.container.userPreferencesRepository.setAppLockEnabled(false)
        app.container.userPreferencesRepository.setOnboardingCompleted(true)
        if (app.container.database.groupDao().getAllGroupsSync().none { !it.isSystem }) {
            app.container.repository.createGroup("UI测试分组")
        }
        // Clear any leftover templates with the test name from prior runs
        app.container.database.workflowTemplateDao().getAllTemplatesSync()
            .filter { it.name == "UI测试标准流程" || it.name.contains("保存为模板案") }
            .forEach { app.container.repository.deleteWorkflowTemplate(it.id) }
    }

    @Test
    fun templateLibrary_createBatchTemplate_applyToNewCase_andSaveListAsTemplate() {
        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.waitUntil(timeoutMillis = 15_000) {
                composeRule.onAllNodesWithTag("workspace_templates_btn").fetchSemanticsNodes().isNotEmpty()
            }

            // 1. Open Template Library from Workspace TopAppBar
            composeRule.onNodeWithTag("workspace_templates_btn").performClick()
            composeRule.waitUntil(timeoutMillis = 10_000) {
                composeRule.onAllNodesWithText("流程模板库").fetchSemanticsNodes().isNotEmpty()
            }

            // 2. Create new template with batch "→" arrow syntax
            composeRule.onNodeWithTag("templates_fab_add").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000) {
                composeRule.onAllNodesWithTag("new_template_name_input").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("new_template_name_input").performTextInput("UI测试标准流程")
            composeRule.onNodeWithTag("new_template_batch_input").performTextInput("接洽签合同 → 立案准备 → 交诉讼费")
            composeRule.onNodeWithTag("new_template_confirm_btn").performClick()

            // 3. Lands on WorkflowTemplateDetailScreen showing parsed steps
            composeRule.waitUntil(timeoutMillis = 10_000) {
                composeRule.onAllNodesWithText("接洽签合同").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("立案准备").assertIsDisplayed()
            composeRule.onNodeWithText("交诉讼费").assertIsDisplayed()

            // 4. Apply template to generate a new case
            composeRule.onNodeWithTag("template_detail_apply_btn").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000) {
                composeRule.onAllNodesWithTag("create_case_title_input").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("create_case_title_input").performTextInput("保存为模板案")
            Espresso.closeSoftKeyboard()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("create_case_submit_btn").assertIsEnabled().performClick()

            // 5. Verify new case opens in ListScreen with generated tasks
            composeRule.waitUntil(timeoutMillis = 10_000) {
                composeRule.onAllNodesWithText("保存为模板案").fetchSemanticsNodes().isNotEmpty() &&
                    composeRule.onAllNodesWithTag("list_more_menu_btn").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("接洽签合同").assertIsDisplayed()

            // 6. Save active case as template from ListScreen MoreVert menu
            composeRule.onNodeWithTag("list_more_menu_btn").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000) {
                composeRule.onAllNodesWithTag("list_menu_save_as_template").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("list_menu_save_as_template").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000) {
                composeRule.onAllNodesWithTag("save_template_confirm_btn").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("save_template_confirm_btn").performClick()

            // 7. Lands on newly saved template detail screen
            composeRule.waitUntil(timeoutMillis = 10_000) {
                composeRule.onAllNodesWithText("保存为模板案 - 流程模板").fetchSemanticsNodes().isNotEmpty()
            }
            val app = ApplicationProvider.getApplicationContext<Context>() as MonitumApplication
            runBlocking {
                val templates = app.container.database.workflowTemplateDao().getAllTemplatesSync()
                assertTrue(templates.any { it.name == "保存为模板案 - 流程模板" })
            }
        }
    }
}
