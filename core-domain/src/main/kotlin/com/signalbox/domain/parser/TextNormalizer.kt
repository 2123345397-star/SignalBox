package com.signalbox.domain.parser

import java.time.LocalDateTime

object TextNormalizer {

    private val leadingNoiseRegex = Regex(
        """^(\s*(@全体成员|@所有人|@我|\[[^\]]{1,12}]|【[^】]{1,12}】|紧急通知|重要通知|通知|提醒|作业提醒|课程通知|请各位同学|各位同学|同学们|大家|麻烦大家)[:：,\s，!！]*)+"""
    )

    private val punctuationRegex = Regex("""[\p{Punct}\p{IsPunctuation}\s\-—_·•｜|]+""")

    private val semesterPrefixRegex = Regex(
        """(20\d{2}\s*[-~—至]\s*20\d{2}|20\d{2})\s*(?:学年度|学年|年)?\s*(?:第[一二12]学期|[春夏秋冬]季学期|[春夏秋冬]季|[上下]学期|[春夏秋冬上下]|学期)?"""
    )
    private val classBracketRegex = Regex("""[（(][^）)]{1,16}(班|级|组|群|学院|专业)[^）)]*[）)]""")
    private val groupSuffixRegex = Regex("""(课程通知群|作业通知群|通知群|学习群|班级群|课程群|作业群|交流群|答疑群|实验群|官方群|大群|群)$""")

    private val synonymPairs = listOf(
        "实验报告" to "实验",
        "上机实验" to "实验",
        "实验作业" to "实验",
        "课后作业" to "作业",
        "平时作业" to "作业",
        "书面作业" to "作业",
        "线上作业" to "作业",
        "章节作业" to "作业",
        "大作业" to "作业",
        "课程作业" to "作业",
        "小测验" to "测验",
        "随堂测验" to "测验",
        "随堂测试" to "测验",
        "随堂测" to "测验",
        "小测" to "测验",
        "期中考试" to "期中",
        "期末考试" to "期末",
        "上交" to "提交",
        "交到" to "提交",
        "发送至" to "提交",
        "发到" to "提交",
        "发给" to "提交"
    )

    private val chineseOrdinalRegex = Regex("""第([一二三四五六七八九十两]{1,3})(次|章|讲|节|周|题|个|份)?""")
    private val trailingChineseNumRegex = Regex("""(实验|作业|测验|测试|报告|论文|项目)([一二三四五六七八九十两]{1,3})""")
    private val arabicOrdinalRegex = Regex("""第(\d+)(次|份|个)""")
    private val gradeYearRegex = Regex("""\d{2,4}级""")

    fun normalizeTitle(raw: String): String {
        if (raw.isBlank()) return ""
        var text = raw.trim()
        text = leadingNoiseRegex.replace(text, "")
        text = convertChineseNumbers(text)
        for ((from, to) in synonymPairs) {
            text = text.replace(from, to)
        }
        text = text.replace(arabicOrdinalRegex, "$1")
        text = punctuationRegex.replace(text, "")
        return text.lowercase()
    }

    fun normalizeCourseOrGroup(raw: String): String {
        if (raw.isBlank()) return ""
        var text = raw.trim()
        text = semesterPrefixRegex.replace(text, "")
        text = classBracketRegex.replace(text, "")
        text = text.replace(gradeYearRegex, "")
        text = punctuationRegex.replace(text, "")
        text = groupSuffixRegex.replace(text, "")
        return text.lowercase()
    }

    /**
     * 去掉标题中重复出现的课程名前缀，便于不同渠道（如学习通“实验三” vs QQ群“数据结构实验3”）对齐。
     */
    fun stripCourseFromNormalizedTitle(normalizedTitle: String, normalizedCourse: String): String {
        if (normalizedCourse.length < 2) return normalizedTitle
        val stripped = normalizedTitle.replace(normalizedCourse, "")
        return if (stripped.length >= 2) stripped else normalizedTitle
    }

    fun buildFingerprint(
        normalizedTitle: String,
        normalizedCourse: String,
        deadline: LocalDateTime?
    ): String {
        val coreTitle = stripCourseFromNormalizedTitle(normalizedTitle, normalizedCourse)
        val dateBucket = deadline?.toLocalDate()?.toString() ?: "nodate"
        return "${normalizedCourse.ifBlank { "general" }}::$coreTitle::$dateBucket"
    }

    internal fun convertChineseNumbers(input: String): String {
        var result = chineseOrdinalRegex.replace(input) { match ->
            val num = parseSimpleChineseInt(match.groupValues[1])
            val unit = match.groupValues[2]
            if (num != null) "第$num$unit" else match.value
        }
        result = trailingChineseNumRegex.replace(result) { match ->
            val prefix = match.groupValues[1]
            val num = parseSimpleChineseInt(match.groupValues[2])
            if (num != null) "$prefix$num" else match.value
        }
        return result
    }

    internal fun parseSimpleChineseInt(raw: String): Int? {
        val map = mapOf(
            '零' to 0, '一' to 1, '二' to 2, '两' to 2, '三' to 3, '四' to 4,
            '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9
        )
        if (raw == "十") return 10
        if (raw.length == 1) return map[raw[0]]
        if (raw.startsWith("十") && raw.length == 2) {
            val ones = map[raw[1]] ?: return null
            return 10 + ones
        }
        if (raw.endsWith("十") && raw.length == 2) {
            val tens = map[raw[0]] ?: return null
            return tens * 10
        }
        if (raw.length == 3 && raw[1] == '十') {
            val tens = map[raw[0]] ?: return null
            val ones = map[raw[2]] ?: return null
            return tens * 10 + ones
        }
        return null
    }
}
