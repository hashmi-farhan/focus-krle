package com.focuskrle.app.blocker

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Floating overlay banner shown while doom-scrolling when "Display over other apps" is enabled.
 * Rotates through hard-hitting quotes on every trigger.
 */
class DoomOverlayManager(private val context: Context) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var overlayView: View? = null
    private var quoteIndex = (DOOM_QUOTES.indices).random()

    private val autoHideRunnable = Runnable { hide() }

    fun show(scrollCount: Int, contextLabel: String) {
        if (!Settings.canDrawOverlays(context) || windowManager == null) return

        mainHandler.post {
            val quote = DOOM_QUOTES[quoteIndex % DOOM_QUOTES.size]
            quoteIndex++

            hideInternal()

            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(12), dp(16), dp(12))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#EE131622"))
                    setStroke(dp(1), Color.parseColor("#FF5A36"))
                    cornerRadius = dp(16).toFloat()
                }
            }

            val topRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            val title = TextView(context).apply {
                text = "You are scrolling · $scrollCount ($contextLabel)"
                setTextColor(Color.parseColor("#FF5A36"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

            val closeBtn = TextView(context).apply {
                text = "✕"
                setTextColor(Color.parseColor("#9AA3C7"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setPadding(dp(10), 0, 0, 0)
                setOnClickListener { hide() }
            }

            topRow.addView(title)
            topRow.addView(closeBtn)

            val quoteView = TextView(context).apply {
                text = quote
                setTextColor(Color.parseColor("#ECEFFA"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setPadding(0, dp(4), 0, 0)
            }

            card.addView(topRow)
            card.addView(quoteView)

            val params = WindowManager.LayoutParams(
                dp(300),
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.END
                x = dp(12)
                y = dp(48)
            }

            try {
                windowManager.addView(card, params)
                overlayView = card
                mainHandler.removeCallbacks(autoHideRunnable)
                mainHandler.postDelayed(autoHideRunnable, 7500L)
            } catch (_: Exception) {
                overlayView = null
            }
        }
    }

    fun hide() {
        mainHandler.post { hideInternal() }
    }

    private fun hideInternal() {
        mainHandler.removeCallbacks(autoHideRunnable)
        val view = overlayView ?: return
        try {
            windowManager?.removeViewImmediate(view)
        } catch (_: Exception) {
        } finally {
            overlayView = null
        }
    }

    private fun dp(v: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            v.toFloat(),
            context.resources.displayMetrics
        ).toInt()

    companion object {
        val DOOM_QUOTES = listOf(
            "Ek aur reel = 0 progress. Tera future is scroll ke piche chhoot raha hai.",
            "Algorithms tujhe control kar rahe hain. Phone rakh aur apna control wapas le.",
            "Tu thaka nahi hai, tera dimag bas cheap dopamine maang raha hai. Band kar.",
            "Har 10 scroll tere 15 minute kha jate hain. Kal exam ko kya jawab dega?",
            "Scroll karne se sirf regret milta hai, result nahi. Abhi ruk ja.",
            "Jo log aaj aage nikal rahe hain, wo is waqt padh rahe hain, scroll nahi kar rahe.",
            "Teri attention bik rahi hai aur tu free me de raha hai. Stop scrolling now."
        )
    }
}
