package com.focuskrle.app.blocker

import android.view.accessibility.AccessibilityNodeInfo

object ShortVideoDetector {

    private const val MAX_NODES_TO_SCAN = 260
    private const val MAX_DEPTH = 18

    private val BROWSER_PACKAGES = setOf(
        "com.android.chrome",
        "com.chrome.beta",
        "com.sec.android.app.sbrowser",
        "org.mozilla.firefox",
        "com.microsoft.emmx",
        "com.brave.browser",
        "com.opera.browser",
        "com.opera.mini.native"
    )

    private val URL_BAR_ID_TOKENS = listOf(
        "url_bar",
        "location_bar",
        "mozac_browser_toolbar_url_view",
        "address_bar",
        "omnibox"
    )

    private val ADULT_KEYWORDS = listOf(
        "porn", "xxx", "nsfw", "hentai", "xvideos", "xnxx", "xhamster",
        "redtube", "pornhub", "onlyfans", "erotic", "nude", "sexcam",
        "camgirl", "livejasmin", "chaturbate", "brazzers", "bhabhi",
        "sexvideo", "sex video", "desi sex", "blowjob", "milf", "escort"
    )

    fun detectShortVideoScreen(
        root: AccessibilityNodeInfo?,
        packageName: String
    ): ShortVideoRule? {
        if (root == null) return null
        val candidateRules = ShortVideoRules.rulesForPackage(packageName)
        if (candidateRules.isEmpty()) return null

        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        queue.add(root to 0)
        var scanned = 0

        while (queue.isNotEmpty() && scanned < MAX_NODES_TO_SCAN) {
            val (node, depth) = queue.removeFirst()
            scanned++

            val viewId = node.viewIdResourceName?.lowercase().orEmpty()
            val desc = node.contentDescription?.toString()?.lowercase().orEmpty()
            val text = node.text?.toString()?.lowercase().orEmpty()
            val isSelected = node.isSelected

            for (rule in candidateRules) {
                if (viewId.isNotEmpty() && rule.playerViewIdTokens.any { viewId.contains(it) }) {
                    return rule
                }
                if (isSelected && viewId.isNotEmpty() &&
                    rule.selectedTabViewIdTokens.any { viewId.contains(it) }
                ) {
                    return rule
                }
                if (isSelected && (desc.isNotEmpty() || text.isNotEmpty())) {
                    if (rule.selectedTabLabels.any { lbl -> desc == lbl || text == lbl }) {
                        return rule
                    }
                }
                if (desc.isNotEmpty() && rule.playerContentDescTokens.any { desc.contains(it) }) {
                    return rule
                }
            }

            if (depth < MAX_DEPTH) {
                val childCount = node.childCount
                for (i in 0 until childCount) {
                    val child = node.getChild(i) ?: continue
                    queue.add(child to (depth + 1))
                }
            }
        }
        return null
    }

    fun isBrowserPackage(packageName: String): Boolean = packageName in BROWSER_PACKAGES

    fun detectAdultUrlInBrowser(root: AccessibilityNodeInfo?, packageName: String): String? {
        if (root == null || !isBrowserPackage(packageName)) return null
        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        queue.add(root to 0)
        var scanned = 0

        while (queue.isNotEmpty() && scanned < 140) {
            val (node, depth) = queue.removeFirst()
            scanned++

            val viewId = node.viewIdResourceName?.lowercase().orEmpty()
            if (URL_BAR_ID_TOKENS.any { viewId.contains(it) }) {
                val urlText = node.text?.toString()?.lowercase().orEmpty()
                if (urlText.isNotEmpty() && containsAdultKeyword(urlText)) {
                    return urlText
                }
            }

            if (depth < 12) {
                for (i in 0 until node.childCount) {
                    val child = node.getChild(i) ?: continue
                    queue.add(child to (depth + 1))
                }
            }
        }
        return null
    }

    fun containsAdultKeyword(raw: String): Boolean {
        val compact = raw.lowercase().replace(Regex("[^a-z0-9]"), "")
        return ADULT_KEYWORDS.any { kw ->
            compact.contains(kw.replace(" ", ""))
        }
    }
}
