package com.monitum.app

import com.monitum.app.domain.WorkflowBatchParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkflowBatchParserTest {

    @Test
    fun parseTasks_supportsArrowsAndMultilineAndPrefixStripping() {
        val raw = """
            1. 签合同 -> 2. 交合同
            3、交代理费 => 4）交发票
            (5) 准备起诉材料 → 立案 ➜ 交诉讼费
            • 后续归档
            - 结案确认
        """.trimIndent()

        val result = WorkflowBatchParser.parseTasks(raw, stripListPrefixes = true)
        assertEquals(
            listOf(
                "签合同",
                "交合同",
                "交代理费",
                "交发票",
                "准备起诉材料",
                "立案",
                "交诉讼费",
                "后续归档",
                "结案确认"
            ),
            result.items
        )
        assertTrue(result.duplicateTitles.isEmpty())
    }

    @Test
    fun parseTasks_preservesPrefixesWhenOptionDisabled() {
        val raw = """
            1. 签合同
            2. 交合同
        """.trimIndent()

        val result = WorkflowBatchParser.parseTasks(raw, stripListPrefixes = false)
        assertEquals(listOf("1. 签合同", "2. 交合同"), result.items)
    }

    @Test
    fun parseTasks_keepsDuplicatesAndReportsThemForWarning() {
        val raw = "准备材料\n立案\n准备材料 → 归档\n立案"
        val result = WorkflowBatchParser.parseTasks(raw, stripListPrefixes = true)

        assertEquals(listOf("准备材料", "立案", "准备材料", "归档", "立案"), result.items)
        assertEquals(setOf("准备材料", "立案"), result.duplicateTitles)
    }

    @Test
    fun parseSubtasks_ignoresBlankEntriesAndSplitsMixedDelimiters() {
        val raw = "\n  1、核对身份证 ->  2、复印委托书 \n   \n->  3. 盖章确认\n"
        val result = WorkflowBatchParser.parseSubtasks(raw, stripListPrefixes = true)

        assertEquals(listOf("核对身份证", "复印委托书", "盖章确认"), result.items)
    }
}
