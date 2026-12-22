package com.signalbox.app.data.study

import com.signalbox.app.BuildConfig
import com.signalbox.domain.model.SignalItem
import com.signalbox.domain.model.SignalSource
import com.signalbox.domain.model.SignalType
import com.signalbox.domain.model.SubmissionInfo
import com.signalbox.domain.parser.ChineseDateTimeParser
import com.signalbox.domain.parser.TextNormalizer
import com.signalbox.domain.service.StudyPageGuard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID

data class StudyExplanationResult(
    val explanation: String,
    val model: String,
    val remainingToday: Int?
)

/**
 * 调用自托管阿里云 GLM-4-Flash 代理（免口令版；禁重定向、仅信任配置主机、不带任何学习通 Cookie）。
 */
class StudyAssistantClient(
    private val proxyUrl: String = BuildConfig.STUDY_PROXY_URL,
    private val allowedHost: String = BuildConfig.UPDATE_ALLOWED_HOST
) {

    suspend fun explainQuestion(
        questionText: String,
        fastMode: Boolean = false
    ): Result<StudyExplanationResult> = withContext(Dispatchers.IO) {
        try {
            val endpoint = StudyPageGuard.validateProxyEndpoint(proxyUrl, allowedHost)
                ?: return@withContext Result.failure(IllegalStateException("代理地址未通过主机校验"))

            val cleanedQuestion = StudyPageGuard.sanitizeQuestionText(questionText)
            if (cleanedQuestion.length < 4) {
                return@withContext Result.failure(IllegalArgumentException("题目太短，请粘贴完整题干"))
            }

            val payload = JSONObject()
                .put("question", cleanedQuestion)
                .put("mode", if (fastMode) "fast" else "detail")
                .toString()
            val bodyBytes = payload.toByteArray(StandardCharsets.UTF_8)
            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                doOutput = true
                setFixedLengthStreamingMode(bodyBytes.size)
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }

            try {
                OutputStreamWriter(conn.outputStream, StandardCharsets.UTF_8).use { writer ->
                    writer.write(payload)
                    writer.flush()
                }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val rawBody = readUtf8Bounded(stream)
                val json = runCatching { JSONObject(rawBody) }.getOrNull()

                if (code !in 200..299) {
                    val serverError = json?.optString("error")?.takeIf { it.isNotBlank() }
                    val msg = serverError ?: when (code) {
                        403 -> "当前疑似考试内容，已停止解析"
                        429 -> "请求太频繁或今日额度已满，请稍后再试"
                        503 -> "解析服务未就绪，请稍后再试"
                        else -> "解析服务异常（HTTP $code）"
                    }
                    return@withContext Result.failure(IllegalStateException(msg))
                }

                val explanation = json?.optString("explanation")?.trim().orEmpty()
                if (explanation.isBlank()) {
                    return@withContext Result.failure(IllegalStateException("模型未返回有效解析"))
                }
                val model = json?.optString("model")?.ifBlank { "Signal 思考模型" } ?: "Signal 思考模型"
                val remaining = if (json != null && json.has("remainingToday")) {
                    json.optInt("remainingToday")
                } else {
                    null
                }
                Result.success(
                    StudyExplanationResult(
                        explanation = explanation,
                        model = model,
                        remainingToday = remaining
                    )
                )
            } finally {
                conn.disconnect()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: java.net.SocketTimeoutException) {
            Result.failure(IllegalStateException("分析超时，请先划选单题或减少当前页题目后再试"))
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException(
                    e.localizedMessage?.takeIf { it.isNotBlank() } ?: "网络较慢，请检查连接后重试"
                )
            )
        }
    }

    suspend fun parseTodos(
        rawText: String,
        courseHint: String = "",
        source: SignalSource = SignalSource.QQ_XIAOQ,
        referenceTime: LocalDateTime = LocalDateTime.now()
    ): Result<List<SignalItem>> = withContext(Dispatchers.IO) {
        try {
            val baseExplainUrl = StudyPageGuard.validateProxyEndpoint(proxyUrl, allowedHost)
                ?: return@withContext Result.failure(IllegalStateException("代理地址未通过主机校验"))
            val todoEndpoint = if (baseExplainUrl.endsWith("/explain")) {
                baseExplainUrl.removeSuffix("/explain") + "/parse-todos"
            } else {
                baseExplainUrl.trimEnd('/') + "/parse-todos"
            }
            val cleaned = rawText.trim().take(7_000)
            if (cleaned.length < 4) {
                return@withContext Result.failure(IllegalArgumentException("内容太短，请粘贴通知或小Q文本"))
            }

            val refFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
            val payload = JSONObject()
                .put("text", cleaned)
                .put("courseHint", courseHint.trim().take(40))
                .put("referenceTime", referenceTime.format(refFmt))
                .toString()
            val bodyBytes = payload.toByteArray(StandardCharsets.UTF_8)
            val conn = (URL(todoEndpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = 45_000
                doOutput = true
                setFixedLengthStreamingMode(bodyBytes.size)
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }

            try {
                OutputStreamWriter(conn.outputStream, StandardCharsets.UTF_8).use { writer ->
                    writer.write(payload)
                    writer.flush()
                }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val rawBody = readUtf8Bounded(stream)
                val json = runCatching { JSONObject(rawBody) }.getOrNull()
                if (code !in 200..299) {
                    val serverError = json?.optString("error")?.takeIf { it.isNotBlank() }
                    return@withContext Result.failure(
                        IllegalStateException(serverError ?: "AI 整理失败（HTTP $code）")
                    )
                }
                val arr = json?.optJSONArray("items")
                val items = mutableListOf<SignalItem>()
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val title = obj.optString("title").trim()
                        if (title.isBlank()) continue
                        val course = obj.optString("course").trim().ifBlank { courseHint.trim() }
                        val normalizedTitle = TextNormalizer.normalizeTitle(title)
                        val normalizedCourse = TextNormalizer.normalizeCourseOrGroup(course)
                        val deadlineStr = obj.optString("deadline").trim()
                        val deadlineText = obj.optString("deadlineText").trim().ifBlank { deadlineStr.ifBlank { null } }
                        val parsedDeadline = deadlineText?.let {
                            ChineseDateTimeParser.parse(it, referenceTime)?.dateTime
                        } ?: runCatching {
                            if (deadlineStr.isNotBlank()) LocalDateTime.parse(deadlineStr, refFmt) else null
                        }.getOrNull()
                        val type = runCatching {
                            SignalType.valueOf(obj.optString("type").trim().uppercase())
                        }.getOrDefault(SignalType.NOTICE)
                        val summary = obj.optString("summary").trim().ifBlank { title }
                        items.add(
                            SignalItem(
                                id = "ai-${UUID.randomUUID().toString().take(8)}",
                                title = title,
                                normalizedTitle = normalizedTitle,
                                courseOrGroup = course,
                                normalizedCourse = normalizedCourse,
                                type = type,
                                primarySource = source,
                                sources = setOf(source),
                                deadline = parsedDeadline,
                                deadlineText = deadlineText,
                                rawContent = cleaned.take(600),
                                summary = summary,
                                submissionInfo = SubmissionInfo(
                                    method = obj.optString("method").trim().ifBlank { null },
                                    target = obj.optString("target").trim().ifBlank { null },
                                    namingTemplate = obj.optString("naming").trim().ifBlank { null }
                                ),
                                fingerprint = TextNormalizer.buildFingerprint(
                                    normalizedTitle,
                                    normalizedCourse,
                                    parsedDeadline
                                ),
                                createdAt = referenceTime,
                                updatedAt = referenceTime
                            )
                        )
                    }
                }
                Result.success(items)
            } finally {
                conn.disconnect()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: java.net.SocketTimeoutException) {
            Result.failure(IllegalStateException("AI 整理超时，请缩短文本或直接使用本地解析导入"))
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException(
                    e.localizedMessage?.takeIf { it.isNotBlank() } ?: "AI 整理失败，请检查网络或使用本地解析导入"
                )
            )
        }
    }

    private fun readUtf8Bounded(stream: InputStream?, maxBytes: Int = MAX_RESPONSE_BYTES): String {
        if (stream == null) return ""
        return stream.use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8_192)
            var remaining = maxBytes
            while (remaining > 0) {
                val read = input.read(buffer, 0, minOf(buffer.size, remaining))
                if (read <= 0) break
                output.write(buffer, 0, read)
                remaining -= read
            }
            output.toString(StandardCharsets.UTF_8.name())
        }
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val READ_TIMEOUT_MS = 90_000
        private const val MAX_RESPONSE_BYTES = 512 * 1024
    }
}
