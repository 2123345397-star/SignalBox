package com.signalbox.app.data.local

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ReminderDeliveryMode(val label: String, val desc: String) {
    RING_AND_POPUP("响铃 + 弹窗", "临近截止响铃并弹出横幅提醒"),
    RING_ONLY("响铃提醒", "全屏闹铃播放选定铃声/音乐"),
    POPUP_ONLY("弹窗提醒（QQ式）", "顶部横幅弹窗，配合轻震动")
}

data class ReminderPreferences(
    val deliveryMode: ReminderDeliveryMode = ReminderDeliveryMode.RING_AND_POPUP,
    val vibrateEnabled: Boolean = true,
    val ringtoneUri: String = "",
    val ringtoneTitle: String = "系统默认闹铃",
    val gentleSoundEnabled: Boolean = true
)

/**
 * 本地提醒方式、铃声音乐与震动偏好存储（SharedPreferences MODE_PRIVATE）。
 */
class ReminderPreferencesStore(context: Context) {

    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    private val _settingsState = MutableStateFlow(load())
    val settingsState: StateFlow<ReminderPreferences> = _settingsState.asStateFlow()

    @Synchronized
    fun save(settings: ReminderPreferences) {
        val normalized = settings.copy(
            ringtoneUri = settings.ringtoneUri.trim(),
            ringtoneTitle = settings.ringtoneTitle.trim().ifBlank { "系统默认闹铃" }
        )
        prefs.edit()
            .putString(KEY_DELIVERY_MODE, normalized.deliveryMode.name)
            .putBoolean(KEY_VIBRATE, normalized.vibrateEnabled)
            .putString(KEY_RINGTONE_URI, normalized.ringtoneUri)
            .putString(KEY_RINGTONE_TITLE, normalized.ringtoneTitle)
            .putBoolean(KEY_GENTLE_SOUND, normalized.gentleSoundEnabled)
            .apply()
        _settingsState.value = normalized
    }

    private fun load(): ReminderPreferences {
        val mode = runCatching {
            ReminderDeliveryMode.valueOf(
                prefs.getString(KEY_DELIVERY_MODE, ReminderDeliveryMode.RING_AND_POPUP.name).orEmpty()
            )
        }.getOrDefault(ReminderDeliveryMode.RING_AND_POPUP)
        return ReminderPreferences(
            deliveryMode = mode,
            vibrateEnabled = prefs.getBoolean(KEY_VIBRATE, true),
            ringtoneUri = prefs.getString(KEY_RINGTONE_URI, "").orEmpty(),
            ringtoneTitle = prefs.getString(KEY_RINGTONE_TITLE, "系统默认闹铃").orEmpty().ifBlank { "系统默认闹铃" },
            gentleSoundEnabled = prefs.getBoolean(KEY_GENTLE_SOUND, true)
        )
    }

    companion object {
        private const val PREFS_NAME = "signalbox_reminder_prefs"
        private const val KEY_DELIVERY_MODE = "delivery_mode"
        private const val KEY_VIBRATE = "vibrate_enabled"
        private const val KEY_RINGTONE_URI = "ringtone_uri"
        private const val KEY_RINGTONE_TITLE = "ringtone_title"
        private const val KEY_GENTLE_SOUND = "gentle_sound_enabled"
    }
}
