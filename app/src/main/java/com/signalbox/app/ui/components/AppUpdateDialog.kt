package com.signalbox.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.signalbox.app.BuildConfig
import com.signalbox.domain.service.AppUpdateRelease
import java.io.File

@Composable
fun AppUpdateDialog(
    release: AppUpdateRelease,
    isDownloading: Boolean,
    downloadProgress: Float,
    downloadedApk: File?,
    errorMessage: String?,
    onStartUpdate: () -> Unit,
    onInstallDownloaded: () -> Unit,
    onDismiss: () -> Unit
) {
    val sizeLabel = release.fileSizeBytes
        .takeIf { it > 0L }
        ?.let { " · %.1f MB".format(it / (1024.0 * 1024.0)) }
        .orEmpty()

    AlertDialog(
        modifier = Modifier.expandFromTap(),
        onDismissRequest = { if (!isDownloading) onDismiss() },
        title = {
            Text(
                text = "发现新版本 v${release.versionName}",
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "当前版本：v${BuildConfig.VERSION_NAME} → 最新版本：v${release.versionName}$sizeLabel",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (release.changelog.isNotBlank()) {
                    Text(
                        text = release.changelog,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                if (isDownloading) {
                    val pct = (downloadProgress * 100).toInt().coerceIn(0, 100)
                    LinearProgressIndicator(
                        progress = { downloadProgress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = if (pct > 0) "正在下载并校验 SHA-256（$pct%）..." else "正在连接阿里云下载安装包...",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                if (!errorMessage.isNullOrBlank()) {
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                if (downloadedApk != null && !isDownloading) {
                    Text(
                        text = "安装包已下载并通过 SHA-256 完整性校验，点击下方按钮立即覆盖安装（本地数据保留）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }
        },
        confirmButton = {
            if (downloadedApk != null && !isDownloading) {
                Button(onClick = onInstallDownloaded) {
                    Text("立即安装")
                }
            } else {
                Button(
                    onClick = onStartUpdate,
                    enabled = !isDownloading
                ) {
                    Text(if (isDownloading) "下载中..." else "立即更新")
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isDownloading
            ) {
                Text("稍后再说")
            }
        }
    )
}
