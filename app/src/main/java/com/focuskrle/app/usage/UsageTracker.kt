package com.focuskrle.app.usage

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.focuskrle.app.blocker.ShortVideoRules
import com.focuskrle.app.data.AppRule
import com.focuskrle.app.data.DateUtil
import com.focuskrle.app.data.FocusPreferences
import com.focuskrle.app.util.PermissionHelper
import org.json.JSONArray
import org.json.JSONObject

data class ScreenTimeSummary(
    val totalSeconds: Long,
    val totalMinutes: Int,
    val topAppName: String,
    val topAppSeconds: Long,
    val topAppMinutes: Int,
    val topAppsList: List<Pair<String, Long>>,
    val focusMinutes: Int
)

class UsageTracker(
    private val context: Context,
    private val prefs: FocusPreferences
) {
    private val usageStatsManager: UsageStatsManager? =
        context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager

    private val labelCache = HashMap<String, String>()
    private var launchablePkgsCache: Set<String>? = null

    /**
     * Computes exact foreground seconds per package for [daysAgo] (0 = today).
     * Handles midnight-spanning sessions, multi-activity transitions, AND screen-off /
     * keyguard events so locked-screen time is never falsely counted as app usage.
     */
    fun getPackageSecondsForDay(daysAgo: Int): Map<String, Long> {
        if (!PermissionHelper.hasUsageAccess(context) || usageStatsManager == null) {
            return emptyMap()
        }

        val dateStr = DateUtil.dateStrDaysAgo(daysAgo)
        if (daysAgo > 0) {
            prefs.getCachedDailyPkgSeconds(dateStr)?.let { return it }
        }

        val (startMs, endMs) = DateUtil.dayBoundsMillis(daysAgo)
        if (endMs <= startMs) return emptyMap()

        val lookbackStart = startMs - 6 * 3_600_000L
        val events = usageStatsManager.queryEvents(lookbackStart, endMs)
        val result = if (events != null) {
            computeSecondsFromEvents(events, startMs, endMs)
        } else {
            emptyMap()
        }

        val finalMap = if (result.isEmpty() && daysAgo >= 2) {
            queryFallbackDailyStats(startMs, endMs)
        } else {
            result
        }

        if (daysAgo > 0 && finalMap.isNotEmpty()) {
            prefs.cacheDailyPkgSeconds(dateStr, finalMap)
        }
        return finalMap
    }

    private fun computeSecondsFromEvents(
        events: UsageEvents,
        windowStart: Long,
        windowEnd: Long
    ): Map<String, Long> {
        val ev = UsageEvents.Event()
        val activeSinceByPkg = HashMap<String, Long>()
        val activeComponentByPkg = HashMap<String, String>()
        val totalMsByPkg = HashMap<String, Long>()
        var screenOn = true
        var lastForegroundPkg: String? = null

        fun closeAllActive(atTs: Long) {
            val clampedEnd = minOf(atTs, windowEnd)
            for ((p, started) in activeSinceByPkg) {
                if (clampedEnd > started) {
                    totalMsByPkg[p] = (totalMsByPkg[p] ?: 0L) + (clampedEnd - started)
                }
            }
            activeSinceByPkg.clear()
            activeComponentByPkg.clear()
        }

        while (events.hasNextEvent()) {
            events.getNextEvent(ev)
            val ts = ev.timeStamp
            if (ts > windowEnd) continue

            when (ev.eventType) {
                // Screen off / locked / shutdown -> close all active app timers immediately
                16 /* SCREEN_NON_INTERACTIVE */,
                17 /* KEYGUARD_SHOWN */,
                26 /* DEVICE_SHUTDOWN */ -> {
                    screenOn = false
                    closeAllActive(ts)
                    continue
                }

                // Screen turned back on / unlocked -> resume last foreground app if any
                15 /* SCREEN_INTERACTIVE */,
                18 /* KEYGUARD_HIDDEN */ -> {
                    screenOn = true
                    val resumePkg = lastForegroundPkg
                    if (resumePkg != null && resumePkg !in activeSinceByPkg) {
                        activeSinceByPkg[resumePkg] = maxOf(ts, windowStart)
                    }
                    continue
                }
            }

            val pkg = ev.packageName ?: continue
            val comp = ev.className.orEmpty()

            when (ev.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED,
                UsageEvents.Event.MOVE_TO_FOREGROUND -> {
                    lastForegroundPkg = pkg
                    if (screenOn) {
                        // Close any other package that might still be open due to missed pause
                        val otherPkgs = activeSinceByPkg.keys.filter { it != pkg }
                        for (other in otherPkgs) {
                            val started = activeSinceByPkg.remove(other) ?: continue
                            activeComponentByPkg.remove(other)
                            val clampedEnd = minOf(ts, windowEnd)
                            if (clampedEnd > started) {
                                totalMsByPkg[other] = (totalMsByPkg[other] ?: 0L) + (clampedEnd - started)
                            }
                        }
                        if (pkg !in activeSinceByPkg) {
                            activeSinceByPkg[pkg] = maxOf(ts, windowStart)
                        }
                        activeComponentByPkg[pkg] = comp
                    }
                }

                UsageEvents.Event.ACTIVITY_PAUSED,
                UsageEvents.Event.MOVE_TO_BACKGROUND,
                UsageEvents.Event.ACTIVITY_STOPPED -> {
                    val started = activeSinceByPkg[pkg] ?: continue
                    val activeComp = activeComponentByPkg[pkg]
                    if (activeComp.isNullOrEmpty() || comp.isEmpty() || activeComp == comp) {
                        activeSinceByPkg.remove(pkg)
                        activeComponentByPkg.remove(pkg)
                        if (lastForegroundPkg == pkg) lastForegroundPkg = null
                        val clampedEnd = minOf(ts, windowEnd)
                        if (clampedEnd > started) {
                            totalMsByPkg[pkg] = (totalMsByPkg[pkg] ?: 0L) + (clampedEnd - started)
                        }
                    }
                }
            }
        }

        if (screenOn) {
            closeAllActive(windowEnd)
        }

        val out = HashMap<String, Long>(totalMsByPkg.size)
        for ((pkg, ms) in totalMsByPkg) {
            val sec = ms / 1000L
            if (sec > 0L) out[pkg] = sec
        }
        return out
    }

    private fun queryFallbackDailyStats(startMs: Long, endMs: Long): Map<String, Long> {
        val stats = usageStatsManager?.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, startMs, endMs)
            ?: return emptyMap()
        val out = HashMap<String, Long>()
        for (item in stats) {
            val sec = item.totalTimeInForeground / 1000L
            if (sec > 0L) {
                out[item.packageName] = (out[item.packageName] ?: 0L) + sec
            }
        }
        return out
    }

    fun getUsedMinutesForApp(rule: AppRule, pkgSeconds: Map<String, Long>): Int {
        if (rule.type == "short") {
            val nativeMin = prefs.getShortVideoMinutesToday(rule.id)
            if (nativeMin > 0) return nativeMin
            val isEmbeddedShort = ShortVideoRules.RULES.any { sr ->
                sr.defaultAppId == rule.id || sr.appNames.any { it.equals(rule.name, ignoreCase = true) }
            }
            if (!isEmbeddedShort && rule.pkg != null) {
                return ((pkgSeconds[rule.pkg] ?: 0L) / 60L).toInt()
            }
            return nativeMin
        }
        val pkg = rule.pkg ?: return 0
        return ((pkgSeconds[pkg] ?: 0L) / 60L).toInt()
    }

    fun getTodayUsageJson(): String = getUsageReportJson("day")

    fun getUsageReportJson(period: String): String {
        val daysCount = when (period) {
            "week" -> 7
            "month" -> 30
            else -> 1
        }
        val ownPkg = context.packageName
        val launchable = getLaunchablePackageSet()
        val rules = prefs.getAppRules()

        val aggPkgSeconds = HashMap<String, Long>()
        val chartDays = maxOf(daysCount, 7)
        val dailyArray = JSONArray()

        for (d in (chartDays - 1) downTo 0) {
            val dayMap = getPackageSecondsForDay(d)
            var daySec = 0L
            for ((pkg, sec) in dayMap) {
                if (pkg == ownPkg) continue
                if (pkg !in launchable && !isKnownUserPackage(pkg)) continue
                daySec += sec
                if (d < daysCount) {
                    aggPkgSeconds[pkg] = (aggPkgSeconds[pkg] ?: 0L) + sec
                }
            }
            dailyArray.put(
                JSONObject().apply {
                    put("date", DateUtil.dateStrDaysAgo(d))
                    put("seconds", daySec)
                    put("minutes", (daySec / 60L).toInt())
                }
            )
        }

        val todaySeconds = if (daysCount == 1) aggPkgSeconds else getPackageSecondsForDay(0)
        val byId = JSONObject()
        for (rule in rules) {
            byId.put(rule.id, getUsedMinutesForApp(rule, todaySeconds))
        }

        val totalSeconds = aggPkgSeconds.values.sum()
        val sortedPkgs = aggPkgSeconds.entries
            .sortedByDescending { it.value }
            .take(20)

        val appsArray = JSONArray()
        for ((pkg, sec) in sortedPkgs) {
            val matchedRule = prefs.findAppForPackage(pkg)
            val label = matchedRule?.name ?: resolveAppLabel(pkg)
            appsArray.put(
                JSONObject().apply {
                    put("name", label)
                    put("pkg", pkg)
                    put("type", matchedRule?.type ?: "untracked")
                    put("seconds", sec)
                    put("minutes", (sec / 60L).toInt())
                }
            )
        }

        val scrollCounts = JSONObject()
        for ((k, v) in prefs.getTodayScrollCountMap()) {
            scrollCounts.put(k, v)
        }

        val summary = getScreenTimeSummary(todaySeconds)
        return JSONObject().apply {
            put("period", period)
            put("date", DateUtil.todayStr())
            put("hasUsageAccess", PermissionHelper.hasUsageAccess(context))
            put("totalSeconds", totalSeconds)
            put("totalMinutes", (totalSeconds / 60L).toInt())
            put("byId", byId)
            put("topApps", appsArray)
            put("daily", dailyArray)
            put("topAppName", summary.topAppName)
            put("topAppSeconds", summary.topAppSeconds)
            put("topAppMinutes", summary.topAppMinutes)
            put("focusMinutes", summary.focusMinutes)
            put("scrollTotalToday", prefs.getTodayScrollCountTotal())
            put("scrollCountsToday", scrollCounts)
        }.toString()
    }

    fun getScreenTimeSummary(cachedTodaySeconds: Map<String, Long>? = null): ScreenTimeSummary {
        val pkgSeconds = cachedTodaySeconds ?: getPackageSecondsForDay(0)
        val ownPkg = context.packageName
        val launchable = getLaunchablePackageSet()

        var totalSec = 0L
        val filtered = ArrayList<Pair<String, Long>>()

        for ((pkg, sec) in pkgSeconds) {
            if (pkg == ownPkg) continue
            if (pkg !in launchable && !isKnownUserPackage(pkg)) continue
            totalSec += sec
            filtered.add(resolveAppLabel(pkg) to sec)
        }

        filtered.sortByDescending { it.second }
        val top = filtered.firstOrNull()

        return ScreenTimeSummary(
            totalSeconds = totalSec,
            totalMinutes = (totalSec / 60L).toInt(),
            topAppName = top?.first ?: "-",
            topAppSeconds = top?.second ?: 0L,
            topAppMinutes = ((top?.second ?: 0L) / 60L).toInt(),
            topAppsList = filtered.take(3),
            focusMinutes = prefs.getTodayFocusMinutes()
        )
    }

    private fun getLaunchablePackageSet(): Set<String> {
        launchablePkgsCache?.let { return it }
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val list = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, 0)
        }
        val set = list.mapNotNull { it.activityInfo?.packageName }.toSet()
        launchablePkgsCache = set
        return set
    }

    private fun isKnownUserPackage(pkg: String): Boolean =
        prefs.findAppForPackage(pkg) != null

    private fun resolveAppLabel(packageName: String): String {
        labelCache[packageName]?.let { return it }
        prefs.findAppForPackage(packageName)?.let {
            labelCache[packageName] = it.name
            return it.name
        }
        return try {
            val pm = context.packageManager
            val info = pm.getApplicationInfo(packageName, 0)
            val lbl = pm.getApplicationLabel(info).toString()
            labelCache[packageName] = lbl
            lbl
        } catch (_: PackageManager.NameNotFoundException) {
            packageName.substringAfterLast('.')
        }
    }
}
