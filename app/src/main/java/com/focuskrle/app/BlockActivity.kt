package com.focuskrle.app

import android.content.Intent
import android.os.Bundle
import android.os.CountDownTimer
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import com.focuskrle.app.blocker.BlockerAccessibilityService
import com.focuskrle.app.blocker.DoomOverlayManager
import com.focuskrle.app.blocker.PasswordVerifier
import com.focuskrle.app.blocker.PasswordVerifyResult
import com.focuskrle.app.blocker.ShortVideoDetector
import com.focuskrle.app.data.BlockReason
import com.focuskrle.app.data.DateUtil
import com.focuskrle.app.data.FocusPreferences
import com.focuskrle.app.service.FocusMonitorService

class BlockActivity : AppCompatActivity() {

    private lateinit var prefs: FocusPreferences

    private var appId: String = ""
    private var appName: String = ""
    private var targetPkg: String = ""
    private var reason: BlockReason = BlockReason.DAILY_LIMIT
    private var usedMin: Int = 0
    private var limitMin: Int = 0
    private var allowPassword: Boolean = true
    private var isShortVideo: Boolean = false
    private var detailText: String = ""

    private var lockTimer: CountDownTimer? = null

    private lateinit var tvBadge: TextView
    private lateinit var tvAppName: TextView
    private lateinit var tvReason: TextView
    private lateinit var tvUsageInfo: TextView
    private lateinit var tvQuote: TextView
    private lateinit var layoutEmergency: LinearLayout
    private lateinit var tvEmergencyInfo: TextView
    private lateinit var btnEmg5: Button
    private lateinit var btnEmg10: Button
    private lateinit var btnEmg15: Button
    private lateinit var btnEmg20: Button
    private lateinit var layoutPassword: LinearLayout
    private lateinit var etPassword: EditText
    private lateinit var tvPwError: TextView
    private lateinit var btnUnlockPassword: Button
    private lateinit var tvNoPasswordNotice: TextView
    private lateinit var btnSafeReturn: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_block)
        prefs = FocusPreferences(this)

        bindViews()
        readExtras(intent)
        setupActions()
        renderUi()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                goToHomeScreen()
            }
        })
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readExtras(intent)
        renderUi()
    }

    override fun onResume() {
        super.onResume()
        isShowing = true
        checkOngoingLockout()
    }

    override fun onPause() {
        isShowing = false
        super.onPause()
    }

    override fun onDestroy() {
        isShowing = false
        lockTimer?.cancel()
        super.onDestroy()
    }

    private fun bindViews() {
        tvBadge = findViewById(R.id.tvBadge)
        tvAppName = findViewById(R.id.tvAppName)
        tvReason = findViewById(R.id.tvReason)
        tvUsageInfo = findViewById(R.id.tvUsageInfo)
        tvQuote = findViewById(R.id.tvQuote)
        layoutEmergency = findViewById(R.id.layoutEmergency)
        tvEmergencyInfo = findViewById(R.id.tvEmergencyInfo)
        btnEmg5 = findViewById(R.id.btnEmg5)
        btnEmg10 = findViewById(R.id.btnEmg10)
        btnEmg15 = findViewById(R.id.btnEmg15)
        btnEmg20 = findViewById(R.id.btnEmg20)
        layoutPassword = findViewById(R.id.layoutPassword)
        etPassword = findViewById(R.id.etPassword)
        tvPwError = findViewById(R.id.tvPwError)
        btnUnlockPassword = findViewById(R.id.btnUnlockPassword)
        tvNoPasswordNotice = findViewById(R.id.tvNoPasswordNotice)
        btnSafeReturn = findViewById(R.id.btnSafeReturn)
    }

    private fun readExtras(intent: Intent) {
        appId = intent.getStringExtra(EXTRA_APP_ID).orEmpty()
        appName = intent.getStringExtra(EXTRA_APP_NAME) ?: "App"
        targetPkg = intent.getStringExtra(EXTRA_PACKAGE_NAME).orEmpty()
        val reasonName = intent.getStringExtra(EXTRA_REASON) ?: BlockReason.DAILY_LIMIT.name
        reason = runCatching { BlockReason.valueOf(reasonName) }.getOrDefault(BlockReason.DAILY_LIMIT)
        usedMin = intent.getIntExtra(EXTRA_USED_MIN, 0)
        limitMin = intent.getIntExtra(EXTRA_LIMIT_MIN, 0)
        allowPassword = intent.getBooleanExtra(EXTRA_ALLOW_PASSWORD, true)
        isShortVideo = intent.getBooleanExtra(EXTRA_IS_SHORT_VIDEO, false)
        detailText = intent.getStringExtra(EXTRA_DETAIL_TEXT).orEmpty()
    }

    private fun setupActions() {
        val emgButtons = listOf(
            5 to btnEmg5,
            10 to btnEmg10,
            15 to btnEmg15,
            20 to btnEmg20
        )
        for ((minutes, button) in emgButtons) {
            button.setOnClickListener { grantEmergency(minutes) }
        }

        btnUnlockPassword.setOnClickListener { tryPasswordUnlock() }

        btnSafeReturn.setOnClickListener {
            val mode = if (ShortVideoDetector.isYouTubePackage(targetPkg)) "yt_home" else "browser_safe"
            BlockerAccessibilityService.requestSafeEscape(targetPkg, mode)
            finish()
        }

        findViewById<Button>(R.id.btnGoHome).setOnClickListener { goToHomeScreen() }
        findViewById<Button>(R.id.btnOpenApp).setOnClickListener {
            startActivity(
                Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                }
            )
            finish()
        }
    }

    private fun renderUi() {
        tvAppName.text = appName
        val goal = prefs.getGoal()
        val randomQuote = if (reason == BlockReason.DOOM_SCROLL) {
            DoomOverlayManager.DOOM_QUOTES.random()
        } else {
            QUOTES.random()
        }
        tvQuote.text = if (goal.isNotEmpty()) {
            "$randomQuote\n\nGoal: $goal"
        } else {
            randomQuote
        }

        layoutEmergency.visibility = View.GONE
        layoutPassword.visibility = View.GONE
        tvNoPasswordNotice.visibility = View.GONE
        btnSafeReturn.visibility = View.GONE

        val isYouTube = ShortVideoDetector.isYouTubePackage(targetPkg)
        val isBrowser = targetPkg.isNotEmpty() && ShortVideoDetector.isBrowserPackage(this, targetPkg)

        when (reason) {
            BlockReason.STRICT_FOCUS -> {
                tvBadge.text = "STRICT FOCUS"
                tvReason.text = "Strict focus session active. $appName timer khatam hone tak lock hai."
                val session = prefs.getSession()
                tvUsageInfo.text = if (session != null && session.label.isNotBlank()) {
                    "Topic: ${session.label}"
                } else {
                    "Strict session me emergency ya password override nahi chalega."
                }
            }

            BlockReason.FULL_BLOCK -> {
                tvBadge.text = "BLOCKED"
                tvReason.text = "$appName block hai (limit 0 min)."
                tvUsageInfo.text = "Apps tab me jaakar limit badal sakte ho."
                if (isShortVideo && isYouTube) {
                    btnSafeReturn.visibility = View.VISIBLE
                    btnSafeReturn.text = "YouTube Home pe wapas jao"
                }
            }

            BlockReason.ADULT_CONTENT -> {
                tvBadge.text = "ADULT SHIELD ACTIVATED"
                tvReason.text = "Adult / inappropriate content 24/7 permanently blocked hai."
                tvUsageInfo.text = detailText.ifEmpty { "Ye content 1 min ke liye bhi unlock nahi ho sakta." }
                if (isYouTube) {
                    btnSafeReturn.visibility = View.VISIBLE
                    btnSafeReturn.text = "YouTube Home pe wapas jao"
                } else if (isBrowser) {
                    btnSafeReturn.visibility = View.VISIBLE
                    btnSafeReturn.text = "Safe Search pe wapas jao"
                }
            }

            BlockReason.STUDY_IRRELEVANT -> {
                tvBadge.text = "STUDY MODE ACTIVE"
                tvReason.text = detailText.ifEmpty { "Ye content study / goal ke relevant nahi laga." }
                tvUsageInfo.text = "Padhai wale videos / searches chalu rahenge."
                if (isYouTube) {
                    btnSafeReturn.visibility = View.VISIBLE
                    btnSafeReturn.text = "YouTube Home pe wapas jao"
                } else if (isBrowser) {
                    btnSafeReturn.visibility = View.VISIBLE
                    btnSafeReturn.text = "Safe Search pe wapas jao"
                }
            }

            BlockReason.DOOM_SCROLL -> {
                tvBadge.text = "DOOM SCROLL GUARD"
                tvReason.text = detailText.ifEmpty { "Continuous scrolling detected. Break lo aur focus karo." }
                tvUsageInfo.text = "Sitting scrolls: $usedMin / $limitMin"
                if (isYouTube) {
                    btnSafeReturn.visibility = View.VISIBLE
                    btnSafeReturn.text = "YouTube Home pe wapas jao"
                }
            }

            BlockReason.DAILY_LIMIT, BlockReason.SHORT_LIMIT -> {
                tvBadge.text = if (isShortVideo) "REELS / SHORTS LIMIT" else "DAILY LIMIT"
                tvReason.text = if (isShortVideo) {
                    "$appName ka aaj ka short-video limit khatam ho gaya."
                } else {
                    "$appName ka aaj ka daily limit khatam ho gaya."
                }
                tvUsageInfo.text = "Used today: ${DateUtil.formatMinutes(usedMin)} / ${DateUtil.formatMinutes(limitMin)}"

                if (isShortVideo && isYouTube) {
                    btnSafeReturn.visibility = View.VISIBLE
                    btnSafeReturn.text = "YouTube Home pe wapas jao (Shorts chhodo)"
                }

                val emergUsed = prefs.getEmergencyMinutesToday(appId)
                val rem = (FocusPreferences.MAX_EMERGENCY_MIN_PER_DAY - emergUsed).coerceAtLeast(0)

                if (rem > 0) {
                    layoutEmergency.visibility = View.VISIBLE
                    tvEmergencyInfo.text = "Emergency me aaj kul 20 min tak mil sakta hai (bacha: $rem min)."
                    btnEmg5.visibility = if (5 <= rem) View.VISIBLE else View.GONE
                    btnEmg10.visibility = if (10 <= rem) View.VISIBLE else View.GONE
                    btnEmg15.visibility = if (15 <= rem) View.VISIBLE else View.GONE
                    btnEmg20.visibility = if (20 <= rem) View.VISIBLE else View.GONE
                } else if (allowPassword) {
                    val pwConfig = prefs.getPasswordConfig()
                    if (pwConfig != null) {
                        layoutPassword.visibility = View.VISIBLE
                        checkOngoingLockout()
                    } else {
                        tvNoPasswordNotice.visibility = View.VISIBLE
                        tvNoPasswordNotice.text =
                            "Emergency khatam. Setup me password set nahi hai."
                    }
                } else {
                    tvNoPasswordNotice.visibility = View.VISIBLE
                    tvNoPasswordNotice.text =
                        "Emergency khatam. $appName par password override band hai."
                }
            }
        }
    }

    private fun grantEmergency(minutes: Int) {
        if (!prefs.addEmergencyMinutesToday(appId, minutes)) {
            Toast.makeText(this, "Emergency me aaj 20 min se zyada nahi milta", Toast.LENGTH_SHORT).show()
            renderUi()
            return
        }
        FocusMonitorService.startOrRefresh(this)
        Toast.makeText(this, "+$minutes min emergency mila", Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun tryPasswordUnlock() {
        val pwConfig = prefs.getPasswordConfig() ?: return
        val entered = etPassword.text?.toString().orEmpty()
        if (entered.isEmpty()) {
            tvPwError.visibility = View.VISIBLE
            tvPwError.text = "Pehle password likho."
            return
        }

        when (val result = PasswordVerifier.verify(entered, pwConfig, prefs)) {
            is PasswordVerifyResult.Success -> {
                etPassword.setText("")
                tvPwError.visibility = View.GONE
                prefs.addPasswordExtraMinutesToday(appId, appName, 15)
                FocusMonitorService.startOrRefresh(this)
                Toast.makeText(this, "$appName: +15 min unlocked", Toast.LENGTH_SHORT).show()
                finish()
            }

            is PasswordVerifyResult.Wrong -> {
                etPassword.setText("")
                tvPwError.visibility = View.VISIBLE
                tvPwError.text = "Galat password. ${result.attemptsLeft} try baaki, phir 30s lock."
            }

            is PasswordVerifyResult.Locked -> {
                etPassword.setText("")
                startLockCountdown(result.waitSeconds * 1000L)
            }
        }
    }

    private fun checkOngoingLockout() {
        val lockUntil = prefs.getPasswordLockUntilMs()
        val remaining = lockUntil - System.currentTimeMillis()
        if (remaining > 0L) {
            startLockCountdown(remaining)
        } else {
            lockTimer?.cancel()
            btnUnlockPassword.isEnabled = true
            etPassword.isEnabled = true
        }
    }

    private fun startLockCountdown(durationMs: Long) {
        lockTimer?.cancel()
        btnUnlockPassword.isEnabled = false
        etPassword.isEnabled = false
        tvPwError.visibility = View.VISIBLE

        lockTimer = object : CountDownTimer(durationMs, 1000L) {
            override fun onTick(millisUntilFinished: Long) {
                val sec = ((millisUntilFinished + 999L) / 1000L).toInt().coerceAtLeast(1)
                tvPwError.text = "3 galat try! $sec second baad try karo."
            }

            override fun onFinish() {
                btnUnlockPassword.isEnabled = true
                etPassword.isEnabled = true
                tvPwError.visibility = View.GONE
            }
        }.start()
    }

    private fun goToHomeScreen() {
        val home = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        startActivity(home)
        finish()
    }

    companion object {
        @Volatile
        var isShowing: Boolean = false

        const val EXTRA_APP_ID = "app_id"
        const val EXTRA_APP_NAME = "app_name"
        const val EXTRA_PACKAGE_NAME = "package_name"
        const val EXTRA_REASON = "reason"
        const val EXTRA_USED_MIN = "used_min"
        const val EXTRA_LIMIT_MIN = "limit_min"
        const val EXTRA_ALLOW_PASSWORD = "allow_password"
        const val EXTRA_IS_SHORT_VIDEO = "is_short_video"
        const val EXTRA_DETAIL_TEXT = "detail_text"

        private val QUOTES = listOf(
            "Reels kal bhi wahi rahengi. Tera exam kal wahi nahi rahega.",
            "Tera phone tujhe kabhi thank you nahi bolega. Teri mehnat bolegi.",
            "Jo tu aaj nahi padhega, kal koi aur padh kar tujhse aage nikal jayega.",
            "Bore hona sign hai ki dimag ko dopamine ki aadat lagi hai. Baithe reh, wo tutegi.",
            "Abhi ka focus thoda mushkil hai, par backlog ka pachtawa usse kai zyada bhari hota hai."
        )
    }
}
