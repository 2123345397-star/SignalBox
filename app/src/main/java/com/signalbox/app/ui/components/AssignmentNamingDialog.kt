package com.signalbox.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.signalbox.app.data.local.AssignmentNamingProfile
import com.signalbox.app.ui.theme.SignalBoxPalette
import com.signalbox.domain.model.SignalItem
import com.signalbox.domain.model.SignalStatus
import com.signalbox.domain.service.AssignmentFileNameFormatter

private val EXTENSION_PRESETS: List<Pair<String, String>> = listOf(
    "" to "无后缀",
    "pdf" to ".pdf",
    "docx" to ".docx",
    "zip" to ".zip",
    "pptx" to ".pptx"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AssignmentNamingDialog(
    profile: AssignmentNamingProfile,
    initialSignal: SignalItem?,
    availableSignals: List<SignalItem>,
    onSaveProfile: (AssignmentNamingProfile) -> Unit,
    onCopyFileName: (String) -> Boolean,
    onDismiss: () -> Unit
) {
    val orderedSignals = remember(availableSignals) {
        val (pending, others) = availableSignals.partition { it.status == SignalStatus.PENDING }
        pending + others
    }
    val initialSignalIndex = remember(orderedSignals, initialSignal?.id) {
        orderedSignals.indexOfFirst { it.id == initialSignal?.id }.coerceAtLeast(0)
    }
    val signalRowState = rememberLazyListState(initialFirstVisibleItemIndex = initialSignalIndex)

    var selectedSignalId by remember(initialSignal?.id) { mutableStateOf(initialSignal?.id) }
    var assignmentTitle by remember(initialSignal?.id) { mutableStateOf(initialSignal?.title.orEmpty()) }
    var courseName by remember(initialSignal?.id) { mutableStateOf(initialSignal?.courseOrGroup.orEmpty()) }
    var activeNamingHint by remember(initialSignal?.id) {
        mutableStateOf(initialSignal?.submissionInfo?.namingTemplate?.takeIf { it.isNotBlank() })
    }

    var studentId by remember { mutableStateOf(profile.studentId) }
    var studentName by remember { mutableStateOf(profile.studentName) }
    var className by remember { mutableStateOf(profile.className) }
    var templateInput by remember { mutableStateOf(profile.defaultTemplate) }
    var extensionInput by remember { mutableStateOf(profile.defaultExtension) }
    var appliedFromTeacherHint by remember { mutableStateOf(false) }
    var showInlineSavedHint by remember { mutableStateOf(false) }

    val normalizedExtension = remember(extensionInput) {
        AssignmentFileNameFormatter.sanitizeExtension(extensionInput)
    }
    val previewFileName = remember(
        studentId,
        studentName,
        assignmentTitle,
        courseName,
        className,
        templateInput,
        extensionInput
    ) {
        AssignmentFileNameFormatter.format(
            studentId = studentId,
            studentName = studentName,
            assignmentTitle = assignmentTitle,
            courseName = courseName,
            className = className,
            template = templateInput.ifBlank { AssignmentFileNameFormatter.DEFAULT_TEMPLATE },
            extension = extensionInput.ifBlank { null }
        )
    }

    fun buildProfileToSave(
        includeTeacherTemplate: Boolean,
        includeExtension: Boolean
    ): AssignmentNamingProfile {
        val resolvedDefaultTemplate = if (includeTeacherTemplate || !appliedFromTeacherHint) {
            templateInput.trim().ifBlank { AssignmentFileNameFormatter.DEFAULT_TEMPLATE }
        } else {
            profile.defaultTemplate
        }
        val resolvedDefaultExtension = if (includeExtension) {
            normalizedExtension
        } else {
            profile.defaultExtension
        }
        return AssignmentNamingProfile(
            studentId = studentId.trim(),
            studentName = studentName.trim(),
            className = className.trim(),
            defaultTemplate = resolvedDefaultTemplate,
            defaultExtension = resolvedDefaultExtension
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false
        )
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = SignalBoxPalette.CanvasBackground
        ) {
            Scaffold(
                containerColor = SignalBoxPalette.CanvasBackground,
                topBar = {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = SignalBoxPalette.CanvasBackground,
                            titleContentColor = SignalBoxPalette.InkPrimary
                        ),
                        title = {
                            Text(
                                text = "作业规范命名",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        },
                        actions = {
                            TextButton(onClick = onDismiss) {
                                Text(
                                    text = "关闭",
                                    color = SignalBoxPalette.InkSecondary,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    )
                }
            ) { innerPadding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // 卡片 1：实时预览与一键复制
                    BentoCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "实时预览与一键复制",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = SignalBoxPalette.InkPrimary
                                )
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = if (previewFileName.isNotBlank()) {
                                        SignalBoxPalette.StatusConnectedSoft
                                    } else {
                                        SignalBoxPalette.CanvasBackground
                                    }
                                ) {
                                    Text(
                                        text = if (previewFileName.isNotBlank()) "已自动清洗非法字符" else "待填写",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Medium,
                                        color = if (previewFileName.isNotBlank()) {
                                            SignalBoxPalette.StatusConnected
                                        } else {
                                            SignalBoxPalette.InkMuted
                                        },
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }

                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (previewFileName.isNotBlank()) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.58f)
                                } else {
                                    SignalBoxPalette.CardMutedSurface
                                },
                                border = BorderStroke(
                                    1.dp,
                                    if (previewFileName.isNotBlank()) {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
                                    } else {
                                        SignalBoxPalette.CardBorder
                                    }
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = previewFileName.ifBlank { "请先选择或填写作业名与学号信息" },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    lineHeight = 23.sp,
                                    color = if (previewFileName.isNotBlank()) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        SignalBoxPalette.InkMuted
                                    },
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp)
                                )
                            }

                            if (studentId.isBlank() && studentName.isBlank()) {
                                Text(
                                    text = "尚未填写学号与姓名，在下方补充一次即可永久保存在本机复用",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                            }

                            Button(
                                onClick = {
                                    val editedProfile = buildProfileToSave(
                                        includeTeacherTemplate = false,
                                        includeExtension = false
                                    )
                                    if (editedProfile != profile) {
                                        onSaveProfile(editedProfile)
                                    }
                                    if (onCopyFileName(previewFileName)) {
                                        onDismiss()
                                    }
                                },
                                enabled = previewFileName.isNotBlank(),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = SignalBoxPalette.InkPrimary,
                                    contentColor = Color.White,
                                    disabledContainerColor = SignalBoxPalette.InkMuted.copy(alpha = 0.35f),
                                    disabledContentColor = Color.White
                                ),
                                contentPadding = PaddingValues(vertical = 13.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "一键复制文件名",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    // 卡片 2：当前作业与后缀
                    BentoCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "当前作业与后缀",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = SignalBoxPalette.InkPrimary
                            )

                            if (orderedSignals.isNotEmpty()) {
                                Text(
                                    text = "快速切换待办",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = SignalBoxPalette.InkSecondary
                                )
                                LazyRow(
                                    state = signalRowState,
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    items(orderedSignals, key = { it.id }) { signal ->
                                        val isSelected = selectedSignalId == signal.id
                                        val isDone = signal.status != SignalStatus.PENDING
                                        NamingSelectablePill(
                                            label = if (isDone) "${signal.title} (已完成)" else signal.title,
                                            selected = isSelected,
                                            onClick = {
                                                selectedSignalId = signal.id
                                                assignmentTitle = signal.title
                                                courseName = signal.courseOrGroup
                                                activeNamingHint = signal.submissionInfo.namingTemplate
                                                    ?.takeIf { it.isNotBlank() }
                                                if (appliedFromTeacherHint) {
                                                    templateInput = profile.defaultTemplate
                                                    appliedFromTeacherHint = false
                                                }
                                            },
                                            modifier = Modifier.widthIn(max = 196.dp)
                                        )
                                    }
                                }
                            }

                            OutlinedTextField(
                                value = assignmentTitle,
                                onValueChange = { assignmentTitle = it },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                label = { Text("作业名 / 实验名") },
                                placeholder = { Text("如：数据结构实验三") }
                            )

                            OutlinedTextField(
                                value = courseName,
                                onValueChange = { courseName = it },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                label = { Text("课程名（可选）") },
                                placeholder = { Text("如：数据结构") }
                            )

                            activeNamingHint?.takeIf { it.isNotBlank() }?.let { hint ->
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.88f),
                                    border = BorderStroke(
                                        1.dp,
                                        MaterialTheme.colorScheme.tertiary.copy(alpha = 0.28f)
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "检测到老师命名要求：$hint",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                                            modifier = Modifier.weight(1f)
                                        )
                                        TextButton(
                                            onClick = {
                                                templateInput = AssignmentFileNameFormatter.resolveTemplate(
                                                    signalNamingHint = hint,
                                                    userDefaultTemplate = templateInput
                                                )
                                                appliedFromTeacherHint = true
                                            },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                        ) {
                                            Text(
                                                text = "套用此规则",
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        }
                                    }
                                }
                            }

                            Text(
                                text = "常用后缀",
                                style = MaterialTheme.typography.labelMedium,
                                color = SignalBoxPalette.InkSecondary
                            )
                            LazyRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(EXTENSION_PRESETS, key = { it.first }) { (extValue, extLabel) ->
                                    NamingSelectablePill(
                                        label = extLabel,
                                        selected = normalizedExtension.equals(extValue, ignoreCase = true),
                                        onClick = {
                                            extensionInput = extValue
                                            showInlineSavedHint = false
                                        }
                                    )
                                }
                            }

                            OutlinedTextField(
                                value = extensionInput,
                                onValueChange = {
                                    extensionInput = it.take(16)
                                    showInlineSavedHint = false
                                },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                label = { Text("自定义后缀") },
                                placeholder = { Text("如：pdf、docx、zip（留空表示无后缀）") }
                            )
                        }
                    }

                    // 卡片 3：个人学号与默认模板
                    BentoCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "个人学号与默认模板",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = SignalBoxPalette.InkPrimary
                            )
                            Text(
                                text = "全部配置纯本地存储，不联网上传，填写一次后续作业自动套用。",
                                style = MaterialTheme.typography.bodySmall,
                                color = SignalBoxPalette.InkSecondary
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedTextField(
                                    value = studentId,
                                    onValueChange = {
                                        studentId = it
                                        showInlineSavedHint = false
                                    },
                                    modifier = Modifier.weight(1f),
                                    singleLine = true,
                                    label = { Text("学号") },
                                    placeholder = { Text("20240101") }
                                )
                                OutlinedTextField(
                                    value = studentName,
                                    onValueChange = {
                                        studentName = it
                                        showInlineSavedHint = false
                                    },
                                    modifier = Modifier.weight(1f),
                                    singleLine = true,
                                    label = { Text("姓名") },
                                    placeholder = { Text("张三") }
                                )
                            }

                            OutlinedTextField(
                                value = className,
                                onValueChange = {
                                    className = it
                                    showInlineSavedHint = false
                                },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                label = { Text("班级（可选）") },
                                placeholder = { Text("如：计科2401") }
                            )

                            Text(
                                text = "预设模板",
                                style = MaterialTheme.typography.labelMedium,
                                color = SignalBoxPalette.InkSecondary
                            )
                            LazyRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(
                                    AssignmentFileNameFormatter.PRESET_TEMPLATES,
                                    key = { it.template }
                                ) { preset ->
                                    NamingSelectablePill(
                                        label = preset.label,
                                        selected = templateInput.trim() == preset.template,
                                        onClick = {
                                            templateInput = preset.template
                                            appliedFromTeacherHint = false
                                            showInlineSavedHint = false
                                        }
                                    )
                                }
                            }

                            OutlinedTextField(
                                value = templateInput,
                                onValueChange = {
                                    templateInput = it
                                    appliedFromTeacherHint = false
                                    showInlineSavedHint = false
                                },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                label = { Text("自定义模板") },
                                placeholder = { Text(AssignmentFileNameFormatter.DEFAULT_TEMPLATE) },
                                supportingText = {
                                    Text("支持占位符：{学号} / {姓名} / {班级} / {课程} / {作业名}")
                                }
                            )

                            OutlinedButton(
                                onClick = {
                                    onSaveProfile(
                                        buildProfileToSave(
                                            includeTeacherTemplate = true,
                                            includeExtension = true
                                        )
                                    )
                                    appliedFromTeacherHint = false
                                    showInlineSavedHint = true
                                },
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, SignalBoxPalette.CardBorder),
                                contentPadding = PaddingValues(vertical = 11.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "仅保存默认配置",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = SignalBoxPalette.InkPrimary
                                )
                            }

                            if (showInlineSavedHint) {
                                Text(
                                    text = "已保存学号与默认模板到本机",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = SignalBoxPalette.StatusConnected
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }
}

@Composable
private fun NamingSelectablePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        color = if (selected) SignalBoxPalette.InkPrimary else SignalBoxPalette.CardMutedSurface,
        border = if (selected) null else BorderStroke(1.dp, SignalBoxPalette.CardBorder),
        modifier = modifier
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) Color.White else SignalBoxPalette.InkSecondary,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
        )
    }
}
