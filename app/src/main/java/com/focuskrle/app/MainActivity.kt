package com.focuskrle.app

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import com.focuskrle.app.bridge.FocusJsBridge
import com.focuskrle.app.data.FocusPreferences
import com.focuskrle.app.service.FocusMonitorService
import com.focuskrle.app.usage.UsageTracker
import com.focuskrle.app.util.PermissionHelper

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var prefs: FocusPreferences
    private lateinit var usageTracker: UsageTracker
    private var webLoaded = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        prefs = FocusPreferences(this)
        usageTracker = UsageTracker(this, prefs)

        if (!prefs.hasShownOnboarding() && !PermissionHelper.allCoreGranted(this)) {
            startActivity(Intent(this, PermissionsActivity::class.java))
        }

        webView = findViewById(R.id.webView)
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = true
            cacheMode = WebSettings.LOAD_DEFAULT
            useWideViewPort = true
            loadWithOverviewMode = true
        }

        webView.webChromeClient = WebChromeClient()
        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                webLoaded = true
                notifyWebResume()
            }
        }

        webView.addJavascriptInterface(
            FocusJsBridge(this, prefs, usageTracker),
            "AndroidBridge"
        )
        webView.loadUrl("file:///android_asset/index.html")

        FocusMonitorService.startOrRefresh(this)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) {
                    webView.goBack()
                } else {
                    finish()
                }
            }
        })
    }

    override fun onResume() {
        super.onResume()
        FocusMonitorService.startOrRefresh(this)
        if (webLoaded) {
            notifyWebResume()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == FocusJsBridge.REQ_POST_NOTIFICATIONS) {
            FocusMonitorService.startOrRefresh(this)
            notifyWebResume()
        }
    }

    private fun notifyWebResume() {
        webView.evaluateJavascript(
            "if (window.onNativeResume) { window.onNativeResume(); }",
            null
        )
    }
}
