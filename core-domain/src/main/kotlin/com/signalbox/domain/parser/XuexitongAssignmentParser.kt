package com.signalbox.domain.parser

import com.signalbox.domain.model.SignalItem
import com.signalbox.domain.model.SignalSource
import com.signalbox.domain.model.SignalType
import com.signalbox.domain.model.SubmissionInfo
import java.net.URI
import java.time.LocalDateTime
import java.util.UUID

data class XuexitongCourse(
    val courseId: String,
    val clazzId: String,
    val cpi: String = "",
    val courseName: String,
    val enc: String = ""
)

data class XuexitongRawAssignment(
    val courseName: String,
    val title: String,
    val statusText: String = "",
    val deadlineText: String? = null,
    val deadline: LocalDateTime? = null,
    val workUrl: String? = null
)

/**
 * 纯本地超星学习通课程/作业 HTML & JSON 解析器（零第三方依赖）。
 */
class XuexitongAssignmentParser {

    companion object {
        private val htmlTagRegex = Regex("""<[^>]+>""")
        private val htmlTagTokenRegex = Regex("""<(/?)([A-Za-z][A-Za-z0-9]*)\b([^>]*)>""")
        private val scriptOrStyleRegex = Regex("""<(script|style)\b[^>]*>[\s\S]*?</\1>""", RegexOption.IGNORE_CASE)
        private val whitespaceRegex = Regex("""\s+""")
        private val numericEntityRegex = Regex("""&#(?:x([0-9a-fA-F]+)|(\d+));""")

        private val titleTagRegex = Regex("""<title[^>]*>([\s\S]*?)</title>""", RegexOption.IGNORE_CASE)
        private val anchorRegex = Regex("""<a\b([^>]*)>([\s\S]*?)</a>""", RegexOption.IGNORE_CASE)

        private val courseClassAttrRegex = Regex(
            """class\s*=\s*["'][^"']*course[^"']*["']""",
            RegexOption.IGNORE_CASE
        )
        private val courseNameClassAttrRegex = Regex(
            """class\s*=\s*["'][^"']*course-name[^"']*["']""",
            RegexOption.IGNORE_CASE
        )
        private val headingRegex = Regex("""<h[234]\b[^>]*>([\s\S]*?)</h[234]>""", RegexOption.IGNORE_CASE)

        private val workTitleClassAttrRegex = Regex(
            """class\s*=\s*["'][^"']*(?:overHidden2|work-title|workName|titName|title)[^"']*["']""",
            RegexOption.IGNORE_CASE
        )
        private val statusClassAttrRegex = Regex(
            """class\s*=\s*["'][^"']*status[^"']*["']""",
            RegexOption.IGNORE_CASE
        )
        private val timeClassAttrRegex = Regex(
            """class\s*=\s*["'][^"']*(?:time|deadline|endTime|notOver)[^"']*["']""",
            RegexOption.IGNORE_CASE
        )

        private val statusLabelRegex = Regex("""(?:作业状态|状态)\s*[：:]\s*([^\s，。,;；|｜<]{1,12})""")
        private val deadlineLabelRegex = Regex("""(?:截止时间|提交截止|结束时间|截止)\s*[：:]\s*([^\n<]{4,36})""")
        private val startTimeSegmentRegex = Regex(
            """(?:开始时间|发布时间|创建时间)\s*[：:]\s*(?:\d{4}[-/.年]\s*)?\d{1,2}[-/.月]\s*\d{1,2}日?(?:\s+\d{1,2}:\d{2}(?::\d{2})?)?"""
        )

        private val relativeCountdownRegex = Regex(
            """(?:剩余|还剩|距截止)\s*(?:(\d+)\s*天)?\s*(?:(\d+)\s*(?:小时|时))?\s*(?:(\d+)\s*(?:分钟|分))?"""
        )

        private val attrDoubleQuoteRegex = Regex("""([A-Za-z0-9_-]+)\s*=\s*"([^"]*)"""")
        private val attrSingleQuoteRegex = Regex("""([A-Za-z0-9_-]+)\s*=\s*'([^']*)'""")

        private val submittedStatusKeywords = listOf(
            "已提交", "已完成", "待批阅", "已批阅", "已批改", "已交", "已作答", "已互评"
        )
        private val unsubmittedStatusKeywords = listOf(
            "未提交", "未交", "待做", "待提交", "待完成", "未完成", "重做", "打回", "退回", "进行中", "未开始"
        )
        private val genericActionTexts = setOf(
            "去做作业", "做作业", "查看", "进入", "详情", "提交", "去完成",
            "作业", "作业列表", "首页", "课程", "上一页", "下一页", "全部", "已完成", "未完成", "返回"
        )
        private val loginPathRegex = Regex("""/(?:v1/)?login(?:[/?#]|$)""")
        private val jsonResultZeroRegex = Regex(""""result"\s*:\s*0\b""")
        private val jsonStatusFalseRegex = Regex(""""status"\s*:\s*false\b""")
        private val inputTagRegex = Regex("""<input\b([^>]+)>""", RegexOption.IGNORE_CASE)
    }

    fun isSessionExpiredResponse(body: String, finalUrl: String? = null): Boolean {
        val lowerUrl = finalUrl?.lowercase().orEmpty()
        if (lowerUrl.contains("passport2.chaoxing.com") ||
            lowerUrl.contains("/fanyalogin") ||
            loginPathRegex.containsMatchIn(lowerUrl)
        ) {
            return true
        }

        if (body.isBlank()) return false
        val lowerBody = body.lowercase()

        if (lowerBody.contains("passport2.chaoxing.com/login") ||
            lowerBody.contains("passport2.chaoxing.com/fanyalogin") ||
            lowerBody.contains("fanyalogin")
        ) {
            return true
        }

        val pageTitle = titleTagRegex.find(body)?.groupValues?.getOrNull(1)?.let(::stripHtmlTags).orEmpty()
        if (pageTitle.contains("用户登录") || pageTitle.contains("账号登录") || pageTitle.contains("超星登录")) {
            return true
        }

        val hasLoginInputs = (lowerBody.contains("name=\"uname\"") || lowerBody.contains("id=\"phone\"")) &&
            (lowerBody.contains("id=\"pwd\"") || lowerBody.contains("name=\"password\""))
        if (hasLoginInputs) return true

        val trimmed = body.trim()
        if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
            val isErrorFlag = jsonResultZeroRegex.containsMatchIn(lowerBody) ||
                jsonStatusFalseRegex.containsMatchIn(lowerBody)
            if (isErrorFlag && (body.contains("登录") || lowerBody.contains("login"))) {
                return true
            }
        }

        if (trimmed.length <= 200 &&
            (trimmed.contains("未登录") || trimmed.contains("登录已失效") || trimmed.contains("登录失效") || trimmed.contains("请先登录"))
        ) {
            return true
        }

        return false
    }

    fun parseCoursesFromJson(json: String): List<XuexitongCourse> {
        if (json.isBlank()) return emptyList()
        val parsed = runCatching { SimpleJsonParser(json).parse() }.getOrNull() ?: return emptyList()
        val root = parsed as? Map<*, *> ?: return emptyList()

        val rawList = (root["channelList"] as? List<*>)
            ?: (root["courses"] as? List<*>)
            ?: (root["data"] as? List<*>)
            ?: return emptyList()

        val seen = LinkedHashMap<String, XuexitongCourse>()
        for (entry in rawList) {
            val channel = entry as? Map<*, *> ?: continue
            val content = channel["content"] as? Map<*, *>

            val state = stringValue(content?.get("state")) ?: stringValue(channel["state"])
            if (state == "1") continue

            val cpi = firstNonBlank(
                stringValue(channel["cpi"]),
                stringValue(content?.get("cpi"))
            )
            val channelEnc = firstNonBlank(
                stringValue(channel["enc"]),
                stringValue(content?.get("enc")),
                stringValue(content?.get("workEnc"))
            )
            val clazzId = firstNonBlank(
                stringValue(content?.get("id")),
                stringValue(content?.get("clazzId")),
                stringValue(content?.get("clazzid")),
                stringValue(content?.get("classId")),
                stringValue(channel["clazzId"]),
                stringValue(channel["clazzid"]),
                stringValue(channel["classId"]),
                stringValue(channel["key"])
            )

            val courseNodes = extractCourseNodes(content, channel)
            for (courseNode in courseNodes) {
                val courseId = firstNonBlank(
                    stringValue(courseNode["id"]),
                    stringValue(courseNode["courseId"]),
                    stringValue(courseNode["courseid"])
                )
                val courseName = decodeHtmlEntities(
                    firstNonBlank(
                        stringValue(courseNode["name"]),
                        stringValue(courseNode["courseName"]),
                        stringValue(courseNode["title"])
                    )
                ).replace(whitespaceRegex, " ").trim()
                val enc = firstNonBlank(
                    stringValue(courseNode["enc"]),
                    stringValue(courseNode["workEnc"]),
                    channelEnc
                )
                val resolvedClazzId = firstNonBlank(
                    stringValue(courseNode["clazzId"]),
                    stringValue(courseNode["clazzid"]),
                    stringValue(courseNode["classId"]),
                    clazzId
                )

                if (courseId.isNotBlank() && resolvedClazzId.isNotBlank() && courseName.isNotBlank()) {
                    val key = "$courseId::$resolvedClazzId"
                    if (!seen.containsKey(key)) {
                        seen[key] = XuexitongCourse(
                            courseId = courseId,
                            clazzId = resolvedClazzId,
                            cpi = cpi,
                            courseName = courseName,
                            enc = enc
                        )
                    }
                }
            }
        }
        return seen.values.toList()
    }

    fun parseCoursesFromHtml(html: String): List<XuexitongCourse> {
        if (html.isBlank()) return emptyList()
        val cleaned = scriptOrStyleRegex.replace(html, "")
        val seen = LinkedHashMap<String, XuexitongCourse>()

        fun register(course: XuexitongCourse) {
            if (course.courseId.isBlank() || course.clazzId.isBlank() || course.courseName.isBlank()) return
            val key = "${course.courseId}::${course.clazzId}"
            val existing = seen[key]
            if (existing == null) {
                seen[key] = course
            } else {
                seen[key] = existing.copy(
                    cpi = existing.cpi.ifBlank { course.cpi },
                    enc = existing.enc.ifBlank { course.enc }
                )
            }
        }

        // 1. 优先按课程卡片容器解析（栈深度配对，支持嵌套 <div>/<li>）
        val courseCardBlocks = extractBalancedTagBlocks(
            html = cleaned,
            tagNames = setOf("li", "div"),
            includeNested = true
        ) { _, openTag -> courseClassAttrRegex.containsMatchIn(openTag) }
        for (block in courseCardBlocks) {
            if (countDistinctCourseIdsInBlock(block) > 1) continue
            val params = extractCourseParamsFromBlock(block)
            val courseId = params["courseid"].orEmpty()
            val clazzId = params["clazzid"].orEmpty()
            if (courseId.isBlank() || clazzId.isBlank()) continue

            val courseName = extractCourseNameFromBlock(block)
            if (courseName.isNotBlank()) {
                register(
                    XuexitongCourse(
                        courseId = courseId,
                        clazzId = clazzId,
                        cpi = params["cpi"].orEmpty(),
                        courseName = courseName,
                        enc = params["enc"].orEmpty()
                    )
                )
            }
        }

        // 2. 兜底扫描含 courseId & clazzId 参数的 <a> 链接
        for (match in anchorRegex.findAll(cleaned)) {
            val attrs = parseAttributes(match.groupValues[1])
            val href = decodeHtmlEntities(attrs["href"].orEmpty())
            if (href.isBlank()) continue
            val query = parseQueryParams(href)
            val courseId = firstNonBlank(query["courseid"], query["courseId"], attrs["courseid"])
            val clazzId = firstNonBlank(query["clazzid"], query["clazzId"], query["classid"], query["classId"], attrs["clazzid"])
            if (courseId.isBlank() || clazzId.isBlank()) continue

            val name = decodeHtmlEntities(
                firstNonBlank(attrs["title"], stripHtmlTags(match.groupValues[2]))
            ).replace(whitespaceRegex, " ").trim()
            if (name.isBlank() || name in genericActionTexts) continue

            register(
                XuexitongCourse(
                    courseId = courseId,
                    clazzId = clazzId,
                    cpi = firstNonBlank(query["cpi"], attrs["cpi"]),
                    courseName = name,
                    enc = firstNonBlank(query["enc"], query["workenc"], query["workEnc"], attrs["enc"])
                )
            )
        }

        return seen.values.toList()
    }

    fun parseAssignmentsFromHtml(
        html: String,
        courseName: String,
        referenceTime: LocalDateTime = LocalDateTime.now(),
        baseUrl: String = "https://mooc1.chaoxing.com"
    ): List<XuexitongRawAssignment> {
        if (html.isBlank()) return emptyList()
        val cleaned = scriptOrStyleRegex.replace(html, "")
        val blocks = extractAssignmentBlocks(cleaned)
        if (blocks.isEmpty()) return emptyList()

        val results = mutableListOf<XuexitongRawAssignment>()
        val seenKeys = HashSet<String>()
        val cleanCourse = decodeHtmlEntities(courseName).replace(whitespaceRegex, " ").trim()

        for (block in blocks) {
            val workUrl = extractWorkUrl(block, baseUrl)
            val title = extractAssignmentTitle(block)
            val statusText = extractStatusText(block, title)
            val (deadlineText, deadline) = extractDeadline(block, referenceTime)

            if (title.isBlank()) continue
            // 过滤导航栏/分页等无关块：无状态且无截止时间时，仅保留具备具体作答/详情特征的链接
            if (statusText.isBlank() && deadlineText == null && !isSpecificWorkDetailUrl(workUrl)) continue

            val dedupKey = "${title.lowercase()}::${workUrl.orEmpty()}"
            if (!seenKeys.add(dedupKey)) continue

            results.add(
                XuexitongRawAssignment(
                    courseName = cleanCourse,
                    title = title,
                    statusText = statusText,
                    deadlineText = deadlineText,
                    deadline = deadline,
                    workUrl = workUrl
                )
            )
        }
        return results
    }

    fun parseDeadline(
        deadlineText: String,
        referenceTime: LocalDateTime = LocalDateTime.now()
    ): LocalDateTime? {
        val cleaned = decodeHtmlEntities(deadlineText).replace(whitespaceRegex, " ").trim()
        if (cleaned.isBlank()) return null

        relativeCountdownRegex.find(cleaned)?.let { match ->
            val days = match.groupValues[1].toLongOrNull() ?: 0L
            val hours = match.groupValues[2].toLongOrNull() ?: 0L
            val minutes = match.groupValues[3].toLongOrNull() ?: 0L
            if (days > 0L || hours > 0L || minutes > 0L) {
                return referenceTime
                    .plusDays(days)
                    .plusHours(hours)
                    .plusMinutes(minutes)
                    .withSecond(0)
                    .withNano(0)
            }
        }

        return ChineseDateTimeParser.parse(cleaned, referenceTime)?.dateTime
    }

    fun toUnsubmittedSignalItems(
        assignments: List<XuexitongRawAssignment>,
        referenceTime: LocalDateTime = LocalDateTime.now()
    ): List<SignalItem> {
        val items = mutableListOf<SignalItem>()
        for (assignment in assignments) {
            val title = assignment.title.trim()
            if (title.isBlank()) continue
            if (!isUnsubmittedStatus(assignment.statusText)) continue

            val course = assignment.courseName.trim()
            val normalizedTitle = TextNormalizer.normalizeTitle(title)
            val normalizedCourse = TextNormalizer.normalizeCourseOrGroup(course)
            val resolvedDeadline = assignment.deadline
                ?: assignment.deadlineText?.let { parseDeadline(it, referenceTime) }
            val type = inferAssignmentType(title)
            val statusLabel = assignment.statusText.trim().ifBlank { "未提交" }

            val rawContent = buildString {
                if (course.isNotBlank()) append("【").append(course).append("】")
                append(title)
                append("（").append(statusLabel).append("）")
                assignment.deadlineText?.takeIf { it.isNotBlank() }?.let {
                    append(" 截止：").append(it)
                }
            }
            val summary = buildString {
                append("学习通同步 · ").append(statusLabel)
                assignment.deadlineText?.takeIf { it.isNotBlank() }?.let {
                    append(" · ").append(it)
                }
            }

            items.add(
                SignalItem(
                    id = "xxt-${UUID.randomUUID().toString().take(8)}",
                    title = title,
                    normalizedTitle = normalizedTitle,
                    courseOrGroup = course,
                    normalizedCourse = normalizedCourse,
                    type = type,
                    primarySource = SignalSource.XUEXITONG,
                    sources = setOf(SignalSource.XUEXITONG),
                    deadline = resolvedDeadline,
                    deadlineText = assignment.deadlineText?.takeIf { it.isNotBlank() },
                    rawContent = rawContent,
                    summary = summary,
                    submissionInfo = SubmissionInfo(
                        method = "超星学习通",
                        target = assignment.workUrl?.takeIf { it.isNotBlank() } ?: course.takeIf { it.isNotBlank() }
                    ),
                    fingerprint = TextNormalizer.buildFingerprint(normalizedTitle, normalizedCourse, resolvedDeadline),
                    createdAt = referenceTime,
                    updatedAt = referenceTime
                )
            )
        }
        return items
    }

    internal fun isUnsubmittedStatus(statusText: String): Boolean {
        val trimmed = statusText.trim()
        if (trimmed.isBlank()) return true
        if (unsubmittedStatusKeywords.any { trimmed.contains(it) }) return true
        if (submittedStatusKeywords.any { trimmed.contains(it) }) return false
        // 含分数或已结束/已过期等非待交状态，默认过滤
        return false
    }

    internal fun inferAssignmentType(title: String): SignalType = when {
        title.contains("实验") -> SignalType.LAB
        title.contains("考试") || title.contains("测验") -> SignalType.EXAM
        else -> SignalType.ASSIGNMENT
    }

    internal fun decodeHtmlEntities(input: String): String {
        if (!input.contains('&')) return input
        var result = numericEntityRegex.replace(input) { match ->
            val hex = match.groupValues[1]
            val dec = match.groupValues[2]
            val codePoint = if (hex.isNotEmpty()) hex.toIntOrNull(16) else dec.toIntOrNull()
            if (codePoint != null && Character.isValidCodePoint(codePoint)) {
                String(Character.toChars(codePoint))
            } else {
                match.value
            }
        }
        val namedEntities = mapOf(
            "&nbsp;" to " ",
            "&lt;" to "<",
            "&gt;" to ">",
            "&quot;" to "\"",
            "&apos;" to "'",
            "&mdash;" to "—",
            "&ndash;" to "–",
            "&middot;" to "·",
            "&ldquo;" to "“",
            "&rdquo;" to "”",
            "&lsquo;" to "‘",
            "&rsquo;" to "’",
            "&amp;" to "&"
        )
        for ((entity, replacement) in namedEntities) {
            result = result.replace(entity, replacement)
        }
        return result
    }

    private fun extractCourseNodes(content: Map<*, *>?, channel: Map<*, *>): List<Map<*, *>> {
        val courseField = content?.get("course") ?: channel["course"]
        return when (courseField) {
            is Map<*, *> -> {
                val dataList = courseField["data"] as? List<*>
                if (dataList != null) {
                    dataList.filterIsInstance<Map<*, *>>()
                } else {
                    listOf(courseField)
                }
            }
            is List<*> -> courseField.filterIsInstance<Map<*, *>>()
            else -> listOfNotNull(content, channel)
        }
    }

    private fun extractCourseParamsFromBlock(block: String): Map<String, String> {
        val params = mutableMapOf<String, String>()

        fun putIfMissing(key: String, value: String?) {
            val clean = value?.trim().orEmpty()
            if (clean.isNotBlank() && params[key].isNullOrBlank()) {
                params[key] = clean
            }
        }

        // 从链接 query 参数提取
        for (anchor in anchorRegex.findAll(block)) {
            val attrs = parseAttributes(anchor.groupValues[1])
            val href = decodeHtmlEntities(attrs["href"].orEmpty())
            if (href.isNotBlank()) {
                val query = parseQueryParams(href)
                putIfMissing("courseid", query["courseid"] ?: query["courseId"])
                putIfMissing("clazzid", query["clazzid"] ?: query["clazzId"] ?: query["classid"] ?: query["classId"])
                putIfMissing("cpi", query["cpi"])
                putIfMissing("enc", query["enc"] ?: query["workenc"] ?: query["workEnc"])
            }
        }

        // 从元素属性提取（如 <li courseId="..." clazzId="..." personId="...">）
        val openTagEnd = block.indexOf('>').takeIf { it > 0 } ?: block.length
        val openAttrs = parseAttributes(block.substring(0, openTagEnd))
        putIfMissing("courseid", openAttrs["courseid"])
        putIfMissing("clazzid", openAttrs["clazzid"] ?: openAttrs["classid"])
        putIfMissing("cpi", openAttrs["cpi"] ?: openAttrs["personid"])
        putIfMissing("enc", openAttrs["enc"] ?: openAttrs["workenc"])

        // 从 hidden input 提取
        inputTagRegex.findAll(block).forEach { m ->
            val attrs = parseAttributes(m.groupValues[1])
            val keyHint = (attrs["name"] ?: attrs["class"] ?: attrs["id"]).orEmpty().lowercase()
            val value = attrs["value"].orEmpty()
            when {
                keyHint.contains("courseid") -> putIfMissing("courseid", value)
                keyHint.contains("clazzid") || keyHint.contains("classid") -> putIfMissing("clazzid", value)
                keyHint.contains("cpi") || keyHint.contains("personid") -> putIfMissing("cpi", value)
                keyHint == "enc" || keyHint.contains("workenc") -> putIfMissing("enc", value)
            }
        }

        return params
    }

    private fun extractCourseNameFromBlock(block: String): String {
        val courseNameBlocks = extractBalancedTagBlocks(
            html = block,
            tagNames = setOf("span", "a", "h3", "h4", "p"),
            includeNested = true
        ) { _, openTag -> courseNameClassAttrRegex.containsMatchIn(openTag) }
        for (elemBlock in courseNameBlocks) {
            val openTag = elemBlock.substringBefore('>')
            val attrs = parseAttributes(openTag)
            val candidate = firstNonBlank(attrs["title"], stripHtmlTags(elemBlock))
            if (candidate.isNotBlank()) return decodeHtmlEntities(candidate).replace(whitespaceRegex, " ").trim()
        }

        headingRegex.find(block)?.let { match ->
            val candidate = stripHtmlTags(match.groupValues[1])
            if (candidate.isNotBlank()) return decodeHtmlEntities(candidate).replace(whitespaceRegex, " ").trim()
        }

        for (anchor in anchorRegex.findAll(block)) {
            val attrs = parseAttributes(anchor.groupValues[1])
            val candidate = firstNonBlank(attrs["title"], stripHtmlTags(anchor.groupValues[2]))
            val decoded = decodeHtmlEntities(candidate).replace(whitespaceRegex, " ").trim()
            if (decoded.isNotBlank() && decoded !in genericActionTexts) {
                return decoded
            }
        }

        return ""
    }

    private fun extractAssignmentBlocks(html: String): List<String> {
        val blocks = mutableListOf<String>()
        blocks.addAll(extractBalancedTagBlocks(html, setOf("li"), includeNested = false))
        blocks.addAll(extractBalancedTagBlocks(html, setOf("tr"), includeNested = false))
        return blocks
    }

    /**
     * 基于栈深度的配对 HTML 标签块扫描，正确处理嵌套同标签（如嵌套 <div>/<li>）。
     */
    private fun extractBalancedTagBlocks(
        html: String,
        tagNames: Set<String>,
        includeNested: Boolean = false,
        openTagPredicate: (tagName: String, openTag: String) -> Boolean = { _, _ -> true }
    ): List<String> {
        val stacks = HashMap<String, ArrayDeque<Pair<Int, Boolean>>>(tagNames.size)
        val matchedRanges = mutableListOf<IntRange>()

        for (match in htmlTagTokenRegex.findAll(html)) {
            val isClosing = match.groupValues[1] == "/"
            val tagName = match.groupValues[2].lowercase()
            if (tagName !in tagNames) continue
            val isSelfClosing = !isClosing && match.groupValues[3].trimEnd().endsWith("/")
            if (isSelfClosing) continue

            val stack = stacks.getOrPut(tagName) { ArrayDeque() }
            if (!isClosing) {
                val shouldRecord = (includeNested || stack.none { it.second }) &&
                    openTagPredicate(tagName, match.value)
                stack.addLast(match.range.first to shouldRecord)
            } else if (stack.isNotEmpty()) {
                val (startIdx, shouldRecord) = stack.removeLast()
                if (shouldRecord) {
                    matchedRanges.add(startIdx..match.range.last)
                }
            }
        }

        return matchedRanges
            .sortedBy { it.first }
            .map { html.substring(it.first, it.last + 1) }
    }

    private fun countDistinctCourseIdsInBlock(block: String): Int {
        val ids = HashSet<String>()
        for (anchor in anchorRegex.findAll(block)) {
            val attrs = parseAttributes(anchor.groupValues[1])
            val href = decodeHtmlEntities(attrs["href"].orEmpty())
            if (href.isNotBlank()) {
                val query = parseQueryParams(href)
                val id = firstNonBlank(query["courseid"], query["courseId"])
                if (id.isNotBlank()) ids.add(id)
            }
        }
        inputTagRegex.findAll(block).forEach { m ->
            val attrs = parseAttributes(m.groupValues[1])
            val keyHint = (attrs["name"] ?: attrs["class"] ?: attrs["id"]).orEmpty().lowercase()
            if (keyHint.contains("courseid")) {
                attrs["value"]?.trim()?.takeIf { it.isNotBlank() }?.let { ids.add(it) }
            }
        }
        return ids.size
    }

    private fun isSpecificWorkDetailUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val lower = url.lowercase()
        return lower.contains("dowork") ||
            lower.contains("dohomework") ||
            lower.contains("workid=") ||
            lower.contains("homeworkid=") ||
            lower.contains("examid=")
    }

    private fun extractWorkUrl(block: String, baseUrl: String): String? {
        val candidates = mutableListOf<String>()
        val openTagEnd = block.indexOf('>').takeIf { it > 0 } ?: block.length
        val openAttrs = parseAttributes(block.substring(0, openTagEnd))
        listOf("data", "data-url", "href").forEach { key ->
            openAttrs[key]?.let { candidates.add(it) }
        }
        for (anchor in anchorRegex.findAll(block)) {
            val attrs = parseAttributes(anchor.groupValues[1])
            attrs["href"]?.let { candidates.add(it) }
            attrs["data"]?.let { candidates.add(it) }
            attrs["data-url"]?.let { candidates.add(it) }
        }

        val valid = candidates
            .map { decodeHtmlEntities(it).trim() }
            .filter {
                it.isNotBlank() &&
                    !it.startsWith("#") &&
                    !it.startsWith("javascript:", ignoreCase = true)
            }

        val chosen = valid.firstOrNull {
            val lower = it.lowercase()
            lower.contains("work") || lower.contains("homework") || lower.contains("exam")
        } ?: valid.firstOrNull() ?: return null

        return resolveHttpsUrl(chosen, baseUrl)
    }

    private fun resolveHttpsUrl(rawUrl: String, baseUrl: String): String? {
        val normalizedInput = when {
            rawUrl.startsWith("//") -> "https:$rawUrl"
            else -> rawUrl
        }
        val resolved = runCatching {
            val base = URI(baseUrl.trim())
            base.resolve(normalizedInput).toString()
        }.getOrNull() ?: return null

        val uri = runCatching { URI(resolved) }.getOrNull() ?: return null
        val host = uri.host?.lowercase().orEmpty()
        if (uri.scheme.equals("http", ignoreCase = true) &&
            (host == "chaoxing.com" || host.endsWith(".chaoxing.com"))
        ) {
            return "https://" + resolved.removePrefix("http://")
        }
        return resolved
    }

    private fun extractAssignmentTitle(block: String): String {
        val titleBlocks = extractBalancedTagBlocks(
            html = block,
            tagNames = setOf("p", "span", "h3", "h4", "div"),
            includeNested = true
        ) { _, openTag -> workTitleClassAttrRegex.containsMatchIn(openTag) }
        for (elemBlock in titleBlocks) {
            val openTag = elemBlock.substringBefore('>')
            val attrs = parseAttributes(openTag)
            val candidate = firstNonBlank(attrs["title"], stripHtmlTags(elemBlock))
            val decoded = decodeHtmlEntities(candidate).replace(whitespaceRegex, " ").trim()
            if (decoded.isNotBlank() && decoded !in genericActionTexts) return decoded
        }

        for (anchor in anchorRegex.findAll(block)) {
            val attrs = parseAttributes(anchor.groupValues[1])
            val inner = stripHtmlTags(anchor.groupValues[2])
            val attrTitle = attrs["title"].orEmpty()
            val candidate = when {
                attrTitle.isNotBlank() && (inner.isBlank() || inner in genericActionTexts || inner.endsWith("...") || inner.endsWith("…")) -> attrTitle
                inner.isNotBlank() && inner !in genericActionTexts -> inner
                attrTitle.isNotBlank() -> attrTitle
                else -> ""
            }
            val decoded = decodeHtmlEntities(candidate).replace(whitespaceRegex, " ").trim()
            if (decoded.isNotBlank() && decoded !in genericActionTexts) return decoded
        }

        headingRegex.find(block)?.let { match ->
            val decoded = decodeHtmlEntities(stripHtmlTags(match.groupValues[1])).replace(whitespaceRegex, " ").trim()
            if (decoded.isNotBlank() && decoded !in genericActionTexts) return decoded
        }

        return ""
    }

    private fun extractStatusText(block: String, extractedTitle: String = ""): String {
        val statusBlocks = extractBalancedTagBlocks(
            html = block,
            tagNames = setOf("p", "span", "strong", "em", "div"),
            includeNested = true
        ) { _, openTag -> statusClassAttrRegex.containsMatchIn(openTag) }
            .sortedBy { it.length }
        for (elemBlock in statusBlocks) {
            val text = decodeHtmlEntities(stripHtmlTags(elemBlock)).replace(whitespaceRegex, " ").trim()
            if (text.isNotBlank()) return text
        }

        val rawPlainText = decodeHtmlEntities(stripHtmlTags(block)).replace(whitespaceRegex, " ").trim()
        val plainText = if (extractedTitle.isNotBlank()) {
            rawPlainText.replace(extractedTitle, " ").replace(whitespaceRegex, " ").trim()
        } else {
            rawPlainText
        }
        statusLabelRegex.find(plainText)?.let { match ->
            val text = match.groupValues[1].trim()
            if (text.isNotBlank()) return text
        }

        val matchedUnsubmitted = unsubmittedStatusKeywords.firstOrNull { plainText.contains(it) }
        if (matchedUnsubmitted != null) return matchedUnsubmitted

        val matchedSubmitted = submittedStatusKeywords.firstOrNull { plainText.contains(it) }
        if (matchedSubmitted != null) return matchedSubmitted

        return ""
    }

    private fun extractDeadline(
        block: String,
        referenceTime: LocalDateTime
    ): Pair<String?, LocalDateTime?> {
        val plainText = decodeHtmlEntities(stripHtmlTags(block))
        val textWithoutStartTime = startTimeSegmentRegex.replace(plainText, " ")

        // 1. 优先识别显式相对倒计时（如 剩余 2天5小时）
        relativeCountdownRegex.find(textWithoutStartTime)?.let { match ->
            val matchedText = match.value.replace(whitespaceRegex, " ").trim()
            val parsed = parseDeadline(matchedText, referenceTime)
            if (parsed != null) return matchedText to parsed
        }

        // 2. 显式“截止时间：...”标签
        deadlineLabelRegex.find(textWithoutStartTime)?.let { match ->
            val rawValue = match.groupValues[1]
                .substringBefore("作业状态")
                .substringBefore("状态")
                .trim()
            val parsed = parseDeadline(rawValue, referenceTime)
            if (parsed != null) return rawValue to parsed
        }

        // 3. 含 time/deadline class 的元素（跳过“开始时间”）
        val timeBlocks = extractBalancedTagBlocks(
            html = block,
            tagNames = setOf("div", "span", "p"),
            includeNested = true
        ) { _, openTag -> timeClassAttrRegex.containsMatchIn(openTag) }
        for (elemBlock in timeBlocks) {
            val text = decodeHtmlEntities(stripHtmlTags(elemBlock)).replace(whitespaceRegex, " ").trim()
            if (text.isBlank() || text.contains("开始时间") || text.contains("发布时间")) continue
            val parsed = parseDeadline(text, referenceTime)
            if (parsed != null) return text to parsed
        }

        // 4. 兜底在去除开始时间后的纯文本中提取绝对时间
        ChineseDateTimeParser.parse(textWithoutStartTime, referenceTime)?.let { parsed ->
            return parsed.matchedText to parsed.dateTime
        }

        return null to null
    }

    private fun parseAttributes(tagFragment: String): Map<String, String> {
        val attrs = mutableMapOf<String, String>()
        attrDoubleQuoteRegex.findAll(tagFragment).forEach { m ->
            attrs[m.groupValues[1].lowercase()] = m.groupValues[2]
        }
        attrSingleQuoteRegex.findAll(tagFragment).forEach { m ->
            attrs.putIfAbsent(m.groupValues[1].lowercase(), m.groupValues[2])
        }
        return attrs
    }

    private fun parseQueryParams(url: String): Map<String, String> {
        val queryPart = url.substringAfter('?', missingDelimiterValue = "").substringBefore('#')
        if (queryPart.isBlank()) return emptyMap()
        val map = mutableMapOf<String, String>()
        for (pair in queryPart.split('&')) {
            val eqIdx = pair.indexOf('=')
            if (eqIdx <= 0) continue
            val key = pair.substring(0, eqIdx).trim()
            val value = pair.substring(eqIdx + 1).trim()
            if (key.isNotBlank()) {
                map[key] = value
                map.putIfAbsent(key.lowercase(), value)
            }
        }
        return map
    }

    private fun stripHtmlTags(html: String): String {
        return htmlTagRegex.replace(html, " ").replace(whitespaceRegex, " ").trim()
    }

    private fun stringValue(value: Any?): String? = when (value) {
        null -> null
        is String -> value.trim()
        is Number -> {
            val d = value.toDouble()
            if (d == d.toLong().toDouble()) d.toLong().toString() else value.toString()
        }
        is Boolean -> value.toString()
        else -> value.toString().trim()
    }

    private fun firstNonBlank(vararg values: String?): String {
        return values.firstOrNull { !it.isNullOrBlank() }?.trim().orEmpty()
    }

    /** 极简纯 Kotlin JSON 解析器，避免为 :core-domain 引入任何第三方 JSON 依赖。 */
    private class SimpleJsonParser(private val src: String) {
        private var pos = 0

        fun parse(): Any? {
            skipWhitespace()
            val value = parseValue()
            skipWhitespace()
            return value
        }

        private fun parseValue(): Any? {
            skipWhitespace()
            if (pos >= src.length) throw IllegalArgumentException("Unexpected end of JSON")
            return when (src[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> parseLiteral("true", true)
                'f' -> parseLiteral("false", false)
                'n' -> parseLiteral("null", null)
                '-', in '0'..'9' -> parseNumber()
                else -> throw IllegalArgumentException("Unexpected char '${src[pos]}' at $pos")
            }
        }

        private fun parseObject(): Map<String, Any?> {
            pos++ // '{'
            val map = LinkedHashMap<String, Any?>()
            skipWhitespace()
            if (pos < src.length && src[pos] == '}') {
                pos++
                return map
            }
            while (pos < src.length) {
                skipWhitespace()
                val key = parseString()
                skipWhitespace()
                if (pos >= src.length || src[pos] != ':') {
                    throw IllegalArgumentException("Expected ':' at $pos")
                }
                pos++
                val value = parseValue()
                map[key] = value
                skipWhitespace()
                when {
                    pos < src.length && src[pos] == ',' -> pos++
                    pos < src.length && src[pos] == '}' -> {
                        pos++
                        return map
                    }
                    else -> throw IllegalArgumentException("Expected ',' or '}' at $pos")
                }
            }
            throw IllegalArgumentException("Unterminated JSON object")
        }

        private fun parseArray(): List<Any?> {
            pos++ // '['
            val list = mutableListOf<Any?>()
            skipWhitespace()
            if (pos < src.length && src[pos] == ']') {
                pos++
                return list
            }
            while (pos < src.length) {
                list.add(parseValue())
                skipWhitespace()
                when {
                    pos < src.length && src[pos] == ',' -> pos++
                    pos < src.length && src[pos] == ']' -> {
                        pos++
                        return list
                    }
                    else -> throw IllegalArgumentException("Expected ',' or ']' at $pos")
                }
            }
            throw IllegalArgumentException("Unterminated JSON array")
        }

        private fun parseString(): String {
            if (pos >= src.length || src[pos] != '"') {
                throw IllegalArgumentException("Expected '\"' at $pos")
            }
            pos++
            val sb = StringBuilder()
            while (pos < src.length) {
                val ch = src[pos++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= src.length) throw IllegalArgumentException("Unterminated escape")
                        when (val esc = src[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > src.length) throw IllegalArgumentException("Invalid unicode escape")
                                val hex = src.substring(pos, pos + 4)
                                sb.append(hex.toInt(16).toChar())
                                pos += 4
                            }
                            else -> sb.append(esc)
                        }
                    }
                    else -> sb.append(ch)
                }
            }
            throw IllegalArgumentException("Unterminated JSON string")
        }

        private fun parseNumber(): Number {
            val start = pos
            if (src[pos] == '-') pos++
            while (pos < src.length && src[pos] in '0'..'9') pos++
            var isFloat = false
            if (pos < src.length && src[pos] == '.') {
                isFloat = true
                pos++
                while (pos < src.length && src[pos] in '0'..'9') pos++
            }
            if (pos < src.length && (src[pos] == 'e' || src[pos] == 'E')) {
                isFloat = true
                pos++
                if (pos < src.length && (src[pos] == '+' || src[pos] == '-')) pos++
                while (pos < src.length && src[pos] in '0'..'9') pos++
            }
            val token = src.substring(start, pos)
            return if (isFloat) token.toDouble() else token.toLongOrNull() ?: token.toDouble()
        }

        private fun parseLiteral(expected: String, value: Any?): Any? {
            if (!src.startsWith(expected, pos)) {
                throw IllegalArgumentException("Expected '$expected' at $pos")
            }
            pos += expected.length
            return value
        }

        private fun skipWhitespace() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
        }
    }
}
