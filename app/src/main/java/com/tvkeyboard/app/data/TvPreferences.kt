package com.tvkeyboard.app.data

import android.content.Context
import com.tvkeyboard.app.protocol.TvPlatform

data class SavedTv(
    val host: String,
    val name: String,
    val platform: TvPlatform = TvPlatform.ANDROID_TV
)

class TvPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("tv_keyboard_prefs", Context.MODE_PRIVATE)

    var language: String
        get() = prefs.getString(KEY_LANGUAGE, "system")?.trim() ?: "system"
        set(value) { prefs.edit().putString(KEY_LANGUAGE, value.trim()).apply() }

    var theme: String
        get() = prefs.getString(KEY_THEME, "system")?.trim() ?: "system"
        set(value) { prefs.edit().putString(KEY_THEME, value.trim()).apply() }

    fun saveLastTv(host: String, name: String, platform: TvPlatform = TvPlatform.ANDROID_TV) {
        prefs.edit()
            .putString(KEY_HOST, host)
            .putString(KEY_NAME, name)
            .putString(KEY_PLATFORM, platform.id)
            .apply()
    }

    fun getLastTv(): SavedTv? {
        val host = prefs.getString(KEY_HOST, null) ?: return null
        if (host.isBlank()) return null
        val name = prefs.getString(KEY_NAME, host) ?: host
        val platform = TvPlatform.fromId(prefs.getString(KEY_PLATFORM, null))
        return SavedTv(host = host, name = name, platform = platform)
    }

    fun isPaired(host: String): Boolean {
        return prefs.getStringSet(KEY_PAIRED_HOSTS, emptySet())?.contains(host) == true
    }

    fun markPaired(host: String) {
        val set = prefs.getStringSet(KEY_PAIRED_HOSTS, emptySet())?.toMutableSet() ?: mutableSetOf()
        set.add(host)
        prefs.edit().putStringSet(KEY_PAIRED_HOSTS, set).apply()
    }

    fun unmarkPaired(host: String) {
        val set = prefs.getStringSet(KEY_PAIRED_HOSTS, emptySet())?.toMutableSet() ?: mutableSetOf()
        set.remove(host)
        prefs.edit().putStringSet(KEY_PAIRED_HOSTS, set).apply()
    }

    fun getWebOsClientKey(host: String): String? =
        prefs.getString("$KEY_WEBOS_PREFIX$host", null)?.takeIf { it.isNotBlank() }

    fun saveWebOsClientKey(host: String, clientKey: String) {
        prefs.edit().putString("$KEY_WEBOS_PREFIX$host", clientKey).apply()
    }

    companion object {
        private const val KEY_HOST = "last_tv_host"
        private const val KEY_NAME = "last_tv_name"
        private const val KEY_PLATFORM = "last_tv_platform"
        private const val KEY_PAIRED_HOSTS = "paired_hosts"
        private const val KEY_WEBOS_PREFIX = "webos_key_"
        private const val KEY_LANGUAGE = "app_language"
        private const val KEY_THEME = "app_theme"
    }
}
