package com.tvkeyboard.app.media

data class DetectedStream(
    val url: String,
    val title: String = "",
    val contentType: String = guessContentType(url),
    val qualityHint: String = guessQuality(url),
    val referer: String = "",
    val origin: String = "",
    val userAgent: String = "",
    val cookies: String = ""
) {
    val isHls: Boolean
        get() = contentType.contains("mpegurl", ignoreCase = true) ||
            url.substringBefore('?').endsWith(".m3u8", ignoreCase = true) ||
            url.contains(".m3u8", ignoreCase = true)

    val formatBadge: String
        get() = when {
            isHls -> "HLS"
            url.contains(".mpd", ignoreCase = true) -> "DASH"
            url.contains(".mp4", ignoreCase = true) -> "MP4"
            url.contains(".mkv", ignoreCase = true) -> "MKV"
            url.contains(".webm", ignoreCase = true) -> "WEBM"
            else -> "VIDEO"
        }

    companion object {
        fun guessContentType(url: String): String {
            val clean = url.substringBefore('?').lowercase()
            return when {
                clean.endsWith(".m3u8") || url.lowercase().contains(".m3u8") -> "application/x-mpegURL"
                clean.endsWith(".mpd") || url.lowercase().contains(".mpd") -> "application/dash+xml"
                clean.endsWith(".webm") -> "video/webm"
                clean.endsWith(".mkv") -> "video/x-matroska"
                else -> "video/mp4"
            }
        }

        fun guessQuality(url: String): String {
            val match = Regex("""(?<!\d)(2160|1440|1080|720|480|360)p?(?!\d)""", RegexOption.IGNORE_CASE).find(url)
            return match?.let { "${it.groupValues[1]}p" } ?: ""
        }
    }
}

data class DetectedEpisode(
    val id: String,
    val title: String,
    val seasonIndex: Int = 0,
    val streamUrl: String? = null,
    val domSelector: String? = null,
    val domIndex: Int = -1,
    val isSelected: Boolean = false
)

data class DetectedSeason(
    val id: String,
    val title: String,
    val episodes: List<DetectedEpisode> = emptyList(),
    val domSelector: String? = null,
    val domIndex: Int = -1,
    val isSelected: Boolean = false
)
