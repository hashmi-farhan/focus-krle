package com.focuskrle.app.usage

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject

object InstalledAppsProvider {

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
        val items = ArrayList<Pair<String, String>>()
        val ownPkg = context.packageName

        for (ri in resolveInfos) {
            val activityInfo = ri.activityInfo ?: continue
            val pkg = activityInfo.packageName ?: continue
            if (pkg == ownPkg || !seen.add(pkg)) continue
            val label = ri.loadLabel(pm)?.toString()?.trim().orEmpty()
            if (label.isNotEmpty()) {
                items.add(label to pkg)
            }
        }

        items.sortBy { it.first.lowercase() }

        val arr = JSONArray()
        for ((name, pkg) in items) {
            arr.put(
                JSONObject().apply {
                    put("name", name)
                    put("pkg", pkg)
                }
            )
        }
        return arr.toString()
    }
}
