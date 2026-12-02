package com.focuskrle.app.usage

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import com.focuskrle.app.blocker.ShortVideoRules
import com.focuskrle.app.data.AppRule
import com.focuskrle.app.data.DateUtil
import com.focuskrle.app.data.FocusPreferences
import com.focuskrle.app.util.PermissionHelper
import org.json.JSONArray
import org.json.JSONObject

data class ScreenTimeSummary(
    val totalMinutes: Int,
    val topAppName: String,
    val topAppMinutes: Int,
    val focusMinutes: Int
)

class UsageTracker(
    private val context: Context,
    private val prefs: FocusPreferences
) {
    private val usageStatsManager: UsageStatsManager? =
        context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager

    /**
     * Computes exact foreground milliseconds per package since local midnight using UsageEvents.
     * UsageEvents is far more accurate for "today" than queryUsageStats(INTERVAL_DAILY),
     * which often mixes UTC/rolling 24h buckets across Android OEMs.
     */
    fun getTodayPackageMinutes(): Map<String, Int> {
        if (!PermissionHelper.hasUsageAccess(context) || usageStatsManager == null) {
            return emptyMap()
        }

        val startMs = DateUtil.startOfTodayMillis()
        val nowMs = System.currentTimeMillis()
        if (nowMs <= startMs) return emptyMap()

        val events = usageStatsManager.queryEvents(startMs, nowMs) ?: return emptyMap()
        val event = UsageEvents.Event()

        val activeStartByPkg = HashMap<String, Long>()
        val totalMsByPkg = HashMap<String, Long>()

        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            val pkg = event.packageName ?: continue
            when (event.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED,
                UsageEvents.Event.MOVE_TO_FOREGROUND -> {
                    activeStartByPkg[pkg] = event.timeStamp
                }
                UsageEvents.Event.ACTIVITY_PAUSED,
                UsageEvents.Event.MOVE_TO_BACKGROUND,
                UsageEvents.Event.ACTIVITY_STOPPED -> {
                    val started = activeStartByPkg.remove(pkg)
                    if (started != null && event.timeStamp > started) {
                        totalMsByPkg[pkg] = (totalMsByPkg[pkg] ?: 0L) + (event.timeStamp - started)
                    }
                }
            }
        }

        // Count currently open foreground app up to now
        for ((pkg, started) in activeStartByPkg) {
            if (nowMs > started) {
                totalMsByPkg[pkg] = (totalMsByPkg[pkg] ?: 0L) + (nowMs - started)
            }
        }

        val out = HashMap<String, Int>(totalMsByPkg.size)
        for ((pkg, ms) in totalMsByPkg) {
            val mins = (ms / 60000L).toInt()
            if (mins > 0) out[pkg] = mins
        }
        return out
    }

    fun getUsedMinutesForApp(rule: AppRule, pkgMinutes: Map<String, Int>): Int {
        if (rule.type == "short") {
            val nativeShort = prefs.getShortVideoMinutesToday(rule.id)
            if (nativeShort > 0) return nativeShort
            // Standalone short-video apps (e.g. Moj, Josh) also get UsageStats time
            val isEmbeddedShort = ShortVideoRules.RULES.any { sr ->
                sr.defaultAppId == rule.id || sr.appNames.any { it.equals(rule.name, ignoreCase = true) }
            }
            if (!isEmbeddedShort && rule.pkg != null) {
                return pkgMinutes[rule.pkg] ?: 0
            }
            return nativeShort
        }

        val pkg = rule.pkg ?: return 0
        return pkgMinutes[pkg] ?: 0
    }

    fun getTodayUsageByAppId(): Map<String, Int> {
        val pkgMinutes = getTodayPackageMinutes()
        val result = HashMap<String, Int>()
        for (rule in prefs.getAppRules()) {
            result[rule.id] = getUsedMinutesForApp(rule, pkgMinutes)
        }
        return result
    }

    fun getTodayUsageJson(): String {
        val pkgMinutes = getTodayPackageMinutes()
        val byId = JSONObject()
        for (rule in prefs.getAppRules()) {
            byId.put(rule.id, getUsedMinutesForApp(rule, pkgMinutes))
        }

        val byPkg = JSONObject()
        for ((pkg, min) in pkgMinutes) {
            byPkg.put(pkg, min)
        }

        val summary = getScreenTimeSummary(pkgMinutes)
        return JSONObject().apply {
            put("date", DateUtil.todayStr())
            put("hasUsageAccess", PermissionHelper.hasUsageAccess(context))
            put("byId", byId)
            put("byPkg", byPkg)
            put("totalMinutes", summary.totalMinutes)
            put("topAppName", summary.topAppName)
            put("topAppMinutes", summary.topAppMinutes)
            put("focusMinutes", summary.focusMinutes)
        }.toString()
    }

    fun getScreenTimeSummary(cachedPkgMinutes: Map<String, Int>? = null): ScreenTimeSummary {
        val pkgMinutes = cachedPkgMinutes ?: getTodayPackageMinutes()
        val ownPkg = context.packageName

        var totalMin = 0
        var topPkg: String? = null
        var topMin = 0

        for ((pkg, min) in pkgMinutes) {
            if (pkg == ownPkg) continue
            totalMin += min
            if (min > topMin) {
                topMin = min
                topPkg = pkg
            }
        }

        val topName = if (topPkg != null) resolveAppLabel(topPkg) else "-"
        val focusMin = prefs.getTodayFocusMinutes()
        return ScreenTimeSummary(
            totalMinutes = totalMin,
            topAppName = topName,
            topAppMinutes = topMin,
            focusMinutes = focusMin
        )
    }

    private fun resolveAppLabel(packageName: String): String {
        prefs.findAppForPackage(packageName)?.let { return it.name }
        return try {
            val pm = context.packageManager
            val info = pm.getApplicationInfo(packageName, 0)
            pm.getApplicationLabel(info).toString()
        } catch (_: PackageManager.NameNotFoundException) {
            packageName.substringAfterLast('.')
        }
    }
}
