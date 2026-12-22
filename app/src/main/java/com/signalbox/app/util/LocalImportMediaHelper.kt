package com.signalbox.app.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 纯本地文件读取（QQ 导出 TXT）与离线中文截图 OCR 工具，不上传任何数据。
 */
object LocalImportMediaHelper {

    private const val MAX_TXT_BYTES = 2 * 1024 * 1024
    private const val MAX_OCR_EDGE_PX = 2560
    private const val MAX_OCR_PIXELS = 4_000_000L

    private val legacyCallbackScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun readTextFromUri(context: Context, uri: Uri): String {
        val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var total = 0
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                total += read
                if (total > MAX_TXT_BYTES) {
                    throw IllegalArgumentException("TXT 文件超过 2MB，请导出最近一段时间记录后重试")
                }
                out.write(buf, 0, read)
            }
            out.toByteArray()
        } ?: throw IllegalStateException("无法读取所选文件")

        return decodeUtf8OrGbk(bytes)
    }

    suspend fun recognizeChineseTextFromUriSuspend(
        context: Context,
        uri: Uri
    ): Result<String> = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        var bitmap: Bitmap? = null
        var recognizer: TextRecognizer? = null

        try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            appContext.contentResolver.openInputStream(uri)?.use { input ->
                BitmapFactory.decodeStream(input, null, bounds)
            } ?: return@withContext Result.failure(
                IllegalStateException("无法加载该图片，请确认截图文件有效")
            )

            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return@withContext Result.failure(
                    IllegalStateException("无法解析该图片尺寸，请确认截图文件有效")
                )
            }

            val decodeOptions = BitmapFactory.Options().apply {
                inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight)
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            bitmap = appContext.contentResolver.openInputStream(uri)?.use { input ->
                BitmapFactory.decodeStream(input, null, decodeOptions)
            } ?: return@withContext Result.failure(
                IllegalStateException("无法解码该图片，请确认截图文件有效")
            )

            val rotationDegrees = readExifRotationDegrees(appContext, uri)
            val image = InputImage.fromBitmap(bitmap, rotationDegrees)
            val client = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
            recognizer = client

            val recognizedText = suspendCancellableCoroutine<String> { cont ->
                client.process(image)
                    .addOnSuccessListener { visionText ->
                        if (cont.isActive) {
                            cont.resume(visionText.text.trim())
                        }
                    }
                    .addOnFailureListener { err ->
                        if (cont.isActive) {
                            cont.resumeWithException(err)
                        }
                    }
                    .addOnCanceledListener {
                        if (cont.isActive) {
                            cont.cancel()
                        }
                    }
            }

            if (recognizedText.isBlank()) {
                Result.failure(IllegalStateException("未在截图中识别到可读文字，请换一张清晰截图"))
            } else {
                Result.success(recognizedText)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: OutOfMemoryError) {
            Result.failure(IllegalStateException("图片分辨率过高，内存不足，请裁剪或换一张清晰小图重试"))
        } catch (e: Exception) {
            Result.failure(IllegalStateException("离线识别失败：${e.localizedMessage ?: "请重试"}", e))
        } finally {
            runCatching { recognizer?.close() }
            runCatching { bitmap?.recycle() }
        }
    }

    /**
     * 向后兼容回调桥接，供尚未迁移至协程挂起调用的 UI 复用降采样与 IO 线程 OCR 能力。
     */
    fun recognizeChineseTextFromUri(
        context: Context,
        uri: Uri,
        onSuccess: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        val appContext = context.applicationContext
        legacyCallbackScope.launch {
            val result = recognizeChineseTextFromUriSuspend(appContext, uri)
            result.onSuccess(onSuccess).onFailure { err ->
                onError(err.message ?: "离线识别失败，请重试")
            }
        }
    }

    private fun calculateInSampleSize(width: Int, height: Int): Int {
        var sampleSize = 1
        while (
            (width / sampleSize) > MAX_OCR_EDGE_PX ||
            (height / sampleSize) > MAX_OCR_EDGE_PX ||
            ((width / sampleSize).toLong() * (height / sampleSize).toLong()) > MAX_OCR_PIXELS
        ) {
            sampleSize *= 2
        }
        return sampleSize
    }

    private fun readExifRotationDegrees(context: Context, uri: Uri): Int {
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                when (
                    ExifInterface(input).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL
                    )
                ) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270
                    else -> 0
                }
            } ?: 0
        }.getOrDefault(0)
    }

    private fun decodeUtf8OrGbk(bytes: ByteArray): String {
        val cleanBytes = if (bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        ) {
            bytes.copyOfRange(3, bytes.size)
        } else {
            bytes
        }

        return try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(cleanBytes))
                .toString()
        } catch (_: Exception) {
            runCatching { String(cleanBytes, Charset.forName("GBK")) }
                .getOrElse { String(cleanBytes, Charsets.UTF_8) }
        }
    }
}
