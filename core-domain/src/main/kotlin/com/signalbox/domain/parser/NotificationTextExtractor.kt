package com.signalbox.domain.parser

import com.signalbox.domain.model.NotificationExtraction
import com.signalbox.domain.model.NotificationPayload
import com.signalbox.domain.model.SignalSource
import com.signalbox.domain.model.TruncationAssessment

/**
 * 状态栏通知正文提取器与疑似截断检测器。
 * 严格遵循 EXTRA_BIG_TEXT -> EXTRA_MESSAGES -> EXTRA_TEXT 读取优先级。
 */
class NotificationTextExtractor {

    companion object {
        val SUPPORTED_PACKAGES: Set<String> = setOf(
            "com.tencent.mobileqq",
            "com.tencent.tim",
            "com.tencent.qqlite",
            "com.tencent.mm",
            "com.chaoxing.mobile"
        )

        fun isSupportedPackage(packageName: String): Boolean = packageName in SUPPORTED_PACKAGES

        val AT_MENTION_KEYWORDS = listOf("@全体成员", "@所有人", "@我", "[有人@我]")

        val SIGNAL_KEYWORDS = listOf(
            "截止", "实验报告", "交作业", "提交", "上交", "发邮箱", "发到邮箱",
            "DDL", "ddl", "考试", "测验", "报名", "改时间",
            "调课", "补交", "延期", "论文", "答辩", "命名"
        )

        private val contextualTopicKeywords = listOf("作业", "实验", "报告", "签到")
        private val actionCueKeywords = listOf(
            "交", "发", "填", "传", "上传", "完成", "截止", "之前", "前", "到",
            "请", "各位", "通知", "提醒", "要求", "记得", "必须", "明天", "今晚", "本周", "下周"
        )
        private val casualChatterRegex = Regex(
            """(写完[了没吗]|做完[了没吗]|借我|抄一下|发我一份|发我下|吃什么|吃啥|打游戏|在吗|哈哈哈|收到|好的|谢谢)"""
        )
        private val msgCountPrefixRegex = Regex("""^\[(?:\d+条|有人@我|\d+条新消息)]\s*""")
        private val senderPrefixRegex = Regex("""^([^\s:：@\[\]【】]{1,12})\s*[:：]\s*""")
        private val reservedPrefixKeywords = setOf(
            "通知", "提醒", "重要", "截止", "时间", "命名", "格式", "要求", "提交",
            "作业", "实验", "考试", "报名", "地址", "备注", "邮箱", "地点", "科目", "课程", "ddl", "DDL"
        )
        private val placeholderOnlyRegex = Regex("""^(\[(图片|语音|视频|表情|动画表情|红包|转账|通话|位置|文件|链接)]|对方正在输入\.*|\s)+$""")

        private val truncationSuffixes = listOf("...", "…", "⋯", "查看全部", "展开全文")

        fun isPlaceholderOnly(text: String): Boolean {
            val t = text.trim()
            return t.length < 4 || placeholderOnlyRegex.matches(t)
        }

        fun mightContainSignalKeyword(title: String, body: String): Boolean {
            if (AT_MENTION_KEYWORDS.any { title.contains(it, ignoreCase = true) || body.contains(it, ignoreCase = true) }) {
                return true
            }
            if (SIGNAL_KEYWORDS.any { body.contains(it, ignoreCase = true) }) {
                return true
            }
            return contextualTopicKeywords.any { body.contains(it, ignoreCase = true) }
        }

        /**
         * 去除 QQ/微信群消息前的发送者昵称或条数标签（如 “[2条]张三: ”），保留正文与 @ 提醒。
         */
        fun stripSenderPrefix(text: String): String {
            var cleaned = text.trim()
            while (msgCountPrefixRegex.containsMatchIn(cleaned)) {
                val next = msgCountPrefixRegex.replaceFirst(cleaned, "").trim()
                if (next == cleaned) break
                cleaned = next
            }
            val match = senderPrefixRegex.find(cleaned)
            if (match != null) {
                val candidate = match.groupValues[1].trim()
                val looksReserved = reservedPrefixKeywords.any { candidate.contains(it, ignoreCase = true) }
                if (!looksReserved) {
                    cleaned = cleaned.substring(match.range.last + 1).trim()
                }
            }
            return cleaned
        }
    }

    fun extract(payload: NotificationPayload): NotificationExtraction =
        extractWithDeadline(payload).first

    internal fun extractWithDeadline(payload: NotificationPayload): Pair<NotificationExtraction, ParsedDeadline?> {
        val source = resolveSource(payload.packageName) ?: return NotificationExtraction(
            source = null,
            effectiveText = "",
            usedField = "NONE",
            isRelevantSignal = false,
            matchedKeywords = emptyList(),
            truncationAssessment = TruncationAssessment(isSuspected = false)
        ) to null

        val (rawEffective, usedField) = when {
            !payload.extraBigText.isNullOrBlank() -> payload.extraBigText.trim() to "EXTRA_BIG_TEXT"
            payload.extraMessages.any { it.isNotBlank() } -> {
                payload.extraMessages.filter { it.isNotBlank() }.joinToString("\n").trim() to "EXTRA_MESSAGES"
            }
            !payload.extraText.isNullOrBlank() -> payload.extraText.trim() to "EXTRA_TEXT"
            else -> "" to "NONE"
        }

        val cleanedLines = rawEffective.lines()
            .map { stripSenderPrefix(it) }
            .filter { it.isNotBlank() && !isPlaceholderOnly(it) }
        val effectiveText = cleanedLines.joinToString("\n").trim()
        if (effectiveText.isBlank()) {
            return NotificationExtraction(
                source = source,
                effectiveText = "",
                usedField = usedField,
                isRelevantSignal = false,
                matchedKeywords = emptyList(),
                truncationAssessment = TruncationAssessment(isSuspected = false)
            ) to null
        }

        // @提及标记可能出现在标题（如“[有人@我] 计科2401班群”），业务关键词仅在正文匹配以防群名误触闲聊
        val combinedText = "${payload.title}\n$effectiveText"
        val matchedAt = AT_MENTION_KEYWORDS.filter { combinedText.contains(it, ignoreCase = true) }
        val matchedStrong = SIGNAL_KEYWORDS.filter { effectiveText.contains(it, ignoreCase = true) }
        val matchedContextual = contextualTopicKeywords.filter { effectiveText.contains(it, ignoreCase = true) }
        if (matchedAt.isEmpty() && matchedStrong.isEmpty() && matchedContextual.isEmpty()) {
            return NotificationExtraction(
                source = source,
                effectiveText = effectiveText,
                usedField = usedField,
                isRelevantSignal = false,
                matchedKeywords = emptyList(),
                truncationAssessment = TruncationAssessment(isSuspected = false)
            ) to null
        }

        var deadlineParsed = false
        var cachedDeadline: ParsedDeadline? = null
        fun parseDeadlineOnce(): ParsedDeadline? {
            if (!deadlineParsed) {
                deadlineParsed = true
                cachedDeadline = ChineseDateTimeParser.parse(effectiveText, payload.receivedAt)
            }
            return cachedDeadline
        }

        val hasActionCue = actionCueKeywords.any { effectiveText.contains(it, ignoreCase = true) }
        val looksCasual = !matchedAt.any { it == "@全体成员" || it == "@所有人" } &&
            casualChatterRegex.containsMatchIn(effectiveText) &&
            parseDeadlineOnce() == null

        val contextualQualified = matchedContextual.isNotEmpty() && !looksCasual && (hasActionCue || parseDeadlineOnce() != null)
        val matchedSignal = (matchedStrong + if (contextualQualified) matchedContextual else emptyList()).distinct()
        val allMatched = (matchedAt + matchedSignal).distinct()

        val isRelevant = when {
            matchedAt.any { it == "@全体成员" || it == "@所有人" || it == "[有人@我]" } -> true
            looksCasual -> false
            matchedStrong.isNotEmpty() || contextualQualified -> true
            matchedAt.isNotEmpty() && (hasActionCue || parseDeadlineOnce() != null) -> true
            else -> false
        }
        val truncation = if (isRelevant) {
            detectTruncationInternal(
                effectiveText = effectiveText,
                matchedAt = matchedAt,
                matchedSignal = matchedSignal,
                parsedDeadlineProvider = ::parseDeadlineOnce
            )
        } else {
            TruncationAssessment(isSuspected = false)
        }

        val exportedDeadline = if (deadlineParsed) cachedDeadline else null
        return NotificationExtraction(
            source = source,
            effectiveText = effectiveText,
            usedField = usedField,
            isRelevantSignal = isRelevant,
            matchedKeywords = allMatched,
            truncationAssessment = truncation
        ) to exportedDeadline
    }

    fun detectTruncation(
        effectiveText: String,
        matchedAt: List<String>,
        matchedSignal: List<String>,
        referenceTime: java.time.LocalDateTime
    ): TruncationAssessment {
        val trimmed = effectiveText.trim()
        return detectTruncationInternal(
            effectiveText = trimmed,
            matchedAt = matchedAt,
            matchedSignal = matchedSignal,
            parsedDeadlineProvider = { ChineseDateTimeParser.parse(trimmed, referenceTime) }
        )
    }

    private fun detectTruncationInternal(
        effectiveText: String,
        matchedAt: List<String>,
        matchedSignal: List<String>,
        parsedDeadlineProvider: () -> ParsedDeadline?
    ): TruncationAssessment {
        val trimmed = effectiveText.trim()
        val hasTrailingEllipsis = truncationSuffixes.any { trimmed.endsWith(it) }

        if (hasTrailingEllipsis) {
            return TruncationAssessment(
                isSuspected = true,
                reason = "通知正文末尾出现省略号或折叠标记，疑似被系统/平台截断",
                suggestedAction = "建议回到原群长按复制完整通知，切回信标箱一键补全"
            )
        }

        val parsedDeadline = parsedDeadlineProvider()
        if (matchedAt.isNotEmpty() && parsedDeadline == null) {
            return TruncationAssessment(
                isSuspected = true,
                reason = "检测到 ${matchedAt.first()} 但通知中未包含明确截止时间，疑似长公告被折叠",
                suggestedAction = "建议打开原群查看完整公告并复制全文补全"
            )
        }

        if (matchedSignal.any { it in setOf("作业", "实验", "提交", "发邮箱", "报名") } &&
            parsedDeadline == null &&
            trimmed.length <= 28
        ) {
            return TruncationAssessment(
                isSuspected = true,
                reason = "通知内容较短且缺少截止时间，可能只抓到了预览摘要",
                suggestedAction = "建议确认群内原文并补充截止时间"
            )
        }

        return TruncationAssessment(isSuspected = false)
    }

    private fun resolveSource(packageName: String): SignalSource? = when (packageName) {
        "com.tencent.mobileqq", "com.tencent.tim", "com.tencent.qqlite" -> SignalSource.QQ
        "com.tencent.mm" -> SignalSource.WECHAT
        "com.chaoxing.mobile" -> SignalSource.XUEXITONG
        else -> null
    }
}
