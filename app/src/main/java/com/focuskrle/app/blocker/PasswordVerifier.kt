package com.focuskrle.app.blocker

import com.focuskrle.app.data.FocusPreferences
import com.focuskrle.app.data.PasswordConfig
import java.security.MessageDigest

sealed class PasswordVerifyResult {
    data object Success : PasswordVerifyResult()
    data class Wrong(val attemptsLeft: Int) : PasswordVerifyResult()
    data class Locked(val waitSeconds: Int) : PasswordVerifyResult()
}

object PasswordVerifier {
    private const val MAX_ATTEMPTS = 3
    private const val LOCK_DURATION_MS = 30_000L

    fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun verify(
        rawPassword: String,
        config: PasswordConfig,
        prefs: FocusPreferences,
        nowMs: Long = System.currentTimeMillis()
    ): PasswordVerifyResult {
        val lockUntil = prefs.getPasswordLockUntilMs()
        if (nowMs < lockUntil) {
            val waitSec = ((lockUntil - nowMs + 999L) / 1000L).toInt().coerceAtLeast(1)
            return PasswordVerifyResult.Locked(waitSec)
        }

        val computed = sha256Hex("${config.salt}:$rawPassword")
        val matches = MessageDigest.isEqual(
            computed.lowercase().toByteArray(Charsets.UTF_8),
            config.hash.lowercase().toByteArray(Charsets.UTF_8)
        )

        if (matches) {
            prefs.resetPasswordLockState()
            return PasswordVerifyResult.Success
        }

        val fails = prefs.getPasswordFailCount() + 1
        return if (fails >= MAX_ATTEMPTS) {
            prefs.setPasswordLockState(0, nowMs + LOCK_DURATION_MS)
            PasswordVerifyResult.Locked((LOCK_DURATION_MS / 1000L).toInt())
        } else {
            prefs.setPasswordLockState(fails, 0L)
            PasswordVerifyResult.Wrong(MAX_ATTEMPTS - fails)
        }
    }
}
