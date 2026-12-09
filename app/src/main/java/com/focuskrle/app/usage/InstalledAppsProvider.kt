package com.focuskrle.app.usage

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap

object InstalledAppsProvider {

    private val iconCache = ConcurrentHashMap<String, String>()

    private val COMMON_DISTRACTING_PKGS = setOf(
        "com.instagram.android",
        "com.facebook.katana",
        "com.facebook.lite",
        "com.snapchat.android",
        "com.whatsapp",
        "com.whatsapp.w4b",
        "com.google.android.youtube",
        "app.revanced.android.youtube",
        "org.telegram.messenger",
        "com.twitter.android",
        "com.reddit.frontpage",
        "com.pinterest",
        "com.netflix.mediaclient",
        "com.amazon.avod.thirdpartyclient",
        "in.startv.hotstar",
        "com.pubg.imobile",
        "com.dts.freefireth",
        "com.dts.freefiremax",
        "com.king.candycrushsaga",
        "com.ludo.king",
        "in.mohalla.video",
        "com.eterno.shortvideos",
        "in.swiggy.android",
        "com.application.zomato",
        "in.amazon.mShop.android.shopping",
        "com.flipkart.android",
        "com.meesho.supply"
    )

    private val COMMON_DISTRACTING_NAMES = Regex(
        "(instagram|facebook|snapchat|whatsapp|youtube|telegram|twitter|\\bx\\b|reddit|pinterest|netflix|hotstar|prime video|bgmi|pubg|free fire|candy crush|ludo|moj|josh|roposo|tinder|bumble|discord|twitch)",
        RegexOption.IGNORE_CASE
    )

    fun getLaunchableAppsJson(context: Context): String {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }

        val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, 0)
        }

        val seen = HashSet<String>()
        val items = ArrayList<Triple<String, String, Boolean>>()
        val ownPkg = context.packageName

        for (ri in resolveInfos) {
            val activityInfo = ri.activityInfo ?: continue
            val pkg = activityInfo.packageName ?: continue
            if (pkg == ownPkg || !seen.add(pkg)) continue
            val label = ri.loadLabel(pm)?.toString()?.trim().orEmpty()
            if (label.isEmpty()) continue
            val isSuggested = pkg in COMMON_DISTRACTING_PKGS || COMMON_DISTRACTING_NAMES.containsMatchIn(label)
            items.add(Triple(label, pkg, isSuggested))
        }

        items.sortBy { it.first.lowercase() }

        val arr = JSONArray()
        for ((name, pkg, suggested) in items) {
            arr.put(
                JSONObject().apply {
                    put("name", name)
                    put("pkg", pkg)
                    put("suggested", suggested)
                    put("hasShortSection", pkg in SHORT_CAPABLE_PKGS)
                }
            )
        }
        return arr.toString()
    }

    fun getAppIconBase64(context: Context, packageName: String): String {
        iconCache[packageName]?.let { return it }
        return try {
            val drawable = context.packageManager.getApplicationIcon(packageName)
            val bmp = drawableToBitmap(drawable, 48)
            val out = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.PNG, 85, out)
            val b64 = "data:image/png;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
            iconCache[packageName] = b64
            b64
        } catch (_: Exception) {
            ""
        }
    }

    private fun drawableToBitmap(drawable: Drawable, sizePx: Int): Bitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            return Bitmap.createScaledBitmap(drawable.bitmap, sizePx, sizePx, true)
        }
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        return bitmap
    }

    private val SHORT_CAPABLE_PKGS = setOf(
        "com.instagram.android",
        "com.google.android.youtube",
        "app.revanced.android.youtube",
        "com.snapchat.android",
        "com.facebook.katana",
        "com.facebook.lite"
    )
}
