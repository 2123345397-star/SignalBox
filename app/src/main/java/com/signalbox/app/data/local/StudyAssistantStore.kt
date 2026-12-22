package com.signalbox.app.data.local

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class FloatingBallMode(val label: String) {
    BALL("小球"),
    TOOLBAR("工具栏"),
    HIDDEN("隐藏")
}

enum class FloatingBallSize(val label: String, val sizeDp: Int) {
    SMALL("小", 46),
    MEDIUM("中", 54),
    LARGE("大", 62)
}

data class StudyAssistantSettings(
    val enabled: Boolean = true,
    val defaultMode: FloatingBallMode = FloatingBallMode.BALL,
    val ballSize: FloatingBallSize = FloatingBallSize.MEDIUM,
    val opacity: Float = 0.78f,
    val autoEdgeSnap: Boolean = true,
    val idleDimEnabled: Boolean = true,
    val defaultFastMode: Boolean = true
) {
    val isReady: Boolean
        get() = true
}

/**
 * 学习通小信箱助手本地偏好存储（悬浮窗常开，纯本地保存个性化参数，考试页仍强制隐藏）。
 */
class StudyAssistantStore(context: Context) {

    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    private val _settingsState = MutableStateFlow(loadSettings())
    val settingsState: StateFlow<StudyAssistantSettings> = _settingsState.asStateFlow()

    @Synchronized
    fun saveSettings(settings: StudyAssistantSettings) {
        val normalizedMode = if (settings.defaultMode == FloatingBallMode.HIDDEN) {
            FloatingBallMode.BALL
        } else {
            settings.defaultMode
        }
        val normalized = settings.copy(
            enabled = true,
            defaultMode = normalizedMode,
            opacity = settings.opacity.coerceIn(0.25f, 0.95f)
        )
        prefs.edit()
            .putBoolean(KEY_ENABLED, true)
            .putString(KEY_DEFAULT_MODE, normalized.defaultMode.name)
            .putString(KEY_BALL_SIZE, normalized.ballSize.name)
            .putFloat(KEY_OPACITY, normalized.opacity)
            .putBoolean(KEY_AUTO_EDGE_SNAP, normalized.autoEdgeSnap)
            .putBoolean(KEY_IDLE_DIM, normalized.idleDimEnabled)
            .putBoolean(KEY_DEFAULT_FAST_MODE, normalized.defaultFastMode)
            .remove(KEY_LEGACY_TOKEN)
            .apply()
        _settingsState.value = normalized
    }

    private fun loadSettings(): StudyAssistantSettings {
        val mode = runCatching {
            FloatingBallMode.valueOf(prefs.getString(KEY_DEFAULT_MODE, FloatingBallMode.BALL.name).orEmpty())
        }.getOrDefault(FloatingBallMode.BALL).let {
            if (it == FloatingBallMode.HIDDEN) FloatingBallMode.BALL else it
        }
        val size = runCatching {
            FloatingBallSize.valueOf(prefs.getString(KEY_BALL_SIZE, FloatingBallSize.MEDIUM.name).orEmpty())
        }.getOrDefault(FloatingBallSize.MEDIUM)
        return StudyAssistantSettings(
            enabled = true,
            defaultMode = mode,
            ballSize = size,
            opacity = prefs.getFloat(KEY_OPACITY, 0.78f).coerceIn(0.25f, 0.95f),
            autoEdgeSnap = prefs.getBoolean(KEY_AUTO_EDGE_SNAP, true),
            idleDimEnabled = prefs.getBoolean(KEY_IDLE_DIM, true),
            defaultFastMode = prefs.getBoolean(KEY_DEFAULT_FAST_MODE, true)
        )
    }

    companion object {
        private const val PREFS_NAME = "signalbox_study_assistant"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_DEFAULT_MODE = "default_mode"
        private const val KEY_BALL_SIZE = "ball_size"
        private const val KEY_OPACITY = "opacity"
        private const val KEY_AUTO_EDGE_SNAP = "auto_edge_snap"
        private const val KEY_IDLE_DIM = "idle_dim"
        private const val KEY_DEFAULT_FAST_MODE = "default_fast_mode"
        private const val KEY_LEGACY_TOKEN = "encrypted_access_token"
    }
}
