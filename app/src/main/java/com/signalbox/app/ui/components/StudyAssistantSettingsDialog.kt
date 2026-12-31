package com.signalbox.app.ui.components

import android.app.Activity
import android.content.Intent
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.signalbox.app.BuildConfig
import com.signalbox.app.data.local.FloatingBallMode
import com.signalbox.app.data.local.FloatingBallSize
import com.signalbox.app.data.local.ReminderDeliveryMode
import com.signalbox.app.data.local.ReminderPreferences
import com.signalbox.app.data.local.StudyAssistantSettings
import com.signalbox.app.reminder.ReminderScheduler
import com.signalbox.app.util.NotificationPermissionHelper
import com.signalbox.app.ui.theme.SignalBoxPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private data class RingtoneOption(
    val title: String,
    val uriString: String
)

/**
 * 信标箱全屏设置页（iOS 分组磨砂风格 + 丝滑弹簧开关 + 交错淡入动画）：
 * 包含提醒方式/铃声音乐试听/QQ式震动弹窗、通知保活引导、小信箱悬浮球个性化、数据管理与版本更新。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudyAssistantSettingsDialog(
    settings: StudyAssistantSettings,
    reminderPreferences: ReminderPreferences = ReminderPreferences(),
    isXuexitongConnected: Boolean = false,
    historyCount: Int = 0,
    namingProfileLabel: String = "未配置学号/姓名",
    onSave: (StudyAssistantSettings) -> Unit,
    onSaveReminderPreferences: (ReminderPreferences) -> Unit = {},
    onOpenNotificationGuard: () -> Unit = {},
    onOpenNamingTool: () -> Unit = {},
    onClearStudyHistory: () -> Unit = {},
    onClearDemoSignals: () -> Unit = {},
    onDisconnectXuexitong: () -> Unit = {},
    onCheckUpdate: () -> Unit = {},
    onFeedback: (String) -> Unit = {},
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val isDark = isSystemInDarkTheme()
    val cardBg = if (isDark) Color(0xBD1E2533) else Color(0xCCFFFFFF)
    val cardBorder = if (isDark) Color(0x38FFFFFF) else Color(0xEBFFFFFF)
    val tipBg = if (isDark) Color(0x881E2E52) else Color(0xB8EEF4FF)
    val tipFg = if (isDark) Color(0xFFDCE6FF) else Color(0xFF1E3784)

    var defaultMode by remember(settings) { mutableStateOf(settings.defaultMode) }
    var ballSize by remember(settings) { mutableStateOf(settings.ballSize) }
    var opacity by remember(settings) { mutableFloatStateOf(settings.opacity) }
    var autoEdgeSnap by remember(settings) { mutableStateOf(settings.autoEdgeSnap) }
    var idleDimEnabled by remember(settings) { mutableStateOf(settings.idleDimEnabled) }
    var defaultFastMode by remember(settings) { mutableStateOf(settings.defaultFastMode) }

    var deliveryMode by remember(reminderPreferences) { mutableStateOf(reminderPreferences.deliveryMode) }
    var vibrateEnabled by remember(reminderPreferences) { mutableStateOf(reminderPreferences.vibrateEnabled) }
    var gentleSoundEnabled by remember(reminderPreferences) { mutableStateOf(reminderPreferences.gentleSoundEnabled) }
    var ringtoneUri by remember(reminderPreferences) { mutableStateOf(reminderPreferences.ringtoneUri) }
    var ringtoneTitle by remember(reminderPreferences) { mutableStateOf(reminderPreferences.ringtoneTitle) }

    var previewRingtone by remember { mutableStateOf<Ringtone?>(null) }
    var isPreviewing by remember { mutableStateOf(false) }

    fun stopPreview() {
        runCatching { previewRingtone?.stop() }
        previewRingtone = null
        isPreviewing = false
    }

    fun playPreview(uriString: String) {
        stopPreview()
        runCatching {
            val targetUri = uriString.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                ?: return
            val ringtone = RingtoneManager.getRingtone(context, targetUri) ?: return
            ringtone.audioAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            ringtone.play()
            previewRingtone = ringtone
            isPreviewing = true
        }.onFailure {
            onFeedback("试听失败，请换一个铃声")
        }
    }

    DisposableEffect(Unit) {
        onDispose { stopPreview() }
    }

    var builtInRingtones by remember {
        mutableStateOf(listOf(RingtoneOption(title = "系统默认闹铃", uriString = "")))
    }
    LaunchedEffect(context) {
        builtInRingtones = withContext(Dispatchers.IO) {
            loadSystemRingtoneOptions(context.applicationContext)
        }
    }

    val ringtonePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val picked = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            }
            if (picked != null) {
                ringtoneUri = picked.toString()
                val resolvedTitle = runCatching {
                    RingtoneManager.getRingtone(context, picked)?.getTitle(context)
                }.getOrNull()?.takeIf { it.isNotBlank() } ?: "自定义音乐/铃声"
                ringtoneTitle = resolvedTitle
                playPreview(ringtoneUri)
            }
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    var guardStatus by remember { mutableStateOf(NotificationPermissionHelper.readStatus(context)) }
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                guardStatus = NotificationPermissionHelper.readStatus(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val listenerEnabled = guardStatus.listenerEnabled

    fun currentReminderPrefs() = ReminderPreferences(
        deliveryMode = deliveryMode,
        vibrateEnabled = vibrateEnabled,
        ringtoneUri = ringtoneUri,
        ringtoneTitle = ringtoneTitle,
        gentleSoundEnabled = gentleSoundEnabled
    )

    Dialog(
        onDismissRequest = {
            stopPreview()
            onDismiss()
        },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false
        )
    ) {
        AppleFrostedBackdrop(modifier = Modifier.fillMaxSize(), darkTheme = isDark) {
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = if (isDark) Color(0x88141A24) else Color(0x88F4F7FC)
                    ),
                    title = { Text("设置", fontWeight = FontWeight.SemiBold) },
                    navigationIcon = {
                        TextButton(
                            onClick = {
                                stopPreview()
                                onDismiss()
                            }
                        ) { Text("取消") }
                    },
                    actions = {
                        Button(
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.padding(end = 10.dp),
                            onClick = {
                                stopPreview()
                                onSave(
                                    StudyAssistantSettings(
                                        enabled = true,
                                        defaultMode = defaultMode,
                                        ballSize = ballSize,
                                        opacity = opacity,
                                        autoEdgeSnap = autoEdgeSnap,
                                        idleDimEnabled = idleDimEnabled,
                                        defaultFastMode = defaultFastMode
                                    )
                                )
                                onSaveReminderPreferences(currentReminderPrefs())
                                onDismiss()
                            }
                        ) { Text("保存") }
                    }
                )
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // 0. 通知监听与超低功耗状态（参考 Apple Reminders / Things 3 分组总览）
                StaggeredSpringItem(index = 0) {
                    SettingsSectionCard(title = "通知监听与省电", cardBg = cardBg, borderColor = cardBorder) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                StatusBadgePill("监听", listenerEnabled, Modifier.weight(1f))
                                StatusBadgePill("弹窗", guardStatus.postNotificationsGranted, Modifier.weight(1f))
                                StatusBadgePill("省电", guardStatus.ignoringBatteryOptimizations, Modifier.weight(1f))
                            }
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = tipBg
                            ) {
                                Text(
                                    text = "• 极简省电引擎：系统过滤常驻通知 + 关键词预筛与 90 秒防抖 + 温和提醒合并唤醒 + 后台自动暂停时钟/WebView。\n" +
                                        "• 智能过滤：自动剥离 QQ/微信好友昵称，屏蔽纯闲聊与表情占位；免打扰群 @全体成员 仍可实时捕获。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = tipFg,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                            OutlinedButton(
                                onClick = onOpenNotificationGuard,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    if (listenerEnabled && guardStatus.isKeepAliveAndAlertReady) {
                                        "查看通知保活与 ${guardStatus.romVendor.displayName} 设置"
                                    } else {
                                        "一键配置通知监听与保活引导"
                                    }
                                )
                            }
                        }
                    }
                }

                // 1. 提醒方式与铃声设置（参考 TickTick Sounds & Notifications）
                StaggeredSpringItem(index = 1) {
                    SettingsSectionCard(title = "提醒、声音与振动", cardBg = cardBg, borderColor = cardBorder) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            ReminderDeliveryMode.entries.forEach { mode ->
                                val selected = deliveryMode == mode
                                Surface(
                                    onClick = { deliveryMode = mode },
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
                                    } else {
                                        Color.Transparent
                                    },
                                    border = BorderStroke(
                                        1.dp,
                                        if (selected) MaterialTheme.colorScheme.primary else Color(0x2294A3B8)
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = mode.label,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                text = mode.desc,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Text(
                                            text = if (selected) "已选" else "",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }

                            HorizontalDivider(color = Color(0x1894A3B8))

                            SettingsToggleRow(
                                title = "提醒时震动一下",
                                subtitle = "QQ 式横幅弹窗与强提醒到达时触发震动",
                                checked = vibrateEnabled,
                                onCheckedChange = { vibrateEnabled = it }
                            )

                            SettingsToggleRow(
                                title = "温和阶段提示音",
                                subtitle = "距截止较充裕时是否带声音提示",
                                checked = gentleSoundEnabled,
                                onCheckedChange = { gentleSoundEnabled = it }
                            )

                            HorizontalDivider(color = Color(0x1894A3B8))

                            Text(
                                text = "响铃音乐（当前：$ringtoneTitle）",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                builtInRingtones.forEach { option ->
                                    val selected = ringtoneUri == option.uriString
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                ringtoneUri = option.uriString
                                                ringtoneTitle = option.title
                                                playPreview(option.uriString)
                                            }
                                            .padding(vertical = 6.dp, horizontal = 4.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = option.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = if (selected) "✓ 当前" else "试听",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                                            putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM or RingtoneManager.TYPE_RINGTONE)
                                            putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "选择响铃音乐")
                                            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                                            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                                            ringtoneUri.takeIf { it.isNotBlank() }?.let {
                                                putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, Uri.parse(it))
                                            }
                                        }
                                        runCatching { ringtonePickerLauncher.launch(intent) }
                                            .onFailure { onFeedback("无法打开系统铃声选择器") }
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f)
                                ) { Text("更多手机音乐") }

                                FilledTonalButton(
                                    onClick = {
                                        if (isPreviewing) stopPreview() else playPreview(ringtoneUri)
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(0.7f)
                                ) { Text(if (isPreviewing) "停止" else "试听") }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilledTonalButton(
                                    onClick = {
                                        val sent = ReminderScheduler.sendTestPopupReminder(context, currentReminderPrefs())
                                        if (sent) {
                                            onFeedback("已发出测试弹窗${if (vibrateEnabled) "并震动一下" else ""}")
                                        } else {
                                            onFeedback("尚未开启通知权限，请先在上方通知保活引导中授权")
                                        }
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f)
                                ) { Text("测试弹窗提醒") }

                                OutlinedButton(
                                    onClick = onOpenNotificationGuard,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(if (listenerEnabled) "通知监听(已开)" else "通知保活引导")
                                }
                            }
                        }
                    }
                }

                // 2. 悬浮窗与 AI 学习助手（常开，无关闭开关；考试页自动隐藏）
                StaggeredSpringItem(index = 2) {
                    SettingsSectionCard(title = "悬浮窗与 AI 助手（Signal 思考模型）", cardBg = cardBg, borderColor = cardBorder) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = tipBg
                            ) {
                                Text(
                                    text = "• 悬浮窗常开，仅在信标箱内置学习通页面生效，不读取其他软件。\n" +
                                        "• 检测到考试页自动隐藏，绝不自动勾选或提交。\n" +
                                        "• 点球变形横向答案条 · 拖动贴边 · 长按菜单 · 双击切模式 · 滑边隐藏。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = tipFg,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("默认出答案模式", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilterChip(
                                        selected = defaultFastMode,
                                        onClick = { defaultFastMode = true },
                                        label = { Text("极速只看答案") }
                                    )
                                    FilterChip(
                                        selected = !defaultFastMode,
                                        onClick = { defaultFastMode = false },
                                        label = { Text("带解析") }
                                    )
                                }
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("默认模式", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf(FloatingBallMode.BALL, FloatingBallMode.TOOLBAR).forEach { mode ->
                                        FilterChip(
                                            selected = defaultMode == mode,
                                            onClick = { defaultMode = mode },
                                            label = { Text("${mode.label}模式") }
                                        )
                                    }
                                }
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("悬浮球大小", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FloatingBallSize.entries.forEach { size ->
                                        FilterChip(
                                            selected = ballSize == size,
                                            onClick = { ballSize = size },
                                            label = { Text(size.label) }
                                        )
                                    }
                                }
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("背景透明度", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium)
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

                            SettingsToggleRow(
                                title = "自动贴边停靠",
                                subtitle = "松手后靠向最近边缘，减少遮挡",
                                checked = autoEdgeSnap,
                                onCheckedChange = { autoEdgeSnap = it }
                            )

                            SettingsToggleRow(
                                title = "闲置低透明度",
                                subtitle = "停顿 3 秒自动变淡，不挡正文",
                                checked = idleDimEnabled,
                                onCheckedChange = { idleDimEnabled = it }
                            )
                        }
                    }
                }

                // 3. 命名模板、数据与学习通（参考 Apple Reminders Default List & TickTick Data Management）
                StaggeredSpringItem(index = 3) {
                    SettingsSectionCard(title = "数据、命名与学习通", cardBg = cardBg, borderColor = cardBorder) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onOpenNamingTool() }
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text("作业文件命名模板", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                    Text(
                                        text = namingProfileLabel,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text("去设置 ›", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            }
                            HorizontalDivider(color = Color(0x1894A3B8))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("学习通账号状态", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    text = if (isXuexitongConnected) "已连接（同步后自动清空演示项）" else "未连接",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (isXuexitongConnected) Color(0xFF0E9F7F) else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = onClearDemoSignals,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f)
                                ) { Text("清除演示待办") }

                                OutlinedButton(
                                    onClick = onClearStudyHistory,
                                    enabled = historyCount > 0,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f)
                                ) { Text("清历史 ($historyCount)") }
                            }
                            if (isXuexitongConnected) {
                                OutlinedButton(
                                    onClick = {
                                        onDisconnectXuexitong()
                                        onDismiss()
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text("退出学习通账号") }
                            }
                        }
                    }
                }

                // 4. 隐私、关于与更新
                StaggeredSpringItem(index = 4) {
                    SettingsSectionCard(title = "隐私说明与更新", cardBg = cardBg, borderColor = cardBorder) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = "通知监听、去重与提醒 100% 本地完成；APK 不内置任何大模型密钥，仅在你主动点击 AI 整理或小信箱解析时经自托管代理转发。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            HorizontalDivider(color = Color(0x1894A3B8))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text("信标箱 SignalBox", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                    Text("版本 v${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                FilledTonalButton(
                                    onClick = {
                                        onCheckUpdate()
                                        onDismiss()
                                    },
                                    shape = RoundedCornerShape(12.dp)
                                ) { Text("检查更新") }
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
private fun StatusBadgePill(
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier
) {
    val bg = if (active) Color(0xFFE3F7F2) else Color(0xFFF1F5F9)
    val fg = if (active) Color(0xFF0E7C66) else Color(0xFF64748B)
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = bg,
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(if (active) Color(0xFF0E9F7F) else Color(0xFF94A3B8))
            )
            Spacer(modifier = Modifier.size(5.dp))
            Text(
                text = if (active) "${label}已开" else "${label}未开",
                style = MaterialTheme.typography.labelSmall,
                color = fg,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    cardBg: Color,
    borderColor: Color = Color.White,
    content: @Composable () -> Unit
) {
    val shape = RoundedCornerShape(22.dp)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 8.dp)
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(
                    elevation = 6.dp,
                    shape = shape,
                    ambientColor = SignalBoxPalette.SoftShadowTint.copy(alpha = 0.14f),
                    spotColor = SignalBoxPalette.SoftShadowTint.copy(alpha = 0.10f)
                )
                .clip(shape)
                .background(cardBg)
                .border(
                    width = 1.dp,
                    brush = Brush.linearGradient(
                        colors = listOf(borderColor, SignalBoxPalette.GlassBorderBottom)
                    ),
                    shape = shape
                )
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                content()
            }
        }
    }
}

@Composable
private fun SettingsToggleRow(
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
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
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
        SignalSpringSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

private fun loadSystemRingtoneOptions(context: android.content.Context): List<RingtoneOption> {
    val list = mutableListOf(RingtoneOption(title = "系统默认闹铃", uriString = ""))
    runCatching {
        val manager = RingtoneManager(context).apply {
            setType(RingtoneManager.TYPE_ALARM)
        }
        manager.cursor?.use { cursor ->
            var added = 0
            while (cursor.moveToNext() && added < 5) {
                val title = cursor.getString(RingtoneManager.TITLE_COLUMN_INDEX)?.trim().orEmpty()
                val uri = manager.getRingtoneUri(cursor.position)?.toString().orEmpty()
                if (title.isNotBlank() && uri.isNotBlank() && list.none { it.uriString == uri }) {
                    list.add(RingtoneOption(title = title, uriString = uri))
                    added++
                }
            }
        }
    }
    return list
}
