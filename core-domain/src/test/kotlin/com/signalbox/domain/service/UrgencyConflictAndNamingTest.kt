package com.signalbox.domain.service

import com.signalbox.domain.demo.DemoSignalRepository
import com.signalbox.domain.model.SignalItem
import com.signalbox.domain.model.SignalSource
import com.signalbox.domain.model.UrgencyLevel
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDateTime

class UrgencyConflictAndNamingTest {

    private val ref = LocalDateTime.of(2026, 12, 16, 10, 0)

    private fun makeItem(id: String, deadline: LocalDateTime) = SignalItem(
        id = id,
        title = "任务$id",
        normalizedTitle = "任务$id",
        primarySource = SignalSource.QQ,
        deadline = deadline,
        createdAt = ref,
        updatedAt = ref
    )

    @Test
    fun `demo dataset matches deadlineText timestamps, sorts by urgency and detects same-day DDL conflict`() {
        val demo = DemoSignalRepository.sampleSignals(ref)
        val d1 = demo.first { it.id == "demo-1" }
        val d2 = demo.first { it.id == "demo-2" }
        assertEquals(LocalDateTime.of(2026, 12, 17, 23, 59), d1.deadline)
        assertEquals(LocalDateTime.of(2026, 12, 17, 21, 59), d2.deadline)

        val sorted = UrgencyAndConflictCalculator.sortByUrgency(demo, ref)
        assertEquals("demo-2", sorted.first().id)
        assertEquals(UrgencyLevel.SOON_72H, UrgencyAndConflictCalculator.classifyUrgency(sorted.first(), ref))

        val lateNightRef = LocalDateTime.of(2026, 12, 16, 22, 30)
        assertEquals(UrgencyLevel.CRITICAL_24H, UrgencyAndConflictCalculator.classifyUrgency(d2, lateNightRef))

        val conflicts = UrgencyAndConflictCalculator.detectConflicts(demo)
        assertEquals(1, conflicts.size)
        assertTrue(conflicts.first().signalIds.containsAll(listOf("demo-1", "demo-2")))
    }

    @Test
    fun `classifyUrgency uses exact boundaries without hour truncation`() {
        val exact24h = makeItem("u-24", ref.plusHours(24))
        val over24h = makeItem("u-2459", ref.plusHours(24).plusMinutes(59))
        val exact72h = makeItem("u-72", ref.plusHours(72))
        val over72h = makeItem("u-7201", ref.plusHours(72).plusMinutes(1))

        assertEquals(UrgencyLevel.CRITICAL_24H, UrgencyAndConflictCalculator.classifyUrgency(exact24h, ref))
        assertEquals(UrgencyLevel.SOON_72H, UrgencyAndConflictCalculator.classifyUrgency(over24h, ref))
        assertEquals(UrgencyLevel.SOON_72H, UrgencyAndConflictCalculator.classifyUrgency(exact72h, ref))
        assertEquals(UrgencyLevel.UPCOMING, UrgencyAndConflictCalculator.classifyUrgency(over72h, ref))
    }

    @Test
    fun `detectConflicts catches cross-midnight 6h window and avoids 6h59m false positive`() {
        val crossMidnight = listOf(
            makeItem("cm-1", LocalDateTime.of(2026, 12, 18, 23, 0)),
            makeItem("cm-2", LocalDateTime.of(2026, 12, 19, 1, 0))
        )
        val crossConflicts = UrgencyAndConflictCalculator.detectConflicts(crossMidnight)
        assertEquals(1, crossConflicts.size)
        assertEquals(listOf("cm-1", "cm-2"), crossConflicts.first().signalIds)
        assertEquals(2L, crossConflicts.first().windowHours)

        val outsideCrossMidnight = listOf(
            makeItem("out-1", LocalDateTime.of(2026, 12, 18, 23, 0)),
            makeItem("out-2", LocalDateTime.of(2026, 12, 19, 5, 59))
        )
        assertTrue(UrgencyAndConflictCalculator.detectConflicts(outsideCrossMidnight).isEmpty())

        val sameDayOver6h = listOf(
            makeItem("sd-1", LocalDateTime.of(2026, 12, 18, 10, 0)),
            makeItem("sd-2", LocalDateTime.of(2026, 12, 18, 16, 59))
        )
        val sameDayConflicts = UrgencyAndConflictCalculator.detectConflicts(sameDayOver6h)
        assertEquals(1, sameDayConflicts.size)
        assertFalse(sameDayConflicts.first().description.contains("高密撞车"))
        assertEquals(7L, sameDayConflicts.first().windowHours)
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

    @Test
    fun `returns empty string when sanitized base name is empty even with extension`() {
        assertEquals(
            "",
            AssignmentFileNameFormatter.format(
                studentId = "",
                studentName = "   ",
                assignmentTitle = "",
                extension = ".pdf"
            )
        )
        assertEquals(
            "",
            AssignmentFileNameFormatter.format(
                studentId = "",
                studentName = "",
                assignmentTitle = "/*?:<>|",
                extension = "docx"
            )
        )
        assertEquals(
            "",
            AssignmentFileNameFormatter.format(
                studentId = "",
                studentName = "",
                assignmentTitle = "",
                template = "{studentId}+{name}+{title}",
                extension = ".zip"
            )
        )
    }

    @Test
    fun `sanitizes illegal characters and leading dots in extension`() {
        assertEquals(
            "20240101-张三-实验报告.pdf",
            AssignmentFileNameFormatter.format(
                studentId = "20240101",
                studentName = "张三",
                assignmentTitle = "实验报告",
                extension = "..p/d*f?: "
            )
        )
        assertEquals(
            "20240101-张三-实验报告",
            AssignmentFileNameFormatter.format(
                studentId = "20240101",
                studentName = "张三",
                assignmentTitle = "实验报告",
                extension = ".../*?"
            )
        )
        assertEquals(
            "20240101-张三-C++实验.docx",
            AssignmentFileNameFormatter.format(
                studentId = "20240101",
                studentName = "张三",
                assignmentTitle = "C++实验",
                extension = " .d o c x "
            )
        )
    }

    @Test
    fun `resolveTemplate parses chinese and english teacher naming hints while preserving separators`() {
        assertEquals(
            "{studentId}+{name}+{title}",
            AssignmentFileNameFormatter.resolveTemplate("学号+姓名+实验名称")
        )
        assertEquals(
            "{class}_{studentId}_{name}_{title}",
            AssignmentFileNameFormatter.resolveTemplate("班级_学号_姓名_作业名")
        )
        assertEquals(
            "{course}-{name}-{studentId}-{title}",
            AssignmentFileNameFormatter.resolveTemplate("课程-姓名-学号-标题")
        )
        assertEquals(
            "{course}-{studentId}-{name}-{title}",
            AssignmentFileNameFormatter.resolveTemplate("课程名-studentId-name-实验名.docx")
        )
        assertEquals(
            "{studentId}-{name}-实验三",
            AssignmentFileNameFormatter.resolveTemplate("{studentId}-{name}-实验三")
        )
        assertEquals(
            "{studentId}-{name}-C++实验",
            AssignmentFileNameFormatter.resolveTemplate("学号-姓名-C++实验")
        )
        assertEquals(
            "{studentId}-{name}-{title}",
            AssignmentFileNameFormatter.resolveTemplate("提交格式：学号-姓名-作业名")
        )
        assertEquals(
            "{studentId}-{name}-{title}",
            AssignmentFileNameFormatter.resolveTemplate("命名格式为：学号-姓名-作业名")
        )
    }

    @Test
    fun `format does not re-expand placeholders in field values and omits empty placeholder separators`() {
        assertEquals(
            "20240101-张三-实验{课程}",
            AssignmentFileNameFormatter.format(
                studentId = "20240101",
                studentName = "张三",
                assignmentTitle = "实验{课程}",
                courseName = "数据结构"
            )
        )
        assertEquals(
            "张三+实验",
            AssignmentFileNameFormatter.format(
                studentId = "",
                studentName = "张三",
                assignmentTitle = "实验",
                template = "{studentId}+{name}+{title}"
            )
        )
        assertEquals(
            "20240101+实验",
            AssignmentFileNameFormatter.format(
                studentId = "20240101",
                studentName = "",
                assignmentTitle = "实验",
                template = "{studentId}+{name}+{title}"
            )
        )
        assertEquals(
            "计科_张三_实验",
            AssignmentFileNameFormatter.format(
                studentId = "",
                studentName = "张三",
                assignmentTitle = "实验",
                className = "计科",
                template = "{class}_{studentId}_{name}_{title}"
            )
        )
        assertEquals(
            "2024+实验",
            AssignmentFileNameFormatter.format(
                studentId = "",
                studentName = "",
                assignmentTitle = "实验",
                template = "2024+{studentId}+{title}"
            )
        )
        assertEquals(
            "计科_张三_实验",
            AssignmentFileNameFormatter.format(
                studentId = "",
                studentName = "张三",
                assignmentTitle = "实验",
                template = "计科_{studentId}_{name}_{title}"
            )
        )
        assertEquals(
            "",
            AssignmentFileNameFormatter.format(
                studentId = "",
                studentName = "",
                assignmentTitle = "...",
                extension = ".docx"
            )
        )
    }

    @Test
    fun `resolveTemplate falls back safely when hint is empty, too long, or unrecognized`() {
        val customDefault = "{class}-{studentId}-{name}-{title}"
        assertEquals(customDefault, AssignmentFileNameFormatter.resolveTemplate(null, customDefault))
        assertEquals(customDefault, AssignmentFileNameFormatter.resolveTemplate("   ", customDefault))
        assertEquals(customDefault, AssignmentFileNameFormatter.resolveTemplate("请按要求提交作业", customDefault))
        assertEquals(
            customDefault,
            AssignmentFileNameFormatter.resolveTemplate("其他说明：学号-姓名-作业名", customDefault)
        )
        assertEquals(
            customDefault,
            AssignmentFileNameFormatter.resolveTemplate("其他说明 学号-姓名-作业名", customDefault)
        )
        assertEquals(
            customDefault,
            AssignmentFileNameFormatter.resolveTemplate("学号-姓名-".repeat(15), customDefault)
        )
        assertEquals(
            AssignmentFileNameFormatter.DEFAULT_TEMPLATE,
            AssignmentFileNameFormatter.resolveTemplate("无", "   ")
        )
    }
}
