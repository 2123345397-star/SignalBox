package com.signalbox.domain.dedup

import com.signalbox.domain.model.DedupDecision
import com.signalbox.domain.model.DedupMatchResult
import com.signalbox.domain.model.FieldDiff
import com.signalbox.domain.model.SignalItem
import com.signalbox.domain.model.SignalStatus
import com.signalbox.domain.model.SubmissionInfo
import com.signalbox.domain.parser.TextNormalizer
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.max

/**
 * 三级去重合并引擎：
 * 1. AUTO_MERGE（高匹配无冲突）：自动合并，保留更全正文与双来源标签
 * 2. SUSPECTED_UPDATE（高匹配但时间/要求有变）：弹“疑似更新”供用户一键覆盖原卡片并重算提醒
 * 3. PENDING_CONFIRM（相似度中等）：进“待合并提示”人工确认，绝不误删真待办
 * 4. KEEP_SEPARATE（低相似度）：独立建卡
 */
class DedupEngine(
    private val highMatchThreshold: Double = 0.80,
    private val mediumMatchThreshold: Double = 0.52,
    private val deadlineConflictHoursThreshold: Long = 2L
) {

    private val timeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
    private val redoKeywords = listOf("打回", "退回", "驳回", "重做", "重交", "重新提交", "返工")
    private val negatedRedoKeywords = listOf(
        "无需重做", "不用重做", "不必重做", "无需重交", "不用重交", "不必重交", "无需重新提交", "不用重新提交"
    )

    fun evaluate(incoming: SignalItem, existingItems: List<SignalItem>): DedupMatchResult {
        val pendingCandidates = existingItems.filter { it.status == SignalStatus.PENDING }
        val completedCandidates = existingItems.filter { it.status == SignalStatus.COMPLETED }
        if (pendingCandidates.isEmpty() && completedCandidates.isEmpty()) {
            return DedupMatchResult(
                decision = DedupDecision.KEEP_SEPARATE,
                similarity = 0.0,
                reason = "当前无已有待办，直接独立建卡"
            )
        }

        val (bestPending, bestPendingScore) = findBestCandidate(incoming, pendingCandidates)
        if (bestPending != null && bestPendingScore >= mediumMatchThreshold) {
            val diffs = detectSubstantiveDiffs(bestPending, incoming)

            if (bestPendingScore >= highMatchThreshold) {
                return if (diffs.isNotEmpty()) {
                    DedupMatchResult(
                        decision = DedupDecision.SUSPECTED_UPDATE,
                        similarity = bestPendingScore,
                        matchedExisting = bestPending,
                        mergedItem = buildUpdatedItem(bestPending, incoming),
                        diffs = diffs,
                        reason = "高匹配（${"%.2f".format(bestPendingScore)}），但检测到${diffs.joinToString("、") { it.fieldName }}变化，疑似通知更新"
                    )
                } else {
                    DedupMatchResult(
                        decision = DedupDecision.AUTO_MERGE,
                        similarity = bestPendingScore,
                        matchedExisting = bestPending,
                        mergedItem = buildMergedItem(bestPending, incoming),
                        diffs = emptyList(),
                        reason = "高匹配无冲突（${"%.2f".format(bestPendingScore)}），已自动合并并保留完整正文与多来源标签"
                    )
                }
            }

            return DedupMatchResult(
                decision = DedupDecision.PENDING_CONFIRM,
                similarity = bestPendingScore,
                matchedExisting = bestPending,
                mergedItem = buildMergedItem(bestPending, incoming),
                diffs = diffs,
                reason = "相似度中等（${"%.2f".format(bestPendingScore)}），进入待合并提示由人工确认"
            )
        }

        val (bestCompleted, bestCompletedScore) = findBestCandidate(incoming, completedCandidates)
        if (bestCompleted != null && bestCompletedScore >= highMatchThreshold) {
            val diffs = detectSubstantiveDiffs(bestCompleted, incoming).toMutableList()
            if (hasRedoOrReopenCue(incoming)) {
                diffs.add(FieldDiff("任务状态", "已完成", "打回/需重做"))
            }
            return if (diffs.isNotEmpty()) {
                DedupMatchResult(
                    decision = DedupDecision.SUSPECTED_UPDATE,
                    similarity = bestCompletedScore,
                    matchedExisting = bestCompleted,
                    mergedItem = buildUpdatedItem(bestCompleted, incoming).copy(status = SignalStatus.PENDING),
                    diffs = diffs,
                    reason = "与已完成待办高匹配（${"%.2f".format(bestCompletedScore)}），但检测到${diffs.joinToString("、") { it.fieldName }}变化，疑似延期或打回重做"
                )
            } else {
                DedupMatchResult(
                    decision = DedupDecision.AUTO_MERGE,
                    similarity = bestCompletedScore,
                    matchedExisting = bestCompleted,
                    mergedItem = buildMergedItem(bestCompleted, incoming).copy(status = SignalStatus.COMPLETED),
                    diffs = emptyList(),
                    reason = "与已完成待办高匹配无冲突（${"%.2f".format(bestCompletedScore)}），已合并来源与正文并保持已完成状态"
                )
            }
        }

        val fallbackScore = max(bestPendingScore, bestCompletedScore)
        return DedupMatchResult(
            decision = DedupDecision.KEEP_SEPARATE,
            similarity = fallbackScore,
            reason = "相似度较低（${"%.2f".format(fallbackScore)}），作为独立待办建卡"
        )
    }

    private fun findBestCandidate(
        incoming: SignalItem,
        candidates: List<SignalItem>
    ): Pair<SignalItem?, Double> {
        var bestCandidate: SignalItem? = null
        var bestScore = 0.0
        for (existing in candidates) {
            val score = computeSimilarity(existing, incoming)
            if (score > bestScore) {
                bestScore = score
                bestCandidate = existing
            }
        }
        return bestCandidate to bestScore
    }

    private fun hasRedoOrReopenCue(incoming: SignalItem): Boolean {
        val combined = "${incoming.title} ${incoming.summary} ${incoming.rawContent}"
        val sanitized = negatedRedoKeywords.fold(combined) { acc, neg -> acc.replace(neg, "") }
        return redoKeywords.any { sanitized.contains(it) }
    }

    internal fun computeSimilarity(a: SignalItem, b: SignalItem): Double {
        val courseA = a.normalizedCourse.ifBlank { TextNormalizer.normalizeCourseOrGroup(a.courseOrGroup) }
        val courseB = b.normalizedCourse.ifBlank { TextNormalizer.normalizeCourseOrGroup(b.courseOrGroup) }

        val titleA = TextNormalizer.stripCourseFromNormalizedTitle(
            a.normalizedTitle.ifBlank { TextNormalizer.normalizeTitle(a.title) },
            courseA
        )
        val titleB = TextNormalizer.stripCourseFromNormalizedTitle(
            b.normalizedTitle.ifBlank { TextNormalizer.normalizeTitle(b.title) },
            courseB
        )

        // 若两者带不同编号（如 实验2 vs 实验3），直接降权防止误合并
        val numsA = extractNumbers(titleA)
        val numsB = extractNumbers(titleB)
        if (numsA.isNotEmpty() && numsB.isNotEmpty() && numsA != numsB) {
            return 0.20
        }

        val titleSim = textSimilarity(titleA, titleB)
        val courseSim = when {
            courseA.isNotBlank() && courseB.isNotBlank() -> textSimilarity(courseA, courseB)
            courseA.isBlank() && courseB.isBlank() -> 0.55
            else -> {
                // 单侧缺课程名时，若另一侧课程名直接出现在对方原始标题中，也视为命中
                val knownCourse = courseA.ifBlank { courseB }
                val otherFullTitle = if (courseA.isBlank()) a.normalizedTitle else b.normalizedTitle
                if (knownCourse.length >= 2 && otherFullTitle.contains(knownCourse)) 0.90 else 0.45
            }
        }

        val deadlineSim = computeDeadlineSimilarity(a, b)

        // 课程名明确冲突（两门完全不同的课）直接限制总分
        if (courseA.isNotBlank() && courseB.isNotBlank() && courseSim < 0.30) {
            return (titleSim * 0.35 + courseSim * 0.45 + deadlineSim * 0.20).coerceAtMost(0.45)
        }

        val weighted = titleSim * 0.55 + courseSim * 0.25 + deadlineSim * 0.20

        // 当核心标题完全一致且课程高度一致（例如延期通知把截止时间改了 3 天），保底视为高匹配以触发 SUSPECTED_UPDATE
        return if (titleSim >= 0.92 && courseSim >= 0.80) {
            max(weighted, 0.86)
        } else {
            weighted
        }
    }

    private fun computeDeadlineSimilarity(a: SignalItem, b: SignalItem): Double {
        val da = a.deadline
        val db = b.deadline
        if (da == null || db == null) return 0.55

        val hoursDiff = abs(ChronoUnit.HOURS.between(da, db))
        return when {
            hoursDiff <= 24L -> 1.0 // ±1 天窗口
            hoursDiff <= 72L -> 0.70
            hoursDiff <= 168L -> 0.40
            else -> 0.10
        }
    }

    private fun detectSubstantiveDiffs(existing: SignalItem, incoming: SignalItem): List<FieldDiff> {
        val diffs = mutableListOf<FieldDiff>()

        if (existing.deadline != null && incoming.deadline != null) {
            val minutesDiff = abs(ChronoUnit.MINUTES.between(existing.deadline, incoming.deadline))
            if (minutesDiff > deadlineConflictHoursThreshold * 60L) {
                diffs.add(
                    FieldDiff(
                        fieldName = "截止时间",
                        oldValue = existing.deadline.format(timeFormatter),
                        newValue = incoming.deadline.format(timeFormatter)
                    )
                )
            }
        }

        val oldMethod = existing.submissionInfo.method?.trim().orEmpty()
        val newMethod = incoming.submissionInfo.method?.trim().orEmpty()
        if (oldMethod.isNotBlank() && newMethod.isNotBlank() &&
            !canonicalSubmissionMethod(oldMethod).equals(canonicalSubmissionMethod(newMethod), ignoreCase = true)
        ) {
            diffs.add(FieldDiff("提交方式", oldMethod, newMethod))
        }

        val oldTarget = existing.submissionInfo.target?.trim().orEmpty()
        val newTarget = incoming.submissionInfo.target?.trim().orEmpty()
        if (oldTarget.isNotBlank() && newTarget.isNotBlank() && !oldTarget.equals(newTarget, ignoreCase = true)) {
            diffs.add(FieldDiff("提交目标", oldTarget, newTarget))
        }

        val oldNaming = existing.submissionInfo.namingTemplate?.trim().orEmpty()
        val newNaming = incoming.submissionInfo.namingTemplate?.trim().orEmpty()
        if (newNaming.isNotBlank() && oldNaming != newNaming && (oldNaming.isNotBlank() || incoming.rawContent.contains("补") || incoming.rawContent.contains("改为") || incoming.rawContent.contains("统一"))) {
            diffs.add(FieldDiff("命名格式", oldNaming.ifBlank { "无" }, newNaming))
        }

        return diffs
    }

    private fun buildMergedItem(existing: SignalItem, incoming: SignalItem): SignalItem {
        val preferredBodySource = when {
            !existing.isTruncatedSuspected && incoming.isTruncatedSuspected -> existing
            existing.isTruncatedSuspected && !incoming.isTruncatedSuspected -> incoming
            incoming.rawContent.length > existing.rawContent.length -> incoming
            else -> existing
        }
        val fallbackBodySource = if (preferredBodySource === existing) incoming else existing
        val mergedDeadline = preferredBodySource.deadline ?: fallbackBodySource.deadline
        val mergedDeadlineText = preferredBodySource.deadlineText ?: fallbackBodySource.deadlineText
        val mergedSubmission = SubmissionInfo(
            method = existing.submissionInfo.method ?: incoming.submissionInfo.method,
            target = existing.submissionInfo.target ?: incoming.submissionInfo.target,
            namingTemplate = existing.submissionInfo.namingTemplate ?: incoming.submissionInfo.namingTemplate
        )
        val mergedTruncated = preferredBodySource.isTruncatedSuspected

        return existing.copy(
            courseOrGroup = existing.courseOrGroup.ifBlank { incoming.courseOrGroup },
            normalizedCourse = existing.normalizedCourse.ifBlank { incoming.normalizedCourse },
            sources = existing.sources + incoming.sources,
            deadline = mergedDeadline,
            deadlineText = mergedDeadlineText,
            rawContent = preferredBodySource.rawContent,
            summary = if (incoming.summary.length > existing.summary.length) incoming.summary else existing.summary,
            submissionInfo = mergedSubmission,
            isTruncatedSuspected = mergedTruncated,
            truncationHint = if (mergedTruncated) preferredBodySource.truncationHint else null,
            updatedAt = maxOf(existing.updatedAt, incoming.updatedAt)
        )
    }

    private fun buildUpdatedItem(existing: SignalItem, incoming: SignalItem): SignalItem {
        return buildMergedItem(existing, incoming).copy(
            deadline = incoming.deadline ?: existing.deadline,
            deadlineText = incoming.deadlineText ?: existing.deadlineText,
            submissionInfo = SubmissionInfo(
                method = incoming.submissionInfo.method ?: existing.submissionInfo.method,
                target = incoming.submissionInfo.target ?: existing.submissionInfo.target,
                namingTemplate = incoming.submissionInfo.namingTemplate ?: existing.submissionInfo.namingTemplate
            ),
            updatedAt = incoming.updatedAt
        )
    }

    private fun canonicalSubmissionMethod(raw: String): String {
        val trimmed = raw.trim()
        return when {
            trimmed.contains("学习通") || trimmed.contains("超星") -> "学习通"
            else -> trimmed
        }
    }

    private fun extractNumbers(text: String): List<String> =
        digitsRegex.findAll(text).map { it.value }.toList()

    companion object {
        private val digitsRegex = Regex("""\d+""")
    }

    private fun textSimilarity(a: String, b: String): Double {
        if (a.isBlank() || b.isBlank()) return 0.0
        if (a == b) return 1.0
        if (a.contains(b) || b.contains(a)) {
            val ratio = minOf(a.length, b.length).toDouble() / maxOf(a.length, b.length).toDouble()
            return (0.72 + 0.28 * ratio).coerceAtMost(1.0)
        }
        val bigramsA = toBigrams(a)
        val bigramsB = toBigrams(b)
        if (bigramsA.isEmpty() || bigramsB.isEmpty()) return 0.0
        val intersection = bigramsA.intersect(bigramsB).size
        return (2.0 * intersection) / (bigramsA.size + bigramsB.size)
    }

    private fun toBigrams(text: String): Set<String> {
        if (text.length == 1) return setOf(text)
        return (0 until text.length - 1).map { text.substring(it, it + 2) }.toSet()
    }
}
