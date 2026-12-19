package com.signalbox.domain.service

import com.signalbox.domain.demo.DemoSignalRepository
import com.signalbox.domain.model.UrgencyLevel
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDateTime

class UrgencyConflictAndNamingTest {

    private val ref = LocalDateTime.of(2026, 12, 16, 10, 0)

    @Test
    fun `demo dataset sorts by urgency and detects same-day DDL conflict`() {
        val demo = DemoSignalRepository.sampleSignals(ref)
        val sorted = UrgencyAndConflictCalculator.sortByUrgency(demo, ref)
        assertEquals(UrgencyLevel.CRITICAL_24H, UrgencyAndConflictCalculator.classifyUrgency(sorted.first(), ref))

        val conflicts = UrgencyAndConflictCalculator.detectConflicts(demo)
        assertEquals(1, conflicts.size)
        assertTrue(conflicts.first().signalIds.containsAll(listOf("demo-1", "demo-2")))
    }

    @Test
    fun `computes staged reminder timestamps skipping past triggers`() {
        val demo = DemoSignalRepository.sampleSignals(ref)
        val threeDayItem = demo.first { it.id == "demo-4" }
        val schedule = UrgencyAndConflictCalculator.computeReminderSchedule(threeDayItem, ref)
        // 距离截止超过 72 小时，4 个提醒节点（72h/24h/6h/2h）均应在未来
        assertEquals(4, schedule.size)
        assertTrue(schedule.all { it.isAfter(ref) })
    }

    @Test
    fun `formats standard assignment filename and sanitizes illegal characters`() {
        val formatted = AssignmentFileNameFormatter.format(
            studentId = "20240101",
            studentName = "张三",
            assignmentTitle = "数据结构/实验三:二叉树*",
            extension = ".docx"
        )
        assertEquals("20240101-张三-数据结构_实验三_二叉树.docx", formatted)
    }
}
