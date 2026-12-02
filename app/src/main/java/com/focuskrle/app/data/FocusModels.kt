package com.focuskrle.app.data

import java.text.SimpleDateFormat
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

enum class BlockReason {
    STRICT_FOCUS,
    FULL_BLOCK,
    DAILY_LIMIT,
    SHORT_LIMIT,
    ADULT_CONTENT
}

object DateUtil {
    private val fmt = ThreadLocal.withInitial {
        SimpleDateFormat("yyyy-MM-dd", Locale.US)
    }

    fun todayStr(): String = fmt.get()!!.format(Date())

    fun startOfTodayMillis(): Long {
        val cal = java.util.Calendar.getInstance()
        cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
        cal.set(java.util.Calendar.MINUTE, 0)
        cal.set(java.util.Calendar.SECOND, 0)
        cal.set(java.util.Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    fun formatMinutes(minutes: Int): String {
        val m = minutes.coerceAtLeast(0)
        if (m < 60) return "${m}m"
        val h = m / 60
        val r = m % 60
        return if (r > 0) "${h}h ${r}m" else "${h}h"
    }
}
