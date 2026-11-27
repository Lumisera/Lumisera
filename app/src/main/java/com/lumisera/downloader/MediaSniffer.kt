package com.lumisera.downloader

import java.net.URI
import java.net.URISyntaxException

object MediaSniffer {
    private val mediaExtensions = setOf(
        ".mp4", ".mkv", ".m3u8", ".mpd", ".webm", ".mov",
        ".mp3", ".m4a", ".aac", ".flac", ".ogg", ".opus", ".wav"
    )
    private val blockedHosts = setOf(
        "doubleclick.net",
        "googlesyndication.com",
        "google-analytics.com",
        "adservice.google.com",
        "ads.yahoo.com"
    )
    private val audioExtensions = setOf(".mp3", ".m4a", ".aac", ".flac", ".ogg", ".opus", ".wav")

    fun typeFor(url: String, mimeType: String?): DetectedMediaType? {
        val mime = mimeType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
        val path = try {
            URI(url).rawPath.orEmpty().lowercase()
        } catch (_: URISyntaxException) {
            return mimeType?.let(::typeForMime)
        }

        return when {
            path.endsWith(".m3u8") || mime == "application/vnd.apple.mpegurl" ||
                mime == "application/x-mpegurl" -> DetectedMediaType.HLS
            path.endsWith(".mpd") || mime == "application/dash+xml" -> DetectedMediaType.DASH
            path.endsWith(".mp4") || mime == "video/mp4" -> DetectedMediaType.MP4
            audioExtensions.any(path::endsWith) ||
                mime.startsWith("audio/") -> DetectedMediaType.AUDIO
            mime.startsWith("video/") || mediaExtensions.any(path::endsWith) ->
                DetectedMediaType.VIDEO
            else -> null
        }
    }

    fun isMedia(url: String, mimeType: String?): Boolean = typeFor(url, mimeType) != null

    private fun typeForMime(mimeType: String): DetectedMediaType? {
        val mime = mimeType.substringBefore(';').trim().lowercase()
        return when {
            mime == "application/vnd.apple.mpegurl" || mime == "application/x-mpegurl" ->
                DetectedMediaType.HLS
            mime == "application/dash+xml" -> DetectedMediaType.DASH
            mime == "video/mp4" -> DetectedMediaType.MP4
            mime.startsWith("audio/") -> DetectedMediaType.AUDIO
            mime.startsWith("video/") -> DetectedMediaType.VIDEO
            else -> null
        }
    }

    fun shouldBlock(url: String): Boolean {
        val host = try {
            URI(url).host.orEmpty().lowercase()
        } catch (_: URISyntaxException) {
            return false
        }
        return HostBlocklist.contains(host) || blockedHosts.any { host == it || host.endsWith(".$it") }
    }
}

enum class DetectedMediaType(val label: String) {
    HLS("HLS Stream"),
    DASH("DASH Stream"),
    MP4("MP4 Video"),
    VIDEO("Video File"),
    AUDIO("Audio")
}

internal fun mediaQualityBadge(url: String): String? =
    Regex("""(?i)(?:^|[/_.-])(\d{3,4}p|4k|uhd|hd|sd)(?:[/_.-]|$)""")
        .find(url.substringBefore('?'))
        ?.groupValues
        ?.getOrNull(1)
        ?.uppercase()

internal fun normalizeBrowserInput(
    input: String,
    searchEngine: SearchEngine = SearchEngine.BING
): String? {
    val value = input.trim()
    if (value.isEmpty()) return null
    val candidate = if (value.contains("://")) value else "https://$value"
    val parsed = try {
        URI(candidate)
    } catch (_: URISyntaxException) {
        null
    }
    if (parsed != null && parsed.scheme in setOf("http", "https") && !parsed.host.isNullOrBlank()) {
        return parsed.toASCIIString()
    }
    if (value.any(Char::isWhitespace)) {
        return searchEngine.urlPrefix +
            java.net.URLEncoder.encode(value, java.nio.charset.StandardCharsets.UTF_8.name())
    }
    return null
}
