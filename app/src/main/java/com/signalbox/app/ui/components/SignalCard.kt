package com.signalbox.app.ui.components

import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.signalbox.app.data.xuexitong.XuexitongSyncClient
import com.signalbox.app.ui.theme.LocalReducedMotion
import com.signalbox.app.ui.theme.SignalBoxPalette
import com.signalbox.domain.model.SignalItem
import com.signalbox.domain.model.SignalStatus
import com.signalbox.domain.model.UrgencyLevel
import com.signalbox.domain.service.UrgencyAndConflictCalculator
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private val sameYearDeadlineFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")
private val fullYearDeadlineFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

fun formatSignalDeadline(item: SignalItem, now: LocalDateTime = LocalDateTime.now()): String {
    val deadline = item.deadline
    if (deadline != null) {
        val formatter = if (deadline.year == now.year) {
            sameYearDeadlineFormatter
        } else {
            fullYearDeadlineFormatter
        }
        return deadline.format(formatter)
    }
    return item.deadlineText?.takeIf { it.isNotBlank() } ?: "待补充截止时间"
}

/**
 * 仅对未完成卡片提取已校验的超星学习通 HTTPS 作业直达链接。
 */
fun extractXuexitongHomeworkUrl(item: SignalItem): String? {
    if (item.status == SignalStatus.COMPLETED) return null
    val raw = item.submissionInfo.target?.trim().orEmpty()
    if (raw.isBlank()) return null
    val upgraded = if (raw.startsWith("http://", ignoreCase = true)) {
        "https://" + raw.substring(7)
    } else {
        raw
    }
    return upgraded.takeIf { XuexitongSyncClient.isAllowedChaoxingHttpsUrl(it) }
}

@Composable
fun SignalCard(
    item: SignalItem,
    now: LocalDateTime,
    hasConflict: Boolean,
    conflictDescription: String?,
    onToggleComplete: () -> Unit,
    onDelete: () -> Unit,
    onFixTruncation: () -> Unit,
    onConfigureReminders: () -> Unit = {},
    onOpenNamingTool: () -> Unit = {},
    onOpenHomework: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val isCompleted = item.status == SignalStatus.COMPLETED
    var expanded by remember(item.id) { mutableStateOf(false) }
    val urgency = remember(item.id, item.status, item.deadline, now) {
        UrgencyAndConflictCalculator.classifyUrgency(item, now)
    }
    val isHighUrgency = !isCompleted && (urgency == UrgencyLevel.OVERDUE || urgency == UrgencyLevel.CRITICAL_24H)
    val upcomingReminderCount = remember(
        item.id,
        item.status,
        item.deadline,
        item.reminderOffsetsHours,
        item.customReminderPoints,
        now
    ) {
        if (isCompleted) {
            0
        } else {
            UrgencyAndConflictCalculator.buildEscalatingReminderPlan(item, now).size
        }
    }
    val isReminderMuted = item.reminderOffsetsHours.isEmpty() && item.customReminderPoints.isEmpty()

    val containerColor = when {
        isCompleted -> SignalBoxPalette.GlassMutedSurface
        hasConflict -> Color(0xD9FFF5F7)
        else -> SignalBoxPalette.GlassSurface
    }
    val borderColor = when {
        isCompleted -> Color.White.copy(alpha = 0.55f)
        hasConflict -> MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
        isHighUrgency -> MaterialTheme.colorScheme.error.copy(alpha = 0.28f)
        else -> Color.White.copy(alpha = 0.88f)
    }

    val reduced = LocalReducedMotion.current
    val cardPress = remember { MutableInteractionSource() }
    val arrow by animateFloatAsState(if (expanded) 180f else 0f,
        if (reduced) snap() else spring(0.68f, 510f), label = "details")
    Card(
        onClick = onOpenHomework ?: { expanded = !expanded },
        interactionSource = cardPress,
        modifier = modifier.fillMaxWidth().springPress(cardPress, depth = 0.018f),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        elevation = CardDefaults.cardElevation(defaultElevation = if (isCompleted) 0.dp else 1.dp),
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(Modifier.padding(start = 16.dp, top = 14.dp, end = 12.dp, bottom = 6.dp)) {
            val largeType = LocalDensity.current.fontScale > 1.25f
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                UrgencyPill(isCompleted, urgency)
                if (largeType) Spacer(Modifier.weight(1f)) else CourseName(item, Modifier.weight(1f))
                SourceTagPill(
                    label = item.sources.joinToString(" + ") { it.displayName },
                    isMultiSource = item.sources.size > 1
                )
            }
            if (largeType) CourseName(item, Modifier.padding(top = 6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    item.title, Modifier.weight(1f).padding(vertical = 8.dp),
                    style = MaterialTheme.typography.titleMedium,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    textDecoration = if (isCompleted) TextDecoration.LineThrough else TextDecoration.None,
                    color = if (isCompleted) SignalBoxPalette.InkMuted else SignalBoxPalette.InkPrimary
                )
                CompletionButton(item.title, isCompleted, onToggleComplete)
            }
            if (hasConflict && !isCompleted) {
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.92f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.40f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.error)
                        )
                        Text(
                            text = "时间冲突 · ${conflictDescription ?: "与同日或跨午夜 6 小时内其他待办临近"}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            }

            if (item.isTruncatedSuspected && !isCompleted) {
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.85f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "疑似截断 · ${item.truncationHint ?: "建议回原群复制全文补全"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = onFixTruncation,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "粘贴补全",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            val deadlineInk = if (isHighUrgency) MaterialTheme.colorScheme.error else SignalBoxPalette.InkSecondary
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                SignalIcon(Glyph.CLOCK, Modifier.size(16.dp), deadlineInk)
                Text(
                    formatSignalDeadline(item, now), Modifier.weight(1f).padding(horizontal = 6.dp),
                    style = MaterialTheme.typography.labelLarge, color = deadlineInk
                )
                val reminderLabel = when {
                    isReminderMuted -> "已静音"
                    upcomingReminderCount > 0 -> "提醒 · $upcomingReminderCount"
                    else -> "提醒"
                }
                TextButton(onClick = onConfigureReminders, contentPadding = PaddingValues(horizontal = 6.dp)) {
                    Text(reminderLabel, style = MaterialTheme.typography.labelMedium)
                }
                Row(
                    Modifier.clip(CircleShape).springClick { expanded = !expanded }
                        .heightIn(min = 48.dp).padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(if (expanded) "收起" else "详情", style = MaterialTheme.typography.labelMedium,
                        color = SignalBoxPalette.InkSecondary)
                    SignalIcon(Glyph.DOWN, Modifier.size(16.dp).graphicsLayer { rotationZ = arrow })
                }
            }
            AnimatedVisibility(
                visible = expanded,
                enter = if (reduced) EnterTransition.None else
                    expandVertically(spring(0.8f, 460f), expandFrom = Alignment.Top) +
                        scaleIn(tween(330, easing = SingleRebound), initialScale = 0.88f,
                            transformOrigin = TransformOrigin(0.9f, 0f)) + fadeIn(tween(165)),
                exit = if (reduced) ExitTransition.None else
                    shrinkVertically(spring(0.95f, 650f), shrinkTowards = Alignment.Top) + fadeOut()
            ) {
                Column(Modifier.padding(end = 4.dp)) {
                    HorizontalDivider(color = SignalBoxPalette.CardBorder)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        listOf(item.type.displayName, item.courseOrGroup,
                            item.sources.joinToString(" + ") { it.displayName })
                            .filter { it.isNotBlank() }.joinToString(" · "),
                        style = MaterialTheme.typography.labelMedium, color = SignalBoxPalette.InkSecondary
                    )
                    listOf(item.summary, item.rawContent).map { it.trim() }
                        .filter { it.isNotBlank() && it != item.title }.distinct().forEach {
                            Text(it, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyMedium,
                                color = SignalBoxPalette.InkPrimary)
                        }
                    if (!item.submissionInfo.isEmpty) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = SignalBoxPalette.CardMutedSurface,
                            border = BorderStroke(1.dp, SignalBoxPalette.CardBorder.copy(alpha = 0.7f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                val methodPart = buildList {
                                    item.submissionInfo.method?.takeIf { it.isNotBlank() }?.let { add(it) }
                                    item.submissionInfo.target?.takeIf { it.isNotBlank() }?.let { add(it) }
                                }.joinToString(" · ")
                                if (methodPart.isNotBlank()) {
                                    Text(
                                        text = "提交方式：$methodPart",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = SignalBoxPalette.InkSecondary
                                    )
                                }
                                item.submissionInfo.namingTemplate?.takeIf { it.isNotBlank() }?.let { naming ->
                                    Text(
                                        text = "命名要求：$naming",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = SignalBoxPalette.InkSecondary
                                    )
                                }
                            }
                        }
                    }

                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton(onClick = onOpenNamingTool) { Text("命名") }
                        if (onOpenHomework != null) TextButton(onClick = onOpenHomework) { Text("去作业") }
                        TextButton(onClick = onDelete) { Text("删除", color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
        }
    }
}

@Composable
private fun CourseName(item: SignalItem, modifier: Modifier) {
    Text(
        item.courseOrGroup.ifBlank { item.type.displayName },
        modifier = modifier,
        style = MaterialTheme.typography.labelMedium,
        color = SignalBoxPalette.InkSecondary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
private fun CompletionButton(title: String, checked: Boolean, onToggle: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val reduced = LocalReducedMotion.current
    val progress by animateFloatAsState(if (checked) 1f else 0f,
        if (reduced) snap() else spring(0.55f, 500f), label = "checkmark")
    val accent = SignalBoxPalette.StatusConnected
    Box(
        Modifier.size(48.dp).clip(CircleShape).semantics { contentDescription = title }
            .springPress(source, 0.12f)
            .toggleable(checked, source, null, role = Role.Checkbox) { onToggle() },
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.size(26.dp)
                .border(1.6.dp, if (checked) accent else SignalBoxPalette.InkMuted, CircleShape)
                .graphicsLayer {
                    scaleX = progress.coerceAtLeast(0f)
                    scaleY = scaleX
                }
                .background(accent, CircleShape), contentAlignment = Alignment.Center
        ) { SignalIcon(Glyph.CHECK, Modifier.size(19.dp), Color.White) }
    }
}

@Composable
private fun UrgencyPill(isCompleted: Boolean, urgency: UrgencyLevel) {
    val (bg, fg, label) = if (isCompleted) {
        Triple(
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
            "已完成"
        )
    } else {
        when (urgency) {
            UrgencyLevel.OVERDUE -> Triple(
                MaterialTheme.colorScheme.error,
                MaterialTheme.colorScheme.onError,
                urgency.displayName
            )
            UrgencyLevel.CRITICAL_24H -> Triple(
                MaterialTheme.colorScheme.errorContainer,
                MaterialTheme.colorScheme.onErrorContainer,
                urgency.displayName
            )
            UrgencyLevel.SOON_72H -> Triple(
                MaterialTheme.colorScheme.tertiaryContainer,
                MaterialTheme.colorScheme.onTertiaryContainer,
                urgency.displayName
            )
            UrgencyLevel.UPCOMING -> Triple(
                MaterialTheme.colorScheme.primaryContainer,
                MaterialTheme.colorScheme.onPrimaryContainer,
                urgency.displayName
            )
            UrgencyLevel.UNSCHEDULED -> Triple(
                SignalBoxPalette.CanvasBackground,
                SignalBoxPalette.InkSecondary,
                urgency.displayName
            )
        }
    }

    TagPill(text = label, background = bg, foreground = fg)
}

@Composable
private fun SourceTagPill(label: String, isMultiSource: Boolean) {
    val bg = if (isMultiSource) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
    }
    val fg = if (isMultiSource) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onPrimaryContainer
    }
    TagPill(
        text = label,
        background = bg,
        foreground = fg,
        modifier = Modifier.widthIn(max = 132.dp)
    )
}

@Composable
private fun TagPill(
    text: String,
    background: Color,
    foreground: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = background,
        modifier = modifier
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = foreground,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
        )
    }
}
