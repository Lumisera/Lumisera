package com.lumisera.downloader

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.wifi.WifiManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.os.PowerManager
import android.provider.MediaStore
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
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class DownloadService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = AtomicInteger()
    private val runningJobs = AtomicInteger()
    private val jobs = ConcurrentHashMap<String, Job>()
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
                if (!id.isNullOrBlank() && pauseDownload(id)) updateState(id, "Paused")
                return START_STICKY
            }
            ACTION_RESUME -> {
                if (id.isNullOrBlank()) return START_NOT_STICKY
                if (resumeDownload(id)) {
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
                val stoppedNatively = cancelDownload(id)
                if (!stoppedNatively) jobs[id]?.cancel()
                updateState(id, "Cancelled")
                return START_NOT_STICKY
            }
            ACTION_DOWNLOAD -> Unit
            else -> {
                stopSelf(startId)
                return START_NOT_STICKY
            }
        }
        if (id.isNullOrBlank()) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        val downloadIntent = intent ?: return START_NOT_STICKY
        val url = downloadIntent.getStringExtra(EXTRA_URL)
        if (url.isNullOrBlank()) {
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
        val userAgent = downloadIntent.getStringExtra(EXTRA_USER_AGENT)
        val referer = downloadIntent.getStringExtra(EXTRA_REFERER)
        val cookie = downloadIntent.getStringExtra(EXTRA_COOKIE)
        val torrentFile = downloadIntent.getStringExtra(EXTRA_TORRENT_FILE)
        val dashRepresentationId = downloadIntent.getStringExtra(EXTRA_DASH_REPRESENTATION_ID)
        val threads = downloadIntent.getIntExtra(EXTRA_THREADS, 8).coerceIn(1, 64)
        val job = serviceScope.launch(start = CoroutineStart.LAZY) {
            var acquiredSlot = false
            try {
                val settings = DownloadSettingsStore.read(this@DownloadService)
                DownloadHistory.put(
                    this@DownloadService,
                    DownloadRecord(id, title, url, "Queued", null, System.currentTimeMillis(), null)
                )
                awaitSlot(settings.maxConcurrent)
                acquiredSlot = true
                if (settings.wifiOnly) awaitWifi()
                DownloadHistory.put(
                    this@DownloadService,
                    DownloadRecord(id, title, url, "Downloading", null, System.currentTimeMillis(), null)
                )
                val resultUri = fetchAndPublish(
                    id,
                    url,
                    torrentFile,
                    title,
                    userAgent,
                    referer,
                    cookie,
                    threads,
                    dashRepresentationId,
                    settings
                )
                DownloadHistory.put(
                    this@DownloadService,
                    DownloadRecord(id, title, url, "Completed", resultUri.toString(), System.currentTimeMillis(), null)
                )
                getSystemService(NotificationManager::class.java)
                    .notify(NOTIFICATION_ID, notification("Saved $title"))
            } catch (error: Exception) {
                if (DownloadHistory.all(this@DownloadService).firstOrNull { it.id == id }?.state != "Cancelled") {
                    DownloadHistory.put(
                        this@DownloadService,
                        DownloadRecord(id, title, url, "Failed", null, System.currentTimeMillis(), error.message ?: "Download failed")
                    )
                    getSystemService(NotificationManager::class.java)
                        .notify(NOTIFICATION_ID, notification("Download failed: ${error.message ?: "unknown error"}"))
                }
            } finally {
                jobs.remove(id)
                if (acquiredSlot) runningJobs.decrementAndGet()
                if (activeJobs.decrementAndGet() == 0) {
                    releaseLocks()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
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
        settings: DownloadSettings
    ): Uri {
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
        val effectiveThreads = if (settings.githubHuggingFaceAcceleratorEnabled && isAcceleratedHost) 64 else threads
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
        val temporary = File(workDir, safeName)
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
                    settings.speedLimitKbps.toUInt()
                )
            }
        }
        val source = File(path)
        if (!source.isFile || source.length() == 0L) throw IOException("The server returned an empty file")

        val extension = source.extension.lowercase()
        val mime = if (isHls) "video/mp2t" else if (isDash) "video/mp4" else
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "application/octet-stream"
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, safeName)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, settings.saveDirectory)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Unable to create the Downloads entry")
        var published = false
        try {
            val output = contentResolver.openOutputStream(uri, "w")
                ?: throw IOException("Unable to open the Downloads entry")
            FileInputStream(source).use { input ->
                output.use { input.copyTo(it) }
            }
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            if (contentResolver.update(uri, values, null, null) != 1) {
                throw IOException("Unable to publish the downloaded file")
            }
            published = true
        } catch (error: Exception) {
            contentResolver.delete(uri, null, null)
            throw error
        } finally {
            if (published) {
                source.delete()
                File("$path.part").delete()
            }
        }
        return uri
    }

    private fun publishTorrentFolder(root: File, settings: DownloadSettings): Uri {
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
            val relativePath = listOf(settings.saveDirectory, sanitizeFileName(canonicalRoot.name), nestedDirectory)
                .filter(String::isNotBlank)
                .joinToString("/")
            val mime = MimeTypeMap.getSingleton()
                .getMimeTypeFromExtension(source.extension.lowercase())
                ?: "application/octet-stream"
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, sanitizeFileName(source.name))
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("Unable to create a Downloads entry for ${source.name}")
            try {
                val output = contentResolver.openOutputStream(uri, "w")
                    ?: throw IOException("Unable to open the Downloads entry for ${source.name}")
                FileInputStream(source).use { input -> output.use { input.copyTo(it) } }
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                if (contentResolver.update(uri, values, null, null) != 1) {
                    throw IOException("Unable to publish ${source.name}")
                }
                if (firstUri == null) firstUri = uri
            } catch (error: Exception) {
                contentResolver.delete(uri, null, null)
                throw error
            }
        }
        if (!canonicalRoot.deleteRecursively() && canonicalRoot.exists()) {
            throw IOException("Torrent files were published but temporary files could not be removed")
        }
        return firstUri ?: throw IOException("Torrent completed without publishable files")
    }

    private fun notification(message: String): Notification {
        val pending = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Lumisera Downloads")
            .setContentText(message)
            .setContentIntent(pending)
            .setOngoing(false)
            .setOnlyAlertOnce(true)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL_ID, "Downloads", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun sanitizeFileName(value: String): String {
        val cleaned = value.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().trim('.')
        return cleaned.take(120).ifBlank { "download-${System.currentTimeMillis()}" }
    }

    companion object {
        private const val CHANNEL_ID = "downloads"
        private const val NOTIFICATION_ID = 4211
        private const val ACTION_DOWNLOAD = "com.lumisera.downloader.DOWNLOAD"
        private const val ACTION_PAUSE = "com.lumisera.downloader.PAUSE"
        private const val ACTION_RESUME = "com.lumisera.downloader.RESUME"
        private const val ACTION_CANCEL = "com.lumisera.downloader.CANCEL"
        private const val EXTRA_URL = "url"
        private const val EXTRA_ID = "id"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_USER_AGENT = "user_agent"
        private const val EXTRA_REFERER = "referer"
        private const val EXTRA_COOKIE = "cookie"
        private const val EXTRA_THREADS = "threads"
        private const val EXTRA_TORRENT_FILE = "torrent_file"
        private const val EXTRA_DASH_REPRESENTATION_ID = "dash_representation_id"

        fun enqueue(
            context: Context,
            url: String,
            userAgent: String? = null,
            threads: Int = DownloadSettingsStore.read(context).defaultThreads,
            referer: String? = null,
            cookie: String? = null,
            id: String = UUID.randomUUID().toString(),
            title: String? = null,
            dashRepresentationId: String? = null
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
                dashRepresentationId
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
            dashRepresentationId: String? = null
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
            androidx.core.content.ContextCompat.startForegroundService(context, intent)
        }
    }
}
