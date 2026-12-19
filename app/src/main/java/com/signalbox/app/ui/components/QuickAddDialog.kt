package com.signalbox.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.signalbox.domain.model.SignalType
import com.signalbox.domain.parser.ParsedDeadline
import java.time.format.DateTimeFormatter

private val quickAddPreviewFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

@Composable
fun QuickAddDialog(
    isSubmitting: Boolean = false,
    errorMessage: String? = null,
    onClearError: () -> Unit = {},
    parseDeadline: (String) -> ParsedDeadline?,
    onConfirm: (
        title: String,
        courseOrGroup: String,
        type: SignalType,
        deadlineInput: String,
        submissionMethod: String,
        namingTemplate: String,
        note: String
    ) -> Unit,
    onDismiss: () -> Unit
) {
    var title by remember { mutableStateOf("") }
    var courseOrGroup by remember { mutableStateOf("") }
    var selectedType by remember { mutableStateOf(SignalType.PERSONAL_TODO) }
    var deadlineInput by remember { mutableStateOf("") }
    var submissionMethod by remember { mutableStateOf("") }
    var namingTemplate by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }

    val displayError = localError ?: errorMessage
    val parsedDeadline = remember(deadlineInput) { parseDeadline(deadlineInput) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "手动极速添加（自建）",
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = {
                        title = it
                        if (localError != null) localError = null
                        onClearError()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    isError = !displayError.isNullOrBlank() && title.isBlank(),
                    label = { Text("待办标题 *") },
                    placeholder = { Text("如：数据结构实验四报告") }
                )

                if (!displayError.isNullOrBlank()) {
                    Text(
                        text = displayError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                OutlinedTextField(
                    value = courseOrGroup,
                    onValueChange = { courseOrGroup = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("课程 / 群名（选填）") },
                    placeholder = { Text("如：数据结构 / 个人") }
                )

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "事项类型",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(SignalType.entries) { type ->
                            FilterChip(
                                selected = selectedType == type,
                                onClick = { selectedType = type },
                                label = { Text(type.displayName) }
                            )
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedTextField(
                        value = deadlineInput,
                        onValueChange = { deadlineInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("截止时间（支持自然语言）") },
                        placeholder = { Text("如：明天23:59 / 本周五下午5点半 / 12月25日") }
                    )
                    val previewText = when {
                        deadlineInput.isBlank() -> "未填写截止时间（将归入“待补时间”）"
                        parsedDeadline != null -> {
                            val defaultHint = if (parsedDeadline.isDateOnlyDefaulted) "（默认补全时刻）" else ""
                            "识别结果：${parsedDeadline.dateTime.format(quickAddPreviewFormatter)}$defaultHint"
                        }
                        else -> "暂未识别出具体日期，将保留原文并归入“待补时间”"
                    }
                    val previewColor = when {
                        parsedDeadline != null -> MaterialTheme.colorScheme.secondary
                        deadlineInput.isNotBlank() -> MaterialTheme.colorScheme.tertiary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Text(
                        text = previewText,
                        style = MaterialTheme.typography.labelSmall,
                        color = previewColor
                    )
                }

                OutlinedTextField(
                    value = submissionMethod,
                    onValueChange = { submissionMethod = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("提交方式（选填）") },
                    placeholder = { Text("如：学习通 / 发邮箱 / 纸质提交") }
                )

                OutlinedTextField(
                    value = namingTemplate,
                    onValueChange = { namingTemplate = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("命名要求（选填）") },
                    placeholder = { Text("如：学号-姓名-实验四") }
                )

                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    maxLines = 4,
                    label = { Text("备注（选填）") },
                    placeholder = { Text("补充提交要求、地点或注意事项") }
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (title.isBlank()) {
                        localError = "请先填写待办标题"
                    } else {
                        localError = null
                        onConfirm(
                            title,
                            courseOrGroup,
                            selectedType,
                            deadlineInput,
                            submissionMethod,
                            namingTemplate,
                            note
                        )
                    }
                },
                enabled = !isSubmitting
            ) {
                Text(if (isSubmitting) "添加中..." else "添加待办")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}
