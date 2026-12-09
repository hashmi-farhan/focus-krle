package com.focuskrle.app.service

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.focuskrle.app.FocusApp
import com.focuskrle.app.MainActivity
import com.focuskrle.app.R
import com.focuskrle.app.data.DateUtil
import com.focuskrle.app.data.FocusPreferences
import com.focuskrle.app.usage.UsageTracker

class FocusMonitorService : Service() {

    private lateinit var prefs: FocusPreferences
    private lateinit var usageTracker: UsageTracker
    private val handler = Handler(Looper.getMainLooper())

    private val updateRunnable = object : Runnable {
        override fun run() {
            updateNotification()
            handler.postDelayed(this, UPDATE_INTERVAL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefs = FocusPreferences(this)
        usageTracker = UsageTracker(this, prefs)
        val initial = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                initial,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, initial)
        }
        handler.postDelayed(updateRunnable, UPDATE_INTERVAL_MS)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        updateNotification()
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(updateRunnable)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun updateNotification() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        nm.notify(NOTIFICATION_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val summary = usageTracker.getScreenTimeSummary()
        val totalText = DateUtil.formatDurationSeconds(summary.totalSeconds)
        val topText = if (summary.topAppSeconds > 0L) {
            "${summary.topAppName} (${DateUtil.formatDurationSeconds(summary.topAppSeconds)})"
        } else {
            "No usage yet"
        }
        val focusText = DateUtil.formatMinutes(summary.focusMinutes)
        val contentLine = "Today's screen time: $totalText · $topText · focus $focusText"

        val inboxStyle = NotificationCompat.InboxStyle()
            .setBigContentTitle("Screen time today: $totalText · Focus: $focusText")

        if (summary.topAppsList.isEmpty()) {
            inboxStyle.addLine("Grant Usage Access to track app-by-app time.")
        } else {
            for ((name, sec) in summary.topAppsList) {
                inboxStyle.addLine("$name — ${DateUtil.formatDurationSeconds(sec)}")
            }
        }

        val scrollCfg = prefs.getScrollGuardConfig()
        if (scrollCfg.scrollCounterOn) {
            val scrolls = prefs.getTodayScrollCountTotal()
            inboxStyle.addLine("Reels / Shorts scrolled today: $scrolls")
        }

        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val session = prefs.getSession()
        val studyOn = prefs.isStudyModeEffectivelyActive()
        val title = when {
            session != null && session.isActiveFocus() -> {
                val labelPart = if (session.label.isNotBlank()) " · ${session.label}" else ""
                if (session.strict) "focuskrle · Strict Focus ON$labelPart"
                else "focuskrle · Focus ON$labelPart"
            }
            studyOn -> "focuskrle · Study Mode ON"
            else -> "focuskrle"
        }

        return NotificationCompat.Builder(this, FocusApp.CHANNEL_MONITOR_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(contentLine)
            .setStyle(inboxStyle)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(pendingIntent)
            .build()
    }

    companion object {
        private const val NOTIFICATION_ID = 1001
        private const val UPDATE_INTERVAL_MS = 60_000L
        const val ACTION_REFRESH = "com.focuskrle.app.ACTION_REFRESH"

        fun startOrRefresh(context: Context) {
            val intent = Intent(context, FocusMonitorService::class.java).apply {
                action = ACTION_REFRESH
            }
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (_: Exception) {
            }
        }
    }
}
