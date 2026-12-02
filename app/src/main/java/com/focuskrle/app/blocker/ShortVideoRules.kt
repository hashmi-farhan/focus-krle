package com.focuskrle.app.blocker

/**
 * Easy-to-update registry for short-video screens inside multi-purpose apps.
 *
 * How to update later:
 * 1. Open Android Studio Layout Inspector (or enable view ID logging) while on the
 *    Reels / Shorts / Spotlight screen.
 * 2. Add any new viewId substring to [playerViewIdTokens] (avoid bottom-nav tab IDs
 *    so merely seeing the tab button does not trigger a false block).
 * 3. Add selected-tab IDs to [selectedTabViewIdTokens] or contentDescriptions to
 *    [playerContentDescTokens].
 */
data class ShortVideoRule(
    val defaultAppId: String,
    val appNames: List<String>,
    val packageNames: Set<String>,
    val playerViewIdTokens: List<String>,
    val selectedTabViewIdTokens: List<String>,
    val selectedTabLabels: List<String>,
    val playerContentDescTokens: List<String>
)

object ShortVideoRules {

    val RULES: List<ShortVideoRule> = listOf(
        ShortVideoRule(
            defaultAppId = "igr",
            appNames = listOf("Instagram Reels"),
            packageNames = setOf("com.instagram.android"),
            playerViewIdTokens = listOf(
                "clips_viewer",
                "clips_video_container",
                "clips_media_component",
                "clips_ufi_component",
                "clips_author_info",
                "reel_viewer_root",
                "clips_swipe_refresh_container"
            ),
            selectedTabViewIdTokens = listOf(
                "clips_tab"
            ),
            selectedTabLabels = listOf(
                "reels"
            ),
            playerContentDescTokens = listOf(
                "reels video",
                "like reels",
                "remix this reel"
            )
        ),
        ShortVideoRule(
            defaultAppId = "yts",
            appNames = listOf("YouTube Shorts"),
            packageNames = setOf(
                "com.google.android.youtube",
                "app.revanced.android.youtube"
            ),
            playerViewIdTokens = listOf(
                "reel_recycler",
                "reel_player_page_container",
                "reel_watch_fragment_root",
                "reel_main_container",
                "reel_progress_bar",
                "shorts_player"
            ),
            selectedTabViewIdTokens = emptyList(),
            selectedTabLabels = listOf(
                "shorts"
            ),
            playerContentDescTokens = listOf(
                "like this video along with",
                "dislike this video",
                "remix this short",
                "shorts player"
            )
        ),
        ShortVideoRule(
            defaultAppId = "snr",
            appNames = listOf("Snapchat Spotlight"),
            packageNames = setOf("com.snapchat.android"),
            playerViewIdTokens = listOf(
                "spotlight_feed",
                "discover_feed_spotlight",
                "spotlight_story",
                "spotlight_page",
                "spotlight_player"
            ),
            selectedTabViewIdTokens = listOf(
                "spotlight_tab",
                "ngs_spotlight_icon"
            ),
            selectedTabLabels = listOf(
                "spotlight"
            ),
            playerContentDescTokens = listOf(
                "spotlight snap",
                "spotlight"
            )
        ),
        ShortVideoRule(
            defaultAppId = "fbr",
            appNames = listOf("Facebook Reels"),
            packageNames = setOf(
                "com.facebook.katana",
                "com.facebook.lite"
            ),
            playerViewIdTokens = listOf(
                "reels_viewer",
                "fb_reels",
                "short_form_video",
                "reels_player",
                "reels_tray_player"
            ),
            selectedTabViewIdTokens = emptyList(),
            selectedTabLabels = listOf(
                "reels"
            ),
            playerContentDescTokens = listOf(
                "reels player",
                "reel video"
            )
        )
    )

    val SUPPORTED_PACKAGES: Set<String> =
        RULES.flatMap { it.packageNames }.toSet()

    fun rulesForPackage(packageName: String): List<ShortVideoRule> =
        RULES.filter { packageName in it.packageNames }
}
