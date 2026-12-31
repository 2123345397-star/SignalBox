package com.signalbox.domain.service

import com.signalbox.domain.model.DeadlineConflict
import com.signalbox.domain.model.ReminderIntensity
import com.signalbox.domain.model.ScheduledReminder
import com.signalbox.domain.model.SignalItem
import com.signalbox.domain.model.SignalStatus
import com.signalbox.domain.model.UrgencyLevel
import java.time.Duration
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/**
 * 紧急度分级、排序、分阶段截止提醒与 DDL 时间冲突标红计算器。
 */
object UrgencyAndConflictCalculator {

    const val STRONG_ESCALATION_THRESHOLD_HOURS = 6L

    fun classifyUrgency(item: SignalItem, now: LocalDateTime): UrgencyLevel {
        val deadline = item.deadline ?: return UrgencyLevel.UNSCHEDULED
        return when {
            deadline.isBefore(now) -> UrgencyLevel.OVERDUE
            !deadline.isAfter(now.plusHours(24)) -> UrgencyLevel.CRITICAL_24H
            !deadline.isAfter(now.plusHours(72)) -> UrgencyLevel.SOON_72H
            else -> UrgencyLevel.UPCOMING
        }
    }

    fun sortByUrgency(items: List<SignalItem>, now: LocalDateTime): List<SignalItem> {
        return items.sortedWith(
            compareBy<SignalItem> { it.status != SignalStatus.PENDING }
                .thenBy { classifyUrgency(it, now).sortRank }
                .thenBy { it.deadline ?: LocalDateTime.MAX }
                .thenBy { it.title }
        )
    }

    /**
     * 计算分阶段提醒触发时间点（跳过已过去的时间点）。
     */
    fun computeReminderSchedule(
        item: SignalItem,
        now: LocalDateTime
    ): List<LocalDateTime> {
        val deadline = item.deadline ?: return emptyList()
        if (!deadline.isAfter(now)) return emptyList()

        return item.reminderOffsetsHours
            .sortedDescending()
            .map { hoursBefore -> deadline.minusHours(hoursBefore.toLong()) }
            .filter { triggerTime -> triggerTime.isAfter(now) }
            .distinct()
    }

    /**
     * 判定提醒强度：显式指定优先；否则若距离截止不超过 6 小时（含已超截止）自动升级为强提醒闹铃。
     */
    fun resolveReminderIntensity(
        triggerAt: LocalDateTime,
        deadline: LocalDateTime?,
        explicitIntensity: ReminderIntensity? = null
    ): ReminderIntensity = resolveReminderIntensityInternal(
        triggerAt = triggerAt,
        deadline = deadline,
        explicitIntensity = explicitIntensity,
        strongThresholdHours = STRONG_ESCALATION_THRESHOLD_HOURS
    )

    /**
     * 生成逐层递增的未来提醒排期：合并相对截止前 N 小时与用户自定义具体时间节点，
     * 按分钟去重（同分钟内 STRONG_ALARM 优先于 GENTLE），最终按触发时间升序返回。
     */
    fun buildEscalatingReminderPlan(
        item: SignalItem,
        now: LocalDateTime,
        strongThresholdHours: Long = STRONG_ESCALATION_THRESHOLD_HOURS
    ): List<ScheduledReminder> {
        if (item.status != SignalStatus.PENDING) return emptyList()

        val safeThreshold = strongThresholdHours.coerceAtLeast(0L)
        val byMinute = LinkedHashMap<LocalDateTime, ScheduledReminder>()

        fun offer(candidate: ScheduledReminder) {
            if (!candidate.triggerAt.isAfter(now)) return
            val minuteKey = candidate.triggerAt.truncatedTo(ChronoUnit.MINUTES)
            val existing = byMinute[minuteKey]
            if (existing == null ||
                (existing.intensity != ReminderIntensity.STRONG_ALARM &&
                    candidate.intensity == ReminderIntensity.STRONG_ALARM)
            ) {
                byMinute[minuteKey] = candidate
            }
        }

        val deadline = item.deadline
        if (deadline != null && deadline.isAfter(now)) {
            for (hoursBefore in item.reminderOffsetsHours.filter { it >= 0 }.distinct().sortedDescending()) {
                val triggerAt = deadline.minusHours(hoursBefore.toLong())
                if (!triggerAt.isAfter(now)) continue
                val intensity = if (hoursBefore.toLong() <= safeThreshold) {
                    ReminderIntensity.STRONG_ALARM
                } else {
                    ReminderIntensity.GENTLE
                }
                val reason = if (hoursBefore == 0) {
                    "截止时刻提醒"
                } else {
                    "截止前 ${hoursBefore} 小时"
                }
                offer(
                    ScheduledReminder(
                        signalId = item.id,
                        triggerAt = triggerAt,
                        intensity = intensity,
                        hoursBeforeDeadline = hoursBefore.toLong(),
                        reasonLabel = reason
                    )
                )
            }
        }

        for (point in item.customReminderPoints) {
            if (!point.triggerAt.isAfter(now)) continue
            val intensity = resolveReminderIntensityInternal(
                triggerAt = point.triggerAt,
                deadline = deadline,
                explicitIntensity = point.intensity,
                strongThresholdHours = safeThreshold
            )
            offer(
                ScheduledReminder(
                    signalId = item.id,
                    triggerAt = point.triggerAt,
                    intensity = intensity,
                    hoursBeforeDeadline = null,
                    reasonLabel = point.label.trim().ifBlank { "自定义时间提醒" }
                )
            )
        }

        return byMinute.values.sortedBy { it.triggerAt }
    }

    private fun resolveReminderIntensityInternal(
        triggerAt: LocalDateTime,
        deadline: LocalDateTime?,
        explicitIntensity: ReminderIntensity?,
        strongThresholdHours: Long
    ): ReminderIntensity {
        if (explicitIntensity != null) return explicitIntensity
        if (deadline == null) return ReminderIntensity.GENTLE
        val strongStart = deadline.minusHours(strongThresholdHours.coerceAtLeast(0L))
        return if (!triggerAt.isBefore(strongStart)) {
            ReminderIntensity.STRONG_ALARM
        } else {
            ReminderIntensity.GENTLE
        }
    }

    /**
     * 检测同日或近时段（默认 6 小时窗口内）的 DDL 撞车冲突，用于标红提醒。
     */
    fun detectConflicts(
        items: List<SignalItem>,
        conflictWindowHours: Long = 6L
    ): List<DeadlineConflict> {
        val pendingWithDeadline = items
            .filter { it.status == SignalStatus.PENDING && it.deadline != null }
            .sortedBy { it.deadline }

        if (pendingWithDeadline.size < 2) return emptyList()

        val conflicts = mutableListOf<DeadlineConflict>()
        val emittedGroups = mutableSetOf<Set<String>>()
        val byDate = pendingWithDeadline.groupBy { it.deadline!!.toLocalDate() }

        for ((date, dayItems) in byDate) {
            if (dayItems.size >= 2) {
                val minTime = dayItems.first().deadline!!
                val maxTime = dayItems.last().deadline!!
                val withinWindow = !maxTime.isAfter(minTime.plusHours(conflictWindowHours))
                val spanHours = ceilHours(minTime, maxTime)
                val label = if (withinWindow) {
                    "同日高密撞车（${spanHours}小时内有 ${dayItems.size} 项 DDL）"
                } else {
                    "同日多任务（当天共有 ${dayItems.size} 项 DDL）"
                }
                val ids = dayItems.map { it.id }
                emittedGroups.add(ids.toSet())
                conflicts.add(
                    DeadlineConflict(
                        date = date,
                        signalIds = ids,
                        windowHours = spanHours,
                        description = label
                    )
                )
            }
        }

        // 跨午夜近时段（滑动窗口）撞车检测，仅输出极大跨日窗口且不重复
        var right = 0
        var lastWindowEnd = -1
        for (left in pendingWithDeadline.indices) {
            if (right < left) right = left
            val windowEndLimit = pendingWithDeadline[left].deadline!!.plusHours(conflictWindowHours)
            while (
                right + 1 < pendingWithDeadline.size &&
                !pendingWithDeadline[right + 1].deadline!!.isAfter(windowEndLimit)
            ) {
                right++
            }
            if (right > left && right > lastWindowEnd) {
                val windowItems = pendingWithDeadline.subList(left, right + 1)
                val firstDate = windowItems.first().deadline!!.toLocalDate()
                val lastDate = windowItems.last().deadline!!.toLocalDate()
                if (firstDate != lastDate) {
                    val ids = windowItems.map { it.id }
                    if (emittedGroups.add(ids.toSet())) {
                        val spanHours = ceilHours(
                            windowItems.first().deadline!!,
                            windowItems.last().deadline!!
                        )
                        conflicts.add(
                            DeadlineConflict(
                                date = firstDate,
                                signalIds = ids,
                                windowHours = spanHours,
                                description = "跨日高密撞车（${spanHours}小时内有 ${windowItems.size} 项 DDL）"
                            )
                        )
                    }
                }
                lastWindowEnd = right
            }
        }

        return conflicts
    }

    /**
     * 计算下一次会影响界面紧急度、倒计时状态或跨年日期格式的切换延迟（毫秒）。
     * 若无任何待办存在未来状态切换点（例如全部已完成或已逾期且无未来自定义提醒），返回 null 供 UI 时钟休眠。
     */
    fun nextStateTransitionDelayMillis(
        items: List<SignalItem>,
        now: LocalDateTime,
        maxDelayMillis: Long = 60L * 60_000L
    ): Long? {
        val pendingItems = items.filter {
            it.status == SignalStatus.PENDING &&
                (it.deadline != null || it.customReminderPoints.isNotEmpty())
        }
        if (pendingItems.isEmpty()) return null

        var earliest: LocalDateTime? = null
        fun offer(candidate: LocalDateTime?) {
            if (candidate == null || !candidate.isAfter(now)) return
            if (earliest == null || candidate.isBefore(earliest)) {
                earliest = candidate
            }
        }

        for (item in pendingItems) {
            val deadline = item.deadline
            if (deadline != null) {
                offer(deadline.minusHours(72))
                offer(deadline.minusHours(24))
                offer(deadline.plusSeconds(1))
            }
            val nextReminder = buildEscalatingReminderPlan(item, now).firstOrNull()
            if (nextReminder != null) {
                offer(nextReminder.triggerAt.plusSeconds(1))
            }
        }

        if (earliest != null) {
            offer(LocalDateTime.of(now.year + 1, 1, 1, 0, 0, 1))
        }

        val target = earliest ?: return null
        val safeMax = maxDelayMillis.coerceAtLeast(1_000L)
        return Duration.between(now, target).toMillis().coerceIn(1_000L, safeMax)
    }

    private fun ceilHours(start: LocalDateTime, end: LocalDateTime): Long {
        val seconds = ChronoUnit.SECONDS.between(start, end)
        return if (seconds <= 0L) 0L else (seconds + 3599L) / 3600L
    }
}
