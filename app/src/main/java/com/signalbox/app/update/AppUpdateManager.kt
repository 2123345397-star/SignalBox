package com.signalbox.app.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.signalbox.app.BuildConfig
import com.signalbox.domain.service.AppUpdateEvaluator
import com.signalbox.domain.service.AppUpdateRelease
import com.signalbox.domain.service.UpdateCheckOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

enum class InstallLaunchResult {
    LAUNCHED_INSTALLER,
    NEED_UNKNOWN_SOURCES_PERMISSION
}

/**
 * 自托管阿里云静态 OTA 更新客户端：
 * 1. 拉取 version.json；
 * 2. 禁止跨主机重定向并流式校验 APK SHA-256；
 * 3. 通过 FileProvider 调起系统覆盖安装。
 */
object AppUpdateManager {

    private const val CONNECT_TIMEOUT_MS = 8_000
    private const val READ_TIMEOUT_MS = 12_000
    private const val DOWNLOAD_READ_TIMEOUT_MS = 30_000
    private const val MAX_MANIFEST_BYTES = 64 * 1024
    private const val MAX_APK_BYTES = 200L * 1024L * 1024L

    suspend fun checkForUpdate(): Result<UpdateCheckOutcome> = withContext(Dispatchers.IO) {
        try {
            val baseUrl = BuildConfig.UPDATE_BASE_URL
            val manifestUrl = (if (baseUrl.endsWith("/")) baseUrl else "$baseUrl/") +
                "version.json?t=${System.currentTimeMillis()}"
            val conn = (URL(manifestUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Cache-Control", "no-cache")
            }
            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    throw IllegalStateException("更新服务器返回 HTTP $code")
                }
                val body = conn.inputStream.use { input ->
                    val out = ByteArrayOutputStream()
                    val buffer = ByteArray(4 * 1024)
                    var totalRead = 0
                    while (totalRead <= MAX_MANIFEST_BYTES) {
                        currentCoroutineContext().ensureActive()
                        val remaining = MAX_MANIFEST_BYTES + 1 - totalRead
                        val read = input.read(buffer, 0, minOf(buffer.size, remaining))
                        if (read <= 0) break
                        out.write(buffer, 0, read)
                        totalRead += read
                    }
                    if (totalRead > MAX_MANIFEST_BYTES) {
                        throw IllegalStateException("版本清单体积异常")
                    }
                    String(out.toByteArray(), Charsets.UTF_8)
                }
                val manifest = parseManifestJson(body)
                val outcome = AppUpdateEvaluator.evaluate(
                    currentVersionCode = BuildConfig.VERSION_CODE,
                    manifest = manifest,
                    baseUrl = BuildConfig.UPDATE_BASE_URL,
                    allowedHost = BuildConfig.UPDATE_ALLOWED_HOST
                )
                Result.success(outcome)
            } finally {
                conn.disconnect()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun downloadAndVerifyApk(
        context: Context,
        release: AppUpdateRelease,
        onProgress: (Float) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            if (Build.VERSION.SDK_INT < release.minAndroidSdk) {
                throw IllegalStateException("新版本需要 Android API ${release.minAndroidSdk}+")
            }
            if (release.fileSizeBytes > MAX_APK_BYTES) {
                throw IllegalStateException("安装包体积超过安全上限（${MAX_APK_BYTES / (1024 * 1024)}MB）")
            }
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            val targetFile = File(updatesDir, "signalbox-v${release.versionCode}.apk")
            val partFile = File(updatesDir, "signalbox-v${release.versionCode}.apk.part")

            // 清理历史版本缓存文件，节省手机空间
            updatesDir.listFiles()?.forEach { file ->
                if (file.name != targetFile.name && file.name != partFile.name) {
                    file.delete()
                }
            }

            // 如果已存在完整且 SHA-256 一致的缓存包，直接复用
            if (targetFile.isFile &&
                targetFile.length() in 1L..MAX_APK_BYTES &&
                (release.fileSizeBytes <= 0L || targetFile.length() == release.fileSizeBytes) &&
                computeFileSha256(targetFile).equals(release.sha256, ignoreCase = true)
            ) {
                onProgress(1f)
                return@withContext Result.success(targetFile)
            }

            if (partFile.exists()) partFile.delete()

            val conn = (URL(release.apkUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = DOWNLOAD_READ_TIMEOUT_MS
            }
            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    throw IllegalStateException("安装包下载失败（HTTP $code）")
                }
                val contentLength = conn.contentLengthLong
                if (contentLength > MAX_APK_BYTES) {
                    throw IllegalStateException("安装包体积超过安全上限（${MAX_APK_BYTES / (1024 * 1024)}MB）")
                }
                if (release.fileSizeBytes > 0L && contentLength > 0L && contentLength != release.fileSizeBytes) {
                    throw IllegalStateException("安装包大小与版本清单不一致")
                }
                val totalBytes = contentLength.takeIf { it > 0L } ?: release.fileSizeBytes
                val digest = MessageDigest.getInstance("SHA-256")
                var downloaded = 0L

                conn.inputStream.use { input ->
                    FileOutputStream(partFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read <= 0) break
                            downloaded += read
                            if (downloaded > MAX_APK_BYTES) {
                                throw IllegalStateException("安装包体积超过安全上限（${MAX_APK_BYTES / (1024 * 1024)}MB）")
                            }
                            if (release.fileSizeBytes > 0L && downloaded > release.fileSizeBytes) {
                                throw IllegalStateException("安装包实际大小超出版本清单声明长度")
                            }
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            if (totalBytes > 0L) {
                                onProgress((downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f))
                            }
                        }
                    }
                }

                if (downloaded <= 0L) {
                    throw IllegalStateException("安装包下载为空，请重试")
                }
                if (release.fileSizeBytes > 0L && downloaded != release.fileSizeBytes) {
                    throw IllegalStateException("安装包下载不完整，长度与清单不一致")
                }

                val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
                if (!actualSha.equals(release.sha256, ignoreCase = true)) {
                    throw SecurityException("安装包 SHA-256 校验未通过，已自动丢弃以防篡改")
                }

                if (targetFile.exists()) targetFile.delete()
                if (!partFile.renameTo(targetFile)) {
                    partFile.copyTo(targetFile, overwrite = true)
                    partFile.delete()
                }
                onProgress(1f)
                Result.success(targetFile)
            } catch (e: CancellationException) {
                partFile.delete()
                throw e
            } catch (e: Exception) {
                partFile.delete()
                throw e
            } finally {
                conn.disconnect()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun launchInstaller(context: Context, apkFile: File): InstallLaunchResult {
        if (!apkFile.isFile || apkFile.length() <= 0L) {
            throw IllegalStateException("安装包缓存不存在或已损坏，请重新下载更新")
        }
        if (!context.packageManager.canRequestPackageInstalls()) {
            val permIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(permIntent)
            return InstallLaunchResult.NEED_UNKNOWN_SOURCES_PERMISSION
        }

        val apkUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(installIntent)
        return InstallLaunchResult.LAUNCHED_INSTALLER
    }

    private fun parseManifestJson(raw: String): AppUpdateRelease? {
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val versionCode = obj.optInt("versionCode", -1)
        val versionName = obj.optString("versionName", "")
        val apkUrl = obj.optString("apkUrl", "")
        val sha256 = obj.optString("sha256", "")
        if (versionCode <= 0 || versionName.isBlank() || apkUrl.isBlank()) {
            return null
        }
        return AppUpdateRelease(
            versionCode = versionCode,
            versionName = versionName,
            apkUrl = apkUrl,
            sha256 = sha256,
            changelog = obj.optString("changelog", ""),
            minAndroidSdk = obj.optInt("minAndroidSdk", 26),
            fileSizeBytes = obj.optLong("fileSizeBytes", 0L)
        )
    }

    private fun computeFileSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
