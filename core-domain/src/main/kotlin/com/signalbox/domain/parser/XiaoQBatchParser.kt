package com.signalbox.domain.parser

import com.signalbox.domain.model.SignalItem
import com.signalbox.domain.model.SignalSource
import com.signalbox.domain.model.SignalType
import com.signalbox.domain.model.SubmissionInfo
import java.time.LocalDateTime
import java.util.UUID

/**
 * 解析从 QQ「小Q」复制回剪贴板的结构化汇总文本：
 * 协议格式：事项｜截止时间｜提交方式｜命名格式
 */
class XiaoQBatchParser {

    private val listPrefixRegex = Regex("""^\s*(\d+[.、)）]\s*|[-*•·]\s*)""")
    private val emptyPlaceholders = setOf("无", "暂无", "未说明", "无要求", "待定", "待通知", "-", "--", "none", "n/a")

    fun isLikelyXiaoQOutput(clipboardText: String): Boolean {
        if (clipboardText.isBlank()) return false
        if (!clipboardText.contains("｜") && !clipboardText.contains("|")) return false

        val lines = clipboardText.lines()
            .map { listPrefixRegex.replace(it.trim(), "").trim() }
            .filter { it.isNotBlank() && !isMarkdownSeparatorRow(it) && (it.contains("｜") || it.contains("|")) }

        for (line in lines) {
            val parts = splitColumns(line)
            if (parts.size < 3 || parts[0].isBlank()) continue

            if (isHeaderRow(parts[0], parts[1])) return true

            val rawDeadline = parts[1]
            if (parts[0].lowercase() !in emptyPlaceholders &&
                (rawDeadline.lowercase() in emptyPlaceholders || ChineseDateTimeParser.parse(rawDeadline) != null)
            ) {
                return true
            }
        }
        return false
    }

    fun parse(
        clipboardText: String,
        referenceTime: LocalDateTime = LocalDateTime.now(),
        courseOrGroupHint: String = ""
    ): List<SignalItem> {
        if (clipboardText.isBlank()) return emptyList()

        val results = mutableListOf<SignalItem>()
        for (rawLine in clipboardText.lines()) {
            val cleanedLine = listPrefixRegex.replace(rawLine.trim(), "").trim()
            if (cleanedLine.isBlank()) continue
            if (isMarkdownSeparatorRow(cleanedLine)) continue

            val parts = splitColumns(cleanedLine)
            if (parts.size < 2) continue

            val rawTitle = parts[0].trim()
            if (isHeaderRow(rawTitle, parts.getOrNull(1).orEmpty())) continue
            if (rawTitle.lowercase() in emptyPlaceholders) continue

            val rawDeadline = parts.getOrNull(1)?.trim().orEmpty()
            val rawSubmission = parts.getOrNull(2)?.trim().orEmpty()
            val rawNaming = parts.getOrNull(3)?.trim().orEmpty()

            val parsedDeadline = if (rawDeadline.lowercase() !in emptyPlaceholders) {
                ChineseDateTimeParser.parse(rawDeadline, referenceTime)
            } else {
                null
            }

            val inferredCourse = courseOrGroupHint.ifBlank { inferCourseFromTitle(rawTitle) }
            val normalizedCourse = TextNormalizer.normalizeCourseOrGroup(inferredCourse)
            val normalizedTitle = TextNormalizer.normalizeTitle(rawTitle)
            val type = SignalTextParser.inferSignalType(rawTitle)

            val submissionMethod = rawSubmission.takeUnless { it.isBlank() || it.lowercase() in emptyPlaceholders }
            val namingTemplate = rawNaming.takeUnless { it.isBlank() || it.lowercase() in emptyPlaceholders }

            val item = SignalItem(
                id = "xq-${UUID.randomUUID().toString().take(8)}",
                title = rawTitle,
                normalizedTitle = normalizedTitle,
                courseOrGroup = inferredCourse,
                normalizedCourse = normalizedCourse,
                type = type,
                primarySource = SignalSource.QQ_XIAOQ,
                sources = setOf(SignalSource.QQ_XIAOQ),
                deadline = parsedDeadline?.dateTime,
                deadlineText = rawDeadline.takeUnless { it.isBlank() || it.lowercase() in emptyPlaceholders },
                rawContent = rawLine.trim(),
                summary = buildSummary(rawTitle, rawDeadline, submissionMethod, namingTemplate),
                submissionInfo = SubmissionInfo(
                    method = submissionMethod,
                    target = extractEmail(rawSubmission),
                    namingTemplate = namingTemplate
                ),
                fingerprint = TextNormalizer.buildFingerprint(normalizedTitle, normalizedCourse, parsedDeadline?.dateTime),
                createdAt = referenceTime,
                updatedAt = referenceTime
            )
            results.add(item)
        }
        return results
    }

    private fun splitColumns(line: String): List<String> {
        val trimmed = line.trim().removePrefix("|").removeSuffix("|").removePrefix("｜").removeSuffix("｜")
        return trimmed.split('｜', '|').map { it.trim() }
    }

    private fun isHeaderRow(col0: String, col1: String): Boolean {
        return (col0 == "事项" || col0 == "任务" || col0 == "内容") &&
            (col1.contains("截止") || col1.contains("时间"))
    }

    private fun isMarkdownSeparatorRow(line: String): Boolean {
        val stripped = line.replace("|", "").replace("｜", "").replace("-", "").replace(":", "").trim()
        return stripped.isEmpty()
    }

    private fun inferCourseFromTitle(title: String): String {
        val bracketMatch = bracketCourseRegex.find(title)
        if (bracketMatch != null) return bracketMatch.groupValues[1].trim()

        val prefixMatch = titleCoursePrefixRegex.find(title)
        return prefixMatch?.groupValues?.getOrNull(1)?.trim().orEmpty()
    }

    private fun extractEmail(text: String): String? {
        return emailRegex.find(text)?.value
    }

    companion object {
        private val bracketCourseRegex = Regex("""^[【\[]([^】\]]{2,16})[】\]]""")
        private val titleCoursePrefixRegex = Regex("""^([\u4e00-\u9fa5A-Za-z0-9]{2,10}?)(第?[一二三四五六七八九十\d]+[次章讲节]?|期中|期末)?(实验|作业|测验|考试|报告|论文)""")
        private val emailRegex = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")
    }

    private fun buildSummary(
        title: String,
        deadline: String,
        method: String?,
        naming: String?
    ): String {
        val pieces = mutableListOf(title)
        if (deadline.isNotBlank() && deadline.lowercase() !in emptyPlaceholders) pieces.add("截止:$deadline")
        if (!method.isNullOrBlank()) pieces.add("提交:$method")
        if (!naming.isNullOrBlank()) pieces.add("命名:$naming")
        return pieces.joinToString(" · ")
    }
}
