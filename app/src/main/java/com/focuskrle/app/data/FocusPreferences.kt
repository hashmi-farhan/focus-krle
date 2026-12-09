package com.focuskrle.app.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

class FocusPreferences(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Synchronized
    fun getRawStateJson(): String? = prefs.getString(KEY_STATE_JSON, null)

    @Synchronized
    fun saveRawStateJson(json: String) {
        prefs.edit().putString(KEY_STATE_JSON, json).apply()
    }

    @Synchronized
    fun hasShownOnboarding(): Boolean = prefs.getBoolean(KEY_ONBOARDING_SHOWN, false)

    @Synchronized
    fun setOnboardingShown(shown: Boolean) {
        prefs.edit().putBoolean(KEY_ONBOARDING_SHOWN, shown).apply()
    }

    @Synchronized
    fun getAppRules(): List<AppRule> {
        val root = readRoot() ?: return emptyList()
        val arr = root.optJSONArray("apps") ?: return emptyList()
        val list = ArrayList<AppRule>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val name = o.optString("name", "").trim()
            if (name.isEmpty()) continue
            val explicitPkg = o.optString("pkg", "").trim().ifEmpty { null }
            list.add(
                AppRule(
                    id = o.optString("id", name.lowercase()),
                    name = name,
                    pkg = explicitPkg ?: guessPackageName(name),
                    type = o.optString("type", "limited"),
                    limit = o.optInt("limit", 30),
                    prev = o.optInt("prev", 30),
                    pw = o.optBoolean("pw", !name.lowercase().startsWith("youtube"))
                )
            )
        }
        return list
    }

    @Synchronized
    fun findAppById(appId: String): AppRule? =
        getAppRules().firstOrNull { it.id == appId }

    @Synchronized
    fun findAppForPackage(packageName: String, appLabel: String? = null): AppRule? {
        val rules = getAppRules().filter { it.type != "short" }
        rules.firstOrNull { it.pkg.equals(packageName, ignoreCase = true) }?.let { return it }

        val knownNames = PACKAGE_TO_NAMES[packageName.lowercase()]
        if (knownNames != null) {
            rules.firstOrNull { r ->
                knownNames.any { it.equals(r.name.trim(), ignoreCase = true) }
            }?.let { return it }
        }

        if (!appLabel.isNullOrBlank()) {
            rules.firstOrNull { it.name.trim().equals(appLabel.trim(), ignoreCase = true) }?.let { return it }
        }
        return null
    }

    @Synchronized
    fun getSession(): FocusSession? {
        val root = readRoot() ?: return null
        val s = root.optJSONObject("session") ?: return null
        val cfg = s.optJSONObject("cfg")
        return FocusSession(
            kind = s.optString("kind", "pomodoro"),
            strict = s.optBoolean("strict", false),
            label = s.optString("label", ""),
            phase = s.optString("phase", "focus"),
            start = s.optLong("start", 0L),
            phaseStart = s.optLong("phaseStart", 0L),
            phaseEnd = if (s.isNull("phaseEnd")) null else s.optLong("phaseEnd"),
            focusMs = s.optLong("focusMs", 0L),
            round = s.optInt("round", 1),
            targetHit = s.optBoolean("targetHit", false),
            targetMin = cfg?.optInt("target", 0) ?: 0
        )
    }

    @Synchronized
    fun getGoal(): String = readRoot()?.optString("goal", "")?.trim().orEmpty()

    @Synchronized
    fun getStudyModeConfig(): StudyModeConfig {
        val root = readRoot() ?: return StudyModeConfig(manualOn = false, autoOnFocus = true)
        val study = root.optJSONObject("study")
            ?: return StudyModeConfig(manualOn = false, autoOnFocus = true)
        return StudyModeConfig(
            manualOn = study.optBoolean("on", false),
            autoOnFocus = study.optBoolean("autoOnFocus", true)
        )
    }

    @Synchronized
    fun isStudyModeEffectivelyActive(): Boolean {
        val cfg = getStudyModeConfig()
        return cfg.isEffectivelyActive(getSession())
    }

    @Synchronized
    fun getScrollGuardConfig(): ScrollGuardConfig {
        val root = readRoot() ?: return ScrollGuardConfig(
            scrollCounterOn = true,
            doomScrollOn = true,
            doomMode = "banner",
            doomThreshold = 8
        )
        val sg = root.optJSONObject("scrollGuard")
            ?: return ScrollGuardConfig(
                scrollCounterOn = true,
                doomScrollOn = true,
                doomMode = "banner",
                doomThreshold = 8
            )
        return ScrollGuardConfig(
            scrollCounterOn = sg.optBoolean("scrollCounterOn", true),
            doomScrollOn = sg.optBoolean("doomScrollOn", true),
            doomMode = sg.optString("doomMode", "banner"),
            doomThreshold = sg.optInt("doomThreshold", 8).coerceIn(3, 50)
        )
    }

    @Synchronized
    fun getOptionalAiKey(): String =
        readRoot()?.optString("aiKey", "")?.trim().orEmpty()

    @Synchronized
    fun getPasswordConfig(): PasswordConfig? {
        val root = readRoot() ?: return null
        val pw = root.optJSONObject("pw") ?: return null
        val salt = pw.optString("salt", "")
        val hash = pw.optString("hash", "")
        if (salt.isEmpty() || hash.isEmpty()) return null
        return PasswordConfig(salt, hash)
    }

    @Synchronized
    fun getTodayFocusMinutes(): Int {
        val root = readRoot() ?: return 0
        val today = DateUtil.todayStr()
        var total = 0
        val sessions = root.optJSONArray("sessions")
        if (sessions != null) {
            for (i in 0 until sessions.length()) {
                val item = sessions.optJSONObject(i) ?: continue
                if (item.optString("date") == today) {
                    total += item.optInt("min", 0)
                }
            }
        }
        val active = getSession()
        if (active != null && active.phase != "done") {
            total += active.liveFocusMinutes()
        }
        return total
    }

    @Synchronized
    fun getEmergencyMinutesToday(appId: String): Int =
        getDayMapInt("emerg", DateUtil.todayStr(), appId)

    @Synchronized
    fun getPasswordExtraMinutesToday(appId: String): Int =
        getDayMapInt("pwx", DateUtil.todayStr(), appId)

    @Synchronized
    fun addEmergencyMinutesToday(appId: String, minutes: Int): Boolean {
        val today = DateUtil.todayStr()
        val root = readRoot() ?: return false
        val emerg = root.optJSONObject("emerg") ?: JSONObject().also { root.put("emerg", it) }
        val dayObj = emerg.optJSONObject(today) ?: JSONObject().also { emerg.put(today, it) }
        val current = dayObj.optInt(appId, 0)
        if (current + minutes > MAX_EMERGENCY_MIN_PER_DAY) return false
        dayObj.put(appId, current + minutes)
        saveRawStateJson(root.toString())
        return true
    }

    @Synchronized
    fun addPasswordExtraMinutesToday(appId: String, appName: String, minutes: Int = 15) {
        val today = DateUtil.todayStr()
        val root = readRoot() ?: return
        val pwx = root.optJSONObject("pwx") ?: JSONObject().also { root.put("pwx", it) }
        val dayObj = pwx.optJSONObject(today) ?: JSONObject().also { pwx.put(today, it) }
        dayObj.put(appId, dayObj.optInt(appId, 0) + minutes)

        val over = root.optJSONArray("over") ?: JSONArray().also { root.put("over", it) }
        over.put(
            JSONObject().apply {
                put("ts", System.currentTimeMillis())
                put("date", today)
                put("name", appName)
                put("why", "app")
            }
        )
        saveRawStateJson(root.toString())
    }

    @Synchronized
    fun addShortVideoSeconds(appId: String, deltaSeconds: Int) {
        val today = DateUtil.todayStr()
        val key = "short_sec_${today}_$appId"
        val prev = prefs.getInt(key, 0)
        prefs.edit().putInt(key, prev + deltaSeconds).apply()
    }

    @Synchronized
    fun getShortVideoSecondsToday(appId: String): Int {
        val today = DateUtil.todayStr()
        return prefs.getInt("short_sec_${today}_$appId", 0)
    }

    @Synchronized
    fun getShortVideoMinutesToday(appId: String): Int =
        getShortVideoSecondsToday(appId) / 60

    @Synchronized
    fun incrementScrollCount(appKey: String): Int {
        val today = DateUtil.todayStr()
        val key = "scroll_cnt_${today}_$appKey"
        val totalKey = "scroll_cnt_total_$today"
        val next = prefs.getInt(key, 0) + 1
        val nextTotal = prefs.getInt(totalKey, 0) + 1
        prefs.edit()
            .putInt(key, next)
            .putInt(totalKey, nextTotal)
            .apply()
        return nextTotal
    }

    @Synchronized
    fun getTodayScrollCountTotal(): Int =
        prefs.getInt("scroll_cnt_total_${DateUtil.todayStr()}", 0)

    @Synchronized
    fun getTodayScrollCountMap(): Map<String, Int> {
        val today = DateUtil.todayStr()
        val prefix = "scroll_cnt_${today}_"
        val out = HashMap<String, Int>()
        for ((k, v) in prefs.all) {
            if (k.startsWith(prefix) && v is Int && v > 0) {
                out[k.removePrefix(prefix)] = v
            }
        }
        return out
    }

    @Synchronized
    fun cacheDailyPkgSeconds(date: String, pkgSeconds: Map<String, Long>) {
        val obj = JSONObject()
        for ((pkg, sec) in pkgSeconds) {
            if (sec > 0L) obj.put(pkg, sec)
        }
        prefs.edit().putString("daily_usage_cache_$date", obj.toString()).apply()
    }

    @Synchronized
    fun getCachedDailyPkgSeconds(date: String): Map<String, Long>? {
        val raw = prefs.getString("daily_usage_cache_$date", null) ?: return null
        return try {
            val obj = JSONObject(raw)
            val out = HashMap<String, Long>(obj.length())
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                out[k] = obj.optLong(k, 0L)
            }
            out
        } catch (_: Exception) {
            null
        }
    }

    @Synchronized
    fun getPasswordFailCount(): Int = prefs.getInt(KEY_PW_FAIL_COUNT, 0)

    @Synchronized
    fun getPasswordLockUntilMs(): Long = prefs.getLong(KEY_PW_LOCK_UNTIL, 0L)

    @Synchronized
    fun setPasswordLockState(failCount: Int, lockUntilMs: Long) {
        prefs.edit()
            .putInt(KEY_PW_FAIL_COUNT, failCount)
            .putLong(KEY_PW_LOCK_UNTIL, lockUntilMs)
            .apply()
    }

    @Synchronized
    fun resetPasswordLockState() {
        prefs.edit()
            .putInt(KEY_PW_FAIL_COUNT, 0)
            .putLong(KEY_PW_LOCK_UNTIL, 0L)
            .apply()
    }

    private fun getDayMapInt(section: String, date: String, appId: String): Int {
        val root = readRoot() ?: return 0
        return root.optJSONObject(section)?.optJSONObject(date)?.optInt(appId, 0) ?: 0
    }

    private fun readRoot(): JSONObject? {
        val raw = prefs.getString(KEY_STATE_JSON, null) ?: return null
        return try {
            JSONObject(raw)
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private const val PREFS_NAME = "focuskrle_prefs"
        private const val KEY_STATE_JSON = "focuskrle_state_json"
        private const val KEY_ONBOARDING_SHOWN = "onboarding_shown"
        private const val KEY_PW_FAIL_COUNT = "pw_fail_count"
        private const val KEY_PW_LOCK_UNTIL = "pw_lock_until"
        const val MAX_EMERGENCY_MIN_PER_DAY = 20

        private val NAME_TO_PACKAGE = mapOf(
            "instagram" to "com.instagram.android",
            "snapchat" to "com.snapchat.android",
            "facebook" to "com.facebook.katana",
            "whatsapp" to "com.whatsapp",
            "youtube" to "com.google.android.youtube",
            "telegram" to "org.telegram.messenger",
            "x" to "com.twitter.android",
            "twitter" to "com.twitter.android",
            "reddit" to "com.reddit.frontpage",
            "pinterest" to "com.pinterest",
            "linkedin" to "com.linkedin.android",
            "netflix" to "com.netflix.mediaclient",
            "prime video" to "com.amazon.avod.thirdpartyclient",
            "hotstar" to "in.startv.hotstar",
            "bgmi" to "com.pubg.imobile",
            "free fire" to "com.dts.freefireth",
            "candy crush" to "com.king.candycrushsaga",
            "ludo king" to "com.ludo.king",
            "swiggy" to "in.swiggy.android",
            "zomato" to "com.application.zomato",
            "amazon" to "in.amazon.mShop.android.shopping",
            "flipkart" to "com.flipkart.android",
            "meesho" to "com.meesho.supply",
            "moj" to "in.mohalla.video",
            "josh" to "com.eterno.shortvideos",
            "chrome" to "com.android.chrome",
            "spotify" to "com.spotify.music",
            "google classroom" to "com.google.android.apps.classroom",
            "kindle" to "com.amazon.kindle",
            "notes" to "com.google.android.keep",
            "calculator" to "com.google.android.calculator",
            "physics wallah" to "xyz.penpencil.physicswala",
            "unacademy" to "com.unacademyapp",
            "khan academy" to "org.khanacademy.android",
            "duolingo" to "com.duolingo",
            "github" to "com.github.android",
            "gmail" to "com.google.android.gm",
            "google drive" to "com.google.android.apps.docs",
            "maps" to "com.google.android.apps.maps",
            "google pay" to "com.google.android.apps.nbu.paisa.user",
            "phonepe" to "com.phonepe.app"
        )

        private val PACKAGE_TO_NAMES: Map<String, List<String>> = mapOf(
            "com.instagram.android" to listOf("Instagram"),
            "com.snapchat.android" to listOf("Snapchat"),
            "com.facebook.katana" to listOf("Facebook"),
            "com.facebook.lite" to listOf("Facebook"),
            "com.whatsapp" to listOf("WhatsApp"),
            "com.whatsapp.w4b" to listOf("WhatsApp", "WhatsApp Business"),
            "com.google.android.youtube" to listOf("YouTube"),
            "app.revanced.android.youtube" to listOf("YouTube"),
            "org.telegram.messenger" to listOf("Telegram"),
            "org.telegram.plus" to listOf("Telegram"),
            "com.twitter.android" to listOf("X", "Twitter"),
            "com.reddit.frontpage" to listOf("Reddit"),
            "com.pinterest" to listOf("Pinterest"),
            "com.linkedin.android" to listOf("LinkedIn"),
            "com.netflix.mediaclient" to listOf("Netflix"),
            "com.amazon.avod.thirdpartyclient" to listOf("Prime Video"),
            "in.startv.hotstar" to listOf("Hotstar"),
            "com.pubg.imobile" to listOf("BGMI"),
            "com.dts.freefireth" to listOf("Free Fire"),
            "com.dts.freefiremax" to listOf("Free Fire"),
            "com.king.candycrushsaga" to listOf("Candy Crush"),
            "com.ludo.king" to listOf("Ludo King"),
            "in.swiggy.android" to listOf("Swiggy"),
            "com.application.zomato" to listOf("Zomato"),
            "in.amazon.mShop.android.shopping" to listOf("Amazon"),
            "com.flipkart.android" to listOf("Flipkart"),
            "com.meesho.supply" to listOf("Meesho"),
            "in.mohalla.video" to listOf("Moj"),
            "com.eterno.shortvideos" to listOf("Josh"),
            "com.android.chrome" to listOf("Chrome"),
            "com.spotify.music" to listOf("Spotify"),
            "com.google.android.apps.classroom" to listOf("Google Classroom"),
            "com.amazon.kindle" to listOf("Kindle"),
            "com.google.android.keep" to listOf("Notes"),
            "com.google.android.calculator" to listOf("Calculator"),
            "xyz.penpencil.physicswala" to listOf("Physics Wallah"),
            "com.unacademyapp" to listOf("Unacademy"),
            "org.khanacademy.android" to listOf("Khan Academy"),
            "com.duolingo" to listOf("Duolingo"),
            "com.github.android" to listOf("GitHub")
        )

        fun guessPackageName(appName: String): String? =
            NAME_TO_PACKAGE[appName.trim().lowercase()]
    }
}
