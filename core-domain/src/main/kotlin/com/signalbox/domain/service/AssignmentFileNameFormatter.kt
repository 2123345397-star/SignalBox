package com.signalbox.domain.service

/**
 * 交作业一键规范命名生成器：默认 学号-姓名-作业名，自动清洗非法文件名字符。
 */
object AssignmentFileNameFormatter {

    const val DEFAULT_TEMPLATE = "{studentId}-{name}-{title}"

    private val illegalFileCharsRegex = Regex("""[\\/:*?"<>|\r\n\t]+""")
    private val repeatedDashRegex = Regex("""-{2,}""")

    fun format(
        studentId: String,
        studentName: String,
        assignmentTitle: String,
        courseName: String = "",
        className: String = "",
        template: String = DEFAULT_TEMPLATE,
        extension: String? = null
    ): String {
        val resolved = template
            .replace("{studentId}", studentId.trim())
            .replace("{学号}", studentId.trim())
            .replace("{name}", studentName.trim())
            .replace("{姓名}", studentName.trim())
            .replace("{title}", assignmentTitle.trim())
            .replace("{作业名}", assignmentTitle.trim())
            .replace("{course}", courseName.trim())
            .replace("{课程}", courseName.trim())
            .replace("{class}", className.trim())
            .replace("{班级}", className.trim())

        val sanitized = illegalFileCharsRegex.replace(resolved, "_")
            .replace(Regex("""\s+"""), "")
            .let { repeatedDashRegex.replace(it, "-") }
            .trim('-', '_')

        val cleanExt = extension?.trim()?.removePrefix(".")?.takeIf { it.isNotBlank() }
        return if (cleanExt != null) "$sanitized.$cleanExt" else sanitized
    }
}
