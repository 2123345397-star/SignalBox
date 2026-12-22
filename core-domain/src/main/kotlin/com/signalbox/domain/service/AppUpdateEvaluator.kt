package com.signalbox.domain.service

import java.net.URI

data class AppUpdateRelease(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val sha256: String,
    val changelog: String = "",
    val minAndroidSdk: Int = 26,
    val fileSizeBytes: Long = 0L
)

sealed interface UpdateCheckOutcome {
    data class UpdateAvailable(val release: AppUpdateRelease) : UpdateCheckOutcome
    data object UpToDate : UpdateCheckOutcome
    data class InvalidManifest(val reason: String) : UpdateCheckOutcome
}

/**
 * 校验并评估自托管版本清单（version.json）。
 * 强制校验：versionCode、64 位十六进制 SHA-256，以及下载主机名白名单（防明文 HTTP 重定向劫持）。
 */
object AppUpdateEvaluator {

    private val sha256Regex = Regex("^[0-9a-fA-F]{64}$")

    fun evaluate(
        currentVersionCode: Int,
        manifest: AppUpdateRelease?,
        baseUrl: String,
        allowedHost: String
    ): UpdateCheckOutcome {
        if (manifest == null) {
            return UpdateCheckOutcome.InvalidManifest("未检测到有效版本字段")
        }
        if (manifest.versionCode <= 0 || manifest.versionName.isBlank()) {
            return UpdateCheckOutcome.InvalidManifest("版本号配置无效")
        }
        if (manifest.versionCode <= currentVersionCode) {
            return UpdateCheckOutcome.UpToDate
        }
        val cleanSha = manifest.sha256.trim().lowercase()
        if (!sha256Regex.matches(cleanSha)) {
            return UpdateCheckOutcome.InvalidManifest("安装包 SHA-256 校验值缺失或格式非法")
        }

        val resolvedUrl = resolveAndValidateApkUrl(
            rawApkUrl = manifest.apkUrl.trim(),
            baseUrl = baseUrl,
            allowedHost = allowedHost
        ) ?: return UpdateCheckOutcome.InvalidManifest("安装包下载地址不在信任主机范围内")

        return UpdateCheckOutcome.UpdateAvailable(
            manifest.copy(
                versionName = manifest.versionName.trim(),
                apkUrl = resolvedUrl,
                sha256 = cleanSha,
                changelog = manifest.changelog.trim()
            )
        )
    }

    fun resolveAndValidateApkUrl(
        rawApkUrl: String,
        baseUrl: String,
        allowedHost: String
    ): String? {
        if (rawApkUrl.isBlank()) return null
        return try {
            val normalizedBase = if (baseUrl.endsWith("/")) baseUrl else "$baseUrl/"
            val baseUri = URI(normalizedBase)
            val resolved = baseUri.resolve(rawApkUrl)
            val scheme = resolved.scheme?.lowercase()
            val host = resolved.host?.lowercase()
            if ((scheme == "http" || scheme == "https") &&
                host != null &&
                host == allowedHost.trim().lowercase() &&
                resolved.port == baseUri.port &&
                resolved.userInfo == null &&
                resolved.path.orEmpty().lowercase().endsWith(".apk")
            ) {
                resolved.toString()
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }
}
