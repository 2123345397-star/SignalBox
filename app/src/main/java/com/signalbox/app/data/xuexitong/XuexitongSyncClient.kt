package com.signalbox.app.data.xuexitong

import com.signalbox.domain.model.SignalItem
import com.signalbox.domain.parser.XuexitongAssignmentParser
import com.signalbox.domain.parser.XuexitongCourse
import com.signalbox.domain.parser.XuexitongRawAssignment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.LocalDateTime

sealed interface XuexitongSyncResult {
    data class Success(
        val items: List<SignalItem>,
        val courseCount: Int,
        val rawAssignmentCount: Int
    ) : XuexitongSyncResult

    data class SessionExpired(val message: String) : XuexitongSyncResult

    data class NetworkError(val message: String) : XuexitongSyncResult
}

/**
 * 纯本地超星学习通 HTTPS 同步客户端（仅使用标准 HttpURLConnection/HttpsURLConnection）。
 */
class XuexitongSyncClient(
    private val parser: XuexitongAssignmentParser = XuexitongAssignmentParser()
) {

    suspend fun syncUnsubmittedAssignments(
        cookieHeader: String,
        referenceTime: LocalDateTime = LocalDateTime.now()
    ): XuexitongSyncResult = withContext(Dispatchers.IO) {
        if (!XuexitongCookieStore.hasAuthCookies(cookieHeader)) {
            return@withContext XuexitongSyncResult.SessionExpired("学习通登录凭证无效，请重新登录")
        }

        val courses = when (val courseFetch = fetchCourses(cookieHeader)) {
            is CourseFetchOutcome.Loaded -> courseFetch.courses
            is CourseFetchOutcome.SessionExpired -> {
                return@withContext XuexitongSyncResult.SessionExpired(courseFetch.message)
            }
            is CourseFetchOutcome.NetworkError -> {
                return@withContext XuexitongSyncResult.NetworkError(courseFetch.message)
            }
        }

        if (courses.isEmpty()) {
            return@withContext XuexitongSyncResult.Success(
                items = emptyList(),
                courseCount = 0,
                rawAssignmentCount = 0
            )
        }

        val allRawAssignments = mutableListOf<XuexitongRawAssignment>()
        var succeededCourses = 0
        var lastError: String? = null

        for (course in courses) {
            when (val workOutcome = fetchCourseAssignments(course, cookieHeader, referenceTime)) {
                is AssignmentFetchOutcome.Loaded -> {
                    succeededCourses++
                    allRawAssignments.addAll(workOutcome.assignments)
                }
                is AssignmentFetchOutcome.SessionExpired -> {
                    return@withContext XuexitongSyncResult.SessionExpired(workOutcome.message)
                }
                is AssignmentFetchOutcome.NetworkError -> {
                    lastError = workOutcome.message
                }
            }
        }

        if (succeededCourses == 0 && lastError != null) {
            return@withContext XuexitongSyncResult.NetworkError(lastError)
        }

        val unsubmittedItems = parser.toUnsubmittedSignalItems(allRawAssignments, referenceTime)
        XuexitongSyncResult.Success(
            items = unsubmittedItems,
            courseCount = courses.size,
            rawAssignmentCount = allRawAssignments.size
        )
    }

    private fun fetchCourses(cookieHeader: String): CourseFetchOutcome {
        val jsonResp = fetchChaoxingText(COURSE_LIST_JSON_URL, cookieHeader)
        val jsonError = when (jsonResp) {
            is HttpOutcome.Ok -> {
                if (parser.isSessionExpiredResponse(jsonResp.body, jsonResp.finalUrl)) {
                    return CourseFetchOutcome.SessionExpired("学习通登录已失效，请重新登录")
                }
                val parsed = parser.parseCoursesFromJson(jsonResp.body)
                if (parsed.isNotEmpty()) {
                    return CourseFetchOutcome.Loaded(parsed)
                }
                null
            }
            is HttpOutcome.SessionExpired -> return CourseFetchOutcome.SessionExpired(jsonResp.message)
            is HttpOutcome.Error -> jsonResp.message
        }

        val htmlResp = fetchChaoxingText(COURSE_LIST_HTML_URL, cookieHeader)
        return when (htmlResp) {
            is HttpOutcome.Ok -> {
                if (parser.isSessionExpiredResponse(htmlResp.body, htmlResp.finalUrl)) {
                    CourseFetchOutcome.SessionExpired("学习通登录已失效，请重新登录")
                } else {
                    CourseFetchOutcome.Loaded(parser.parseCoursesFromHtml(htmlResp.body))
                }
            }
            is HttpOutcome.SessionExpired -> CourseFetchOutcome.SessionExpired(htmlResp.message)
            is HttpOutcome.Error -> {
                if (jsonResp is HttpOutcome.Ok) {
                    CourseFetchOutcome.Loaded(emptyList())
                } else {
                    CourseFetchOutcome.NetworkError(jsonError ?: htmlResp.message)
                }
            }
        }
    }

    suspend fun loadCourses(cookieHeader: String): Result<List<XuexitongCourse>> = withContext(Dispatchers.IO) {
        if (!XuexitongCookieStore.hasAuthCookies(cookieHeader)) {
            return@withContext Result.failure(IllegalStateException("学习通登录凭证无效，请重新登录"))
        }
        when (val outcome = fetchCourses(cookieHeader)) {
            is CourseFetchOutcome.Loaded -> Result.success(outcome.courses)
            is CourseFetchOutcome.SessionExpired -> Result.failure(IllegalStateException(outcome.message))
            is CourseFetchOutcome.NetworkError -> Result.failure(IllegalStateException(outcome.message))
        }
    }

    suspend fun loadCourseAssignments(
        course: XuexitongCourse,
        cookieHeader: String,
        referenceTime: LocalDateTime = LocalDateTime.now()
    ): Result<List<XuexitongRawAssignment>> = withContext(Dispatchers.IO) {
        if (!XuexitongCookieStore.hasAuthCookies(cookieHeader)) {
            return@withContext Result.failure(IllegalStateException("学习通登录凭证无效，请重新登录"))
        }
        when (val outcome = fetchCourseAssignments(course, cookieHeader, referenceTime)) {
            is AssignmentFetchOutcome.Loaded -> Result.success(outcome.assignments)
            is AssignmentFetchOutcome.SessionExpired -> Result.failure(IllegalStateException(outcome.message))
            is AssignmentFetchOutcome.NetworkError -> Result.failure(IllegalStateException(outcome.message))
        }
    }

    fun buildCourseWorkListUrl(course: XuexitongCourse): String = buildString {
        append("https://mooc1.chaoxing.com/mooc2/work/list?courseId=")
        append(encodeParam(course.courseId))
        append("&classId=").append(encodeParam(course.clazzId))
        if (course.cpi.isNotBlank()) append("&cpi=").append(encodeParam(course.cpi))
        append("&ut=s")
        if (course.enc.isNotBlank()) append("&enc=").append(encodeParam(course.enc))
    }

    fun buildClassicWorkListUrl(course: XuexitongCourse): String = buildString {
        append("https://mooc1.chaoxing.com/work/getAllWork?courseId=")
        append(encodeParam(course.courseId))
        append("&classId=").append(encodeParam(course.clazzId))
        if (course.cpi.isNotBlank()) append("&cpi=").append(encodeParam(course.cpi))
        append("&ut=s")
    }

    private fun fetchCourseAssignments(
        course: XuexitongCourse,
        cookieHeader: String,
        referenceTime: LocalDateTime
    ): AssignmentFetchOutcome {
        val mooc2Url = buildCourseWorkListUrl(course)

        val primary = fetchChaoxingText(mooc2Url, cookieHeader)
        when (primary) {
            is HttpOutcome.SessionExpired -> return AssignmentFetchOutcome.SessionExpired(primary.message)
            is HttpOutcome.Ok -> {
                if (parser.isSessionExpiredResponse(primary.body, primary.finalUrl)) {
                    return AssignmentFetchOutcome.SessionExpired("学习通登录已失效，请重新登录")
                }
                val parsed = parser.parseAssignmentsFromHtml(
                    html = primary.body,
                    courseName = course.courseName,
                    referenceTime = referenceTime
                )
                if (parsed.isNotEmpty() || primary.body.contains("暂无作业")) {
                    return AssignmentFetchOutcome.Loaded(parsed)
                }
            }
            is HttpOutcome.Error -> {
                // 继续尝试旧版作业页兜底
            }
        }

        val classicUrl = buildString {
            append("https://mooc1.chaoxing.com/work/getAllWork?courseId=")
            append(encodeParam(course.courseId))
            append("&classId=").append(encodeParam(course.clazzId))
            if (course.cpi.isNotBlank()) append("&cpi=").append(encodeParam(course.cpi))
            append("&ut=s")
        }
        return when (val fallback = fetchChaoxingText(classicUrl, cookieHeader)) {
            is HttpOutcome.SessionExpired -> AssignmentFetchOutcome.SessionExpired(fallback.message)
            is HttpOutcome.Ok -> {
                if (parser.isSessionExpiredResponse(fallback.body, fallback.finalUrl)) {
                    AssignmentFetchOutcome.SessionExpired("学习通登录已失效，请重新登录")
                } else {
                    AssignmentFetchOutcome.Loaded(
                        parser.parseAssignmentsFromHtml(
                            html = fallback.body,
                            courseName = course.courseName,
                            referenceTime = referenceTime
                        )
                    )
                }
            }
            is HttpOutcome.Error -> {
                if (primary is HttpOutcome.Ok) {
                    AssignmentFetchOutcome.Loaded(emptyList())
                } else {
                    AssignmentFetchOutcome.NetworkError((primary as? HttpOutcome.Error)?.message ?: fallback.message)
                }
            }
        }
    }

    private fun fetchChaoxingText(initialUrl: String, cookieHeader: String): HttpOutcome {
        var currentUrl = initialUrl
        for (hop in 0..MAX_REDIRECTS) {
            if (!isAllowedChaoxingHttpsUrl(currentUrl)) {
                return HttpOutcome.Error("已拦截非超星 HTTPS 地址，拒绝发送登录凭证")
            }

            var connection: HttpURLConnection? = null
            try {
                connection = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = TIMEOUT_MILLIS
                    readTimeout = TIMEOUT_MILLIS
                    instanceFollowRedirects = false
                    setRequestProperty("Cookie", cookieHeader)
                    setRequestProperty("User-Agent", USER_AGENT)
                    setRequestProperty("Accept", "text/html,application/json,application/xhtml+xml,*/*;q=0.8")
                    setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9")
                    setRequestProperty("Referer", "https://mooc1.chaoxing.com/")
                }

                val statusCode = connection.responseCode
                if (statusCode in REDIRECT_STATUS_CODES) {
                    if (hop == MAX_REDIRECTS) {
                        return HttpOutcome.Error("请求重定向次数过多")
                    }
                    val location = connection.getHeaderField("Location")?.trim()
                    if (location.isNullOrBlank()) {
                        return HttpOutcome.Error("重定向响应缺少目标地址")
                    }
                    val nextUrl = runCatching { URI(currentUrl).resolve(location).toString() }.getOrNull()
                        ?: return HttpOutcome.Error("重定向目标地址格式无效")
                    if (parser.isSessionExpiredResponse("", nextUrl)) {
                        return HttpOutcome.SessionExpired("学习通登录已失效，请重新登录")
                    }
                    if (!isAllowedChaoxingHttpsUrl(nextUrl)) {
                        return HttpOutcome.Error("重定向至非超星 HTTPS 域名，已中止请求")
                    }
                    currentUrl = nextUrl
                    continue
                }

                val stream = if (statusCode in 200..299) connection.inputStream else connection.errorStream
                val body = stream?.use { input ->
                    BufferedReader(InputStreamReader(input, StandardCharsets.UTF_8)).readText()
                }.orEmpty()

                if (statusCode == 401) {
                    return HttpOutcome.SessionExpired("学习通认证已过期（HTTP 401），请重新登录")
                }
                if (statusCode == 403) {
                    return if (parser.isSessionExpiredResponse(body, currentUrl)) {
                        HttpOutcome.SessionExpired("学习通认证已过期（HTTP 403），请重新登录")
                    } else {
                        HttpOutcome.Error("学习通拒绝访问（HTTP 403），请稍后重试")
                    }
                }
                if (statusCode !in 200..299) {
                    return if (parser.isSessionExpiredResponse(body, currentUrl)) {
                        HttpOutcome.SessionExpired("学习通登录已失效，请重新登录")
                    } else {
                        HttpOutcome.Error("学习通返回异常状态码 HTTP $statusCode")
                    }
                }
                return HttpOutcome.Ok(body = body, finalUrl = currentUrl)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return HttpOutcome.Error(e.message?.takeIf { it.isNotBlank() } ?: "网络连接失败，请稍后重试")
            } finally {
                connection?.disconnect()
            }
        }
        return HttpOutcome.Error("请求重定向次数过多")
    }

    private fun encodeParam(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.name())

    private sealed interface HttpOutcome {
        data class Ok(val body: String, val finalUrl: String) : HttpOutcome
        data class SessionExpired(val message: String) : HttpOutcome
        data class Error(val message: String) : HttpOutcome
    }

    private sealed interface CourseFetchOutcome {
        data class Loaded(val courses: List<XuexitongCourse>) : CourseFetchOutcome
        data class SessionExpired(val message: String) : CourseFetchOutcome
        data class NetworkError(val message: String) : CourseFetchOutcome
    }

    private sealed interface AssignmentFetchOutcome {
        data class Loaded(val assignments: List<XuexitongRawAssignment>) : AssignmentFetchOutcome
        data class SessionExpired(val message: String) : AssignmentFetchOutcome
        data class NetworkError(val message: String) : AssignmentFetchOutcome
    }

    companion object {
        private const val TIMEOUT_MILLIS = 15_000
        private const val MAX_REDIRECTS = 5
        private const val COURSE_LIST_JSON_URL =
            "https://mooc1-api.chaoxing.com/mycourse/backclazzdata?view=json&rss=1"
        private const val COURSE_LIST_HTML_URL =
            "https://mooc2-ans.chaoxing.com/mooc2-ans/visit/courses/list"
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

        private val REDIRECT_STATUS_CODES = setOf(301, 302, 303, 307, 308)

        fun isAllowedChaoxingHttpsUrl(rawUrl: String): Boolean {
            val uri = runCatching { URI(rawUrl) }.getOrNull() ?: return false
            if (!uri.scheme.equals("https", ignoreCase = true)) return false
            val host = uri.host?.lowercase().orEmpty()
            return host == "chaoxing.com" || host.endsWith(".chaoxing.com")
        }
    }
}
