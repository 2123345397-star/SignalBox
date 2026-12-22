package com.signalbox.domain.service

import java.net.URI

/**
 * 学习通内置浏览页的学习解析助手边界守卫：
 * 1. 仅限 https://chaoxing.com 及子域名；
 * 2. 登录页不显示悬浮球；
 * 3. 检测到考试页 URL / 标题 / 倒计时特征时严格隐藏并禁用（fail-closed）；
 * 4. 校验阿里云代理端点主机名白名单与单题长度上限。
 */
object StudyPageGuard {

    const val DEFAULT_MAX_QUESTION_CHARS = 2500

    private val examPathRegex = Regex(
        """/(?:exam|exam-ans|examination|onlineexam|reversionpapermark|startexam|testpaper|papermark)(?:/|$|\?|_)|/exam/test|/mooc2-ans/exam|/course/exam|/work/exam""",
        RegexOption.IGNORE_CASE
    )

    private val examQueryRegex = Regex(
        """(?:^|[&?])(?:examrelationid|examid|reversionpapermark|startexam|testpaperid)=""",
        RegexOption.IGNORE_CASE
    )

    private val loginPathRegex = Regex("""/(?:mlogin|fanyalogin|login)(?:[/.]|$)""", RegexOption.IGNORE_CASE)

    private val examTitleKeywords = listOf(
        "在线考试", "期末考试", "期中考试", "模拟考试", "考试作答", "随堂考试",
        "补考", "考试说明", "考试系统", "考试倒计时", "考试", "final exam", "midterm exam", "online exam"
    )

    private val examSnippetMarkers = listOf(
        "距离考试结束", "考试剩余时间", "考试时间：", "整卷预览", "交卷倒计时",
        "确认交卷", "考试说明", "严禁切屏", "考试过程中请勿离开", "本场考试"
    )

    fun isAllowedChaoxingHttpsUrl(rawUrl: String?): Boolean {
        val candidate = rawUrl?.trim().orEmpty()
        if (candidate.isBlank()) return false
        val uri = runCatching { URI(candidate) }.getOrNull() ?: return false
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        val host = uri.host?.lowercase().orEmpty()
        return host == "chaoxing.com" || host.endsWith(".chaoxing.com")
    }

    fun isLoginPage(rawUrl: String?): Boolean {
        val candidate = rawUrl?.trim().orEmpty()
        val uri = runCatching { URI(candidate) }.getOrNull() ?: return true
        val host = uri.host?.lowercase().orEmpty()
        val path = uri.rawPath.orEmpty()
        if (host == "passport2.chaoxing.com" && loginPathRegex.containsMatchIn(path)) {
            return true
        }
        return path.contains("/v1/login", ignoreCase = true)
    }

    fun isExamPage(
        url: String?,
        title: String? = null,
        bodySnippet: String? = null
    ): Boolean {
        val candidateUrl = url?.trim().orEmpty()
        if (candidateUrl.isNotBlank()) {
            val uri = runCatching { URI(candidateUrl) }.getOrNull()
            if (uri != null) {
                val host = uri.host?.lowercase().orEmpty()
                if (host.startsWith("exam.") || host.contains(".exam.")) {
                    return true
                }
                val path = uri.rawPath.orEmpty()
                val query = uri.rawQuery.orEmpty()
                if (examPathRegex.containsMatchIn(path)) {
                    return true
                }
                if (query.isNotBlank() && examQueryRegex.containsMatchIn("?$query")) {
                    return true
                }
            }
        }

        val normalizedTitle = title?.trim()?.lowercase().orEmpty()
        if (normalizedTitle.isNotBlank() && examTitleKeywords.any { normalizedTitle.contains(it.lowercase()) }) {
            return true
        }

        val normalizedSnippet = bodySnippet?.trim()?.lowercase().orEmpty()
        if (normalizedSnippet.isNotBlank() && examSnippetMarkers.any { normalizedSnippet.contains(it.lowercase()) }) {
            return true
        }

        return false
    }

    fun isStudyAssistantAllowed(
        url: String?,
        title: String? = null,
        bodySnippet: String? = null
    ): Boolean {
        if (!isAllowedChaoxingHttpsUrl(url)) return false
        if (isLoginPage(url)) return false
        return !isExamPage(url = url, title = title, bodySnippet = bodySnippet)
    }

    fun sanitizeQuestionText(
        rawText: String,
        maxChars: Int = DEFAULT_MAX_QUESTION_CHARS
    ): String {
        val normalized = rawText
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .lines()
            .map { it.trim().replace(Regex("[ \\t\\u00A0]+"), " ") }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
            .trim()
        return if (normalized.length <= maxChars) normalized else normalized.take(maxChars).trimEnd()
    }

    fun validateProxyEndpoint(rawUrl: String, allowedHost: String): String? {
        val candidate = rawUrl.trim()
        if (candidate.isBlank()) return null
        val uri = runCatching { URI(candidate) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase().orEmpty()
        val host = uri.host?.lowercase().orEmpty()
        val expectedHost = allowedHost.trim().lowercase()
        if ((scheme != "http" && scheme != "https") || host.isBlank() || host != expectedHost) {
            return null
        }
        return uri.toString()
    }
}
