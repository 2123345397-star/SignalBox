package com.signalbox.app.data.study

import com.signalbox.app.BuildConfig
import com.signalbox.domain.service.StudyPageGuard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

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
                val rawBody = stream?.use { it.readBytes().toString(StandardCharsets.UTF_8) }.orEmpty()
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

    companion object {
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val READ_TIMEOUT_MS = 90_000
    }
}
