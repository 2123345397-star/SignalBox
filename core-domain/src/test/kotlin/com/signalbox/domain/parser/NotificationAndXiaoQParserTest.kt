package com.signalbox.domain.parser

import com.signalbox.domain.demo.DemoSignalRepository
import com.signalbox.domain.model.NotificationPayload
import com.signalbox.domain.model.SignalSource
import com.signalbox.domain.model.SignalType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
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
            extraText = "@全体成员 请各位同学认真阅读本学期综合测评加分细则及评优推荐办法，如有疑问请联系辅导员",
            receivedAt = ref
        )
        val res = extractor.extract(atAllNoDeadline)
        assertTrue(res.isRelevantSignal)
        assertTrue(res.truncationAssessment.isSuspected)
    }

    @Test
    fun `ignores irrelevant casual chat even when group title contains signal keywords`() {
        val chatNoise = NotificationPayload(
            packageName = "com.tencent.mobileqq",
            title = "数据结构实验群",
            extraText = "今晚吃什么，食堂二楼麻辣香锅走起",
            receivedAt = ref
        )
        val res = extractor.extract(chatNoise)
        assertFalse(res.isRelevantSignal)

        val homeworkGroupChat = NotificationPayload(
            packageName = "com.tencent.mm",
            title = "软件工程作业通知群",
            extraText = "哈哈哈今天天气真不错",
            receivedAt = ref
        )
        assertFalse(extractor.extract(homeworkGroupChat).isRelevantSignal)
    }

    @Test
    fun `captures notification when at-mention tag appears in title`() {
        val atInTitleNoDeadline = NotificationPayload(
            packageName = "com.tencent.mobileqq",
            title = "[有人@我] 计科2401班群",
            extraText = "请各位同学尽快查看群文件",
            receivedAt = ref
        )
        val res = extractor.extract(atInTitleNoDeadline)
        assertTrue(res.isRelevantSignal)
        assertTrue(res.matchedKeywords.contains("[有人@我]"))
        assertTrue(res.truncationAssessment.isSuspected)
    }

    @Test
    fun `ignores unsupported notification packages without falling back to QQ`() {
        val unknownPkg = NotificationPayload(
            packageName = "com.example.shopping",
            title = "促销提醒",
            extraText = "@全体成员 作业实验明天23:59截止提交",
            receivedAt = ref
        )
        val res = extractor.extract(unknownPkg)
        assertFalse(res.isRelevantSignal)
        assertNull(res.source)
        assertNull(textParser.parseNotification(unknownPkg))
        assertFalse(NotificationTextExtractor.isSupportedPackage("com.example.shopping"))
        assertTrue(NotificationTextExtractor.isSupportedPackage("com.tencent.mobileqq"))
        assertTrue(NotificationTextExtractor.isSupportedPackage("com.tencent.mm"))
        assertTrue(NotificationTextExtractor.isSupportedPackage("com.chaoxing.mobile"))
    }

    @Test
    fun `parses XiaoQ clipboard output and rejects markdown separators or plain 3-column text`() {
        assertTrue(XiaoQPromptTemplates.DEFAULT_3_DAY_PROMPT.contains(XiaoQPromptTemplates.PROTOCOL_HEADER))
        assertTrue(xiaoQParser.isLikelyXiaoQOutput(DemoSignalRepository.sampleXiaoQClipboardText))
        assertFalse(xiaoQParser.isLikelyXiaoQOutput("|---|---|---|"))
        assertFalse(xiaoQParser.isLikelyXiaoQOutput("| --- | --- | --- | --- |"))
        assertFalse(xiaoQParser.isLikelyXiaoQOutput("苹果 | 香蕉 | 橘子"))
        assertFalse(xiaoQParser.isLikelyXiaoQOutput("姓名 | 学号 | 班级 | 手机"))
        assertTrue(xiaoQParser.isLikelyXiaoQOutput("数据结构实验三｜本周五23:59｜学习通"))
        assertTrue(xiaoQParser.isLikelyXiaoQOutput("英语四级口语报名｜无｜教务系统"))
        assertTrue(xiaoQParser.isLikelyXiaoQOutput("数据结构实验三｜待通知｜学习通｜学号-姓名-实验三"))

        val tbdItems = xiaoQParser.parse("数据结构实验三｜待通知｜学习通｜学号-姓名-实验三", ref)
        assertEquals(1, tbdItems.size)
        assertNull(tbdItems[0].deadline)
        assertNull(tbdItems[0].deadlineText)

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

    @Test
    fun `strips QQ and WeChat friend names and ignores casual homework chatter`() {
        val casualFriendChat = NotificationPayload(
            packageName = "com.tencent.mm",
            title = "室友小明",
            extraText = "小明: 你高数作业写完了吗，借我参考一下",
            receivedAt = ref
        )
        assertNull(textParser.parseNotification(casualFriendChat))

        val friendHomeworkNotice = NotificationPayload(
            packageName = "com.tencent.mobileqq",
            title = "张三(2条新消息)",
            extraText = "张三：计算机网络实验报告本周五23:59前提交到学习通",
            receivedAt = ref
        )
        val parsedFriend = textParser.parseNotification(friendHomeworkNotice)
        assertNotNull(parsedFriend)
        assertEquals("", parsedFriend!!.courseOrGroup)
        assertFalse(parsedFriend.title.contains("张三"))
        assertTrue(parsedFriend.title.contains("实验报告"))
        assertTrue(parsedFriend.summary.contains("要做："))
        assertTrue(parsedFriend.summary.contains("截止："))
        assertTrue(parsedFriend.summary.contains("方式：学习通"))
        assertFalse(parsedFriend.summary.contains("张三"))

        val groupNotice = NotificationPayload(
            packageName = "com.tencent.mobileqq",
            title = "计科2401班群(3条新消息)",
            extraText = "班长: 操作系统第4次作业明天18:00截止",
            receivedAt = ref
        )
        val parsedGroup = textParser.parseNotification(groupNotice)
        assertNotNull(parsedGroup)
        assertEquals("计科2401班群", parsedGroup!!.courseOrGroup)
        assertFalse(parsedGroup.title.contains("班长"))
    }

    @Test
    fun `mightContainSignalKeyword fast prefilter skips chatter and matches relevant cues`() {
        assertFalse(NotificationTextExtractor.mightContainSignalKeyword("数据结构作业群", "今晚吃什么，食堂走起"))
        assertFalse(NotificationTextExtractor.mightContainSignalKeyword("室友小明", "好的收到谢谢"))
        assertTrue(NotificationTextExtractor.mightContainSignalKeyword("[有人@我] 计科2401班群", "看下群文件"))
        assertTrue(NotificationTextExtractor.mightContainSignalKeyword("计科2401班群", "@全体成员 请尽快查看"))
        assertTrue(NotificationTextExtractor.mightContainSignalKeyword("计科2401班群", "本周五截止提交"))
        assertTrue(NotificationTextExtractor.mightContainSignalKeyword("计科2401班群", "明天记得交作业"))

        val samples = listOf(
            NotificationPayload("com.tencent.mobileqq", "数据结构作业群", extraText = "今晚吃什么，食堂走起", receivedAt = ref),
            NotificationPayload("com.tencent.mm", "室友小明", extraText = "好的收到谢谢", receivedAt = ref),
            NotificationPayload("com.tencent.mobileqq", "[有人@我] 计科2401班群", extraText = "看下群文件", receivedAt = ref),
            NotificationPayload("com.tencent.mobileqq", "计科2401班群", extraText = "@全体成员 请尽快查看", receivedAt = ref),
            NotificationPayload("com.tencent.mobileqq", "计科2401班群", extraText = "本周五23:59截止提交", receivedAt = ref),
            NotificationPayload("com.tencent.mobileqq", "计科2401班群", extraText = "明天交作业", receivedAt = ref)
        )
        for (sample in samples) {
            val extracted = extractor.extract(sample)
            val prefilter = NotificationTextExtractor.mightContainSignalKeyword(
                sample.title,
                sample.extraBigText ?: sample.extraText.orEmpty()
            )
            if (extracted.isRelevantSignal) {
                assertTrue(prefilter, "Prefilter must never drop a relevant notification: ${sample.title} / ${sample.extraText}")
            }
        }
    }
}
