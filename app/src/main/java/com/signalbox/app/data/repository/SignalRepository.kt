package com.signalbox.app.data.repository

import androidx.room.withTransaction
import com.signalbox.app.data.local.PendingMergeDao
import com.signalbox.app.data.local.PendingMergeRecord
import com.signalbox.app.data.local.SignalBoxDatabase
import com.signalbox.app.data.local.SignalDao
import com.signalbox.app.data.local.SignalMapper
import com.signalbox.domain.dedup.DedupEngine
import com.signalbox.domain.demo.DemoSignalRepository
import com.signalbox.domain.model.CustomReminderPoint
import com.signalbox.domain.model.DedupDecision
import com.signalbox.domain.model.SignalItem
import com.signalbox.domain.model.SignalStatus
import com.signalbox.domain.model.SubmissionInfo
import com.signalbox.domain.parser.TextNormalizer
import com.signalbox.domain.service.UrgencyAndConflictCalculator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDateTime
import java.util.UUID

data class ImportSummary(
    val autoMergedCount: Int = 0,
    val suspectedUpdateCount: Int = 0,
    val pendingConfirmCount: Int = 0,
    val createdCount: Int = 0
) {
    val totalCount: Int
        get() = autoMergedCount + suspectedUpdateCount + pendingConfirmCount + createdCount

    fun toUserMessage(): String {
        if (totalCount == 0) return "未识别到可导入的待办事项"
        val parts = buildList {
            if (autoMergedCount > 0) add("自动合并 $autoMergedCount 条")
            if (suspectedUpdateCount > 0) add("疑似更新 $suspectedUpdateCount 条")
            if (pendingConfirmCount > 0) add("待合并 $pendingConfirmCount 条")
            if (createdCount > 0) add("新建 $createdCount 条")
        }
        return "导入完成：" + parts.joinToString(" / ")
    }
}

class SignalRepository(
    private val database: SignalBoxDatabase,
    private val signalDao: SignalDao = database.signalDao(),
    private val pendingMergeDao: PendingMergeDao = database.pendingMergeDao(),
    private val dedupEngine: DedupEngine = DedupEngine(),
    private val hasSeededDemo: () -> Boolean = { false },
    private val markDemoSeeded: () -> Unit = {},
    private val onSignalsChanged: () -> Unit = {}
) {

    private val writeMutex = Mutex()

    fun observeSignals(): Flow<List<SignalItem>> {
        return signalDao.observeAll().map { entities ->
            entities.map(SignalMapper::toDomain)
        }
    }

    fun observePendingMerges(): Flow<List<PendingMergeRecord>> {
        return pendingMergeDao.observeAll().map { entities ->
            entities.mapNotNull(SignalMapper::toPendingMergeRecord)
        }
    }

    suspend fun getSignalById(signalId: String): SignalItem? {
        return signalDao.getById(signalId)?.let(SignalMapper::toDomain)
    }

    suspend fun getAllSignalsOnce(): List<SignalItem> {
        return signalDao.getAllOnce().map(SignalMapper::toDomain)
    }

    suspend fun ensureDemoDataSeeded(referenceTime: LocalDateTime = LocalDateTime.now()) {
        val seeded = writeMutex.withLock {
            if (!hasSeededDemo() && signalDao.count() == 0) {
                val demoItems = DemoSignalRepository.sampleSignals(referenceTime)
                signalDao.upsertAll(demoItems.map(SignalMapper::toEntity))
                markDemoSeeded()
                true
            } else {
                false
            }
        }
        if (seeded) {
            notifySignalsChanged()
        }
    }

    suspend fun importSignals(
        items: List<SignalItem>,
        now: LocalDateTime = LocalDateTime.now()
    ): ImportSummary {
        if (items.isEmpty()) return ImportSummary()

        val summary = writeMutex.withLock {
            database.withTransaction {
                val workingSignals = signalDao.getAllOnce().map(SignalMapper::toDomain).toMutableList()
                var autoMerged = 0
                var suspectedUpdate = 0
                var pendingConfirm = 0
                var created = 0
                var didPersistSignalChange = false

                for (incoming in items) {
                    val result = dedupEngine.evaluate(incoming, workingSignals)
                    when (result.decision) {
                        DedupDecision.AUTO_MERGE -> {
                            val existing = result.matchedExisting
                            val merged = (result.mergedItem ?: incoming).withRefreshedFingerprint()
                            if (existing == null || hasSubstantiveChanges(existing, merged)) {
                                signalDao.upsert(SignalMapper.toEntity(merged))
                                replaceInWorkingList(workingSignals, merged)
                                didPersistSignalChange = true
                            }
                            autoMerged++
                        }

                        DedupDecision.SUSPECTED_UPDATE -> {
                            val matched = result.matchedExisting
                            if (matched != null) {
                                val normalizedIncoming = incoming.withRefreshedFingerprint()
                                val record = PendingMergeRecord(
                                    id = "pm-${UUID.randomUUID().toString().take(8)}",
                                    decision = DedupDecision.SUSPECTED_UPDATE,
                                    similarity = result.similarity,
                                    existingSignalId = matched.id,
                                    incomingSignalId = null,
                                    incomingItem = normalizedIncoming,
                                    mergedItem = (result.mergedItem ?: normalizedIncoming).withRefreshedFingerprint(),
                                    diffs = result.diffs,
                                    reason = result.reason,
                                    createdAt = now
                                )
                                pendingMergeDao.deleteByExistingAndDecision(
                                    existingSignalId = matched.id,
                                    decision = DedupDecision.SUSPECTED_UPDATE.name
                                )
                                pendingMergeDao.upsert(SignalMapper.toPendingMergeEntity(record))
                                suspectedUpdate++
                            } else {
                                val standalone = incoming.withRefreshedFingerprint()
                                signalDao.upsert(SignalMapper.toEntity(standalone))
                                workingSignals.add(standalone)
                                didPersistSignalChange = true
                                created++
                            }
                        }

                        DedupDecision.PENDING_CONFIRM -> {
                            val matched = result.matchedExisting
                            if (matched != null) {
                                val standalone = incoming.withRefreshedFingerprint()
                                signalDao.upsert(SignalMapper.toEntity(standalone))
                                workingSignals.add(standalone)
                                didPersistSignalChange = true

                                val record = PendingMergeRecord(
                                    id = "pm-${UUID.randomUUID().toString().take(8)}",
                                    decision = DedupDecision.PENDING_CONFIRM,
                                    similarity = result.similarity,
                                    existingSignalId = matched.id,
                                    incomingSignalId = standalone.id,
                                    incomingItem = standalone,
                                    mergedItem = (result.mergedItem ?: standalone).withRefreshedFingerprint(),
                                    diffs = result.diffs,
                                    reason = result.reason,
                                    createdAt = now
                                )
                                pendingMergeDao.deleteByExistingAndFingerprint(
                                    existingSignalId = matched.id,
                                    decision = DedupDecision.PENDING_CONFIRM.name,
                                    incomingFingerprint = standalone.fingerprint
                                )
                                pendingMergeDao.upsert(SignalMapper.toPendingMergeEntity(record))
                                pendingConfirm++
                            } else {
                                val standalone = incoming.withRefreshedFingerprint()
                                signalDao.upsert(SignalMapper.toEntity(standalone))
                                workingSignals.add(standalone)
                                didPersistSignalChange = true
                                created++
                            }
                        }

                        DedupDecision.KEEP_SEPARATE -> {
                            val standalone = incoming.withRefreshedFingerprint()
                            signalDao.upsert(SignalMapper.toEntity(standalone))
                            workingSignals.add(standalone)
                            didPersistSignalChange = true
                            created++
                        }
                    }
                }

                ImportSummary(
                    autoMergedCount = autoMerged,
                    suspectedUpdateCount = suspectedUpdate,
                    pendingConfirmCount = pendingConfirm,
                    createdCount = created
                ) to didPersistSignalChange
            }
        }
        val (importSummary, didPersistSignalChange) = summary
        if (didPersistSignalChange) {
            notifySignalsChanged()
        }
        return importSummary
    }

    /**
     * 疑似更新：以数据库最新原卡片为基准重合并并覆盖，重算分阶段提醒时间点并同步系统闹钟。
     */
    suspend fun applySuspectedUpdate(
        recordId: String,
        now: LocalDateTime = LocalDateTime.now()
    ): List<LocalDateTime> {
        var didModifySignals = false
        val schedule = writeMutex.withLock {
            database.withTransaction {
                val entity = pendingMergeDao.getById(recordId) ?: return@withTransaction emptyList()
                val record = SignalMapper.toPendingMergeRecord(entity) ?: run {
                    pendingMergeDao.deleteById(recordId)
                    return@withTransaction emptyList()
                }

                val currentExisting = signalDao.getById(record.existingSignalId)?.let(SignalMapper::toDomain)
                val updatedItem = if (currentExisting != null) {
                    mergeSuspectedUpdate(currentExisting, record.incomingItem, now)
                } else {
                    record.incomingItem.copy(updatedAt = now).withRefreshedFingerprint()
                }

                signalDao.upsert(SignalMapper.toEntity(updatedItem))
                pendingMergeDao.deleteById(recordId)
                didModifySignals = true
                UrgencyAndConflictCalculator.buildEscalatingReminderPlan(updatedItem, now)
                    .map { it.triggerAt }
            }
        }
        if (didModifySignals) {
            notifySignalsChanged()
        }
        return schedule
    }

    /** 疑似更新：忽略本次变更，保留原卡片。 */
    suspend fun dismissSuspectedUpdate(recordId: String) {
        writeMutex.withLock {
            pendingMergeDao.deleteById(recordId)
        }
    }

    /** 待合并：以最新原卡片为基准与新卡片重合并，并清理已入库的独立新卡与待合并配对。 */
    suspend fun confirmPendingMerge(
        recordId: String,
        now: LocalDateTime = LocalDateTime.now()
    ) {
        var didModifySignals = false
        writeMutex.withLock {
            database.withTransaction {
                val entity = pendingMergeDao.getById(recordId) ?: return@withTransaction
                val record = SignalMapper.toPendingMergeRecord(entity) ?: run {
                    pendingMergeDao.deleteById(recordId)
                    return@withTransaction
                }

                val currentExisting = signalDao.getById(record.existingSignalId)?.let(SignalMapper::toDomain)
                val incomingId = record.incomingSignalId
                val latestIncoming = incomingId?.let { signalDao.getById(it)?.let(SignalMapper::toDomain) }
                    ?: record.incomingItem

                if (currentExisting != null) {
                    val mergedItem = mergePendingConfirm(currentExisting, latestIncoming, now)
                    signalDao.upsert(SignalMapper.toEntity(mergedItem))
                    if (incomingId != null && incomingId != currentExisting.id) {
                        signalDao.deleteById(incomingId)
                        pendingMergeDao.deleteByAnySignalId(incomingId)
                    }
                    pendingMergeDao.deleteById(recordId)
                    didModifySignals = true
                } else {
                    if (incomingId == null || signalDao.getById(incomingId) == null) {
                        val standalone = latestIncoming.copy(updatedAt = now).withRefreshedFingerprint()
                        signalDao.upsert(SignalMapper.toEntity(standalone))
                        didModifySignals = true
                    }
                    pendingMergeDao.deleteById(recordId)
                }
            }
        }
        if (didModifySignals) {
            notifySignalsChanged()
        }
    }

    /** 待合并：保留为两条独立待办（新卡片已在 signals 表中，仅移除待合并配对记录）。 */
    suspend fun keepPendingAsSeparate(recordId: String) {
        writeMutex.withLock {
            database.withTransaction {
                pendingMergeDao.deleteById(recordId)
            }
        }
    }

    suspend fun toggleCompleted(
        signalId: String,
        now: LocalDateTime = LocalDateTime.now()
    ) {
        val updated = writeMutex.withLock {
            val entity = signalDao.getById(signalId) ?: return@withLock false
            val current = SignalMapper.toDomain(entity)
            val nextStatus = if (current.status == SignalStatus.COMPLETED) {
                SignalStatus.PENDING
            } else {
                SignalStatus.COMPLETED
            }
            val nextItem = current.copy(status = nextStatus, updatedAt = now)
            signalDao.upsert(SignalMapper.toEntity(nextItem))
            true
        }
        if (updated) {
            notifySignalsChanged()
        }
    }

    suspend fun markCompletedIfPending(
        signalId: String,
        now: LocalDateTime = LocalDateTime.now()
    ): Boolean {
        val updated = writeMutex.withLock {
            val entity = signalDao.getById(signalId) ?: return@withLock false
            val current = SignalMapper.toDomain(entity)
            if (current.status != SignalStatus.PENDING) return@withLock false
            val nextItem = current.copy(status = SignalStatus.COMPLETED, updatedAt = now)
            signalDao.upsert(SignalMapper.toEntity(nextItem))
            true
        }
        if (updated) {
            notifySignalsChanged()
        }
        return updated
    }

    suspend fun clearDemoSignals(): Int {
        val deletedCount = writeMutex.withLock {
            database.withTransaction {
                val demoIds = signalDao.getDemoSignalIds()
                if (demoIds.isEmpty()) {
                    markDemoSeeded()
                    0
                } else {
                    for (id in demoIds) {
                        pendingMergeDao.deleteByAnySignalId(id)
                    }
                    val count = signalDao.deleteDemoSignals()
                    markDemoSeeded()
                    count
                }
            }
        }
        if (deletedCount > 0) {
            notifySignalsChanged()
        }
        return deletedCount
    }

    suspend fun deleteSignal(signalId: String) {
        writeMutex.withLock {
            database.withTransaction {
                signalDao.deleteById(signalId)
                pendingMergeDao.deleteByAnySignalId(signalId)
            }
        }
        notifySignalsChanged()
    }

    suspend fun updateReminderConfig(
        signalId: String,
        reminderOffsetsHours: List<Int>,
        customReminderPoints: List<CustomReminderPoint>,
        now: LocalDateTime = LocalDateTime.now()
    ): Boolean {
        val updated = writeMutex.withLock {
            database.withTransaction {
                val entity = signalDao.getById(signalId) ?: return@withTransaction false
                val current = SignalMapper.toDomain(entity)
                val sanitizedOffsets = reminderOffsetsHours
                    .filter { it > 0 }
                    .distinct()
                    .sortedDescending()
                val sanitizedPoints = customReminderPoints
                    .sortedBy { it.triggerAt }
                val nextItem = current.copy(
                    reminderOffsetsHours = sanitizedOffsets,
                    customReminderPoints = sanitizedPoints,
                    updatedAt = now
                )
                signalDao.upsert(SignalMapper.toEntity(nextItem))
                true
            }
        }
        if (updated) {
            notifySignalsChanged()
        }
        return updated
    }

    private fun notifySignalsChanged() {
        runCatching { onSignalsChanged() }
    }

    private fun mergePendingConfirm(
        existing: SignalItem,
        incoming: SignalItem,
        now: LocalDateTime
    ): SignalItem {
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
            method = existing.submissionInfo.method?.takeIf { it.isNotBlank() } ?: incoming.submissionInfo.method,
            target = existing.submissionInfo.target?.takeIf { it.isNotBlank() } ?: incoming.submissionInfo.target,
            namingTemplate = existing.submissionInfo.namingTemplate?.takeIf { it.isNotBlank() }
                ?: incoming.submissionInfo.namingTemplate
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
            status = existing.status,
            isTruncatedSuspected = mergedTruncated,
            truncationHint = if (mergedTruncated) preferredBodySource.truncationHint else null,
            updatedAt = now
        ).withRefreshedFingerprint()
    }

    private fun mergeSuspectedUpdate(
        existing: SignalItem,
        incoming: SignalItem,
        now: LocalDateTime
    ): SignalItem {
        val nextStatus = if (existing.status == SignalStatus.COMPLETED) {
            SignalStatus.PENDING
        } else {
            existing.status
        }
        return mergePendingConfirm(existing, incoming, now).copy(
            status = nextStatus,
            deadline = incoming.deadline ?: existing.deadline,
            deadlineText = incoming.deadlineText ?: existing.deadlineText,
            submissionInfo = SubmissionInfo(
                method = incoming.submissionInfo.method?.takeIf { it.isNotBlank() } ?: existing.submissionInfo.method,
                target = incoming.submissionInfo.target?.takeIf { it.isNotBlank() } ?: existing.submissionInfo.target,
                namingTemplate = incoming.submissionInfo.namingTemplate?.takeIf { it.isNotBlank() }
                    ?: existing.submissionInfo.namingTemplate
            ),
            updatedAt = now
        ).withRefreshedFingerprint()
    }

    private fun replaceInWorkingList(list: MutableList<SignalItem>, updated: SignalItem) {
        val index = list.indexOfFirst { it.id == updated.id }
        if (index >= 0) {
            list[index] = updated
        } else {
            list.add(updated)
        }
    }

    private fun hasSubstantiveChanges(existing: SignalItem, merged: SignalItem): Boolean {
        return existing.title != merged.title ||
            existing.normalizedTitle != merged.normalizedTitle ||
            existing.courseOrGroup != merged.courseOrGroup ||
            existing.normalizedCourse != merged.normalizedCourse ||
            existing.type != merged.type ||
            existing.primarySource != merged.primarySource ||
            existing.sources != merged.sources ||
            existing.deadline != merged.deadline ||
            existing.deadlineText != merged.deadlineText ||
            existing.rawContent != merged.rawContent ||
            existing.summary != merged.summary ||
            existing.submissionInfo != merged.submissionInfo ||
            existing.status != merged.status ||
            existing.isTruncatedSuspected != merged.isTruncatedSuspected ||
            existing.truncationHint != merged.truncationHint ||
            existing.fingerprint != merged.fingerprint ||
            existing.reminderOffsetsHours != merged.reminderOffsetsHours ||
            existing.customReminderPoints != merged.customReminderPoints
    }

    private fun SignalItem.withRefreshedFingerprint(): SignalItem {
        val normTitle = normalizedTitle.ifBlank { TextNormalizer.normalizeTitle(title) }
        val normCourse = normalizedCourse.ifBlank { TextNormalizer.normalizeCourseOrGroup(courseOrGroup) }
        return copy(
            normalizedTitle = normTitle,
            normalizedCourse = normCourse,
            fingerprint = TextNormalizer.buildFingerprint(normTitle, normCourse, deadline)
        )
    }
}
