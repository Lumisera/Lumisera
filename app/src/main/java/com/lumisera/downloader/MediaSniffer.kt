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

    fun isMedia(url: String, mimeType: String?): Boolean {
        val mime = mimeType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
        if (mime.startsWith("video/") || mime.startsWith("audio/") ||
            mime == "application/vnd.apple.mpegurl" ||
            mime == "application/x-mpegurl" || mime == "application/dash+xml"
        ) return true

        val path = try {
            URI(url).rawPath.orEmpty().lowercase()
        } catch (_: URISyntaxException) {
            return false
        }

        return mediaExtensions.any(path::endsWith)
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

internal fun normalizeBrowserInput(
    input: String,
    searchEngine: SearchEngine = SearchEngine.GOOGLE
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
