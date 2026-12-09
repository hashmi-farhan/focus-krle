package com.focuskrle.app.blocker

import android.content.Context
import android.content.Intent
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
 * Floating side overlay banner shown while doom-scrolling when "Display over other apps" is enabled.
 * Rotates both consequences and hard-hitting quotes on every trigger.
 */
class DoomOverlayManager(private val context: Context) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var overlayView: View? = null
    private var quoteIndex = (DOOM_QUOTES.indices).random()
    private var consequenceIndex = (CONSEQUENCES.indices).random()

    private val autoHideRunnable = Runnable { hide() }

    fun show(scrollCount: Int, contextLabel: String) {
        if (!Settings.canDrawOverlays(context) || windowManager == null) return

        mainHandler.post {
            val quote = DOOM_QUOTES[quoteIndex % DOOM_QUOTES.size]
            val consequence = CONSEQUENCES[consequenceIndex % CONSEQUENCES.size]
            quoteIndex++
            consequenceIndex++

            hideInternal()

            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(12))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#F20E111B"))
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
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

            val stopBtn = TextView(context).apply {
                text = "Stop"
                setTextColor(Color.parseColor("#FFFFFF"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setPadding(dp(8), dp(3), dp(8), dp(3))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#FF5A36"))
                    cornerRadius = dp(8).toFloat()
                }
                setOnClickListener {
                    hide()
                    val home = Intent(Intent.ACTION_MAIN).apply {
                        addCategory(Intent.CATEGORY_HOME)
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                    context.startActivity(home)
                }
            }

            val closeBtn = TextView(context).apply {
                text = "✕"
                setTextColor(Color.parseColor("#9199B6"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setPadding(dp(10), 0, dp(2), 0)
                setOnClickListener { hide() }
            }

            topRow.addView(title)
            topRow.addView(stopBtn)
            topRow.addView(closeBtn)

            val consequenceView = TextView(context).apply {
                text = consequence
                setTextColor(Color.parseColor("#F59E0B"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                setPadding(0, dp(5), 0, 0)
            }

            val quoteView = TextView(context).apply {
                text = quote
                setTextColor(Color.parseColor("#EEF0F8"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                setPadding(0, dp(4), 0, 0)
            }

            card.addView(topRow)
            card.addView(consequenceView)
            card.addView(quoteView)

            val params = WindowManager.LayoutParams(
                dp(304),
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.END
                x = dp(10)
                y = dp(44)
            }

            try {
                windowManager.addView(card, params)
                overlayView = card
                mainHandler.removeCallbacks(autoHideRunnable)
                mainHandler.postDelayed(autoHideRunnable, 9000L)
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
        val CONSEQUENCES = listOf(
            "Consequence: Har 10 min scroll = ~15% kam focus aur backlog ka risk.",
            "Consequence: Dopamine fatigue — padhai boring lagne lagegi aur yaad nahi rahega.",
            "Consequence: Sleep & memory retention dono girte hain continuous scrolling se.",
            "Consequence: 30 seconds ka ek aur reel 30 minutes me badal jata hai."
        )

        val DOOM_QUOTES = listOf(
            "Ek aur reel = 0 progress. Tera future is scroll ke piche chhoot raha hai.",
            "Algorithms tujhe control kar rahe hain. Phone rakh aur apna control wapas le.",
            "Tu thaka nahi hai, tera dimag bas cheap dopamine maang raha hai. Band kar.",
            "Har 10 scroll tere 15 minute kha jate hain. Kal exam ko kya jawab dega?",
            "Scroll karne se sirf regret milta hai, result nahi. Abhi ruk ja.",
            "Jo log aaj aage nikal rahe hain, wo is waqt padh rahe hain, scroll nahi kar rahe.",
            "Teri attention bik rahi hai aur tu free me de raha hai. Stop scrolling now.",
            "Aaj ka 1 ghanta waste karna kal ke 10 ghante ka pressure banata hai.",
            "Reels khatam nahi hongi, par tera aaj ka din zaroor khatam ho jayega.",
            "Discipline ka matlab hai tab rukna jab man aur scroll karne ka kare.",
            "Tera goal bada hai — itne saste distraction par apna time mat bech.",
            "Jo tu abhi dekh raha hai wo 5 minute baad yaad bhi nahi rahega. Padh le."
        )
    }
}
