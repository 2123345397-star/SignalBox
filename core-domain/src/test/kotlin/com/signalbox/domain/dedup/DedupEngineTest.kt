package com.signalbox.domain.dedup

import com.signalbox.domain.model.DedupDecision
import com.signalbox.domain.model.SignalItem
import com.signalbox.domain.model.SignalSource
import com.signalbox.domain.model.SignalStatus
import com.signalbox.domain.model.SubmissionInfo
import com.signalbox.domain.parser.TextNormalizer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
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
        deadlineText: String? = null,
        method: String? = null,
        target: String? = null,
        naming: String? = null,
        isTruncatedSuspected: Boolean = false,
        truncationHint: String? = null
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
            deadlineText = deadlineText,
            rawContent = raw,
            submissionInfo = SubmissionInfo(method = method, target = target, namingTemplate = naming),
            isTruncatedSuspected = isTruncatedSuspected,
            truncationHint = truncationHint,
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
            deadlineText = "12月18日23:59",
            method = "学习通"
        )
        val fromQq = makeSignal(
            id = "q-1",
            title = "【作业】数据结构实验报告3",
            course = "2026秋数据结构通知群",
            source = SignalSource.QQ,
            deadline = LocalDateTime.of(2026, 12, 18, 23, 0),
            raw = "@全体成员 请大家把数据结构实验报告3在周五晚23:00前交到学习通，附运行截图和源码。",
            deadlineText = "周五晚23:00",
            method = "学习通",
            naming = "学号-姓名-实验3"
        )

        val result = engine.evaluate(fromQq, listOf(fromXuexitong))
        assertEquals(DedupDecision.AUTO_MERGE, result.decision)
        assertNotNull(result.mergedItem)
        val merged = result.mergedItem!!
        assertEquals(setOf(SignalSource.XUEXITONG, SignalSource.QQ), merged.sources)
        assertTrue(merged.rawContent.contains("附运行截图和源码"))
        assertEquals(LocalDateTime.of(2026, 12, 18, 23, 0), merged.deadline)
        assertEquals("周五晚23:00", merged.deadlineText)
        assertEquals("学号-姓名-实验3", merged.submissionInfo.namingTemplate)

        // 当首选正文侧缺少截止时间时，回退到另一侧的截止时间
        val richerNoDeadline = makeSignal(
            id = "q-1b",
            title = "【作业】数据结构实验报告3",
            course = "2026秋数据结构通知群",
            source = SignalSource.QQ,
            deadline = null,
            raw = "@全体成员 请大家把数据结构实验报告3交到学习通，附运行截图、源码和说明文档。",
            method = "学习通"
        )
        val fallbackMerged = engine.evaluate(richerNoDeadline, listOf(fromXuexitong)).mergedItem!!
        assertEquals(richerNoDeadline.rawContent, fallbackMerged.rawContent)
        assertEquals(LocalDateTime.of(2026, 12, 18, 23, 59), fallbackMerged.deadline)
        assertEquals("12月18日23:59", fallbackMerged.deadlineText)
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

        val dsLab3 = makeSignal(
            id = "ds-3",
            title = "实验三",
            course = "2026秋季学期数据结构群",
            source = SignalSource.XUEXITONG,
            deadline = LocalDateTime.of(2026, 12, 18, 23, 59),
            raw = "数据结构实验三"
        )
        val osLab3 = makeSignal(
            id = "os-3",
            title = "实验三",
            course = "2026春季学期操作系统课程群",
            source = SignalSource.QQ,
            deadline = LocalDateTime.of(2026, 12, 18, 23, 59),
            raw = "操作系统实验三"
        )
        assertEquals("数据结构", dsLab3.normalizedCourse)
        assertEquals("操作系统", osLab3.normalizedCourse)
        assertEquals("数据结构", TextNormalizer.normalizeCourseOrGroup("2026-2027学年第一学期数据结构通知群"))
        assertEquals("数据结构", TextNormalizer.normalizeCourseOrGroup("2026年秋季学期数据结构群"))
        assertEquals(DedupDecision.KEEP_SEPARATE, engine.evaluate(osLab3, listOf(dsLab3)).decision)
    }

    @Test
    fun `SUSPECTED_UPDATE detects 2h59m deadline delta and submission target email change`() {
        val existing = makeSignal(
            id = "u-1",
            title = "软件工程第4次作业",
            course = "软件工程",
            source = SignalSource.QQ,
            deadline = LocalDateTime.of(2026, 12, 18, 23, 59),
            raw = "软件工程第4次作业 12月18日23:59前发邮箱 old_ta@hbuas.edu.cn",
            method = "邮箱",
            target = "old_ta@hbuas.edu.cn"
        )
        val earlierDeadline = makeSignal(
            id = "u-2",
            title = "软件工程第4次作业",
            course = "软件工程通知群",
            source = SignalSource.WECHAT,
            deadline = LocalDateTime.of(2026, 12, 18, 21, 0), // 相差 2h59m = 179m > 120m
            raw = "软件工程第4次作业提前到12月18日21:00截止",
            method = "邮箱",
            target = "old_ta@hbuas.edu.cn"
        )
        val deadlineResult = engine.evaluate(earlierDeadline, listOf(existing))
        assertEquals(DedupDecision.SUSPECTED_UPDATE, deadlineResult.decision)
        assertTrue(deadlineResult.diffs.any { it.fieldName == "截止时间" })

        val changedEmail = makeSignal(
            id = "u-3",
            title = "软件工程第4次作业",
            course = "软件工程通知群",
            source = SignalSource.WECHAT,
            deadline = LocalDateTime.of(2026, 12, 18, 23, 59),
            raw = "软件工程第4次作业改发邮箱 new_ta@hbuas.edu.cn",
            method = "邮箱",
            target = "new_ta@hbuas.edu.cn"
        )
        val emailResult = engine.evaluate(changedEmail, listOf(existing))
        assertEquals(DedupDecision.SUSPECTED_UPDATE, emailResult.decision)
        assertTrue(emailResult.diffs.any { it.fieldName == "提交目标" && it.oldValue == "old_ta@hbuas.edu.cn" && it.newValue == "new_ta@hbuas.edu.cn" })
        assertEquals("new_ta@hbuas.edu.cn", emailResult.mergedItem!!.submissionInfo.target)
    }

    @Test
    fun `AUTO_MERGE prefers non-truncated raw body and preserves truncation state consistently`() {
        val completeShort = makeSignal(
            id = "t-1",
            title = "数据结构实验三",
            course = "数据结构",
            source = SignalSource.XUEXITONG,
            deadline = LocalDateTime.of(2026, 12, 18, 23, 59),
            raw = "数据结构实验三完整正文",
            isTruncatedSuspected = false
        )
        val truncatedLong = makeSignal(
            id = "t-2",
            title = "数据结构实验三",
            course = "数据结构群",
            source = SignalSource.QQ,
            deadline = LocalDateTime.of(2026, 12, 18, 23, 59),
            raw = "@全体成员 这是一条更长但是末尾被系统折叠截断的数据结构实验三群通知预览内容...",
            isTruncatedSuspected = true,
            truncationHint = "建议复制全文"
        )

        val mergedWithComplete = engine.evaluate(truncatedLong, listOf(completeShort)).mergedItem!!
        assertEquals(completeShort.rawContent, mergedWithComplete.rawContent)
        assertFalse(mergedWithComplete.isTruncatedSuspected)
        assertNull(mergedWithComplete.truncationHint)

        val truncatedA = makeSignal(
            id = "t-3",
            title = "操作系统实验一",
            course = "操作系统",
            source = SignalSource.QQ,
            deadline = LocalDateTime.of(2026, 12, 18, 23, 59),
            raw = "操作系统实验一12月18日截止...",
            isTruncatedSuspected = true,
            truncationHint = "提示A"
        )
        val truncatedB = makeSignal(
            id = "t-4",
            title = "操作系统实验一",
            course = "操作系统群",
            source = SignalSource.WECHAT,
            deadline = LocalDateTime.of(2026, 12, 18, 23, 59),
            raw = "@全体成员 操作系统实验一12月18日23:59截止，请按要求附实验截图和代码说明...",
            isTruncatedSuspected = true,
            truncationHint = "提示B"
        )

        val mergedBothTruncated = engine.evaluate(truncatedB, listOf(truncatedA)).mergedItem!!
        assertEquals(truncatedB.rawContent, mergedBothTruncated.rawContent)
        assertTrue(mergedBothTruncated.isTruncatedSuspected)
        assertEquals("提示B", mergedBothTruncated.truncationHint)
    }

    @Test
    fun `matches completed task on high similarity without reviving unless deadline or redo changed`() {
        val completed = makeSignal(
            id = "c-1",
            title = "数据结构实验三",
            course = "数据结构",
            source = SignalSource.XUEXITONG,
            deadline = LocalDateTime.of(2026, 12, 18, 23, 59),
            raw = "数据结构实验三",
            method = "学习通"
        ).copy(status = SignalStatus.COMPLETED)

        // 1. 高匹配且无实质变更 -> AUTO_MERGE，合并来源与正文，保持 COMPLETED 不复活
        val duplicateNotice = makeSignal(
            id = "c-2",
            title = "数据结构实验报告3",
            course = "数据结构通知群",
            source = SignalSource.QQ,
            deadline = LocalDateTime.of(2026, 12, 18, 23, 0),
            raw = "@全体成员 数据结构实验报告3今晚23:00截止，请确认提交成功。",
            method = "学习通"
        )
        val autoMerged = engine.evaluate(duplicateNotice, listOf(completed))
        assertEquals(DedupDecision.AUTO_MERGE, autoMerged.decision)
        assertNotNull(autoMerged.mergedItem)
        assertEquals(SignalStatus.COMPLETED, autoMerged.mergedItem!!.status)
        assertEquals(setOf(SignalSource.XUEXITONG, SignalSource.QQ), autoMerged.mergedItem!!.sources)
        assertTrue(autoMerged.mergedItem!!.rawContent.contains("请确认提交成功"))

        // 2. 高匹配且截止时间延后 -> SUSPECTED_UPDATE
        val extendedNotice = makeSignal(
            id = "c-3",
            title = "数据结构实验三",
            course = "数据结构",
            source = SignalSource.QQ,
            deadline = LocalDateTime.of(2026, 12, 21, 23, 59),
            raw = "数据结构实验三延期至12月21日23:59，之前提交不完整的请修改",
            method = "学习通"
        )
        val extendedResult = engine.evaluate(extendedNotice, listOf(completed))
        assertEquals(DedupDecision.SUSPECTED_UPDATE, extendedResult.decision)
        assertTrue(extendedResult.diffs.any { it.fieldName == "截止时间" })
        assertEquals(SignalStatus.PENDING, extendedResult.mergedItem!!.status)

        // 3. 高匹配且被打回重做（即使截止时间未变）-> SUSPECTED_UPDATE
        val redoNotice = makeSignal(
            id = "c-4",
            title = "数据结构实验三",
            course = "数据结构",
            source = SignalSource.XUEXITONG,
            deadline = LocalDateTime.of(2026, 12, 18, 23, 59),
            raw = "【数据结构】数据结构实验三（打回重做）截止：2026-12-18 23:59",
            method = "学习通"
        )
        val redoResult = engine.evaluate(redoNotice, listOf(completed))
        assertEquals(DedupDecision.SUSPECTED_UPDATE, redoResult.decision)
        assertTrue(redoResult.diffs.any { it.fieldName == "任务状态" })
        assertEquals(SignalStatus.PENDING, redoResult.mergedItem!!.status)

        // 4. 与 COMPLETED 仅中等相似度 -> KEEP_SEPARATE（不弹待合并骚扰）
        val mediumOnly = makeSignal(
            id = "c-5",
            title = "数据结构课设分组名单",
            course = "数据结构通知群",
            source = SignalSource.WECHAT,
            deadline = LocalDateTime.of(2026, 12, 18, 22, 0),
            raw = "提交数据结构课设分组名单"
        )
        assertEquals(DedupDecision.KEEP_SEPARATE, engine.evaluate(mediumOnly, listOf(completed)).decision)
    }
}
