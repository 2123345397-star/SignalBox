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
            "截止", "作业", "实验", "提交", "上交", "发邮箱", "发到邮箱",
            "之前", "DDL", "ddl", "考试", "测验", "报名", "改时间",
            "调课", "补交", "延期", "报告", "论文", "答辩", "签到", "命名"
        )

        private val truncationSuffixes = listOf("...", "…", "⋯", "查看全部", "展开全文")
    }

    fun extract(payload: NotificationPayload): NotificationExtraction {
        val source = resolveSource(payload.packageName) ?: return NotificationExtraction(
            source = null,
            effectiveText = "",
            usedField = "NONE",
            isRelevantSignal = false,
            matchedKeywords = emptyList(),
            truncationAssessment = TruncationAssessment(isSuspected = false)
        )

        val (effectiveText, usedField) = when {
            !payload.extraBigText.isNullOrBlank() -> payload.extraBigText.trim() to "EXTRA_BIG_TEXT"
            payload.extraMessages.any { it.isNotBlank() } -> {
                payload.extraMessages.filter { it.isNotBlank() }.joinToString("\n").trim() to "EXTRA_MESSAGES"
            }
            !payload.extraText.isNullOrBlank() -> payload.extraText.trim() to "EXTRA_TEXT"
            else -> "" to "NONE"
        }

        // @提及标记可能出现在标题（如“[有人@我] 计科2401班群”），业务关键词仅在正文匹配以防群名误触闲聊
        val combinedText = "${payload.title}\n$effectiveText"
        val matchedAt = AT_MENTION_KEYWORDS.filter { combinedText.contains(it, ignoreCase = true) }
        val matchedSignal = SIGNAL_KEYWORDS.filter { effectiveText.contains(it, ignoreCase = true) }
        val allMatched = (matchedAt + matchedSignal).distinct()

        val isRelevant = matchedAt.isNotEmpty() || matchedSignal.isNotEmpty()
        val truncation = if (isRelevant) {
            detectTruncation(
                effectiveText = effectiveText,
                matchedAt = matchedAt,
                matchedSignal = matchedSignal,
                referenceTime = payload.receivedAt
            )
        } else {
            TruncationAssessment(isSuspected = false)
        }

        return NotificationExtraction(
            source = source,
            effectiveText = effectiveText,
            usedField = usedField,
            isRelevantSignal = isRelevant,
            matchedKeywords = allMatched,
            truncationAssessment = truncation
        )
    }

    fun detectTruncation(
        effectiveText: String,
        matchedAt: List<String>,
        matchedSignal: List<String>,
        referenceTime: java.time.LocalDateTime
    ): TruncationAssessment {
        val trimmed = effectiveText.trim()
        val hasTrailingEllipsis = truncationSuffixes.any { trimmed.endsWith(it) }
        val parsedDeadline = ChineseDateTimeParser.parse(trimmed, referenceTime)

        if (hasTrailingEllipsis) {
            return TruncationAssessment(
                isSuspected = true,
                reason = "通知正文末尾出现省略号或折叠标记，疑似被系统/平台截断",
                suggestedAction = "建议回到原群长按复制完整通知，切回信标箱一键补全"
            )
        }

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
