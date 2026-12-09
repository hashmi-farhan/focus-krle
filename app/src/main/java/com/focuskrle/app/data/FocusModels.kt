package com.focuskrle.app.data

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class AppRule(
    val id: String,
    val name: String,
    val pkg: String?,
    val type: String, // "free" | "limited" | "short"
    val limit: Int,   // 0 = full block (for limited/short) or unlimited (for free)
    val prev: Int,
    val pw: Boolean   // false for YouTube / YouTube Shorts
)

data class PasswordConfig(
    val salt: String,
    val hash: String
)

data class FocusSession(
    val kind: String,
    val strict: Boolean,
    val label: String,
    val phase: String, // "focus" | "break" | "done"
    val start: Long,
    val phaseStart: Long,
    val phaseEnd: Long?,
    val focusMs: Long,
    val round: Int,
    val targetHit: Boolean,
    val targetMin: Int
) {
    fun isActiveFocus(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (phase != "focus") return false
        return if (kind == "stopwatch") true else (phaseEnd == null || nowMs < phaseEnd)
    }

    fun liveFocusMinutes(nowMs: Long = System.currentTimeMillis()): Int {
        var totalMs = focusMs
        if (phase == "focus") {
            totalMs += if (kind == "stopwatch") {
                (nowMs - phaseStart).coerceAtLeast(0L)
            } else {
                val end = phaseEnd ?: nowMs
                (minOf(nowMs, end) - phaseStart).coerceAtLeast(0L)
            }
        }
        return (totalMs / 60000L).toInt().coerceAtLeast(0)
    }
}

data class StudyModeConfig(
    val manualOn: Boolean,
    val autoOnFocus: Boolean
) {
    fun isEffectivelyActive(session: FocusSession?): Boolean {
        if (manualOn) return true
        return autoOnFocus && session != null && session.isActiveFocus()
    }
}

data class ScrollGuardConfig(
    val scrollCounterOn: Boolean,
    val doomScrollOn: Boolean,
    val doomMode: String, // "banner" | "block"
    val doomThreshold: Int
)

enum class BlockReason {
    STRICT_FOCUS,
    FULL_BLOCK,
    DAILY_LIMIT,
    SHORT_LIMIT,
    ADULT_CONTENT,
    STUDY_IRRELEVANT,
    DOOM_SCROLL
}

object DateUtil {
    private val fmt = ThreadLocal.withInitial {
        SimpleDateFormat("yyyy-MM-dd", Locale.US)
    }

    fun todayStr(): String = fmt.get()!!.format(Date())

    fun dateStrDaysAgo(daysAgo: Int): String {
        val cal = Calendar.getInstance()
        cal.add(Calendar.DAY_OF_YEAR, -daysAgo)
        return fmt.get()!!.format(cal.time)
    }

    fun dayBoundsMillis(daysAgo: Int): Pair<Long, Long> {
        val cal = Calendar.getInstance()
        cal.add(Calendar.DAY_OF_YEAR, -daysAgo)
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        val start = cal.timeInMillis
        val end = if (daysAgo == 0) System.currentTimeMillis() else start + 86_400_000L
        return start to end
    }

    fun startOfTodayMillis(): Long = dayBoundsMillis(0).first

    fun formatMinutes(minutes: Int): String {
        val m = minutes.coerceAtLeast(0)
        if (m < 60) return "${m}m"
        val h = m / 60
        val r = m % 60
        return if (r > 0) "${h}h ${r}m" else "${h}h"
    }

    fun formatDurationSeconds(totalSeconds: Long): String {
        val s = totalSeconds.coerceAtLeast(0L)
        if (s < 60L) return "${s}s"
        val mins = (s / 60L).toInt()
        if (mins < 60) return "${mins}m"
        val h = mins / 60
        val r = mins % 60
        return if (r > 0) "${h}h ${r}m" else "${h}h"
    }
}
