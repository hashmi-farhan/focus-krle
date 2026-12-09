package com.focuskrle.app.blocker

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

enum class ContentSafetyVerdict {
    ADULT,
    IRRELEVANT_DISTRACTION,
    STUDY_RELEVANT,
    NEUTRAL
}

data class ClassificationResult(
    val verdict: ContentSafetyVerdict,
    val reason: String
)

object ContentClassifier {

    private val HARD_ADULT_TOKENS = listOf(
        "porn", "pornhub", "xvideos", "xnxx", "xhamster", "redtube", "youporn", "tube8",
        "spankbang", "eporner", "hqporner", "txxx", "hclips", "voyeurhit", "sunporno",
        "onlyfans", "fansly", "chaturbate", "stripchat", "livejasmin", "bongacams",
        "cam4", "myfreecams", "brazzers", "bangbros", "naughtyamerica", "realitykings",
        "blacked", "tushy", "vixen", "hentai", "rule34", "nhentai", "hanime", "nsfw", "xxx",
        "pussy", "vagina", "clitoris", "vulva", "cock", "penis", "blowjob", "handjob",
        "rimjob", "footjob", "deepthroat", "creampie", "cumshot", "facial", "bukkake",
        "orgasm", "masturbat", "dildo", "vibrator", "bdsm", "bondage", "femdom", "anal sex",
        "boobs", "tits", "titties", "nipple", "cleavage", "cameltoe", "upskirt", "cuckold",
        "erotic", "erotica", "softcore", "hardcore", "nude", "nudes", "naked", "undress",
        "cloth remover", "deepnude", "ai nude", "stripper", "striptease",
        "sexvideo", "sex video", "sex chat", "sexchat", "sexcam", "camgirl", "escort",
        "callgirl", "prostitute", "threesome", "gangbang", "milf", "gilf", "stepmom",
        "stepsis", "incest", "taboo sex", "blue film", "antarvasna", "savita bhabhi",
        "velamma", "mastram", "kamasutra", "kamsutra", "bhabhi sex", "desi sex",
        "indian sex", "mallu sex", "aunty sex", "ullu", "altbalaji", "kooku", "hotshots",
        "nuefliks", "feneum", "mastreet", "chut", "lund", "randi", "bhosdi", "gaand",
        "suhaagraat", "suhagrat", "xmaster", "xvid", "fap", "fapping", "jerk off",
        "horny", "slut", "whore", "lesbian sex", "gay porn", "18+ video", "adult video"
    )

    private val SUGGESTIVE_ADJ = setOf(
        "hot", "sexy", "cute", "bold", "uncut", "wet", "horny", "dirty", "naughty",
        "busty", "curvy", "thick", "teen", "college", "desi", "indian", "pakistani",
        "korean", "russian", "japanese", "bhabhi", "aunty", "girl", "girls", "babe",
        "babes", "woman", "women", "bikini", "lingerie", "bra", "panty", "panties",
        "bedroom", "bathroom", "shower", "massage", "kissing", "romance", "makeout",
        "leaked", "mms", "scandal", "private", "viral", "18+", "adult", "sensual",
        "steamy", "seductive", "intimate", "topless", "braless"
    )

    private val SUGGESTIVE_NOUN = setOf(
        "sex", "sexy", "nude", "naked", "pussy", "boob", "boobs", "tits", "ass",
        "butt", "booty", "bikini", "lingerie", "bra", "panty", "panties", "cleavage",
        "kiss", "kissing", "romance", "uncut", "webseries", "web series", "mms",
        "leaked", "scandal", "strip", "twerk", "seductive", "seduce", "intimate",
        "hot scene", "bed scene", "bed", "shower", "bath", "massage", "porn", "xxx",
        "video", "videos", "pic", "pics", "photo", "photos", "clip", "clips"
    )

    private val STUDY_KEYWORDS = Regex(
        "(khan academy|ncert|physics ?wallah|pw |unacademy|vedantu|byju|allen|aakash|lecture|tutorial|course|nptel|mit ?open|3blue1brown|crash course|leetcode|codeforces|codechef|geeksforgeeks|w3schools|mdn|stackoverflow|wikipedia|neso academy|gate smashers|apna college|striver|take u forward|chai aur code|love babbar|kunal kushwaha|freecodecamp|cs50|coursera|edx|udemy|jee|neet|gate |upsc|ssc|cat |cbse|icse|syllabus|math|maths|mathematics|physics|chemistry|biology|organic|inorganic|calculus|integration|derivative|differential|linear algebra|matrix|probability|statistics|dsa|algorithm|data structure|python|java\\b|kotlin|javascript|typescript|c\\+\\+|rust|golang|sql|database|dbms|operating system|computer network|system design|machine learning|deep learning|ai tutorial|electronics|thermodynamics|mechanics|optics|electromagnetism|rotational|kinematics|quantum|history|geography|polity|economics|exam|revision|one shot|oneshot|pyq|previous year|notes|study|padhai|semester|b\\.?tech|m\\.?tech|class ?1[012]|chapter ?\\d+)",
        RegexOption.IGNORE_CASE
    )

    private val GENERAL_EDU_SIGNALS = Regex(
        "(learn|explained|explanation|chapter|class|question|solution|concept|definition|theorem|formula|code|coding|programming|university|college|professor|sir|ma'am|academy|institute|coaching|mock test|practice|worksheet|assignment|homework|science|history|grammar|english speaking|vocabulary|interview prep|aptitude|reasoning)",
        RegexOption.IGNORE_CASE
    )

    private val DISTRACTION_KEYWORDS = Regex(
        "(prank|vlog|daily vlog|mini vlog|gaming|gameplay|bgmi|pubg|free ?fire|valorant|gta|minecraft|fortnite|roast|standup|stand-up|comedy|meme|memes|funny|try not to laugh|reaction|reacts|trailer|teaser|full movie|web ?series|bigg boss|ipl|dream11|cricket highlights|celebrity|gossip|controversy|drama|shorts|#shorts|reels|#reels|carryminati|triggered insaan|fukra insaan|elvish|round2hell|ashish chanchlani|bhuvan bam|bb ki vines|mrbeast|sidemen|ishowspeed|kaicenat|asmr|status video|whatsapp status|love story|breakup|sad song|party song|dj remix|rap battle|unboxing|haul|mukbang|foodie|travel vlog|podcast clips|sigma|edits|phonk|anime|episode|highlights|match)",
        RegexOption.IGNORE_CASE
    )

    private val aiVerdictCache = ConcurrentHashMap<String, ClassificationResult>()

    fun normalizeForMatch(raw: String): String {
        return raw.lowercase()
            .replace('0', 'o')
            .replace('1', 'i')
            .replace('3', 'e')
            .replace('4', 'a')
            .replace('5', 's')
            .replace('7', 't')
            .replace('@', 'a')
            .replace('$', 's')
    }

    fun isAdultQueryOrText(rawText: String): String? {
        if (rawText.isBlank()) return null
        val lower = rawText.lowercase()
        val norm = normalizeForMatch(lower)
        val compact = norm.replace(Regex("[^a-z0-9]"), "")

        for (token in HARD_ADULT_TOKENS) {
            val tCompact = token.replace(" ", "")
            if (tCompact.length <= 3) {
                val boundary = Regex("\\b${Regex.escape(token)}\\b")
                if (boundary.containsMatchIn(norm)) return token
            } else {
                if (norm.contains(token) || compact.contains(tCompact)) return token
            }
        }

        val words = norm.split(Regex("[^a-z0-9+]+")).filter { it.isNotBlank() }.toSet()
        val hasAdj = words.any { it in SUGGESTIVE_ADJ }
        val hasNoun = words.any { it in SUGGESTIVE_NOUN }
        if (hasAdj && hasNoun) {
            return "suggestive adult query"
        }

        if (Regex("\\b(hot|sexy|nude|naked|horny|busty|bold|uncut)\\s+(girl|girls|bhabhi|aunty|woman|women|teen|model|video|videos|scene|scenes)\\b")
                .containsMatchIn(norm)
        ) {
            return "adult search phrase"
        }

        return null
    }

    fun classifyStudyScreen(
        screenText: String,
        goal: String,
        sessionTopic: String,
        strictStudyWatchScreen: Boolean = false
    ): ClassificationResult {
        isAdultQueryOrText(screenText)?.let {
            return ClassificationResult(
                ContentSafetyVerdict.ADULT,
                "Adult/explicit content detected ($it)."
            )
        }

        val combinedGoal = "$goal $sessionTopic".trim()
        val goalTokens = combinedGoal.lowercase()
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 3 }
            .distinct()

        val textLower = screenText.lowercase()
        val matchesGoal = goalTokens.isNotEmpty() && goalTokens.any { textLower.contains(it) }
        val matchesStudy = STUDY_KEYWORDS.containsMatchIn(screenText)
        val matchesEduSignal = GENERAL_EDU_SIGNALS.containsMatchIn(screenText)
        val matchesDistraction = DISTRACTION_KEYWORDS.containsMatchIn(screenText)

        if (matchesDistraction && !matchesStudy && !matchesGoal) {
            return ClassificationResult(
                ContentSafetyVerdict.IRRELEVANT_DISTRACTION,
                "Entertainment / distraction content detected while Study Mode is ON."
            )
        }

        if (matchesStudy || matchesGoal || matchesEduSignal) {
            return ClassificationResult(
                ContentSafetyVerdict.STUDY_RELEVANT,
                "Matches study topic or goal."
            )
        }

        // In Study Mode, if user is actively on a YouTube video watch screen with zero study/goal signals,
        // treat it as non-study so random irrelevant videos don't leak through.
        if (strictStudyWatchScreen && screenText.length >= 20) {
            return ClassificationResult(
                ContentSafetyVerdict.IRRELEVANT_DISTRACTION,
                "Study Mode active: video does not match your study topic or goal."
            )
        }

        return ClassificationResult(
            ContentSafetyVerdict.NEUTRAL,
            "No clear distraction detected."
        )
    }

    /**
     * Optional BYOK Gemini check when user configures their own API key in Setup.
     * Never embeds any hardcoded API key inside the app.
     */
    fun classifyWithOptionalAi(
        apiKey: String,
        kind: String,
        screenSummary: String,
        goal: String
    ): ClassificationResult? {
        if (apiKey.isBlank() || screenSummary.isBlank()) return null
        val cacheKey = "${kind}_${goal}_${screenSummary.take(180).hashCode()}"
        aiVerdictCache[cacheKey]?.let { return it }

        val prompt = """
You are a strict student focus & safety classifier.
Task: Classify the visible screen content ($kind) into ONE verdict:
- ADULT: any porn, nudity, soft-porn, sexual slang, erotic web series, or suggestive sexual search (even disguised with innocent words).
- DISTRACTION: gaming, vlogs, comedy, roasts, memes, movies, celebrity gossip, sports highlights, entertainment Shorts/Reels, or unrelated to studying "$goal".
- STUDY: genuine lectures, coding, tutorials, exam prep, academic notes, or relevant to "$goal".
- NEUTRAL: app navigation/home/settings where no video or search query is clearly distracting.

Visible screen text (title, channel, URL/query, comments):
${screenSummary.take(900)}

Reply ONLY with valid JSON: {"verdict":"ADULT|DISTRACTION|STUDY|NEUTRAL","reason":"short reason"}
""".trim()

        return try {
            val url = URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.0-flash:generateContent?key=$apiKey")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 4000
                readTimeout = 4500
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            }

            val body = JSONObject().apply {
                put(
                    "contents",
                    JSONArray().put(
                        JSONObject().put(
                            "parts",
                            JSONArray().put(JSONObject().put("text", prompt))
                        )
                    )
                )
            }

            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use {
                it.write(body.toString())
            }

            if (conn.responseCode !in 200..299) return null
            val responseText = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
            val text = JSONObject(responseText)
                .optJSONArray("candidates")
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
                ?.optJSONObject(0)
                ?.optString("text", "")
                .orEmpty()

            val jsonStart = text.indexOf('{')
            val jsonEnd = text.lastIndexOf('}')
            if (jsonStart < 0 || jsonEnd <= jsonStart) return null
            val parsed = JSONObject(text.substring(jsonStart, jsonEnd + 1))
            val verdictStr = parsed.optString("verdict", "NEUTRAL").uppercase()
            val reason = parsed.optString("reason", "AI classified screen content.")
            val verdict = when (verdictStr) {
                "ADULT" -> ContentSafetyVerdict.ADULT
                "DISTRACTION" -> ContentSafetyVerdict.IRRELEVANT_DISTRACTION
                "STUDY" -> ContentSafetyVerdict.STUDY_RELEVANT
                else -> ContentSafetyVerdict.NEUTRAL
            }
            val result = ClassificationResult(verdict, reason)
            if (aiVerdictCache.size > 200) aiVerdictCache.clear()
            aiVerdictCache[cacheKey] = result
            result
        } catch (_: Exception) {
            null
        }
    }
}
