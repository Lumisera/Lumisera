package com.lumisera.downloader

import android.content.Context
import android.net.Uri

data class DownloadSettings(
    val saveDirectory: String = "Download/Lumisera",
    val maxConcurrent: Int = 3,
    val defaultThreads: Int = 8,
    val speedLimitKbps: Int = 0,
    val duplicateFilePolicy: DuplicateFilePolicy = DuplicateFilePolicy.KEEP_BOTH,
    val removeMissingTasks: Boolean = false,
    val autoSpeedUp: Boolean = false,
    val minimumReassignmentSize: MinimumReassignmentSize = MinimumReassignmentSize.KB256,
    val preserveModificationTime: Boolean = false,
    val wifiOnly: Boolean = false,
    val adBlockEnabled: Boolean = true,
    val searchEngine: SearchEngine = SearchEngine.GOOGLE,
    val mediaFireResolverEnabled: Boolean = true,
    val googleDriveResolverEnabled: Boolean = true,
    val githubHuggingFaceAcceleratorEnabled: Boolean = true,
    val hlsDashPluginEnabled: Boolean = true,
    val preferredResolution: PreferredResolution = PreferredResolution.BEST,
    val torrentP2pPluginEnabled: Boolean = true,
    val torrentDhtEnabled: Boolean = true,
    val torrentTrackerAnnouncementsEnabled: Boolean = true,
    val internetArchivePluginEnabled: Boolean = true
)

enum class DuplicateFilePolicy(val label: String) {
    KEEP_BOTH("Keep both"),
    OVERWRITE("Overwrite"),
    SKIP("Skip")
}

enum class MinimumReassignmentSize(val label: String, val bytes: Long) {
    KB128("128 KB", 128L * 1024),
    KB256("256 KB", 256L * 1024),
    KB512("512 KB", 512L * 1024),
    MB1("1 MB", 1024L * 1024)
}

internal fun downloadPathForDocumentId(documentId: String): String? {
    val downloadsRoot = "primary:Download"
    if (documentId == downloadsRoot) return "Download"
    if (!documentId.startsWith("$downloadsRoot/")) return null

    val subdirectory = documentId.removePrefix("$downloadsRoot/")
    val segments = subdirectory.split('/')
    if (segments.any { it.isBlank() || it == "." || it == ".." }) return null
    return "Download/$subdirectory"
}

enum class PreferredResolution(val label: String, val height: Int?) {
    BEST("Best", null),
    P1080("1080p", 1080),
    P720("720p", 720),
    P480("480p", 480)
}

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
            duplicateFilePolicy = DuplicateFilePolicy.entries.firstOrNull {
                it.name == preferences.getString("duplicateFilePolicy", DuplicateFilePolicy.KEEP_BOTH.name)
            } ?: DuplicateFilePolicy.KEEP_BOTH,
            removeMissingTasks = preferences.getBoolean("removeMissingTasks", false),
            autoSpeedUp = preferences.getBoolean("autoSpeedUp", false),
            minimumReassignmentSize = MinimumReassignmentSize.entries.firstOrNull {
                it.name == preferences.getString(
                    "minimumReassignmentSize",
                    MinimumReassignmentSize.KB256.name
                )
            } ?: MinimumReassignmentSize.KB256,
            preserveModificationTime = preferences.getBoolean("preserveModificationTime", false),
            wifiOnly = preferences.getBoolean("wifiOnly", false),
            adBlockEnabled = preferences.getBoolean("adBlockEnabled", true),
            searchEngine = SearchEngine.entries.firstOrNull { it.name == rawEngine } ?: SearchEngine.GOOGLE,
            mediaFireResolverEnabled = preferences.getBoolean("mediaFireResolverEnabled", true),
            googleDriveResolverEnabled = preferences.getBoolean("googleDriveResolverEnabled", true),
            githubHuggingFaceAcceleratorEnabled = preferences.getBoolean("githubHuggingFaceAcceleratorEnabled", true),
            hlsDashPluginEnabled = preferences.getBoolean("hlsDashPluginEnabled", true),
            preferredResolution = PreferredResolution.entries.firstOrNull {
                it.name == preferences.getString("preferredResolution", PreferredResolution.BEST.name)
            } ?: PreferredResolution.BEST,
            torrentP2pPluginEnabled = preferences.getBoolean("torrentP2pPluginEnabled", true),
            torrentDhtEnabled = preferences.getBoolean("torrentDhtEnabled", true),
            torrentTrackerAnnouncementsEnabled = preferences.getBoolean("torrentTrackerAnnouncementsEnabled", true),
            internetArchivePluginEnabled = preferences.getBoolean("internetArchivePluginEnabled", true)
        )
    }

    fun write(context: Context, settings: DownloadSettings) {
        require(
            settings.saveDirectory == "Download" ||
                settings.saveDirectory.startsWith("Download/")
        )
        require(
            settings.saveDirectory.split('/').none {
                it == ".." || it == "." || it.isBlank()
            }
        )
        require(settings.maxConcurrent in 1..10)
        require(settings.defaultThreads in 1..64)
        require(settings.speedLimitKbps in 0..1_000_000)
        check(
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("saveDirectory", settings.saveDirectory)
                .putInt("maxConcurrent", settings.maxConcurrent)
                .putInt("defaultThreads", settings.defaultThreads)
                .putInt("speedLimitKbps", settings.speedLimitKbps)
                .putString("duplicateFilePolicy", settings.duplicateFilePolicy.name)
                .putBoolean("removeMissingTasks", settings.removeMissingTasks)
                .putBoolean("autoSpeedUp", settings.autoSpeedUp)
                .putString("minimumReassignmentSize", settings.minimumReassignmentSize.name)
                .putBoolean("preserveModificationTime", settings.preserveModificationTime)
                .putBoolean("wifiOnly", settings.wifiOnly)
                .putBoolean("adBlockEnabled", settings.adBlockEnabled)
                .putString("searchEngine", settings.searchEngine.name)
                .putBoolean("mediaFireResolverEnabled", settings.mediaFireResolverEnabled)
                .putBoolean("googleDriveResolverEnabled", settings.googleDriveResolverEnabled)
                .putBoolean("githubHuggingFaceAcceleratorEnabled", settings.githubHuggingFaceAcceleratorEnabled)
                .putBoolean("hlsDashPluginEnabled", settings.hlsDashPluginEnabled)
                .putString("preferredResolution", settings.preferredResolution.name)
                .putBoolean("torrentP2pPluginEnabled", settings.torrentP2pPluginEnabled)
                .putBoolean("torrentDhtEnabled", settings.torrentDhtEnabled)
                .putBoolean(
                    "torrentTrackerAnnouncementsEnabled",
                    settings.torrentTrackerAnnouncementsEnabled
                )
                .putBoolean("internetArchivePluginEnabled", settings.internetArchivePluginEnabled)
                .commit()
        ) { "Failed to save download settings" }
    }

    fun fileNameFromUrl(url: String): String? =
        Uri.parse(url).lastPathSegment?.takeIf(String::isNotBlank)
}
