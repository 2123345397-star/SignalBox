package com.signalbox.app.util

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.service.notification.NotificationListenerService
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.signalbox.app.service.SignalNotificationListenerService
import java.util.Locale

enum class RomVendor(
    val displayName: String,
    val autoStartHint: String
) {
    HUAWEI_HONOR(
        displayName = "华为 / 荣耀",
        autoStartHint = "在「应用启动管理」中关闭自动管理，手动允许自启动与后台活动"
    ),
    XIAOMI_REDMI(
        displayName = "小米 / 红米",
        autoStartHint = "在「自启动管理」开启信标箱，并将省电策略设为「无限制」"
    ),
    OPPO_REALME_ONEPLUS(
        displayName = "OPPO / 一加 / realme",
        autoStartHint = "在「自启动管理」开启信标箱，并将耗电管理设为允许完全后台行为"
    ),
    VIVO_IQOO(
        displayName = "vivo / iQOO",
        autoStartHint = "在「自启动」开启信标箱，并允许后台高耗电以防监听被系统回收"
    ),
    SAMSUNG(
        displayName = "三星",
        autoStartHint = "在「电池 → 后台使用限制」中将信标箱加入「不受限制」应用列表"
    ),
    OTHER(
        displayName = "通用 Android",
        autoStartHint = "请在系统应用详情中允许后台运行，并将电池优化设为「不受限制」"
    )
}

data class NotificationGuardStatus(
    val listenerEnabled: Boolean,
    val postNotificationsGranted: Boolean,
    val ignoringBatteryOptimizations: Boolean,
    val romVendor: RomVendor,
    val chatDetailGuideConfirmed: Boolean
) {
    val isKeepAliveAndAlertReady: Boolean
        get() = ignoringBatteryOptimizations && postNotificationsGranted
}

object NotificationPermissionHelper {

    private const val PREFS_NAME = "signalbox_notification_guard"
    private const val KEY_CHAT_DETAIL_GUIDE_CONFIRMED = "chat_detail_guide_confirmed"
    private const val KEY_ONBOARDING_DISMISSED = "onboarding_dismissed"
    private const val SETTING_ENABLED_NOTIFICATION_LISTENERS = "enabled_notification_listeners"

    fun readStatus(context: Context): NotificationGuardStatus {
        return NotificationGuardStatus(
            listenerEnabled = isNotificationListenerEnabled(context),
            postNotificationsGranted = isPostNotificationsGranted(context),
            ignoringBatteryOptimizations = isIgnoringBatteryOptimizations(context),
            romVendor = detectRomVendor(),
            chatDetailGuideConfirmed = isChatDetailGuideConfirmed(context)
        )
    }

    fun isNotificationListenerEnabled(context: Context): Boolean {
        return runCatching {
            val enabledFlat = Settings.Secure.getString(
                context.contentResolver,
                SETTING_ENABLED_NOTIFICATION_LISTENERS
            ).orEmpty()
            if (enabledFlat.isBlank()) return false

            val target = ComponentName(
                context.applicationContext,
                SignalNotificationListenerService::class.java
            )
            enabledFlat.split(':').any { rawEntry ->
                val component = ComponentName.unflattenFromString(rawEntry.trim()) ?: return@any false
                component.packageName == target.packageName && component.className == target.className
            }
        }.getOrDefault(false)
    }

    fun isPostNotificationsGranted(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val runtimeGranted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!runtimeGranted) return false
        }
        return runCatching {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }.getOrDefault(false)
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val powerManager = context.getSystemService(PowerManager::class.java) ?: return false
        return runCatching {
            powerManager.isIgnoringBatteryOptimizations(context.packageName)
        }.getOrDefault(false)
    }

    fun detectRomVendor(): RomVendor {
        val manufacturer = Build.MANUFACTURER.orEmpty().lowercase(Locale.ROOT)
        val brand = Build.BRAND.orEmpty().lowercase(Locale.ROOT)
        val fingerprint = "$manufacturer $brand"

        return when {
            "huawei" in fingerprint || "honor" in fingerprint || "harmony" in fingerprint ->
                RomVendor.HUAWEI_HONOR

            "xiaomi" in fingerprint || "redmi" in fingerprint || "poco" in fingerprint || "blackshark" in fingerprint ->
                RomVendor.XIAOMI_REDMI

            "oppo" in fingerprint || "realme" in fingerprint || "oneplus" in fingerprint ->
                RomVendor.OPPO_REALME_ONEPLUS

            "vivo" in fingerprint || "iqoo" in fingerprint ->
                RomVendor.VIVO_IQOO

            "samsung" in fingerprint ->
                RomVendor.SAMSUNG

            else -> RomVendor.OTHER
        }
    }

    fun openNotificationListenerSettings(context: Context): Boolean {
        val primary = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        return startIntentSafely(context, primary) || openAppDetailsSettings(context)
    }

    fun openAppNotificationSettings(context: Context): Boolean {
        val primary = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        }
        return startIntentSafely(context, primary) || openAppDetailsSettings(context)
    }

    fun openBatteryOptimizationSettings(context: Context): Boolean {
        val primary = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        return startIntentSafely(context, primary) || openAppDetailsSettings(context)
    }

    fun openRomAutoStartSettings(context: Context): Boolean {
        val candidates = romAutoStartCandidates(detectRomVendor())
        for (component in candidates) {
            val intent = Intent().setComponent(component)
            if (startIntentSafely(context, intent)) {
                return true
            }
        }
        return openAppDetailsSettings(context)
    }

    fun openAppDetailsSettings(context: Context): Boolean {
        val fallback = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null)
        )
        return startIntentSafely(context, fallback)
    }

    fun requestListenerRebind(context: Context) {
        if (!isNotificationListenerEnabled(context)) return
        runCatching {
            val component = ComponentName(
                context.applicationContext,
                SignalNotificationListenerService::class.java
            )
            NotificationListenerService.requestRebind(component)
        }
    }

    fun isChatDetailGuideConfirmed(context: Context): Boolean {
        return prefs(context).getBoolean(KEY_CHAT_DETAIL_GUIDE_CONFIRMED, false)
    }

    fun setChatDetailGuideConfirmed(context: Context, confirmed: Boolean) {
        prefs(context).edit().putBoolean(KEY_CHAT_DETAIL_GUIDE_CONFIRMED, confirmed).apply()
    }

    fun isOnboardingDismissed(context: Context): Boolean {
        return prefs(context).getBoolean(KEY_ONBOARDING_DISMISSED, false)
    }

    fun setOnboardingDismissed(context: Context, dismissed: Boolean) {
        prefs(context).edit().putBoolean(KEY_ONBOARDING_DISMISSED, dismissed).apply()
    }

    private fun prefs(context: Context): SharedPreferences {
        return context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    private fun startIntentSafely(context: Context, intent: Intent): Boolean {
        return runCatching {
            val launchIntent = Intent(intent).apply {
                if (context !is Activity) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            context.startActivity(launchIntent)
            true
        }.getOrDefault(false)
    }

    private fun romAutoStartCandidates(vendor: RomVendor): List<ComponentName> = when (vendor) {
        RomVendor.HUAWEI_HONOR -> listOf(
            ComponentName(
                "com.huawei.systemmanager",
                "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"
            ),
            ComponentName(
                "com.huawei.systemmanager",
                "com.huawei.systemmanager.appcontrol.activity.StartupAppControlActivity"
            ),
            ComponentName(
                "com.huawei.systemmanager",
                "com.huawei.systemmanager.optimize.process.ProtectActivity"
            ),
            ComponentName(
                "com.hihonor.systemmanager",
                "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity"
            )
        )

        RomVendor.XIAOMI_REDMI -> listOf(
            ComponentName(
                "com.miui.securitycenter",
                "com.miui.permcenter.autostart.AutoStartManagementActivity"
            ),
            ComponentName(
                "com.miui.securitycenter",
                "com.miui.powercenter.PowerSettings"
            )
        )

        RomVendor.OPPO_REALME_ONEPLUS -> listOf(
            ComponentName(
                "com.coloros.safecenter",
                "com.coloros.safecenter.permission.startup.StartupAppListActivity"
            ),
            ComponentName(
                "com.coloros.safecenter",
                "com.coloros.safecenter.startupapp.StartupAppListActivity"
            ),
            ComponentName(
                "com.oplus.safecenter",
                "com.oplus.safecenter.permission.startup.StartupAppListActivity"
            ),
            ComponentName(
                "com.oppo.safe",
                "com.oppo.safe.permission.startup.StartupAppListActivity"
            ),
            ComponentName(
                "com.oneplus.security",
                "com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity"
            )
        )

        RomVendor.VIVO_IQOO -> listOf(
            ComponentName(
                "com.iqoo.secure",
                "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity"
            ),
            ComponentName(
                "com.iqoo.secure",
                "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager"
            ),
            ComponentName(
                "com.vivo.permissionmanager",
                "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"
            )
        )

        RomVendor.SAMSUNG -> listOf(
            ComponentName(
                "com.samsung.android.lool",
                "com.samsung.android.sm.battery.ui.BatteryActivity"
            ),
            ComponentName(
                "com.samsung.android.sm",
                "com.samsung.android.sm.battery.ui.BatteryActivity"
            )
        )

        RomVendor.OTHER -> emptyList()
    }
}
