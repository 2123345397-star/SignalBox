package com.signalbox.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.signalbox.app.data.xuexitong.XuexitongSyncClient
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

    val cardContent: @Composable ColumnScope.() -> Unit = {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 15.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    UrgencyPill(isCompleted = isCompleted, urgency = urgency)
                    val groupLabel = item.courseOrGroup.ifBlank { item.type.displayName }
                    Text(
                        text = groupLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = SignalBoxPalette.InkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (item.courseOrGroup.isNotBlank()) {
                        Text(
                            text = "· ${item.type.displayName}",
                            style = MaterialTheme.typography.labelSmall,
                            color = SignalBoxPalette.InkMuted,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                val sourceLabel = if (item.sources.size >= 3) {
                    val topTwo = item.sources.take(2).joinToString("+") { it.displayName }
                    "$topTwo 等${item.sources.size}源"
                } else {
                    item.sources.joinToString(" + ") { it.displayName }
                }
                SourceTagPill(
                    label = sourceLabel,
                    isMultiSource = item.sources.size > 1
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(
                    checked = isCompleted,
                    onCheckedChange = { onToggleComplete() },
                    colors = CheckboxDefaults.colors(
                        checkedColor = MaterialTheme.colorScheme.primary,
                        uncheckedColor = SignalBoxPalette.InkMuted.copy(alpha = 0.6f)
                    )
                )
                Spacer(modifier = Modifier.width(2.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        textDecoration = if (isCompleted) TextDecoration.LineThrough else TextDecoration.None,
                        color = if (isCompleted) {
                            SignalBoxPalette.InkMuted
                        } else {
                            SignalBoxPalette.InkPrimary
                        }
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = "截止：${formatSignalDeadline(item, now)}",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = if (isHighUrgency) FontWeight.Medium else FontWeight.Normal,
                        color = if (isHighUrgency) {
                            MaterialTheme.colorScheme.error
                        } else {
                            SignalBoxPalette.InkSecondary
                        }
                    )
                }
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
                            text = "DDL 撞车标红 · ${conflictDescription ?: "与同日或跨午夜 6 小时内其他待办临近"}",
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

            val summaryText = (item.summary.takeIf { it.isNotBlank() } ?: item.rawContent.take(60)).trim()
            if (summaryText.isNotEmpty() && !expanded) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = summaryText,
                    style = MaterialTheme.typography.bodySmall,
                    color = SignalBoxPalette.InkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            AnimatedVisibility(visible = expanded) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = SignalBoxPalette.GlassMutedSurface,
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.72f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "智能整理内容",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = summaryText.ifBlank { item.title },
                            style = MaterialTheme.typography.bodySmall,
                            color = SignalBoxPalette.InkPrimary
                        )
                        val rawClean = item.rawContent.trim()
                        if (rawClean.isNotBlank() && rawClean != summaryText) {
                            Text(
                                text = "原始消息：$rawClean",
                                style = MaterialTheme.typography.labelSmall,
                                color = SignalBoxPalette.InkSecondary
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (onOpenHomework != null) {
                    TextButton(
                        onClick = onOpenHomework,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "去作业",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
                TextButton(
                    onClick = { expanded = !expanded },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = if (expanded) "收起" else "详情",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = SignalBoxPalette.InkSecondary,
                        maxLines = 1,
                        softWrap = false
                    )
                }
                TextButton(
                    onClick = onOpenNamingTool,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "命名",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        softWrap = false
                    )
                }
                val reminderLabel = when {
                    isReminderMuted -> "已静音"
                    upcomingReminderCount > 0 -> "提醒 · $upcomingReminderCount"
                    else -> "提醒"
                }
                TextButton(
                    onClick = onConfigureReminders,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = reminderLabel,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = if (!isCompleted && upcomingReminderCount > 0) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            SignalBoxPalette.InkMuted
                        },
                        maxLines = 1,
                        softWrap = false
                    )
                }
                TextButton(
                    onClick = onDelete,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "删除",
                        style = MaterialTheme.typography.labelMedium,
                        color = SignalBoxPalette.InkMuted,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }

    val cardClickAction: () -> Unit = onOpenHomework ?: { expanded = !expanded }
    Card(
        onClick = cardClickAction,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        elevation = CardDefaults.cardElevation(
            defaultElevation = if (isCompleted) 0.dp else 1.dp
        ),
        border = BorderStroke(1.dp, borderColor),
        content = cardContent
    )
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
