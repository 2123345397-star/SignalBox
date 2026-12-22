package com.signalbox.app.ui.screen

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.signalbox.app.BuildConfig
import com.signalbox.app.SharedImportPayload
import com.signalbox.app.SignalBoxApp
import com.signalbox.app.data.local.AssignmentNamingProfile
import com.signalbox.app.service.NotificationAlertHelper
import com.signalbox.app.service.NotificationLaunchAction
import com.signalbox.app.ui.SignalBoxViewModel
import com.signalbox.app.ui.SourceFilter
import com.signalbox.app.ui.components.AppUpdateDialog
import com.signalbox.app.ui.components.StudyAssistantSettingsDialog
import com.signalbox.app.update.AppUpdateManager
import com.signalbox.app.update.InstallLaunchResult
import com.signalbox.app.util.LocalImportMediaHelper
import com.signalbox.app.ui.components.AssignmentNamingDialog
import com.signalbox.app.ui.components.BentoCard
import com.signalbox.app.ui.components.ImportSignalSheet
import com.signalbox.app.ui.components.MeshGradientHeroCard
import com.signalbox.app.ui.components.NeumorphicControlButton
import com.signalbox.app.ui.components.NotificationSetupDialog
import com.signalbox.app.ui.components.PendingMergeSheet
import com.signalbox.app.ui.components.QuickAddDialog
import com.signalbox.app.ui.components.ReminderConfigDialog
import com.signalbox.app.ui.components.ScrollDrivenRevealCard
import com.signalbox.app.ui.components.SignalCard
import com.signalbox.app.ui.components.SignalSkeletonCard
import com.signalbox.app.ui.components.StaggeredSpringItem
import com.signalbox.app.ui.components.SuspectedUpdateDialog
import com.signalbox.app.ui.components.XuexitongLoginDialog
import com.signalbox.app.ui.components.extractXuexitongHomeworkUrl
import com.signalbox.app.ui.theme.SignalBoxPalette
import com.signalbox.app.util.NotificationGuardStatus
import com.signalbox.app.util.NotificationPermissionHelper
import com.signalbox.domain.model.SignalSource
import com.signalbox.domain.model.SignalStatus
import com.signalbox.domain.model.UrgencyLevel
import com.signalbox.domain.parser.XiaoQPromptTemplates
import com.signalbox.domain.service.AppUpdateRelease
import com.signalbox.domain.service.UpdateCheckOutcome
import com.signalbox.domain.service.UrgencyAndConflictCalculator
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val lastSyncFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")

private data class DashboardMetrics(
    val pendingCount: Int,
    val urgentCount: Int,
    val overdueCount: Int,
    val activeConflictCount: Int
)

@Composable
fun SignalBoxHomeScreen(
    viewModel: SignalBoxViewModel,
    pendingNotificationAction: NotificationLaunchAction? = null,
    onConsumeNotificationAction: () -> Unit = {},
    pendingSharedImport: SharedImportPayload? = null,
    onConsumeSharedImport: () -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiState by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val updateUiState by viewModel.updateUiState.collectAsState()
    val app = context.applicationContext as SignalBoxApp
    val studyAssistantSettings by app.studyAssistantStore.settingsState.collectAsState()
    val reminderPreferences by app.reminderPreferencesStore.settingsState.collectAsState()

    var showImportSheet by remember { mutableStateOf(false) }
    var showQuickAddDialog by remember { mutableStateOf(false) }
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
                if (refreshed.listenerEnabled) {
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

    Scaffold(
        containerColor = SignalBoxPalette.CanvasBackground,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { innerPadding ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(top = 12.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "hero-header") {
                StaggeredSpringItem(index = 0) {
                    MeshGradientHeroCard(
                        pendingCount = metrics.pendingCount,
                        urgentCount = metrics.urgentCount,
                        onSettingsClick = { showStudyAssistantSettingsDialog = true },
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }
            }

            item(key = "bento-dashboard") {
                BentoDashboardGrid(
                    isXuexitongConnected = uiState.isXuexitongConnected,
                    isSyncingXuexitong = uiState.isSyncingXuexitong,
                    lastSyncMillis = uiState.xuexitongLastSyncMillis,
                    urgentCount = metrics.urgentCount,
                    overdueCount = metrics.overdueCount,
                    activeConflictCount = metrics.activeConflictCount,
                    suspectedUpdateCount = uiState.suspectedUpdates.size,
                    pendingMergeCount = uiState.pendingConfirms.size,
                    onLoginClick = {
                        xuexitongBrowseMode = false
                        xuexitongInitialBrowseUrl = null
                        showXuexitongLoginDialog = true
                    },
                    onSyncNowClick = {
                        viewModel.syncXuexitongNow { summary ->
                            when {
                                summary.suspectedUpdateCount > 0 -> showSuspectedUpdateDialog = true
                                summary.pendingConfirmCount > 0 -> showPendingMergeSheet = true
                            }
                        }
                    },
                    onDisconnectClick = viewModel::disconnectXuexitong,
                    onUrgencyCardClick = {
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
                    },
                    onOpenPendingReview = {
                        when {
                            uiState.suspectedUpdates.isNotEmpty() -> showSuspectedUpdateDialog = true
                            uiState.pendingConfirms.isNotEmpty() -> showPendingMergeSheet = true
                            else -> viewModel.showFeedback("当前没有待合并或疑似更新项")
                        }
                    },
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }

            item(key = "xuexitong-browse-card") {
                XuexitongBrowseCard(
                    isXuexitongConnected = uiState.isXuexitongConnected,
                    onClick = {
                        xuexitongBrowseMode = true
                        xuexitongInitialBrowseUrl = null
                        showXuexitongLoginDialog = true
                    },
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }

            if (uiState.suspectedUpdates.isNotEmpty() && uiState.pendingConfirms.isNotEmpty()) {
                item(key = "pending-review-dual-shortcut") {
                    DualReviewShortcutStrip(
                        suspectedCount = uiState.suspectedUpdates.size,
                        pendingMergeCount = uiState.pendingConfirms.size,
                        onOpenSuspectedUpdates = { showSuspectedUpdateDialog = true },
                        onOpenPendingMerges = { showPendingMergeSheet = true },
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }
            }

            item(key = "notification-guard-strip") {
                NotificationGuardStatusStrip(
                    status = guardStatus,
                    onOpenSetup = { showNotificationSetupDialog = true },
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }

            item(key = "neumorphic-control-strip") {
                NeumorphicControlRow(
                    onImportClick = {
                        viewModel.clearImportError()
                        showImportSheet = true
                    },
                    onQuickAddClick = {
                        viewModel.clearQuickAddError()
                        showQuickAddDialog = true
                    },
                    onCopyXiaoQPromptClick = {
                        val clipboard = context.getSystemService(ClipboardManager::class.java)
                        clipboard?.setPrimaryClip(
                            ClipData.newPlainText(
                                "小Q总结指令",
                                XiaoQPromptTemplates.DEFAULT_3_DAY_PROMPT
                            )
                        )
                        viewModel.showFeedback("已复制小Q近3天总结指令，去 QQ 群粘贴即可")
                    },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }

            item(key = "assignment-naming-entry") {
                AssignmentNamingEntryStrip(
                    profile = uiState.namingProfile,
                    onOpenTool = {
                        namingTargetSignalId = null
                        showNamingDialog = true
                    },
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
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
                                    .padding(horizontal = 24.dp, vertical = 34.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = if (uiState.isXuexitongConnected && uiState.selectedFilter == SourceFilter.ALL) {
                                        "学习通已同步，暂无待办事项"
                                    } else {
                                        "当前筛选下暂无待办"
                                    },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = SignalBoxPalette.InkPrimary
                                )
                                Text(
                                    text = if (uiState.isXuexitongConnected && uiState.selectedFilter == SourceFilter.ALL) {
                                        "已自动清理演示数据，有新作业或群通知时会自动出现"
                                    } else {
                                        "使用上方「导入 / 小Q」或「极速添加」录入重要 DDL"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SignalBoxPalette.InkMuted
                                )
                            }
                        }
                    }
                }
            } else {
                itemsIndexed(uiState.visibleSignals, key = { _, it -> it.id }) { idx, item ->
                    StaggeredSpringItem(index = idx) {
                        ScrollDrivenRevealCard(
                            itemKey = item.id,
                            listState = listState,
                            modifier = Modifier.padding(horizontal = 16.dp)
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
            }

            item(key = "app-update-footer") {
                BentoCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !updateUiState.isChecking) {
                                if (updateUiState.availableRelease != null) {
                                    viewModel.openUpdateDialog()
                                } else {
                                    viewModel.checkForUpdate(manual = true)
                                }
                            }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "信标箱 v${BuildConfig.VERSION_NAME}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = SignalBoxPalette.InkPrimary
                            )
                            Text(
                                text = when {
                                    updateUiState.availableRelease != null -> "发现新版本 v${updateUiState.availableRelease!!.versionName}，点击一键更新"
                                    updateUiState.isChecking -> "正在检查阿里云版本清单..."
                                    else -> "纯本地处理 · 阿里云自托管更新"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (updateUiState.availableRelease != null) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    SignalBoxPalette.InkMuted
                                }
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (updateUiState.availableRelease != null) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                SignalBoxPalette.CardMutedSurface
                            }
                        ) {
                            Text(
                                text = when {
                                    updateUiState.availableRelease != null -> "去更新"
                                    updateUiState.isChecking -> "检查中"
                                    else -> "检查更新"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (updateUiState.availableRelease != null) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    SignalBoxPalette.InkSecondary
                                },
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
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
        StudyAssistantSettingsDialog(
            settings = studyAssistantSettings,
            reminderPreferences = reminderPreferences,
            isXuexitongConnected = uiState.isXuexitongConnected,
            onSave = { updated ->
                app.studyAssistantStore.saveSettings(updated)
                viewModel.showFeedback(
                    if (updated.enabled) "已保存设置并开启小信箱助手" else "已保存设置（仅保留待办信标）"
                )
            },
            onSaveReminderPreferences = { updatedReminder ->
                app.reminderPreferencesStore.save(updatedReminder)
            },
            onOpenNotificationGuard = {
                showStudyAssistantSettingsDialog = false
                showNotificationSetupDialog = true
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

@Composable
private fun BentoDashboardGrid(
    isXuexitongConnected: Boolean,
    isSyncingXuexitong: Boolean,
    lastSyncMillis: Long?,
    urgentCount: Int,
    overdueCount: Int,
    activeConflictCount: Int,
    suspectedUpdateCount: Int,
    pendingMergeCount: Int,
    onLoginClick: () -> Unit,
    onSyncNowClick: () -> Unit,
    onDisconnectClick: () -> Unit,
    onUrgencyCardClick: () -> Unit,
    onOpenPendingReview: () -> Unit,
    modifier: Modifier = Modifier
) {
    val totalPendingReview = suspectedUpdateCount + pendingMergeCount

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Left large Bento card: Xuexitong sync
        BentoCard(
            modifier = Modifier
                .weight(1.15f)
                .fillMaxHeight()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "超星学习通",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = SignalBoxPalette.InkPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (isXuexitongConnected) {
                                SignalBoxPalette.StatusConnectedSoft
                            } else {
                                SignalBoxPalette.CanvasBackground
                            }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (isXuexitongConnected) {
                                                SignalBoxPalette.StatusConnected
                                            } else {
                                                SignalBoxPalette.StatusIdle
                                            }
                                        )
                                )
                                Text(
                                    text = if (isXuexitongConnected) "已连接" else "未连接",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Medium,
                                    color = if (isXuexitongConnected) {
                                        SignalBoxPalette.StatusConnected
                                    } else {
                                        SignalBoxPalette.InkMuted
                                    },
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }

                    val syncCaption = when {
                        !isXuexitongConnected -> "本地 WebView 登录\n自动拉取未交作业"
                        isSyncingXuexitong -> "正在同步课程与作业…"
                        lastSyncMillis != null -> {
                            val formatted = Instant.ofEpochMilli(lastSyncMillis)
                                .atZone(ZoneId.systemDefault())
                                .format(lastSyncFormatter)
                            "上次同步\n$formatted"
                        }
                        else -> "已登录，点击下方立即同步"
                    }
                    Text(
                        text = syncCaption,
                        style = MaterialTheme.typography.bodySmall,
                        lineHeight = 18.sp,
                        color = SignalBoxPalette.InkSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = if (isXuexitongConnected) onSyncNowClick else onLoginClick,
                        enabled = !isSyncingXuexitong,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SignalBoxPalette.InkPrimary,
                            contentColor = Color.White,
                            disabledContainerColor = SignalBoxPalette.InkMuted.copy(alpha = 0.45f),
                            disabledContentColor = Color.White
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = when {
                                !isXuexitongConnected -> "一键登录"
                                isSyncingXuexitong -> "同步中…"
                                else -> "立即同步"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }

                    if (isXuexitongConnected) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "重登",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium,
                                color = if (isSyncingXuexitong) {
                                    SignalBoxPalette.InkMuted.copy(alpha = 0.45f)
                                } else {
                                    SignalBoxPalette.InkSecondary
                                },
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(
                                        enabled = !isSyncingXuexitong,
                                        role = Role.Button,
                                        onClick = onLoginClick
                                    )
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                            Text(
                                text = "·",
                                style = MaterialTheme.typography.labelMedium,
                                color = SignalBoxPalette.CardBorder
                            )
                            Text(
                                text = "退出",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium,
                                color = if (isSyncingXuexitong) {
                                    SignalBoxPalette.InkMuted.copy(alpha = 0.45f)
                                } else {
                                    SignalBoxPalette.InkMuted
                                },
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(
                                        enabled = !isSyncingXuexitong,
                                        role = Role.Button,
                                        onClick = onDisconnectClick
                                    )
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }
        }

        // Right column: two stacked Bento small cards
        Column(
            modifier = Modifier
                .weight(0.85f)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Top-right small card: Today's urgency overview
            BentoCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                onClick = onUrgencyCardClick
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "今日紧迫",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = SignalBoxPalette.InkSecondary,
                        maxLines = 1,
                        softWrap = false
                    )

                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = urgentCount.toString(),
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (urgentCount > 0) {
                                MaterialTheme.colorScheme.error
                            } else {
                                SignalBoxPalette.InkPrimary
                            }
                        )
                        Text(
                            text = "项",
                            style = MaterialTheme.typography.labelMedium,
                            color = SignalBoxPalette.InkMuted,
                            modifier = Modifier.padding(bottom = 5.dp)
                        )
                    }

                    val urgencyFootnote = when {
                        activeConflictCount > 0 -> "含 $activeConflictCount 项冲突"
                        overdueCount > 0 -> "含 $overdueCount 项已逾期"
                        urgentCount > 0 -> "24h 内截止"
                        else -> "暂无紧迫项"
                    }
                    Text(
                        text = urgencyFootnote,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (activeConflictCount > 0) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (activeConflictCount > 0) {
                            MaterialTheme.colorScheme.error
                        } else {
                            SignalBoxPalette.InkMuted
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Bottom-right small card: Pending review queue
            BentoCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                onClick = onOpenPendingReview
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "待复核",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = SignalBoxPalette.InkSecondary,
                            maxLines = 1,
                            softWrap = false
                        )
                        if (totalPendingReview > 0) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.tertiaryContainer
                            ) {
                                Text(
                                    text = "待处理",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(SignalBoxPalette.StatusConnected)
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = totalPendingReview.toString(),
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (totalPendingReview > 0) {
                                MaterialTheme.colorScheme.tertiary
                            } else {
                                SignalBoxPalette.InkPrimary
                            }
                        )
                        Text(
                            text = "条",
                            style = MaterialTheme.typography.labelMedium,
                            color = SignalBoxPalette.InkMuted,
                            modifier = Modifier.padding(bottom = 5.dp)
                        )
                    }

                    val reviewFootnote = when {
                        suspectedUpdateCount > 0 && pendingMergeCount > 0 ->
                            "更新 $suspectedUpdateCount · 合并 $pendingMergeCount"
                        suspectedUpdateCount > 0 -> "疑似更新待核对"
                        pendingMergeCount > 0 -> "待合并去重"
                        else -> "已全部清空"
                    }
                    Text(
                        text = reviewFootnote,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (totalPendingReview == 0) {
                            SignalBoxPalette.StatusConnected
                        } else {
                            SignalBoxPalette.InkSecondary
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun XuexitongBrowseCard(
    isXuexitongConnected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    BentoCard(
        modifier = modifier.fillMaxWidth(),
        onClick = onClick
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = "学习通浏览",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = SignalBoxPalette.InkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (isXuexitongConnected) {
                        "已带入登录态，点此直达超星页面"
                    } else {
                        "独立入口浏览超星官方页面与非考试练习"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = SignalBoxPalette.InkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Text(
                    text = "进入",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun DualReviewShortcutStrip(
    suspectedCount: Int,
    pendingMergeCount: Int,
    onOpenSuspectedUpdates: () -> Unit,
    onOpenPendingMerges: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Surface(
            onClick = onOpenSuspectedUpdates,
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.85f),
            modifier = Modifier.weight(1f)
        ) {
            Text(
                text = "核对疑似更新 ($suspectedCount)",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
            )
        }
        Surface(
            onClick = onOpenPendingMerges,
            shape = RoundedCornerShape(14.dp),
            color = SignalBoxPalette.CardSurface,
            border = BorderStroke(1.dp, SignalBoxPalette.CardBorder),
            modifier = Modifier.weight(1f)
        ) {
            Text(
                text = "处理待合并 ($pendingMergeCount)",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = SignalBoxPalette.InkPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
            )
        }
    }
}

@Composable
private fun NeumorphicControlRow(
    onImportClick: () -> Unit,
    onQuickAddClick: () -> Unit,
    onCopyXiaoQPromptClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val iconTint = MaterialTheme.colorScheme.primary
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        NeumorphicControlButton(
            label = "导入 / 小Q",
            onClick = onImportClick,
            modifier = Modifier.weight(1f),
            icon = { ImportGlyph(tint = iconTint) }
        )
        NeumorphicControlButton(
            label = "极速添加",
            onClick = onQuickAddClick,
            modifier = Modifier.weight(1f),
            icon = { PlusGlyph(tint = iconTint) }
        )
        NeumorphicControlButton(
            label = "小Q指令",
            onClick = onCopyXiaoQPromptClick,
            modifier = Modifier.weight(1f),
            icon = { CopyPromptGlyph(tint = iconTint) }
        )
    }
}

@Composable
private fun SourceFilterStrip(
    selectedFilter: SourceFilter,
    showCompleted: Boolean,
    visibleCount: Int,
    onSelectFilter: (SourceFilter) -> Unit,
    onToggleShowCompleted: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "待办清单",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = SignalBoxPalette.InkPrimary
            )
            Text(
                text = "共 $visibleCount 项",
                style = MaterialTheme.typography.labelMedium,
                color = SignalBoxPalette.InkMuted
            )
        }

        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(SourceFilter.entries, key = { it.name }) { filter ->
                CompactFilterPill(
                    label = filter.label,
                    selected = selectedFilter == filter,
                    onClick = { onSelectFilter(filter) }
                )
            }
            item(key = "toggle-completed") {
                CompactFilterPill(
                    label = if (showCompleted) "含已完成" else "仅未完成",
                    selected = showCompleted,
                    accentWhenSelected = true,
                    onClick = onToggleShowCompleted
                )
            }
        }
    }
}

@Composable
private fun CompactFilterPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    accentWhenSelected: Boolean = false
) {
    val containerColor = when {
        selected && accentWhenSelected -> MaterialTheme.colorScheme.secondaryContainer
        selected -> SignalBoxPalette.InkPrimary
        else -> SignalBoxPalette.CardSurface.copy(alpha = 0.86f)
    }
    val contentColor = when {
        selected && accentWhenSelected -> MaterialTheme.colorScheme.onSecondaryContainer
        selected -> Color.White
        else -> SignalBoxPalette.InkSecondary
    }
    val border = if (selected) {
        null
    } else {
        BorderStroke(1.dp, SignalBoxPalette.CardBorder)
    }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        color = containerColor,
        border = border
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = contentColor,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp)
        )
    }
}

@Composable
private fun ImportGlyph(tint: Color) {
    Canvas(modifier = Modifier.size(18.dp)) {
        val stroke = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round)
        // Tray base
        drawLine(
            color = tint,
            start = Offset(size.width * 0.16f, size.height * 0.78f),
            end = Offset(size.width * 0.84f, size.height * 0.78f),
            strokeWidth = stroke.width,
            cap = StrokeCap.Round
        )
        drawLine(
            color = tint,
            start = Offset(size.width * 0.16f, size.height * 0.56f),
            end = Offset(size.width * 0.16f, size.height * 0.78f),
            strokeWidth = stroke.width,
            cap = StrokeCap.Round
        )
        drawLine(
            color = tint,
            start = Offset(size.width * 0.84f, size.height * 0.56f),
            end = Offset(size.width * 0.84f, size.height * 0.78f),
            strokeWidth = stroke.width,
            cap = StrokeCap.Round
        )
        // Down arrow
        drawLine(
            color = tint,
            start = Offset(size.width * 0.50f, size.height * 0.16f),
            end = Offset(size.width * 0.50f, size.height * 0.60f),
            strokeWidth = stroke.width,
            cap = StrokeCap.Round
        )
        drawLine(
            color = tint,
            start = Offset(size.width * 0.34f, size.height * 0.45f),
            end = Offset(size.width * 0.50f, size.height * 0.61f),
            strokeWidth = stroke.width,
            cap = StrokeCap.Round
        )
        drawLine(
            color = tint,
            start = Offset(size.width * 0.66f, size.height * 0.45f),
            end = Offset(size.width * 0.50f, size.height * 0.61f),
            strokeWidth = stroke.width,
            cap = StrokeCap.Round
        )
    }
}

@Composable
private fun PlusGlyph(tint: Color) {
    Canvas(modifier = Modifier.size(18.dp)) {
        val strokeWidth = 1.9.dp.toPx()
        drawLine(
            color = tint,
            start = Offset(size.width * 0.50f, size.height * 0.18f),
            end = Offset(size.width * 0.50f, size.height * 0.82f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round
        )
        drawLine(
            color = tint,
            start = Offset(size.width * 0.18f, size.height * 0.50f),
            end = Offset(size.width * 0.82f, size.height * 0.50f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round
        )
    }
}

@Composable
private fun CopyPromptGlyph(tint: Color) {
    Canvas(modifier = Modifier.size(18.dp)) {
        val strokeWidth = 1.6.dp.toPx()
        val corner = CornerRadius(3.dp.toPx())
        // Back sheet
        drawRoundRect(
            color = tint.copy(alpha = 0.50f),
            topLeft = Offset(size.width * 0.16f, size.height * 0.14f),
            size = Size(size.width * 0.52f, size.height * 0.58f),
            cornerRadius = corner,
            style = Stroke(width = strokeWidth)
        )
        // Front sheet
        drawRoundRect(
            color = SignalBoxPalette.CanvasBackground,
            topLeft = Offset(size.width * 0.34f, size.height * 0.28f),
            size = Size(size.width * 0.50f, size.height * 0.58f),
            cornerRadius = corner
        )
        drawRoundRect(
            color = tint,
            topLeft = Offset(size.width * 0.34f, size.height * 0.28f),
            size = Size(size.width * 0.50f, size.height * 0.58f),
            cornerRadius = corner,
            style = Stroke(width = strokeWidth)
        )
    }
}

@Composable
private fun NotificationGuardStatusStrip(
    status: NotificationGuardStatus,
    onOpenSetup: () -> Unit,
    modifier: Modifier = Modifier
) {
    BentoCard(
        modifier = modifier.fillMaxWidth(),
        cornerRadius = 20.dp,
        onClick = onOpenSetup
    ) {
        when {
            !status.listenerEnabled -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.tertiary)
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "状态栏实时监听 · 待开启",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = SignalBoxPalette.InkPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "自动抓取 QQ / 微信群作业与截断提醒，纯本地解析",
                            style = MaterialTheme.typography.bodySmall,
                            color = SignalBoxPalette.InkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = SignalBoxPalette.InkPrimary
                    ) {
                        Text(
                            text = "去开启",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                        )
                    }
                }
            }

            !status.isKeepAliveAndAlertReady -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(SignalBoxPalette.StatusConnected)
                    )
                    Text(
                        text = "状态栏监听 · 运行中 · 建议补全保活",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium,
                        color = SignalBoxPalette.InkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer
                    ) {
                        Text(
                            text = "设置",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            else -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 11.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(SignalBoxPalette.StatusConnected)
                    )
                    Text(
                        text = "状态栏监听 · 运行中",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium,
                        color = SignalBoxPalette.InkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = SignalBoxPalette.CanvasBackground
                    ) {
                        Text(
                            text = "配置",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = SignalBoxPalette.InkMuted,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AssignmentNamingEntryStrip(
    profile: AssignmentNamingProfile,
    onOpenTool: () -> Unit,
    modifier: Modifier = Modifier
) {
    val readableTemplate = formatReadableTemplate(profile.defaultTemplate)
    val summaryLine = if (profile.isConfigured) {
        val identity = listOf(profile.studentId, profile.studentName)
            .filter { it.isNotBlank() }
            .joinToString(" · ")
        "$identity · $readableTemplate"
    } else {
        "默认模板 $readableTemplate · 未配置学号"
    }

    BentoCard(
        modifier = modifier.fillMaxWidth(),
        cornerRadius = 20.dp,
        onClick = onOpenTool
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 13.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "作业规范命名",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = SignalBoxPalette.InkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = summaryLine,
                    style = MaterialTheme.typography.bodySmall,
                    color = SignalBoxPalette.InkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = SignalBoxPalette.InkPrimary
            ) {
                Text(
                    text = "打开工具",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                )
            }
        }
    }
}

private fun formatReadableTemplate(template: String): String {
    return template
        .replace("{studentId}", "学号")
        .replace("{name}", "姓名")
        .replace("{title}", "作业名")
        .replace("{course}", "课程")
        .replace("{class}", "班级")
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
