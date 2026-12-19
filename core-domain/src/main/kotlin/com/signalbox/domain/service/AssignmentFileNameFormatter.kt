package com.signalbox.domain.service

data class NamingTemplatePreset(
    val label: String,
    val template: String
)

/**
 * 交作业一键规范命名生成器：默认 学号-姓名-作业名，自动清洗非法文件名字符。
 */
object AssignmentFileNameFormatter {

    const val DEFAULT_TEMPLATE = "{studentId}-{name}-{title}"

    val PRESET_TEMPLATES: List<NamingTemplatePreset> = listOf(
        NamingTemplatePreset(label = "学号-姓名-作业名", template = DEFAULT_TEMPLATE),
        NamingTemplatePreset(label = "班级-学号-姓名-作业名", template = "{class}-{studentId}-{name}-{title}"),
        NamingTemplatePreset(label = "课程-学号-姓名-作业名", template = "{course}-{studentId}-{name}-{title}"),
        NamingTemplatePreset(label = "姓名-学号-作业名", template = "{name}-{studentId}-{title}")
    )

    private const val MAX_HINT_LENGTH = 60
    private const val MAX_LITERAL_TOKEN_LENGTH = 12

    private val illegalFileCharsRegex = Regex("""[\\/:*?"<>|\r\n\t]+""")
    private val whitespaceRegex = Regex("""\s+""")
    private val repeatedDashRegex = Regex("""-{2,}""")
    private val repeatedDotRegex = Regex("""\.{2,}""")
    private val hintPrefixRegex = Regex(
        """^(?:(?:文件|作业)?(?:提交|命名)(?:格式|要求|规则)?|格式)(?:为)?\s*[:：]?\s*"""
    )
    private val trailingExtensionRegex = Regex("""\.[A-Za-z0-9]{1,5}$""")
    private val separatorPaddingRegex = Regex("""\s*([-_+])\s*""")
    private val hintTokenRegex = Regex("""(?:(?i)c\+\+[^-_+]*|[^-_+]+)|([-_+]+)""")
    private val templatePlaceholderRegex = Regex(
        """\{(studentId|学号|name|姓名|title|作业名|course|课程|class|班级)\}"""
    )

    private val explanatoryKeywords: List<String> = listOf(
        "格式", "要求", "提交", "命名", "上传", "记得", "请", "注意",
        "必须", "统一", "如下", "参考", "示例", "例如", "比如", "例子",
        "按", "说明", "备注", "提示", "规则", "其他"
    )

    private val placeholderTokenMap: Map<String, String> = mapOf(
        "学号" to "{studentId}",
        "studentid" to "{studentId}",
        "姓名" to "{name}",
        "name" to "{name}",
        "班级" to "{class}",
        "class" to "{class}",
        "课程" to "{course}",
        "课程名" to "{course}",
        "课程名称" to "{course}",
        "course" to "{course}",
        "作业名" to "{title}",
        "作业名称" to "{title}",
        "实验名称" to "{title}",
        "实验名" to "{title}",
        "题目" to "{title}",
        "标题" to "{title}",
        "title" to "{title}"
    )

    fun sanitizeExtension(extension: String?): String {
        if (extension.isNullOrBlank()) return ""
        return illegalFileCharsRegex.replace(extension, "")
            .replace(whitespaceRegex, "")
            .let { repeatedDotRegex.replace(it, ".") }
            .trim('.')
    }

    fun resolveTemplate(
        signalNamingHint: String?,
        userDefaultTemplate: String = DEFAULT_TEMPLATE
    ): String {
        val fallback = userDefaultTemplate.trim().ifBlank { DEFAULT_TEMPLATE }
        val raw = signalNamingHint?.trim().orEmpty()
        if (raw.isBlank() || raw.length > MAX_HINT_LENGTH || raw.any { it == '\n' || it == '\r' || it == '。' || it == '！' || it == '？' }) {
            return fallback
        }

        val stripped = hintPrefixRegex.replace(raw, "")
            .trim('"', '\'', '“', '”', '‘', '’', '「', '」', '《', '》', '【', '】', ' ')
            .let { text ->
                val withoutExt = trailingExtensionRegex.replace(text, "")
                if (withoutExt.isNotBlank()) withoutExt else text
            }
            .replace('＋', '+')
            .replace('－', '-')
            .replace('—', '-')
            .replace('–', '-')
            .replace('＿', '_')
            .let { separatorPaddingRegex.replace(it, "$1") }
            .replace(whitespaceRegex, "-")
            .trim('-', '_', '+')

        if (stripped.isBlank()) return fallback

        val result = StringBuilder()
        var recognizedCount = 0
        var hasUnrecognizedLiteral = false

        for (match in hintTokenRegex.findAll(stripped)) {
            val separatorGroup = match.groups[1]?.value
            if (separatorGroup != null) {
                result.append(separatorGroup.first())
                continue
            }

            val token = match.value
            if (token.isEmpty()) continue

            val unwrapped = token.removePrefix("{").removeSuffix("}").trim()
            val mapped = placeholderTokenMap[unwrapped.lowercase()]
            if (mapped != null) {
                recognizedCount++
                result.append(mapped)
            } else {
                if (!isAllowedLiteralToken(token)) {
                    return fallback
                }
                hasUnrecognizedLiteral = true
                result.append(token)
            }
        }

        val resolved = result.toString().trim('-', '_', '+')
        val isValid = recognizedCount >= 2 || (recognizedCount == 1 && !hasUnrecognizedLiteral)
        return if (isValid && resolved.isNotBlank()) resolved else fallback
    }

    fun format(
        studentId: String,
        studentName: String,
        assignmentTitle: String,
        courseName: String = "",
        className: String = "",
        template: String = DEFAULT_TEMPLATE,
        extension: String? = null
    ): String {
        val valuesByKey = mapOf(
            "studentId" to sanitizeFieldSegment(studentId),
            "学号" to sanitizeFieldSegment(studentId),
            "name" to sanitizeFieldSegment(studentName),
            "姓名" to sanitizeFieldSegment(studentName),
            "title" to sanitizeFieldSegment(assignmentTitle),
            "作业名" to sanitizeFieldSegment(assignmentTitle),
            "course" to sanitizeFieldSegment(courseName),
            "课程" to sanitizeFieldSegment(courseName),
            "class" to sanitizeFieldSegment(className),
            "班级" to sanitizeFieldSegment(className)
        )

        val output = StringBuilder()
        var pendingSeparator: String? = null
        var lastIndex = 0

        fun appendLiteral(rawLiteral: String) {
            if (rawLiteral.isEmpty()) return
            val cleaned = illegalFileCharsRegex.replace(rawLiteral, "_")
                .replace(whitespaceRegex, "")
            if (cleaned.isEmpty()) return

            if (cleaned.all { it == '-' || it == '_' || it == '+' }) {
                if (output.isNotEmpty() && pendingSeparator == null) {
                    pendingSeparator = cleaned.first().toString()
                }
                return
            }

            val normalizedLiteral = repeatedDashRegex.replace(cleaned, "-")
            val leadingSep = normalizedLiteral.takeWhile { it == '-' || it == '_' || it == '+' }
            val afterLeading = normalizedLiteral.substring(leadingSep.length)
            val (coreBody, trailingSep) = splitTrailingTemplateSeparator(afterLeading)

            if (coreBody.isEmpty()) {
                val sep = leadingSep.firstOrNull() ?: trailingSep.firstOrNull()
                if (sep != null && output.isNotEmpty() && pendingSeparator == null) {
                    pendingSeparator = sep.toString()
                }
                return
            }

            if (output.isNotEmpty()) {
                val effectiveSep = pendingSeparator ?: leadingSep.firstOrNull()?.toString()
                if (effectiveSep != null) {
                    output.append(effectiveSep)
                }
                pendingSeparator = null
            }
            output.append(coreBody)
            if (trailingSep.isNotEmpty()) {
                pendingSeparator = trailingSep.first().toString()
            }
        }

        for (match in templatePlaceholderRegex.findAll(template)) {
            appendLiteral(template.substring(lastIndex, match.range.first))
            val key = match.groupValues[1]
            val segment = valuesByKey[key].orEmpty()
            if (segment.isNotEmpty()) {
                if (pendingSeparator != null && output.isNotEmpty()) {
                    output.append(pendingSeparator)
                    pendingSeparator = null
                }
                output.append(segment)
            }
            lastIndex = match.range.last + 1
        }
        appendLiteral(template.substring(lastIndex))

        val sanitized = output.toString()
            .trim('-', '_', '+')
            .trimEnd('.')

        if (sanitized.isEmpty() ||
            sanitized == "." ||
            sanitized == ".." ||
            sanitized.all { it == '-' || it == '_' || it == '+' || it == '.' }
        ) {
            return ""
        }

        val cleanExt = sanitizeExtension(extension)
        return if (cleanExt.isNotEmpty()) "$sanitized.$cleanExt" else sanitized
    }

    private fun sanitizeFieldSegment(raw: String): String {
        val cleaned = illegalFileCharsRegex.replace(raw.trim(), "_")
            .replace(whitespaceRegex, "")
            .let { repeatedDashRegex.replace(it, "-") }
            .trim('-', '_')
        return if (cleaned.all { it == '-' || it == '_' || it == '+' }) "" else cleaned
    }

    private fun splitTrailingTemplateSeparator(text: String): Pair<String, String> {
        var end = text.length
        while (end > 0) {
            val ch = text[end - 1]
            if (ch == '-' || ch == '_') {
                end--
            } else if (ch == '+') {
                val endsWithCpp = end >= 3 &&
                    text[end - 2] == '+' &&
                    (text[end - 3] == 'C' || text[end - 3] == 'c')
                if (endsWithCpp) break
                end--
            } else {
                break
            }
        }
        return text.substring(0, end) to text.substring(end)
    }

    private fun isAllowedLiteralToken(token: String): Boolean {
        if (token.length > MAX_LITERAL_TOKEN_LENGTH) return false
        if (token.any { it in ":：,，;；()（）" }) return false
        return explanatoryKeywords.none { keyword -> token.contains(keyword) }
    }
}
