package com.focuskrle.app.blocker

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.InputMethodManager
import com.focuskrle.app.BlockActivity
import com.focuskrle.app.data.AppRule
import com.focuskrle.app.data.BlockReason
import com.focuskrle.app.data.FocusPreferences
import com.focuskrle.app.service.FocusMonitorService
import com.focuskrle.app.usage.UsageTracker
import java.util.concurrent.Executors

class BlockerAccessibilityService : AccessibilityService() {

    private lateinit var prefs: FocusPreferences
    private lateinit var usageTracker: UsageTracker
    private lateinit var doomOverlay: DoomOverlayManager
    private val handler = Handler(Looper.getMainLooper())
    private val aiExecutor = Executors.newSingleThreadExecutor()

    private var currentForegroundPkg: String? = null
    private var activeShortRule: ShortVideoRule? = null
    private var lastShortFingerprint: String? = null
    private var lastShortCountMs: Long = 0L

    private var sittingScrollCount: Int = 0
    private var sittingWindowStartMs: Long = 0L
    private var lastScrollEventMs: Long = 0L
    private var lastDoomBannerMs: Long = 0L

    private var lastBlockLaunchMs: Long = 0L
    private var lastBlockedKey: String? = null

    private var escapeGracePkg: String? = null
    private var escapeGraceUntilMs: Long = 0L

    private var lastAiCheckFp: String? = null
    private var lastAiCheckMs: Long = 0L
    private var lastNotifRefreshMs: Long = 0L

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
        instance = this
        prefs = FocusPreferences(this)
        usageTracker = UsageTracker(this, prefs)
        doomOverlay = DoomOverlayManager(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString()?.trim().orEmpty()
        if (pkg.isEmpty()) return

        if (pkg == packageName) {
            stopShortTicker()
            doomOverlay.hide()
            return
        }

        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && pkg != currentForegroundPkg) {
            currentForegroundPkg = pkg
            stopShortTicker()
            doomOverlay.hide()
            sittingScrollCount = 0
            sittingWindowStartMs = 0L
            val now = System.currentTimeMillis()
            if (now - lastNotifRefreshMs > 20_000L) {
                lastNotifRefreshMs = now
                FocusMonitorService.startOrRefresh(this)
            }
        }

        if (BlockActivity.isShowing) return
        if (isSystemExempt(pkg)) {
            stopShortTicker()
            doomOverlay.hide()
            return
        }

        if (pkg == escapeGracePkg && System.currentTimeMillis() < escapeGraceUntilMs) {
            return
        }

        val root = rootInActiveWindow
        val allRoots = collectWindowRoots(root)
        val eventText = event.text?.joinToString(" ")?.trim().orEmpty()

        // 1. 24/7 Universal Adult Shield across ALL browsers & search engines
        if (ShortVideoDetector.isBrowserPackage(this, pkg)) {
            val browserInfo = ShortVideoDetector.inspectBrowserRoots(allRoots, eventText)
            if (browserInfo.adultMatchToken != null) {
                launchBlockScreen(
                    appId = "adult_shield",
                    appName = "Adult Shield",
                    packageName = pkg,
                    reason = BlockReason.ADULT_CONTENT,
                    usedMin = 0,
                    limitMin = 0,
                    allowPassword = false,
                    isShortVideo = false,
                    detailText = "Adult / inappropriate content 24/7 blocked across all browsers."
                )
                return
            }

            val combinedBrowserText = "${browserInfo.urlOrQuery} ${browserInfo.pageText}".trim()
            if (combinedBrowserText.length >= 6) {
                runOptionalAiCheckIfNeeded(pkg, "Browser", combinedBrowserText, isBrowser = true)
            }

            if (prefs.isStudyModeEffectivelyActive() && combinedBrowserText.length >= 6) {
                val sessionTopic = prefs.getSession()?.label.orEmpty()
                val verdict = ContentClassifier.classifyStudyScreen(
                    combinedBrowserText,
                    prefs.getGoal(),
                    sessionTopic,
                    strictStudyWatchScreen = false
                )
                if (verdict.verdict == ContentSafetyVerdict.IRRELEVANT_DISTRACTION) {
                    launchBlockScreen(
                        appId = "study_shield",
                        appName = "Study Mode",
                        packageName = pkg,
                        reason = BlockReason.STUDY_IRRELEVANT,
                        usedMin = 0,
                        limitMin = 0,
                        allowPassword = false,
                        isShortVideo = false,
                        detailText = verdict.reason
                    )
                    return
                }
            }
        }

        // 2. Short-video screen detection (Reels, YouTube Shorts, Snapchat Spotlight, Facebook Reels)
        val scrollCfg = prefs.getScrollGuardConfig()
        if (pkg in ShortVideoRules.SUPPORTED_PACKAGES) {
            val shortMatch = ShortVideoDetector.detectShortVideoScreen(root, pkg)
            if (shortMatch != null) {
                val (detectedShort, fp) = shortMatch
                if (activeShortRule?.defaultAppId != detectedShort.defaultAppId) {
                    activeShortRule = detectedShort
                    startShortTicker()
                }

                val now = System.currentTimeMillis()
                if (fp != lastShortFingerprint && now - lastShortCountMs > 1000L) {
                    lastShortFingerprint = fp
                    lastShortCountMs = now
                    if (scrollCfg.scrollCounterOn) {
                        prefs.incrementScrollCount(detectedShort.defaultAppId)
                    }
                    handleDoomScrollTick(pkg, detectedShort.appNames.firstOrNull() ?: "Shorts", scrollCfg)
                }

                val shortApp = findShortAppRule(detectedShort)
                if (shortApp != null && evaluateShortRule(pkg, shortApp)) {
                    return
                }

                if (prefs.isStudyModeEffectivelyActive()) {
                    launchBlockScreen(
                        appId = detectedShort.defaultAppId,
                        appName = detectedShort.appNames.firstOrNull() ?: "Shorts",
                        packageName = pkg,
                        reason = BlockReason.STUDY_IRRELEVANT,
                        usedMin = 0,
                        limitMin = 0,
                        allowPassword = false,
                        isShortVideo = true,
                        detailText = "Study Mode active: Reels / Shorts band hain."
                    )
                    return
                }
            } else {
                stopShortTicker()
            }
        } else {
            stopShortTicker()
        }

        // 3. YouTube Adult + Study Mode inspection (title, channel, description, comments, query)
        if (ShortVideoDetector.isYouTubePackage(pkg)) {
            val ytInfo = ShortVideoDetector.inspectYouTubeScreen(root)
            val ytCombined = "$eventText ${ytInfo.visibleText}".trim()
            if (ytCombined.isNotBlank()) {
                val adultToken = ContentClassifier.isAdultQueryOrText(ytCombined)
                if (adultToken != null) {
                    launchBlockScreen(
                        appId = "adult_shield",
                        appName = "Adult Shield",
                        packageName = pkg,
                        reason = BlockReason.ADULT_CONTENT,
                        usedMin = 0,
                        limitMin = 0,
                        allowPassword = false,
                        isShortVideo = false,
                        detailText = "Inappropriate YouTube content blocked 24/7."
                    )
                    return
                }

                if (prefs.isStudyModeEffectivelyActive() &&
                    (ytInfo.isVideoWatchScreen || ytInfo.isSearchScreen)
                ) {
                    val sessionTopic = prefs.getSession()?.label.orEmpty()
                    val verdict = ContentClassifier.classifyStudyScreen(
                        ytCombined,
                        prefs.getGoal(),
                        sessionTopic,
                        strictStudyWatchScreen = ytInfo.isVideoWatchScreen
                    )
                    if (verdict.verdict == ContentSafetyVerdict.IRRELEVANT_DISTRACTION) {
                        launchBlockScreen(
                            appId = "study_shield",
                            appName = "YouTube Study Mode",
                            packageName = pkg,
                            reason = BlockReason.STUDY_IRRELEVANT,
                            usedMin = 0,
                            limitMin = 0,
                            allowPassword = false,
                            isShortVideo = false,
                            detailText = verdict.reason
                        )
                        return
                    }
                    runOptionalAiCheckIfNeeded(pkg, "YouTube", ytCombined, isBrowser = false)
                }
            }
        }

        // 4. Social media continuous scrolling guard
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED &&
            scrollCfg.doomScrollOn &&
            pkg in SOCIAL_FEED_PACKAGES
        ) {
            val now = System.currentTimeMillis()
            if (now - lastScrollEventMs > 1400L) {
                lastScrollEventMs = now
                handleDoomScrollTick(pkg, resolveAppLabel(pkg), scrollCfg)
            }
        }

        // 5. Regular app rules (Strict Focus OR Daily Limit / Full Block)
        evaluateAppPackage(pkg)
    }

    private fun collectWindowRoots(activeRoot: AccessibilityNodeInfo?): List<AccessibilityNodeInfo> {
        val list = ArrayList<AccessibilityNodeInfo>(4)
        if (activeRoot != null) list.add(activeRoot)
        try {
            for (win in windows) {
                val r = win.root ?: continue
                if (r != activeRoot) list.add(r)
            }
        } catch (_: Exception) {
        }
        return list
    }

    private fun handleDoomScrollTick(
        pkg: String,
        label: String,
        cfg: com.focuskrle.app.data.ScrollGuardConfig
    ) {
        if (!cfg.doomScrollOn) return
        val now = System.currentTimeMillis()
        if (sittingWindowStartMs == 0L || now - sittingWindowStartMs > 120_000L) {
            sittingWindowStartMs = now
            sittingScrollCount = 1
            return
        }
        sittingScrollCount++

        if (cfg.doomMode == "block" && sittingScrollCount >= cfg.doomThreshold) {
            val count = sittingScrollCount
            sittingScrollCount = 0
            launchBlockScreen(
                appId = "doom_scroll",
                appName = label,
                packageName = pkg,
                reason = BlockReason.DOOM_SCROLL,
                usedMin = count,
                limitMin = cfg.doomThreshold,
                allowPassword = false,
                isShortVideo = pkg in ShortVideoRules.SUPPORTED_PACKAGES,
                detailText = "Lagatar $count scrolls pakde gaye. Doom-scrolling guard active."
            )
        } else if (sittingScrollCount >= 3 && now - lastDoomBannerMs > 14_000L) {
            lastDoomBannerMs = now
            doomOverlay.show(sittingScrollCount, label)
        }
    }

    private fun runOptionalAiCheckIfNeeded(
        pkg: String,
        kind: String,
        screenText: String,
        isBrowser: Boolean
    ) {
        val apiKey = prefs.getOptionalAiKey()
        if (apiKey.isBlank()) return
        val now = System.currentTimeMillis()
        val fp = "${pkg}_${screenText.take(120).hashCode()}"
        if (fp == lastAiCheckFp && now - lastAiCheckMs < 4000L) return
        lastAiCheckFp = fp
        lastAiCheckMs = now

        val goal = "${prefs.getGoal()} ${prefs.getSession()?.label.orEmpty()}".trim()
        val studyActive = prefs.isStudyModeEffectivelyActive()

        aiExecutor.execute {
            val result = ContentClassifier.classifyWithOptionalAi(apiKey, kind, screenText, goal)
                ?: return@execute
            if (currentForegroundPkg != pkg || BlockActivity.isShowing) return@execute

            when (result.verdict) {
                ContentSafetyVerdict.ADULT -> handler.post {
                    launchBlockScreen(
                        appId = "adult_shield",
                        appName = "Adult Shield",
                        packageName = pkg,
                        reason = BlockReason.ADULT_CONTENT,
                        usedMin = 0,
                        limitMin = 0,
                        allowPassword = false,
                        isShortVideo = false,
                        detailText = result.reason
                    )
                }

                ContentSafetyVerdict.IRRELEVANT_DISTRACTION -> if (studyActive && (!isBrowser || studyActive)) {
                    handler.post {
                        launchBlockScreen(
                            appId = "study_shield",
                            appName = "$kind Study Mode",
                            packageName = pkg,
                            reason = BlockReason.STUDY_IRRELEVANT,
                            usedMin = 0,
                            limitMin = 0,
                            allowPassword = false,
                            isShortVideo = false,
                            detailText = result.reason
                        )
                    }
                }

                else -> Unit
            }
        }
    }

    override fun onInterrupt() {
        stopShortTicker()
        doomOverlay.hide()
    }

    override fun onDestroy() {
        instance = null
        stopShortTicker()
        doomOverlay.hide()
        aiExecutor.shutdownNow()
        super.onDestroy()
    }

    fun performSafeEscape(targetPkg: String, mode: String) {
        escapeGracePkg = targetPkg
        escapeGraceUntilMs = System.currentTimeMillis() + 2600L
        stopShortTicker()
        doomOverlay.hide()

        if (mode == "browser_safe") {
            val launch = packageManager.getLaunchIntentForPackage(targetPkg)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            if (launch != null) {
                startActivity(launch)
            }
            handler.postDelayed({
                performGlobalAction(GLOBAL_ACTION_BACK)
                handler.postDelayed({
                    try {
                        val safeIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com")).apply {
                            setPackage(targetPkg)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        startActivity(safeIntent)
                    } catch (_: Exception) {
                    }
                }, 220L)
            }, 220L)
            return
        }

        if (mode == "yt_home") {
            val launch = packageManager.getLaunchIntentForPackage(targetPkg)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            if (launch != null) {
                startActivity(launch)
            }
            handler.postDelayed({
                performGlobalAction(GLOBAL_ACTION_BACK)
                handler.postDelayed({
                    clickHomeTabInYouTube(rootInActiveWindow)
                }, 280L)
            }, 260L)
        }
    }

    private fun clickHomeTabInYouTube(root: AccessibilityNodeInfo?): Boolean {
        if (root == null) return false
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var scanned = 0
        while (queue.isNotEmpty() && scanned < 160) {
            val node = queue.removeFirst()
            scanned++
            val t = node.text?.toString()?.trim().orEmpty()
            val d = node.contentDescription?.toString()?.trim().orEmpty()
            val vid = node.viewIdResourceName?.lowercase().orEmpty()
            if (t.equals("Home", ignoreCase = true) ||
                d.equals("Home", ignoreCase = true) ||
                vid.contains("pivot_bar_home")
            ) {
                var clickable: AccessibilityNodeInfo? = node
                while (clickable != null && !clickable.isClickable) {
                    clickable = clickable.parent
                }
                if (clickable != null && clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return true
                }
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return false
    }

    private fun startShortTicker() {
        handler.removeCallbacks(shortTickRunnable)
        handler.postDelayed(shortTickRunnable, 1000L)
    }

    private fun stopShortTicker() {
        activeShortRule = null
        lastShortFingerprint = null
        handler.removeCallbacks(shortTickRunnable)
    }

    private fun findShortAppRule(rule: ShortVideoRule): AppRule? {
        val all = prefs.getAppRules()
        return all.firstOrNull { it.id == rule.defaultAppId }
            ?: all.firstOrNull { a ->
                a.type == "short" && rule.appNames.any { it.equals(a.name, ignoreCase = true) }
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

        val pkgSeconds = usageTracker.getPackageSecondsForDay(0)
        val used = usageTracker.getUsedMinutesForApp(rule, pkgSeconds)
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
        isShortVideo: Boolean,
        detailText: String = ""
    ) {
        val now = System.currentTimeMillis()
        val key = "$appId:${reason.name}:$packageName"
        if (key == lastBlockedKey && now - lastBlockLaunchMs < 800L) return
        lastBlockedKey = key
        lastBlockLaunchMs = now

        stopShortTicker()
        doomOverlay.hide()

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
            putExtra(BlockActivity.EXTRA_DETAIL_TEXT, detailText)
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
        @Volatile
        var instance: BlockerAccessibilityService? = null

        fun requestSafeEscape(targetPkg: String, mode: String) {
            instance?.performSafeEscape(targetPkg, mode)
        }

        private val SOCIAL_FEED_PACKAGES = setOf(
            "com.instagram.android",
            "com.facebook.katana",
            "com.facebook.lite",
            "com.snapchat.android",
            "com.google.android.youtube",
            "app.revanced.android.youtube",
            "com.reddit.frontpage",
            "com.twitter.android",
            "in.mohalla.video",
            "com.eterno.shortvideos"
        )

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
