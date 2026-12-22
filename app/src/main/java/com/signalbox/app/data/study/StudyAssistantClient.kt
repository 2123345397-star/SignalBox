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
 * 调用自托管阿里云 GLM-4-Flash 防盗刷代理（禁重定向、仅信任配置主机、不携带任何学习通 Cookie）。
 */
class StudyAssistantClient(
    private val proxyUrl: String = BuildConfig.STUDY_PROXY_URL,
    private val allowedHost: String = BuildConfig.UPDATE_ALLOWED_HOST
) {

    suspend fun explainQuestion(
        accessToken: String,
        questionText: String
    ): Result<StudyExplanationResult> = withContext(Dispatchers.IO) {
        try {
            val cleanToken = accessToken.trim()
            if (cleanToken.isBlank()) {
                return@withContext Result.failure(IllegalArgumentException("请先在设置中填入阿里云代理访问口令"))
            }
            val endpoint = StudyPageGuard.validateProxyEndpoint(proxyUrl, allowedHost)
                ?: return@withContext Result.failure(IllegalStateException("代理地址未通过主机校验"))

            val cleanedQuestion = StudyPageGuard.sanitizeQuestionText(questionText)
            if (cleanedQuestion.length < 4) {
                return@withContext Result.failure(IllegalArgumentException("题目文本过短，请先划选或补充题干"))
            }

            val payload = JSONObject().put("question", cleanedQuestion).toString()
            val bodyBytes = payload.toByteArray(StandardCharsets.UTF_8)
            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                doOutput = true
                setFixedLengthStreamingMode(bodyBytes.size)
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Authorization", "Bearer $cleanToken")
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
                        401 -> "访问口令无效，请检查设置中的口令"
                        403 -> "检测到考试页面内容，已拒绝解析"
                        429 -> "请求过于频繁或今日额度已用完，请稍后再试"
                        503 -> "阿里云代理尚未配置 GLM_API_KEY 或访问口令"
                        else -> "解析服务返回异常 HTTP $code"
                    }
                    return@withContext Result.failure(IllegalStateException(msg))
                }

                val explanation = json?.optString("explanation")?.trim().orEmpty()
                if (explanation.isBlank()) {
                    return@withContext Result.failure(IllegalStateException("模型未返回有效解析内容"))
                }
                val model = json?.optString("model")?.ifBlank { "glm-4-flash" } ?: "glm-4-flash"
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
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException(e.localizedMessage?.takeIf { it.isNotBlank() } ?: "连接阿里云解析代理失败")
            )
        }
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 8_000
        private const val READ_TIMEOUT_MS = 35_000
    }
}
