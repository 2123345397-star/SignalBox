package com.signalbox.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.signalbox.app.BuildConfig
import com.signalbox.app.data.local.StudyAssistantSettings

@Composable
fun StudyAssistantSettingsDialog(
    settings: StudyAssistantSettings,
    onSave: (enabled: Boolean, accessToken: String) -> Boolean,
    onDismiss: () -> Unit
) {
    var enabled by remember(settings) { mutableStateOf(settings.enabled) }
    var accessToken by remember(settings) { mutableStateOf(settings.accessToken) }
    var showToken by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "学习通解析助手（glm-4-flash）",
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Text(
                        text = "边界与风险说明：\n" +
                            "• 仅在 SignalBox 内置学习通的普通作业/练习/复习页可用，不读取其他 App，不自动勾选或提交。\n" +
                            "• 检测到考试页面时悬浮球会自动隐藏并禁用。\n" +
                            "• 开启后，你手动提取的单题文本会经阿里云代理（${BuildConfig.UPDATE_ALLOWED_HOST}）调用智谱 glm-4-flash 生成知识点与解析；当前为 HTTP 接口，后续建议绑定域名切 HTTPS。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(10.dp)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "启用学习解析悬浮球",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = if (enabled) "关闭后仅保留待办与 DDL 信标功能" else "当前已关闭，不会向代理发任何请求",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = enabled,
                        onCheckedChange = {
                            enabled = it
                            errorMessage = null
                        }
                    )
                }

                OutlinedTextField(
                    value = accessToken,
                    onValueChange = {
                        accessToken = it
                        errorMessage = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("阿里云代理访问口令（Bearer Token）") },
                    placeholder = { Text("与服务器 SIGNALBOX_ACCESS_TOKEN 一致") },
                    visualTransformation = if (showToken) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    trailingIcon = {
                        TextButton(onClick = { showToken = !showToken }) {
                            Text(if (showToken) "隐藏" else "显示")
                        }
                    }
                )

                errorMessage?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmedToken = accessToken.trim()
                    if (enabled && trimmedToken.isBlank()) {
                        errorMessage = "启用前请先填入阿里云代理访问口令"
                        return@Button
                    }
                    val ok = onSave(enabled, trimmedToken)
                    if (!ok) {
                        errorMessage = "本地加密保存口令失败，请重试"
                    } else {
                        onDismiss()
                    }
                }
            ) {
                Text("保存设置")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}
