package com.signalbox.app.ui.components

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.signalbox.app.reminder.ReminderScheduler
import com.signalbox.app.ui.theme.SignalBoxPalette
import com.signalbox.domain.model.CustomReminderPoint
import com.signalbox.domain.model.ReminderIntensity
import com.signalbox.domain.model.SignalItem
import com.signalbox.domain.parser.ChineseDateTimeParser
import com.signalbox.domain.service.UrgencyAndConflictCalculator
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

private val PRESET_OFFSETS_ROW_1 = listOf(72, 48, 24, 12)
private val PRESET_OFFSETS_ROW_2 = listOf(6, 2, 1)
private val ALL_PRESET_OFFSETS = (PRESET_OFFSETS_ROW_1 + PRESET_OFFSETS_ROW_2).toSet()
private val customPointFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReminderConfigDialog(
    item: SignalItem,
    isSaving: Boolean = false,
    onSave: (offsetsHours: List<Int>, customPoints: List<CustomReminderPoint>) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var canScheduleExact by remember {
        mutableStateOf(ReminderScheduler.canScheduleExactAlarms(context))
    }
    var selectedOffsets by remember(item.id) {
        mutableStateOf(item.reminderOffsetsHours.filter { it > 0 }.distinct().sortedDescending())
    }
    var customOffsetInput by remember(item.id) { mutableStateOf("") }
    var customOffsetError by remember(item.id) { mutableStateOf<String?>(null) }

    var customPoints by remember(item.id) {
        mutableStateOf(item.customReminderPoints.sortedBy { it.triggerAt })
    }
    var customTimeInput by remember(item.id) { mutableStateOf("") }
    var selectedIntensity by remember(item.id) { mutableStateOf<ReminderIntensity?>(null) }
    var customTimeError by remember(item.id) { mutableStateOf<String?>(null) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                canScheduleExact = ReminderScheduler.canScheduleExactAlarms(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val parsedCustomTime = remember(customTimeInput) {
        if (customTimeInput.isBlank()) {
            null
        } else {
            ChineseDateTimeParser.parse(customTimeInput, LocalDateTime.now())
        }
    }

    val previewPlan = remember(item, selectedOffsets, customPoints) {
        val previewItem = item.copy(
            reminderOffsetsHours = selectedOffsets,
            customReminderPoints = customPoints
        )
        UrgencyAndConflictCalculator.buildEscalatingReminderPlan(previewItem, LocalDateTime.now())
    }
    val gentleCount = remember(previewPlan) {
        previewPlan.count { it.intensity == ReminderIntensity.GENTLE }
    }
    val strongCount = remember(previewPlan) {
        previewPlan.count { it.intensity == ReminderIntensity.STRONG_ALARM }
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
                                text = "自定义提醒方案",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        },
                        actions = {
                            TextButton(onClick = onDismiss, enabled = !isSaving) {
                                Text(
                                    text = "取消",
                                    color = SignalBoxPalette.InkSecondary,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    )
                },
                bottomBar = {
                    Surface(
                        color = SignalBoxPalette.CardSurface,
                        shadowElevation = 8.dp,
                        border = BorderStroke(1.dp, SignalBoxPalette.CardBorder)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val summaryText = when {
                                selectedOffsets.isEmpty() && customPoints.isEmpty() ->
                                    "当前未选择提醒节点，保存后该待办将静音"
                                previewPlan.isEmpty() ->
                                    "当前配置无未来可触发节点（截止已过或节点均在过去）"
                                else ->
                                    "预计触发 ${previewPlan.size} 次：温和弹窗 $gentleCount 次 · 强提醒闹铃 $strongCount 次"
                            }
                            Text(
                                text = summaryText,
                                style = MaterialTheme.typography.labelMedium,
                                color = SignalBoxPalette.InkSecondary
                            )
                            Button(
                                onClick = { onSave(selectedOffsets, customPoints) },
                                enabled = !isSaving,
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = SignalBoxPalette.InkPrimary,
                                    contentColor = Color.White
                                ),
                                contentPadding = PaddingValues(vertical = 13.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = if (isSaving) "保存中..." else "保存提醒方案",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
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
                    // 任务概览 + 精准闹钟状态条
                    BentoCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = SignalBoxPalette.InkPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            val groupPrefix = item.courseOrGroup.ifBlank { item.type.displayName }
                            Text(
                                text = "$groupPrefix · 截止：${formatSignalDeadline(item)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = SignalBoxPalette.InkSecondary
                            )

                            val needsExactAlarmAuth = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !canScheduleExact
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (needsExactAlarmAuth) {
                                    MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.85f)
                                } else {
                                    SignalBoxPalette.StatusConnectedSoft
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    if (needsExactAlarmAuth) {
                                                        MaterialTheme.colorScheme.tertiary
                                                    } else {
                                                        SignalBoxPalette.StatusConnected
                                                    }
                                                )
                                        )
                                        Text(
                                            text = if (needsExactAlarmAuth) {
                                                "未授精准闹钟权限，提醒可能延迟数分钟"
                                            } else {
                                                "精准闹钟权限已就绪，将按点触发提醒"
                                            },
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (needsExactAlarmAuth) {
                                                MaterialTheme.colorScheme.onTertiaryContainer
                                            } else {
                                                SignalBoxPalette.StatusConnected
                                            }
                                        )
                                    }

                                    if (needsExactAlarmAuth) {
                                        TextButton(
                                            onClick = {
                                                ReminderScheduler.openExactAlarmSettings(context)
                                            },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                        ) {
                                            Text(
                                                text = "去开启精准闹钟",
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 区块 1：截止前 N 小时提醒
                    BentoCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "区块 1 · 截止前 N 小时提醒",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = SignalBoxPalette.InkPrimary
                                )
                                if (selectedOffsets.isNotEmpty()) {
                                    TextButton(
                                        onClick = { selectedOffsets = emptyList() },
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                                    ) {
                                        Text(
                                            text = "清空",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = SignalBoxPalette.InkMuted
                                        )
                                    }
                                }
                            }

                            Text(
                                text = "大于 6 小时为温和弹窗（点进 App 确认），6 小时以内自动升级强提醒闹铃（铃声 + 震动 + 全屏大字）。",
                                style = MaterialTheme.typography.bodySmall,
                                lineHeight = 18.sp,
                                color = SignalBoxPalette.InkSecondary
                            )

                            if (item.deadline == null) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = SignalBoxPalette.CardMutedSurface,
                                    border = BorderStroke(1.dp, SignalBoxPalette.CardBorder),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "当前待办尚无截止时间，补充截止时间后将按此处提前小时生效；您也可以直接在下方指定具体日期时间。",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SignalBoxPalette.InkMuted,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                                    )
                                }
                            }

                            OffsetPresetRow(
                                hoursList = PRESET_OFFSETS_ROW_1,
                                selectedOffsets = selectedOffsets,
                                onToggle = { hours ->
                                    selectedOffsets = toggleOffset(selectedOffsets, hours)
                                }
                            )
                            OffsetPresetRow(
                                hoursList = PRESET_OFFSETS_ROW_2,
                                selectedOffsets = selectedOffsets,
                                onToggle = { hours ->
                                    selectedOffsets = toggleOffset(selectedOffsets, hours)
                                }
                            )

                            val extraCustomOffsets = selectedOffsets.filter { it !in ALL_PRESET_OFFSETS }
                            if (extraCustomOffsets.isNotEmpty()) {
                                LazyRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    items(extraCustomOffsets, key = { it }) { hours ->
                                        OffsetPill(
                                            hours = hours,
                                            selected = true,
                                            showRemoveHint = true,
                                            onClick = {
                                                selectedOffsets = toggleOffset(selectedOffsets, hours)
                                            }
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = customOffsetInput,
                                    onValueChange = { raw ->
                                        customOffsetInput = raw.filter { it.isDigit() }.take(3)
                                        customOffsetError = null
                                    },
                                    modifier = Modifier.weight(1f),
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    label = { Text("自定义提前小时") },
                                    placeholder = { Text("如：36 或 4") },
                                    isError = customOffsetError != null
                                )
                                Button(
                                    onClick = {
                                        val parsed = customOffsetInput.trim().toIntOrNull()
                                        if (parsed == null || parsed !in 1..720) {
                                            customOffsetError = "请输入 1~720 之间的正整数小时"
                                        } else {
                                            selectedOffsets = (selectedOffsets + parsed)
                                                .distinct()
                                                .sortedDescending()
                                            customOffsetInput = ""
                                            customOffsetError = null
                                        }
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary
                                    ),
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
                                ) {
                                    Text(
                                        text = "添加",
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }

                            customOffsetError?.let { errorMsg ->
                                Text(
                                    text = errorMsg,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }

                    // 区块 2：指定具体日期时间提醒
                    BentoCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "区块 2 · 指定具体日期时间提醒",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = SignalBoxPalette.InkPrimary
                            )

                            Text(
                                text = "支持自然语言或标准日期时间，即使待办暂无截止时间也可精准按时提醒。",
                                style = MaterialTheme.typography.bodySmall,
                                lineHeight = 18.sp,
                                color = SignalBoxPalette.InkSecondary
                            )

                            OutlinedTextField(
                                value = customTimeInput,
                                onValueChange = {
                                    customTimeInput = it
                                    customTimeError = null
                                },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                label = { Text("具体提醒时间") },
                                placeholder = { Text("如：明天 20:00 / 2026-12-22 18:30") },
                                isError = customTimeError != null
                            )

                            val now = LocalDateTime.now()
                            val previewText = when {
                                customTimeInput.isBlank() -> "输入后将实时预览解析后的日期时间"
                                parsedCustomTime != null -> {
                                    val formatted = parsedCustomTime.dateTime.format(customPointFormatter)
                                    val pastNote = if (!parsedCustomTime.dateTime.isAfter(now)) {
                                        "（该时间已过，请调整为未来时间）"
                                    } else {
                                        val autoLevel = UrgencyAndConflictCalculator.resolveReminderIntensity(
                                            triggerAt = parsedCustomTime.dateTime,
                                            deadline = item.deadline,
                                            explicitIntensity = selectedIntensity
                                        )
                                        " · 将触发${autoLevel.displayName}"
                                    }
                                    "识别结果：$formatted$pastNote"
                                }
                                else -> "暂未识别出日期时间，请试试「明天 20:00」或「2026-12-22 18:30」"
                            }
                            val previewColor = when {
                                parsedCustomTime != null && parsedCustomTime.dateTime.isAfter(now) ->
                                    SignalBoxPalette.StatusConnected
                                parsedCustomTime != null -> MaterialTheme.colorScheme.error
                                customTimeInput.isNotBlank() -> MaterialTheme.colorScheme.tertiary
                                else -> SignalBoxPalette.InkMuted
                            }
                            Text(
                                text = previewText,
                                style = MaterialTheme.typography.labelSmall,
                                color = previewColor
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                IntensityChoicePill(
                                    label = "自动分级",
                                    selected = selectedIntensity == null,
                                    isStrongStyle = false,
                                    onClick = { selectedIntensity = null },
                                    modifier = Modifier.weight(1f)
                                )
                                IntensityChoicePill(
                                    label = "温和弹窗",
                                    selected = selectedIntensity == ReminderIntensity.GENTLE,
                                    isStrongStyle = false,
                                    onClick = { selectedIntensity = ReminderIntensity.GENTLE },
                                    modifier = Modifier.weight(1f)
                                )
                                IntensityChoicePill(
                                    label = "强提醒闹铃",
                                    selected = selectedIntensity == ReminderIntensity.STRONG_ALARM,
                                    isStrongStyle = true,
                                    onClick = { selectedIntensity = ReminderIntensity.STRONG_ALARM },
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            OutlinedButton(
                                onClick = {
                                    val currentNow = LocalDateTime.now()
                                    val parsed = ChineseDateTimeParser.parse(customTimeInput, currentNow)
                                    if (parsed == null) {
                                        customTimeError = "请先输入可识别的日期时间"
                                    } else if (!parsed.dateTime.isAfter(currentNow)) {
                                        customTimeError = "该时间已过去，请设置为未来时间"
                                    } else {
                                        val minuteTarget = parsed.dateTime.truncatedTo(ChronoUnit.MINUTES)
                                        val newPoint = CustomReminderPoint(
                                            triggerAt = minuteTarget,
                                            intensity = selectedIntensity,
                                            label = customTimeInput.trim().take(24)
                                        )
                                        customPoints = (customPoints.filterNot {
                                            it.triggerAt.truncatedTo(ChronoUnit.MINUTES) == minuteTarget
                                        } + newPoint).sortedBy { it.triggerAt }
                                        customTimeInput = ""
                                        customTimeError = null
                                    }
                                },
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, SignalBoxPalette.CardBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "+ 添加此具体时间提醒",
                                    color = SignalBoxPalette.InkPrimary,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }

                            customTimeError?.let { errorMsg ->
                                Text(
                                    text = errorMsg,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }

                            if (customPoints.isNotEmpty()) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    customPoints.forEach { point ->
                                        val resolvedIntensity = UrgencyAndConflictCalculator.resolveReminderIntensity(
                                            triggerAt = point.triggerAt,
                                            deadline = item.deadline,
                                            explicitIntensity = point.intensity
                                        )
                                        val modeTag = if (point.intensity == null) {
                                            "自动·${resolvedIntensity.displayName}"
                                        } else {
                                            resolvedIntensity.displayName
                                        }
                                        val isStrong = resolvedIntensity == ReminderIntensity.STRONG_ALARM

                                        Surface(
                                            shape = RoundedCornerShape(14.dp),
                                            color = SignalBoxPalette.CardMutedSurface,
                                            border = BorderStroke(1.dp, SignalBoxPalette.CardBorder),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Column(
                                                    modifier = Modifier.weight(1f),
                                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                                ) {
                                                    Text(
                                                        text = point.triggerAt.format(customPointFormatter),
                                                        style = MaterialTheme.typography.labelLarge,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = SignalBoxPalette.InkPrimary
                                                    )
                                                    Surface(
                                                        shape = RoundedCornerShape(999.dp),
                                                        color = if (isStrong) {
                                                            MaterialTheme.colorScheme.errorContainer
                                                        } else {
                                                            MaterialTheme.colorScheme.primaryContainer
                                                        }
                                                    ) {
                                                        Text(
                                                            text = modeTag,
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontWeight = FontWeight.Medium,
                                                            color = if (isStrong) {
                                                                MaterialTheme.colorScheme.onErrorContainer
                                                            } else {
                                                                MaterialTheme.colorScheme.onPrimaryContainer
                                                            },
                                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                                        )
                                                    }
                                                }
                                                TextButton(
                                                    onClick = {
                                                        customPoints = customPoints.filterNot { it == point }
                                                    },
                                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                                ) {
                                                    Text(
                                                        text = "移除",
                                                        style = MaterialTheme.typography.labelMedium,
                                                        color = MaterialTheme.colorScheme.error
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }
}

@Composable
private fun OffsetPresetRow(
    hoursList: List<Int>,
    selectedOffsets: List<Int>,
    onToggle: (Int) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        hoursList.forEach { hours ->
            OffsetPill(
                hours = hours,
                selected = hours in selectedOffsets,
                showRemoveHint = false,
                onClick = { onToggle(hours) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun OffsetPill(
    hours: Int,
    selected: Boolean,
    showRemoveHint: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isStrong = hours.toLong() <= UrgencyAndConflictCalculator.STRONG_ESCALATION_THRESHOLD_HOURS
    val bgColor = when {
        selected && isStrong -> MaterialTheme.colorScheme.error
        selected -> SignalBoxPalette.InkPrimary
        else -> SignalBoxPalette.CardMutedSurface
    }
    val fgColor = when {
        selected -> Color.White
        isStrong -> MaterialTheme.colorScheme.error
        else -> SignalBoxPalette.InkSecondary
    }
    val borderColor = when {
        selected -> Color.Transparent
        isStrong -> MaterialTheme.colorScheme.error.copy(alpha = 0.35f)
        else -> SignalBoxPalette.CardBorder
    }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = bgColor,
        border = if (selected) null else BorderStroke(1.dp, borderColor),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = if (showRemoveHint) "${hours}h ×" else "${hours}h",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = fgColor,
                maxLines = 1,
                softWrap = false
            )
            Text(
                text = if (isStrong) "强提醒" else "温和",
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) Color.White.copy(alpha = 0.85f) else fgColor.copy(alpha = 0.8f),
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun IntensityChoicePill(
    label: String,
    selected: Boolean,
    isStrongStyle: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bgColor = when {
        selected && isStrongStyle -> MaterialTheme.colorScheme.error
        selected -> SignalBoxPalette.InkPrimary
        else -> SignalBoxPalette.CardMutedSurface
    }
    val fgColor = when {
        selected -> Color.White
        isStrongStyle -> MaterialTheme.colorScheme.error
        else -> SignalBoxPalette.InkSecondary
    }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = bgColor,
        border = if (selected) null else BorderStroke(1.dp, SignalBoxPalette.CardBorder),
        modifier = modifier
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = fgColor,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

private fun toggleOffset(current: List<Int>, hours: Int): List<Int> {
    return if (hours in current) {
        current.filterNot { it == hours }
    } else {
        (current + hours).distinct().sortedDescending()
    }
}
