package com.lumisera.downloader

import java.net.URI
import java.net.URISyntaxException

object MediaSniffer {
    private val mediaExtensions = setOf(".mp4", ".mkv", ".m3u8", ".mpd", ".webm", ".mov")
    private val blockedHosts = setOf(
        "doubleclick.net",
        "googlesyndication.com",
        "google-analytics.com",
        "adservice.google.com",
        "ads.yahoo.com"
    )

    fun isMedia(url: String, mimeType: String?): Boolean {
        val mime = mimeType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
        if (mime.startsWith("video/") || mime == "application/vnd.apple.mpegurl" ||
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
        return blockedHosts.any { host == it || host.endsWith(".$it") }
    }
}
