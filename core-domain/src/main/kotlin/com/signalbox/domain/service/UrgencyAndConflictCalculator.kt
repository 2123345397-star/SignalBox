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

    private fun ceilHours(start: LocalDateTime, end: LocalDateTime): Long {
        val seconds = ChronoUnit.SECONDS.between(start, end)
        return if (seconds <= 0L) 0L else (seconds + 3599L) / 3600L
    }
}
