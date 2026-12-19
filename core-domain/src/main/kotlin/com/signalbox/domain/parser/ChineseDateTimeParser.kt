package com.signalbox.domain.parser

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit

data class ParsedDeadline(
    val dateTime: LocalDateTime,
    val matchedText: String,
    val isDateOnlyDefaulted: Boolean
)

/**
 * 纯本地中文日期/相对日期/截止时间解析器。
 * 覆盖高校通知常见表达：绝对日期、月日、今天/明天/后天/大后天、本周/下周/周X、晚上8点半、23:59 等。
 */
object ChineseDateTimeParser {

    private val fullDateRegex = Regex(
        """(20\d{2})\s*[-/.年]\s*(\d{1,2})\s*[-/.月]\s*(\d{1,2})\s*[日号]?"""
    )

    private val monthDayCnRegex = Regex(
        """(?<!\d)(\d{1,2})\s*月\s*(\d{1,2})\s*[日号]?"""
    )

    private val monthDaySepRegex = Regex(
        """(?<!\d)(\d{1,2})\s*[./-]\s*(\d{1,2})(?!\d)(?!(?:\s*[:：]\s*\d{2}))"""
    )

    private val relativeDayRegex = Regex(
        """(大后天|后天|明晚|明早|明天|今晚|今早|今天|今日|本日)"""
    )

    private val weekdayRegex = Regex(
        """(下下周|下周|本周|这周|周|星期)([一二三四五六日天末])"""
    )

    private val dayOnlyRegex = Regex(
        """(?<!\d)(\d{1,2})\s*[号日](?:前|之前|截止|晚|上|下|中|\s|$)"""
    )

    private val clockColonRegex = Regex(
        """(凌晨|早上|早|上午|中午|下午|傍晚|晚上|晚)?\s*(\d{1,2})\s*[:：]\s*(\d{2})"""
    )

    private val clockCnRegex = Regex(
        """(凌晨|早上|早|上午|中午|下午|傍晚|晚上|晚)?\s*(\d{1,2}|[一二两三四五六七八九十]{1,3})\s*[点时]\s*(半|(\d{1,2})\s*分?)?"""
    )

    private val periodOnlyRegex = Regex(
        """(凌晨|早上|明早|今早|早|上午|中午|下午|傍晚|晚上|今晚|明晚|晚)"""
    )

    fun parse(text: String, referenceTime: LocalDateTime = LocalDateTime.now()): ParsedDeadline? {
        if (text.isBlank()) return null

        val dateMatch = findDate(text, referenceTime.toLocalDate()) ?: return null
        val tailStart = dateMatch.endIndex
        val tailWindow = text.substring(tailStart, minOf(text.length, tailStart + 18))
        val localWindow = text.substring(maxOf(0, dateMatch.startIndex - 2), minOf(text.length, tailStart + 18))

        val timeMatch = findTime(tailWindow) ?: findPeriodFromDateToken(dateMatch.matchedText)
        val finalDate = if (timeMatch?.rollToNextDay == true) dateMatch.date.plusDays(1) else dateMatch.date
        val finalTime = timeMatch?.time ?: LocalTime.of(23, 59)
        val isDefaulted = timeMatch == null || timeMatch.isPeriodDefault

        val matchedSegment = if (timeMatch != null && timeMatch.matchedText.isNotBlank() && tailWindow.contains(timeMatch.matchedText)) {
            val endInTail = tailWindow.indexOf(timeMatch.matchedText) + timeMatch.matchedText.length
            (dateMatch.matchedText + tailWindow.substring(0, endInTail)).trim()
        } else {
            dateMatch.matchedText.trim()
        }

        return ParsedDeadline(
            dateTime = LocalDateTime.of(finalDate, finalTime),
            matchedText = matchedSegment.ifBlank { localWindow.trim() },
            isDateOnlyDefaulted = isDefaulted
        )
    }

    private data class DateMatch(
        val date: LocalDate,
        val matchedText: String,
        val startIndex: Int,
        val endIndex: Int
    )

    private data class TimeMatch(
        val time: LocalTime,
        val matchedText: String,
        val isPeriodDefault: Boolean = false,
        val rollToNextDay: Boolean = false
    )

    private fun findDate(text: String, today: LocalDate): DateMatch? {
        // 1. 完整年月日
        fullDateRegex.find(text)?.let { m ->
            val y = m.groupValues[1].toIntOrNull()
            val mo = m.groupValues[2].toIntOrNull()
            val d = m.groupValues[3].toIntOrNull()
            safeDate(y, mo, d)?.let {
                return DateMatch(it, m.value, m.range.first, m.range.last + 1)
            }
        }

        // 2. X月Y日/号
        monthDayCnRegex.find(text)?.let { m ->
            val mo = m.groupValues[1].toIntOrNull()
            val d = m.groupValues[2].toIntOrNull()
            resolveMonthDay(today, mo, d)?.let {
                return DateMatch(it, m.value, m.range.first, m.range.last + 1)
            }
        }

        // 3. 相对日期（今天/明天/后天/大后天/今晚/明晚等）
        relativeDayRegex.find(text)?.let { m ->
            val offset = when (m.groupValues[1]) {
                "今天", "今日", "本日", "今晚", "今早" -> 0L
                "明天", "明晚", "明早" -> 1L
                "后天" -> 2L
                "大后天" -> 3L
                else -> 0L
            }
            return DateMatch(today.plusDays(offset), m.value, m.range.first, m.range.last + 1)
        }

        // 4. 星期（本周五 / 下周一 / 周三）
        weekdayRegex.find(text)?.let { m ->
            val prefix = m.groupValues[1]
            val targetDow = parseDayOfWeek(m.groupValues[2]) ?: return@let
            val resolved = resolveWeekday(today, prefix, targetDow)
            return DateMatch(resolved, m.value, m.range.first, m.range.last + 1)
        }

        // 5. 数字分隔月日（12.25 / 12/25 / 12-25）
        monthDaySepRegex.findAll(text).forEach { m ->
            val mo = m.groupValues[1].toIntOrNull()
            val d = m.groupValues[2].toIntOrNull()
            if (mo != null && mo in 1..12 && d != null && d in 1..31) {
                resolveMonthDay(today, mo, d)?.let {
                    return DateMatch(it, m.value, m.range.first, m.range.last + 1)
                }
            }
        }

        // 6. 仅“25号前 / 25日前”
        dayOnlyRegex.find(text)?.let { m ->
            val d = m.groupValues[1].toIntOrNull()
            if (d != null && d in 1..31) {
                val thisMonth = safeDate(today.year, today.monthValue, d)
                val resolved = when {
                    thisMonth != null && !thisMonth.isBefore(today) -> thisMonth
                    else -> {
                        val next = today.plusMonths(1)
                        safeDate(next.year, next.monthValue, d)
                    }
                }
                if (resolved != null) {
                    return DateMatch(resolved, m.value, m.range.first, m.range.last + 1)
                }
            }
        }

        return null
    }

    private fun findTime(tailWindow: String): TimeMatch? {
        // 1. 冒号时间：23:59 / 下午5:30 / 晚上8:00
        clockColonRegex.find(tailWindow)?.let { m ->
            val period = m.groupValues[1]
            val rawHour = m.groupValues[2].toIntOrNull() ?: return@let
            val minute = m.groupValues[3].toIntOrNull() ?: return@let
            if (minute in 0..59) {
                if (rawHour == 24 && minute == 0) {
                    return TimeMatch(LocalTime.of(23, 59), m.value)
                }
                val adjustedHour = adjustHourWithPeriod(rawHour, period)
                if (adjustedHour in 0..23) {
                    return TimeMatch(LocalTime.of(adjustedHour, minute), m.value)
                }
            }
        }

        // 2. 中文时间：晚8点半 / 下午5点 / 23点59分
        clockCnRegex.find(tailWindow)?.let { m ->
            val period = m.groupValues[1]
            val rawHourToken = m.groupValues[2]
            val rawHour = rawHourToken.toIntOrNull() ?: TextNormalizer.parseSimpleChineseInt(rawHourToken) ?: return@let
            val halfOrMin = m.groupValues[3]
            val minDigits = m.groupValues[4]
            val minute = when {
                halfOrMin == "半" -> 30
                minDigits.isNotBlank() -> minDigits.toIntOrNull() ?: 0
                else -> 0
            }
            if (minute in 0..59) {
                if (rawHour == 24 && minute == 0) {
                    return TimeMatch(LocalTime.of(23, 59), m.value)
                }
                val adjustedHour = adjustHourWithPeriod(rawHour, period)
                if (adjustedHour in 0..23) {
                    return TimeMatch(LocalTime.of(adjustedHour, minute), m.value)
                }
            }
        }

        // 3. 仅时段词（上午/中午/下午/晚上）
        periodOnlyRegex.find(tailWindow)?.let { m ->
            val period = m.groupValues[1]
            val time = defaultTimeForPeriod(period)
            return TimeMatch(time, m.value, isPeriodDefault = true)
        }

        return null
    }

    private fun findPeriodFromDateToken(dateToken: String): TimeMatch? {
        return when {
            dateToken.contains("早") -> TimeMatch(LocalTime.of(9, 0), "", isPeriodDefault = true)
            dateToken.contains("晚") -> TimeMatch(LocalTime.of(23, 59), "", isPeriodDefault = true)
            else -> null
        }
    }

    private fun adjustHourWithPeriod(hour: Int, period: String): Int {
        return when (period) {
            "下午", "傍晚", "晚上", "晚" -> if (hour in 1..11) hour + 12 else hour
            "中午" -> if (hour in 1..5) hour + 12 else hour
            "凌晨" -> if (hour == 12) 0 else hour
            else -> hour
        }
    }

    private fun defaultTimeForPeriod(period: String): LocalTime {
        return when (period) {
            "凌晨" -> LocalTime.of(6, 0)
            "早", "早上", "明早", "今早" -> LocalTime.of(9, 0)
            "上午", "中午" -> LocalTime.of(12, 0)
            "下午", "傍晚" -> LocalTime.of(18, 0)
            else -> LocalTime.of(23, 59)
        }
    }

    private fun parseDayOfWeek(ch: String): DayOfWeek? = when (ch) {
        "一" -> DayOfWeek.MONDAY
        "二" -> DayOfWeek.TUESDAY
        "三" -> DayOfWeek.WEDNESDAY
        "四" -> DayOfWeek.THURSDAY
        "五" -> DayOfWeek.FRIDAY
        "六" -> DayOfWeek.SATURDAY
        "日", "天", "末" -> DayOfWeek.SUNDAY
        else -> null
    }

    private fun resolveWeekday(today: LocalDate, prefix: String, target: DayOfWeek): LocalDate {
        val currentMonday = today.minusDays((today.dayOfWeek.value - 1).toLong())
        val targetOffset = (target.value - 1).toLong()
        return when (prefix) {
            "本周", "这周" -> currentMonday.plusDays(targetOffset)
            "下周" -> currentMonday.plusWeeks(1).plusDays(targetOffset)
            "下下周" -> currentMonday.plusWeeks(2).plusDays(targetOffset)
            else -> {
                // 裸写“周五/星期三”：若本周该日未过则取本周，已过则取下周
                val candidate = currentMonday.plusDays(targetOffset)
                if (candidate.isBefore(today)) candidate.plusWeeks(1) else candidate
            }
        }
    }

    private fun resolveMonthDay(today: LocalDate, month: Int?, day: Int?): LocalDate? {
        val sameYear = safeDate(today.year, month, day) ?: return null
        val daysBehind = ChronoUnit.DAYS.between(sameYear, today)
        return if (daysBehind > 180) {
            safeDate(today.year + 1, month, day) ?: sameYear
        } else {
            sameYear
        }
    }

    private fun safeDate(year: Int?, month: Int?, day: Int?): LocalDate? {
        if (year == null || month == null || day == null) return null
        return runCatching { LocalDate.of(year, month, day) }.getOrNull()
    }
}
