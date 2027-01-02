package com.signalbox.app.ui.components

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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.signalbox.app.ui.PendingMergeItemUi
import com.signalbox.domain.model.SignalItem
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PendingMergeSheet(
    records: List<PendingMergeItemUi>,
    onConfirmMerge: (recordId: String) -> Unit,
    onKeepSeparate: (recordId: String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        modifier = Modifier.expandFromTap(sheet = true).elasticHandle(sheetState),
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
            Text(
                text = "待合并确认列表（${records.size}）",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "以下通知与已有卡片相似度中等，系统未自动覆盖，避免误删真实待办。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (records.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "当前没有待合并确认的配对。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(records, key = { it.record.id }) { itemUi ->
                        PendingMergePairCard(
                            itemUi = itemUi,
                            onConfirmMerge = { onConfirmMerge(itemUi.record.id) },
                            onKeepSeparate = { onKeepSeparate(itemUi.record.id) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PendingMergePairCard(
    itemUi: PendingMergeItemUi,
    onConfirmMerge: () -> Unit,
    onKeepSeparate: () -> Unit
) {
    val record = itemUi.record
    val similarityPercent = (record.similarity * 100).roundToInt()

    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = "相似度 $similarityPercent%",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                Text(
                    text = "请核对是否为同一事项",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            ComparisonItemBlock(
                badge = "原卡片",
                item = itemUi.existingItem,
                fallbackTitle = record.mergedItem.title
            )

            HorizontalDivider()

            ComparisonItemBlock(
                badge = "新识别卡片",
                item = record.incomingItem,
                fallbackTitle = record.incomingItem.title
            )

            if (record.diffs.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "差异字段：" + record.diffs.joinToString("；") {
                            "${it.fieldName}（${it.oldValue} → ${it.newValue}）"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(2.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onKeepSeparate,
                    modifier = Modifier.weight(1.2f)
                ) {
                    Text("保留为两条独立待办")
                }
                SpringButton(
                    onClick = onConfirmMerge,
                    modifier = Modifier.weight(0.9f)
                ) {
                    Text("确认合并")
                }
            }
        }
    }
}

@Composable
private fun ComparisonItemBlock(
    badge: String,
    item: SignalItem?,
    fallbackTitle: String
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = badge,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
            if (item != null) {
                Text(
                    text = item.sources.joinToString(" + ") { it.displayName },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Text(
            text = item?.title ?: "$fallbackTitle（原卡片已不存在）",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium
        )

        if (item != null) {
            val courseAndDeadline = buildList {
                if (item.courseOrGroup.isNotBlank()) add(item.courseOrGroup)
                add("截止：${formatSignalDeadline(item)}")
            }.joinToString(" · ")
            Text(
                text = courseAndDeadline,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (!item.submissionInfo.isEmpty) {
                val sub = buildList {
                    item.submissionInfo.method?.let { add(it) }
                    item.submissionInfo.target?.let { add(it) }
                    item.submissionInfo.namingTemplate?.let { add("命名:$it") }
                }.joinToString(" · ")
                Text(
                    text = "提交：$sub",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
