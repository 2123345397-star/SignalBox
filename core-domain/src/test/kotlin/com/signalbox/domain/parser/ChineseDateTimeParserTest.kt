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
}
