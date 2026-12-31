package com.signalbox.app.ui.reminder

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.signalbox.app.MainActivity
import com.signalbox.app.SignalBoxApp
import com.signalbox.app.reminder.ReminderScheduler
import com.signalbox.app.ui.theme.SignalBoxTheme
import com.signalbox.domain.model.SignalItem
import com.signalbox.domain.model.SignalStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * 紧急时刻全屏高对比强提醒告警页：
 * 锁屏可唤醒、播放系统闹铃 + 节奏震动，展示超大字倒计时与三个快捷操作按钮。
 */
class StrongReminderActivity : ComponentActivity() {

    private var activeRingtone: Ringtone? = null
    private var activeVibrator: Vibrator? = null
    private var activeAudioFocusRequest: AudioFocusRequest? = null
    private var activeAlarmTimeoutJob: Job? = null

    private val audioFocusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        if (focusChange == AudioManager.AUDIOFOCUS_LOSS ||
            focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT
        ) {
            stopAlarmFeedback()
        }
    }

    private var currentSignalId: String = ""
    private var currentNotificationId: Int = -1
    private var activeLoadJob: Job? = null
    private var loadRequestId: Long = 0L
    private var reasonLabelState by mutableStateOf("临近截止强提醒")
    private var signalItemState by mutableStateOf<SignalItem?>(null)
    private var isLoadingSignal by mutableStateOf(true)
    private var isProcessingAction by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableLockScreenAlertWindow()
        readExtrasAndLoad(intent)

        setContent {
            SignalBoxTheme {
                StrongReminderScreen(
                    item = signalItemState,
                    reasonLabel = reasonLabelState,
                    isProcessing = isProcessingAction || isLoadingSignal || signalItemState == null,
                    onMarkCompleted = ::handleMarkCompleted,
                    onSnooze15Minutes = ::handleSnooze15Minutes,
                    onOpenSignalBox = ::handleOpenSignalBox
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readExtrasAndLoad(intent)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        stopAlarmFeedback()
    }

    override fun onDestroy() {
        stopAlarmFeedback()
        cancelRelatedNotification()
        super.onDestroy()
    }

    private fun enableLockScreenAlertWindow() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
    }

    private fun readExtrasAndLoad(intent: Intent?) {
        stopAlarmFeedback()
        cancelRelatedNotification()

        val incomingNotificationId = intent?.getIntExtra(ReminderScheduler.EXTRA_NOTIFICATION_ID, -1) ?: -1
        val signalId = intent?.getStringExtra(ReminderScheduler.EXTRA_SIGNAL_ID).orEmpty()
        if (signalId.isBlank()) {
            if (incomingNotificationId > 0) {
                runCatching {
                    NotificationManagerCompat.from(applicationContext).cancel(incomingNotificationId)
                }
            }
            finish()
            return
        }
        activeLoadJob?.cancel()
        val requestId = ++loadRequestId
        currentSignalId = signalId
        currentNotificationId = incomingNotificationId
        cancelRelatedNotification()

        reasonLabelState = intent?.getStringExtra(ReminderScheduler.EXTRA_REASON_LABEL)
            ?.takeIf { it.isNotBlank() }
            ?: "临近截止强提醒"
        signalItemState = null
        isLoadingSignal = true
        isProcessingAction = false

        val app = application as? SignalBoxApp
        if (app == null) {
            finish()
            return
        }

        activeLoadJob = lifecycleScope.launch {
            val loaded = try {
                withContext(Dispatchers.IO) {
                    app.repository.getSignalById(signalId)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (requestId != loadRequestId) return@launch
            isLoadingSignal = false
            if (loaded == null || loaded.status != SignalStatus.PENDING) {
                stopAlarmFeedback()
                cancelRelatedNotification()
                finish()
                return@launch
            }
            signalItemState = loaded
            startAlarmFeedback()
        }
    }

    private fun startAlarmFeedback() {
        stopAlarmFeedback()
        cancelRelatedNotification()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val alarmAudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        // 申请闹钟通道音频焦点，避免与通知音或其他媒体叠播
        runCatching {
            val audioManager = getSystemService(AudioManager::class.java)
            if (audioManager != null) {
                val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(alarmAudioAttributes)
                    .setAcceptsDelayedFocusGain(false)
                    .setWillPauseWhenDucked(false)
                    .setOnAudioFocusChangeListener(
                        audioFocusChangeListener,
                        Handler(Looper.getMainLooper())
                    )
                    .build()
                audioManager.requestAudioFocus(focusRequest)
                activeAudioFocusRequest = focusRequest
            }
        }

        val reminderPrefs = (application as? SignalBoxApp)?.reminderPreferencesStore?.settingsState?.value

        // 播放用户选定的铃声/音乐（未选或失效时回退系统默认闹铃）
        runCatching {
            val customUri = reminderPrefs?.ringtoneUri
                ?.takeIf { it.isNotBlank() }
                ?.let { runCatching { Uri.parse(it) }.getOrNull() }
            val defaultUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val candidateUri = customUri ?: defaultUri
            if (candidateUri != null) {
                val ringtone = RingtoneManager.getRingtone(applicationContext, candidateUri)
                    ?: defaultUri?.let { RingtoneManager.getRingtone(applicationContext, it) }
                if (ringtone != null) {
                    ringtone.audioAttributes = alarmAudioAttributes
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        ringtone.isLooping = true
                    }
                    ringtone.play()
                    activeRingtone = ringtone
                }
            }
        }

        // 启动节奏强震动（遵循用户在设置里的震动开关）
        if (reminderPrefs?.vibrateEnabled != false) {
            runCatching {
                val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    getSystemService(VibratorManager::class.java)?.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                }
                if (vibrator != null && vibrator.hasVibrator()) {
                    val timings = longArrayOf(0L, 550L, 280L, 550L, 280L, 800L, 600L)
                    val amplitudes = intArrayOf(0, 255, 0, 220, 0, 255, 0)
                    val effect = if (vibrator.hasAmplitudeControl()) {
                        VibrationEffect.createWaveform(timings, amplitudes, 0)
                    } else {
                        VibrationEffect.createWaveform(timings, 0)
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        val attrs = VibrationAttributes.Builder()
                            .setUsage(VibrationAttributes.USAGE_ALARM)
                            .build()
                        vibrator.vibrate(effect, attrs)
                    } else {
                        @Suppress("DEPRECATION")
                        vibrator.vibrate(effect, alarmAudioAttributes)
                    }
                    activeVibrator = vibrator
                }
            }
        }

        // 90 秒自动超时停止铃声与震动并释放常亮锁
        activeAlarmTimeoutJob = lifecycleScope.launch {
            delay(ALARM_AUTO_STOP_TIMEOUT_MS)
            activeAlarmTimeoutJob = null
            stopAlarmFeedback()
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    private fun stopAlarmFeedback() {
        activeAlarmTimeoutJob?.cancel()
        activeAlarmTimeoutJob = null
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        runCatching { activeRingtone?.stop() }
        activeRingtone = null
        runCatching { activeVibrator?.cancel() }
        activeVibrator = null
        val focusRequest = activeAudioFocusRequest
        activeAudioFocusRequest = null
        if (focusRequest != null) {
            runCatching {
                getSystemService(AudioManager::class.java)?.abandonAudioFocusRequest(focusRequest)
            }
        }
    }

    private fun cancelRelatedNotification() {
        if (currentNotificationId > 0) {
            runCatching {
                NotificationManagerCompat.from(applicationContext).cancel(currentNotificationId)
            }
        }
        if (currentSignalId.isNotBlank()) {
            ReminderScheduler.cancelNotificationsForSignal(applicationContext, currentSignalId)
        }
    }

    private fun handleMarkCompleted() {
        if (isProcessingAction || isLoadingSignal) return
        val targetItem = signalItemState ?: return
        val signalId = targetItem.id
        val requestId = loadRequestId
        isProcessingAction = true
        stopAlarmFeedback()
        cancelRelatedNotification()

        val app = application as? SignalBoxApp
        if (signalId.isBlank() || app == null) {
            if (requestId == loadRequestId) finish()
            return
        }

        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO + NonCancellable) {
                    ReminderScheduler.cancelSnoozeAlarm(applicationContext, signalId)
                    app.repository.markCompletedIfPending(signalId)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 忽略单次写库异常，确保告警页正常收尾
            } finally {
                if (requestId == loadRequestId) {
                    finish()
                }
            }
        }
    }

    private fun handleSnooze15Minutes() {
        if (isProcessingAction || isLoadingSignal) return
        val targetItem = signalItemState ?: return
        val signalId = targetItem.id
        isProcessingAction = true
        stopAlarmFeedback()
        cancelRelatedNotification()

        if (signalId.isNotBlank()) {
            ReminderScheduler.scheduleSnoozeAlarm(
                context = applicationContext,
                signalId = signalId,
                snoozeMinutes = 15
            )
        }
        finish()
    }

    private fun handleOpenSignalBox() {
        if (isProcessingAction) return
        isProcessingAction = true
        stopAlarmFeedback()
        cancelRelatedNotification()

        val launchMainAndFinish = {
            val intent = Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            runCatching { startActivity(intent) }
            finish()
        }

        val keyguardManager = getSystemService(KeyguardManager::class.java)
        if (keyguardManager != null && keyguardManager.isKeyguardLocked) {
            val requested = runCatching {
                keyguardManager.requestDismissKeyguard(
                    this,
                    object : KeyguardManager.KeyguardDismissCallback() {
                        override fun onDismissSucceeded() {
                            runOnUiThread {
                                if (!isFinishing && !isDestroyed) {
                                    launchMainAndFinish()
                                }
                            }
                        }

                        override fun onDismissCancelled() {
                            runOnUiThread {
                                if (!isFinishing && !isDestroyed) {
                                    isProcessingAction = false
                                }
                            }
                        }

                        override fun onDismissError() {
                            runOnUiThread {
                                if (!isFinishing && !isDestroyed) {
                                    isProcessingAction = false
                                }
                            }
                        }
                    }
                )
            }.isSuccess
            if (!requested) {
                isProcessingAction = false
            }
        } else {
            launchMainAndFinish()
        }
    }

    companion object {
        private const val ALARM_AUTO_STOP_TIMEOUT_MS = 60_000L

        fun createIntent(
            context: Context,
            signalId: String,
            reasonLabel: String,
            notificationId: Int
        ): Intent {
            return Intent(context, StrongReminderActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(ReminderScheduler.EXTRA_SIGNAL_ID, signalId)
                putExtra(ReminderScheduler.EXTRA_REASON_LABEL, reasonLabel)
                putExtra(ReminderScheduler.EXTRA_NOTIFICATION_ID, notificationId)
            }
        }
    }
}

private val strongDeadlineFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

@Composable
private fun StrongReminderScreen(
    item: SignalItem?,
    reasonLabel: String,
    isProcessing: Boolean,
    onMarkCompleted: () -> Unit,
    onSnooze15Minutes: () -> Unit,
    onOpenSignalBox: () -> Unit
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                now = LocalDateTime.now()
                delay(30_000L)
            }
        }
    }

    val backgroundBrush = remember {
        Brush.verticalGradient(
            colors = listOf(
                Color(0xFF1A070C),
                Color(0xFF330C17),
                Color(0xFF140910)
            )
        )
    }

    val countdownHeadline = remember(item?.deadline, now) {
        formatCountdownHeadline(item?.deadline, now)
    }
    val isOverdue = item?.deadline?.let { !it.isAfter(now) } == true

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(backgroundBrush)
            .safeDrawingPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 22.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = Color(0xFFFF3B5C)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(Color.White)
                            )
                            Text(
                                text = "信标箱 · 紧急强提醒",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = Color.White.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.28f))
                    ) {
                        Text(
                            text = reasonLabel,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFFFFD6DD),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = countdownHeadline,
                    fontSize = 36.sp,
                    lineHeight = 44.sp,
                    fontWeight = FontWeight.Black,
                    color = if (isOverdue) Color(0xFFFF6B81) else Color(0xFFFFCF56)
                )

                Text(
                    text = item?.title ?: "正在加载紧急待办…",
                    fontSize = 28.sp,
                    lineHeight = 36.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color.White
                )

                if (item != null) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = Color.White.copy(alpha = 0.10f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.20f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            val groupLabel = item.courseOrGroup.ifBlank { item.type.displayName }
                            StrongDetailRow(
                                label = "课程 / 来源",
                                value = "$groupLabel · ${item.sources.joinToString(" + ") { it.displayName }}"
                            )
                            val deadlineStr = item.deadline?.format(strongDeadlineFormatter)
                                ?: item.deadlineText?.takeIf { it.isNotBlank() }
                                ?: "未设置具体截止时间"
                            StrongDetailRow(
                                label = "截止时间",
                                value = deadlineStr
                            )

                            val methodPart = buildList {
                                item.submissionInfo.method?.takeIf { it.isNotBlank() }?.let { add(it) }
                                item.submissionInfo.target?.takeIf { it.isNotBlank() }?.let { add(it) }
                            }.joinToString(" · ")
                            if (methodPart.isNotBlank()) {
                                StrongDetailRow(label = "提交方式", value = methodPart)
                            }
                            item.submissionInfo.namingTemplate?.takeIf { it.isNotBlank() }?.let { naming ->
                                StrongDetailRow(label = "命名格式", value = naming)
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(
                    onClick = onMarkCompleted,
                    enabled = !isProcessing,
                    shape = RoundedCornerShape(18.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF10B981),
                        contentColor = Color.White
                    ),
                    contentPadding = PaddingValues(vertical = 16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "我已提交，标记完成",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Button(
                    onClick = onSnooze15Minutes,
                    enabled = !isProcessing,
                    shape = RoundedCornerShape(18.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFFF5A36),
                        contentColor = Color.White
                    ),
                    contentPadding = PaddingValues(vertical = 15.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "15 分钟后再强提醒（小睡）",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                OutlinedButton(
                    onClick = onOpenSignalBox,
                    enabled = !isProcessing,
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.5.dp, Color.White.copy(alpha = 0.45f)),
                    contentPadding = PaddingValues(vertical = 14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "进入信标箱查看",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                }
            }
        }
    }
}

@Composable
private fun StrongDetailRow(
    label: String,
    value: String
) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = Color(0xFFFFC2CC)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.SemiBold,
            color = Color.White
        )
    }
}

private fun formatCountdownHeadline(
    deadline: LocalDateTime?,
    now: LocalDateTime
): String {
    if (deadline == null) return "自定义强提醒已到点"
    if (!deadline.isAfter(now)) return "已逾期，请立即提交"

    val totalMinutes = Duration.between(now, deadline).toMinutes().coerceAtLeast(1L)
    val days = totalMinutes / (24L * 60L)
    val hours = (totalMinutes % (24L * 60L)) / 60L
    val minutes = totalMinutes % 60L

    return when {
        days > 0L -> "距截止仅剩 ${days} 天 ${hours} 小时"
        hours > 0L && minutes > 0L -> "距截止仅剩 ${hours} 小时 ${minutes} 分"
        hours > 0L -> "距截止仅剩 ${hours} 小时"
        else -> "距截止仅剩 ${minutes} 分钟"
    }
}
