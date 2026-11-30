package com.monitum.app.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import com.monitum.app.data.preferences.TerminologyMode

@Immutable
data class Terminology(
    val mode: TerminologyMode,
    val group: String,
    val list: String,
    val task: String,
    val subtask: String,
    val createGroup: String,
    val createList: String,
    val createTask: String,
    val createSubtask: String,
    val moveList: String,
    val emptyGroupHint: String,
    val emptyListHint: String
)

val GeneralChineseTerminology = Terminology(
    mode = TerminologyMode.GENERAL,
    group = "分组",
    list = "清单",
    task = "任务",
    subtask = "子任务",
    createGroup = "新建分组",
    createList = "新建清单",
    createTask = "新建任务",
    createSubtask = "添加子任务",
    moveList = "移动清单到分组",
    emptyGroupHint = "暂无清单，点击右下角快速新建",
    emptyListHint = "暂无任务，点击下方快速添加"
)

val LegalChineseTerminology = Terminology(
    mode = TerminologyMode.LEGAL,
    group = "阶段",
    list = "案件",
    task = "任务",
    subtask = "步骤",
    createGroup = "新建阶段",
    createList = "新建案件",
    createTask = "新建任务",
    createSubtask = "添加步骤",
    moveList = "案件流转到阶段",
    emptyGroupHint = "当前阶段暂无案件，点击右下角快速新建",
    emptyListHint = "该案件暂无任务，点击下方快速添加"
)

val GeneralEnglishTerminology = Terminology(
    mode = TerminologyMode.GENERAL,
    group = "Group",
    list = "List",
    task = "Task",
    subtask = "Subtask",
    createGroup = "New Group",
    createList = "New List",
    createTask = "New Task",
    createSubtask = "Add Subtask",
    moveList = "Move List to Group",
    emptyGroupHint = "No lists yet. Tap + to create one.",
    emptyListHint = "No tasks yet. Add one below."
)

val LegalEnglishTerminology = Terminology(
    mode = TerminologyMode.LEGAL,
    group = "Stage",
    list = "Case",
    task = "Task",
    subtask = "Step",
    createGroup = "New Stage",
    createList = "New Case",
    createTask = "New Task",
    createSubtask = "Add Step",
    moveList = "Move Case to Stage",
    emptyGroupHint = "No cases in this stage yet.",
    emptyListHint = "No tasks in this case yet."
)

fun resolveTerminology(mode: TerminologyMode, isEnglish: Boolean): Terminology =
    when {
        isEnglish && mode == TerminologyMode.LEGAL -> LegalEnglishTerminology
        isEnglish -> GeneralEnglishTerminology
        mode == TerminologyMode.LEGAL -> LegalChineseTerminology
        else -> GeneralChineseTerminology
    }

val LocalTerminology = staticCompositionLocalOf { GeneralChineseTerminology }
