package com.signalbox.domain.parser

import com.signalbox.domain.demo.DemoSignalRepository
import com.signalbox.domain.model.NotificationPayload
import com.signalbox.domain.model.SignalSource
import com.signalbox.domain.model.SignalType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDateTime

class NotificationAndXiaoQParserTest {

    private val ref = LocalDateTime.of(2026, 12, 16, 10, 0)
    private val extractor = NotificationTextExtractor()
    private val textParser = SignalTextParser(extractor)
    private val xiaoQParser = XiaoQBatchParser()

    @Test
    fun `notification extractor follows EXTRA_BIG_TEXT then EXTRA_MESSAGES then EXTRA_TEXT priority`() {
        val payloadBig = NotificationPayload(
            packageName = "com.tencent.mobileqq",
            title = "数据结构课程群",
            extraBigText = "@全体成员 实验三报告本周五23:59前提交到学习通，命名格式：学号-姓名-实验三",
            extraMessages = listOf("折叠消息1"),
            extraText = "折叠横幅...",
            receivedAt = ref
        )
        val resBig = extractor.extract(payloadBig)
        assertEquals("EXTRA_BIG_TEXT", resBig.usedField)
        assertTrue(resBig.isRelevantSignal)
        assertFalse(resBig.truncationAssessment.isSuspected)

        val payloadMsgs = NotificationPayload(
            packageName = "com.tencent.mm",
            title = "软件工程通知群",
            extraBigText = null,
            extraMessages = listOf("班长：@所有人 第4次作业明天18:00截止", "班长：请发到学习通"),
            extraText = "2条新消息",
            receivedAt = ref
        )
        val resMsgs = extractor.extract(payloadMsgs)
        assertEquals("EXTRA_MESSAGES", resMsgs.usedField)
        assertEquals(SignalSource.WECHAT, resMsgs.source)
        assertTrue(resMsgs.isRelevantSignal)
        assertFalse(resMsgs.truncationAssessment.isSuspected)
    }

    @Test
    fun `detects suspected truncation on trailing ellipsis or at-all without deadline`() {
        val truncated = DemoSignalRepository.sampleTruncatedQqNotification(ref)
        val item = textParser.parseNotification(truncated)
        assertNotNull(item)
        assertTrue(item!!.isTruncatedSuspected)
        assertNotNull(item.truncationHint)

        val atAllNoDeadline = NotificationPayload(
            packageName = "com.tencent.mobileqq",
            title = "计科2401班群",
            extraText = "@全体成员 关于本学期综合测评材料提交的重要通知",
            receivedAt = ref
        )
        val res = extractor.extract(atAllNoDeadline)
        assertTrue(res.isRelevantSignal)
        assertTrue(res.truncationAssessment.isSuspected)
    }

    @Test
    fun `ignores irrelevant casual chat notifications`() {
        val chatNoise = NotificationPayload(
            packageName = "com.tencent.mobileqq",
            title = "宿舍开黑群",
            extraText = "今晚吃什么，食堂二楼麻辣香锅走起",
            receivedAt = ref
        )
        val res = extractor.extract(chatNoise)
        assertFalse(res.isRelevantSignal)
    }

    @Test
    fun `parses XiaoQ clipboard output into structured signals`() {
        assertTrue(XiaoQPromptTemplates.DEFAULT_3_DAY_PROMPT.contains(XiaoQPromptTemplates.PROTOCOL_HEADER))
        assertTrue(xiaoQParser.isLikelyXiaoQOutput(DemoSignalRepository.sampleXiaoQClipboardText))

        val items = xiaoQParser.parse(DemoSignalRepository.sampleXiaoQClipboardText, ref)
        assertEquals(3, items.size)

        val first = items[0]
        assertEquals(SignalSource.QQ_XIAOQ, first.primarySource)
        assertEquals(SignalType.LAB, first.type)
        assertEquals(LocalDateTime.of(2026, 12, 18, 23, 59), first.deadline)
        assertEquals("学习通作业区", first.submissionInfo.method)
        assertEquals("学号-姓名-实验三", first.submissionInfo.namingTemplate)

        val second = items[1]
        assertEquals("se_ta@hbuas.edu.cn", second.submissionInfo.target)
        assertEquals(LocalDateTime.of(2026, 12, 17, 17, 30), second.deadline)

        val third = items[2]
        assertEquals(SignalType.REGISTRATION, third.type)
        assertEquals(null, third.submissionInfo.namingTemplate)
    }
}
