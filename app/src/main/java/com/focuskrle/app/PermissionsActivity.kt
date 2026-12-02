package com.focuskrle.app

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.focuskrle.app.data.FocusPreferences
import com.focuskrle.app.service.FocusMonitorService
import com.focuskrle.app.util.PermissionHelper

class PermissionsActivity : AppCompatActivity() {

    private lateinit var prefs: FocusPreferences

    private lateinit var tvSummary: TextView
    private lateinit var tvUsageStatus: TextView
    private lateinit var tvAccessibilityStatus: TextView
    private lateinit var tvOverlayStatus: TextView
    private lateinit var tvNotificationStatus: TextView
    private lateinit var btnContinue: Button

    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        refreshPermissionStates()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_permissions)
        prefs = FocusPreferences(this)

        tvSummary = findViewById(R.id.tvSummary)
        tvUsageStatus = findViewById(R.id.tvUsageStatus)
        tvAccessibilityStatus = findViewById(R.id.tvAccessibilityStatus)
        tvOverlayStatus = findViewById(R.id.tvOverlayStatus)
        tvNotificationStatus = findViewById(R.id.tvNotificationStatus)
        btnContinue = findViewById(R.id.btnContinue)

        findViewById<Button>(R.id.btnUsage).setOnClickListener {
            startActivity(PermissionHelper.usageAccessIntent())
        }

        findViewById<Button>(R.id.btnAccessibility).setOnClickListener {
            startActivity(PermissionHelper.accessibilityIntent())
        }

        findViewById<Button>(R.id.btnAppInfo).setOnClickListener {
            startActivity(PermissionHelper.appInfoIntent(this))
        }

        findViewById<Button>(R.id.btnOverlay).setOnClickListener {
            startActivity(PermissionHelper.overlayIntent(this))
        }

        findViewById<Button>(R.id.btnNotifications).setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                !PermissionHelper.hasNotificationsPermission(this)
            ) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                startActivity(PermissionHelper.notificationSettingsIntent(this))
            }
        }

        btnContinue.setOnClickListener {
            prefs.setOnboardingShown(true)
            FocusMonitorService.startOrRefresh(this)
            startActivity(
                Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
            )
            finish()
        }
    }

    override fun onResume() {
        super.onResume()
        refreshPermissionStates()
    }

    private fun refreshPermissionStates() {
        val usage = PermissionHelper.hasUsageAccess(this)
        val acc = PermissionHelper.isAccessibilityEnabled(this)
        val ov = PermissionHelper.canDrawOverlays(this)
        val notif = PermissionHelper.hasNotificationsPermission(this)

        updateStatusBadge(tvUsageStatus, usage)
        updateStatusBadge(tvAccessibilityStatus, acc)
        updateStatusBadge(tvOverlayStatus, ov)
        updateStatusBadge(tvNotificationStatus, notif)

        val grantedCount = listOf(usage, acc, ov, notif).count { it }
        if (grantedCount == 4) {
            tvSummary.text = "4 / 4 permissions ON — sab ready hai!"
            tvSummary.setTextColor(ContextCompat.getColor(this, R.color.ok))
            btnContinue.text = "Sab ON hai · focuskrle kholo"
        } else {
            tvSummary.text = "$grantedCount / 4 permissions ON"
            tvSummary.setTextColor(ContextCompat.getColor(this, R.color.warn))
            btnContinue.text = "Abhi app kholo (baad me bhi ON kar sakte ho)"
        }

        if (notif) {
            FocusMonitorService.startOrRefresh(this)
        }
    }

    private fun updateStatusBadge(view: TextView, enabled: Boolean) {
        if (enabled) {
            view.text = "ON"
            view.setTextColor(ContextCompat.getColor(this, R.color.ok))
        } else {
            view.text = "OFF"
            view.setTextColor(ContextCompat.getColor(this, R.color.bad))
        }
    }
}
