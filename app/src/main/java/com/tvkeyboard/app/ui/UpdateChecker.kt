package com.tvkeyboard.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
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

    fun getCurrentVersionCode(context: Context): Long =
        try {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                info.versionCode.toLong()
            }
        } catch (_: Exception) {
            0L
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
            if (tag.isBlank()) return null

            val displayTag: String
            if (tag.equals("latest", ignoreCase = true)) {
                val body = json.optString("body")
                val match = Regex("""<!--\s*build:(\d+)\s*-->""").find(body) ?: return null
                val remoteBuild = match.groupValues[1].toLongOrNull() ?: return null
                val localBuild = getCurrentVersionCode(context)
                if (remoteBuild <= localBuild) return null
                displayTag = "build-$remoteBuild"
            } else {
                val current = getCurrentVersion(context)
                if (compareSemVer(tag, current) <= 0) return null
                displayTag = tag
            }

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
            TvUpdateInfo(displayTag, downloadUrl)
        } catch (_: Exception) {
            null
        }
    }

    fun downloadApk(context: Context, info: TvUpdateInfo, onProgress: (Int) -> Unit): File {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val target = File(dir, "tv-keyboard-${info.latestTag}.apk")
        val temp = File(dir, "update.apk.part")

        var url = URL(info.downloadUrl)
        var conn: HttpURLConnection
        var redirects = 0
        while (true) {
            conn = (url.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 15_000
                readTimeout = 60_000
                setRequestProperty("User-Agent", "TVKeyboard-Android-Updater")
            }
            val code = conn.responseCode
            if (code in 301..308 && redirects < 6) {
                val loc = conn.getHeaderField("Location") ?: break
                conn.disconnect()
                url = URL(loc)
                redirects++
                continue
            }
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            break
        }

        val total = conn.contentLengthLong
        conn.inputStream.use { input ->
            FileOutputStream(temp).use { out ->
                val buf = ByteArray(64 * 1024)
                var readTotal = 0L
                var lastPct = -1
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    readTotal += n
                    if (total > 0) {
                        val pct = ((readTotal * 100L) / total).toInt().coerceIn(0, 100)
                        if (pct != lastPct) {
                            lastPct = pct
                            onProgress(pct)
                        }
                    }
                }
            }
        }
        conn.disconnect()
        if (target.exists()) target.delete()
        temp.renameTo(target)
        return target
    }

    fun installApk(context: Context, apkFile: File): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            val permIntent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(permIntent)
            return false
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        return true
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
