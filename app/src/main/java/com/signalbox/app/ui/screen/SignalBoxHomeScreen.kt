package com.signalbox.app.ui.screen

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.signalbox.app.ui.SignalBoxViewModel
import com.signalbox.app.ui.SourceFilter
import com.signalbox.app.ui.components.ImportSignalSheet
import com.signalbox.app.ui.components.PendingMergeSheet
import com.signalbox.app.ui.components.QuickAddDialog
import com.signalbox.app.ui.components.SignalCard
import com.signalbox.app.ui.components.SuspectedUpdateDialog
import com.signalbox.domain.parser.XiaoQPromptTemplates

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SignalBoxHomeScreen(
    viewModel: SignalBoxViewModel
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    var showImportSheet by remember { mutableStateOf(false) }
    var showQuickAddDialog by remember { mutableStateOf(false) }
    var showSuspectedUpdateDialog by remember { mutableStateOf(false) }
    var showPendingMergeSheet by remember { mutableStateOf(false) }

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

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "信标箱 · SignalBox",
                        fontWeight = FontWeight.SemiBold
                    )
                },
                actions = {
                    TextButton(
                        onClick = {
                            val clipboard = context.getSystemService(ClipboardManager::class.java)
                            clipboard?.setPrimaryClip(
                                ClipData.newPlainText(
                                    "小Q总结指令",
                                    XiaoQPromptTemplates.DEFAULT_3_DAY_PROMPT
                                )
                            )
                            viewModel.showFeedback("已复制小Q近3天总结指令，去 QQ 群粘贴即可")
                        }
                    ) {
                        Text("复制小Q指令")
                    }

                    BadgedBox(
                        badge = {
                            if (uiState.totalPendingReviewCount > 0) {
                                Badge {
                                    Text(uiState.totalPendingReviewCount.toString())
                                }
                            }
                        },
                        modifier = Modifier.padding(end = 10.dp)
                    ) {
                        TextButton(
                            onClick = {
                                when {
                                    uiState.suspectedUpdates.isNotEmpty() -> showSuspectedUpdateDialog = true
                                    uiState.pendingConfirms.isNotEmpty() -> showPendingMergeSheet = true
                                    else -> viewModel.showFeedback("当前没有待合并或疑似更新项")
                                }
                            }
                        ) {
                            Text("待处理")
                        }
                    }
                }
            )
        },
        bottomBar = {
            Surface(
                tonalElevation = 4.dp,
                shadowElevation = 6.dp
            ) {
                Column(modifier = Modifier.navigationBarsPadding()) {
                    HorizontalDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = {
                                viewModel.clearImportError()
                                showImportSheet = true
                            },
                            modifier = Modifier.weight(1.25f)
                        ) {
                            Text("粘贴 / 小Q 导入")
                        }
                        FilledTonalButton(
                            onClick = {
                                viewModel.clearQuickAddError()
                                showQuickAddDialog = true
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("＋ 手动添加")
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(SourceFilter.entries) { filter ->
                    FilterChip(
                        selected = uiState.selectedFilter == filter,
                        onClick = { viewModel.selectSourceFilter(filter) },
                        label = { Text(filter.label) }
                    )
                }
                item(key = "toggle-completed") {
                    FilterChip(
                        selected = uiState.showCompleted,
                        onClick = { viewModel.toggleShowCompleted() },
                        label = {
                            Text(if (uiState.showCompleted) "含已完成" else "仅未完成")
                        }
                    )
                }
            }

            if (uiState.suspectedUpdates.isNotEmpty() || uiState.pendingConfirms.isNotEmpty()) {
                PendingReviewBanner(
                    suspectedCount = uiState.suspectedUpdates.size,
                    pendingMergeCount = uiState.pendingConfirms.size,
                    onOpenSuspectedUpdates = { showSuspectedUpdateDialog = true },
                    onOpenPendingMerges = { showPendingMergeSheet = true },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }

            if (uiState.visibleSignals.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "当前筛选下暂无待办",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "点击下方「粘贴 / 小Q 导入」或「手动添加」快速录入 DDL",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 6.dp,
                        bottom = 20.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(uiState.visibleSignals, key = { it.id }) { item ->
                        SignalCard(
                            item = item,
                            now = uiState.currentNow,
                            hasConflict = item.id in uiState.conflictIds,
                            conflictDescription = uiState.conflictDescriptions[item.id],
                            onToggleComplete = { viewModel.toggleSignalCompleted(item.id) },
                            onDelete = { viewModel.deleteSignal(item.id) },
                            onFixTruncation = {
                                viewModel.clearImportError()
                                viewModel.updateImportCourseHint(item.courseOrGroup)
                                showImportSheet = true
                            }
                        )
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
            onRawTextChange = viewModel::updateImportRawText,
            onCourseHintChange = viewModel::updateImportCourseHint,
            onSingleImportSourceChange = viewModel::updateSingleImportSource,
            onClearDraft = viewModel::clearImportDraft,
            onClipboardEmpty = { viewModel.setImportError("剪贴板为空，请先复制群通知或小Q总结") },
            onConfirmImport = {
                viewModel.confirmImport { summary ->
                    showImportSheet = false
                    when {
                        summary.suspectedUpdateCount > 0 -> showSuspectedUpdateDialog = true
                        summary.pendingConfirmCount > 0 -> showPendingMergeSheet = true
                    }
                }
            },
            onDismiss = {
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
}

@Composable
private fun PendingReviewBanner(
    suspectedCount: Int,
    pendingMergeCount: Int,
    onOpenSuspectedUpdates: () -> Unit,
    onOpenPendingMerges: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val summaryParts = buildList {
                if (suspectedCount > 0) add("疑似更新 $suspectedCount 条")
                if (pendingMergeCount > 0) add("待合并确认 $pendingMergeCount 条")
            }
            Text(
                text = "待处理去重提醒：${summaryParts.joinToString(" · ")}",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onTertiaryContainer
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (suspectedCount > 0) {
                    Button(onClick = onOpenSuspectedUpdates) {
                        Text("核对疑似更新 ($suspectedCount)")
                    }
                }
                if (pendingMergeCount > 0) {
                    FilledTonalButton(onClick = onOpenPendingMerges) {
                        Text("处理待合并 ($pendingMergeCount)")
                    }
                }
            }
        }
    }
}
