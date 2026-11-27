package com.lumisera.downloader

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

data class CategoryRule(
    val id: String,
    val name: String,
    val subfolder: String,
    val extensions: List<String>,
    val iconKey: String
)

val DefaultCategoryRules = listOf(
    CategoryRule("video", "Video", "Video", listOf("mp4", "mkv", "avi", "mov", "wmv", "flv", "webm", "m4v", "ts", "m2ts", "3gp"), "video"),
    CategoryRule("audio", "Audio", "Audio", listOf("mp3", "flac", "wav", "aac", "ogg", "m4a", "opus", "wma", "alac"), "audio"),
    CategoryRule("images", "Images", "Images", listOf("jpg", "jpeg", "png", "gif", "webp", "avif", "svg", "bmp", "heic", "heif"), "image"),
    CategoryRule("subtitles", "Subtitles", "Subtitles", listOf("srt", "ass", "ssa", "sub", "vtt", "idx", "lrc"), "subtitles"),
    CategoryRule("documents", "Documents", "Documents", listOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "epub", "mobi", "md", "csv"), "documents"),
    CategoryRule("archives", "Archives", "Archives", listOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz", "zst", "tgz", "001"), "archives"),
    CategoryRule("programs", "Programs", "Programs", listOf("apk", "apks", "apkm", "xapk", "exe", "msi", "dmg", "pkg", "deb", "rpm", "iso", "img", "bin"), "programs"),
    CategoryRule("other", "Other", "Other", emptyList(), "other")
)

internal fun categoryForFileName(fileName: String, rules: List<CategoryRule>): CategoryRule? {
    val extension = fileName.substringAfterLast('.', "").lowercase()
    return rules.firstOrNull { it.id != "other" && extension in it.extensions }
        ?: rules.firstOrNull { it.id == "other" }
}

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
    val searchEngine: SearchEngine = SearchEngine.BING,
    val mediaFireResolverEnabled: Boolean = true,
    val googleDriveResolverEnabled: Boolean = true,
    val githubHuggingFaceAcceleratorEnabled: Boolean = true,
    val hlsDashPluginEnabled: Boolean = true,
    val preferredResolution: PreferredResolution = PreferredResolution.BEST,
    val torrentP2pPluginEnabled: Boolean = true,
    val torrentDhtEnabled: Boolean = true,
    val torrentTrackerAnnouncementsEnabled: Boolean = true,
    val internetArchivePluginEnabled: Boolean = true,
    val enableCategories: Boolean = true,
    val categoryRules: List<CategoryRule> = DefaultCategoryRules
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
        val rawEngine = preferences.getString("searchEngine", SearchEngine.BING.name)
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
            searchEngine = SearchEngine.entries.firstOrNull { it.name == rawEngine } ?: SearchEngine.BING,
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
            internetArchivePluginEnabled = preferences.getBoolean("internetArchivePluginEnabled", true),
            enableCategories = preferences.getBoolean("enableCategories", true),
            categoryRules = decodeCategoryRules(preferences.getString("categoryRules", null))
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
                .putBoolean("enableCategories", settings.enableCategories)
                .putString("categoryRules", encodeCategoryRules(settings.categoryRules))
                .commit()
        ) { "Failed to save download settings" }
    }

    private fun encodeCategoryRules(rules: List<CategoryRule>): String = JSONArray().apply {
        rules.forEach { rule ->
            put(JSONObject().apply {
                put("id", rule.id)
                put("name", rule.name)
                put("subfolder", rule.subfolder)
                put("extensions", JSONArray(rule.extensions.map { it.lowercase().removePrefix(".") }))
                put("iconKey", rule.iconKey)
            })
        }
    }.toString()

    private fun decodeCategoryRules(value: String?): List<CategoryRule> {
        if (value == null) return DefaultCategoryRules
        return try {
            val array = JSONArray(value)
            List(array.length()) { index ->
                val item = array.getJSONObject(index)
                CategoryRule(
                    id = item.getString("id"),
                    name = item.getString("name"),
                    subfolder = item.getString("subfolder"),
                    extensions = item.getJSONArray("extensions").let { extensions ->
                        List(extensions.length()) { extensions.getString(it).lowercase().removePrefix(".") }
                    },
                    iconKey = item.optString("iconKey", "other")
                )
            }.takeIf { it.isNotEmpty() } ?: DefaultCategoryRules
        } catch (_: Exception) {
            DefaultCategoryRules
        }
    }

    fun fileNameFromUrl(url: String): String? =
        Uri.parse(url).lastPathSegment?.takeIf(String::isNotBlank)
}
