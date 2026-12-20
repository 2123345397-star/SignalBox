package com.signalbox.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.signalbox.app.data.local.AssignmentNamingProfile
import com.signalbox.app.data.local.AssignmentNamingStore
import com.signalbox.app.data.local.PendingMergeRecord
import com.signalbox.app.data.repository.ImportSummary
import com.signalbox.app.data.repository.SignalRepository
import com.signalbox.app.data.xuexitong.XuexitongCookieStore
import com.signalbox.app.data.xuexitong.XuexitongSyncClient
import com.signalbox.app.data.xuexitong.XuexitongSyncResult
import com.signalbox.domain.model.CustomReminderPoint
import com.signalbox.domain.model.DedupDecision
import com.signalbox.domain.model.SignalItem
import com.signalbox.domain.model.SignalSource
import com.signalbox.domain.model.SignalStatus
import com.signalbox.domain.model.SignalType
import com.signalbox.domain.model.SubmissionInfo
import com.signalbox.domain.parser.ChineseDateTimeParser
import com.signalbox.domain.parser.ParsedDeadline
import com.signalbox.domain.parser.QqTxtExportParser
import com.signalbox.domain.parser.SignalTextParser
import com.signalbox.domain.parser.TextNormalizer
import com.signalbox.domain.parser.XiaoQBatchParser
import com.signalbox.domain.service.UrgencyAndConflictCalculator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.util.UUID

enum class SourceFilter(val label: String, val source: SignalSource?) {
    ALL("全部", null),
    XUEXITONG("学习通", SignalSource.XUEXITONG),
    QQ("QQ", SignalSource.QQ),
    WECHAT("微信", SignalSource.WECHAT),
    QQ_XIAOQ("小Q", SignalSource.QQ_XIAOQ),
    MANUAL("自建", SignalSource.MANUAL)
}

enum class ImportPreviewMode {
    EMPTY,
    XIAOQ_BATCH,
    QQ_TXT_BATCH,
    SINGLE_TEXT
}

data class ImportPreviewState(
    val mode: ImportPreviewMode = ImportPreviewMode.EMPTY,
    val items: List<SignalItem> = emptyList()
)

data class PendingMergeItemUi(
    val record: PendingMergeRecord,
    val existingItem: SignalItem?
)

data class SignalBoxUiState(
    val allSignals: List<SignalItem> = emptyList(),
    val visibleSignals: List<SignalItem> = emptyList(),
    val currentNow: LocalDateTime = LocalDateTime.now(),
    val selectedFilter: SourceFilter = SourceFilter.ALL,
    val showCompleted: Boolean = true,
    val conflictIds: Set<String> = emptySet(),
    val conflictDescriptions: Map<String, String> = emptyMap(),
    val suspectedUpdates: List<PendingMergeItemUi> = emptyList(),
    val pendingConfirms: List<PendingMergeItemUi> = emptyList(),
    val importRawText: String = "",
    val importCourseHint: String = "",
    val singleImportSource: SignalSource = SignalSource.QQ,
    val importPreview: ImportPreviewState = ImportPreviewState(),
    val importError: String? = null,
    val quickAddError: String? = null,
    val isSubmitting: Boolean = false,
    val isXuexitongConnected: Boolean = false,
    val isSyncingXuexitong: Boolean = false,
    val xuexitongLastSyncMillis: Long? = null,
    val namingProfile: AssignmentNamingProfile = AssignmentNamingProfile(),
    val hasLoadedInitialData: Boolean = false,
    val feedbackMessage: String? = null
) {
    val totalPendingReviewCount: Int
        get() = suspectedUpdates.size + pendingConfirms.size
}

private data class LocalControlsState(
    val selectedFilter: SourceFilter = SourceFilter.ALL,
    val showCompleted: Boolean = true,
    val importRawText: String = "",
    val importCourseHint: String = "",
    val singleImportSource: SignalSource = SignalSource.QQ,
    val importPreview: ImportPreviewState = ImportPreviewState(),
    val importError: String? = null,
    val quickAddError: String? = null,
    val isSubmitting: Boolean = false,
    val isSyncingXuexitong: Boolean = false,
    val feedbackMessage: String? = null
)

class SignalBoxViewModel(
    private val repository: SignalRepository,
    private val xuexitongCookieStore: XuexitongCookieStore,
    private val assignmentNamingStore: AssignmentNamingStore,
    private val xuexitongSyncClient: XuexitongSyncClient = XuexitongSyncClient(),
    private val scheduleXuexitongSync: () -> Unit = {},
    private val cancelXuexitongSync: () -> Unit = {},
    private val xiaoQBatchParser: XiaoQBatchParser = XiaoQBatchParser(),
    private val qqTxtExportParser: QqTxtExportParser = QqTxtExportParser(),
    private val signalTextParser: SignalTextParser = SignalTextParser()
) : ViewModel() {

    private val controls = MutableStateFlow(LocalControlsState())
    private var activeSyncRequestId: Long = 0L

    private val tickerFlow: Flow<LocalDateTime> = flow {
        while (currentCoroutineContext().isActive) {
            emit(LocalDateTime.now())
            delay(60_000L)
        }
    }

    private val controlsWithNaming: Flow<Pair<LocalControlsState, AssignmentNamingProfile>> =
        combine(controls, assignmentNamingStore.profileState) { ctrl, profile ->
            ctrl to profile
        }

    val uiState: StateFlow<SignalBoxUiState> = combine(
        repository.observeSignals(),
        repository.observePendingMerges(),
        controlsWithNaming,
        xuexitongCookieStore.sessionState,
        tickerFlow
    ) { allSignals, pendingRecords, (ctrl, namingProfile), sessionState, now ->
        val conflicts = UrgencyAndConflictCalculator.detectConflicts(allSignals)
        val conflictIds = conflicts.flatMap { it.signalIds }.toSet()
        val conflictDescMap = buildMap<String, String> {
            for (conflict in conflicts) {
                for (signalId in conflict.signalIds) {
                    val prev = this[signalId]
                    this[signalId] = if (prev == null) conflict.description else "$prev；${conflict.description}"
                }
            }
        }

        val filtered = allSignals.filter { item ->
            val matchSource = ctrl.selectedFilter.source == null ||
                ctrl.selectedFilter.source in item.sources ||
                item.primarySource == ctrl.selectedFilter.source
            val matchStatus = ctrl.showCompleted || item.status == SignalStatus.PENDING
            matchSource && matchStatus
        }
        val sortedVisible = UrgencyAndConflictCalculator.sortByUrgency(filtered, now)

        val signalById = allSignals.associateBy { it.id }
        val suspectedUpdates = pendingRecords
            .filter { it.decision == DedupDecision.SUSPECTED_UPDATE }
            .map { PendingMergeItemUi(record = it, existingItem = signalById[it.existingSignalId]) }
        val pendingConfirms = pendingRecords
            .filter { it.decision == DedupDecision.PENDING_CONFIRM }
            .map { PendingMergeItemUi(record = it, existingItem = signalById[it.existingSignalId]) }

        SignalBoxUiState(
            allSignals = allSignals,
            visibleSignals = sortedVisible,
            currentNow = now,
            selectedFilter = ctrl.selectedFilter,
            showCompleted = ctrl.showCompleted,
            conflictIds = conflictIds,
            conflictDescriptions = conflictDescMap,
            suspectedUpdates = suspectedUpdates,
            pendingConfirms = pendingConfirms,
            importRawText = ctrl.importRawText,
            importCourseHint = ctrl.importCourseHint,
            singleImportSource = ctrl.singleImportSource,
            importPreview = ctrl.importPreview,
            importError = ctrl.importError,
            quickAddError = ctrl.quickAddError,
            isSubmitting = ctrl.isSubmitting,
            isXuexitongConnected = sessionState.isConnected,
            isSyncingXuexitong = ctrl.isSyncingXuexitong,
            xuexitongLastSyncMillis = sessionState.lastSyncMillis,
            namingProfile = namingProfile,
            hasLoadedInitialData = true,
            feedbackMessage = ctrl.feedbackMessage
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SignalBoxUiState(
            isXuexitongConnected = xuexitongCookieStore.sessionState.value.isConnected,
            xuexitongLastSyncMillis = xuexitongCookieStore.sessionState.value.lastSyncMillis,
            namingProfile = assignmentNamingStore.profileState.value
        )
    )

    init {
        viewModelScope.launch {
            repository.ensureDemoDataSeeded()
        }
    }

    fun selectSourceFilter(filter: SourceFilter) {
        controls.update { it.copy(selectedFilter = filter) }
    }

    fun toggleShowCompleted() {
        controls.update { it.copy(showCompleted = !it.showCompleted) }
    }

    fun updateImportRawText(text: String) {
        controls.update { current ->
            current.copy(
                importRawText = text,
                importError = null,
                importPreview = buildImportPreview(text, current.importCourseHint, current.singleImportSource)
            )
        }
    }

    fun updateImportCourseHint(hint: String) {
        controls.update { current ->
            current.copy(
                importCourseHint = hint,
                importError = null,
                importPreview = buildImportPreview(current.importRawText, hint, current.singleImportSource)
            )
        }
    }

    fun updateSingleImportSource(source: SignalSource) {
        val allowed = if (source == SignalSource.WECHAT) SignalSource.WECHAT else SignalSource.QQ
        controls.update { current ->
            current.copy(
                singleImportSource = allowed,
                importError = null,
                importPreview = buildImportPreview(current.importRawText, current.importCourseHint, allowed)
            )
        }
    }

    fun setImportError(message: String?) {
        controls.update { it.copy(importError = message) }
    }

    fun clearImportError() {
        controls.update { it.copy(importError = null) }
    }

    fun clearQuickAddError() {
        controls.update { it.copy(quickAddError = null) }
    }

    fun clearImportDraft() {
        controls.update {
            it.copy(
                importRawText = "",
                importCourseHint = "",
                importPreview = ImportPreviewState(),
                importError = null
            )
        }
    }

    fun confirmImport(onCompleted: (ImportSummary) -> Unit = {}) {
        val current = controls.value
        if (current.isSubmitting) return
        val freshPreview = buildImportPreview(
            rawText = current.importRawText,
            courseHint = current.importCourseHint,
            singleSource = current.singleImportSource
        )
        if (freshPreview.items.isEmpty()) {
            controls.update { it.copy(importError = "请先粘贴有效的群通知或小Q总结内容") }
            return
        }

        controls.update { it.copy(isSubmitting = true, importError = null) }
        viewModelScope.launch {
            try {
                val summary = repository.importSignals(freshPreview.items)
                controls.update {
                    it.copy(
                        importRawText = "",
                        importCourseHint = "",
                        importPreview = ImportPreviewState(),
                        importError = null,
                        isSubmitting = false,
                        feedbackMessage = summary.toUserMessage()
                    )
                }
                onCompleted(summary)
            } catch (_: Exception) {
                controls.update {
                    it.copy(
                        isSubmitting = false,
                        importError = "导入失败，请重试"
                    )
                }
            }
        }
    }

    fun parseNaturalDeadline(input: String): ParsedDeadline? {
        if (input.isBlank()) return null
        return ChineseDateTimeParser.parse(input, LocalDateTime.now())
    }

    fun addManualSignal(
        title: String,
        courseOrGroup: String,
        type: SignalType,
        deadlineInput: String,
        submissionMethod: String,
        namingTemplate: String,
        note: String,
        submissionTarget: String = "",
        onCompleted: (ImportSummary) -> Unit = {}
    ) {
        if (controls.value.isSubmitting) return
        val cleanTitle = title.trim()
        if (cleanTitle.isBlank()) {
            controls.update { it.copy(quickAddError = "请先填写待办标题") }
            return
        }

        val now = LocalDateTime.now()
        val cleanCourse = courseOrGroup.trim()
        val cleanDeadlineInput = deadlineInput.trim()
        val parsedDeadline = if (cleanDeadlineInput.isNotBlank()) {
            ChineseDateTimeParser.parse(cleanDeadlineInput, now)
        } else {
            null
        }
        val normalizedTitle = TextNormalizer.normalizeTitle(cleanTitle)
        val normalizedCourse = TextNormalizer.normalizeCourseOrGroup(cleanCourse)
        val cleanNote = note.trim()

        val item = SignalItem(
            id = "man-${UUID.randomUUID().toString().take(8)}",
            title = cleanTitle,
            normalizedTitle = normalizedTitle,
            courseOrGroup = cleanCourse,
            normalizedCourse = normalizedCourse,
            type = type,
            primarySource = SignalSource.MANUAL,
            sources = setOf(SignalSource.MANUAL),
            deadline = parsedDeadline?.dateTime,
            deadlineText = cleanDeadlineInput.ifBlank { null },
            rawContent = cleanNote.ifBlank { cleanTitle },
            summary = cleanNote.ifBlank { "手动极速添加" },
            submissionInfo = SubmissionInfo(
                method = submissionMethod.trim().ifBlank { null },
                target = submissionTarget.trim().ifBlank { null },
                namingTemplate = namingTemplate.trim().ifBlank { null }
            ),
            status = SignalStatus.PENDING,
            fingerprint = TextNormalizer.buildFingerprint(
                normalizedTitle = normalizedTitle,
                normalizedCourse = normalizedCourse,
                deadline = parsedDeadline?.dateTime
            ),
            createdAt = now,
            updatedAt = now
        )

        controls.update { it.copy(isSubmitting = true, quickAddError = null) }
        viewModelScope.launch {
            try {
                val summary = repository.importSignals(listOf(item), now)
                val message = if (summary.createdCount == 1 && summary.totalCount == 1) {
                    "已添加待办：$cleanTitle"
                } else {
                    summary.toUserMessage()
                }
                controls.update { it.copy(isSubmitting = false, quickAddError = null, feedbackMessage = message) }
                onCompleted(summary)
            } catch (_: Exception) {
                controls.update { it.copy(isSubmitting = false, quickAddError = "添加失败，请重试") }
            }
        }
    }

    fun applySuspectedUpdate(recordId: String) {
        viewModelScope.launch {
            val schedule = repository.applySuspectedUpdate(recordId)
            val reminderHint = if (schedule.isNotEmpty()) {
                "已覆盖原卡片并重算 ${schedule.size} 个阶段提醒"
            } else {
                "已覆盖原卡片并更新截止信息"
            }
            showFeedback(reminderHint)
        }
    }

    fun dismissSuspectedUpdate(recordId: String) {
        viewModelScope.launch {
            repository.dismissSuspectedUpdate(recordId)
            showFeedback("已忽略本次疑似更新，保留原卡片")
        }
    }

    fun confirmPendingMerge(recordId: String) {
        viewModelScope.launch {
            repository.confirmPendingMerge(recordId)
            showFeedback("已合并为同一张卡片并保留双来源标签")
        }
    }

    fun keepPendingAsSeparate(recordId: String) {
        viewModelScope.launch {
            repository.keepPendingAsSeparate(recordId)
            showFeedback("已保留为两条独立待办")
        }
    }

    fun toggleSignalCompleted(signalId: String) {
        viewModelScope.launch {
            repository.toggleCompleted(signalId)
        }
    }

    fun deleteSignal(signalId: String) {
        viewModelScope.launch {
            repository.deleteSignal(signalId)
            showFeedback("已删除该待办")
        }
    }

    fun updateSignalReminders(
        signalId: String,
        offsetsHours: List<Int>,
        customPoints: List<CustomReminderPoint>,
        onSuccess: () -> Unit = {}
    ) {
        viewModelScope.launch {
            val cleanedOffsets = offsetsHours.filter { it > 0 }.distinct().sortedDescending()
            val cleanedPoints = customPoints.sortedBy { it.triggerAt }
            val updated = repository.updateReminderConfig(
                signalId = signalId,
                reminderOffsetsHours = cleanedOffsets,
                customReminderPoints = cleanedPoints
            )
            if (updated) {
                val refreshed = repository.getSignalById(signalId)
                val futureCount = refreshed?.let {
                    UrgencyAndConflictCalculator.buildEscalatingReminderPlan(it, LocalDateTime.now()).size
                } ?: 0
                val message = when {
                    cleanedOffsets.isEmpty() && cleanedPoints.isEmpty() -> "已关闭该待办的系统提醒"
                    futureCount > 0 -> "已保存提醒方案，未来将触发 $futureCount 次提醒"
                    else -> "已保存提醒方案（当前暂无未来可触发节点）"
                }
                showFeedback(message)
                onSuccess()
            } else {
                showFeedback("未找到该待办，无法保存提醒方案")
            }
        }
    }

    fun onXuexitongLoginSuccess(
        cookieHeader: String,
        onCompleted: (ImportSummary) -> Unit = {}
    ) {
        xuexitongCookieStore.saveCookie(cookieHeader)
        if (!xuexitongCookieStore.sessionState.value.isConnected) {
            controls.update {
                it.copy(feedbackMessage = "未检测到有效的学习通登录凭证，请重新登录")
            }
            return
        }
        activeSyncRequestId++
        controls.update { it.copy(isSyncingXuexitong = false) }
        scheduleXuexitongSync()
        syncXuexitongNow(onCompleted)
    }

    fun syncXuexitongNow(onCompleted: (ImportSummary) -> Unit = {}) {
        if (controls.value.isSyncingXuexitong) return
        val (expectedVersion, cookie) = xuexitongCookieStore.readSessionSnapshot()
        if (!XuexitongCookieStore.hasAuthCookies(cookie)) {
            if (xuexitongCookieStore.clearSessionIfVersionMatches(expectedVersion)) {
                cancelXuexitongSync()
                controls.update {
                    it.copy(
                        isSyncingXuexitong = false,
                        feedbackMessage = "学习通登录已失效，请重新登录"
                    )
                }
            }
            return
        }

        val requestId = ++activeSyncRequestId
        controls.update { it.copy(isSyncingXuexitong = true) }
        viewModelScope.launch {
            try {
                when (val result = xuexitongSyncClient.syncUnsubmittedAssignments(cookie!!)) {
                    is XuexitongSyncResult.Success -> {
                        if (xuexitongCookieStore.sessionState.value.sessionVersion != expectedVersion) {
                            finishSyncIfActive(requestId)
                            return@launch
                        }
                        val summary = if (result.items.isNotEmpty()) {
                            repository.importSignals(result.items)
                        } else {
                            ImportSummary()
                        }
                        val syncedAt = System.currentTimeMillis()
                        val updated = xuexitongCookieStore.setLastSyncTimeMillisIfVersionMatches(
                            expectedVersion = expectedVersion,
                            epochMillis = syncedAt
                        )
                        if (updated) {
                            val feedback = when {
                                result.courseCount == 0 -> "学习通同步完成：暂未发现课程"
                                result.items.isEmpty() -> "学习通同步完成（${result.courseCount} 门课）：暂无未提交作业"
                                else -> "学习通同步完成（${result.courseCount} 门课，未交 ${result.items.size} 项）：${summary.toUserMessage().removePrefix("导入完成：")}"
                            }
                            finishSyncIfActive(requestId, feedbackMessage = feedback)
                            onCompleted(summary)
                        } else {
                            finishSyncIfActive(requestId)
                        }
                    }

                    is XuexitongSyncResult.SessionExpired -> {
                        if (xuexitongCookieStore.clearSessionIfVersionMatches(expectedVersion)) {
                            cancelXuexitongSync()
                            finishSyncIfActive(
                                requestId,
                                feedbackMessage = result.message.ifBlank { "学习通登录已失效，请重新登录" }
                            )
                        } else {
                            finishSyncIfActive(requestId)
                        }
                    }

                    is XuexitongSyncResult.NetworkError -> {
                        val isCurrentSession =
                            xuexitongCookieStore.sessionState.value.sessionVersion == expectedVersion
                        finishSyncIfActive(
                            requestId,
                            feedbackMessage = if (isCurrentSession) "学习通同步失败：${result.message}" else null
                        )
                    }
                }
            } catch (e: CancellationException) {
                finishSyncIfActive(requestId)
                throw e
            } catch (_: Exception) {
                val isCurrentSession =
                    xuexitongCookieStore.sessionState.value.sessionVersion == expectedVersion
                finishSyncIfActive(
                    requestId,
                    feedbackMessage = if (isCurrentSession) "学习通同步失败，请稍后重试" else null
                )
            }
        }
    }

    fun disconnectXuexitong() {
        activeSyncRequestId++
        xuexitongCookieStore.clearSession()
        cancelXuexitongSync()
        controls.update {
            it.copy(
                isSyncingXuexitong = false,
                feedbackMessage = "已退出超星学习通并清理本地登录态"
            )
        }
    }

    private fun finishSyncIfActive(requestId: Long, feedbackMessage: String? = null) {
        controls.update { current ->
            val nextSyncing = if (activeSyncRequestId == requestId) false else current.isSyncingXuexitong
            current.copy(
                isSyncingXuexitong = nextSyncing,
                feedbackMessage = feedbackMessage ?: current.feedbackMessage
            )
        }
    }

    fun saveAssignmentNamingProfile(
        profile: AssignmentNamingProfile,
        showFeedbackMessage: Boolean = true
    ) {
        assignmentNamingStore.saveProfile(profile)
        if (showFeedbackMessage) {
            showFeedback("已保存学号与默认命名配置")
        }
    }

    fun showFeedback(message: String) {
        controls.update { it.copy(feedbackMessage = message) }
    }

    fun clearFeedback() {
        controls.update { it.copy(feedbackMessage = null) }
    }

    private fun buildImportPreview(
        rawText: String,
        courseHint: String,
        singleSource: SignalSource
    ): ImportPreviewState {
        val trimmed = rawText.trim()
        if (trimmed.isBlank()) return ImportPreviewState()

        val now = LocalDateTime.now()
        val cleanHint = courseHint.trim()
        return when {
            xiaoQBatchParser.isLikelyXiaoQOutput(trimmed) -> {
                val batchItems = xiaoQBatchParser.parse(
                    clipboardText = trimmed,
                    referenceTime = now,
                    courseOrGroupHint = cleanHint
                )
                ImportPreviewState(
                    mode = ImportPreviewMode.XIAOQ_BATCH,
                    items = batchItems
                )
            }

            qqTxtExportParser.isLikelyQqExport(trimmed) -> {
                val txtItems = qqTxtExportParser.parse(
                    text = trimmed,
                    courseOrGroupHint = cleanHint,
                    fallbackReferenceTime = now
                )
                ImportPreviewState(
                    mode = ImportPreviewMode.QQ_TXT_BATCH,
                    items = txtItems
                )
            }

            else -> {
                val single = signalTextParser.parseRawText(
                    rawText = trimmed,
                    source = singleSource,
                    courseOrGroupHint = cleanHint,
                    referenceTime = now
                )
                ImportPreviewState(
                    mode = ImportPreviewMode.SINGLE_TEXT,
                    items = listOf(single)
                )
            }
        }
    }

    companion object {
        fun factory(
            repository: SignalRepository,
            xuexitongCookieStore: XuexitongCookieStore,
            assignmentNamingStore: AssignmentNamingStore,
            xuexitongSyncClient: XuexitongSyncClient = XuexitongSyncClient(),
            scheduleXuexitongSync: () -> Unit = {},
            cancelXuexitongSync: () -> Unit = {}
        ): ViewModelProvider.Factory {
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(SignalBoxViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return SignalBoxViewModel(
                        repository = repository,
                        xuexitongCookieStore = xuexitongCookieStore,
                        assignmentNamingStore = assignmentNamingStore,
                        xuexitongSyncClient = xuexitongSyncClient,
                        scheduleXuexitongSync = scheduleXuexitongSync,
                        cancelXuexitongSync = cancelXuexitongSync
                    ) as T
                }
            }
        }
    }
}
