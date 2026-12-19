package com.signalbox.domain.service

import com.signalbox.domain.model.DeadlineConflict
import com.signalbox.domain.model.SignalItem
import com.signalbox.domain.model.SignalStatus
import com.signalbox.domain.model.UrgencyLevel
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/**
 * 紧急度分级、排序、分阶段截止提醒与 DDL 时间冲突标红计算器。
 */
object UrgencyAndConflictCalculator {

    fun classifyUrgency(item: SignalItem, now: LocalDateTime): UrgencyLevel {
        val deadline = item.deadline ?: return UrgencyLevel.UNSCHEDULED
        val hoursLeft = ChronoUnit.HOURS.between(now, deadline)
        return when {
            deadline.isBefore(now) -> UrgencyLevel.OVERDUE
            hoursLeft <= 24L -> UrgencyLevel.CRITICAL_24H
            hoursLeft <= 72L -> UrgencyLevel.SOON_72H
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
        val byDate = pendingWithDeadline.groupBy { it.deadline!!.toLocalDate() }

        for ((date, dayItems) in byDate) {
            if (dayItems.size >= 2) {
                val minTime = dayItems.first().deadline!!
                val maxTime = dayItems.last().deadline!!
                val spanHours = ChronoUnit.HOURS.between(minTime, maxTime)
                val label = if (spanHours <= conflictWindowHours) {
                    "同日高密撞车（${spanHours}小时内有 ${dayItems.size} 项 DDL）"
                } else {
                    "同日多任务（当天共有 ${dayItems.size} 项 DDL）"
                }
                conflicts.add(
                    DeadlineConflict(
                        date = date,
                        signalIds = dayItems.map { it.id },
                        windowHours = spanHours,
                        description = label
                    )
                )
            }
        }
        return conflicts
    }
}
