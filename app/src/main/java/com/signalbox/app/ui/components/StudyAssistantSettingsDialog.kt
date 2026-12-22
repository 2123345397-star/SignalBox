package com.signalbox.app.ui.components

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.signalbox.app.data.local.FloatingBallMode
import com.signalbox.app.data.local.FloatingBallSize
import com.signalbox.app.data.local.StudyAssistantSettings
import kotlin.math.roundToInt

@Composable
fun StudyAssistantSettingsDialog(
    settings: StudyAssistantSettings,
    onSave: (StudyAssistantSettings) -> Unit,
    onDismiss: () -> Unit
) {
    val isDark = isSystemInDarkTheme()
    var enabled by remember(settings) { mutableStateOf(settings.enabled) }
    var defaultMode by remember(settings) { mutableStateOf(settings.defaultMode) }
    var ballSize by remember(settings) { mutableStateOf(settings.ballSize) }
    var opacity by remember(settings) { mutableFloatStateOf(settings.opacity) }
    var autoEdgeSnap by remember(settings) { mutableStateOf(settings.autoEdgeSnap) }
    var idleDimEnabled by remember(settings) { mutableStateOf(settings.idleDimEnabled) }

    val tipBg = if (isDark) Color(0xFF1E293B) else Color(0xFFF0F4FF)
    val tipFg = if (isDark) Color(0xFFDCE6FF) else Color(0xFF1E3784)

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(22.dp),
        title = {
            Text(
                text = "小信箱助手设置",
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = tipBg
                ) {
                    Text(
                        text = "• 仅在信标箱内置学习通页面生效，不读取其他软件。\n" +
                            "• 检测到考试页自动隐藏，绝不自动勾选或提交。\n" +
                            "• 免口令直连阿里云 glm-4-flash，服务端按 IP 与日额度限流。\n" +
                            "• 点击打开解析 · 拖动自动贴边 · 长按展开菜单 · 双击切换模式 · 向边缘滑隐藏。",
                        style = MaterialTheme.typography.bodySmall,
                        color = tipFg,
                        modifier = Modifier.padding(12.dp)
                    )
                }

                SettingSwitchRow(
                    title = "启用小信箱悬浮球",
                    subtitle = if (enabled) "关闭后仅保留待办提醒" else "已关闭，不发送任何请求",
                    checked = enabled,
                    onCheckedChange = { enabled = it }
                )

                Text(
                    text = "默认模式",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(FloatingBallMode.BALL, FloatingBallMode.TOOLBAR).forEach { mode ->
                        FilterChip(
                            selected = defaultMode == mode,
                            onClick = { defaultMode = mode },
                            label = { Text("${mode.label}模式") }
                        )
                    }
                }

                Text(
                    text = "悬浮球大小",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FloatingBallSize.entries.forEach { size ->
                        FilterChip(
                            selected = ballSize == size,
                            onClick = { ballSize = size },
                            label = { Text(size.label) }
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "背景透明度",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "${(opacity * 100).roundToInt()}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Slider(
                        value = opacity,
                        onValueChange = { opacity = it },
                        valueRange = 0.25f..0.95f
                    )
                }

                SettingSwitchRow(
                    title = "自动贴边停靠",
                    subtitle = "松手后靠向最近边缘，减少遮挡",
                    checked = autoEdgeSnap,
                    onCheckedChange = { autoEdgeSnap = it }
                )

                SettingSwitchRow(
                    title = "闲置低透明度",
                    subtitle = "停顿 3 秒自动变淡，不挡正文",
                    checked = idleDimEnabled,
                    onCheckedChange = { idleDimEnabled = it }
                )
            }
        },
        confirmButton = {
            Button(
                shape = RoundedCornerShape(12.dp),
                onClick = {
                    onSave(
                        StudyAssistantSettings(
                            enabled = enabled,
                            defaultMode = defaultMode,
                            ballSize = ballSize,
                            opacity = opacity,
                            autoEdgeSnap = autoEdgeSnap,
                            idleDimEnabled = idleDimEnabled
                        )
                    )
                    onDismiss()
                }
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
