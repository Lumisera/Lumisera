package com.lumisera.downloader

import android.webkit.URLUtil
import java.net.URI
import java.net.URISyntaxException

/**
 * The kind of downloadable resource surfaced by the in-browser Grabber.
 */
enum class GrabbedKind(val label: String) {
    PACKAGE("App package"),
    ARCHIVE("Archive"),
    VIDEO("Video"),
    AUDIO("Audio"),
    STREAM("Stream"),
    DOCUMENT("Document"),
    BINARY("Binary file"),
    FILE("File")
}

/**
 * A unique downloadable resource sniffed on the current page.
 *
 * The active request headers are captured alongside the resource so the download can be replayed
 * with the same session the page used (user agent, referer and cookies).
 */
data class DetectedResource(
    val url: String,
    val fileName: String,
    val mimeType: String? = null,
    val sizeBytes: Long? = null,
    val userAgent: String? = null,
    val referer: String? = null,
    val cookie: String? = null,
    val kind: GrabbedKind = GrabbedKind.FILE,
    val mediaType: DetectedMediaType? = null
)

/**
 * Decides which network resources are worth offering to the user as a download.
 */
object GrabberSniffer {
    private val packageExtensions = setOf("apk", "apks", "xapk", "aab")
    private val archiveExtensions = setOf("zip", "7z", "rar", "tar", "gz", "bz2", "xz", "zst")
    private val streamExtensions = setOf("m3u8", "mpd")
    private val videoExtensions = setOf("mp4", "mkv", "webm", "mov", "avi", "flv", "wmv", "m4v", "3gp")
    private val audioExtensions = setOf("mp3", "m4a", "aac", "flac", "ogg", "opus", "wav", "wma")
    private val documentExtensions = setOf(
        "pdf", "epub", "mobi", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "djvu", "cbz", "cbr"
    )
    private val binaryExtensions = setOf(
        "exe", "msi", "dmg", "deb", "rpm", "iso", "img", "bin", "jar", "torrent", "dat", "so", "apkm"
    )
    private val binaryMimeTypes = setOf(
        "application/octet-stream",
        "application/zip",
        "application/x-zip-compressed",
        "application/x-rar-compressed",
        "application/vnd.rar",
        "application/x-7z-compressed",
        "application/gzip",
        "application/x-gzip",
        "application/x-bzip2",
        "application/x-tar",
        "application/java-archive",
        "application/x-torrent",
        "application/vnd.ms-cab-compressed",
        "application/x-msdownload",
        "application/x-msdos-program",
        "application/vnd.android.package-archive",
        "application/x-apk",
        "application/vnd.debian.binary-package",
        "application/x-executable",
        "application/x-shockwave-flash"
    )

    fun extensionOf(url: String): String? {
        val path = try {
            URI(url).rawPath.orEmpty()
        } catch (_: URISyntaxException) {
            return null
        }
        val name = path.substringAfterLast('/')
        if (!name.contains('.')) return null
        return name.substringAfterLast('.').lowercase().takeIf { it.isNotBlank() && it.length <= 12 }
    }

    fun kindFor(url: String, mimeType: String?): GrabbedKind? {
        when (extensionOf(url)) {
            null -> Unit
            in packageExtensions -> return GrabbedKind.PACKAGE
            in archiveExtensions -> return GrabbedKind.ARCHIVE
            in streamExtensions -> return GrabbedKind.STREAM
            in videoExtensions -> return GrabbedKind.VIDEO
            in audioExtensions -> return GrabbedKind.AUDIO
            in documentExtensions -> return GrabbedKind.DOCUMENT
            in binaryExtensions -> return GrabbedKind.BINARY
        }
        val mime = mimeType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
        if (mime.isEmpty()) return null
        return when {
            mime == "application/vnd.android.package-archive" || mime == "application/x-apk" ->
                GrabbedKind.PACKAGE
            mime == "application/zip" || mime == "application/x-zip-compressed" ||
                mime == "application/x-rar-compressed" || mime == "application/vnd.rar" ||
                mime == "application/x-7z-compressed" || mime == "application/gzip" ||
                mime == "application/x-gzip" || mime == "application/x-bzip2" ||
                mime == "application/x-tar" -> GrabbedKind.ARCHIVE
            mime == "application/vnd.apple.mpegurl" || mime == "application/x-mpegurl" ||
                mime == "application/dash+xml" -> GrabbedKind.STREAM
            mime.startsWith("video/") -> GrabbedKind.VIDEO
            mime.startsWith("audio/") -> GrabbedKind.AUDIO
            mime == "application/pdf" || mime == "application/epub+zip" -> GrabbedKind.DOCUMENT
            mime in binaryMimeTypes -> GrabbedKind.BINARY
            else -> null
        }
    }

    /**
     * True when the resource looks like something the user would want to save.
     */
    fun isDownloadable(url: String, mimeType: String? = null): Boolean = kindFor(url, mimeType) != null

    /**
     * True when the MIME type describes a direct binary payload rather than a rendered document.
     */
    fun isBinaryMime(mimeType: String?): Boolean {
        val mime = mimeType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
        return mime in binaryMimeTypes
    }

    fun fileNameFor(url: String, mimeType: String? = null): String {
        val guessed = runCatching { URLUtil.guessFileName(url, null, mimeType) }.getOrNull()
        return guessed?.takeIf { it.isNotBlank() && it != "downloadfile" }
            ?: url.substringBefore('?').substringAfterLast('/').takeIf { it.isNotBlank() }
            ?: "download"
    }
}
