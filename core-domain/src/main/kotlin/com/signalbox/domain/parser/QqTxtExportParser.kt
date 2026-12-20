package com.signalbox.domain.parser

import com.signalbox.domain.model.SignalItem
import com.signalbox.domain.model.SignalSource
import java.time.LocalDateTime

/**
 * 解析 QQ 导出的聊天记录 TXT 文本，按消息时间块切分并过滤出含 DDL / 重要通知的消息。
 */
class QqTxtExportParser(
    private val signalTextParser: SignalTextParser = SignalTextParser()
) {

    private data class ChatBlock(
        val timestamp: LocalDateTime,
        val body: String
    )

    companion object {
        // 标准 QQ 导出消息头：2026-12-19 14:30:22 班长(123456) 或 2026/12/19 9:05:00 老师<a@b.com>
        private val headerRegex = Regex(
            """^\s*(\d{4})[-/](\d{1,2})[-/](\d{1,2})\s+(\d{1,2}):(\d{2})(?::(\d{2}))?\s+.+$"""
        )
        private val targetGroupRegex = Regex("""^\s*消息对象\s*[:：]\s*(.+?)\s*$""")
    }

    fun isLikelyQqExport(text: String): Boolean {
        if (text.isBlank()) return false
        val lines = text.lines()
        val headerCount = lines.count { headerRegex.matches(it) }
        if (headerCount >= 2) return true
        val hasExportMeta = lines.take(12).any {
            it.trimStart().startsWith("消息记录") ||
                it.trimStart().startsWith("消息分组") ||
                targetGroupRegex.matches(it)
        }
        return headerCount >= 1 && hasExportMeta
    }

    fun parse(
        text: String,
        courseOrGroupHint: String = "",
        fallbackReferenceTime: LocalDateTime = LocalDateTime.now()
    ): List<SignalItem> {
        if (text.isBlank()) return emptyList()

        val lines = text.lines()
        val inferredGroup = courseOrGroupHint.trim().ifBlank {
            lines.take(20).firstNotNullOfOrNull { line ->
                targetGroupRegex.matchEntire(line)?.groupValues?.getOrNull(1)?.trim()
            }.orEmpty()
        }

        val blocks = splitBlocks(lines, fallbackReferenceTime)
        if (blocks.isEmpty()) return emptyList()

        return blocks.mapNotNull { block ->
            val body = block.body.trim()
            if (body.length < 4 || !isRelevantMessage(body)) return@mapNotNull null
            signalTextParser.parseRawText(
                rawText = body,
                source = SignalSource.QQ,
                courseOrGroupHint = inferredGroup,
                referenceTime = block.timestamp
            )
        }
    }

    private fun splitBlocks(
        lines: List<String>,
        fallbackReferenceTime: LocalDateTime
    ): List<ChatBlock> {
        val result = mutableListOf<ChatBlock>()
        var currentTime: LocalDateTime? = null
        val buffer = StringBuilder()

        fun flush() {
            val ts = currentTime ?: return
            val content = buffer.toString().trim()
            if (content.isNotEmpty()) {
                result.add(ChatBlock(timestamp = ts, body = content))
            }
            buffer.setLength(0)
        }

        for (rawLine in lines) {
            val match = headerRegex.matchEntire(rawLine)
            if (match != null) {
                flush()
                currentTime = parseHeaderTimestamp(match, fallbackReferenceTime)
            } else if (currentTime != null) {
                val trimmed = rawLine.trimEnd()
                // 跳过 QQ 导出分隔横线
                if (trimmed.length >= 10 && trimmed.all { it == '=' || it == '-' }) continue
                if (buffer.isNotEmpty()) buffer.append('\n')
                buffer.append(trimmed)
            }
        }
        flush()
        return result
    }

    private fun parseHeaderTimestamp(match: MatchResult, fallback: LocalDateTime): LocalDateTime {
        return try {
            val year = match.groupValues[1].toInt()
            val month = match.groupValues[2].toInt()
            val day = match.groupValues[3].toInt()
            val hour = match.groupValues[4].toInt()
            val minute = match.groupValues[5].toInt()
            val second = match.groupValues[6].takeIf { it.isNotBlank() }?.toInt() ?: 0
            LocalDateTime.of(year, month, day, hour, minute, second)
        } catch (_: Exception) {
            fallback
        }
    }

    private fun isRelevantMessage(body: String): Boolean {
        if (NotificationTextExtractor.AT_MENTION_KEYWORDS.any { body.contains(it, ignoreCase = true) }) {
            return true
        }
        return NotificationTextExtractor.SIGNAL_KEYWORDS.any { body.contains(it, ignoreCase = true) }
    }
}
