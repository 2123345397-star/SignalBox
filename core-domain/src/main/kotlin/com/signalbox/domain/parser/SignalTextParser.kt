package com.signalbox.domain.parser

import com.signalbox.domain.model.NotificationPayload
import com.signalbox.domain.model.SignalItem
import com.signalbox.domain.model.SignalSource
import com.signalbox.domain.model.SignalType
import com.signalbox.domain.model.SubmissionInfo
import java.time.LocalDateTime
import java.util.UUID

/**
 * 通用群通知 / 粘贴文本 / 状态栏通知 解析为 SignalItem。
 */
class SignalTextParser(
    private val notificationExtractor: NotificationTextExtractor = NotificationTextExtractor()
) {

    companion object {
        private val emailRegex = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")
        private val namingRegex = Regex("""(?:命名(?:格式|要求)?|文件名(?:格式)?|格式为|按)\s*[:：]?\s*[“"《「]?([^\s，。,;；”"》」]{4,40})[”"》」]?""")
        private val bracketCourseRegex = Regex("""[【\[]([^】\]]{2,18})[】\]]""")
        private val msgCountSuffixRegex = Regex("""[（(]\s*\d+\s*条(?:新?消息)?\s*[)）]\s*$""")
        private val titleAtTagRegex = Regex("""\[(?:有人@我|全体成员|\d+条)]\s*""")
        private val groupOrCourseMarkerRegex = Regex(
            """(群|班|课|学院|系|专业|年级|通知|教务|学习通|雨课堂|社团|实验|考试|辅导员|教学|协会|实验室)"""
        )
        private val leadingAtMentionRegex = Regex("""^(@全体成员|@所有人|@我|\[有人@我])\s*""")
        private val leadingBracketTagRegex = Regex("""^(【[^】]{1,12}】|\[[^\]]{1,12}])\s*""")
        private val leadingGreetingPrefixRegex = Regex("""^(请各位同学|各位同学|同学们|大家|麻烦大家|通知|提醒)[:：，,\s]*""")
        private val ignoredBracketCourses = setOf("通知", "重要通知", "作业", "紧急", "提醒")

        /**
         * 仅保留群聊/课程/平台名称，过滤 QQ/微信好友昵称（如 “张三”“小明(2条新消息)”）。
         */
        fun cleanCourseOrGroupFromNotificationTitle(rawTitle: String): String {
            val cleaned = titleAtTagRegex.replace(rawTitle.trim(), "")
                .let { msgCountSuffixRegex.replace(it, "") }
                .trim()
            if (cleaned.isBlank()) return ""
            return if (groupOrCourseMarkerRegex.containsMatchIn(cleaned)) cleaned else ""
        }

        fun inferSignalType(text: String): SignalType = when {
            text.contains("实验") || text.contains("上机") -> SignalType.LAB
            text.contains("考试") || text.contains("测验") || text.contains("小测") -> SignalType.EXAM
            text.contains("报名") || text.contains("填表") || text.contains("问卷") -> SignalType.REGISTRATION
            text.contains("调课") || text.contains("改时间") || text.contains("补课") || text.contains("延期") -> SignalType.SCHEDULE_CHANGE
            text.contains("作业") || text.contains("论文") || text.contains("报告") || text.contains("答辩") -> SignalType.ASSIGNMENT
            else -> SignalType.NOTICE
        }
    }

    fun parseRawText(
        rawText: String,
        source: SignalSource = SignalSource.QQ,
        courseOrGroupHint: String = "",
        referenceTime: LocalDateTime = LocalDateTime.now(),
        id: String = "sig-${UUID.randomUUID().toString().take(8)}"
    ): SignalItem = parseRawTextInternal(
        rawText = rawText,
        source = source,
        courseOrGroupHint = courseOrGroupHint,
        referenceTime = referenceTime,
        id = id,
        preParsedDeadline = null,
        hasPreParsedDeadline = false
    )

    private fun parseRawTextInternal(
        rawText: String,
        source: SignalSource,
        courseOrGroupHint: String,
        referenceTime: LocalDateTime,
        id: String,
        preParsedDeadline: ParsedDeadline?,
        hasPreParsedDeadline: Boolean
    ): SignalItem {
        val rawTrimmed = rawText.trim()
        val trimmed = NotificationTextExtractor.stripSenderPrefix(rawTrimmed)
        val parsedDeadline = if (hasPreParsedDeadline && trimmed == rawTrimmed) {
            preParsedDeadline
        } else {
            ChineseDateTimeParser.parse(trimmed, referenceTime)
        }
        val course = courseOrGroupHint.ifBlank { extractCourseOrGroup(trimmed) }
        val normalizedCourse = TextNormalizer.normalizeCourseOrGroup(course)
        val title = extractCleanTitle(trimmed, course)
        val normalizedTitle = TextNormalizer.normalizeTitle(title)
        val submission = extractSubmissionInfo(trimmed)
        val type = inferSignalType(trimmed)

        val summary = buildSmartSummary(
            title = title,
            deadlineText = parsedDeadline?.matchedText,
            submission = submission,
            cleanedRaw = trimmed
        )

        return SignalItem(
            id = id,
            title = title,
            normalizedTitle = normalizedTitle,
            courseOrGroup = course,
            normalizedCourse = normalizedCourse,
            type = type,
            primarySource = source,
            sources = setOf(source),
            deadline = parsedDeadline?.dateTime,
            deadlineText = parsedDeadline?.matchedText,
            rawContent = trimmed,
            summary = summary,
            submissionInfo = submission,
            fingerprint = TextNormalizer.buildFingerprint(normalizedTitle, normalizedCourse, parsedDeadline?.dateTime),
            createdAt = referenceTime,
            updatedAt = referenceTime
        )
    }

    fun parseNotification(payload: NotificationPayload): SignalItem? {
        val (extraction, cachedDeadline) = notificationExtractor.extractWithDeadline(payload)
        val source = extraction.source
        if (!extraction.isRelevantSignal || source == null) return null

        val base = parseRawTextInternal(
            rawText = extraction.effectiveText,
            source = source,
            courseOrGroupHint = cleanCourseOrGroupFromNotificationTitle(payload.title),
            referenceTime = payload.receivedAt,
            id = "sig-${UUID.randomUUID().toString().take(8)}",
            preParsedDeadline = cachedDeadline,
            hasPreParsedDeadline = cachedDeadline != null
        )
        return base.copy(
            isTruncatedSuspected = extraction.truncationAssessment.isSuspected,
            truncationHint = extraction.truncationAssessment.suggestedAction
        )
    }

    private fun extractCourseOrGroup(text: String): String {
        val bracket = bracketCourseRegex.find(text)?.groupValues?.getOrNull(1)?.trim()
        if (bracket != null && bracket !in ignoredBracketCourses) {
            return bracket
        }
        return ""
    }

    private fun extractCleanTitle(text: String, course: String): String {
        val firstLine = text.lines().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        var cleaned = firstLine
            .replace(leadingAtMentionRegex, "")
            .replace(leadingBracketTagRegex, "")
            .replace(leadingGreetingPrefixRegex, "")
            .trim()

        // 截断过长正文为简洁标题
        val stopIdx = cleaned.indexOfAny(charArrayOf('。', '！', '!', '\n'))
        if (stopIdx in 6..36) {
            cleaned = cleaned.substring(0, stopIdx)
        } else if (cleaned.length > 36) {
            cleaned = cleaned.take(36)
        }

        return cleaned.ifBlank {
            if (course.isNotBlank()) "${course}新通知" else text.take(24)
        }
    }

    private fun buildSmartSummary(
        title: String,
        deadlineText: String?,
        submission: SubmissionInfo,
        cleanedRaw: String
    ): String {
        val parts = buildList {
            if (title.isNotBlank()) add("要做：$title")
            deadlineText?.takeIf { it.isNotBlank() }?.let { add("截止：$it") }
            val methodPart = listOfNotNull(
                submission.method?.takeIf { it.isNotBlank() },
                submission.target?.takeIf { it.isNotBlank() }
            ).joinToString(" · ")
            if (methodPart.isNotBlank()) add("方式：$methodPart")
            submission.namingTemplate?.takeIf { it.isNotBlank() }?.let { add("命名：$it") }
        }
        return if (parts.size >= 2) {
            parts.joinToString("｜")
        } else {
            cleanedRaw.replace('\n', ' ').take(100)
        }
    }

    private fun extractSubmissionInfo(text: String): SubmissionInfo {
        val email = emailRegex.find(text)?.value
        val method = when {
            text.contains("学习通") -> "学习通"
            email != null || text.contains("邮箱") -> "邮箱"
            text.contains("群作业") -> "QQ群作业"
            text.contains("雨课堂") -> "雨课堂"
            text.contains("纸质") -> "纸质提交"
            text.contains("网盘") || text.contains("金山文档") || text.contains("腾讯文档") -> "在线文档/网盘"
            else -> null
        }
        val naming = namingRegex.find(text)?.groupValues?.getOrNull(1)?.trim()
        return SubmissionInfo(
            method = method,
            target = email,
            namingTemplate = naming
        )
    }
}
