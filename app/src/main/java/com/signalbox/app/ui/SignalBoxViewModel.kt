package com.signalbox.app.ui

import android.content.Context
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.signalbox.app.BuildConfig
import com.signalbox.app.data.local.AssignmentNamingProfile
import com.signalbox.app.data.local.AssignmentNamingStore
import com.signalbox.app.data.local.PendingMergeRecord
import com.signalbox.app.data.repository.ImportSummary
import com.signalbox.app.data.repository.SignalRepository
import com.signalbox.app.data.xuexitong.XuexitongCookieStore
import com.signalbox.app.data.xuexitong.XuexitongSyncClient
import com.signalbox.app.data.xuexitong.XuexitongSyncResult
import com.signalbox.app.update.AppUpdateManager
import com.signalbox.app.update.InstallLaunchResult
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
import com.signalbox.domain.service.AppUpdateRelease
import com.signalbox.domain.service.UpdateCheckOutcome
import com.signalbox.domain.service.UrgencyAndConflictCalculator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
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
    AI_ORGANIZED,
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

data class AppUpdateUiState(
    val isChecking: Boolean = false,
    val availableRelease: AppUpdateRelease? = null,
    val isDownloading: Boolean = false,
    val downloadProgress: Float = 0f,
    val downloadedApk: File? = null,
    val errorMessage: String? = null,
    val showDialog: Boolean = false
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
    val isParsingImportPreview: Boolean = false,
    val isLargeImportActive: Boolean = false,
    val largeImportCharCount: Int = 0,
    val largeImportSourceLabel: String? = null,
    val importError: String? = null,
    val quickAddError: String? = null,
    val isSubmitting: Boolean = false,
    val inFlightMergeRecordIds: Set<String> = emptySet(),
    val isSavingReminderConfig: Boolean = false,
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
    val isParsingImportPreview: Boolean = false,
    val isLargeImportActive: Boolean = false,
    val largeImportCharCount: Int = 0,
    val largeImportSourceLabel: String? = null,
    val importError: String? = null,
    val quickAddError: String? = null,
    val isSubmitting: Boolean = false,
    val inFlightMergeRecordIds: Set<String> = emptySet(),
    val isSavingReminderConfig: Boolean = false,
    val isSyncingXuexitong: Boolean = false,
    val feedbackMessage: String? = null
)

private data class ConflictsSnapshot(
    val allSignals: List<SignalItem>,
    val conflictIds: Set<String>,
    val conflictDescriptions: Map<String, String>
)

private data class DerivedDashboardState(
    val allSignals: List<SignalItem>,
    val visibleSignals: List<SignalItem>,
    val currentNow: LocalDateTime,
    val conflictIds: Set<String>,
    val conflictDescriptions: Map<String, String>,
    val suspectedUpdates: List<PendingMergeItemUi>,
    val pendingConfirms: List<PendingMergeItemUi>
)

@OptIn(ExperimentalCoroutinesApi::class)
class SignalBoxViewModel(
    private val repository: SignalRepository,
    private val xuexitongCookieStore: XuexitongCookieStore,
    private val assignmentNamingStore: AssignmentNamingStore,
    private val xuexitongSyncClient: XuexitongSyncClient = XuexitongSyncClient(),
    private val scheduleXuexitongSync: () -> Unit = {},
    private val cancelXuexitongSync: () -> Unit = {},
    private val isAutoUpdateThrottled: () -> Boolean = { false },
    private val markAutoUpdateChecked: () -> Unit = {},
    private val xiaoQBatchParser: XiaoQBatchParser = XiaoQBatchParser(),
    private val qqTxtExportParser: QqTxtExportParser = QqTxtExportParser(),
    private val signalTextParser: SignalTextParser = SignalTextParser()
) : ViewModel() {

    private val controls = MutableStateFlow(LocalControlsState())
    private val _updateUiState = MutableStateFlow(AppUpdateUiState())
    val updateUiState: StateFlow<AppUpdateUiState> = _updateUiState.asStateFlow()

    private var activeSyncRequestId: Long = 0L
    private var importPreviewJob: Job? = null
    private var importPreviewRequestId: Long = 0L
    private var largeImportFullText: String? = null
    private var hasTriggeredAutoUpdateCheck: Boolean = false

    private val signalsFlow: Flow<List<SignalItem>> = repository.observeSignals()
        .shareIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000, replayExpirationMillis = 0L),
            replay = 1
        )

    private val conflictsFlow: Flow<ConflictsSnapshot> = signalsFlow
        .map { allSignals ->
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
            ConflictsSnapshot(
                allSignals = allSignals,
                conflictIds = conflictIds,
                conflictDescriptions = conflictDescMap
            )
        }
        .flowOn(Dispatchers.Default)

    private val adaptiveTickerFlow: Flow<LocalDateTime> = signalsFlow
        .flatMapLatest { allSignals ->
            flow {
                while (currentCoroutineContext().isActive) {
                    val now = LocalDateTime.now()
                    emit(now)
                    val nextDelayMs = UrgencyAndConflictCalculator.nextStateTransitionDelayMillis(allSignals, now)
                        ?: break
                    delay(nextDelayMs)
                }
            }
        }

    private val filterAndCompletedFlow: Flow<Pair<SourceFilter, Boolean>> = controls
        .map { it.selectedFilter to it.showCompleted }
        .distinctUntilChanged()

    private val derivedDashboardFlow: Flow<DerivedDashboardState> = combine(
        conflictsFlow,
        repository.observePendingMerges(),
        filterAndCompletedFlow,
        adaptiveTickerFlow
    ) { conflictsSnapshot, pendingRecords, (selectedFilter, showCompleted), now ->
        val allSignals = conflictsSnapshot.allSignals
        val filtered = allSignals.filter { item ->
            val matchSource = selectedFilter.source == null ||
                selectedFilter.source in item.sources ||
                item.primarySource == selectedFilter.source
            val matchStatus = showCompleted || item.status == SignalStatus.PENDING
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

        DerivedDashboardState(
            allSignals = allSignals,
            visibleSignals = sortedVisible,
            currentNow = now,
            conflictIds = conflictsSnapshot.conflictIds,
            conflictDescriptions = conflictsSnapshot.conflictDescriptions,
            suspectedUpdates = suspectedUpdates,
            pendingConfirms = pendingConfirms
        )
    }.flowOn(Dispatchers.Default)

    val uiState: StateFlow<SignalBoxUiState> = combine(
        derivedDashboardFlow,
        controls,
        assignmentNamingStore.profileState,
        xuexitongCookieStore.sessionState
    ) { dashboard, ctrl, namingProfile, sessionState ->
        SignalBoxUiState(
            allSignals = dashboard.allSignals,
            visibleSignals = dashboard.visibleSignals,
            currentNow = dashboard.currentNow,
            selectedFilter = ctrl.selectedFilter,
            showCompleted = ctrl.showCompleted,
            conflictIds = dashboard.conflictIds,
            conflictDescriptions = dashboard.conflictDescriptions,
            suspectedUpdates = dashboard.suspectedUpdates,
            pendingConfirms = dashboard.pendingConfirms,
            importRawText = ctrl.importRawText,
            importCourseHint = ctrl.importCourseHint,
            singleImportSource = ctrl.singleImportSource,
            importPreview = ctrl.importPreview,
            isParsingImportPreview = ctrl.isParsingImportPreview,
            isLargeImportActive = ctrl.isLargeImportActive,
            largeImportCharCount = ctrl.largeImportCharCount,
            largeImportSourceLabel = ctrl.largeImportSourceLabel,
            importError = ctrl.importError,
            quickAddError = ctrl.quickAddError,
            isSubmitting = ctrl.isSubmitting,
            inFlightMergeRecordIds = ctrl.inFlightMergeRecordIds,
            isSavingReminderConfig = ctrl.isSavingReminderConfig,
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
            if (xuexitongCookieStore.sessionState.value.isConnected) {
                repository.clearDemoSignals()
            } else {
                repository.ensureDemoDataSeeded()
            }
        }
    }

    fun clearDemoSignals() {
        viewModelScope.launch {
            val count = repository.clearDemoSignals()
            showFeedback(if (count > 0) "已清除 $count 条演示待办" else "当前没有演示待办")
        }
    }

    fun selectSourceFilter(filter: SourceFilter) {
        controls.update { it.copy(selectedFilter = filter) }
    }

    fun toggleShowCompleted() {
        controls.update { it.copy(showCompleted = !it.showCompleted) }
    }

    fun updateImportRawText(text: String) {
        if (text.length > LARGE_IMPORT_THRESHOLD_CHARS) {
            updateLargeImportText(fullText = text, sourceLabel = null)
            return
        }
        largeImportFullText = null
        controls.update { current ->
            current.copy(
                importRawText = text,
                isLargeImportActive = false,
                largeImportCharCount = 0,
                largeImportSourceLabel = null,
                importError = null
            )
        }
        scheduleImportPreviewRefresh()
    }

    fun updateLargeImportText(fullText: String, sourceLabel: String? = null) {
        if (fullText.length <= LARGE_IMPORT_THRESHOLD_CHARS) {
            updateImportRawText(fullText)
            return
        }
        largeImportFullText = fullText
        val previewSnippet = fullText.take(LARGE_IMPORT_PREVIEW_CHARS)
        val resolvedLabel = sourceLabel?.takeIf { it.isNotBlank() } ?: "超长文本文件"
        controls.update { current ->
            current.copy(
                importRawText = previewSnippet,
                isLargeImportActive = true,
                largeImportCharCount = fullText.length,
                largeImportSourceLabel = resolvedLabel,
                importError = null
            )
        }
        scheduleImportPreviewRefresh()
    }

    fun updateImportCourseHint(hint: String) {
        controls.update { current ->
            current.copy(
                importCourseHint = hint,
                importError = null
            )
        }
        scheduleImportPreviewRefresh()
    }

    fun updateSingleImportSource(source: SignalSource) {
        val allowed = if (source == SignalSource.WECHAT) SignalSource.WECHAT else SignalSource.QQ
        controls.update { current ->
            current.copy(
                singleImportSource = allowed,
                importError = null
            )
        }
        scheduleImportPreviewRefresh()
    }

    fun setImportError(message: String?) {
        controls.update { it.copy(importError = message) }
    }

    fun applyAiOrganizedPreview(items: List<SignalItem>) {
        importPreviewJob?.cancel()
        importPreviewRequestId++
        controls.update {
            it.copy(
                importPreview = ImportPreviewState(
                    mode = ImportPreviewMode.AI_ORGANIZED,
                    items = items
                ),
                isParsingImportPreview = false,
                importError = if (items.isEmpty()) "AI 未在文本中发现明确的作业、实验或待办事项" else null
            )
        }
    }

    fun clearImportError() {
        controls.update { it.copy(importError = null) }
    }

    fun clearQuickAddError() {
        controls.update { it.copy(quickAddError = null) }
    }

    fun clearImportDraft() {
        importPreviewJob?.cancel()
        importPreviewRequestId++
        largeImportFullText = null
        controls.update {
            it.copy(
                importRawText = "",
                importCourseHint = "",
                importPreview = ImportPreviewState(),
                isParsingImportPreview = false,
                isLargeImportActive = false,
                largeImportCharCount = 0,
                largeImportSourceLabel = null,
                importError = null
            )
        }
    }

    fun confirmImport(onCompleted: (ImportSummary) -> Unit = {}) {
        val current = controls.value
        if (current.isSubmitting) return
        val effectiveText = currentEffectiveImportText(current)
        if (effectiveText.isBlank()) {
            controls.update { it.copy(importError = "请先粘贴有效的群通知或小Q总结内容") }
            return
        }

        importPreviewJob?.cancel()
        importPreviewRequestId++
        val courseHint = current.importCourseHint
        val singleSource = current.singleImportSource
        controls.update {
            it.copy(
                isSubmitting = true,
                isParsingImportPreview = false,
                importError = null
            )
        }

        viewModelScope.launch {
            try {
                val freshPreview = if (
                    current.importPreview.mode == ImportPreviewMode.AI_ORGANIZED &&
                    current.importPreview.items.isNotEmpty()
                ) {
                    current.importPreview
                } else {
                    withContext(Dispatchers.Default) {
                        buildImportPreview(
                            rawText = effectiveText,
                            courseHint = courseHint,
                            singleSource = singleSource
                        )
                    }
                }
                if (freshPreview.items.isEmpty()) {
                    controls.update {
                        it.copy(
                            isSubmitting = false,
                            importPreview = freshPreview,
                            importError = "请先粘贴有效的群通知或小Q总结内容"
                        )
                    }
                    return@launch
                }

                val summary = repository.importSignals(freshPreview.items)
                largeImportFullText = null
                controls.update {
                    it.copy(
                        importRawText = "",
                        importCourseHint = "",
                        importPreview = ImportPreviewState(),
                        isParsingImportPreview = false,
                        isLargeImportActive = false,
                        largeImportCharCount = 0,
                        largeImportSourceLabel = null,
                        importError = null,
                        isSubmitting = false,
                        feedbackMessage = summary.toUserMessage()
                    )
                }
                onCompleted(summary)
            } catch (e: CancellationException) {
                controls.update { it.copy(isSubmitting = false) }
                throw e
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

    private fun currentEffectiveImportText(ctrl: LocalControlsState = controls.value): String {
        return largeImportFullText ?: ctrl.importRawText
    }

    private fun scheduleImportPreviewRefresh() {
        importPreviewJob?.cancel()
        val ctrl = controls.value
        val effectiveText = currentEffectiveImportText(ctrl)
        if (effectiveText.isBlank()) {
            importPreviewRequestId++
            controls.update {
                it.copy(
                    importPreview = ImportPreviewState(),
                    isParsingImportPreview = false
                )
            }
            return
        }

        val requestId = ++importPreviewRequestId
        val courseHint = ctrl.importCourseHint
        val singleSource = ctrl.singleImportSource
        controls.update { it.copy(isParsingImportPreview = true) }

        importPreviewJob = viewModelScope.launch {
            delay(IMPORT_PREVIEW_DEBOUNCE_MS)
            val preview = withContext(Dispatchers.Default) {
                buildImportPreview(
                    rawText = effectiveText,
                    courseHint = courseHint,
                    singleSource = singleSource
                )
            }
            if (requestId == importPreviewRequestId) {
                controls.update {
                    it.copy(
                        importPreview = preview,
                        isParsingImportPreview = false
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
        runMergeRecordAction(recordId) {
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
        runMergeRecordAction(recordId) {
            repository.dismissSuspectedUpdate(recordId)
            showFeedback("已忽略本次疑似更新，保留原卡片")
        }
    }

    fun confirmPendingMerge(recordId: String) {
        runMergeRecordAction(recordId) {
            repository.confirmPendingMerge(recordId)
            showFeedback("已合并为同一张卡片并保留双来源标签")
        }
    }

    fun keepPendingAsSeparate(recordId: String) {
        runMergeRecordAction(recordId) {
            repository.keepPendingAsSeparate(recordId)
            showFeedback("已保留为两条独立待办")
        }
    }

    private fun runMergeRecordAction(
        recordId: String,
        action: suspend () -> Unit
    ) {
        var acquired = false
        controls.update { current ->
            if (recordId in current.inFlightMergeRecordIds) {
                acquired = false
                current
            } else {
                acquired = true
                current.copy(inFlightMergeRecordIds = current.inFlightMergeRecordIds + recordId)
            }
        }
        if (!acquired) return

        viewModelScope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                showFeedback("处理失败，请重试")
            } finally {
                controls.update { current ->
                    current.copy(inFlightMergeRecordIds = current.inFlightMergeRecordIds - recordId)
                }
            }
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
        var acquired = false
        controls.update { current ->
            if (current.isSavingReminderConfig) {
                acquired = false
                current
            } else {
                acquired = true
                current.copy(isSavingReminderConfig = true)
            }
        }
        if (!acquired) return

        viewModelScope.launch {
            try {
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
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                showFeedback("保存提醒方案失败，请重试")
            } finally {
                controls.update { it.copy(isSavingReminderConfig = false) }
            }
        }
    }

    fun checkForUpdate(manual: Boolean) {
        if (!manual && (hasTriggeredAutoUpdateCheck || isAutoUpdateThrottled())) return
        val current = _updateUiState.value
        if (current.isChecking || current.isDownloading) return
        if (!manual) {
            hasTriggeredAutoUpdateCheck = true
        }

        _updateUiState.update { it.copy(isChecking = true) }
        viewModelScope.launch {
            try {
                val result = AppUpdateManager.checkForUpdate()
                result.onSuccess { outcome ->
                    if (!manual) {
                        markAutoUpdateChecked()
                    }
                    when (outcome) {
                        is UpdateCheckOutcome.UpdateAvailable -> {
                            _updateUiState.update { state ->
                                val sameRelease =
                                    state.availableRelease?.versionCode == outcome.release.versionCode
                                state.copy(
                                    isChecking = false,
                                    availableRelease = outcome.release,
                                    downloadedApk = if (sameRelease) state.downloadedApk else null,
                                    downloadProgress = if (sameRelease) state.downloadProgress else 0f,
                                    errorMessage = null,
                                    showDialog = true
                                )
                            }
                        }

                        UpdateCheckOutcome.UpToDate -> {
                            _updateUiState.update { it.copy(isChecking = false) }
                            if (manual) {
                                showFeedback("当前已是最新版本（v${BuildConfig.VERSION_NAME}）")
                            }
                        }

                        is UpdateCheckOutcome.InvalidManifest -> {
                            _updateUiState.update { it.copy(isChecking = false) }
                            if (manual) {
                                showFeedback("暂未检测到可安装的新版本（${outcome.reason}）")
                            }
                        }
                    }
                }.onFailure { err ->
                    _updateUiState.update { it.copy(isChecking = false) }
                    if (manual) {
                        showFeedback("检查更新失败：${err.localizedMessage ?: "请检查网络"}")
                    }
                }
            } catch (e: CancellationException) {
                _updateUiState.update { it.copy(isChecking = false) }
                throw e
            }
        }
    }

    fun startUpdateDownload(context: Context) {
        val release = _updateUiState.value.availableRelease ?: return
        var acquired = false
        _updateUiState.update { current ->
            if (current.isDownloading) {
                acquired = false
                current
            } else {
                acquired = true
                current.copy(
                    isDownloading = true,
                    downloadProgress = 0f,
                    errorMessage = null
                )
            }
        }
        if (!acquired) return

        val appContext = context.applicationContext
        viewModelScope.launch {
            try {
                var lastReportedProgress = -1f
                var lastReportTimeMs = 0L
                val downloadResult = AppUpdateManager.downloadAndVerifyApk(
                    context = appContext,
                    release = release,
                    onProgress = { rawProgress ->
                        val progress = rawProgress.coerceIn(0f, 1f)
                        val nowMs = SystemClock.elapsedRealtime()
                        val shouldEmit = progress >= 1f ||
                            lastReportedProgress < 0f ||
                            (progress - lastReportedProgress) >= UPDATE_PROGRESS_MIN_DELTA ||
                            (nowMs - lastReportTimeMs) >= UPDATE_PROGRESS_MIN_INTERVAL_MS
                        if (shouldEmit) {
                            lastReportedProgress = progress
                            lastReportTimeMs = nowMs
                            _updateUiState.update { it.copy(downloadProgress = progress) }
                        }
                    }
                )
                downloadResult.onSuccess { apkFile ->
                    _updateUiState.update {
                        it.copy(
                            isDownloading = false,
                            downloadProgress = 1f,
                            downloadedApk = apkFile,
                            errorMessage = null
                        )
                    }
                    val launchRes = runCatching {
                        AppUpdateManager.launchInstaller(appContext, apkFile)
                    }.getOrElse { err ->
                        _updateUiState.update {
                            it.copy(errorMessage = "拉起安装器失败：${err.localizedMessage ?: "请重试"}")
                        }
                        return@onSuccess
                    }
                    if (launchRes == InstallLaunchResult.NEED_UNKNOWN_SOURCES_PERMISSION) {
                        _updateUiState.update {
                            it.copy(
                                errorMessage = "已打开系统授权页，请允许「信标箱」安装未知应用后返回点击「立即安装」"
                            )
                        }
                    }
                }.onFailure { err ->
                    _updateUiState.update {
                        it.copy(
                            isDownloading = false,
                            errorMessage = err.localizedMessage ?: "下载更新失败，请重试"
                        )
                    }
                }
            } catch (e: CancellationException) {
                _updateUiState.update { it.copy(isDownloading = false) }
                throw e
            }
        }
    }

    fun installDownloadedUpdate(context: Context) {
        val apk = _updateUiState.value.downloadedApk ?: return
        val appContext = context.applicationContext
        val launchRes = runCatching {
            AppUpdateManager.launchInstaller(appContext, apk)
        }.getOrElse { err ->
            _updateUiState.update {
                it.copy(errorMessage = "拉起安装器失败：${err.localizedMessage ?: "请重试"}")
            }
            return
        }
        _updateUiState.update {
            it.copy(
                errorMessage = if (launchRes == InstallLaunchResult.NEED_UNKNOWN_SOURCES_PERMISSION) {
                    "请先在系统设置中开启「允许来自此来源的应用」，返回后再点「立即安装」"
                } else {
                    null
                }
            )
        }
    }

    fun openUpdateDialog() {
        if (_updateUiState.value.availableRelease != null) {
            _updateUiState.update { it.copy(showDialog = true) }
        }
    }

    fun dismissUpdateDialog() {
        if (_updateUiState.value.isDownloading) return
        _updateUiState.update { it.copy(showDialog = false) }
    }

    fun clearUpdateError() {
        _updateUiState.update { it.copy(errorMessage = null) }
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
                        repository.clearDemoSignals()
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
        private const val IMPORT_PREVIEW_DEBOUNCE_MS = 150L
        const val LARGE_IMPORT_THRESHOLD_CHARS = 20_000
        private const val LARGE_IMPORT_PREVIEW_CHARS = 2_000
        private const val UPDATE_PROGRESS_MIN_DELTA = 0.01f
        private const val UPDATE_PROGRESS_MIN_INTERVAL_MS = 100L

        fun factory(
            repository: SignalRepository,
            xuexitongCookieStore: XuexitongCookieStore,
            assignmentNamingStore: AssignmentNamingStore,
            xuexitongSyncClient: XuexitongSyncClient = XuexitongSyncClient(),
            scheduleXuexitongSync: () -> Unit = {},
            cancelXuexitongSync: () -> Unit = {},
            isAutoUpdateThrottled: () -> Boolean = { false },
            markAutoUpdateChecked: () -> Unit = {}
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
                        cancelXuexitongSync = cancelXuexitongSync,
                        isAutoUpdateThrottled = isAutoUpdateThrottled,
                        markAutoUpdateChecked = markAutoUpdateChecked
                    ) as T
                }
            }
        }
    }
}
