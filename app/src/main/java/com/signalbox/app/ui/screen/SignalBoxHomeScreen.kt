package com.signalbox.app.ui.screen

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.signalbox.app.BuildConfig
import com.signalbox.app.SharedImportPayload
import com.signalbox.app.SignalBoxApp
import com.signalbox.app.service.NotificationAlertHelper
import com.signalbox.app.service.NotificationLaunchAction
import com.signalbox.app.service.SignalNotificationListenerService
import com.signalbox.app.ui.SignalBoxViewModel
import com.signalbox.app.ui.SourceFilter
import com.signalbox.app.ui.components.AppUpdateDialog
import com.signalbox.app.ui.components.AppleFrostedBackdrop
import com.signalbox.app.ui.components.AssignmentNamingDialog
import com.signalbox.app.ui.components.BentoCard
import com.signalbox.app.ui.components.Command
import com.signalbox.app.ui.components.CommandMenu
import com.signalbox.app.ui.components.GlassScaffold
import com.signalbox.app.ui.components.Glyph
import com.signalbox.app.ui.components.ImportSignalSheet
import com.signalbox.app.ui.components.NotificationSetupDialog
import com.signalbox.app.ui.components.PendingMergeSheet
import com.signalbox.app.ui.components.QuickAddDialog
import com.signalbox.app.ui.components.ReminderConfigDialog
import com.signalbox.app.ui.components.ScrollDrivenRevealCard
import com.signalbox.app.ui.components.SignalCard
import com.signalbox.app.ui.components.SignalSkeletonCard
import com.signalbox.app.ui.components.StaggeredSpringItem
import com.signalbox.app.ui.components.StudyAssistantSettingsDialog
import com.signalbox.app.ui.components.SuspectedUpdateDialog
import com.signalbox.app.ui.components.XuexitongLoginDialog
import com.signalbox.app.ui.components.extractXuexitongHomeworkUrl
import com.signalbox.app.ui.theme.LocalReducedMotion
import com.signalbox.app.ui.theme.SignalBoxPalette
import com.signalbox.app.util.LocalImportMediaHelper
import com.signalbox.app.util.NotificationPermissionHelper
import com.signalbox.domain.model.SignalSource
import com.signalbox.domain.model.SignalStatus
import com.signalbox.domain.model.UrgencyLevel
import com.signalbox.domain.service.UrgencyAndConflictCalculator
import kotlinx.coroutines.launch

@Composable
fun SignalBoxHomeScreen(
    viewModel: SignalBoxViewModel,
    commandsOpen: Boolean,
    setCommandsOpen: (Boolean) -> Unit,
    pendingNotificationAction: NotificationLaunchAction? = null,
    onConsumeNotificationAction: () -> Unit = {},
    pendingSharedImport: SharedImportPayload? = null,
    onConsumeSharedImport: () -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val updateUiState by viewModel.updateUiState.collectAsStateWithLifecycle()
    val app = context.applicationContext as SignalBoxApp
    val studyAssistantSettings by app.studyAssistantStore.settingsState.collectAsStateWithLifecycle()
    val studyHistoryEntries by app.studyHistoryStore.historyState.collectAsStateWithLifecycle()
    val reminderPreferences by app.reminderPreferencesStore.settingsState.collectAsStateWithLifecycle()

    var showCourseSheet by remember { mutableStateOf(false) }
    var showImportSheet by remember { mutableStateOf(false) }
    var showQuickAddDialog by rememberSaveable { mutableStateOf(false) }
    var showXuexitongLoginDialog by remember { mutableStateOf(false) }
    var xuexitongBrowseMode by remember { mutableStateOf(false) }
    var xuexitongInitialBrowseUrl by remember { mutableStateOf<String?>(null) }
    var showStudyAssistantSettingsDialog by remember { mutableStateOf(false) }
    var showSuspectedUpdateDialog by remember { mutableStateOf(false) }
    var showPendingMergeSheet by remember { mutableStateOf(false) }
    var showNotificationSetupDialog by remember { mutableStateOf(false) }
    var reminderConfigTargetId by remember { mutableStateOf<String?>(null) }
    var showNamingDialog by remember { mutableStateOf(false) }
    var namingTargetSignalId by remember { mutableStateOf<String?>(null) }
    var pendingOpenSuspectedUpdates by remember { mutableStateOf(false) }
    var isSharedOcrRunning by remember { mutableStateOf(false) }
    var sharedOcrJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var sharedOcrToken by remember { mutableStateOf(0L) }
    var guardStatus by remember { mutableStateOf(NotificationPermissionHelper.readStatus(context)) }

    fun cancelSharedOcr() {
        sharedOcrToken++
        sharedOcrJob?.cancel()
        sharedOcrJob = null
        isSharedOcrRunning = false
    }

    val reminderConfigTarget = remember(reminderConfigTargetId, uiState.allSignals) {
        reminderConfigTargetId?.let { targetId ->
            uiState.allSignals.firstOrNull { it.id == targetId }
        }
    }
    val namingTargetSignal = remember(namingTargetSignalId, uiState.allSignals) {
        namingTargetSignalId?.let { targetId ->
            uiState.allSignals.firstOrNull { it.id == targetId }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val refreshed = NotificationPermissionHelper.readStatus(context)
                guardStatus = refreshed
                if (refreshed.listenerEnabled && !SignalNotificationListenerService.isConnected) {
                    NotificationPermissionHelper.requestListenerRebind(context)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val metrics = remember(uiState.allSignals, uiState.currentNow, uiState.conflictIds) {
        val pendingSignals = uiState.allSignals.filter { it.status == SignalStatus.PENDING }
        var urgent = 0
        var overdue = 0
        var conflicts = 0
        for (signal in pendingSignals) {
            when (UrgencyAndConflictCalculator.classifyUrgency(signal, uiState.currentNow)) {
                UrgencyLevel.OVERDUE -> {
                    urgent++
                    overdue++
                }
                UrgencyLevel.CRITICAL_24H -> urgent++
                else -> Unit
            }
            if (signal.id in uiState.conflictIds) {
                conflicts++
            }
        }
        DashboardMetrics(
            pendingCount = pendingSignals.size,
            urgentCount = urgent,
            overdueCount = overdue,
            activeConflictCount = conflicts
        )
    }

    LaunchedEffect(uiState.feedbackMessage) {
        val message = uiState.feedbackMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.clearFeedback()
    }

    LaunchedEffect(uiState.suspectedUpdates.size) {
        if (uiState.suspectedUpdates.isEmpty()) {
            showSuspectedUpdateDialog = false
        }
    }

    LaunchedEffect(Unit) {
        if (pendingNotificationAction == null &&
            pendingSharedImport == null &&
            !guardStatus.listenerEnabled &&
            !NotificationPermissionHelper.isOnboardingDismissed(context)
        ) {
            showNotificationSetupDialog = true
        }
        // 启动后静默检测一次阿里云自托管版本清单
        viewModel.checkForUpdate(manual = false)
    }

    LaunchedEffect(pendingSharedImport) {
        val payload = pendingSharedImport ?: return@LaunchedEffect
        cancelSharedOcr()
        showQuickAddDialog = false
        showXuexitongLoginDialog = false
        showCourseSheet = false
        setCommandsOpen(false)
        showSuspectedUpdateDialog = false
        showPendingMergeSheet = false
        showNotificationSetupDialog = false
        reminderConfigTargetId = null
        showNamingDialog = false
        namingTargetSignalId = null
        pendingOpenSuspectedUpdates = false

        when (payload) {
            is SharedImportPayload.Text -> {
                viewModel.clearImportDraft()
                viewModel.updateImportRawText(payload.content)
                showImportSheet = true
                viewModel.showFeedback("已接收分享文本，请核对预览后导入")
            }

            is SharedImportPayload.Image -> {
                viewModel.clearImportDraft()
                showImportSheet = true
                val token = ++sharedOcrToken
                isSharedOcrRunning = true
                sharedOcrJob = scope.launch {
                    val result = LocalImportMediaHelper.recognizeChineseTextFromUriSuspend(
                        context = context.applicationContext,
                        uri = payload.uri
                    )
                    if (sharedOcrToken != token || !showImportSheet) return@launch
                    isSharedOcrRunning = false
                    result.onSuccess { recognized ->
                        viewModel.updateImportRawText(recognized)
                        viewModel.showFeedback("截图离线 OCR 识别完成，请确认预览后导入")
                    }.onFailure { err ->
                        viewModel.setImportError(err.message ?: "离线识别失败，请重试")
                    }
                }
            }
        }
        onConsumeSharedImport()
    }

    LaunchedEffect(pendingNotificationAction) {
        val launchAction = pendingNotificationAction ?: return@LaunchedEffect
        showImportSheet = false
        showQuickAddDialog = false
        showXuexitongLoginDialog = false
        showCourseSheet = false
        setCommandsOpen(false)
        showSuspectedUpdateDialog = false
        showPendingMergeSheet = false
        showNotificationSetupDialog = false
        reminderConfigTargetId = null
        showNamingDialog = false
        namingTargetSignalId = null
        pendingOpenSuspectedUpdates = false

        when (launchAction.action) {
            NotificationAlertHelper.ACTION_FIX_TRUNCATION -> {
                viewModel.clearImportDraft()
                if (launchAction.courseHint.isNotBlank()) {
                    viewModel.updateImportCourseHint(launchAction.courseHint)
                }
                resolveImportSource(launchAction.sourceName)?.let { source ->
                    viewModel.updateSingleImportSource(source)
                }
                showImportSheet = true
                val sourcePrefix = launchAction.sourceName
                    .takeIf { it.isNotBlank() }
                    ?.let { "来自「$it」的" }
                    .orEmpty()
                viewModel.showFeedback("已定位${sourcePrefix}截断通知，请粘贴群内完整原文一键补全")
            }

            NotificationAlertHelper.ACTION_OPEN_SUSPECTED_UPDATES -> {
                if (uiState.suspectedUpdates.isNotEmpty()) {
                    showSuspectedUpdateDialog = true
                } else {
                    pendingOpenSuspectedUpdates = true
                }
            }
        }
        onConsumeNotificationAction()
    }

    LaunchedEffect(
        pendingOpenSuspectedUpdates,
        uiState.hasLoadedInitialData,
        uiState.suspectedUpdates.size
    ) {
        if (!pendingOpenSuspectedUpdates) return@LaunchedEffect
        if (uiState.suspectedUpdates.isNotEmpty()) {
            showSuspectedUpdateDialog = true
            pendingOpenSuspectedUpdates = false
        } else if (uiState.hasLoadedInitialData) {
            pendingOpenSuspectedUpdates = false
            viewModel.showFeedback("当前暂无待核对的疑似更新")
        }
    }

    if (showCourseSheet) {
        CourseSheet(
            connected = uiState.isXuexitongConnected,
            syncing = uiState.isSyncingXuexitong,
            lastSync = uiState.xuexitongLastSyncMillis,
            onLogin = {
                showCourseSheet = false
                xuexitongBrowseMode = false
                xuexitongInitialBrowseUrl = null
                showXuexitongLoginDialog = true
            },
            onBrowse = {
                showCourseSheet = false
                xuexitongBrowseMode = true
                xuexitongInitialBrowseUrl = null
                showXuexitongLoginDialog = true
            },
            onSync = {
                showCourseSheet = false
                viewModel.syncXuexitongNow { summary ->
                    when {
                        summary.suspectedUpdateCount > 0 -> showSuspectedUpdateDialog = true
                        summary.pendingConfirmCount > 0 -> showPendingMergeSheet = true
                    }
                }
            },
            onDisconnect = {
                showCourseSheet = false
                viewModel.disconnectXuexitong()
            },
            onDismiss = { showCourseSheet = false }
        )
    }

    fun executeCommand(command: Command) {
        setCommandsOpen(false)
        when (command) {
            Command.COURSES -> showCourseSheet = true
            Command.IMPORT -> {
                viewModel.clearImportError()
                showImportSheet = true
            }
            Command.NAME -> {
                namingTargetSignalId = null
                showNamingDialog = true
            }
            Command.NEW -> {
                viewModel.clearQuickAddError()
                showQuickAddDialog = true
            }
            Command.NOTIFICATIONS -> showNotificationSetupDialog = true
            Command.COMPLETED -> viewModel.toggleShowCompleted()
            Command.SETTINGS -> showStudyAssistantSettingsDialog = true
        }
    }

    if (commandsOpen) {
        CommandMenu(
            showCompleted = uiState.showCompleted,
            initial = uiState.namingProfile.studentName.trim().take(1).ifBlank { "我" },
            onCommand = ::executeCommand,
            onDismiss = { setCommandsOpen(false) }
        )
    }

    val reduced = LocalReducedMotion.current
    AppleFrostedBackdrop(modifier = Modifier.fillMaxSize()) {
        GlassScaffold(snackbarHostState, dock = {
            DockAction(if (uiState.isSyncingXuexitong) "同步中" else "学习通", Glyph.STUDY) {
                executeCommand(Command.COURSES)
            }
            DockAction("导入", Glyph.IMPORT) { executeCommand(Command.IMPORT) }
            DockAction("命名", Glyph.FILE) { executeCommand(Command.NAME) }
            DockAction("新建", Glyph.ADD, primary = true) { executeCommand(Command.NEW) }
        }) { bottomPadding ->
            LazyColumn(
                state = listState,
                modifier = Modifier.align(Alignment.TopCenter).widthIn(max = 680.dp).fillMaxSize(),
                contentPadding = PaddingValues(top = 12.dp, bottom = bottomPadding),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item(key = "dashboard") {
                    Dashboard(
                        metrics = metrics,
                        guard = guardStatus,
                        onCommands = { setCommandsOpen(true) },
                        onNotifications = { executeCommand(Command.NOTIFICATIONS) },
                        onSettings = { executeCommand(Command.SETTINGS) },
                        onUrgency = {
                            if (metrics.activeConflictCount > 0) {
                                val collidingTitles = uiState.allSignals
                                    .filter { it.status == SignalStatus.PENDING && it.id in uiState.conflictIds }
                                    .map { it.title }
                                    .take(3)
                                val uniqueDescriptions = uiState.conflictDescriptions.values.distinct().take(2)
                                val descPart = uniqueDescriptions.joinToString("；")
                                val titlePart = collidingTitles.joinToString("、")
                                val suffix = if (metrics.activeConflictCount > collidingTitles.size) " 等" else ""
                                viewModel.showFeedback("撞车预警（$titlePart$suffix）：$descPart")
                            } else if (metrics.urgentCount > 0) {
                                viewModel.showFeedback("当前有 ${metrics.urgentCount} 项紧迫任务（含 ${metrics.overdueCount} 项逾期），暂无 DDL 撞车")
                            } else {
                                viewModel.showFeedback("当前节奏平稳，暂无 24 小时内紧迫或撞车任务")
                            }
                        }
                    )
                }
                if (uiState.suspectedUpdates.isNotEmpty() || uiState.pendingConfirms.isNotEmpty()) {
                    item(key = "pending-review") {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (uiState.suspectedUpdates.isNotEmpty()) {
                                BentoCard(Modifier.weight(1f), onClick = { showSuspectedUpdateDialog = true }) {
                                    Text("疑似更新 · ${uiState.suspectedUpdates.size}", Modifier.padding(14.dp),
                                        fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.tertiary)
                                }
                            }
                            if (uiState.pendingConfirms.isNotEmpty()) {
                                BentoCard(Modifier.weight(1f), onClick = { showPendingMergeSheet = true }) {
                                    Text("待合并 · ${uiState.pendingConfirms.size}", Modifier.padding(14.dp),
                                        fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                }
                item(key = "source-filter-row") {
                    SourceFilterStrip(
                        selectedFilter = uiState.selectedFilter,
                        showCompleted = uiState.showCompleted,
                        visibleCount = uiState.visibleSignals.size,
                        onSelectFilter = viewModel::selectSourceFilter,
                        onToggleShowCompleted = viewModel::toggleShowCompleted
                    )
                }

                if (!uiState.hasLoadedInitialData || (uiState.isSyncingXuexitong && uiState.visibleSignals.isEmpty())) {
                    items(3, key = { "skeleton-$it" }) { idx ->
                        StaggeredSpringItem(index = idx) {
                            SignalSkeletonCard(modifier = Modifier.padding(horizontal = 16.dp))
                        }
                    }
                } else if (uiState.visibleSignals.isEmpty()) {
                    item(key = "empty-state-card") {
                        StaggeredSpringItem(index = 0) {
                            BentoCard(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 24.dp, vertical = 22.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    val filtered = uiState.selectedFilter != SourceFilter.ALL
                                    SignalOrb(Modifier.size(86.dp))
                                    Text(
                                        text = if (filtered) "「${uiState.selectedFilter.label}」下暂无事项" else "清单里还没有待办",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = SignalBoxPalette.InkPrimary
                                    )
                                    if (filtered) {
                                        TextButton(onClick = { viewModel.selectSourceFilter(SourceFilter.ALL) }) {
                                            Text("查看全部来源")
                                        }
                                    } else {
                                        Text("点下方「导入」粘贴通知，或「新建」一项待办",
                                            style = MaterialTheme.typography.bodySmall, color = SignalBoxPalette.InkMuted)
                                    }
                                }
                            }
                        }
                    }
                } else {
                    itemsIndexed(uiState.visibleSignals, key = { _, it -> it.id }) { _, item ->
                        ScrollDrivenRevealCard(
                            itemKey = item.id,
                            listState = listState,
                            modifier = (if (reduced) Modifier else Modifier.animateItem(
                                // Expanded details already animate their height. A second placement
                                // spring would drag the next card across the unfolding text.
                                placementSpec = null,
                                fadeOutSpec = null
                            )).padding(horizontal = 16.dp)
                        ) {
                            val homeworkUrl = remember(item.id, item.status, item.submissionInfo.target) {
                                extractXuexitongHomeworkUrl(item)
                            }
                            SignalCard(
                                item = item,
                                now = uiState.currentNow,
                                hasConflict = item.id in uiState.conflictIds,
                                conflictDescription = uiState.conflictDescriptions[item.id],
                                onToggleComplete = { viewModel.toggleSignalCompleted(item.id) },
                                onDelete = { viewModel.deleteSignal(item.id) },
                                onFixTruncation = {
                                    cancelSharedOcr()
                                    viewModel.clearImportDraft()
                                    viewModel.updateImportCourseHint(item.courseOrGroup)
                                    if (item.primarySource == SignalSource.QQ || item.primarySource == SignalSource.WECHAT) {
                                        viewModel.updateSingleImportSource(item.primarySource)
                                    }
                                    showImportSheet = true
                                },
                                onConfigureReminders = {
                                    reminderConfigTargetId = item.id
                                },
                                onOpenNamingTool = {
                                    namingTargetSignalId = item.id
                                    showNamingDialog = true
                                },
                                onOpenHomework = homeworkUrl?.let { targetUrl ->
                                    {
                                        xuexitongBrowseMode = true
                                        xuexitongInitialBrowseUrl = targetUrl
                                        showXuexitongLoginDialog = true
                                    }
                                }
                            )
                        }
                    }
                }

                item(key = "app-update-footer") {
                    TextButton(
                        enabled = !updateUiState.isChecking,
                        onClick = {
                            if (updateUiState.availableRelease != null) viewModel.openUpdateDialog()
                            else viewModel.checkForUpdate(manual = true)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        val action = when {
                            updateUiState.availableRelease != null -> "更新至 v${updateUiState.availableRelease!!.versionName}"
                            updateUiState.isChecking -> "检查中…"
                            else -> "检查更新"
                        }
                        Text("SignalBox v${BuildConfig.VERSION_NAME}  ·  $action",
                            style = MaterialTheme.typography.labelMedium, color = SignalBoxPalette.InkMuted)
                    }
                }
            }
        }
    }

    if (showImportSheet) {
        ImportSignalSheet(
            rawText = uiState.importRawText,
            courseHint = uiState.importCourseHint,
            singleImportSource = uiState.singleImportSource,
            preview = uiState.importPreview,
            errorMessage = uiState.importError,
            isSubmitting = uiState.isSubmitting,
            isParsingPreview = uiState.isParsingImportPreview,
            isLargeImportActive = uiState.isLargeImportActive,
            largeImportCharCount = uiState.largeImportCharCount,
            isExternalOcrRunning = isSharedOcrRunning,
            studyAssistantClient = app.studyAssistantClient,
            onAiOrganizedPreview = viewModel::applyAiOrganizedPreview,
            onRawTextChange = viewModel::updateImportRawText,
            onCourseHintChange = viewModel::updateImportCourseHint,
            onSingleImportSourceChange = viewModel::updateSingleImportSource,
            onClearDraft = {
                cancelSharedOcr()
                viewModel.clearImportDraft()
            },
            onClipboardEmpty = { viewModel.setImportError("剪贴板为空，请先复制群通知或小Q总结") },
            onImportError = viewModel::setImportError,
            onConfirmImport = {
                viewModel.confirmImport { summary ->
                    cancelSharedOcr()
                    showImportSheet = false
                    when {
                        summary.suspectedUpdateCount > 0 -> showSuspectedUpdateDialog = true
                        summary.pendingConfirmCount > 0 -> showPendingMergeSheet = true
                    }
                }
            },
            onDismiss = {
                cancelSharedOcr()
                viewModel.clearImportError()
                showImportSheet = false
            }
        )
    }

    if (showQuickAddDialog) {
        QuickAddDialog(
            isSubmitting = uiState.isSubmitting,
            errorMessage = uiState.quickAddError,
            onClearError = viewModel::clearQuickAddError,
            parseDeadline = viewModel::parseNaturalDeadline,
            onConfirm = { title, course, type, deadlineInput, method, naming, note ->
                viewModel.addManualSignal(
                    title = title,
                    courseOrGroup = course,
                    type = type,
                    deadlineInput = deadlineInput,
                    submissionMethod = method,
                    namingTemplate = naming,
                    note = note
                ) { summary ->
                    showQuickAddDialog = false
                    when {
                        summary.suspectedUpdateCount > 0 -> showSuspectedUpdateDialog = true
                        summary.pendingConfirmCount > 0 -> showPendingMergeSheet = true
                    }
                }
            },
            onDismiss = {
                viewModel.clearQuickAddError()
                showQuickAddDialog = false
            }
        )
    }

    if (showSuspectedUpdateDialog && uiState.suspectedUpdates.isNotEmpty()) {
        SuspectedUpdateDialog(
            records = uiState.suspectedUpdates,
            inFlightRecordIds = uiState.inFlightMergeRecordIds,
            onOverwrite = viewModel::applySuspectedUpdate,
            onKeepOriginal = viewModel::dismissSuspectedUpdate,
            onDismiss = { showSuspectedUpdateDialog = false }
        )
    }

    if (showPendingMergeSheet) {
        PendingMergeSheet(
            records = uiState.pendingConfirms,
            onConfirmMerge = viewModel::confirmPendingMerge,
            onKeepSeparate = viewModel::keepPendingAsSeparate,
            onDismiss = { showPendingMergeSheet = false }
        )
    }

    if (showXuexitongLoginDialog) {
        XuexitongLoginDialog(
            clearExistingCookies = !xuexitongBrowseMode && uiState.isXuexitongConnected,
            browseMode = xuexitongBrowseMode,
            initialBrowseUrl = xuexitongInitialBrowseUrl,
            studyAssistantSettings = studyAssistantSettings,
            studyAssistantClient = app.studyAssistantClient,
            onOpenStudySettings = { showStudyAssistantSettingsDialog = true },
            onLoginSuccess = { cookieHeader ->
                showXuexitongLoginDialog = false
                xuexitongInitialBrowseUrl = null
                viewModel.onXuexitongLoginSuccess(cookieHeader) { summary ->
                    when {
                        summary.suspectedUpdateCount > 0 -> showSuspectedUpdateDialog = true
                        summary.pendingConfirmCount > 0 -> showPendingMergeSheet = true
                    }
                }
            },
            onDismiss = {
                showXuexitongLoginDialog = false
                xuexitongInitialBrowseUrl = null
            }
        )
    }

    if (showStudyAssistantSettingsDialog) {
        val namingLabel = if (uiState.namingProfile.studentId.isNotBlank() || uiState.namingProfile.studentName.isNotBlank()) {
            listOf(uiState.namingProfile.studentId, uiState.namingProfile.studentName).filter { it.isNotBlank() }.joinToString("-")
        } else {
            "未配置学号/姓名"
        }
        StudyAssistantSettingsDialog(
            settings = studyAssistantSettings,
            reminderPreferences = reminderPreferences,
            isXuexitongConnected = uiState.isXuexitongConnected,
            historyCount = studyHistoryEntries.size,
            namingProfileLabel = namingLabel,
            onSave = { updated ->
                app.studyAssistantStore.saveSettings(updated)
                viewModel.showFeedback("已保存设置")
            },
            onSaveReminderPreferences = { updatedReminder ->
                app.reminderPreferencesStore.save(updatedReminder)
            },
            onOpenNotificationGuard = {
                showStudyAssistantSettingsDialog = false
                showNotificationSetupDialog = true
            },
            onOpenNamingTool = {
                showStudyAssistantSettingsDialog = false
                namingTargetSignalId = null
                showNamingDialog = true
            },
            onClearStudyHistory = {
                app.studyHistoryStore.clearAll()
                viewModel.showFeedback("已清空学习解析历史")
            },
            onClearDemoSignals = {
                viewModel.clearDemoSignals()
            },
            onDisconnectXuexitong = {
                viewModel.disconnectXuexitong()
            },
            onCheckUpdate = {
                viewModel.checkForUpdate(manual = true)
            },
            onFeedback = viewModel::showFeedback,
            onDismiss = { showStudyAssistantSettingsDialog = false }
        )
    }

    if (showNotificationSetupDialog) {
        NotificationSetupDialog(
            initialStatus = guardStatus,
            onStatusChanged = { guardStatus = it },
            onDismiss = { showNotificationSetupDialog = false }
        )
    }

    if (reminderConfigTarget != null) {
        ReminderConfigDialog(
            item = reminderConfigTarget,
            isSaving = uiState.isSavingReminderConfig,
            onSave = { offsetsHours, customPoints ->
                viewModel.updateSignalReminders(
                    signalId = reminderConfigTarget.id,
                    offsetsHours = offsetsHours,
                    customPoints = customPoints,
                    onSuccess = { reminderConfigTargetId = null }
                )
            },
            onDismiss = { reminderConfigTargetId = null }
        )
    }

    if (showNamingDialog) {
        AssignmentNamingDialog(
            profile = uiState.namingProfile,
            initialSignal = namingTargetSignal,
            availableSignals = uiState.allSignals,
            onSaveProfile = { updatedProfile ->
                viewModel.saveAssignmentNamingProfile(updatedProfile)
            },
            onCopyFileName = { fileName ->
                val clipboard = context.getSystemService(ClipboardManager::class.java)
                val copied = clipboard != null && runCatching {
                    clipboard.setPrimaryClip(ClipData.newPlainText("规范作业文件名", fileName))
                }.isSuccess
                if (copied) {
                    viewModel.showFeedback("已复制文件名：$fileName")
                } else {
                    viewModel.showFeedback("复制失败，系统剪贴板暂不可用")
                }
                copied
            },
            onDismiss = {
                showNamingDialog = false
                namingTargetSignalId = null
            }
        )
    }

    val targetRelease = updateUiState.availableRelease
    if (updateUiState.showDialog && targetRelease != null) {
        AppUpdateDialog(
            release = targetRelease,
            isDownloading = updateUiState.isDownloading,
            downloadProgress = updateUiState.downloadProgress,
            downloadedApk = updateUiState.downloadedApk,
            errorMessage = updateUiState.errorMessage,
            onStartUpdate = { viewModel.startUpdateDownload(context) },
            onInstallDownloaded = { viewModel.installDownloadedUpdate(context) },
            onDismiss = { viewModel.dismissUpdateDialog() }
        )
    }
}

private fun resolveImportSource(sourceName: String): SignalSource? {
    val trimmed = sourceName.trim()
    if (trimmed.isBlank()) return null
    return when {
        trimmed.equals(SignalSource.WECHAT.name, ignoreCase = true) ||
            trimmed == SignalSource.WECHAT.displayName -> SignalSource.WECHAT
        trimmed.equals(SignalSource.QQ.name, ignoreCase = true) ||
            trimmed == SignalSource.QQ.displayName -> SignalSource.QQ
        else -> null
    }
}
