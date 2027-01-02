package com.signalbox.app.ui.components

import android.content.ClipboardManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.signalbox.app.data.study.StudyAssistantClient
import com.signalbox.app.ui.ImportPreviewMode
import com.signalbox.app.ui.ImportPreviewState
import com.signalbox.app.util.LocalImportMediaHelper
import com.signalbox.domain.model.SignalItem
import com.signalbox.domain.model.SignalSource
import com.signalbox.domain.parser.XiaoQPromptTemplates
import java.time.LocalDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportSignalSheet(
    rawText: String,
    courseHint: String,
    singleImportSource: SignalSource,
    preview: ImportPreviewState,
    errorMessage: String? = null,
    isSubmitting: Boolean = false,
    isParsingPreview: Boolean = false,
    isLargeImportActive: Boolean = false,
    largeImportCharCount: Int = 0,
    isExternalOcrRunning: Boolean = false,
    studyAssistantClient: StudyAssistantClient? = null,
    onAiOrganizedPreview: (List<SignalItem>) -> Unit = {},
    onRawTextChange: (String) -> Unit,
    onCourseHintChange: (String) -> Unit,
    onSingleImportSourceChange: (SignalSource) -> Unit,
    onClearDraft: () -> Unit,
    onClipboardEmpty: () -> Unit,
    onImportError: (String) -> Unit = {},
    onConfirmImport: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var isLocalProcessing by remember { mutableStateOf(false) }
    var isAiOrganizing by remember { mutableStateOf(false) }
    var localTaskJob by remember { mutableStateOf<Job?>(null) }
    var localTaskToken by remember { mutableStateOf(0L) }
    val isBusy = isSubmitting || isLocalProcessing || isAiOrganizing || isExternalOcrRunning

    fun cancelLocalTasks() {
        localTaskToken++
        localTaskJob?.cancel()
        localTaskJob = null
        isLocalProcessing = false
        isAiOrganizing = false
    }

    val txtPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val token = ++localTaskToken
        localTaskJob?.cancel()
        isLocalProcessing = true
        localTaskJob = scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { LocalImportMediaHelper.readTextFromUri(context.applicationContext, uri) }
            }
            if (localTaskToken != token) return@launch
            isLocalProcessing = false
            result.onSuccess { content ->
                if (content.isBlank()) {
                    onImportError("所选 TXT 文件内容为空")
                } else {
                    onRawTextChange(content)
                }
            }.onFailure { err ->
                onImportError(err.message ?: "TXT 文件读取失败")
            }
        }
    }

    val imageOcrLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val token = ++localTaskToken
        localTaskJob?.cancel()
        isLocalProcessing = true
        localTaskJob = scope.launch {
            val result = LocalImportMediaHelper.recognizeChineseTextFromUriSuspend(context.applicationContext, uri)
            if (localTaskToken != token) return@launch
            isLocalProcessing = false
            result.onSuccess { recognized ->
                onRawTextChange(recognized)
            }.onFailure { err ->
                onImportError(err.message ?: "离线识别失败，请重试")
            }
        }
    }

    ModalBottomSheet(
        modifier = Modifier.expandFromTap(sheet = true).elasticHandle(sheetState),
        onDismissRequest = {
            cancelLocalTasks()
            onDismiss()
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "导入待办",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (rawText.isNotBlank() || isLargeImportActive) {
                            TextButton(
                                onClick = {
                                    cancelLocalTasks()
                                    onClearDraft()
                                },
                                enabled = !isBusy
                            ) {
                                Text("清空")
                            }
                        }
                        FilledTonalButton(
                            enabled = !isBusy,
                            onClick = {
                                val clipboard = context.getSystemService(ClipboardManager::class.java)
                                val clipText = clipboard?.primaryClip
                                    ?.takeIf { it.itemCount > 0 }
                                    ?.getItemAt(0)
                                    ?.coerceToText(context)
                                    ?.toString()
                                    ?.trim()
                                if (clipText.isNullOrBlank()) {
                                    onClipboardEmpty()
                                } else {
                                    onRawTextChange(clipText)
                                }
                            }
                        ) {
                            Text("粘贴")
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            runCatching { txtPickerLauncher.launch(arrayOf("text/plain", "text/*")) }
                                .onFailure { onImportError("当前设备未找到可用的文件管理器应用") }
                        },
                        enabled = !isBusy,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("QQ 文本")
                    }
                    OutlinedButton(
                        onClick = {
                            runCatching { imageOcrLauncher.launch("image/*") }
                                .onFailure { onImportError("当前设备未找到可用的相册或图片选择应用") }
                        },
                        enabled = !isBusy,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (isLocalProcessing || isExternalOcrRunning) "本地识别中..." else "识别截图")
                    }
                }

                if (isLargeImportActive) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "已载入大体积文本（共 $largeImportCharCount 字），下方仅展示前 2,000 字预览；点击确认导入将解析完整原文。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }

                OutlinedTextField(
                    value = rawText,
                    onValueChange = onRawTextChange,
                    readOnly = isLargeImportActive,
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 4,
                    maxLines = 7,
                    isError = !errorMessage.isNullOrBlank(),
                    label = { Text("粘贴群通知或 QQ「小Q」汇总结果") },
                    placeholder = {
                        Text("支持多行：${XiaoQPromptTemplates.PROTOCOL_HEADER}\n或直接粘贴 QQ / 微信群原文通知")
                    }
                )

                if (!errorMessage.isNullOrBlank()) {
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                if (preview.mode != ImportPreviewMode.XIAOQ_BATCH && preview.mode != ImportPreviewMode.QQ_TXT_BATCH) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "单条来源",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FilterChip(
                            selected = singleImportSource == SignalSource.QQ,
                            onClick = { onSingleImportSourceChange(SignalSource.QQ) },
                            label = { Text("QQ") }
                        )
                        FilterChip(
                            selected = singleImportSource == SignalSource.WECHAT,
                            onClick = { onSingleImportSourceChange(SignalSource.WECHAT) },
                            label = { Text("微信") }
                        )
                    }
                }

                OutlinedTextField(
                    value = courseHint,
                    onValueChange = onCourseHintChange,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("课程 / 群名提示（选填）") },
                    placeholder = { Text("如：数据结构 / 2026秋操作系统通知群") }
                )

                if (studyAssistantClient != null) {
                    FilledTonalButton(
                        onClick = {
                            val content = rawText.trim()
                            if (content.length < 4) {
                                onImportError("请先粘贴小Q汇总或群通知文本，再点 AI 智能整理")
                                return@FilledTonalButton
                            }
                            val token = ++localTaskToken
                            localTaskJob?.cancel()
                            isAiOrganizing = true
                            onImportError("")
                            localTaskJob = scope.launch {
                                val inferredSource = when {
                                    content.contains("｜") || content.contains("小Q") -> SignalSource.QQ_XIAOQ
                                    singleImportSource == SignalSource.WECHAT -> SignalSource.WECHAT
                                    else -> SignalSource.QQ
                                }
                                val result = studyAssistantClient.parseTodos(
                                    rawText = content,
                                    courseHint = courseHint,
                                    source = inferredSource,
                                    referenceTime = LocalDateTime.now()
                                )
                                if (localTaskToken != token) return@launch
                                isAiOrganizing = false
                                result.onSuccess { organized ->
                                    onAiOrganizedPreview(organized)
                                }.onFailure { err ->
                                    onImportError(err.localizedMessage ?: "AI 整理失败，可直接用本地预览导入")
                                }
                            }
                        },
                        enabled = !isBusy && rawText.trim().length >= 4,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (isAiOrganizing) "AI 极速整理中…" else "使用 AI 联网整理")
                    }
                    Text(
                        "联网整理会通过 HTTP 发送通知文本和课程提示，请先移除敏感信息。直接导入使用本地解析。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                HorizontalDivider()

                PreviewModeHeader(preview = preview)
                if (isParsingPreview) {
                    Text(
                        text = "正在后台解析预览...",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                when (preview.mode) {
                    ImportPreviewMode.EMPTY -> {
                        Text(
                            text = "粘贴文字或选择文件后，先在这里核对待办。确认导入时会自动去重。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    ImportPreviewMode.AI_ORGANIZED -> {
                        if (preview.items.isEmpty()) {
                            Text(
                                text = "AI 未在当前文本中识别出明确的待办事项。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        } else {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 220.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(preview.items, key = { it.id }) { item ->
                                    ImportPreviewCard(item = item)
                                }
                            }
                        }
                    }

                    ImportPreviewMode.XIAOQ_BATCH -> {
                        if (preview.items.isEmpty()) {
                            Text(
                                text = "已检测到小Q表头格式，请继续粘贴具体事项行。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        } else {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 220.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(preview.items, key = { it.id }) { item ->
                                    ImportPreviewCard(item = item)
                                }
                            }
                        }
                    }

                    ImportPreviewMode.QQ_TXT_BATCH -> {
                        if (preview.items.isEmpty()) {
                            Text(
                                text = "已识别 QQ 导出记录，但未在其中发现含作业/截止/考试/@全体的待办消息。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        } else {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 220.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(preview.items, key = { it.id }) { item ->
                                    ImportPreviewCard(item = item)
                                }
                            }
                        }
                    }

                    ImportPreviewMode.SINGLE_TEXT -> {
                        preview.items.firstOrNull()?.let { item ->
                            ImportPreviewCard(item = item)
                        }
                    }
                }

            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        cancelLocalTasks()
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("取消")
                }
                SpringButton(
                    onClick = onConfirmImport,
                    enabled = !isBusy && !isParsingPreview,
                    modifier = Modifier.weight(1.4f)
                ) {
                    Text(
                        when {
                            isSubmitting -> "正在导入..."
                            isParsingPreview -> "解析中..."
                            preview.items.isNotEmpty() -> "确认导入 (${preview.items.size} 条)"
                            else -> "确认导入"
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun PreviewModeHeader(preview: ImportPreviewState) {
    val (badgeText, containerColor, contentColor) = when (preview.mode) {
        ImportPreviewMode.EMPTY -> Triple(
            "等待粘贴内容",
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant
        )
        ImportPreviewMode.AI_ORGANIZED -> Triple(
            "AI 智能整理（${preview.items.size} 条）",
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer
        )
        ImportPreviewMode.XIAOQ_BATCH -> Triple(
            "QQ小Q 批量汇总（${preview.items.size} 条）",
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer
        )
        ImportPreviewMode.QQ_TXT_BATCH -> Triple(
            "QQ TXT 批量提取（${preview.items.size} 条）",
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer
        )
        ImportPreviewMode.SINGLE_TEXT -> Triple(
            "单条群通知预览",
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer
        )
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "实时解析预览",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Medium
        )
        Surface(
            shape = RoundedCornerShape(6.dp),
            color = containerColor
        ) {
            Text(
                text = badgeText,
                style = MaterialTheme.typography.labelMedium,
                color = contentColor,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
private fun ImportPreviewCard(item: SignalItem) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp)
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = item.courseOrGroup.ifBlank { item.type.displayName },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = item.primarySource.displayName,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = item.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "截止：${formatSignalDeadline(item)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (!item.submissionInfo.isEmpty) {
                val submissionDesc = buildList {
                    item.submissionInfo.method?.let { add("方式:$it") }
                    item.submissionInfo.target?.let { add("目标:$it") }
                    item.submissionInfo.namingTemplate?.let { add("命名:$it") }
                }.joinToString(" · ")
                Text(
                    text = submissionDesc,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
