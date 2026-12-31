package com.signalbox.app.ui.components

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.signalbox.app.service.SignalNotificationListenerService
import com.signalbox.app.ui.theme.SignalBoxPalette
import com.signalbox.app.util.NotificationGuardStatus
import com.signalbox.app.util.NotificationPermissionHelper

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationSetupDialog(
    initialStatus: NotificationGuardStatus,
    onStatusChanged: (NotificationGuardStatus) -> Unit = {},
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestOnStatusChanged by rememberUpdatedState(onStatusChanged)

    var status by remember { mutableStateOf(initialStatus) }
    var hasRequestedPostPermission by remember { mutableStateOf(false) }

    val postNotificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        val refreshed = NotificationPermissionHelper.readStatus(context)
        status = refreshed
        latestOnStatusChanged(refreshed)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val refreshed = NotificationPermissionHelper.readStatus(context)
                status = refreshed
                if (refreshed.listenerEnabled && !SignalNotificationListenerService.isConnected) {
                    NotificationPermissionHelper.requestListenerRebind(context)
                }
                latestOnStatusChanged(refreshed)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val handleDismiss = {
        NotificationPermissionHelper.setOnboardingDismissed(context, true)
        onDismiss()
    }

    Dialog(
        onDismissRequest = handleDismiss,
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
                                text = "通知监听与保活引导",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        },
                        actions = {
                            TextButton(onClick = handleDismiss) {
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
                    // Step 1: Notification Listener Access
                    BentoCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            StepHeaderRow(
                                stepLabel = "步骤 1",
                                title = "开启系统通知使用权",
                                ready = status.listenerEnabled,
                                readyText = "已开启",
                                pendingText = "待开启"
                            )

                            Text(
                                text = "全程纯本地规则解析，不上传任何聊天内容，也不使用外挂或无障碍自动操作。开启后仅从 QQ、微信、学习通状态栏通知中提取作业与 DDL。",
                                style = MaterialTheme.typography.bodySmall,
                                lineHeight = 19.sp,
                                color = SignalBoxPalette.InkSecondary
                            )

                            if (status.listenerEnabled) {
                                OutlinedButton(
                                    onClick = {
                                        NotificationPermissionHelper.openNotificationListenerSettings(context)
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, SignalBoxPalette.CardBorder),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "查看系统通知使用权",
                                        color = SignalBoxPalette.InkPrimary,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            } else {
                                Button(
                                    onClick = {
                                        NotificationPermissionHelper.openNotificationListenerSettings(context)
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = SignalBoxPalette.InkPrimary,
                                        contentColor = Color.White
                                    ),
                                    contentPadding = PaddingValues(vertical = 11.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "前往开启通知使用权",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }

                    // Step 2: QQ & WeChat Notification Detail Visibility
                    BentoCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            StepHeaderRow(
                                stepLabel = "步骤 2",
                                title = "开启 QQ / 微信消息详情显示",
                                ready = status.chatDetailGuideConfirmed,
                                readyText = "已确认",
                                pendingText = "待确认"
                            )

                            Text(
                                text = "若群消息在通知栏仅显示“你收到一条新消息”，将无法提取截止时间与提交要求。请按以下路径确认开启详情展示：",
                                style = MaterialTheme.typography.bodySmall,
                                lineHeight = 19.sp,
                                color = SignalBoxPalette.InkSecondary
                            )

                            GuidePathBox(
                                appLabel = "QQ",
                                pathText = "设置 → 消息通知 → 开启「通知显示消息内容」"
                            )
                            GuidePathBox(
                                appLabel = "微信",
                                pathText = "我 → 设置 → 新消息通知 → 开启「通知显示消息详情」"
                            )

                            val toggleConfirmed = {
                                val nextValue = !status.chatDetailGuideConfirmed
                                NotificationPermissionHelper.setChatDetailGuideConfirmed(context, nextValue)
                                val updated = status.copy(chatDetailGuideConfirmed = nextValue)
                                status = updated
                                latestOnStatusChanged(updated)
                            }

                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (status.chatDetailGuideConfirmed) {
                                    SignalBoxPalette.StatusConnectedSoft
                                } else {
                                    SignalBoxPalette.CardMutedSurface
                                },
                                border = BorderStroke(
                                    1.dp,
                                    if (status.chatDetailGuideConfirmed) {
                                        SignalBoxPalette.StatusConnected.copy(alpha = 0.35f)
                                    } else {
                                        SignalBoxPalette.CardBorder
                                    }
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable(role = Role.Checkbox, onClick = toggleConfirmed)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = status.chatDetailGuideConfirmed,
                                        onCheckedChange = { toggleConfirmed() },
                                        colors = CheckboxDefaults.colors(
                                            checkedColor = SignalBoxPalette.StatusConnected,
                                            uncheckedColor = SignalBoxPalette.InkMuted
                                        )
                                    )
                                    Text(
                                        text = "我已确认两款应用均显示消息详情",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Medium,
                                        color = SignalBoxPalette.InkPrimary
                                    )
                                }
                            }
                        }
                    }

                    // Step 3: Domestic ROM Auto-Start & Battery Optimization Whitelist
                    BentoCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            StepHeaderRow(
                                stepLabel = "步骤 3",
                                title = "国产 ROM 自启动与省电白名单",
                                ready = status.isKeepAliveAndAlertReady,
                                readyText = "已就绪",
                                pendingText = "建议补全"
                            )

                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = SignalBoxPalette.CardMutedSurface,
                                border = BorderStroke(1.dp, SignalBoxPalette.CardBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = "检测到机型：${status.romVendor.displayName}",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = SignalBoxPalette.InkPrimary
                                    )
                                    Text(
                                        text = status.romVendor.autoStartHint,
                                        style = MaterialTheme.typography.bodySmall,
                                        lineHeight = 18.sp,
                                        color = SignalBoxPalette.InkSecondary
                                    )
                                }
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                StatusDetailRow(
                                    label = "省电白名单",
                                    ready = status.ignoringBatteryOptimizations,
                                    readyText = "无限制",
                                    pendingText = "未忽略电池优化"
                                )
                                StatusDetailRow(
                                    label = "截断与更新轻提醒权限",
                                    ready = status.postNotificationsGranted,
                                    readyText = "已允许",
                                    pendingText = "未开启"
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        NotificationPermissionHelper.openRomAutoStartSettings(context)
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, SignalBoxPalette.CardBorder),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(
                                        text = "自启动管理",
                                        color = SignalBoxPalette.InkPrimary,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }

                                Button(
                                    onClick = {
                                        NotificationPermissionHelper.openBatteryOptimizationSettings(context)
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (status.ignoringBatteryOptimizations) {
                                            SignalBoxPalette.CardMutedSurface
                                        } else {
                                            SignalBoxPalette.InkPrimary
                                        },
                                        contentColor = if (status.ignoringBatteryOptimizations) {
                                            SignalBoxPalette.InkPrimary
                                        } else {
                                            Color.White
                                        }
                                    ),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(
                                        text = "省电无限制",
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }

                            if (!status.postNotificationsGranted) {
                                Button(
                                    onClick = {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                            !hasRequestedPostPermission
                                        ) {
                                            hasRequestedPostPermission = true
                                            postNotificationLauncher.launch(
                                                Manifest.permission.POST_NOTIFICATIONS
                                            )
                                        } else {
                                            NotificationPermissionHelper.openAppNotificationSettings(context)
                                        }
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary
                                    ),
                                    contentPadding = PaddingValues(vertical = 10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "开启轻提醒通知",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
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
private fun StepHeaderRow(
    stepLabel: String,
    title: String,
    ready: Boolean,
    readyText: String,
    pendingText: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = SignalBoxPalette.CanvasBackground
            ) {
                Text(
                    text = stepLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = SignalBoxPalette.InkSecondary,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = SignalBoxPalette.InkPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        StatusCapsule(
            ready = ready,
            text = if (ready) readyText else pendingText
        )
    }
}

@Composable
private fun StatusCapsule(
    ready: Boolean,
    text: String
) {
    val bgColor = if (ready) {
        SignalBoxPalette.StatusConnectedSoft
    } else {
        MaterialTheme.colorScheme.tertiaryContainer
    }
    val fgColor = if (ready) {
        SignalBoxPalette.StatusConnected
    } else {
        MaterialTheme.colorScheme.onTertiaryContainer
    }
    val dotColor = if (ready) {
        SignalBoxPalette.StatusConnected
    } else {
        MaterialTheme.colorScheme.tertiary
    }

    Surface(
        shape = RoundedCornerShape(999.dp),
        color = bgColor
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = fgColor,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun GuidePathBox(
    appLabel: String,
    pathText: String
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = SignalBoxPalette.CardMutedSurface,
        border = BorderStroke(1.dp, SignalBoxPalette.CardBorder.copy(alpha = 0.85f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Text(
                    text = appLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                )
            }
            Text(
                text = pathText,
                style = MaterialTheme.typography.bodySmall,
                color = SignalBoxPalette.InkPrimary
            )
        }
    }
}

@Composable
private fun StatusDetailRow(
    label: String,
    ready: Boolean,
    readyText: String,
    pendingText: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = SignalBoxPalette.InkSecondary
        )
        Text(
            text = if (ready) readyText else pendingText,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (ready) {
                SignalBoxPalette.StatusConnected
            } else {
                MaterialTheme.colorScheme.tertiary
            }
        )
    }
}
