package com.signalbox.app

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.signalbox.domain.demo.DemoSignalRepository
import com.signalbox.domain.model.SignalItem
import com.signalbox.domain.parser.XiaoQPromptTemplates
import com.signalbox.domain.service.UrgencyAndConflictCalculator
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                SignalBoxPreviewScreen()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SignalBoxPreviewScreen() {
    val context = LocalContext.current
    val now = remember { LocalDateTime.now() }
    val signals = remember {
        val raw = DemoSignalRepository.sampleSignals(now)
        UrgencyAndConflictCalculator.sortByUrgency(raw, now)
    }
    val conflicts = remember(signals) {
        UrgencyAndConflictCalculator.detectConflicts(signals)
    }
    val conflictIds = remember(conflicts) { conflicts.flatMap { it.signalIds }.toSet() }

    Scaffold(
        topBar = {
            TopAppBar(title = { Text("信标箱 · SignalBox") })
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
        ) {
            Button(
                onClick = {
                    val clipboard = context.getSystemService(ClipboardManager::class.java)
                    clipboard?.setPrimaryClip(
                        ClipData.newPlainText("小Q总结指令", XiaoQPromptTemplates.DEFAULT_3_DAY_PROMPT)
                    )
                    Toast.makeText(context, "已复制小Q总结指令，去 QQ 群粘贴即可", Toast.LENGTH_SHORT).show()
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("一键复制 QQ「小Q」近 3 天总结指令")
            }

            Spacer(modifier = Modifier.height(12.dp))

            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(signals, key = { it.id }) { item ->
                    SignalPreviewCard(
                        item = item,
                        hasConflict = item.id in conflictIds
                    )
                }
            }
        }
    }
}

@Composable
private fun SignalPreviewCard(item: SignalItem, hasConflict: Boolean) {
    val formatter = remember { DateTimeFormatter.ofPattern("MM-dd HH:mm") }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (hasConflict) {
                MaterialTheme.colorScheme.errorContainer
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            }
        )
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = item.courseOrGroup.ifBlank { "个人待办" },
                    style = MaterialTheme.typography.labelMedium
                )
                Text(
                    text = item.sources.joinToString(" + ") { it.displayName },
                    style = MaterialTheme.typography.labelMedium
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "截止：${item.deadline?.format(formatter) ?: (item.deadlineText ?: "待补充")}",
                style = MaterialTheme.typography.bodyMedium
            )
            if (hasConflict) {
                Text(
                    text = "⚠ 时间冲突：与同日其他 DDL 临近",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            if (item.isTruncatedSuspected) {
                Text(
                    text = "⚠ 疑似通知截断：${item.truncationHint.orEmpty()}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}
