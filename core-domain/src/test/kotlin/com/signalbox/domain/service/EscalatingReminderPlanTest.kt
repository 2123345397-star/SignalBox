package com.signalbox.domain.service

import com.signalbox.domain.model.CustomReminderPoint
import com.signalbox.domain.model.ReminderIntensity
import com.signalbox.domain.model.SignalItem
import com.signalbox.domain.model.SignalSource
import com.signalbox.domain.model.SignalStatus
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDateTime

class EscalatingReminderPlanTest {

    private val now = LocalDateTime.of(2026, 12, 19, 10, 0)

    private fun makeItem(
        id: String = "sig-1",
        deadline: LocalDateTime? = LocalDateTime.of(2026, 12, 23, 20, 0),
        status: SignalStatus = SignalStatus.PENDING,
        offsets: List<Int> = SignalItem.DEFAULT_REMINDER_OFFSETS_HOURS,
        customPoints: List<CustomReminderPoint> = emptyList()
    ) = SignalItem(
        id = id,
        title = "操作系统实验报告",
        normalizedTitle = "操作系统实验报告",
        primarySource = SignalSource.XUEXITONG,
        deadline = deadline,
        status = status,
        createdAt = now,
        updatedAt = now,
        reminderOffsetsHours = offsets,
        customReminderPoints = customPoints
    )

    @Test
    fun `default 72 24 6 2 offsets escalate from gentle to strong alarm in chronological order`() {
        val item = makeItem(deadline = LocalDateTime.of(2026, 12, 23, 20, 0))
        val plan = UrgencyAndConflictCalculator.buildEscalatingReminderPlan(item, now)

        assertEquals(4, plan.size)
        assertEquals(listOf(72L, 24L, 6L, 2L), plan.map { it.hoursBeforeDeadline })
        assertEquals(
            listOf(
                ReminderIntensity.GENTLE,
                ReminderIntensity.GENTLE,
                ReminderIntensity.STRONG_ALARM,
                ReminderIntensity.STRONG_ALARM
            ),
            plan.map { it.intensity }
        )
        assertTrue(plan.zipWithNext().all { (a, b) -> a.triggerAt.isBefore(b.triggerAt) })
    }

    @Test
    fun `mixed relative offsets and custom points filter past triggers and respect intensity rules`() {
        val deadline = LocalDateTime.of(2026, 12, 20, 18, 0) // 32h after now
        val item = makeItem(
            deadline = deadline,
            offsets = listOf(72, 24, 6), // 72h is in the past; 24h (GENTLE) and 6h (STRONG) are future
            customPoints = listOf(
                CustomReminderPoint(
                    triggerAt = now, // triggerAt <= now must be filtered out
                    intensity = ReminderIntensity.STRONG_ALARM,
                    label = "刚好当前时刻"
                ),
                CustomReminderPoint(
                    triggerAt = LocalDateTime.of(2026, 12, 19, 21, 0), // 21h before deadline -> auto GENTLE
                    intensity = null,
                    label = "今晚复核"
                ),
                CustomReminderPoint(
                    triggerAt = LocalDateTime.of(2026, 12, 20, 15, 0), // 3h before deadline -> auto STRONG_ALARM
                    intensity = null,
                    label = "下午最后检查"
                ),
                CustomReminderPoint(
                    triggerAt = LocalDateTime.of(2026, 12, 20, 17, 0), // explicit GENTLE overrides auto STRONG
                    intensity = ReminderIntensity.GENTLE,
                    label = "轻声确认"
                )
            )
        )

        val plan = UrgencyAndConflictCalculator.buildEscalatingReminderPlan(item, now)
        assertEquals(5, plan.size)
        assertEquals(
            listOf(
                LocalDateTime.of(2026, 12, 19, 18, 0) to ReminderIntensity.GENTLE,
                LocalDateTime.of(2026, 12, 19, 21, 0) to ReminderIntensity.GENTLE,
                LocalDateTime.of(2026, 12, 20, 12, 0) to ReminderIntensity.STRONG_ALARM,
                LocalDateTime.of(2026, 12, 20, 15, 0) to ReminderIntensity.STRONG_ALARM,
                LocalDateTime.of(2026, 12, 20, 17, 0) to ReminderIntensity.GENTLE
            ),
            plan.map { it.triggerAt to it.intensity }
        )
        assertNull(plan[1].hoursBeforeDeadline)
        assertEquals("今晚复核", plan[1].reasonLabel)
    }

    @Test
    fun `custom reminder points still schedule when task has no deadline`() {
        val item = makeItem(
            deadline = null,
            offsets = listOf(24, 6),
            customPoints = listOf(
                CustomReminderPoint(
                    triggerAt = LocalDateTime.of(2026, 12, 20, 9, 0),
                    intensity = null,
                    label = "无截止温和提醒"
                ),
                CustomReminderPoint(
                    triggerAt = LocalDateTime.of(2026, 12, 20, 19, 30),
                    intensity = ReminderIntensity.STRONG_ALARM,
                    label = "无截止手动强提醒"
                )
            )
        )

        val plan = UrgencyAndConflictCalculator.buildEscalatingReminderPlan(item, now)
        assertEquals(2, plan.size)
        assertEquals(ReminderIntensity.GENTLE, plan[0].intensity)
        assertEquals(ReminderIntensity.STRONG_ALARM, plan[1].intensity)
        assertTrue(plan.all { it.hoursBeforeDeadline == null })
    }

    @Test
    fun `same minute deduplication prefers strong alarm over gentle reminder`() {
        val deadline = LocalDateTime.of(2026, 12, 21, 20, 0)
        // 24h before deadline = 12-20 20:00 (GENTLE), custom point at 12-20 20:00:30 (STRONG_ALARM)
        // 6h before deadline = 12-21 14:00 (STRONG_ALARM), custom point at 12-21 14:00:45 (GENTLE)
        val item = makeItem(
            deadline = deadline,
            offsets = listOf(24, 6),
            customPoints = listOf(
                CustomReminderPoint(
                    triggerAt = LocalDateTime.of(2026, 12, 20, 20, 0, 30),
                    intensity = ReminderIntensity.STRONG_ALARM,
                    label = "强制升级同分钟"
                ),
                CustomReminderPoint(
                    triggerAt = LocalDateTime.of(2026, 12, 21, 14, 0, 45),
                    intensity = ReminderIntensity.GENTLE,
                    label = "不应降级强提醒"
                )
            )
        )

        val plan = UrgencyAndConflictCalculator.buildEscalatingReminderPlan(item, now)
        assertEquals(2, plan.size)
        assertEquals(ReminderIntensity.STRONG_ALARM, plan[0].intensity)
        assertEquals("强制升级同分钟", plan[0].reasonLabel)
        assertEquals(ReminderIntensity.STRONG_ALARM, plan[1].intensity)
        assertEquals(6L, plan[1].hoursBeforeDeadline)
    }

    @Test
    fun `completed and archived tasks produce empty reminder plans`() {
        val custom = listOf(
            CustomReminderPoint(
                triggerAt = LocalDateTime.of(2026, 12, 21, 18, 0),
                intensity = ReminderIntensity.STRONG_ALARM
            )
        )
        val completed = makeItem(status = SignalStatus.COMPLETED, customPoints = custom)
        val archived = makeItem(status = SignalStatus.ARCHIVED, customPoints = custom)

        assertTrue(UrgencyAndConflictCalculator.buildEscalatingReminderPlan(completed, now).isEmpty())
        assertTrue(UrgencyAndConflictCalculator.buildEscalatingReminderPlan(archived, now).isEmpty())
    }

    @Test
    fun `resolveReminderIntensity handles exact 6h boundary and overdue triggers`() {
        val deadline = LocalDateTime.of(2026, 12, 20, 20, 0)
        assertEquals(
            ReminderIntensity.GENTLE,
            UrgencyAndConflictCalculator.resolveReminderIntensity(deadline.minusHours(6).minusMinutes(1), deadline)
        )
        assertEquals(
            ReminderIntensity.STRONG_ALARM,
            UrgencyAndConflictCalculator.resolveReminderIntensity(deadline.minusHours(6), deadline)
        )
        assertEquals(
            ReminderIntensity.STRONG_ALARM,
            UrgencyAndConflictCalculator.resolveReminderIntensity(deadline.plusMinutes(30), deadline)
        )
        assertEquals(
            ReminderIntensity.GENTLE,
            UrgencyAndConflictCalculator.resolveReminderIntensity(deadline.minusHours(1), deadline, ReminderIntensity.GENTLE)
        )
    }

    @Test
    fun `nextStateTransitionDelayMillis handles idle states exact transitions and clamping`() {
        assertNull(UrgencyAndConflictCalculator.nextStateTransitionDelayMillis(emptyList(), now))

        val completedFuture = makeItem(
            id = "done",
            deadline = now.plusHours(30),
            status = SignalStatus.COMPLETED
        )
        assertNull(UrgencyAndConflictCalculator.nextStateTransitionDelayMillis(listOf(completedFuture), now))

        val overdueNoReminder = makeItem(
            id = "overdue",
            deadline = now.minusHours(2),
            offsets = listOf(24, 6),
            customPoints = emptyList()
        )
        assertNull(UrgencyAndConflictCalculator.nextStateTransitionDelayMillis(listOf(overdueNoReminder), now))

        val near72h = makeItem(
            id = "near-72",
            deadline = now.plusHours(72).plusMinutes(5),
            offsets = emptyList()
        )
        assertEquals(
            5L * 60_000L,
            UrgencyAndConflictCalculator.nextStateTransitionDelayMillis(listOf(near72h), now)
        )

        val near24h = makeItem(
            id = "near-24",
            deadline = now.plusHours(24).plusMinutes(2),
            offsets = emptyList()
        )
        assertEquals(
            2L * 60_000L,
            UrgencyAndConflictCalculator.nextStateTransitionDelayMillis(listOf(near24h), now)
        )

        val nearDeadline = makeItem(
            id = "near-ddl",
            deadline = now.plusMinutes(3),
            offsets = emptyList()
        )
        assertEquals(
            3L * 60_000L + 1_000L,
            UrgencyAndConflictCalculator.nextStateTransitionDelayMillis(listOf(nearDeadline), now)
        )

        val withCustom = makeItem(
            id = "custom",
            deadline = now.plusDays(10),
            offsets = emptyList(),
            customPoints = listOf(
                CustomReminderPoint(triggerAt = now.plusSeconds(45), intensity = ReminderIntensity.GENTLE)
            )
        )
        assertEquals(
            46_000L,
            UrgencyAndConflictCalculator.nextStateTransitionDelayMillis(listOf(withCustom), now)
        )

        val farFuture = makeItem(
            id = "far",
            deadline = now.plusDays(10),
            offsets = listOf(72)
        )
        assertEquals(
            60L * 60_000L,
            UrgencyAndConflictCalculator.nextStateTransitionDelayMillis(listOf(farFuture), now, maxDelayMillis = 60L * 60_000L)
        )
    }
}
