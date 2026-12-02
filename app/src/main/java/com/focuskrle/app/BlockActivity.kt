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
import com.focuskrle.app.blocker.PasswordVerifier
import com.focuskrle.app.blocker.PasswordVerifyResult
import com.focuskrle.app.data.BlockReason
import com.focuskrle.app.data.DateUtil
import com.focuskrle.app.data.FocusPreferences
import com.focuskrle.app.service.FocusMonitorService

class BlockActivity : AppCompatActivity() {

    private lateinit var prefs: FocusPreferences

    private var appId: String = ""
    private var appName: String = ""
    private var reason: BlockReason = BlockReason.DAILY_LIMIT
    private var usedMin: Int = 0
    private var limitMin: Int = 0
    private var allowPassword: Boolean = true
    private var isShortVideo: Boolean = false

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
    }

    private fun readExtras(intent: Intent) {
        appId = intent.getStringExtra(EXTRA_APP_ID).orEmpty()
        appName = intent.getStringExtra(EXTRA_APP_NAME) ?: "App"
        val reasonName = intent.getStringExtra(EXTRA_REASON) ?: BlockReason.DAILY_LIMIT.name
        reason = runCatching { BlockReason.valueOf(reasonName) }.getOrDefault(BlockReason.DAILY_LIMIT)
        usedMin = intent.getIntExtra(EXTRA_USED_MIN, 0)
        limitMin = intent.getIntExtra(EXTRA_LIMIT_MIN, 0)
        allowPassword = intent.getBooleanExtra(EXTRA_ALLOW_PASSWORD, true)
        isShortVideo = intent.getBooleanExtra(EXTRA_IS_SHORT_VIDEO, false)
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
        val randomQuote = QUOTES.random()
        tvQuote.text = if (goal.isNotEmpty()) {
            "$randomQuote\n\nTera goal: $goal"
        } else {
            randomQuote
        }

        layoutEmergency.visibility = View.GONE
        layoutPassword.visibility = View.GONE
        tvNoPasswordNotice.visibility = View.GONE

        when (reason) {
            BlockReason.STRICT_FOCUS -> {
                tvBadge.text = "STRICT FOCUS"
                tvReason.text = "Strict focus session chal raha hai. Timer khatam hone tak $appName lock rahega."
                val session = prefs.getSession()
                tvUsageInfo.text = if (session != null && session.label.isNotBlank()) {
                    "Padhai: ${session.label}"
                } else {
                    "Koi emergency ya password override nahi chalega."
                }
            }
            BlockReason.FULL_BLOCK -> {
                tvBadge.text = "POORA BLOCK"
                tvReason.text = "$appName ko poori tarah block kiya gaya hai (daily limit 0 min)."
                tvUsageInfo.text = "Ise apps list me jaakar hi badal sakte ho."
            }
            BlockReason.ADULT_CONTENT -> {
                tvBadge.text = "ADULT SHIELD"
                tvReason.text = "Adult/explicit content pakda gaya. Ye browser tab block kiya gaya hai."
                tvUsageInfo.text = "Study mode & Adult shield chalu hai."
            }
            BlockReason.DAILY_LIMIT, BlockReason.SHORT_LIMIT -> {
                tvBadge.text = if (isShortVideo) "REELS / SHORTS LIMIT" else "DAILY LIMIT"
                tvReason.text = if (isShortVideo) {
                    "$appName ka aaj ka short-video limit khatam ho gaya."
                } else {
                    "$appName ka aaj ka daily limit khatam ho gaya."
                }
                tvUsageInfo.text = "Aaj use: ${DateUtil.formatMinutes(usedMin)} / ${DateUtil.formatMinutes(limitMin)}"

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
                            "Emergency khatam. Password set nahi hai, isliye override band hai. Setup tab me password lagao."
                    }
                } else {
                    tvNoPasswordNotice.visibility = View.VISIBLE
                    tvNoPasswordNotice.text =
                        "Emergency khatam. $appName par password override band hai — ab kal khulega."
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
                Toast.makeText(this, "$appName: +15 min khule", Toast.LENGTH_SHORT).show()
                finish()
            }
            is PasswordVerifyResult.Wrong -> {
                etPassword.setText("")
                tvPwError.visibility = View.VISIBLE
                tvPwError.text = "Galat password. ${result.attemptsLeft} koshish baaki, phir 30s lock lagega."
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
                tvPwError.text = "3 galat try! Ruko, $sec second baad try karo."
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

        private val QUOTES = listOf(
            "Aaj jo 25 minute tu scroll me phenk raha hai, wahi 25 minute tere future ki salary me se kat rahe hain.",
            "Reels kal bhi wahi rahengi. Tera exam kal wahi nahi rahega.",
            "Tera phone tujhe kabhi thank you nahi bolega. Teri mehnat bolegi.",
            "Das saal baad tujhe ye yaad nahi hoga ki kitni reels dekhi. Ye zaroor yaad hoga ki tune kya chhoda.",
            "Tere ghar walon ne jo paisa lagaya hai, wo scroll karne ke liye nahi lagaya.",
            "Jo tu aaj nahi padhega, kal koi aur padh kar tujhse aage nikal jayega.",
            "Bore hona sign hai ki dimag ko dopamine ki aadat lagi hai. Baithe reh, wo aadat tutegi."
        )
    }
}
