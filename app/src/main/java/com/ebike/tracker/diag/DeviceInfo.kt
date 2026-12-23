package com.ebike.tracker.diag

import android.Manifest
import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import androidx.core.content.ContextCompat
import com.ebike.tracker.BuildConfig
import com.ebike.tracker.analysis.CornerConfig
import com.ebike.tracker.analysis.CornerGrouper
import org.json.JSONObject
import java.util.Locale
import java.util.TimeZone

object DeviceInfo {

    fun hasFineLocation(context: Context): Boolean = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_FINE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED

    fun hasNotificationPermission(context: Context): Boolean = if (Build.VERSION.SDK_INT >= 33) {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    } else {
        true
    }

    fun ignoringBatteryOptimizations(context: Context): Boolean = runCatching {
        context.getSystemService(PowerManager::class.java)
            .isIgnoringBatteryOptimizations(context.packageName)
    }.getOrDefault(false)

    fun backgroundRestricted(context: Context): Boolean = runCatching {
        context.getSystemService(ActivityManager::class.java).isBackgroundRestricted
    }.getOrDefault(false)

    fun deviceModel(): String = "${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})"

    /** One-block description used both in the event log and in summary.txt. */
    fun environmentSummary(context: Context): String = buildString {
        appendLine("设备: ${deviceModel()}")
        appendLine("系统: Android ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT}")
        appendLine(
            "App: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}), " +
                if (BuildConfig.DEBUG) "debug" else "release"
        )
        appendLine("时区: ${TimeZone.getDefault().id}, 语言: ${Locale.getDefault()}")
        appendLine(
            "权限: 精确位置=${hasFineLocation(context)}, " +
                "通知=${hasNotificationPermission(context)}"
        )
        appendLine(
            "后台: 忽略电池优化=${ignoringBatteryOptimizations(context)}, " +
                "系统后台受限=${backgroundRestricted(context)}"
        )
        append("高德地图 Key: ${if (BuildConfig.AMAP_KEY.isBlank()) "未配置（自绘轨迹）" else "已配置"}")
    }

    fun metadataJson(context: Context): String {
        val config = CornerConfig()
        val root = JSONObject().apply {
            put("exportedAt", System.currentTimeMillis())
            put(
                "app",
                JSONObject().apply {
                    put("package", BuildConfig.APPLICATION_ID)
                    put("versionName", BuildConfig.VERSION_NAME)
                    put("versionCode", BuildConfig.VERSION_CODE)
                    put("buildType", if (BuildConfig.DEBUG) "debug" else "release")
                    put("amapKeyConfigured", BuildConfig.AMAP_KEY.isNotBlank())
                }
            )
            put(
                "device",
                JSONObject().apply {
                    put("manufacturer", Build.MANUFACTURER)
                    put("brand", Build.BRAND)
                    put("model", Build.MODEL)
                    put("device", Build.DEVICE)
                    put("product", Build.PRODUCT)
                    put("androidRelease", Build.VERSION.RELEASE)
                    put("sdkInt", Build.VERSION.SDK_INT)
                    put("timezone", TimeZone.getDefault().id)
                    put("locale", Locale.getDefault().toString())
                }
            )
            put(
                "environment",
                JSONObject().apply {
                    put("fineLocationGranted", hasFineLocation(context))
                    put("notificationGranted", hasNotificationPermission(context))
                    put("ignoringBatteryOptimizations", ignoringBatteryOptimizations(context))
                    put("backgroundRestricted", backgroundRestricted(context))
                }
            )
            put(
                "cornerDetection",
                JSONObject().apply {
                    put("minTurnDeg", config.minTurnDeg)
                    put("minTurnRateDegPerSec", config.minTurnRateDegPerSec)
                    put("minDurationS", config.minDurationS)
                    put("maxDurationS", config.maxDurationS)
                    put("mergeGapS", config.mergeGapS)
                    put("maxAccuracyM", config.maxAccuracyM)
                    put("minApexSpeedMps", config.minApexSpeedMps)
                    put("groupMatchRadiusM", CornerGrouper.MATCH_RADIUS_M)
                    put("groupHeadingToleranceDeg", CornerGrouper.HEADING_TOLERANCE_DEG)
                }
            )
        }
        return root.toString(2)
    }
}
