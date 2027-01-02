package com.tvkeyboard.app.protocol

enum class TvPlatform(val id: String, val badge: String) {
    ANDROID_TV("android_tv", "Android TV"),
    LG_WEBOS("lg_webos", "LG webOS");

    companion object {
        fun fromId(raw: String?): TvPlatform =
            entries.firstOrNull { it.id == raw } ?: ANDROID_TV
    }
}
