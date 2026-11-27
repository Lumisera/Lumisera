package com.lumisera.downloader

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.app.DownloadManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.ClipboardManager
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.PowerManager
import android.provider.Browser
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.Settings as AndroidSettings
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebStorage
import android.widget.Toast
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Brightness4
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.FindInPage
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Tab
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import androidx.core.content.ContextCompat
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.net.URI
import java.text.DateFormat
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject
import com.lumisera.downloader.nativecore.getDownloadProgress
import com.lumisera.downloader.nativecore.listDashVariants
import com.lumisera.downloader.nativecore.listHlsVariants
import com.lumisera.downloader.nativecore.searchArchiveTorrents
import com.lumisera.downloader.nativecore.searchSubtitles
import com.lumisera.downloader.nativecore.TorrentSearchResult
import com.lumisera.downloader.nativecore.SubtitleSearchResult
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private var incomingDownload by mutableStateOf<ExternalDownloadRequest?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        HostBlocklist.initialize(applicationContext)
        UBlockFilterUpdateScheduler.schedule(applicationContext)
        receiveExternalIntent(intent)

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFF8B9EFF),
                    secondary = Color(0xFFA5B4FC),
                    background = Color(0xFF0B0D14),
                    surface = Color(0xFF141722),
                    onPrimary = Color(0xFF10131C),
                    onSecondary = Color(0xFF10131C),
                    onBackground = Color.White,
                    onSurface = Color.White
                )
            ) {
                Box(Modifier.fillMaxSize()) {
                    Image(
                        painter = painterResource(R.drawable.app_bg),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().blur(3.dp)
                    )
                    Box(Modifier.fillMaxSize().background(Color(0x880B0D14)))
                    DownloadManagerApp(
                        incomingDownload = incomingDownload,
                        onIncomingHandled = { incomingDownload = null }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        receiveExternalIntent(intent)
    }

    private fun receiveExternalIntent(intent: Intent) {
        incomingDownload = parseExternalDownloadIntent(intent)?.copy(requestId = System.nanoTime())
    }
}

internal data class ExternalDownloadRequest(
    val url: String? = null,
    val torrentUri: Uri? = null,
    val userAgent: String? = null,
    val referer: String? = null,
    val cookie: String? = null,
    val requestId: Long = 0L
)

internal fun parseExternalDownloadIntent(intent: Intent): ExternalDownloadRequest? {
    val url: String?
    val torrentUri: Uri?
    when (intent.action) {
        Intent.ACTION_VIEW -> {
            val uri = intent.data ?: intent.dataString?.let(Uri::parse) ?: return null
            when (uri.scheme?.lowercase()) {
                "http", "https", "magnet" -> {
                    url = uri.toString()
                    torrentUri = null
                }
                "content", "file" -> {
                    val isTorrent = intent.type?.equals("application/x-bittorrent", true) == true ||
                        uri.lastPathSegment?.endsWith(".torrent", true) == true
                    if (!isTorrent) return null
                    url = null
                    torrentUri = uri
                }
                else -> return null
            }
        }
        Intent.ACTION_SEND -> {
            val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString() ?: return null
            url = extractSharedDownloadUrl(text) ?: return null
            torrentUri = null
        }
        else -> return null
    }

    fun header(name: String): String? {
        val headers = intent.getBundleExtra(Browser.EXTRA_HEADERS)
        val value = headers?.keySet()
            ?.firstOrNull { it.equals(name, ignoreCase = true) }
            ?.let { headers.get(it) as? String }
            ?: intent.getStringExtra(name)
        return value?.takeIf(String::isNotBlank)
    }

    return ExternalDownloadRequest(
        url = url,
        torrentUri = torrentUri,
        userAgent = header("User-Agent"),
        referer = header("Referer")
            ?: intent.getParcelableExtra<Uri>(Intent.EXTRA_REFERRER)?.toString(),
        cookie = header("Cookie")
    )
}

internal fun extractSharedDownloadUrl(text: String): String? {
    val match = Regex("""(?i)(https?://[^\s<>"']+|magnet:\?[^\s<>"']+)""")
        .find(text)
        ?.value
        ?.trimEnd('.', ',', ';', ':', ')', ']', '}')
    return match?.takeIf(String::isNotBlank)
}

private fun cacheTorrent(context: Context, uri: Uri): File {
    val torrent = File(context.filesDir, "torrents/torrent-${System.currentTimeMillis()}.torrent")
    val directory = torrent.parentFile ?: throw IOException("Unable to create torrent cache")
    if (!directory.exists() && !directory.mkdirs()) {
        throw IOException("Unable to create torrent cache")
    }
    try {
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IOException("Unable to read selected torrent")
        input.use { stream -> torrent.outputStream().use(stream::copyTo) }
    } catch (error: Exception) {
        torrent.delete()
        throw error
    }
    return torrent
}

@Composable
private fun DownloadManagerApp(
    incomingDownload: ExternalDownloadRequest?,
    onIncomingHandled: () -> Unit
) {
    val context = LocalContext.current
    var selected by remember { mutableStateOf(0) }
    var externalMessage by remember { mutableStateOf<String?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    val browserSession = remember {
        BrowserSession(DownloadSettingsStore.read(context).searchEngine.homepageUrl)
    }
    LaunchedEffect(incomingDownload?.requestId) {
        incomingDownload?.let { request ->
            selected = 0
            val description = request.url ?: request.torrentUri?.lastPathSegment ?: "torrent file"
            externalMessage = "Received from external app: ${description.take(120)}"
        }
    }
    LaunchedEffect(externalMessage) {
        externalMessage?.let { message ->
            snackbarHostState.showSnackbar(message)
            externalMessage = null
        }
    }
    var activeDownloadCount by remember { mutableIntStateOf(0) }
    LaunchedEffect(context) {
        while (true) {
            activeDownloadCount = DownloadHistory.all(context)
                .count { it.state == "Downloading" || it.state == "Queued" }
            kotlinx.coroutines.delay(1_000)
        }
    }
    Scaffold(
        containerColor = Color.Transparent,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            NavigationBar(
                modifier = Modifier
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .glassPanel(CircleShape, 0.72f),
                containerColor = Color.Transparent,
                contentColor = Color.White,
                tonalElevation = 0.dp
            ) {
                listOf("Downloads", "Browser", "Search", "Settings").forEachIndexed { index, label ->
                    NavigationBarItem(
                        selected = selected == index,
                        onClick = { selected = index },
                        icon = {
                            BadgedBox(
                                badge = {
                                    if (index == 0 && activeDownloadCount > 0) {
                                        Badge(
                                            containerColor = Color(0xFF8B9EFF),
                                            contentColor = Color(0xFF10131C)
                                        ) { Text(activeDownloadCount.toString()) }
                                    }
                                }
                            ) {
                                Icon(
                                    when (index) {
                                        0 -> Icons.Rounded.Download
                                        1 -> Icons.Rounded.Language
                                        2 -> Icons.Rounded.Search
                                        else -> Icons.Rounded.Settings
                                    },
                                    contentDescription = label
                                )
                            }
                        },
                        label = { Text(label) },
                        colors = androidx.compose.material3.NavigationBarItemDefaults.colors(
                            selectedIconColor = Color.White,
                            selectedTextColor = Color.White,
                            unselectedIconColor = Color.White.copy(alpha = 0.68f),
                            unselectedTextColor = Color.White.copy(alpha = 0.68f),
                            indicatorColor = Color(0xFF8B9EFF).copy(alpha = 0.24f)
                        )
                    )
                }
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (selected) {
                0 -> DownloadsScreen(incomingDownload, onIncomingHandled)
                1 -> BrowserScreen(browserSession)
                2 -> SearchScreen()
                else -> SettingsScreen(
                    onSearchEngineChanged = browserSession::updateHomepage,
                    onClearBrowserData = {
                        browserSession.tabs.forEach { it.webView?.clearCache(true) }
                        CookieManager.getInstance().removeAllCookies(null)
                        WebStorage.getInstance().deleteAllData()
                        BrowserHistory.clear(context)
                    }
                )
            }
        }
    }
}

@Composable
private fun DownloadsScreen(
    incomingDownload: ExternalDownloadRequest?,
    onIncomingHandled: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var url by remember { mutableStateOf("") }
    var pendingTorrentUri by remember { mutableStateOf<Uri?>(null) }
    var requestHeaders by remember { mutableStateOf<ExternalDownloadRequest?>(null) }
    val settings = remember { DownloadSettingsStore.read(context) }
    var threadCount by remember { mutableFloatStateOf(settings.defaultThreads.toFloat()) }
    var records by remember { mutableStateOf(DownloadHistory.all(context)) }
    var category by remember { mutableStateOf("All") }
    var showAddDialog by remember { mutableStateOf(false) }
    var liveSpeed by remember { mutableStateOf("0") }
    val scope = rememberCoroutineScope()
    LaunchedEffect(incomingDownload?.requestId) {
        incomingDownload?.let { request ->
            url = request.url ?: request.torrentUri?.toString().orEmpty()
            pendingTorrentUri = request.torrentUri
            requestHeaders = request
            showAddDialog = true
            onIncomingHandled()
        }
    }
    val torrentPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            try {
                val torrent = cacheTorrent(context, uri)
                DownloadService.enqueueTorrent(context, torrent.absolutePath)
                records = DownloadHistory.all(context)
            } catch (error: Exception) {
                Toast.makeText(context, error.message ?: "Unable to add torrent", Toast.LENGTH_LONG).show()
            }
        }
    }
    LaunchedEffect(context) {
        var lastMissingTaskCheck = 0L
        while (true) {
            if (DownloadSettingsStore.read(context).removeMissingTasks &&
                System.currentTimeMillis() - lastMissingTaskCheck >= 5_000
            ) {
                withContext(Dispatchers.IO) {
                    DownloadHistory.removeMissingCompleted(context)
                }
                lastMissingTaskCheck = System.currentTimeMillis()
            }
            records = DownloadHistory.all(context)
            val speed = records.filter { it.state == "Downloading" }
                .sumOf { record -> getDownloadProgress(record.id)?.downloadSpeedBytesPerSecond ?: 0uL }
            liveSpeed = (speed / 1024uL).toString()
            kotlinx.coroutines.delay(1_000)
        }
    }
    val categories = listOf("All", "Video", "Audio", "Archives", "Torrents", "Active", "Completed")
    val visibleRecords = records.filter { record ->
        when (category) {
            "Active" -> record.state == "Downloading" || record.state == "Queued" || record.state == "Paused"
            "Completed" -> record.state == "Completed"
            "Video" -> record.url.substringBefore('?').substringAfterLast('.').lowercase() in
                setOf("mp4", "mkv", "webm", "mov", "avi", "m3u8", "mpd")
            "Audio" -> record.url.substringBefore('?').substringAfterLast('.').lowercase() in
                setOf("mp3", "m4a", "aac", "flac", "ogg", "wav")
            "Archives" -> record.url.substringBefore('?').substringAfterLast('.').lowercase() in
                setOf("zip", "7z", "rar", "tar", "gz", "bz2")
            "Torrents" -> record.url.startsWith("magnet:", true) ||
                record.url.substringBefore('?').endsWith(".torrent", true)
            else -> true
        }
    }

    Box(modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Downloads",
                    style = MaterialTheme.typography.headlineMedium,
                    color = Color.White,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    "↓ $liveSpeed KB/s",
                    color = Color(0xFFA5B4FC),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.glassPanel(CircleShape, 0.72f).padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(categories) { item ->
                    FilterChip(
                        selected = category == item,
                        onClick = { category = item },
                        label = { Text(item) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Color(0xFF8B9EFF).copy(alpha = 0.25f),
                            selectedLabelColor = Color.White,
                            labelColor = Color.White.copy(alpha = 0.80f)
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = category == item,
                            borderColor = Color.White.copy(alpha = 0.18f),
                            selectedBorderColor = Color(0xFF8B9EFF).copy(alpha = 0.60f)
                        )
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassButton("Cancel active") {
                    records.filter { it.state in setOf("Downloading", "Queued", "Paused") }
                        .forEach { DownloadService.cancel(context, it.id) }
                    records = DownloadHistory.all(context)
                }
                GlassButton("Refresh") { records = DownloadHistory.all(context) }
            }
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(visibleRecords, key = DownloadRecord::id) { record ->
                    DownloadCard(
                        record = record,
                        onOpen = {
                            val uri = record.mediaUri?.let(Uri::parse) ?: return@DownloadCard
                            try {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW)
                                        .setDataAndType(uri, context.contentResolver.getType(uri) ?: "*/*")
                                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                )
                            } catch (_: ActivityNotFoundException) {
                                Toast.makeText(context, "No app can open this file", Toast.LENGTH_LONG).show()
                            }
                        },
                        onDelete = {
                            record.mediaUri?.let { context.contentResolver.delete(Uri.parse(it), null, null) }
                            DownloadHistory.remove(context, record.id)
                            records = DownloadHistory.all(context)
                        },
                        onPause = { DownloadService.pause(context, record.id) },
                        onResume = { DownloadService.resume(context, record.id) },
                        onCancel = { DownloadService.cancel(context, record.id) }
                    )
                }
            }
        }
        FloatingActionButton(
            onClick = {
                val clipboard = context.getSystemService(ClipboardManager::class.java)
                url = clipboard?.primaryClip?.takeIf { it.itemCount > 0 }
                    ?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                pendingTorrentUri = null
                requestHeaders = null
                showAddDialog = true
            },
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 16.dp),
            containerColor = Color(0xFF8B9EFF),
            contentColor = Color(0xFF10131C)
        ) {
            Icon(Icons.Rounded.Add, contentDescription = "Add download")
        }
    }

    if (showAddDialog) {
        AlertDialog(
            onDismissRequest = {
                showAddDialog = false
                pendingTorrentUri = null
                requestHeaders = null
            },
            title = { Text(if (pendingTorrentUri != null) "Add torrent" else "Add download") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassTextField(
                        url,
                        {
                            url = it
                            if (it != pendingTorrentUri?.toString()) {
                                pendingTorrentUri = null
                                requestHeaders = null
                            }
                        },
                        "HTTP(S) link or magnet"
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GlassButton("Paste link") {
                            val clipboard = context.getSystemService(ClipboardManager::class.java)
                            url = clipboard?.primaryClip?.takeIf { it.itemCount > 0 }
                                ?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                            pendingTorrentUri = null
                            requestHeaders = null
                        }
                        GlassButton("Choose .torrent") {
                            showAddDialog = false
                            pendingTorrentUri = null
                            requestHeaders = null
                            torrentPicker.launch("application/x-bittorrent")
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Connections: ${threadCount.toInt()}", color = Color.White)
                        Slider(
                            value = threadCount,
                            onValueChange = { threadCount = it },
                            valueRange = 1f..64f,
                            steps = 62,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    try {
                        val torrentUri = pendingTorrentUri
                        val headers = requestHeaders
                        if (torrentUri != null) {
                            scope.launch {
                                try {
                                    val torrent = withContext(Dispatchers.IO) {
                                        cacheTorrent(context, torrentUri)
                                    }
                                    DownloadService.enqueueTorrent(context, torrent.absolutePath)
                                    records = DownloadHistory.all(context)
                                    url = ""
                                    pendingTorrentUri = null
                                    requestHeaders = null
                                    showAddDialog = false
                                } catch (error: Exception) {
                                    Toast.makeText(
                                        context,
                                        error.message ?: "Unable to add torrent",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            }
                        } else {
                            DownloadService.enqueue(
                                context,
                                url.trim(),
                                userAgent = headers?.userAgent,
                                threads = threadCount.toInt(),
                                referer = headers?.referer,
                                cookie = headers?.cookie
                            )
                            url = ""
                            requestHeaders = null
                            showAddDialog = false
                        }
                    } catch (error: IllegalArgumentException) {
                        Toast.makeText(context, error.message ?: "Invalid URL", Toast.LENGTH_LONG).show()
                    }
                }) { Text("Download", color = Color(0xFF8B9EFF)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    showAddDialog = false
                    pendingTorrentUri = null
                    requestHeaders = null
                }) { Text("Cancel") }
            },
            containerColor = Color(0xFF141722),
            titleContentColor = Color.White,
            textContentColor = Color.White
        )
    }
}

@Composable
private fun DownloadCard(
    record: DownloadRecord,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit
) {
    var nativeProgress by remember(record.id) { mutableStateOf<com.lumisera.downloader.nativecore.DownloadProgress?>(null) }
    LaunchedEffect(record.id, record.state) {
        while (record.state == "Downloading" || record.state == "Paused") {
            nativeProgress = getDownloadProgress(record.id)
            kotlinx.coroutines.delay(750)
        }
    }
    Column(Modifier.fillMaxWidth().glassPanel().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(record.title, style = MaterialTheme.typography.titleMedium, color = Color.White)
        Text(record.state, color = Color.White.copy(alpha = 0.84f))
        if (nativeProgress != null) {
            LinearProgressIndicator(
                progress = { (nativeProgress!!.percent / 100.0).toFloat().coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
                color = Color(0xFF8B9EFF),
                trackColor = Color.White.copy(alpha = 0.18f)
            )
            val stats = nativeProgress!!
            Text(
                "${stats.percent.toInt()}% · ↓ ${stats.downloadSpeedBytesPerSecond / 1024uL} KB/s · ↑ ${stats.uploadSpeedBytesPerSecond / 1024uL} KB/s · ${stats.peerCount} peers",
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.82f)
            )
        }
        if (record.error != null) Text(record.error, color = Color(0xFFFFB4AB))
        Text(record.url, style = MaterialTheme.typography.bodySmall, maxLines = 2, color = Color.White.copy(alpha = 0.70f))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (record.mediaUri != null) GlassButton("Open", onOpen)
            when (record.state) {
                "Downloading" -> {
                    GlassButton("Pause", onPause)
                    GlassButton("Cancel", onCancel)
                }
                "Paused" -> {
                    GlassButton("Resume", onResume)
                    GlassButton("Cancel", onCancel)
                }
                "Queued" -> GlassButton("Cancel", onCancel)
            }
            if (record.state !in setOf("Downloading", "Queued")) GlassButton("Delete", onDelete)
        }
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
private fun BrowserScreen(session: BrowserSession, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val tabs = session.tabs
    val nextTabId by session.nextTabId
    var selectedTabId by session.selectedTabId
    var showTabSheet by remember { mutableStateOf(false) }
    var showBookmarks by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    var showMediaSheet by remember { mutableStateOf(false) }
    var showFind by remember { mutableStateOf(false) }
    var findText by remember { mutableStateOf("") }
    var blockedCount by remember { mutableIntStateOf(0) }
    var mediaQualities by remember { mutableStateOf<Map<String, List<DownloadQuality>>>(emptyMap()) }
    var loadingQualityUrl by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val activeTab = tabs.firstOrNull { it.id == selectedTabId } ?: tabs.first()

    fun newTab() {
        val tab = BrowserTab(nextTabId, session.homepageUrl)
        session.nextTabId.value = nextTabId + 1
        tabs.add(tab)
        selectedTabId = tab.id
        showTabSheet = false
    }

    fun closeTab(tab: BrowserTab) {
        tabs.remove(tab)
        if (tabs.isEmpty()) newTab()
        else if (selectedTabId == tab.id) selectedTabId = tabs.last().id
    }

    fun navigate(input: String) {
        val target = normalizeBrowserInput(input, DownloadSettingsStore.read(context).searchEngine)
        if (target == null) {
            Toast.makeText(context, "Enter a valid website or search query", Toast.LENGTH_LONG).show()
            return
        }
        activeTab.address = target
        activeTab.detectedMedia.clear()
        mediaQualities = emptyMap()
        activeTab.webView?.loadUrl(target)
    }

    fun loadMediaQualities(media: DetectedMedia) {
        scope.launch {
            loadingQualityUrl = media.url
            try {
                val choices = withContext(Dispatchers.IO) {
                    val cookie = sameOriginCookie(media.url, media.referer)
                    if (media.url.substringBefore('?').endsWith(".m3u8", ignoreCase = true)) {
                        listHlsVariants(media.url, media.userAgent, media.referer, cookie).map {
                            DownloadQuality(it.label, it.playlistUrl, null)
                        }
                    } else {
                        listDashVariants(media.url, media.userAgent, media.referer, cookie).map {
                            DownloadQuality(it.label, media.url, it.representationId)
                        }
                    }
                }
                val settings = DownloadSettingsStore.read(context)
                val preference = if (settings.hlsDashPluginEnabled) {
                    settings.preferredResolution
                } else {
                    PreferredResolution.BEST
                }
                mediaQualities = mediaQualities + (
                    media.url to choices.sortedByDescending {
                        preferredResolutionRank(it.label, preference)
                    }
                )
                if (choices.isEmpty()) {
                    Toast.makeText(context, "No downloadable quality variants were found", Toast.LENGTH_LONG).show()
                }
            } catch (error: Exception) {
                Toast.makeText(
                    context,
                    error.message ?: "Unable to load media qualities",
                    Toast.LENGTH_LONG
                ).show()
            } finally {
                loadingQualityUrl = null
            }
        }
    }

    fun enqueueQuality(media: DetectedMedia, quality: DownloadQuality) {
        try {
            DownloadService.enqueue(
                context,
                quality.url,
                media.userAgent,
                referer = media.referer,
                cookie = sameOriginCookie(quality.url, media.referer),
                dashRepresentationId = quality.dashRepresentationId
            )
            activeTab.detectedMedia.remove(media)
            mediaQualities = mediaQualities - media.url
            if (activeTab.detectedMedia.isEmpty()) showMediaSheet = false
        } catch (error: IllegalArgumentException) {
            Toast.makeText(context, error.message ?: "Unsupported media URL", Toast.LENGTH_LONG).show()
        }
    }

    BackHandler(enabled = activeTab.webView?.canGoBack() == true) {
        activeTab.webView?.goBack()
    }

    Column(
        modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = activeTab.address,
                onValueChange = { activeTab.address = it },
                modifier = Modifier.weight(1f),
                label = { Text("Search or enter address") },
                singleLine = true,
                shape = RoundedCornerShape(20.dp),
                colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedLabelColor = Color(0xFFA5B4FC),
                    unfocusedLabelColor = Color.White.copy(alpha = 0.72f),
                    focusedBorderColor = Color(0xFF8B9EFF),
                    unfocusedBorderColor = Color.White.copy(alpha = 0.30f),
                    focusedContainerColor = Color(0xFF141722).copy(alpha = 0.72f),
                    unfocusedContainerColor = Color(0xFF141722).copy(alpha = 0.62f),
                    cursorColor = Color(0xFFA5B4FC)
                )
            )
            IconButton(onClick = { navigate(activeTab.address) }) {
                Icon(Icons.AutoMirrored.Rounded.ArrowForward, "Go", tint = Color.White)
            }
        }
        if (activeTab.progress < 100) {
            androidx.compose.material3.LinearProgressIndicator(
                progress = { activeTab.progress / 100f },
                modifier = Modifier.fillMaxWidth().height(2.dp),
                color = Color(0xFF8B9EFF),
                trackColor = Color.White.copy(alpha = 0.18f)
            )
        }
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            item {
                BrowserAction(Icons.AutoMirrored.Rounded.ArrowBack, "Back", activeTab.webView?.canGoBack() == true) {
                    activeTab.webView?.goBack()
                }
            }
            item {
                BrowserAction(Icons.AutoMirrored.Rounded.ArrowForward, "Forward", activeTab.webView?.canGoForward() == true) {
                    activeTab.webView?.goForward()
                }
            }
            item {
                BrowserAction(Icons.Rounded.Home, "Home") {
                    activeTab.address = session.homepageUrl
                    activeTab.webView?.loadUrl(session.homepageUrl)
                }
            }
            item {
                BrowserAction(Icons.Rounded.Refresh, "Reload") {
                    activeTab.webView?.reload()
                }
            }
            item {
                BrowserAction(Icons.Rounded.BookmarkAdd, "Bookmark") {
                    val url = activeTab.webView?.url
                    if (!url.isNullOrBlank()) {
                        BrowserBookmarks.add(context, activeTab.title, url)
                        Toast.makeText(context, "Bookmark saved", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            item {
                BrowserAction(Icons.Rounded.Bookmark, "Bookmarks") { showBookmarks = true }
            }
            item {
                BrowserAction(Icons.Rounded.History, "History") { showHistory = true }
            }
            item {
                BrowserAction(
                    Icons.Rounded.Computer,
                    if (activeTab.desktopMode) "Desktop on" else "Desktop",
                    activeTab.desktopMode
                ) {
                    activeTab.desktopMode = !activeTab.desktopMode
                    activeTab.webView?.apply {
                        settings.userAgentString = if (activeTab.desktopMode) DESKTOP_USER_AGENT else activeTab.defaultUserAgent
                        settings.useWideViewPort = activeTab.desktopMode
                        settings.loadWithOverviewMode = activeTab.desktopMode
                        reload()
                    }
                }
            }
            item {
                BrowserAction(Icons.Rounded.Brightness4, "Page theme", activeTab.forceDark) {
                    activeTab.forceDark = !activeTab.forceDark
                    activeTab.webView?.let { view ->
                        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
                            WebSettingsCompat.setAlgorithmicDarkeningAllowed(view.settings, activeTab.forceDark)
                        } else if (WebViewFeature.isFeatureSupported(WebViewFeature.FORCE_DARK)) {
                            @Suppress("DEPRECATION")
                            WebSettingsCompat.setForceDark(
                                view.settings,
                                if (activeTab.forceDark) WebSettingsCompat.FORCE_DARK_ON
                                else WebSettingsCompat.FORCE_DARK_OFF
                            )
                        }
                    }
                }
            }
            item {
                BrowserAction(Icons.Rounded.FindInPage, "Find") { showFind = !showFind }
            }
            item {
                BrowserAction(Icons.Rounded.Add, "New tab") { newTab() }
            }
            item {
                BrowserAction(Icons.Rounded.Tab, "Tabs ${tabs.size}") { showTabSheet = true }
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Security, "Ad blocker", tint = Color.White.copy(alpha = 0.75f), modifier = Modifier.size(18.dp))
                    Text("$blockedCount", color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        if (showFind) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlassTextField(
                    value = findText,
                    onValueChange = {
                        findText = it
                        activeTab.webView?.findAllAsync(it)
                    },
                    label = "Find in page",
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { activeTab.webView?.findNext(true) }) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowForward, "Next match", tint = Color.White)
                }
                IconButton(onClick = {
                    activeTab.webView?.clearMatches()
                    showFind = false
                }) {
                    Icon(Icons.Rounded.Close, "Close find", tint = Color.White)
                }
            }
        }
        Box(
            Modifier.weight(1f).fillMaxWidth().glassPanel(RoundedCornerShape(18.dp), 0.20f)
        ) {
            tabs.forEach { tab ->
                AndroidView(
                    modifier = Modifier.fillMaxSize().zIndex(if (tab.id == selectedTabId) 1f else 0f),
                    factory = { viewContext ->
                        val webView = WebView(viewContext).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            setBackgroundColor(AndroidColor.TRANSPARENT)
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            settings.safeBrowsingEnabled = true
                            settings.setSupportMultipleWindows(true)
                            settings.javaScriptCanOpenWindowsAutomatically = true
                            tab.defaultUserAgent = settings.userAgentString
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                            webChromeClient = object : WebChromeClient() {
                                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                    tab.progress = newProgress
                                }

                                override fun onReceivedTitle(view: WebView?, title: String?) {
                                    if (!title.isNullOrBlank()) tab.title = title
                                }

                                override fun onCreateWindow(
                                    view: WebView?,
                                    isDialog: Boolean,
                                    isUserGesture: Boolean,
                                    resultMsg: android.os.Message?
                                ): Boolean {
                                    if (DownloadSettingsStore.read(context).adBlockEnabled) {
                                        blockedCount++
                                        return false
                                    }
                                    return super.onCreateWindow(view, isDialog, isUserGesture, resultMsg)
                                }
                            }
                            webViewClient = object : WebViewClient() {
                                override fun shouldInterceptRequest(
                                    view: WebView?,
                                    request: WebResourceRequest
                                ): WebResourceResponse? {
                                    val target = request.url.toString()
                                    if (DownloadSettingsStore.read(context).adBlockEnabled &&
                                        (MediaSniffer.shouldBlock(target) ||
                                            request.url.host?.let(HostBlocklist::contains) == true)
                                    ) {
                                        (context as? ComponentActivity)?.runOnUiThread {
                                            blockedCount++
                                        }
                                        return WebResourceResponse(
                                            "text/plain",
                                            "utf-8",
                                            ByteArrayInputStream(ByteArray(0))
                                        )
                                    }
                                    if (MediaSniffer.isMedia(target, null)) {
                                        (context as? ComponentActivity)?.runOnUiThread {
                                            tab.addMedia(
                                                target,
                                                request.requestHeaders["User-Agent"] ?: tab.defaultUserAgent,
                                                request.requestHeaders["Referer"] ?: tab.address
                                            )
                                        }
                                    }
                                    return super.shouldInterceptRequest(view, request)
                                }

                                override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                                    tab.progress = 0
                                    if (!url.isNullOrBlank()) tab.address = url
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    tab.progress = 100
                                    if (!url.isNullOrBlank()) tab.address = url
                                    view?.let { BrowserHistory.add(context, tab.title, it.url.orEmpty()) }
                                    tab.swipeRefresh?.isRefreshing = false
                                }
                            }
                            setDownloadListener(
                                DownloadListener { target, userAgent, _, mimeType, _ ->
                                    if (MediaSniffer.isMedia(target, mimeType)) {
                                        tab.addMedia(target, userAgent ?: tab.defaultUserAgent, tab.webView?.url ?: tab.address)
                                    } else {
                                        Toast.makeText(context, "Unsupported download type", Toast.LENGTH_LONG).show()
                                    }
                                }
                            )
                            tab.webView = this
                        }
                        val refresh = SwipeRefreshLayout(viewContext).apply {
                            setColorSchemeColors(AndroidColor.WHITE)
                            setProgressBackgroundColorSchemeColor(AndroidColor.DKGRAY)
                            setOnRefreshListener { webView.reload() }
                            addView(
                                webView,
                                FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                            )
                        }
                        tab.swipeRefresh = refresh
                        if (tab.address == "https://") webView.loadUrl(session.homepageUrl) else webView.loadUrl(tab.address)
                        refresh
                    },
                    update = { view ->
                        view.layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        view.visibility = if (tab.id == selectedTabId) View.VISIBLE else View.GONE
                    },
                    onRelease = { view ->
                        tab.webView?.let {
                            it.stopLoading()
                            it.destroy()
                        }
                        view.removeAllViews()
                        tab.swipeRefresh = null
                        tab.webView = null
                    }
                )
            }
        }
        if (activeTab.detectedMedia.isNotEmpty()) {
            GlassButton("Detected media (${activeTab.detectedMedia.size}) · Download") {
                showMediaSheet = true
            }
        }
    }

    if (showTabSheet) {
        ModalBottomSheet(onDismissRequest = { showTabSheet = false }) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Browser tabs", style = MaterialTheme.typography.titleLarge)
                tabs.forEach { tab ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(
                            onClick = {
                                selectedTabId = tab.id
                                showTabSheet = false
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(tab.title.ifBlank { tab.address }, maxLines = 1)
                        }
                        IconButton(onClick = { closeTab(tab) }) {
                            Icon(Icons.Rounded.Close, "Close tab")
                        }
                    }
                }
                Button(onClick = { newTab() }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.Add, null)
                    Text("New tab")
                }
            }
        }
    }

    if (showBookmarks) {
        val bookmarks = BrowserBookmarks.read(context)
        AlertDialog(
            onDismissRequest = { showBookmarks = false },
            title = { Text("Bookmarks") },
            text = {
                LazyColumn {
                    items(bookmarks, key = Bookmark::url) { bookmark ->
                        TextButton(
                            onClick = {
                                activeTab.address = bookmark.url
                                activeTab.webView?.loadUrl(bookmark.url)
                                showBookmarks = false
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.fillMaxWidth()) {
                                Text(bookmark.title)
                                Text(bookmark.url, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showBookmarks = false }) { Text("Done") }
            }
        )
    }

    if (showHistory) {
        val history = BrowserHistory.read(context)
        AlertDialog(
            onDismissRequest = { showHistory = false },
            title = { Text("History") },
            text = {
                LazyColumn {
                    items(history, key = Bookmark::url) { entry ->
                        TextButton(
                            onClick = {
                                activeTab.address = entry.url
                                activeTab.webView?.loadUrl(entry.url)
                                showHistory = false
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.fillMaxWidth()) {
                                Text(entry.title, maxLines = 1)
                                Text(entry.url, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    BrowserHistory.clear(context)
                    showHistory = false
                }) { Text("Clear history") }
            }
        )
    }

    if (showMediaSheet) {
        ModalBottomSheet(onDismissRequest = { showMediaSheet = false }) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Detected media", style = MaterialTheme.typography.titleLarge)
                Text(
                    "Same-origin cookies are used only for the active Lumisera request and are not saved. Android's system fallback does not receive cookies.",
                    style = MaterialTheme.typography.bodySmall
                )
                activeTab.detectedMedia.forEach { media ->
                    Column(Modifier.fillMaxWidth().glassPanel().padding(12.dp)) {
                        Text(media.url, maxLines = 2)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GlassButton("Lumisera") {
                            try {
                                DownloadService.enqueue(
                                    context,
                                    media.url,
                                    media.userAgent,
                                    referer = media.referer,
                                    cookie = sameOriginCookie(media.url, media.referer)
                                )
                                activeTab.detectedMedia.remove(media)
                                if (activeTab.detectedMedia.isEmpty()) showMediaSheet = false
                            } catch (error: IllegalArgumentException) {
                                Toast.makeText(context, error.message ?: "Unsupported media URL", Toast.LENGTH_LONG).show()
                            }
                            }
                            GlassButton("Android system") {
                                try {
                                    enqueueSystemDownload(context, media)
                                    activeTab.detectedMedia.remove(media)
                                    if (activeTab.detectedMedia.isEmpty()) showMediaSheet = false
                                } catch (error: Exception) {
                                    Toast.makeText(context, error.message ?: "System download failed", Toast.LENGTH_LONG).show()
                                }
                            }
                            if (DownloadSettingsStore.read(context).hlsDashPluginEnabled &&
                                (media.url.substringBefore('?').endsWith(".m3u8", ignoreCase = true) ||
                                    media.url.substringBefore('?').endsWith(".mpd", ignoreCase = true))
                            ) {
                                val qualities = mediaQualities[media.url]
                                if (qualities == null) {
                                    GlassButton(
                                        if (loadingQualityUrl == media.url) "Loading qualities…" else "Choose quality"
                                    ) {
                                        if (loadingQualityUrl == null) loadMediaQualities(media)
                                    }
                                } else {
                                    qualities.forEachIndexed { index, quality ->
                                        GlassButton(
                                            "Download ${quality.label}" +
                                                if (index == 0 && DownloadSettingsStore.read(context).hlsDashPluginEnabled) {
                                                    " · Preferred"
                                                } else ""
                                        ) {
                                            enqueueQuality(media, quality)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private const val DESKTOP_USER_AGENT =
    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

private class BrowserSession(homepage: String) {
    var homepageUrl by mutableStateOf(homepage)
    val tabs = mutableStateListOf(BrowserTab(1L, homepage))
    val nextTabId = mutableStateOf(2L)
    val selectedTabId = mutableStateOf(1L)

    fun updateHomepage(homepage: String) {
        val previous = homepageUrl
        homepageUrl = homepage
        tabs.filter { it.address == previous }.forEach { tab ->
            tab.address = homepage
            tab.webView?.loadUrl(homepage)
        }
    }
}

private class BrowserTab(val id: Long, homepage: String) {
    var webView: WebView? = null
    var swipeRefresh: SwipeRefreshLayout? = null
    var defaultUserAgent: String? = null
    var title by mutableStateOf("New tab")
    var address by mutableStateOf(homepage)
    var progress by mutableIntStateOf(100)
    var desktopMode by mutableStateOf(false)
    var forceDark by mutableStateOf(false)
    val detectedMedia = mutableStateListOf<DetectedMedia>()

    fun addMedia(url: String, userAgent: String?, referer: String?) {
        if (detectedMedia.none { it.url == url }) detectedMedia.add(DetectedMedia(url, userAgent, referer))
    }
}

private data class DetectedMedia(val url: String, val userAgent: String?, val referer: String?)
private data class DownloadQuality(
    val label: String,
    val url: String,
    val dashRepresentationId: String?
)
private data class Bookmark(val title: String, val url: String)

private fun sameOriginCookie(targetUrl: String, pageUrl: String?): String? {
    if (!isSameOrigin(targetUrl, pageUrl)) return null
    return CookieManager.getInstance().getCookie(targetUrl)?.takeIf(String::isNotBlank)
}

internal fun isSameOrigin(targetUrl: String, pageUrl: String?): Boolean {
    if (pageUrl.isNullOrBlank()) return false
    val target = runCatching { URI(targetUrl) }.getOrNull() ?: return false
    val page = runCatching { URI(pageUrl) }.getOrNull() ?: return false
    val targetScheme = target.scheme?.lowercase() ?: return false
    val pageScheme = page.scheme?.lowercase() ?: return false
    if (targetScheme !in setOf("http", "https") || target.host.isNullOrBlank() ||
        !targetScheme.equals(pageScheme, ignoreCase = true) ||
        !target.host.equals(page.host, ignoreCase = true)
    ) return false
    fun URI.normalizedPort(): Int =
        port.takeIf { it >= 0 } ?: if (scheme.equals("https", true)) 443 else 80
    return target.normalizedPort() == page.normalizedPort()
}

private fun enqueueSystemDownload(context: android.content.Context, media: DetectedMedia) {
    val parsed = URI(media.url)
    require(parsed.scheme == "http" || parsed.scheme == "https") { "Only HTTP(S) links can be downloaded" }
    val fileName = parsed.path.substringAfterLast('/').takeIf(String::isNotBlank)
        ?: "download-${System.currentTimeMillis()}"
    val request = DownloadManager.Request(Uri.parse(media.url))
        .setTitle(fileName)
        .setDescription("Downloading with Android Download Manager")
        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
        .setDestinationInExternalPublicDir(
            android.os.Environment.DIRECTORY_DOWNLOADS,
            "Lumisera/$fileName"
        )
    media.userAgent?.takeIf(String::isNotBlank)?.let {
        request.addRequestHeader("User-Agent", it)
    }
    media.referer?.takeIf { value ->
        runCatching { URI(value).scheme in setOf("http", "https") }.getOrDefault(false)
    }?.let {
        request.addRequestHeader("Referer", it)
    }
    val manager = context.getSystemService(DownloadManager::class.java)
        ?: error("Android Download Manager is unavailable")
    val id = manager.enqueue(request)
    check(id > 0) { "Android Download Manager rejected the request" }
}

private object BrowserBookmarks {
    private const val PREFS = "browser_bookmarks"
    private const val KEY = "items"

    @Synchronized
    fun read(context: android.content.Context): List<Bookmark> {
        return try {
            val array = JSONArray(context.getSharedPreferences(PREFS, 0).getString(KEY, "[]"))
            (0 until array.length()).mapNotNull { index ->
                val value = array.optJSONObject(index) ?: return@mapNotNull null
                Bookmark(value.optString("title"), value.optString("url")).takeIf { it.url.isNotBlank() }
            }
        } catch (_: org.json.JSONException) {
            emptyList()
        }
    }

    @Synchronized
    fun add(context: android.content.Context, title: String, url: String) {
        val items = (listOf(Bookmark(title, url)) + read(context).filterNot { it.url == url }).take(500)
        val encoded = JSONArray().apply {
            items.forEach { put(JSONObject().put("title", it.title).put("url", it.url)) }
        }
        check(context.getSharedPreferences(PREFS, 0).edit().putString(KEY, encoded.toString()).commit()) {
            "Unable to save browser bookmark"
        }
    }
}

private object BrowserHistory {
    private const val PREFS = "browser_history"
    private const val KEY = "items"

    @Synchronized
    fun read(context: android.content.Context): List<Bookmark> = try {
        val array = JSONArray(context.getSharedPreferences(PREFS, 0).getString(KEY, "[]"))
        (0 until array.length()).mapNotNull { index ->
            val value = array.optJSONObject(index) ?: return@mapNotNull null
            Bookmark(value.optString("title"), value.optString("url"))
                .takeIf { it.url.startsWith("http://") || it.url.startsWith("https://") }
        }
    } catch (_: org.json.JSONException) {
        emptyList()
    }

    @Synchronized
    fun add(context: android.content.Context, title: String, url: String) {
        if (!(url.startsWith("http://") || url.startsWith("https://"))) return
        val items = (listOf(Bookmark(title, url)) + read(context).filterNot { it.url == url }).take(1_000)
        val json = JSONArray().apply {
            items.forEach { put(JSONObject().put("title", it.title).put("url", it.url)) }
        }
        check(context.getSharedPreferences(PREFS, 0).edit().putString(KEY, json.toString()).commit()) {
            "Unable to save browser history"
        }
    }

    @Synchronized
    fun clear(context: android.content.Context) {
        check(context.getSharedPreferences(PREFS, 0).edit().remove(KEY).commit()) {
            "Unable to clear browser history"
        }
    }
}

@Composable
private fun BrowserAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    IconButton(onClick = onClick, enabled = enabled) {
        Icon(
            icon,
            contentDescription = description,
            tint = if (enabled) Color.White else Color.White.copy(alpha = 0.35f)
        )
    }
}

@Composable
private fun SettingsScreen(
    modifier: Modifier = Modifier,
    onSearchEngineChanged: (String) -> Unit,
    onClearBrowserData: () -> Unit
) {
    val context = LocalContext.current
    var settings by remember { mutableStateOf(DownloadSettingsStore.read(context)) }
    var message by remember { mutableStateOf<String?>(null) }
    var settingsSearch by remember { mutableStateOf("") }
    var showPermissions by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var updatingFilters by remember { mutableStateOf(false) }
    var showSearchEngines by remember { mutableStateOf(false) }
    var filterCount by remember { mutableIntStateOf(HostBlocklist.size()) }
    var lastFilterUpdate by remember { mutableStateOf(HostBlocklist.lastUpdated(context)) }
    var permissionRefresh by remember { mutableIntStateOf(0) }
    val activity = context as? ComponentActivity
    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) permissionRefresh++
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose { activity?.lifecycle?.removeObserver(observer) }
    }

    fun update(next: DownloadSettings) {
        DownloadSettingsStore.write(context, next)
        settings = next
        message = null
    }

    val directoryPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            val documentId = try {
                DocumentsContract.getTreeDocumentId(uri)
            } catch (_: IllegalArgumentException) {
                null
            }
            val relativePath = documentId?.let(::downloadPathForDocumentId)
            if (relativePath == null) {
                message = "Choose a folder inside the device's Download folder."
            } else {
                update(settings.copy(saveDirectory = relativePath))
            }
        }
    }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { permissionRefresh++ }
    val initialDownloadTree = remember {
        DocumentsContract.buildTreeDocumentUri(
            "com.android.externalstorage.documents",
            "primary:Download"
        )
    }

    LaunchedEffect(context) {
        while (true) {
            filterCount = HostBlocklist.size()
            lastFilterUpdate = HostBlocklist.lastUpdated(context)
            kotlinx.coroutines.delay(30_000)
        }
    }

    fun launchSystemSettings(intent: Intent) {
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "The requested system settings screen is unavailable", Toast.LENGTH_LONG).show()
        }
    }

    val lastUpdatedText = if (lastFilterUpdate == 0L) {
        "Never"
    } else {
        DateFormat.getDateTimeInstance().format(lastFilterUpdate)
    }

    if (showPermissions) {
        val storageGranted = remember(permissionRefresh) {
            hasDownloadsStorageAccess(context)
        }
        val notificationsGranted = remember(permissionRefresh) {
            NotificationManagerCompat.from(context).areNotificationsEnabled() &&
                (Build.VERSION.SDK_INT < 33 ||
                    ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.POST_NOTIFICATIONS
                    ) == PackageManager.PERMISSION_GRANTED)
        }
        val batteryUnrestricted = remember(permissionRefresh) {
            context.getSystemService(PowerManager::class.java)
                ?.isIgnoringBatteryOptimizations(context.packageName) == true
        }
        val installAppsGranted = remember(permissionRefresh) {
            context.packageManager.canRequestPackageInstalls()
        }
        Column(
            modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { showPermissions = false }) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to settings")
                }
                Text("Permissions", style = MaterialTheme.typography.headlineMedium, color = Color.White)
            }
            SettingsSection("Access") {
                PermissionStatusCard(
                    "Storage access",
                    if (storageGranted) "Granted" else "Tap to grant",
                    if (storageGranted) "Choose download folder" else "Choose folder"
                ) { directoryPicker.launch(initialDownloadTree) }
                Text(
                    "Storage uses Android's scoped Downloads access; broad all-files access is not required.",
                    color = Color.White.copy(alpha = 0.72f),
                    style = MaterialTheme.typography.bodySmall
                )
                PermissionStatusCard(
                    "Notifications",
                    if (notificationsGranted) "Granted" else "Tap to grant",
                    if (notificationsGranted) "Notification settings" else "Grant access"
                ) {
                    if (Build.VERSION.SDK_INT >= 33 &&
                        ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.POST_NOTIFICATIONS
                        ) != PackageManager.PERMISSION_GRANTED
                    ) {
                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        launchSystemSettings(
                            Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName)
                        )
                    }
                }
                PermissionStatusCard(
                    "Unrestricted battery",
                    if (batteryUnrestricted) "Granted" else "Tap to optimize",
                    "Battery optimization"
                ) {
                    launchSystemSettings(
                        Intent(AndroidSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                            .setData(Uri.parse("package:${context.packageName}"))
                    )
                }
                PermissionStatusCard(
                    "Install apps",
                    if (installAppsGranted) "Granted" else "Tap to grant",
                    "Install app access"
                ) {
                    launchSystemSettings(
                        Intent(AndroidSettings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
                            .setData(Uri.parse("package:${context.packageName}"))
                    )
                }
            }
            message?.let { Text(it, color = Color(0xFFFFB4AB)) }
        }
    } else {
    Column(
        modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineMedium, color = Color.White)
        GlassTextField(settingsSearch, { settingsSearch = it }, "Search settings...")
        if (settingsSearch.matchesSettingsFilter(
                "download storage save path location folder concurrent connections speed limit duplicate overwrite skip missing tasks auto speed up reassignment size modification time"
            )
        ) {
        SettingsSection("Download & Storage") {
            Text("Download location", color = Color.White)
            Text(
                "/storage/emulated/0/${settings.saveDirectory}",
                color = Color.White.copy(alpha = 0.78f),
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                "Choose a folder inside Android's Download collection.",
                color = Color.White.copy(alpha = 0.68f),
                style = MaterialTheme.typography.bodySmall
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlassButton("Choose folder") { directoryPicker.launch(initialDownloadTree) }
                IconButton(onClick = { update(settings.copy(saveDirectory = "Download/Lumisera")) }) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Reset download folder")
                }
            }
            SettingsSlider(
                title = "Maximum concurrent tasks",
                value = settings.maxConcurrent.toFloat(),
                range = 1f..10f,
                steps = 8,
                valueText = settings.maxConcurrent.toString()
            ) { update(settings.copy(maxConcurrent = it.toInt())) }
            SettingsSlider(
                title = "Connections per task",
                value = settings.defaultThreads.toFloat(),
                range = 1f..64f,
                steps = 62,
                valueText = settings.defaultThreads.toString()
            ) { update(settings.copy(defaultThreads = it.toInt())) }
            SettingsSlider(
                title = "Speed limit (KB/s, 0 = unlimited)",
                value = settings.speedLimitKbps.coerceAtMost(2048).toFloat(),
                range = 0f..2048f,
                steps = 31,
                valueText = if (settings.speedLimitKbps == 0) "Unlimited" else "${settings.speedLimitKbps} KB/s"
            ) { update(settings.copy(speedLimitKbps = it.toInt())) }
            SettingsSelector(
                "Duplicate file names",
                settings.duplicateFilePolicy.label,
                DuplicateFilePolicy.entries.map(DuplicateFilePolicy::label)
            ) { selected ->
                update(
                    settings.copy(
                        duplicateFilePolicy = DuplicateFilePolicy.entries.first {
                            it.label == selected
                        }
                    )
                )
            }
            SettingsToggle("Remove missing tasks automatically", settings.removeMissingTasks) {
                update(settings.copy(removeMissingTasks = it))
            }
            SettingsToggle("Auto speed up", settings.autoSpeedUp) {
                update(settings.copy(autoSpeedUp = it))
            }
            Text(
                "Starts with one byte-range connection and adds workers when the server responds quickly, up to the connection limit.",
                color = Color.White.copy(alpha = 0.68f),
                style = MaterialTheme.typography.bodySmall
            )
            SettingsSelector(
                "Minimum reassignment size",
                settings.minimumReassignmentSize.label,
                MinimumReassignmentSize.entries.map(MinimumReassignmentSize::label)
            ) { selected ->
                update(
                    settings.copy(
                        minimumReassignmentSize = MinimumReassignmentSize.entries.first {
                            it.label == selected
                        }
                    )
                )
            }
            SettingsToggle("Preserve file modification time", settings.preserveModificationTime) {
                update(settings.copy(preserveModificationTime = it))
            }
        }
        }

        if (settingsSearch.matchesSettingsFilter("network engine wi-fi http tls work stealing bittorrent")) {
        SettingsSection("Network & Engine") {
            SettingsToggle("Wi-Fi only", settings.wifiOnly) {
                update(settings.copy(wifiOnly = it))
            }
            EngineStatusRow("HTTP/2 & TLS", "TLS 1.2–1.3 verified · HTTP/2 where supported")
            EngineStatusRow("Work-stealing engine", "Tokio multi-thread scheduler · active")
            EngineStatusRow("BitTorrent engine", "Available for magnet and .torrent tasks")
        }
        }

        if (settingsSearch.matchesSettingsFilter("browser privacy search engine ad block ublock filter cache history")) {
        SettingsSection("Browser & uBlock Shield") {
            Text("Default search engine", color = Color.White)
            Box {
                GlassButton(settings.searchEngine.label) { showSearchEngines = true }
                DropdownMenu(
                    expanded = showSearchEngines,
                    onDismissRequest = { showSearchEngines = false }
                ) {
                    SearchEngine.entries.forEach { engine ->
                        DropdownMenuItem(
                            text = { Text(engine.label) },
                            onClick = {
                                if (settings.searchEngine != engine) {
                                    update(settings.copy(searchEngine = engine))
                                    onSearchEngineChanged(engine.homepageUrl)
                                }
                                showSearchEngines = false
                            }
                        )
                    }
                }
            }
            SettingsToggle("Block ads and trackers", settings.adBlockEnabled) {
                update(settings.copy(adBlockEnabled = it))
            }
            Text(
                "$filterCount active domain rules · Last updated: $lastUpdatedText",
                color = Color.White.copy(alpha = 0.78f),
                style = MaterialTheme.typography.bodySmall
            )
            GlassButton(if (updatingFilters) "Updating uBlock filters…" else "Update uBlock Origin Filters") {
                if (!updatingFilters) {
                    scope.launch {
                        updatingFilters = true
                        try {
                            filterCount = withContext(Dispatchers.IO) { HostBlocklist.update(context) }
                            lastFilterUpdate = HostBlocklist.lastUpdated(context)
                            message = "Filter update complete: $filterCount active domain rules."
                        } catch (error: Exception) {
                            message = "Filter update failed: ${error.message ?: "Network or file error"}"
                        } finally {
                            updatingFilters = false
                        }
                    }
                }
            }
            GlassButton("Clear cache and history") {
                try {
                    onClearBrowserData()
                    message = "Browser cache and history cleared."
                } catch (error: Exception) {
                    message = "Unable to clear browser data: ${error.message ?: "Unknown error"}"
                }
            }
        }
        }

        if (settingsSearch.matchesSettingsFilter("download plugins mediafire google drive github huggingface hls dash stream resolution bittorrent p2p dht tracker internet archive")) {
            DownloadPluginsSection(settings, settingsSearch, ::update)
        }

        if (settingsSearch.matchesSettingsFilter("permissions diagnostics storage notifications battery")) {
            SettingsSection("Permissions") {
                Text(
                    "Review the access Lumisera uses for downloads and notifications.",
                    color = Color.White.copy(alpha = 0.72f)
                )
                GlassButton("Manage permissions") {
                    showPermissions = true
                    permissionRefresh++
                }
            }
        }
        message?.let { Text(it, color = Color(0xFFFFB4AB)) }
    }
    }
}

private fun String.matchesSettingsFilter(searchableText: String): Boolean {
    val query = trim().lowercase()
    val words = Regex("[a-z0-9]+").findAll(query).map { it.value }.toList()
    return words.isEmpty() || words.all { it in searchableText.lowercase() }
}

private fun hasDownloadsStorageAccess(context: android.content.Context): Boolean {
    if (Environment.getExternalStorageState() != Environment.MEDIA_MOUNTED) return false
    return try {
        context.contentResolver.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.MediaColumns._ID),
            "0",
            null,
            null
        )?.use { true } == true
    } catch (_: SecurityException) {
        false
    }
}

private fun String.matchesPluginFilter(title: String, description: String = ""): Boolean {
    val words = Regex("[a-z0-9]+").findAll(lowercase()).map { it.value }.toList()
    if (words.isEmpty() || words.all { it in "download plugins settings" }) return true
    val searchableText = "$title $description".lowercase()
    return words.all { it in searchableText }
}

@Composable
private fun DownloadPluginsSection(
    settings: DownloadSettings,
    searchQuery: String,
    update: (DownloadSettings) -> Unit
) {
    var showResolutions by remember { mutableStateOf(false) }
    SettingsSection("Download Plugins") {
        var visibleCount = 0
        if (searchQuery.matchesPluginFilter(
                "MediaFire Direct Resolver",
                "Resolves public MediaFire share links to their CDN URL."
            )
        ) {
            visibleCount++
        PluginToggle(
            "MediaFire Direct Resolver",
            "Resolves public MediaFire share links to their CDN URL.",
            settings.mediaFireResolverEnabled
        ) { update(settings.copy(mediaFireResolverEnabled = it)) }
        }
        if (searchQuery.matchesPluginFilter(
                "Google Drive Direct Resolver",
                "Resolves public file links and handles the large-file confirmation page."
            )
        ) {
            visibleCount++
        PluginToggle(
            "Google Drive Direct Resolver",
            "Resolves public file links and handles the large-file confirmation page.",
            settings.googleDriveResolverEnabled
        ) { update(settings.copy(googleDriveResolverEnabled = it)) }
        }
        if (searchQuery.matchesPluginFilter(
                "GitHub & HuggingFace Accelerator",
                "Uses up to 64 parallel byte-range workers for supported file URLs."
            )
        ) {
            visibleCount++
        PluginToggle(
            "GitHub & HuggingFace Accelerator",
            "Uses up to 64 parallel byte-range workers for supported file URLs.",
            settings.githubHuggingFaceAcceleratorEnabled
        ) { update(settings.copy(githubHuggingFaceAcceleratorEnabled = it)) }
        }
        if (searchQuery.matchesPluginFilter(
                "HLS / DASH Stream Plugin",
                "Enables stream variant selection and the preferred resolution."
            )
        ) {
            visibleCount++
        PluginToggle(
            "HLS / DASH Stream Plugin",
            "Enables stream variant selection and the preferred resolution.",
            settings.hlsDashPluginEnabled
        ) { update(settings.copy(hlsDashPluginEnabled = it)) }
        }
        if (searchQuery.matchesPluginFilter("Preferred resolution")) {
            visibleCount++
        Box {
            GlassButton("Preferred resolution · ${settings.preferredResolution.label}") {
                showResolutions = true
            }
            DropdownMenu(expanded = showResolutions, onDismissRequest = { showResolutions = false }) {
                PreferredResolution.entries.forEach { resolution ->
                    DropdownMenuItem(
                        text = { Text(resolution.label) },
                        onClick = {
                            update(settings.copy(preferredResolution = resolution))
                            showResolutions = false
                        }
                    )
                }
            }
        }
        }
        if (searchQuery.matchesPluginFilter(
                "BitTorrent P2P",
                "Uses distributed peer discovery for magnet and torrent downloads."
            )
        ) {
            visibleCount++
        PluginToggle(
            "BitTorrent P2P",
            "Uses distributed peer discovery for magnet and torrent downloads.",
            settings.torrentP2pPluginEnabled
        ) { update(settings.copy(torrentP2pPluginEnabled = it)) }
        }
        if (searchQuery.matchesPluginFilter("DHT peer discovery", "Distributed hash table")) {
            visibleCount++
        PluginToggle(
            "DHT peer discovery",
            "Find peers through the distributed hash table.",
            settings.torrentDhtEnabled,
            active = settings.torrentP2pPluginEnabled
        ) { update(settings.copy(torrentDhtEnabled = it)) }
        }
        if (searchQuery.matchesPluginFilter("Tracker announcements", "Torrent tracker discovery")) {
            visibleCount++
        PluginToggle(
            "Tracker announcements",
            "Announces torrent downloads to their configured trackers.",
            settings.torrentTrackerAnnouncementsEnabled,
            active = settings.torrentP2pPluginEnabled
        ) { update(settings.copy(torrentTrackerAnnouncementsEnabled = it)) }
        }
        if (searchQuery.matchesPluginFilter(
                "Internet Archive Direct Resolver",
                "Resolves item pages with a single file or an explicit file selection."
            )
        ) {
            visibleCount++
        PluginToggle(
            "Internet Archive Direct Resolver",
            "Resolves item pages with a single file or an explicit ?file= selection.",
            settings.internetArchivePluginEnabled
        ) { update(settings.copy(internetArchivePluginEnabled = it)) }
        }
        if (visibleCount == 0) Text("No download plugins match this search.", color = Color.White.copy(alpha = 0.72f))
    }
}

@Composable
private fun PluginToggle(
    title: String,
    description: String,
    enabled: Boolean,
    active: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    Column(
        Modifier.fillMaxWidth().glassPanel(RoundedCornerShape(14.dp), 0.72f).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = Color.White, modifier = Modifier.weight(1f))
            Text(
                if (!active) "INACTIVE" else if (enabled) "ON" else "OFF",
                color = if (enabled && active) Color(0xFFA5B4FC) else Color.White.copy(alpha = 0.6f),
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(end = 8.dp)
            )
            Switch(
                checked = enabled,
                onCheckedChange = onCheckedChange,
                enabled = active,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = Color(0xFF8B9EFF),
                    uncheckedThumbColor = Color.White.copy(alpha = 0.80f),
                    uncheckedTrackColor = Color.White.copy(alpha = 0.24f)
                )
            )
        }
        Text(description, color = Color.White.copy(alpha = 0.72f), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun SettingsSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().glassPanel().padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Color(0xFFA5B4FC))
            content()
        }
    )
}

@Composable
private fun EngineStatusRow(title: String, status: String) {
    Column(
        Modifier.fillMaxWidth().glassPanel(RoundedCornerShape(14.dp), 0.72f).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(title, color = Color.White)
        Text(status, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.72f))
    }
}

@Composable
private fun SettingsSelector(
    title: String,
    selected: String,
    options: List<String>,
    onSelected: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        GlassButton("$title · $selected") { expanded = true }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option) },
                    onClick = {
                        onSelected(option)
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
private fun PermissionStatusCard(title: String, status: String, action: String, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().glassPanel(RoundedCornerShape(14.dp), 0.72f).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(title, color = Color.White)
        Text(status, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.72f))
        GlassButton(action, onClick)
    }
}

@Composable
private fun SettingsSlider(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    valueText: String,
    onValueChange: (Float) -> Unit
) {
    Column(Modifier.fillMaxWidth()) {
        Text(title, color = Color.White)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Slider(
                value,
                onValueChange,
                valueRange = range,
                steps = steps,
                modifier = Modifier.weight(1f),
                colors = SliderDefaults.colors(
                    thumbColor = Color(0xFFA5B4FC),
                    activeTrackColor = Color(0xFF8B9EFF),
                    inactiveTrackColor = Color.White.copy(alpha = 0.24f),
                    activeTickColor = Color.White,
                    inactiveTickColor = Color.White.copy(alpha = 0.30f)
                )
            )
            Text(valueText, color = Color.White, modifier = Modifier.padding(start = 8.dp))
        }
    }
}

@Composable
private fun SettingsToggle(title: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, color = Color.White, modifier = Modifier.weight(1f))
        Switch(
            checked,
            onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = Color(0xFF8B9EFF),
                uncheckedThumbColor = Color.White.copy(alpha = 0.80f),
                uncheckedTrackColor = Color.White.copy(alpha = 0.24f)
            )
        )
    }
}

@Composable
private fun SearchScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var apiKey by remember { mutableStateOf("") }
    var searchType by remember { mutableStateOf("Torrents") }
    var searching by remember { mutableStateOf(false) }
    var torrents by remember { mutableStateOf(emptyList<com.lumisera.downloader.nativecore.TorrentSearchResult>()) }
    var subtitles by remember { mutableStateOf(emptyList<com.lumisera.downloader.nativecore.SubtitleSearchResult>()) }

    fun search() {
        if (query.isBlank()) {
            Toast.makeText(context, "Enter a search term", Toast.LENGTH_LONG).show()
            return
        }
        if (searchType == "Subtitles" && apiKey.isBlank()) {
            Toast.makeText(context, "Enter an OpenSubtitles API key", Toast.LENGTH_LONG).show()
            return
        }
        val submittedQuery = query.trim()
        val submittedApiKey = apiKey
        val submittedType = searchType
        scope.launch {
            searching = true
            try {
                if (submittedType == "Torrents") {
                    torrents = withContext(Dispatchers.IO) {
                        searchArchiveTorrents(submittedQuery, 10u)
                    }
                } else {
                    subtitles = withContext(Dispatchers.IO) {
                        searchSubtitles(submittedQuery, submittedApiKey)
                    }
                }
            } catch (error: Exception) {
                Toast.makeText(context, error.message ?: "Search failed", Toast.LENGTH_LONG).show()
            } finally {
                searching = false
            }
        }
    }

    Column(
        modifier.fillMaxSize().statusBarsPadding().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Search", style = MaterialTheme.typography.headlineMedium, color = Color.White)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassButton(if (searchType == "Torrents") "✓ Public torrents" else "Public torrents") {
                searchType = "Torrents"
            }
            GlassButton(if (searchType == "Subtitles") "✓ Subtitles" else "Subtitles") {
                searchType = "Subtitles"
            }
        }
        GlassTextField(value = query, onValueChange = { query = it }, label = "Title or search terms")
        if (searchType == "Subtitles") {
            GlassTextField(
                value = apiKey,
                onValueChange = { apiKey = it },
                label = "OpenSubtitles API key (memory only)"
            )
        }
        GlassButton(if (searching) "Searching…" else "Search") {
            if (!searching) search()
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (searchType == "Torrents") {
                items(torrents, key = TorrentSearchResult::magnetUri) { result ->
                    Column(
                        Modifier.fillMaxWidth().glassPanel().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(result.title, style = MaterialTheme.typography.titleMedium, color = Color.White)
                        Text(
                            "Internet Archive · ${result.sizeBytes?.let(::formatBytes) ?: "Size unavailable"} · " +
                                if (result.seeders == null) "Live seed counts unavailable" else
                                    "${result.seeders} seeders · ${result.leechers ?: 0u} leechers",
                            color = Color.White.copy(alpha = 0.78f)
                        )
                        GlassButton("Download torrent") {
                            try {
                                DownloadService.enqueue(context, result.magnetUri, title = result.title)
                            } catch (error: IllegalArgumentException) {
                                Toast.makeText(context, error.message ?: "Unable to start torrent", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                }
            } else {
                items(subtitles, key = SubtitleSearchResult::downloadUrl) { result ->
                    Column(
                        Modifier.fillMaxWidth().glassPanel().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(result.title, style = MaterialTheme.typography.titleMedium, color = Color.White)
                        Text(
                            "${result.language} · ${result.release} · ${result.fileName}",
                            color = Color.White.copy(alpha = 0.78f)
                        )
                        GlassButton("Download subtitle") {
                            try {
                                DownloadService.enqueue(
                                    context,
                                    result.downloadUrl,
                                    title = result.fileName
                                )
                            } catch (error: IllegalArgumentException) {
                                Toast.makeText(context, error.message ?: "Unable to start subtitle download", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatBytes(size: ULong): String {
    val units = listOf("B", "KB", "MB", "GB", "TB")
    var amount = size.toDouble()
    var unit = 0
    while (amount >= 1024 && unit < units.lastIndex) {
        amount /= 1024
        unit++
    }
    return "%.1f %s".format(amount, units[unit])
}

internal fun preferredResolutionRank(label: String, preferred: PreferredResolution): Int {
    val height = Regex("(\\d{3,4})p", RegexOption.IGNORE_CASE)
        .find(label)
        ?.groupValues
        ?.getOrNull(1)
        ?.toIntOrNull()
        ?: return 0
    val target = preferred.height ?: return height
    return if (height <= target) height else -height
}

@Composable
private fun GlassButton(label: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        colors = ButtonDefaults.buttonColors(
            containerColor = Color(0xFF8B9EFF).copy(alpha = 0.22f),
            contentColor = Color.White
        ),
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            Brush.verticalGradient(
                listOf(Color.White.copy(alpha = 0.35f), Color.White.copy(alpha = 0.08f))
            )
        )
    ) {
        Text(label)
    }
}
