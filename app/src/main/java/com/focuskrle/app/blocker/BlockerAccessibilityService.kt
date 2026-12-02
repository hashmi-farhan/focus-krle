package com.focuskrle.app.blocker

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.InputMethodManager
import com.focuskrle.app.BlockActivity
import com.focuskrle.app.data.AppRule
import com.focuskrle.app.data.BlockReason
import com.focuskrle.app.data.FocusPreferences
import com.focuskrle.app.usage.UsageTracker

class BlockerAccessibilityService : AccessibilityService() {

    private lateinit var prefs: FocusPreferences
    private lateinit var usageTracker: UsageTracker
    private val handler = Handler(Looper.getMainLooper())

    private var currentForegroundPkg: String? = null
    private var activeShortRule: ShortVideoRule? = null
    private var lastBlockLaunchMs: Long = 0L
    private var lastBlockedKey: String? = null

    private val shortTickRunnable = object : Runnable {
        override fun run() {
            val pkg = currentForegroundPkg
            val sr = activeShortRule
            if (pkg != null && sr != null && !BlockActivity.isShowing) {
                val matchedApp = findShortAppRule(sr)
                if (matchedApp != null) {
                    prefs.addShortVideoSeconds(matchedApp.id, 1)
                    evaluateShortRule(pkg, matchedApp)
                }
                handler.postDelayed(this, 1000L)
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        prefs = FocusPreferences(this)
        usageTracker = UsageTracker(this, prefs)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString()?.trim().orEmpty()
        if (pkg.isEmpty()) return

        if (pkg == packageName) {
            stopShortTicker()
            return
        }

        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            if (pkg != currentForegroundPkg) {
                currentForegroundPkg = pkg
                stopShortTicker()
            }
        }

        if (BlockActivity.isShowing) return
        if (isSystemExempt(pkg)) {
            stopShortTicker()
            return
        }

        // 1. Adult shield in browsers
        if (prefs.isStudyShieldOn() && ShortVideoDetector.isBrowserPackage(pkg)) {
            val adultUrl = ShortVideoDetector.detectAdultUrlInBrowser(rootInActiveWindow, pkg)
            if (adultUrl != null) {
                launchBlockScreen(
                    appId = "adult_shield",
                    appName = "Adult Shield",
                    packageName = pkg,
                    reason = BlockReason.ADULT_CONTENT,
                    usedMin = 0,
                    limitMin = 0,
                    allowPassword = false,
                    isShortVideo = false
                )
                return
            }
        }

        // 2. Short-video screen check (Instagram Reels, YouTube Shorts, Snapchat Spotlight, Facebook Reels)
        if (pkg in ShortVideoRules.SUPPORTED_PACKAGES) {
            val detectedShort = ShortVideoDetector.detectShortVideoScreen(rootInActiveWindow, pkg)
            if (detectedShort != null) {
                if (activeShortRule?.defaultAppId != detectedShort.defaultAppId) {
                    activeShortRule = detectedShort
                    startShortTicker()
                }
                val shortApp = findShortAppRule(detectedShort)
                if (shortApp != null && evaluateShortRule(pkg, shortApp)) {
                    return
                }
            } else {
                stopShortTicker()
            }
        } else {
            stopShortTicker()
        }

        // 3. Regular app check (strict focus OR daily limit / full block)
        evaluateAppPackage(pkg)
    }

    override fun onInterrupt() {
        stopShortTicker()
    }

    override fun onDestroy() {
        stopShortTicker()
        super.onDestroy()
    }

    private fun startShortTicker() {
        handler.removeCallbacks(shortTickRunnable)
        handler.postDelayed(shortTickRunnable, 1000L)
    }

    private fun stopShortTicker() {
        activeShortRule = null
        handler.removeCallbacks(shortTickRunnable)
    }

    private fun findShortAppRule(rule: ShortVideoRule): AppRule? {
        val all = prefs.getAppRules()
        return all.firstOrNull { it.id == rule.defaultAppId }
            ?: all.firstOrNull { a ->
                rule.appNames.any { it.equals(a.name, ignoreCase = true) }
            }
    }

    private fun evaluateShortRule(pkg: String, shortApp: AppRule): Boolean {
        val session = prefs.getSession()
        if (session != null && session.strict && session.isActiveFocus()) {
            if (shortApp.type != "free") {
                launchBlockScreen(
                    appId = shortApp.id,
                    appName = shortApp.name,
                    packageName = pkg,
                    reason = BlockReason.STRICT_FOCUS,
                    usedMin = prefs.getShortVideoMinutesToday(shortApp.id),
                    limitMin = shortApp.limit,
                    allowPassword = false,
                    isShortVideo = true
                )
                return true
            }
        }

        if (shortApp.type == "free") return false

        if (shortApp.limit == 0) {
            launchBlockScreen(
                appId = shortApp.id,
                appName = shortApp.name,
                packageName = pkg,
                reason = BlockReason.FULL_BLOCK,
                usedMin = 0,
                limitMin = 0,
                allowPassword = false,
                isShortVideo = true
            )
            return true
        }

        val used = prefs.getShortVideoMinutesToday(shortApp.id)
        val effLimit = shortApp.limit +
            prefs.getEmergencyMinutesToday(shortApp.id) +
            prefs.getPasswordExtraMinutesToday(shortApp.id)

        if (used >= effLimit) {
            launchBlockScreen(
                appId = shortApp.id,
                appName = shortApp.name,
                packageName = pkg,
                reason = BlockReason.SHORT_LIMIT,
                usedMin = used,
                limitMin = effLimit,
                allowPassword = shortApp.pw,
                isShortVideo = true
            )
            return true
        }
        return false
    }

    private fun evaluateAppPackage(pkg: String) {
        val label = resolveAppLabel(pkg)
        val rule = prefs.findAppForPackage(pkg, label)
        val session = prefs.getSession()

        // Strict focus mode blocks any app that is not in the "free" list
        if (session != null && session.strict && session.isActiveFocus()) {
            if (rule == null || rule.type != "free") {
                if (rule != null || isUserLaunchableApp(pkg)) {
                    launchBlockScreen(
                        appId = rule?.id ?: pkg,
                        appName = rule?.name ?: label,
                        packageName = pkg,
                        reason = BlockReason.STRICT_FOCUS,
                        usedMin = 0,
                        limitMin = rule?.limit ?: 0,
                        allowPassword = false,
                        isShortVideo = false
                    )
                    return
                }
            }
        }

        if (rule == null || rule.type == "free") return

        if (rule.limit == 0) {
            launchBlockScreen(
                appId = rule.id,
                appName = rule.name,
                packageName = pkg,
                reason = BlockReason.FULL_BLOCK,
                usedMin = 0,
                limitMin = 0,
                allowPassword = false,
                isShortVideo = rule.type == "short"
            )
            return
        }

        val pkgMinutes = usageTracker.getTodayPackageMinutes()
        val used = usageTracker.getUsedMinutesForApp(rule, pkgMinutes)
        val effLimit = rule.limit +
            prefs.getEmergencyMinutesToday(rule.id) +
            prefs.getPasswordExtraMinutesToday(rule.id)

        if (used >= effLimit) {
            launchBlockScreen(
                appId = rule.id,
                appName = rule.name,
                packageName = pkg,
                reason = if (rule.type == "short") BlockReason.SHORT_LIMIT else BlockReason.DAILY_LIMIT,
                usedMin = used,
                limitMin = effLimit,
                allowPassword = rule.pw,
                isShortVideo = rule.type == "short"
            )
        }
    }

    private fun launchBlockScreen(
        appId: String,
        appName: String,
        packageName: String,
        reason: BlockReason,
        usedMin: Int,
        limitMin: Int,
        allowPassword: Boolean,
        isShortVideo: Boolean
    ) {
        val now = System.currentTimeMillis()
        val key = "$appId:${reason.name}"
        if (key == lastBlockedKey && now - lastBlockLaunchMs < 800L) return
        lastBlockedKey = key
        lastBlockLaunchMs = now

        stopShortTicker()

        val intent = Intent(this, BlockActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
            putExtra(BlockActivity.EXTRA_APP_ID, appId)
            putExtra(BlockActivity.EXTRA_APP_NAME, appName)
            putExtra(BlockActivity.EXTRA_PACKAGE_NAME, packageName)
            putExtra(BlockActivity.EXTRA_REASON, reason.name)
            putExtra(BlockActivity.EXTRA_USED_MIN, usedMin)
            putExtra(BlockActivity.EXTRA_LIMIT_MIN, limitMin)
            putExtra(BlockActivity.EXTRA_ALLOW_PASSWORD, allowPassword)
            putExtra(BlockActivity.EXTRA_IS_SHORT_VIDEO, isShortVideo)
        }
        startActivity(intent)
    }

    private fun isSystemExempt(pkg: String): Boolean {
        if (pkg == packageName) return true
        if (pkg in ALWAYS_EXEMPT_PACKAGES) return true
        if (pkg == getDefaultLauncherPackage()) return true
        val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
        if (imm?.enabledInputMethodList?.any { it.packageName == pkg } == true) return true
        return false
    }

    private fun getDefaultLauncherPackage(): String? {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val resolved = packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
        return resolved?.activityInfo?.packageName
    }

    private fun isUserLaunchableApp(pkg: String): Boolean =
        packageManager.getLaunchIntentForPackage(pkg) != null

    private fun resolveAppLabel(pkg: String): String {
        return try {
            val info = packageManager.getApplicationInfo(pkg, 0)
            packageManager.getApplicationLabel(info).toString()
        } catch (_: PackageManager.NameNotFoundException) {
            pkg.substringAfterLast('.')
        }
    }

    companion object {
        private val ALWAYS_EXEMPT_PACKAGES = setOf(
            "com.android.systemui",
            "com.android.settings",
            "com.android.dialer",
            "com.google.android.dialer",
            "com.samsung.android.incallui",
            "com.android.server.telecom",
            "com.google.android.packageinstaller",
            "com.android.packageinstaller",
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller"
        )
    }
}
