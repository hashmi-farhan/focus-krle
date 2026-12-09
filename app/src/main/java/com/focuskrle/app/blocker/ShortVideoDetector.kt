package com.focuskrle.app.blocker

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo

data class BrowserInspection(
    val urlOrQuery: String,
    val pageText: String,
    val adultMatchToken: String?
)

data class YouTubeInspection(
    val visibleText: String,
    val isVideoOrSearchScreen: Boolean,
    val fingerprint: String
)

object ShortVideoDetector {

    private const val MAX_NODES_TO_SCAN = 260
    private const val MAX_DEPTH = 18

    private val KNOWN_BROWSER_PACKAGES = setOf(
        "com.android.chrome",
        "com.chrome.beta",
        "com.chrome.dev",
        "com.chrome.canary",
        "com.sec.android.app.sbrowser",
        "com.sec.android.app.sbrowser.beta",
        "org.mozilla.firefox",
        "org.mozilla.firefox_beta",
        "org.mozilla.fenix",
        "org.mozilla.focus",
        "com.microsoft.emmx",
        "com.brave.browser",
        "com.brave.browser_beta",
        "com.opera.browser",
        "com.opera.mini.native",
        "com.opera.touch",
        "com.opera.gx",
        "com.duckduckgo.mobile.android",
        "com.kiwibrowser.browser",
        "com.vivaldi.browser",
        "com.UCMobile.intl",
        "com.mi.globalbrowser",
        "com.heytap.browser",
        "com.yandex.browser",
        "com.ecosia.android",
        "org.torproject.torbrowser"
    )

    private val URL_OR_SEARCH_ID_TOKENS = listOf(
        "url_bar",
        "url_field",
        "location_bar",
        "mozac_browser_toolbar_url_view",
        "toolbar_url",
        "address_bar",
        "omnibox",
        "search_box",
        "search_src_text",
        "url_edit",
        "input_url"
    )

    private val YOUTUBE_PACKAGES = setOf(
        "com.google.android.youtube",
        "app.revanced.android.youtube"
    )

    @Volatile
    private var dynamicBrowserCache: Set<String>? = null

    fun isBrowserPackage(context: Context, packageName: String): Boolean {
        if (packageName in KNOWN_BROWSER_PACKAGES) return true
        val cached = dynamicBrowserCache ?: loadInstalledBrowsers(context).also { dynamicBrowserCache = it }
        return packageName in cached
    }

    fun isYouTubePackage(packageName: String): Boolean = packageName in YOUTUBE_PACKAGES

    private fun loadInstalledBrowsers(context: Context): Set<String> {
        return try {
            val pm = context.packageManager
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com"))
            val list = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
            }
            list.mapNotNull { it.activityInfo?.packageName }.toSet()
        } catch (_: Exception) {
            emptySet()
        }
    }

    fun detectShortVideoScreen(
        root: AccessibilityNodeInfo?,
        packageName: String
    ): Pair<ShortVideoRule, String>? {
        if (root == null) return null
        val candidateRules = ShortVideoRules.rulesForPackage(packageName)
        if (candidateRules.isEmpty()) return null

        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        queue.add(root to 0)
        var scanned = 0
        var matchedRule: ShortVideoRule? = null
        val fingerprintParts = ArrayList<String>(4)

        while (queue.isNotEmpty() && scanned < MAX_NODES_TO_SCAN) {
            val (node, depth) = queue.removeFirst()
            scanned++

            val viewId = node.viewIdResourceName?.lowercase().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            val text = node.text?.toString()?.trim().orEmpty()
            val descLower = desc.lowercase()
            val textLower = text.lowercase()
            val isSelected = node.isSelected

            if (matchedRule == null) {
                for (rule in candidateRules) {
                    if (viewId.isNotEmpty() && rule.playerViewIdTokens.any { viewId.contains(it) }) {
                        matchedRule = rule
                        break
                    }
                    if (isSelected && viewId.isNotEmpty() &&
                        rule.selectedTabViewIdTokens.any { viewId.contains(it) }
                    ) {
                        matchedRule = rule
                        break
                    }
                    if (isSelected && (descLower.isNotEmpty() || textLower.isNotEmpty())) {
                        if (rule.selectedTabLabels.any { lbl -> descLower == lbl || textLower == lbl }) {
                            matchedRule = rule
                            break
                        }
                    }
                    if (descLower.isNotEmpty() && rule.playerContentDescTokens.any { descLower.contains(it) }) {
                        matchedRule = rule
                        break
                    }
                }
            }

            if (text.length in 4..80 && fingerprintParts.size < 4 && !textLower.matches(Regex("^\\d+[km]?$"))) {
                fingerprintParts.add(text)
            } else if (desc.length in 10..90 && fingerprintParts.size < 4) {
                fingerprintParts.add(desc)
            }

            if (depth < MAX_DEPTH) {
                for (i in 0 until node.childCount) {
                    val child = node.getChild(i) ?: continue
                    queue.add(child to (depth + 1))
                }
            }
        }

        val rule = matchedRule ?: return null
        val fp = if (fingerprintParts.isEmpty()) rule.defaultAppId else fingerprintParts.joinToString("|")
        return rule to fp
    }

    /**
     * Works across ALL browsers (Chrome, Brave, Firefox, Opera, Edge, DuckDuckGo, Samsung, etc.)
     * by scanning URL/search EditTexts AND visible page titles/text/WebView nodes.
     */
    fun inspectBrowserScreen(root: AccessibilityNodeInfo?): BrowserInspection {
        if (root == null) return BrowserInspection("", "", null)
        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        queue.add(root to 0)
        var scanned = 0
        val urlParts = ArrayList<String>(4)
        val pageParts = ArrayList<String>(24)

        while (queue.isNotEmpty() && scanned < 240) {
            val (node, depth) = queue.removeFirst()
            scanned++

            val viewId = node.viewIdResourceName?.lowercase().orEmpty()
            val cls = node.className?.toString()?.lowercase().orEmpty()
            val text = node.text?.toString()?.trim().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()

            val isUrlOrInput = URL_OR_SEARCH_ID_TOKENS.any { viewId.contains(it) } ||
                cls.contains("edittext")

            if (isUrlOrInput && text.isNotEmpty()) {
                urlParts.add(text)
            }

            if (text.length >= 3 && pageParts.size < 24) {
                pageParts.add(text)
            } else if (desc.length >= 4 && pageParts.size < 24) {
                pageParts.add(desc)
            }

            if (depth < 16) {
                for (i in 0 until node.childCount) {
                    val child = node.getChild(i) ?: continue
                    queue.add(child to (depth + 1))
                }
            }
        }

        val urlJoined = urlParts.joinToString(" ").trim()
        val pageJoined = pageParts.joinToString(" · ").trim()

        val adultMatch = ContentClassifier.isAdultQueryOrText(urlJoined)
            ?: ContentClassifier.isAdultQueryOrText(pageJoined)

        return BrowserInspection(
            urlOrQuery = urlJoined,
            pageText = pageJoined,
            adultMatchToken = adultMatch
        )
    }

    fun inspectYouTubeScreen(root: AccessibilityNodeInfo?): YouTubeInspection {
        if (root == null) return YouTubeInspection("", false, "")
        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        queue.add(root to 0)
        var scanned = 0
        val texts = ArrayList<String>(28)
        var hasVideoOrSearch = false

        while (queue.isNotEmpty() && scanned < 220) {
            val (node, depth) = queue.removeFirst()
            scanned++

            val viewId = node.viewIdResourceName?.lowercase().orEmpty()
            val text = node.text?.toString()?.trim().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()

            if (viewId.contains("watch_") ||
                viewId.contains("player") ||
                viewId.contains("video_metadata") ||
                viewId.contains("search_edit") ||
                viewId.contains("title") ||
                viewId.contains("channel") ||
                viewId.contains("comment")
            ) {
                hasVideoOrSearch = true
            }

            if (text.length in 3..140 && texts.size < 28) {
                texts.add(text)
            } else if (desc.length in 6..140 && texts.size < 28) {
                texts.add(desc)
            }

            if (depth < 15) {
                for (i in 0 until node.childCount) {
                    val child = node.getChild(i) ?: continue
                    queue.add(child to (depth + 1))
                }
            }
        }

        val joined = texts.joinToString(" · ")
        val fp = texts.take(3).joinToString("|")
        return YouTubeInspection(joined, hasVideoOrSearch, fp)
    }
}
