package com.focuskrle.app.bridge

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.os.Build
import android.webkit.JavascriptInterface
import androidx.core.app.ActivityCompat
import com.focuskrle.app.PermissionsActivity
import com.focuskrle.app.blocker.PasswordVerifier
import com.focuskrle.app.data.FocusPreferences
import com.focuskrle.app.service.FocusMonitorService
import com.focuskrle.app.usage.InstalledAppsProvider
import com.focuskrle.app.usage.UsageTracker
import com.focuskrle.app.util.PermissionHelper

class FocusJsBridge(
    private val activity: Activity,
    private val prefs: FocusPreferences,
    private val usageTracker: UsageTracker
) {

    @JavascriptInterface
    fun loadState(): String = prefs.getRawStateJson().orEmpty()

    @JavascriptInterface
    fun saveState(json: String) {
        if (json.isBlank()) return
        prefs.saveRawStateJson(json)
        FocusMonitorService.startOrRefresh(activity)
    }

    @JavascriptInterface
    fun getTodayUsageJson(): String = usageTracker.getTodayUsageJson()

    @JavascriptInterface
    fun getUsageReportJson(period: String): String = usageTracker.getUsageReportJson(period)

    @JavascriptInterface
    fun getInstalledAppsJson(): String = InstalledAppsProvider.getLaunchableAppsJson(activity)

    @JavascriptInterface
    fun getAppIcon(packageName: String): String =
        InstalledAppsProvider.getAppIconBase64(activity, packageName)

    @JavascriptInterface
    fun getPermissionsJson(): String = PermissionHelper.toJsonString(activity)

    @JavascriptInterface
    fun openPermission(type: String) {
        activity.runOnUiThread {
            when (type) {
                "usage" -> activity.startActivity(PermissionHelper.usageAccessIntent())
                "accessibility" -> activity.startActivity(PermissionHelper.accessibilityIntent())
                "overlay" -> activity.startActivity(PermissionHelper.overlayIntent(activity))
                "appinfo" -> activity.startActivity(PermissionHelper.appInfoIntent(activity))
                "notifications" -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        !PermissionHelper.hasNotificationsPermission(activity)
                    ) {
                        ActivityCompat.requestPermissions(
                            activity,
                            arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                            REQ_POST_NOTIFICATIONS
                        )
                    } else {
                        activity.startActivity(PermissionHelper.notificationSettingsIntent(activity))
                    }
                }
                else -> activity.startActivity(Intent(activity, PermissionsActivity::class.java))
            }
        }
    }

    @JavascriptInterface
    fun sha256(input: String): String = PasswordVerifier.sha256Hex(input)

    @JavascriptInterface
    fun refreshService() {
        FocusMonitorService.startOrRefresh(activity)
    }

    companion object {
        const val REQ_POST_NOTIFICATIONS = 2001
    }
}
