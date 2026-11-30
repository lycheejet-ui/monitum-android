package com.monitum.app.domain

data class BatchParseResult(
    val items: List<String>,
    val duplicateTitles: Set<String>
)

/**
 * Pure parser for multiline and arrow-separated workflow steps / subtask drafts.
 * - Splits by line breaks and common arrow tokens (`→`, `->`, `=>`, `➔`, `➜`).
 * - Optionally strips leading numbering prefixes (`1.`, `1、`, `(1)`, `- `, etc.).
 * - Never discards duplicate titles silently; collects duplicates into [BatchParseResult.duplicateTitles]
 *   for UI warning while preserving user intent and exact ordering.
 */
object WorkflowBatchParser {

    private val arrowSplitter = Regex("""\s*(?:→|->|=>|➔|➜)\s*""")
    private val prefixRegex = Regex("""^\s*(?:\d+\s*[.、)\）]\s*|[-•·*]\s+|\(\d+\)\s*|（\d+）\s*)""")

    fun parseTasks(rawInput: String, stripListPrefixes: Boolean = true): BatchParseResult {
        if (rawInput.isBlank()) {
            return BatchParseResult(emptyList(), emptySet())
        }

        val parsed = mutableListOf<String>()
        rawInput.lineSequence().forEach { rawLine ->
            val trimmedLine = rawLine.trim()
            if (trimmedLine.isEmpty()) return@forEach

            val segments = if (arrowSplitter.containsMatchIn(trimmedLine)) {
                trimmedLine.split(arrowSplitter)
            } else {
                listOf(trimmedLine)
            }

            segments.forEach { rawSegment ->
                var item = rawSegment.trim()
                if (item.isEmpty()) return@forEach
                if (stripListPrefixes) {
                    val stripped = item.replaceFirst(prefixRegex, "").trim()
                    if (stripped.isNotEmpty()) {
                        item = stripped
                    }
                }
                if (item.isNotEmpty()) {
                    parsed += item
                }
            }
        }

        val seenLower = HashSet<String>()
        val duplicates = LinkedHashSet<String>()
        parsed.forEach { title ->
            val key = title.lowercase()
            if (!seenLower.add(key)) {
                duplicates += title
            }
        }

        return BatchParseResult(
            items = parsed,
            duplicateTitles = duplicates
        )
    }

    fun parseSubtasks(rawInput: String, stripListPrefixes: Boolean = true): BatchParseResult =
        parseTasks(rawInput, stripListPrefixes)
}
