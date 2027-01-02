package com.signalbox.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.signalbox.app.ui.PendingMergeItemUi
import com.signalbox.domain.model.FieldDiff
import kotlin.math.roundToInt

@Composable
fun SuspectedUpdateDialog(
    records: List<PendingMergeItemUi>,
    inFlightRecordIds: Set<String> = emptySet(),
    onOverwrite: (recordId: String) -> Unit,
    onKeepOriginal: (recordId: String) -> Unit,
    onDismiss: () -> Unit
) {
    val current = records.firstOrNull() ?: return
    val record = current.record
    val isActionInFlight = record.id in inFlightRecordIds
    val existingTitle = current.existingItem?.title ?: record.mergedItem.title
    val existingCourse = current.existingItem?.courseOrGroup?.ifBlank { null }
        ?: record.mergedItem.courseOrGroup.ifBlank { null }
    val matchPercent = (record.similarity * 100).roundToInt()

    AlertDialog(
        modifier = Modifier.expandFromTap(),
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = if (records.size > 1) {
                        "疑似通知更新（1 / ${records.size}）"
                    } else {
                        "疑似通知更新"
                    },
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "匹配度 $matchPercent% · 检测到关键字段变化",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.tertiary
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        if (existingCourse != null) {
                            Text(
                                text = existingCourse,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Text(
                            text = existingTitle,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "新通知来源：${record.incomingItem.sources.joinToString(" + ") { it.displayName }}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Text(
                    text = "变更详情",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )

                if (record.diffs.isEmpty()) {
                    Text(
                        text = record.reason,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (diff in record.diffs) {
                            FieldDiffRow(diff = diff)
                        }
                    }
                }

                if (record.incomingItem.rawContent.isNotBlank()) {
                    HorizontalDivider()
                    Text(
                        text = "新通知原文：${record.incomingItem.rawContent.take(160)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            SpringButton(
                enabled = !isActionInFlight,
                onClick = { onOverwrite(record.id) }
            ) {
                Text(if (isActionInFlight) "处理中..." else "一键覆盖原卡片并重算提醒")
            }
        },
        dismissButton = {
            TextButton(
                enabled = !isActionInFlight,
                onClick = { onKeepOriginal(record.id) }
            ) {
                Text("保留原卡片")
            }
        }
    )
}

@Composable
private fun FieldDiffRow(diff: FieldDiff) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = diff.fieldName,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onTertiaryContainer
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "原值：",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = diff.oldValue,
                    style = MaterialTheme.typography.bodySmall,
                    textDecoration = TextDecoration.LineThrough,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "新值：",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.tertiary
                )
                Text(
                    text = diff.newValue,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}
