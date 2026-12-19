package com.signalbox.domain.model

import java.time.LocalDate
import java.time.LocalDateTime

enum class SignalSource(val displayName: String) {
    XUEXITONG("学习通"),
    QQ("QQ"),
    WECHAT("微信"),
    QQ_XIAOQ("QQ小Q"),
    MANUAL("自建"),
    TXT_IMPORT("TXT导入"),
    SCREENSHOT_OCR("截图识别")
}

enum class SignalType(val displayName: String) {
    ASSIGNMENT("作业"),
    LAB("实验"),
    EXAM("考试"),
    REGISTRATION("报名"),
    SCHEDULE_CHANGE("改时间"),
    NOTICE("通知"),
    PERSONAL_TODO("个人待办")
}

enum class SignalStatus {
    PENDING,
    COMPLETED,
    ARCHIVED
}

enum class UrgencyLevel(val displayName: String, val sortRank: Int) {
    OVERDUE("已逾期", 0),
    CRITICAL_24H("24小时内", 1),
    SOON_72H("3天内", 2),
    UPCOMING("即将到来", 3),
    UNSCHEDULED("待补时间", 4)
}

enum class ReminderIntensity(val displayName: String) {
    GENTLE("温和提醒"),
    STRONG_ALARM("强提醒闹铃")
}

data class CustomReminderPoint(
    val triggerAt: LocalDateTime,
    val intensity: ReminderIntensity? = null,
    val label: String = ""
)

data class ScheduledReminder(
    val signalId: String,
    val triggerAt: LocalDateTime,
    val intensity: ReminderIntensity,
    val hoursBeforeDeadline: Long?,
    val reasonLabel: String
)

data class SubmissionInfo(
    val method: String? = null,
    val target: String? = null,
    val namingTemplate: String? = null
) {
    val isEmpty: Boolean
        get() = method.isNullOrBlank() && target.isNullOrBlank() && namingTemplate.isNullOrBlank()
}

data class SignalItem(
    val id: String,
    val title: String,
    val normalizedTitle: String,
    val courseOrGroup: String = "",
    val normalizedCourse: String = "",
    val type: SignalType = SignalType.ASSIGNMENT,
    val primarySource: SignalSource,
    val sources: Set<SignalSource> = setOf(primarySource),
    val deadline: LocalDateTime? = null,
    val deadlineText: String? = null,
    val rawContent: String = "",
    val summary: String = "",
    val submissionInfo: SubmissionInfo = SubmissionInfo(),
    val status: SignalStatus = SignalStatus.PENDING,
    val isTruncatedSuspected: Boolean = false,
    val truncationHint: String? = null,
    val fingerprint: String = "",
    val createdAt: LocalDateTime = LocalDateTime.now(),
    val updatedAt: LocalDateTime = createdAt,
    val reminderOffsetsHours: List<Int> = DEFAULT_REMINDER_OFFSETS_HOURS,
    val customReminderPoints: List<CustomReminderPoint> = emptyList()
) {
    companion object {
        val DEFAULT_REMINDER_OFFSETS_HOURS = listOf(72, 24, 6, 2)
    }
}

enum class DedupDecision {
    /** 高匹配无冲突：自动合并，保留更全正文与双来源标签 */
    AUTO_MERGE,

    /** 高匹配但时间或要求有变：弹“疑似更新”供用户一键覆盖并重算提醒 */
    SUSPECTED_UPDATE,

    /** 相似度中等：进“待合并提示”人工确认，绝不误删真待办 */
    PENDING_CONFIRM,

    /** 相似度低：独立建卡 */
    KEEP_SEPARATE
}

data class FieldDiff(
    val fieldName: String,
    val oldValue: String,
    val newValue: String
)

data class DedupMatchResult(
    val decision: DedupDecision,
    val similarity: Double,
    val matchedExisting: SignalItem? = null,
    val mergedItem: SignalItem? = null,
    val diffs: List<FieldDiff> = emptyList(),
    val reason: String = ""
)

data class DeadlineConflict(
    val date: LocalDate,
    val signalIds: List<String>,
    val windowHours: Long,
    val description: String
)

data class NotificationPayload(
    val packageName: String,
    val title: String,
    val extraBigText: String? = null,
    val extraMessages: List<String> = emptyList(),
    val extraText: String? = null,
    val receivedAt: LocalDateTime = LocalDateTime.now()
)

data class TruncationAssessment(
    val isSuspected: Boolean,
    val reason: String? = null,
    val suggestedAction: String? = null
)

data class NotificationExtraction(
    val source: SignalSource?,
    val effectiveText: String,
    val usedField: String,
    val isRelevantSignal: Boolean,
    val matchedKeywords: List<String>,
    val truncationAssessment: TruncationAssessment
)
