package com.tvkeyboard.app.ui

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class TvUpdateInfo(val latestTag: String, val downloadUrl: String)

object TvUpdateChecker {
    private const val API_URL = "https://api.github.com/repos/denchuk007/tv-keyboard/releases/latest"
    private const val FALLBACK_URL = "https://github.com/denchuk007/tv-keyboard/releases/latest"

    fun getCurrentVersion(context: Context): String =
        try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.0.0"
        } catch (_: Exception) {
            "1.0.0"
        }

    fun check(context: Context): TvUpdateInfo? {
        return try {
            val conn = (URL(API_URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = 6000
                readTimeout = 6000
                setRequestProperty("User-Agent", "TVKeyboard-Android-Updater")
                setRequestProperty("Accept", "application/vnd.github+json")
            }
            if (conn.responseCode !in 200..299) return null
            val json = JSONObject(conn.inputStream.bufferedReader().readText())
            val tag = json.optString("tag_name").trim()
            if (tag.isBlank() || tag.equals("latest", ignoreCase = true)) return null

            val current = getCurrentVersion(context)
            if (compareSemVer(tag, current) <= 0) return null

            var downloadUrl = json.optString("html_url", FALLBACK_URL)
            val assets = json.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    if (a.optString("name").equals("tv-keyboard.apk", ignoreCase = true)) {
                        downloadUrl = a.optString("browser_download_url", downloadUrl)
                        break
                    }
                }
            }
            TvUpdateInfo(tag, downloadUrl)
        } catch (_: Exception) {
            null
        }
    }

    private fun compareSemVer(a: String, b: String): Int {
        val pa = parseParts(a)
        val pb = parseParts(b)
        for (i in 0 until 3) {
            val diff = pa[i].compareTo(pb[i])
            if (diff != 0) return diff
        }
        return 0
    }

    private fun parseParts(raw: String): IntArray {
        val clean = raw.trim().removePrefix("v").removePrefix("V").substringBefore("-")
        val segs = clean.split(".")
        return IntArray(3) { idx -> segs.getOrNull(idx)?.toIntOrNull() ?: 0 }
    }
}
