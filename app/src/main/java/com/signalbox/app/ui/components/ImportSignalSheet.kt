package com.signalbox.app.ui.components

import android.content.ClipboardManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.signalbox.app.ui.ImportPreviewMode
import com.signalbox.app.ui.ImportPreviewState
import com.signalbox.domain.model.SignalItem
import com.signalbox.domain.model.SignalSource
import com.signalbox.domain.parser.XiaoQPromptTemplates

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportSignalSheet(
    rawText: String,
    courseHint: String,
    singleImportSource: SignalSource,
    preview: ImportPreviewState,
    errorMessage: String? = null,
    isSubmitting: Boolean = false,
    onRawTextChange: (String) -> Unit,
    onCourseHintChange: (String) -> Unit,
    onSingleImportSourceChange: (SignalSource) -> Unit,
    onClearDraft: () -> Unit,
    onClipboardEmpty: () -> Unit,
    onConfirmImport: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "粘贴 / QQ「小Q」导入",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (rawText.isNotBlank()) {
                        TextButton(onClick = onClearDraft) {
                            Text("清空")
                        }
                    }
                    FilledTonalButton(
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
                        Text("读取剪贴板")
                    }
                }
            }

            OutlinedTextField(
                value = rawText,
                onValueChange = onRawTextChange,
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

            if (preview.mode != ImportPreviewMode.XIAOQ_BATCH) {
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

            HorizontalDivider()

            PreviewModeHeader(preview = preview)

            when (preview.mode) {
                ImportPreviewMode.EMPTY -> {
                    Text(
                        text = "提示：若粘贴包含“｜”的「小Q」总结文本，将自动进入批量解析；否则按单条群通知提取时间与提交要求，导入时自动执行三级去重。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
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

                ImportPreviewMode.SINGLE_TEXT -> {
                    preview.items.firstOrNull()?.let { item ->
                        ImportPreviewCard(item = item)
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("取消")
                }
                Button(
                    onClick = onConfirmImport,
                    enabled = !isSubmitting,
                    modifier = Modifier.weight(1.4f)
                ) {
                    Text(
                        when {
                            isSubmitting -> "正在导入..."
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
        ImportPreviewMode.XIAOQ_BATCH -> Triple(
            "QQ小Q 批量汇总（${preview.items.size} 条）",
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
