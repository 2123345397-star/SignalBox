package com.signalbox.domain.service

data class StudySolutionCard(
    val answer: String = "",
    val knowledgePoint: String = "",
    val approach: String = "",
    val steps: String = "",
    val rawFallback: String = ""
) {
    val isStructured: Boolean
        get() = answer.isNotBlank() || knowledgePoint.isNotBlank() || approach.isNotBlank() || steps.isNotBlank()
}

/**
 * 将 glm-4-flash 返回的四段标签解析为「参考答案 / 知识点 / 解题思路 / 分步解析」卡片结构。
 */
object StudySolutionParser {

    private val sectionHeaderRegex = Regex("""【(参考答案|答案|知识点|解题思路|分步解析|解析)】""")
    private val numberedQuestionStartRegex = Regex("""^(?:第\s*\d+\s*题|\d{1,3}\s*[.、．)）])""")
    private val compactAnswerLineRegex = Regex("""^第\s*(\d+)\s*题\s*[｜|:：]\s*(.+)$""")
    const val BATCH_SEPARATOR = "\n\n---\n\n"

    /**
     * 解析极速模式返回的 `第7题｜B` 紧凑答案行，按原题号保留，供卡片网格快速核对。
     */
    fun parseCompactAnswers(rawText: String): List<Pair<String, String>> {
        val lines = rawText.replace("\r\n", "\n").replace('\r', '\n')
            .lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (lines.isEmpty()) return emptyList()
        val items = mutableListOf<Pair<String, String>>()
        for (line in lines) {
            val match = compactAnswerLineRegex.matchEntire(line) ?: return emptyList()
            val number = match.groupValues[1]
            val answer = match.groupValues[2].trim()
            if (answer.isNotBlank()) {
                items.add(number to answer)
            }
        }
        return items
    }

    /**
     * 将单页抓取或用户粘贴的多题文本切分为独立题块，保留每题自带的原题号。
     */
    fun splitRawTextIntoQuestionBlocks(rawText: String): List<String> {
        val cleaned = rawText.replace("\r\n", "\n").replace('\r', '\n').trim()
        if (cleaned.isBlank()) return emptyList()
        if (cleaned.contains(BATCH_SEPARATOR)) {
            return cleaned.split(BATCH_SEPARATOR).map { it.trim() }.filter { it.length >= 4 }
        }
        val lines = cleaned.lines()
        val blocks = mutableListOf<String>()
        val current = StringBuilder()
        var startedNumbered = false
        for (line in lines) {
            val trimmed = line.trim()
            val isNewQuestion = trimmed.isNotEmpty() && numberedQuestionStartRegex.containsMatchIn(trimmed)
            if (isNewQuestion && current.isNotBlank() && startedNumbered) {
                blocks.add(current.toString().trim())
                current.setLength(0)
            }
            if (isNewQuestion) {
                startedNumbered = true
            }
            if (trimmed.isNotEmpty() || current.isNotEmpty()) {
                if (current.isNotEmpty()) current.append('\n')
                current.append(line.trimEnd())
            }
        }
        if (current.isNotBlank()) {
            blocks.add(current.toString().trim())
        }
        return if (blocks.size >= 2) blocks.filter { it.length >= 4 } else listOf(cleaned)
    }

    /**
     * 按题数与字符上限对当前页题块分批，避免单次模型调用超时或截断。
     */
    fun splitQuestionBatches(
        blocks: List<String>,
        maxQuestionsPerBatch: Int = 5,
        maxBatchChars: Int = 3000
    ): List<List<String>> {
        val valid = blocks.map { it.trim() }.filter { it.length >= 4 }
        if (valid.isEmpty()) return emptyList()
        val sepLen = BATCH_SEPARATOR.length
        val batches = mutableListOf<List<String>>()
        var current = mutableListOf<String>()
        var currentLen = 0

        for (block in valid) {
            val trimmedBlock = if (block.length > maxBatchChars) block.take(maxBatchChars).trimEnd() else block
            val projected = if (current.isEmpty()) trimmedBlock.length else currentLen + sepLen + trimmedBlock.length
            if (current.isNotEmpty() && (current.size >= maxQuestionsPerBatch || projected > maxBatchChars)) {
                batches.add(current)
                current = mutableListOf()
                currentLen = 0
            }
            current.add(trimmedBlock)
            currentLen = if (current.size == 1) trimmedBlock.length else currentLen + sepLen + trimmedBlock.length
        }
        if (current.isNotEmpty()) {
            batches.add(current)
        }
        return batches
    }

    fun parse(rawText: String): StudySolutionCard {
        val cleaned = rawText.trim()
        if (cleaned.isBlank()) return StudySolutionCard()

        val matches = sectionHeaderRegex.findAll(cleaned).toList()
        if (matches.isEmpty()) {
            return StudySolutionCard(rawFallback = cleaned)
        }
        // 多题输出（含多个【参考答案】）保留原编号排版，避免跨题拼接混淆
        val answerTagCount = matches.count { it.groupValues[1] == "参考答案" || it.groupValues[1] == "答案" }
        if (answerTagCount >= 2) {
            return StudySolutionCard(rawFallback = cleaned)
        }

        var answer = ""
        var knowledge = ""
        var approach = ""
        var steps = ""

        for (i in matches.indices) {
            val tag = matches[i].groupValues[1]
            val contentStart = matches[i].range.last + 1
            val contentEnd = if (i + 1 < matches.size) matches[i + 1].range.first else cleaned.length
            val value = cleaned.substring(contentStart, contentEnd).trim().trimStart(':', '：').trim()
            if (value.isBlank()) continue
            when (tag) {
                "参考答案", "答案" -> answer = if (answer.isBlank()) value else "$answer\n$value"
                "知识点" -> knowledge = if (knowledge.isBlank()) value else "$knowledge\n$value"
                "解题思路" -> approach = if (approach.isBlank()) value else "$approach\n$value"
                "分步解析", "解析" -> steps = if (steps.isBlank()) value else "$steps\n$value"
            }
        }

        return StudySolutionCard(
            answer = answer,
            knowledgePoint = knowledge,
            approach = approach,
            steps = steps,
            rawFallback = if (answer.isBlank() && knowledge.isBlank() && approach.isBlank() && steps.isBlank()) {
                cleaned
            } else {
                ""
            }
        )
    }
}
