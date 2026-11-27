package com.lumisera.downloader

import android.content.Context
import android.net.Uri

data class DownloadSettings(
    val saveDirectory: String = "Download/Lumisera",
    val maxConcurrent: Int = 3,
    val defaultThreads: Int = 8,
    val speedLimitKbps: Int = 0,
    val wifiOnly: Boolean = false,
    val adBlockEnabled: Boolean = true,
    val searchEngine: SearchEngine = SearchEngine.GOOGLE
)

enum class SearchEngine(val label: String, val homepageUrl: String, val urlPrefix: String) {
    DUCKDUCKGO("DuckDuckGo", "https://duckduckgo.com/", "https://duckduckgo.com/?q="),
    BING("Bing", "https://www.bing.com/", "https://www.bing.com/search?q="),
    BRAVE("Brave", "https://search.brave.com/", "https://search.brave.com/search?q="),
    GOOGLE("Google", "https://www.google.com/", "https://www.google.com/search?q=")
}

object DownloadSettingsStore {
    private const val PREFS = "download_settings"

    fun read(context: Context): DownloadSettings {
        val preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val rawEngine = preferences.getString("searchEngine", SearchEngine.GOOGLE.name)
        return DownloadSettings(
            saveDirectory = preferences.getString("saveDirectory", "Download/Lumisera")
                ?: "Download/Lumisera",
            maxConcurrent = preferences.getInt("maxConcurrent", 3).coerceIn(1, 10),
            defaultThreads = preferences.getInt("defaultThreads", 8).coerceIn(1, 64),
            speedLimitKbps = preferences.getInt("speedLimitKbps", 0).coerceIn(0, 1_000_000),
            wifiOnly = preferences.getBoolean("wifiOnly", false),
            adBlockEnabled = preferences.getBoolean("adBlockEnabled", true),
            searchEngine = SearchEngine.entries.firstOrNull { it.name == rawEngine } ?: SearchEngine.GOOGLE
        )
    }

    fun write(context: Context, settings: DownloadSettings) {
        require(settings.saveDirectory.startsWith("Download/"))
        require(settings.saveDirectory.split('/').none { it == ".." || it.isBlank() })
        require(settings.maxConcurrent in 1..10)
        require(settings.defaultThreads in 1..64)
        require(settings.speedLimitKbps in 0..1_000_000)
        check(
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("saveDirectory", settings.saveDirectory)
                .putInt("maxConcurrent", settings.maxConcurrent)
                .putInt("defaultThreads", settings.defaultThreads)
                .putInt("speedLimitKbps", settings.speedLimitKbps)
                .putBoolean("wifiOnly", settings.wifiOnly)
                .putBoolean("adBlockEnabled", settings.adBlockEnabled)
                .putString("searchEngine", settings.searchEngine.name)
                .commit()
        ) { "Failed to save download settings" }
    }

    fun fileNameFromUrl(url: String): String? =
        Uri.parse(url).lastPathSegment?.takeIf(String::isNotBlank)
}
