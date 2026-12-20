package com.signalbox.app.util

import android.content.Context
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * 纯本地文件读取（QQ 导出 TXT）与离线中文截图 OCR 工具，不上传任何数据。
 */
object LocalImportMediaHelper {

    private const val MAX_TXT_BYTES = 2 * 1024 * 1024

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

    fun recognizeChineseTextFromUri(
        context: Context,
        uri: Uri,
        onSuccess: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        val image = try {
            InputImage.fromFilePath(context, uri)
        } catch (_: Exception) {
            onError("无法加载该图片，请确认截图文件有效")
            return
        }

        val recognizer = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
        recognizer.process(image)
            .addOnSuccessListener { visionText ->
                val text = visionText.text.trim()
                if (text.isBlank()) {
                    onError("未在截图中识别到可读文字，请换一张清晰截图")
                } else {
                    onSuccess(text)
                }
            }
            .addOnFailureListener { e ->
                onError("离线识别失败：${e.localizedMessage ?: "请重试"}")
            }
            .addOnCompleteListener {
                recognizer.close()
            }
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
