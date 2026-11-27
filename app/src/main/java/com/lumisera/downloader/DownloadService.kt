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
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class DownloadService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = AtomicInteger()
    private val runningJobs = AtomicInteger()
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action != ACTION_DOWNLOAD) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        val url = intent.getStringExtra(EXTRA_URL)
        val id = intent.getStringExtra(EXTRA_ID)
        if (url.isNullOrBlank() || id.isNullOrBlank()) {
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
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "Download" }
        val userAgent = intent.getStringExtra(EXTRA_USER_AGENT)
        val referer = intent.getStringExtra(EXTRA_REFERER)
        val cookie = intent.getStringExtra(EXTRA_COOKIE)
        val threads = intent.getIntExtra(EXTRA_THREADS, 8).coerceIn(1, 64)
        serviceScope.launch {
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
                val resultUri = fetchAndPublish(url, title, userAgent, referer, cookie, threads, settings)
                DownloadHistory.put(
                    this@DownloadService,
                    DownloadRecord(id, title, url, "Completed", resultUri.toString(), System.currentTimeMillis(), null)
                )
                getSystemService(NotificationManager::class.java)
                    .notify(NOTIFICATION_ID, notification("Saved $title"))
            } catch (error: Exception) {
                DownloadHistory.put(
                    this@DownloadService,
                    DownloadRecord(id, title, url, "Failed", null, System.currentTimeMillis(), error.message ?: "Download failed")
                )
                getSystemService(NotificationManager::class.java)
                    .notify(NOTIFICATION_ID, notification("Download failed: ${error.message ?: "unknown error"}"))
            } finally {
                if (acquiredSlot) runningJobs.decrementAndGet()
                if (activeJobs.decrementAndGet() == 0) {
                    releaseLocks()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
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

    private suspend fun fetchAndPublish(
        url: String,
        title: String,
        userAgent: String?,
        referer: String?,
        cookie: String?,
        threads: Int,
        settings: DownloadSettings
    ): Uri {
        val workDir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: throw IOException("App download storage is unavailable")
        if (!workDir.exists() && !workDir.mkdirs()) throw IOException("Cannot create download directory")
        val parsed = Uri.parse(url)
        val isHls = parsed.path.orEmpty().endsWith(".m3u8", ignoreCase = true)
        if (parsed.path.orEmpty().endsWith(".mpd", ignoreCase = true)) {
            throw IOException("DASH manifests are detected but not supported")
        }
        val safeName = sanitizeFileName(title).let {
            if (isHls && it.endsWith(".m3u8", ignoreCase = true)) it.dropLast(5) + ".ts" else it
        }
        val temporary = File(workDir, safeName)
        val path = kotlinx.coroutines.withContext(Dispatchers.IO) {
            if (isHls) downloadHls(url, temporary.absolutePath, userAgent, referer, cookie)
            else                                                 downloadFile(
                url,
                temporary.absolutePath,
                userAgent,
                referer,
                cookie,
                threads.toUInt(),
                settings.speedLimitKbps.toUInt()
            )
        }
        val source = File(path)
        if (!source.isFile || source.length() == 0L) throw IOException("The server returned an empty file")

        val extension = source.extension.lowercase()
        val mime = if (isHls) "video/mp2t" else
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
        private const val EXTRA_URL = "url"
        private const val EXTRA_ID = "id"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_USER_AGENT = "user_agent"
        private const val EXTRA_REFERER = "referer"
        private const val EXTRA_COOKIE = "cookie"
        private const val EXTRA_THREADS = "threads"

        fun enqueue(
            context: Context,
            url: String,
            userAgent: String? = null,
            threads: Int = DownloadSettingsStore.read(context).defaultThreads,
            referer: String? = null,
            cookie: String? = null
        ) {
            val parsed = Uri.parse(url)
            require(parsed.scheme == "http" || parsed.scheme == "https") {
                "Only HTTP and HTTPS links can be downloaded"
            }
            require(threads in 1..64) { "Thread count must be between 1 and 64" }
            val title = parsed.lastPathSegment?.takeIf(String::isNotBlank) ?: "download-${System.currentTimeMillis()}"
            val id = UUID.randomUUID().toString()
            val intent = Intent(context, DownloadService::class.java)
                .setAction(ACTION_DOWNLOAD)
                .putExtra(EXTRA_URL, url)
                .putExtra(EXTRA_ID, id)
                .putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_USER_AGENT, userAgent)
                .putExtra(EXTRA_REFERER, referer)
                .putExtra(EXTRA_COOKIE, cookie)
                .putExtra(EXTRA_THREADS, threads)
            androidx.core.content.ContextCompat.startForegroundService(context, intent)
        }
    }
}
