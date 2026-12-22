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
