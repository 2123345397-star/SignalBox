package com.signalbox.domain.parser

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.LocalDateTime

class ChineseDateTimeParserTest {

    // 基准时间：2026-12-16（周三）10:00
    private val ref = LocalDateTime.of(2026, 12, 16, 10, 0)

    @Test
    fun `parses absolute full date with colon time`() {
        val parsed = ChineseDateTimeParser.parse("请于 2026-12-25 18:30 前提交到学习通", ref)
        assertNotNull(parsed)
        assertEquals(LocalDateTime.of(2026, 12, 25, 18, 30), parsed!!.dateTime)
    }

    @Test
    fun `parses relative days with Chinese clock`() {
        val tomorrow = ChineseDateTimeParser.parse("明天下午5点半前发邮箱", ref)
        assertNotNull(tomorrow)
        assertEquals(LocalDateTime.of(2026, 12, 17, 17, 30), tomorrow!!.dateTime)

        val tonight = ChineseDateTimeParser.parse("今晚23:59截止", ref)
        assertNotNull(tonight)
        assertEquals(LocalDateTime.of(2026, 12, 16, 23, 59), tonight!!.dateTime)

        val afterTomorrow = ChineseDateTimeParser.parse("后天晚8点前上交", ref)
        assertNotNull(afterTomorrow)
        assertEquals(LocalDateTime.of(2026, 12, 18, 20, 0), afterTomorrow!!.dateTime)
    }

    @Test
    fun `parses this week and next week weekdays`() {
        val thisFriday = ChineseDateTimeParser.parse("本周五23:59截止", ref)
        assertNotNull(thisFriday)
        assertEquals(LocalDateTime.of(2026, 12, 18, 23, 59), thisFriday!!.dateTime)

        val nextMonday = ChineseDateTimeParser.parse("下周一上午9点交纸质版", ref)
        assertNotNull(nextMonday)
        assertEquals(LocalDateTime.of(2026, 12, 21, 9, 0), nextMonday!!.dateTime)

        // 基准是周三，裸写“周二”应自动滚到下周二
        val nextTuesday = ChineseDateTimeParser.parse("周二前完成", ref)
        assertNotNull(nextTuesday)
        assertEquals(LocalDateTime.of(2026, 12, 22, 23, 59), nextTuesday!!.dateTime)
    }

    @Test
    fun `rolls month-day across year boundary when in December referencing January`() {
        val parsed = ChineseDateTimeParser.parse("1月5日 12:00 截止", ref)
        assertNotNull(parsed)
        assertEquals(LocalDateTime.of(2027, 1, 5, 12, 0), parsed!!.dateTime)
    }

    @Test
    fun `returns null when text has no date`() {
        assertNull(ChineseDateTimeParser.parse("请大家认真复习数据结构", ref))
    }

    @Test
    fun `prefers deadline date in multi-date text and never steals time across dates`() {
        val publishAndDeadline = ChineseDateTimeParser.parse("12月20日发布，12月25日23:59截止", ref)
        assertNotNull(publishAndDeadline)
        assertEquals(LocalDateTime.of(2026, 12, 25, 23, 59), publishAndDeadline!!.dateTime)

        val todayAndTomorrow = ChineseDateTimeParser.parse("今天发通知，明天截止", ref)
        assertNotNull(todayAndTomorrow)
        assertEquals(LocalDateTime.of(2026, 12, 17, 23, 59), todayAndTomorrow!!.dateTime)

        // 截止日期在前的场景：不能越过下一个日期候选去偷取 18:00
        val deadlineBeforePublish = ChineseDateTimeParser.parse("12月20日截止，12月25日18:00公布成绩", ref)
        assertNotNull(deadlineBeforePublish)
        assertEquals(LocalDateTime.of(2026, 12, 20, 23, 59), deadlineBeforePublish!!.dateTime)

        // 括号分隔与无标点紧邻场景：前一个日期的截止语境不得泄漏给后一个日期
        val parenthesizedSecondDate = ChineseDateTimeParser.parse("12月20日截止（12月25日18:00公布成绩）", ref)
        assertNotNull(parenthesizedSecondDate)
        assertEquals(LocalDateTime.of(2026, 12, 20, 23, 59), parenthesizedSecondDate!!.dateTime)

        val spaceSeparatedSecondDate = ChineseDateTimeParser.parse("12月20日截止 12月25日18:00公布成绩", ref)
        assertNotNull(spaceSeparatedSecondDate)
        assertEquals(LocalDateTime.of(2026, 12, 20, 23, 59), spaceSeparatedSecondDate!!.dateTime)

        // 前候选命中紧随 afterCue、后候选仅命中模糊 beforeCue 时，优先保留 afterCue 候选
        val afterCueBeatsBeforeCue = ChineseDateTimeParser.parse("12月20日截止，最晚12月25日公布成绩", ref)
        assertNotNull(afterCueBeatsBeforeCue)
        assertEquals(LocalDateTime.of(2026, 12, 20, 23, 59), afterCueBeatsBeforeCue!!.dateTime)

        // 无明显截止语境时取最后一个日期候选，避免取到发布日期
        val noExplicitCue = ChineseDateTimeParser.parse("12月20日布置，12月25日18:00收齐", ref)
        assertNotNull(noExplicitCue)
        assertEquals(LocalDateTime.of(2026, 12, 25, 18, 0), noExplicitCue!!.dateTime)
    }

    @Test
    fun `inherits implied evening or morning period from relative date tokens`() {
        val tonightEight = ChineseDateTimeParser.parse("今晚8点前提交", ref)
        assertNotNull(tonightEight)
        assertEquals(LocalDateTime.of(2026, 12, 16, 20, 0), tonightEight!!.dateTime)

        val tomorrowNight = ChineseDateTimeParser.parse("明晚8:30截止", ref)
        assertNotNull(tomorrowNight)
        assertEquals(LocalDateTime.of(2026, 12, 17, 20, 30), tomorrowNight!!.dateTime)

        val tomorrowMorning = ChineseDateTimeParser.parse("明早8点交纸质版", ref)
        assertNotNull(tomorrowMorning)
        assertEquals(LocalDateTime.of(2026, 12, 17, 8, 0), tomorrowMorning!!.dateTime)
    }

    @Test
    fun `ignores chapter numbers, versions, and decimal scores while parsing valid separator dates`() {
        assertNull(ChineseDateTimeParser.parse("完成实验1.2报告", ref))
        assertNull(ChineseDateTimeParser.parse("预习第3-4章内容", ref))
        assertNull(ChineseDateTimeParser.parse("本次测验总分10.5分", ref))
        assertNull(ChineseDateTimeParser.parse("请升级客户端至 v2.1.3 后使用", ref))

        val slashDate = ChineseDateTimeParser.parse("请于12/25前提交实验1.2", ref)
        assertNotNull(slashDate)
        assertEquals(LocalDateTime.of(2026, 12, 25, 23, 59), slashDate!!.dateTime)

        val dotDate = ChineseDateTimeParser.parse("12.25 18:00 截止", ref)
        assertNotNull(dotDate)
        assertEquals(LocalDateTime.of(2026, 12, 25, 18, 0), dotDate!!.dateTime)

        val dashDate = ChineseDateTimeParser.parse("12-25 23:59 截止", ref)
        assertNotNull(dashDate)
        assertEquals(LocalDateTime.of(2026, 12, 25, 23, 59), dashDate!!.dateTime)

        val cnDate = ChineseDateTimeParser.parse("第3-4章作业，总分10.5分，12月25日交", ref)
        assertNotNull(cnDate)
        assertEquals(LocalDateTime.of(2026, 12, 25, 23, 59), cnDate!!.dateTime)
    }

    @Test
    fun `resolves Feb 29 into next leap year across year boundary`() {
        val late2027 = LocalDateTime.of(2027, 12, 16, 10, 0)
        val feb29 = ChineseDateTimeParser.parse("2月29日 18:00 截止", late2027)
        assertNotNull(feb29)
        assertEquals(LocalDateTime.of(2028, 2, 29, 18, 0), feb29!!.dateTime)

        val feb29Slash = ChineseDateTimeParser.parse("2/29前提交", late2027)
        assertNotNull(feb29Slash)
        assertEquals(LocalDateTime.of(2028, 2, 29, 23, 59), feb29Slash!!.dateTime)

        // 2026 与 2027 均非闰年，不应解析出非法日期
        assertNull(ChineseDateTimeParser.parse("2月29日截止", ref))
    }
}
