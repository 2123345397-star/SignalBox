package com.signalbox.domain.dedup

import com.signalbox.domain.model.DedupDecision
import com.signalbox.domain.model.SignalItem
import com.signalbox.domain.model.SignalSource
import com.signalbox.domain.model.SubmissionInfo
import com.signalbox.domain.parser.TextNormalizer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDateTime

class DedupEngineTest {

    private val engine = DedupEngine()
    private val ref = LocalDateTime.of(2026, 12, 16, 10, 0)

    private fun makeSignal(
        id: String,
        title: String,
        course: String,
        source: SignalSource,
        deadline: LocalDateTime?,
        raw: String,
        method: String? = null,
        naming: String? = null
    ): SignalItem {
        val normTitle = TextNormalizer.normalizeTitle(title)
        val normCourse = TextNormalizer.normalizeCourseOrGroup(course)
        return SignalItem(
            id = id,
            title = title,
            normalizedTitle = normTitle,
            courseOrGroup = course,
            normalizedCourse = normCourse,
            primarySource = source,
            sources = setOf(source),
            deadline = deadline,
            rawContent = raw,
            submissionInfo = SubmissionInfo(method = method, namingTemplate = naming),
            fingerprint = TextNormalizer.buildFingerprint(normTitle, normCourse, deadline),
            createdAt = ref,
            updatedAt = ref
        )
    }

    @Test
    fun `tier 1 AUTO_MERGE merges cross-source duplicate and preserves richer body and dual sources`() {
        val fromXuexitong = makeSignal(
            id = "x-1",
            title = "实验三",
            course = "数据结构",
            source = SignalSource.XUEXITONG,
            deadline = LocalDateTime.of(2026, 12, 18, 23, 59),
            raw = "数据结构实验三",
            method = "学习通"
        )
        val fromQq = makeSignal(
            id = "q-1",
            title = "【作业】数据结构实验报告3",
            course = "2026秋数据结构通知群",
            source = SignalSource.QQ,
            deadline = LocalDateTime.of(2026, 12, 18, 23, 0),
            raw = "@全体成员 请大家把数据结构实验报告3在周五晚23:00前交到学习通，附运行截图和源码。",
            method = "学习通",
            naming = "学号-姓名-实验3"
        )

        val result = engine.evaluate(fromQq, listOf(fromXuexitong))
        assertEquals(DedupDecision.AUTO_MERGE, result.decision)
        assertNotNull(result.mergedItem)
        val merged = result.mergedItem!!
        assertEquals(setOf(SignalSource.XUEXITONG, SignalSource.QQ), merged.sources)
        assertTrue(merged.rawContent.contains("附运行截图和源码"))
        assertEquals("学号-姓名-实验3", merged.submissionInfo.namingTemplate)
    }

    @Test
    fun `tier 2 SUSPECTED_UPDATE detects deadline extension and surfaces diff`() {
        val original = makeSignal(
            id = "x-2",
            title = "数据结构实验三",
            course = "数据结构",
            source = SignalSource.XUEXITONG,
            deadline = LocalDateTime.of(2026, 12, 18, 23, 59),
            raw = "实验三 12月18日截止",
            method = "学习通"
        )
        val extended = makeSignal(
            id = "q-2",
            title = "数据结构实验报告3",
            course = "数据结构学习群",
            source = SignalSource.QQ,
            deadline = LocalDateTime.of(2026, 12, 20, 23, 59),
            raw = "@全体成员 数据结构实验报告3延期至本周日23:59截止，统一命名格式：学号-姓名-实验3",
            method = "学习通",
            naming = "学号-姓名-实验3"
        )

        val result = engine.evaluate(extended, listOf(original))
        assertEquals(DedupDecision.SUSPECTED_UPDATE, result.decision)
        assertTrue(result.diffs.any { it.fieldName == "截止时间" })
        assertEquals(LocalDateTime.of(2026, 12, 20, 23, 59), result.mergedItem!!.deadline)
    }

    @Test
    fun `tier 3 PENDING_CONFIRM routes medium similarity for manual review instead of dropping`() {
        val existing = makeSignal(
            id = "s-1",
            title = "操作系统课设选题报告",
            course = "操作系统",
            source = SignalSource.QQ,
            deadline = LocalDateTime.of(2026, 12, 20, 20, 0),
            raw = "提交操作系统课设选题报告"
        )
        val incoming = makeSignal(
            id = "s-2",
            title = "操作系统课设分组名单",
            course = "操作系统通知群",
            source = SignalSource.WECHAT,
            deadline = LocalDateTime.of(2026, 12, 20, 22, 0),
            raw = "填写操作系统课设分组名单"
        )

        val result = engine.evaluate(incoming, listOf(existing))
        assertEquals(DedupDecision.PENDING_CONFIRM, result.decision)
    }

    @Test
    fun `KEEP_SEPARATE never merges different assignment numbers or different courses`() {
        val lab2 = makeSignal(
            id = "l-2",
            title = "数据结构实验2",
            course = "数据结构",
            source = SignalSource.XUEXITONG,
            deadline = LocalDateTime.of(2026, 12, 18, 23, 59),
            raw = "实验2"
        )
        val lab3 = makeSignal(
            id = "l-3",
            title = "数据结构实验3",
            course = "数据结构",
            source = SignalSource.XUEXITONG,
            deadline = LocalDateTime.of(2026, 12, 18, 23, 59),
            raw = "实验3"
        )

        val result = engine.evaluate(lab3, listOf(lab2))
        assertEquals(DedupDecision.KEEP_SEPARATE, result.decision)
    }
}
