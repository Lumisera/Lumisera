package com.lumisera.downloader

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.ContentUris
import android.net.Uri
import android.net.wifi.WifiManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.os.PowerManager
import android.provider.MediaStore
import android.util.Base64
import android.webkit.MimeTypeMap
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.lumisera.downloader.nativecore.downloadFile
import com.lumisera.downloader.nativecore.downloadHls
import com.lumisera.downloader.nativecore.downloadDash
import com.lumisera.downloader.nativecore.downloadTorrent
import com.lumisera.downloader.nativecore.cancelDownload
import com.lumisera.downloader.nativecore.pauseDownload
import com.lumisera.downloader.nativecore.resumeDownload
import com.lumisera.downloader.nativecore.resolveDownloadUrl
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class DownloadService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = AtomicInteger()
    private val runningJobs = AtomicInteger()
    private val jobs = ConcurrentHashMap<String, Job>()
    private val pausedQueueGates = ConcurrentHashMap<String, CompletableDeferred<Unit>>()
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            val interrupted = DownloadHistory.all(this).filter {
                it.state == "Downloading" || it.state == "Queued"
            }
            interrupted.forEach { record ->
                when {
                    record.url.startsWith("magnet:", ignoreCase = true) ->
                        enqueue(this, record.url, id = record.id, title = record.title)
                    record.url.startsWith("http://", true) || record.url.startsWith("https://", true) ->
                        enqueue(this, record.url, id = record.id, title = record.title)
                    File(record.url).isFile ->
                        enqueueTorrent(this, record.url, id = record.id, title = record.title)
                }
            }
            return if (interrupted.isEmpty()) START_NOT_STICKY else START_STICKY
        }
        val action = intent?.action
        val id = intent?.getStringExtra(EXTRA_ID)
        when (action) {
            ACTION_PAUSE -> {
                if (!id.isNullOrBlank()) {
                    if (pausedQueueGates.containsKey(id) || pauseDownload(id)) updateState(id, "Paused")
                }
                return START_STICKY
            }
            ACTION_RESUME -> {
                if (id.isNullOrBlank()) return START_NOT_STICKY
                val queueGate = pausedQueueGates.remove(id)
                if (queueGate != null) {
                    updateState(id, "Queued")
                    queueGate.complete(Unit)
                } else if (resumeDownload(id)) {
                    updateState(id, "Downloading")
                } else {
                    val record = DownloadHistory.all(this).firstOrNull { it.id == id }
                    if (record?.state == "Paused") {
                        if (record.url.startsWith("magnet:", ignoreCase = true)) {
                            enqueue(this, record.url, id = id, title = record.title)
                        } else if (File(record.url).isFile) {
                            enqueueTorrent(this, record.url, id = id, title = record.title)
                        } else if (record.url.startsWith("http://", true) ||
                            record.url.startsWith("https://", true)
                        ) {
                            enqueue(this, record.url, id = id, title = record.title)
                        }
                    }
                }
                return START_NOT_STICKY
            }
            ACTION_CANCEL -> {
                if (id.isNullOrBlank()) return START_NOT_STICKY
                pausedQueueGates.remove(id)?.complete(Unit)
                val stoppedNatively = cancelDownload(id)
                if (!stoppedNatively) jobs[id]?.cancel()
                updateState(id, "Cancelled")
                return START_STICKY
            }
            ACTION_EXIT -> {
                exit(this)
                return START_NOT_STICKY
            }
            ACTION_START_ALL -> {
                startAll(this)
                return START_STICKY
            }
            ACTION_STOP_ALL -> {
                stopAll(this)
                return START_STICKY
            }
            ACTION_DOWNLOAD -> Unit
            else -> {
                // Unknown action: keep the service alive in idle state rather than stopping.
                return START_STICKY
            }
        }
        if (id.isNullOrBlank()) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        val downloadIntent = intent ?: return START_NOT_STICKY
        val url = downloadIntent.getStringExtra(EXTRA_URL)
        val localFile = downloadIntent.getStringExtra(EXTRA_LOCAL_FILE)?.let(::File)
        if (url.isNullOrBlank() || (localFile != null && !localFile.isFile)) {
            stopSelf(startId)
            return START_NOT_STICKY
        }

        if (activeJobs.getAndIncrement() == 0) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification("Preparing download"),
                if (Build.VERSION.SDK_INT >= 29) android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
            )
            acquireLocks()
        }
        val title = downloadIntent.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "Download" }
        val mimeType = downloadIntent.getStringExtra(EXTRA_MIME_TYPE)
        val userAgent = downloadIntent.getStringExtra(EXTRA_USER_AGENT)
        val referer = downloadIntent.getStringExtra(EXTRA_REFERER)
        val cookie = downloadIntent.getStringExtra(EXTRA_COOKIE)
        val torrentFile = downloadIntent.getStringExtra(EXTRA_TORRENT_FILE)
        val dashRepresentationId = downloadIntent.getStringExtra(EXTRA_DASH_REPRESENTATION_ID)
        val threads = downloadIntent.getIntExtra(EXTRA_THREADS, 8).coerceIn(1, 64)
        val categoryId = downloadIntent.getStringExtra(EXTRA_CATEGORY_ID)
        val initialQueueGate = if (downloadIntent.getBooleanExtra(EXTRA_START_PAUSED, false)) {
            CompletableDeferred<Unit>().also { pausedQueueGates[id] = it }
        } else null
        val historyUrl = if (url.startsWith("data:", ignoreCase = true)) {
            "data:${mimeType ?: "application/octet-stream"}"
        } else {
            url
        }
        val job = serviceScope.launch(start = CoroutineStart.LAZY) {
            var acquiredSlot = false
            try {
                val settings = DownloadSettingsStore.read(this@DownloadService)
                val wifiOnly = if (downloadIntent.hasExtra(EXTRA_WIFI_ONLY)) {
                    downloadIntent.getBooleanExtra(EXTRA_WIFI_ONLY, false)
                } else settings.wifiOnly
                DownloadHistory.put(
                    this@DownloadService,
                    DownloadRecord(
                        id, title, historyUrl, if (initialQueueGate == null) "Queued" else "Paused",
                        null, System.currentTimeMillis(), null
                    )
                )
                initialQueueGate?.await()
                pausedQueueGates.remove(id, initialQueueGate)
                awaitSlot(settings.maxConcurrent)
                acquiredSlot = true
                if (wifiOnly) awaitWifi()
                DownloadHistory.put(
                    this@DownloadService,
                    DownloadRecord(id, title, historyUrl, "Downloading", null, System.currentTimeMillis(), null)
                )
                val resultUri = if (localFile != null) {
                    publishLocalFile(localFile, title, mimeType, settings, categoryId)
                } else {
                    fetchAndPublish(
                        id,
                        url,
                        torrentFile,
                        title,
                        userAgent,
                        referer,
                        cookie,
                        threads,
                        dashRepresentationId,
                        settings,
                        categoryId
                    )
                }
                DownloadHistory.put(
                    this@DownloadService,
                    DownloadRecord(
                        id,
                        title,
                        historyUrl,
                        if (resultUri == null) "Skipped" else "Completed",
                        resultUri?.toString(),
                        System.currentTimeMillis(),
                        null,
                        resultUri?.toString()?.let {
                            DownloadHistory.outputLocation(this@DownloadService, it)
                        }
                    )
                )
                getSystemService(NotificationManager::class.java)
                    .notify(
                        NOTIFICATION_ID,
                        notification(if (resultUri == null) "Skipped existing file: $title" else "Saved $title")
                    )
            } catch (error: Exception) {
                if (DownloadHistory.all(this@DownloadService).firstOrNull { it.id == id }?.state != "Cancelled") {
                    DownloadHistory.put(
                        this@DownloadService,
                        DownloadRecord(id, title, historyUrl, "Failed", null, System.currentTimeMillis(), error.message ?: "Download failed")
                    )
                    getSystemService(NotificationManager::class.java)
                        .notify(NOTIFICATION_ID, notification("Download failed: ${error.message ?: "unknown error"}"))
                }
            } finally {
                localFile?.delete()
                jobs.remove(id)
                if (acquiredSlot) runningJobs.decrementAndGet()
                if (activeJobs.decrementAndGet() == 0) {
                    releaseLocks()
                    // Keep the service alive and show an idle/standby state instead of stopping.
                    // The service only stops when the user taps EXIT on the notification.
                    getSystemService(NotificationManager::class.java)
                        ?.notify(NOTIFICATION_ID, notification("Idle — no active downloads"))
                }
            }
        }
        jobs[id] = job
        job.start()
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        releaseLocks()
        super.onDestroy()
    }

    private fun acquireLocks() {
        val power = getSystemService(PowerManager::class.java)
        wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Lumisera:download").also {
            it.acquire(4 * 60 * 60 * 1000L)
        }
        val wifi = applicationContext.getSystemService(WIFI_SERVICE) as WifiManager
        wifiLock = wifi.createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "Lumisera:download").also {
            it.acquire()
        }
    }

    private fun releaseLocks() {
        wakeLock?.takeIf(PowerManager.WakeLock::isHeld)?.release()
        wifiLock?.takeIf(WifiManager.WifiLock::isHeld)?.release()
        wakeLock = null
        wifiLock = null
    }

    private suspend fun awaitSlot(limit: Int) {
        while (true) {
            val current = runningJobs.get()
            if (current < limit && runningJobs.compareAndSet(current, current + 1)) return
            delay(200)
        }
    }

    private suspend fun awaitWifi() {
        val connectivity = getSystemService(ConnectivityManager::class.java)
            ?: throw IOException("Network service is unavailable")
        while (true) {
            val network = connectivity.activeNetwork
            val capabilities = network?.let(connectivity::getNetworkCapabilities)
            if (capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true &&
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            ) return
            delay(10_000)
        }
    }

    private fun updateState(id: String, state: String) {
        val record = DownloadHistory.all(this).firstOrNull { it.id == id } ?: return
        DownloadHistory.put(
            this,
            record.copy(state = state, updatedAt = System.currentTimeMillis())
        )
    }

    private suspend fun fetchAndPublish(
        taskId: String,
        url: String,
        torrentFile: String?,
        title: String,
        userAgent: String?,
        referer: String?,
        cookie: String?,
        threads: Int,
        dashRepresentationId: String?,
        settings: DownloadSettings,
        categoryId: String?
    ): Uri? {
        val workDir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: throw IOException("App download storage is unavailable")
        if (!workDir.exists() && !workDir.mkdirs()) throw IOException("Cannot create download directory")
        val torrentSource = torrentFile ?: url.takeIf { it.startsWith("magnet:", ignoreCase = true) }
        if (torrentSource != null) {
            val torrentOutput = File(workDir, "torrent-$taskId")
            val outputPath = kotlinx.coroutines.withContext(Dispatchers.IO) {
                downloadTorrent(
                    taskId,
                    torrentSource,
                    torrentOutput.absolutePath,
                    settings.torrentP2pPluginEnabled && settings.torrentDhtEnabled,
                    settings.torrentP2pPluginEnabled && settings.torrentTrackerAnnouncementsEnabled
                )
            }
            return publishTorrentFolder(File(outputPath), settings)
        }
        val resolvedUrl = kotlinx.coroutines.withContext(Dispatchers.IO) {
            resolveDownloadUrl(
                url,
                settings.mediaFireResolverEnabled,
                settings.googleDriveResolverEnabled,
                settings.internetArchivePluginEnabled
            )
        }
        val parsed = Uri.parse(resolvedUrl)
        val isAcceleratedHost = parsed.host?.let {
            it.equals("github.com", true) || it.endsWith(".github.com", true) ||
                it.equals("huggingface.co", true) || it.endsWith(".huggingface.co", true)
        } == true
        val effectiveThreads = if (
            settings.autoSpeedUp ||
            !settings.githubHuggingFaceAcceleratorEnabled ||
            !isAcceleratedHost
        ) {
            threads
        } else {
            64
        }
        val isHls = parsed.path.orEmpty().endsWith(".m3u8", ignoreCase = true)
        val isDash = parsed.path.orEmpty().endsWith(".mpd", ignoreCase = true)
        val safeName = sanitizeFileName(title).let { name ->
            when {
                isHls && name.endsWith(".m3u8", ignoreCase = true) -> name.dropLast(5) + ".ts"
                isHls && !name.endsWith(".ts", ignoreCase = true) -> "$name.ts"
                isDash && name.endsWith(".mpd", ignoreCase = true) -> name.dropLast(4) + ".mp4"
                isDash && !name.endsWith(".mp4", ignoreCase = true) -> "$name.mp4"
                else -> name
            }
        }

        // Ensure proper extension based on MIME type - never downgrade .apk to .bin
        // because server responds with application/octet-stream.
        val finalName = ensureProperExtension(safeName, mimeType, resolvedUrl)

        val temporary = File(workDir, "$taskId/$finalName")
        val path = kotlinx.coroutines.withContext(Dispatchers.IO) {
            when {
                isHls -> downloadHls(
                    taskId,
                    resolvedUrl,
                    temporary.absolutePath,
                    effectiveThreads.toUInt(),
                    userAgent,
                    referer,
                    cookie
                )
                isDash -> downloadDash(
                    taskId,
                    resolvedUrl,
                    temporary.absolutePath,
                    dashRepresentationId.orEmpty(),
                    effectiveThreads.toUInt(),
                    userAgent,
                    referer,
                    cookie
                )
                else -> downloadFile(
                    taskId,
                    resolvedUrl,
                    temporary.absolutePath,
                    userAgent,
                    referer,
                    cookie,
                    effectiveThreads.toUInt(),
                    settings.speedLimitKbps.toUInt(),
                    settings.autoSpeedUp,
                    settings.minimumReassignmentSize.bytes.toULong(),
                    settings.preserveModificationTime
                )
            }
        }
        val source = File(path)
        if (!source.isFile || source.length() == 0L) throw IOException("The server returned an empty file")

        val extension = source.extension.lowercase()
        val mime = if (isHls) "video/mp2t" else if (isDash) "video/mp4" else
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "application/octet-stream"
        val category = categoryId?.let { id -> settings.categoryRules.firstOrNull { it.id == id } }
            ?: if (settings.enableCategories) categoryForFileName(finalName, settings.categoryRules) else null
        val relativePath = category?.let { appendCategoryPath(settings.saveDirectory, it.subfolder) }
            ?: settings.saveDirectory
        val uri = publishFile(source, finalName, relativePath, mime, settings)
        source.delete()
        File("$path.part").delete()
        source.parentFile?.delete()
        if (uri == null) {
            return null
        }
        return uri
    }

    private fun publishLocalFile(
        source: File,
        title: String,
        mimeType: String?,
        settings: DownloadSettings,
        categoryId: String?
    ): Uri? {
        if (!source.isFile || source.length() == 0L) {
            throw IOException("The downloaded file is empty or unavailable")
        }
        val safeName = sanitizeFileName(title)
        val category = categoryId?.let { id -> settings.categoryRules.firstOrNull { it.id == id } }
            ?: if (settings.enableCategories) categoryForFileName(safeName, settings.categoryRules) else null
        val relativePath = category?.let { appendCategoryPath(settings.saveDirectory, it.subfolder) }
            ?: settings.saveDirectory
        val mime = mimeType?.takeIf(String::isNotBlank)
            ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(source.extension.lowercase())
            ?: "application/octet-stream"
        return publishFile(source, safeName, relativePath, mime, settings)
    }

    private fun publishTorrentFolder(root: File, settings: DownloadSettings): Uri? {
        val canonicalRoot = root.canonicalFile
        if (!canonicalRoot.isDirectory) throw IOException("Torrent output directory is missing")
        val files = canonicalRoot.walkTopDown()
            .filter(File::isFile)
            .filterNot {
                it.relativeTo(canonicalRoot).invariantSeparatorsPath.startsWith(".lumisera-session/")
            }
            .toList()
        if (files.isEmpty()) throw IOException("Torrent completed without output files")
        var firstUri: Uri? = null
        for (source in files) {
            val canonicalFile = source.canonicalFile
            if (!canonicalFile.toPath().startsWith(canonicalRoot.toPath())) {
                throw IOException("Torrent output escaped its destination")
            }
            val relative = canonicalRoot.toPath().relativize(canonicalFile.toPath())
                .map { sanitizeFileName(it.toString()) }
            val nestedDirectory = relative.dropLast(1).joinToString("/")
            val category = if (settings.enableCategories) {
                categoryForFileName(canonicalRoot.name, settings.categoryRules)
            } else null
            val categoryPath = category?.let { appendCategoryPath(settings.saveDirectory, it.subfolder) }
                ?: settings.saveDirectory
            val relativePath = listOf(categoryPath, sanitizeFileName(canonicalRoot.name), nestedDirectory)
                .filter(String::isNotBlank)
                .joinToString("/")
            val mime = MimeTypeMap.getSingleton()
                .getMimeTypeFromExtension(source.extension.lowercase())
                ?: "application/octet-stream"
            val uri = publishFile(
                source,
                sanitizeFileName(source.name),
                relativePath,
                mime,
                settings,
                applySourceModificationTime = false
            )
            if (firstUri == null && uri != null) firstUri = uri
        }
        if (!canonicalRoot.deleteRecursively() && canonicalRoot.exists()) {
            throw IOException("Torrent files were published but temporary files could not be removed")
        }
        return firstUri
    }

    private fun publishFile(
        source: File,
        requestedName: String,
        relativePath: String,
        mime: String,
        settings: DownloadSettings,
        applySourceModificationTime: Boolean = settings.preserveModificationTime
    ): Uri? = synchronized(PUBLISH_LOCK) {
        val existing = findDownloads(requestedName, relativePath)
        if (existing.isNotEmpty() && settings.duplicateFilePolicy == DuplicateFilePolicy.SKIP) {
            return@synchronized null
        }
        val displayName = when (settings.duplicateFilePolicy) {
            DuplicateFilePolicy.KEEP_BOTH -> uniqueName(requestedName, relativePath)
            DuplicateFilePolicy.OVERWRITE,
            DuplicateFilePolicy.SKIP -> requestedName
        }
        val hasExistingOverwrite = existing.isNotEmpty() &&
            settings.duplicateFilePolicy == DuplicateFilePolicy.OVERWRITE
        val stagingName = if (hasExistingOverwrite) {
            ".lumisera-${UUID.randomUUID()}.pending"
        } else {
            displayName
        }
        val normalizedPath = relativePath.trimEnd('/') + "/"
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, stagingName)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, normalizedPath)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Unable to create the Downloads entry")
        try {
            val output = contentResolver.openOutputStream(uri, "w")
                ?: throw IOException("Unable to open the Downloads entry")
            FileInputStream(source).use { input -> output.use { input.copyTo(it) } }
            if (hasExistingOverwrite) {
                existing.forEach { oldUri ->
                    if (contentResolver.delete(oldUri, null, null) != 1) {
                        throw IOException("Unable to replace the existing file $requestedName")
                    }
                }
            }
            values.clear()
            values.put(MediaStore.Downloads.DISPLAY_NAME, displayName)
            if (applySourceModificationTime && source.lastModified() > 0L) {
                values.put(MediaStore.MediaColumns.DATE_MODIFIED, source.lastModified() / 1000)
            }
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            if (contentResolver.update(uri, values, null, null) != 1) {
                throw IOException("Unable to publish $displayName")
            }
            uri
        } catch (error: Exception) {
            contentResolver.delete(uri, null, null)
            throw error
        }
    }

    private fun findDownloads(displayName: String, relativePath: String): List<Uri> {
        val uris = mutableListOf<Uri>()
        val cursor = contentResolver.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.MediaColumns._ID),
            "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?",
            arrayOf(displayName, relativePath.trimEnd('/') + "/"),
            null
        ) ?: throw IOException("Unable to check for existing Downloads files")
        cursor.use {
            while (it.moveToNext()) {
                uris += ContentUris.withAppendedId(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    it.getLong(0)
                )
            }
        }
        return uris
    }

    private fun uniqueName(requestedName: String, relativePath: String): String {
        if (findDownloads(requestedName, relativePath).isEmpty()) return requestedName
        val dot = requestedName.lastIndexOf('.').takeIf { it > 0 }
        val stem = if (dot == null) requestedName else requestedName.substring(0, dot)
        val extension = if (dot == null) "" else requestedName.substring(dot)
        var index = 1
        while (true) {
            val candidate = "$stem ($index)$extension"
            if (findDownloads(candidate, relativePath).isEmpty()) return candidate
            index++
        }
    }

    private fun appendCategoryPath(basePath: String, subfolder: String): String {
        val safeSegments = subfolder.split('/').filter(String::isNotBlank)
        if (safeSegments.isEmpty() || safeSegments.any { it == "." || it == ".." }) {
            return basePath
        }
        return (listOf(basePath) + safeSegments.map(::sanitizeFileName)).joinToString("/")
    }

    private fun notification(message: String): Notification {
        val contentPending = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopAllPending = PendingIntent.getService(
            this,
            0,
            Intent(this, DownloadService::class.java).setAction(ACTION_STOP_ALL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val startAllPending = PendingIntent.getService(
            this,
            0,
            Intent(this, DownloadService::class.java).setAction(ACTION_START_ALL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val exitPending = PendingIntent.getService(
            this,
            0,
            Intent(this, DownloadService::class.java).setAction(ACTION_EXIT),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Lumisera Downloads")
            .setContentText(message)
            .setContentIntent(contentPending)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(android.R.drawable.ic_media_pause, "Stop All", stopAllPending)
            .addAction(android.R.drawable.ic_media_play, "Start All", startAllPending)
            .addAction(android.R.drawable.ic_delete, "Exit", exitPending)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL_ID, "Downloads", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun sanitizeFileName(value: String): String {
        val cleaned = value.replace(Regex("[\\/:*?"<>|\p{Cntrl}]"), "_").trim().trim('.')
        return cleaned.take(120).ifBlank { "download-${System.currentTimeMillis()}" }
    }

    /** Extensions considered "real" and never to be overwritten by `application/octet-stream`. */
    private val KNOWN_EXTENSIONS = setOf(
        "apk", "apks", "xapk", "aab",
        "zip", "7z", "rar", "tar", "gz", "bz2", "xz", "zst",
        "mp4", "mkv", "webm", "mov", "avi", "flv", "wmv", "m4v", "3gp", "ts", "m2ts",
        "mp3", "m4a", "aac", "flac", "ogg", "opus", "wav", "wma",
        "pdf", "epub", "mobi", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt",
        "json", "xml", "html", "htm",
        "exe", "msi", "dmg", "deb", "rpm", "iso", "img", "bin", "jar", "torrent",
        "dat", "so"
    )

    /** Map a MIME type to a suggested file extension (without leading dot). */
    private fun mimeToExtension(mime: String?): String? {
        val m = mime?.substringBefore(';')?.trim()?.lowercase() ?: return null
        return when (m) {
            "application/vnd.android.package-archive", "application/x-apk" -> "apk"
            "application/zip", "application/x-zip-compressed" -> "zip"
            "application/x-rar-compressed", "application/vnd.rar" -> "rar"
            "application/x-7z-compressed" -> "7z"
            "application/x-tar" -> "tar"
            "application/gzip", "application/x-gzip" -> "gz"
            "application/x-bzip2" -> "bz2"
            "application/x-xz" -> "xz"
            "application/zstd" -> "zst"
            "video/mp4" -> "mp4"
            "video/x-matroska" -> "mkv"
            "video/webm" -> "webm"
            "video/quicktime" -> "mov"
            "video/x-msvideo" -> "avi"
            "video/x-flv" -> "flv"
            "audio/mpeg" -> "mp3"
            "audio/mp4" -> "m4a"
            "audio/aac" -> "aac"
            "audio/flac" -> "flac"
            "audio/ogg" -> "ogg"
            "audio/opus" -> "opus"
            "audio/wav" -> "wav"
            "audio/x-ms-wma" -> "wma"
            "application/pdf" -> "pdf"
            "application/epub+zip" -> "epub"
            "application/msword" -> "doc"
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> "docx"
            "application/vnd.ms-excel" -> "xls"
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" -> "xlsx"
            "application/vnd.ms-powerpoint" -> "ppt"
            "application/vnd.openxmlformats-officedocument.presentationml.presentation" -> "pptx"
            "text/plain" -> "txt"
            "text/csv" -> "csv"
            "application/json" -> "json"
            "application/xml", "text/xml" -> "xml"
            "text/html" -> "html"
            "application/octet-stream", "binary/octet-stream" -> "bin"
            else -> null
        }
    }

    /** Returns the extension (without leading dot) of a filename, or null. */
    private fun fileExtension(name: String): String? {
        return name.substringAfterLast('.', missingDelimiterValue = "").takeIf {
            it.isNotBlank() && it.length <= 12 && it.all { it.isLetterOrDigit() }
        }
    }

    /**
     * Ensures [fileName] carries a sensible extension.
     *
     * Priority:
     *   1. Keep any known extension already present (never downgrade `.apk` → `.bin`).
     *   2. If [mimeType] maps to a known extension, apply it (replace `.bin` or add when missing).
     *   3. Fall back to `.bin` only when nothing else is identifiable.
     */
    private fun ensureProperExtension(
        fileName: String,
        mimeType: String?,
        url: String
    ): String {
        val currentExt = fileExtension(fileName)
        if (currentExt != null && currentExt in KNOWN_EXTENSIONS) {
            return fileName
        }

        val mimeExt = mimeToExtension(mimeType)
        if (mimeExt != null) {
            val base = if (currentExt != null) {
                fileName.substringBeforeLast('.')
            } else {
                fileName
            }
            return "$base.$mimeExt"
        }

        // Last resort: check URL path for a hint.
        if (currentExt == null) {
            val urlExt = fileExtension(url.substringBefore('?'))
            if (urlExt != null && urlExt in KNOWN_EXTENSIONS) {
                return "$fileName.$urlExt"
            }
            return "$fileName.bin"
        }

        return fileName
    }

    companion object {
        private const val CHANNEL_ID = "downloads"
        private const val NOTIFICATION_ID = 4211
        private const val ACTION_DOWNLOAD = "com.lumisera.downloader.DOWNLOAD"
        private const val ACTION_PAUSE = "com.lumisera.downloader.PAUSE"
        private const val ACTION_RESUME = "com.lumisera.downloader.RESUME"
        private const val ACTION_CANCEL = "com.lumisera.downloader.CANCEL"
        const val ACTION_EXIT = "com.lumisera.downloader.EXIT"
        const val ACTION_START_ALL = "com.lumisera.downloader.START_ALL"
        const val ACTION_STOP_ALL = "com.lumisera.downloader.STOP_ALL"
        private const val EXTRA_URL = "url"
        private const val EXTRA_ID = "id"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_USER_AGENT = "user_agent"
        private const val EXTRA_REFERER = "referer"
        private const val EXTRA_COOKIE = "cookie"
        private const val EXTRA_THREADS = "threads"
        private const val EXTRA_CATEGORY_ID = "category_id"
        private const val EXTRA_START_PAUSED = "start_paused"
        private const val EXTRA_WIFI_ONLY = "wifi_only"
        private const val EXTRA_TORRENT_FILE = "torrent_file"
        private const val EXTRA_DASH_REPRESENTATION_ID = "dash_representation_id"
        private const val EXTRA_LOCAL_FILE = "local_file"
        private const val EXTRA_MIME_TYPE = "mime_type"
        private val PUBLISH_LOCK = Any()
        private val localImportScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        fun enqueueDataUrl(
            context: Context,
            dataUrl: String,
            fileName: String,
            mimeType: String?,
            sourceUrl: String = dataUrl,
            onError: (String) -> Unit = {}
        ) {
            localImportScope.launch {
                var sourceFile: File? = null
                try {
                    val comma = dataUrl.indexOf(',')
                    require(dataUrl.startsWith("data:", ignoreCase = true) && comma >= 0) {
                        "Invalid data URL"
                    }
                    val metadata = dataUrl.substring(5, comma)
                    val embeddedMimeType = metadata.substringBefore(';')
                        .takeIf(String::isNotBlank)
                        ?: "text/plain"
                    val encoded = dataUrl.substring(comma + 1)
                    val bytes = if (metadata.split(';').any { it.equals("base64", true) }) {
                        Base64.decode(encoded, Base64.DEFAULT)
                    } else {
                        URLDecoder.decode(
                            encoded.replace("+", "%2B"),
                            StandardCharsets.UTF_8.name()
                        ).toByteArray(StandardCharsets.UTF_8)
                    }
                    val importedFile = File(context.cacheDir, "lumisera-data-${UUID.randomUUID()}.download")
                    sourceFile = importedFile
                    FileOutputStream(importedFile).use { it.write(bytes) }
                    val id = UUID.randomUUID().toString()
                    startDownload(
                        context,
                        sourceUrl,
                        null,
                        fileName,
                        null,
                        null,
                        null,
                        1,
                        id,
                        localFile = importedFile.absolutePath,
                        mimeType = mimeType?.takeIf(String::isNotBlank) ?: embeddedMimeType
                    )
                } catch (error: Exception) {
                    sourceFile?.delete()
                    onError(error.message ?: "Unable to save downloaded file")
                }
            }
        }

        fun enqueue(
            context: Context,
            url: String,
            userAgent: String? = null,
            threads: Int = DownloadSettingsStore.read(context).defaultThreads,
            referer: String? = null,
            cookie: String? = null,
            id: String = UUID.randomUUID().toString(),
            title: String? = null,
            dashRepresentationId: String? = null,
            categoryId: String? = null,
            startPaused: Boolean = false,
            wifiOnly: Boolean? = null
        ) {
            val parsed = Uri.parse(url)
            require(parsed.scheme in setOf("http", "https", "magnet")) {
                "Only HTTP(S) URLs and magnet links can be downloaded"
            }
            require(threads in 1..64) { "Thread count must be between 1 and 64" }
            val name = title ?: parsed.lastPathSegment?.takeIf(String::isNotBlank)
                ?: "download-${System.currentTimeMillis()}"
            startDownload(
                context, url, null, name, userAgent, referer, cookie, threads, id,
                dashRepresentationId, categoryId, startPaused, wifiOnly
            )
        }

        fun enqueueTorrent(
            context: Context,
            torrentFile: String,
            id: String = UUID.randomUUID().toString(),
            title: String = File(torrentFile).nameWithoutExtension
        ) {
            require(File(torrentFile).isFile) { "Selected torrent file is unavailable" }
            startDownload(context, torrentFile, torrentFile, title, null, null, null, 1, id)
        }

        fun pause(context: Context, id: String) = sendControl(context, ACTION_PAUSE, id)
        fun resume(context: Context, id: String) = sendControl(context, ACTION_RESUME, id)
        fun cancel(context: Context, id: String) = sendControl(context, ACTION_CANCEL, id)

        /** Stops the foreground service and clears all running download jobs. */
        fun exit(context: Context) {
            stopAll(context)
            context.getSystemService(NotificationManager::class.java)
                ?.cancel(NOTIFICATION_ID)
            context.stopService(Intent(context, DownloadService::class.java))
        }

        /** (Re)starts every download that is currently Paused or Queued. */
        fun startAll(context: Context) {
            val records = DownloadHistory.all(context)
                .filter { it.state == "Paused" || it.state == "Queued" }
            for (record in records) {
                when {
                    record.url.startsWith("magnet:", ignoreCase = true) ->
                        enqueue(context, record.url, id = record.id, title = record.title)
                    record.url.startsWith("http://", true) ||
                        record.url.startsWith("https://", true) ->
                        enqueue(context, record.url, id = record.id, title = record.title)
                    File(record.url).isFile ->
                        enqueueTorrent(context, record.url, id = record.id, title = record.title)
                }
            }
        }

        /** Pauses/cancels every active download cleanly without killing the service. */
        fun stopAll(context: Context) {
            val records = DownloadHistory.all(context)
                .filter { it.state in setOf("Downloading", "Queued", "Paused") }
            for (record in records) {
                cancel(context, record.id)
            }
        }

        private fun sendControl(context: Context, action: String, id: String) {
            context.startService(
                Intent(context, DownloadService::class.java)
                    .setAction(action)
                    .putExtra(EXTRA_ID, id)
            )
        }

        private fun startDownload(
            context: Context,
            url: String,
            torrentFile: String?,
            title: String,
            userAgent: String?,
            referer: String?,
            cookie: String?,
            threads: Int,
            id: String,
            dashRepresentationId: String? = null,
            categoryId: String? = null,
            startPaused: Boolean = false,
            wifiOnly: Boolean? = null,
            localFile: String? = null,
            mimeType: String? = null
        ) {
            val intent = Intent(context, DownloadService::class.java)
                .setAction(ACTION_DOWNLOAD)
                .putExtra(EXTRA_URL, url)
                .putExtra(EXTRA_ID, id)
                .putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_USER_AGENT, userAgent)
                .putExtra(EXTRA_REFERER, referer)
                .putExtra(EXTRA_COOKIE, cookie)
                .putExtra(EXTRA_TORRENT_FILE, torrentFile)
                .putExtra(EXTRA_THREADS, threads)
                .putExtra(EXTRA_DASH_REPRESENTATION_ID, dashRepresentationId)
                .putExtra(EXTRA_CATEGORY_ID, categoryId)
                .putExtra(EXTRA_START_PAUSED, startPaused)
                .putExtra(EXTRA_LOCAL_FILE, localFile)
                .putExtra(EXTRA_MIME_TYPE, mimeType)
                .apply { wifiOnly?.let { putExtra(EXTRA_WIFI_ONLY, it) } }
            androidx.core.content.ContextCompat.startForegroundService(context, intent)
        }
    }
}
