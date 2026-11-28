package com.lumisera.downloader
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties


import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.app.DownloadManager
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.content.ClipboardManager
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import android.provider.Browser
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.Settings as AndroidSettings
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebStorage
import android.webkit.URLUtil
import android.widget.Toast
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.FindInPage
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Tab
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Button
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
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.compose.animation.core.spring
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import androidx.core.content.ContextCompat
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.lifecycleScope
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.net.URI
import java.text.DateFormat
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject
import com.lumisera.downloader.nativecore.getDownloadProgress
import com.lumisera.downloader.nativecore.probeDownloadMetadata
import com.lumisera.downloader.nativecore.listDashVariants
import com.lumisera.downloader.nativecore.listHlsVariants
import com.lumisera.downloader.nativecore.searchArchiveTorrents
import com.lumisera.downloader.nativecore.searchSubtitles
import com.lumisera.downloader.nativecore.warmUpEngine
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
        lifecycleScope.launch(Dispatchers.IO) {
            HostBlocklist.initialize(applicationContext)
            warmUpEngine()
        }
        UBlockFilterUpdateScheduler.schedule(applicationContext)
        receiveExternalIntent(intent)

        setContent {
            LumiseraTheme {
                Box(Modifier.fillMaxSize()) {
                    Image(
                        painter = painterResource(R.drawable.app_bg),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.06f)))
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
    val title: String? = null,
    val dashRepresentationId: String? = null,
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

internal fun clipboardDownloadLink(text: String?): String? {
    val candidate = text?.let(::extractSharedDownloadUrl) ?: return null
    val parsed = runCatching { URI(candidate) }.getOrNull() ?: return null
    return when (parsed.scheme?.lowercase()) {
        "http", "https" -> candidate.takeIf { !parsed.host.isNullOrBlank() }
        "magnet" -> candidate.takeIf {
            candidate.startsWith("magnet:?", ignoreCase = true) &&
                candidate.substringAfter("magnet:?", missingDelimiterValue = "").isNotBlank()
        }
        else -> null
    }
}

private fun readClipboardDownloadLink(context: Context): String? {
    val clipboard = context.getSystemService(ClipboardManager::class.java)
    val text = clipboard?.primaryClip?.takeIf { it.itemCount > 0 }
        ?.getItemAt(0)?.coerceToText(context)?.toString()
    return clipboardDownloadLink(text)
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
    var mediaDownloadRequest by remember { mutableStateOf<ExternalDownloadRequest?>(null) }
    var indicatorPulse by remember { mutableStateOf(false) }
    var externalMessage by remember { mutableStateOf<String?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(selected) {
        indicatorPulse = true
        kotlinx.coroutines.delay(100)
        indicatorPulse = false
    }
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
            Box(
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, bottom = 10.dp)
                    .height(76.dp)
                    .shadow(10.dp, RoundedCornerShape(28.dp))
                    .clip(RoundedCornerShape(28.dp))
                    .background(Color.White.copy(alpha = 0.92f))
                    .border(
                        androidx.compose.foundation.BorderStroke(
                            1.2.dp,
                            Color.White.copy(alpha = 0.98f)
                        ),
                        RoundedCornerShape(28.dp)
                    )
            ) {
                BoxWithConstraints(Modifier.matchParentSize()) {
                    val itemWidth = maxWidth / 4
                    val indicatorOffset by animateDpAsState(
                        targetValue = itemWidth * selected + if (indicatorPulse) 2.dp else 4.dp,
                        animationSpec = spring(dampingRatio = 0.68f, stiffness = 340f),
                        label = "navigationIndicatorOffset"
                    )
                    val indicatorWidth by animateDpAsState(
                        targetValue = itemWidth - 8.dp + if (indicatorPulse) 4.dp else 0.dp,
                        animationSpec = spring(dampingRatio = 0.68f, stiffness = 340f),
                        label = "navigationIndicatorWidth"
                    )
                    val indicatorScale by animateFloatAsState(
                        targetValue = if (indicatorPulse) 1.06f else 1f,
                        animationSpec = spring(dampingRatio = 0.68f, stiffness = 340f),
                        label = "navigationIndicatorScale"
                    )
                    Box(
                        Modifier
                            .offset(x = indicatorOffset, y = 12.dp)
                            .width(indicatorWidth)
                            .height(32.dp)
                            .graphicsLayer {
                                scaleX = indicatorScale
                                scaleY = indicatorScale
                            }
                            .background(AccentBright.copy(alpha = 0.18f), CircleShape)
                    )
                }
                NavigationBar(
                    modifier = Modifier.fillMaxSize(),
                    containerColor = Color.Transparent,
                    contentColor = InkPrimary,
                    tonalElevation = 0.dp
                ) {
                    listOf("Downloads", "Browser", "Search", "Settings").forEachIndexed { index, label ->
                        NavigationBarItem(
                            modifier = Modifier.liquidPress(),
                            selected = selected == index,
                            onClick = { selected = index },
                            icon = {
                                BadgedBox(
                                    badge = {
                                        if (index == 0 && activeDownloadCount > 0) {
                                            Badge(
                                                containerColor = AccentBright,
                                                contentColor = InkPrimary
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
                                selectedIconColor = Accent,
                                selectedTextColor = Accent,
                                unselectedIconColor = InkSecondary.copy(alpha = 0.72f),
                                unselectedTextColor = InkSecondary.copy(alpha = 0.72f),
                                indicatorColor = Color.Transparent
                            )
                        )
                    }
                }
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            AnimatedContent(
                targetState = selected,
                transitionSpec = {
                    val direction = if (targetState > initialState) -1 else 1
                    val transitionSpring = spring<androidx.compose.ui.unit.IntOffset>(
                        dampingRatio = 0.82f,
                        stiffness = 360f
                    )
                    (
                        slideInHorizontally(
                            animationSpec = transitionSpring,
                            initialOffsetX = { it * direction / 8 }
                        ) + fadeIn(animationSpec = spring(dampingRatio = 0.82f, stiffness = 360f)) +
                            scaleIn(
                                initialScale = 0.98f,
                                animationSpec = spring(dampingRatio = 0.82f, stiffness = 360f)
                            )
                    ) togetherWith (
                        slideOutHorizontally(
                            animationSpec = transitionSpring,
                            targetOffsetX = { -it * direction / 8 }
                        ) + fadeOut(animationSpec = spring(dampingRatio = 0.82f, stiffness = 360f)) +
                            scaleOut(
                                targetScale = 0.98f,
                                animationSpec = spring(dampingRatio = 0.82f, stiffness = 360f)
                            )
                    )
                },
                label = "mainTabTransition"
            ) { tab ->
                when (tab) {
                    0 -> DownloadsScreen(
                        mediaDownloadRequest ?: incomingDownload,
                        onIncomingHandled = {
                            mediaDownloadRequest = null
                            onIncomingHandled()
                        },
                        onOpenBrowser = { selected = 1 }
                    )
                    1 -> BrowserScreen(
                        browserSession,
                        onDownloadRequested = { request ->
                            mediaDownloadRequest = request
                            selected = 0
                        }
                    )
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
}

@Composable
private fun DownloadsScreen(
    incomingDownload: ExternalDownloadRequest?,
    onIncomingHandled: () -> Unit,
    onOpenBrowser: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var url by remember { mutableStateOf("") }
    var pendingTorrentUri by remember { mutableStateOf<Uri?>(null) }
    var requestHeaders by remember { mutableStateOf<ExternalDownloadRequest?>(null) }
    var settings by remember { mutableStateOf(DownloadSettingsStore.read(context)) }
    var threadCount by remember { mutableFloatStateOf(settings.defaultThreads.toFloat()) }
    var wifiOnly by remember { mutableStateOf(settings.wifiOnly) }
    var saveAs by remember { mutableStateOf("") }
    var selectedCategoryId by remember { mutableStateOf<String?>(null) }
    var dialogBasePath by remember { mutableStateOf(settings.saveDirectory) }
    var downloadProbe by remember { mutableStateOf<DownloadProbe?>(null) }
    var probeLoading by remember { mutableStateOf(false) }
    var headersExpanded by remember { mutableStateOf(false) }
    var refererText by remember { mutableStateOf("") }
    var userAgentText by remember { mutableStateOf("") }
    var cookieText by remember { mutableStateOf("") }
    var records by remember { mutableStateOf(DownloadHistory.all(context)) }
    var category by remember { mutableStateOf("All") }
    var showAddDialog by remember { mutableStateOf(false) }
    var liveSpeed by remember { mutableStateOf("0") }
    var clipboardLink by remember { mutableStateOf(readClipboardDownloadLink(context)) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(incomingDownload?.requestId) {
        incomingDownload?.let { request ->
            url = request.url ?: request.torrentUri?.toString().orEmpty()
            pendingTorrentUri = request.torrentUri
            requestHeaders = request
            saveAs = request.title.orEmpty()
            selectedCategoryId = null
            dialogBasePath = settings.saveDirectory
            wifiOnly = settings.wifiOnly
            refererText = request.referer.orEmpty()
            userAgentText = request.userAgent.orEmpty()
            cookieText = request.cookie.orEmpty()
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
    val categoryFolderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            val documentId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull()
            dialogBasePath = documentId?.let(::downloadPathForDocumentId) ?: dialogBasePath
        }
    }
    fun downloadClipboardLink() {
        val link = clipboardLink ?: return
        url = link
        saveAs = ""
        selectedCategoryId = null
        requestHeaders = null
        refererText = ""
        userAgentText = ""
        cookieText = ""
        refererText = ""
        userAgentText = ""
        cookieText = ""
        dialogBasePath = settings.saveDirectory
        wifiOnly = settings.wifiOnly
        showAddDialog = true
        clipboardLink = null
    }
    LaunchedEffect(url, showAddDialog) {
        if (showAddDialog && url.startsWith("http", ignoreCase = true)) {
            probeLoading = true
            downloadProbe = null
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    probeDownloadMetadata(
                        url,
                        userAgentText.ifBlank { null },
                        refererText.ifBlank { null },
                        cookieText.ifBlank { null }
                    )
                }
            }.getOrNull()
            downloadProbe = result?.let {
                DownloadProbe(it.fileName, it.sizeBytes, it.supportsResume)
            }
            if (saveAs.isBlank()) saveAs = result?.fileName ?: DownloadSettingsStore.fileNameFromUrl(url).orEmpty()
            probeLoading = false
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
            liveSpeed = formatTransferSpeed(speed)
            kotlinx.coroutines.delay(1_000)
        }
    }
    val categoryOrder = listOf("video", "audio", "archives", "programs", "documents", "images", "subtitles", "other")
    val orderedRules = categoryOrder.mapNotNull { id -> settings.categoryRules.firstOrNull { it.id == id } } +
        settings.categoryRules.filter { rule -> rule.id !in categoryOrder }
    val categories = listOf("All" to "All") + orderedRules.map { it.id to it.name } +
        listOf("Torrents" to "Torrents", "Active" to "Active", "Completed" to "Completed")
    val visibleRecords = records.filter { record ->
        when (category) {
            "Active" -> record.state == "Downloading" || record.state == "Queued" || record.state == "Paused"
            "Completed" -> record.state == "Completed"
            "Torrents" -> record.url.startsWith("magnet:", true) ||
                record.url.substringBefore('?').endsWith(".torrent", true)
            "All" -> true
            else -> categoryForFileName(record.title, settings.categoryRules)?.id == category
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
                    color = InkPrimary,
                    modifier = Modifier.weight(1f)
                )
                val completedCount = records.count { it.state == "Completed" }
                if (completedCount > 0) {
                    TextButton(modifier = Modifier.liquidPress(), onClick = {
                        records.filter { it.state == "Completed" }
                            .forEach { DownloadHistory.remove(context, it.id) }
                        records = DownloadHistory.all(context)
                    }) {
                        Text("Clear Completed", color = Accent)
                    }
                }
                Text(
                    "↓ $liveSpeed",
                    color = Accent,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.glassPanel(CircleShape).padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
            if (clipboardLink != null) {
                GlassButton("Paste & Download from Clipboard", ::downloadClipboardLink)
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(categories) { (id, label) ->
                    FilterChip(
                        modifier = Modifier.liquidPress(),
                        selected = category == id,
                        onClick = { category = id },
                        label = { Text(label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Accent.copy(alpha = 0.25f),
                            selectedLabelColor = InkPrimary,
                            labelColor = InkPrimary.copy(alpha = 0.80f)
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = category == id,
                            borderColor = InkPrimary.copy(alpha = 0.18f),
                            selectedBorderColor = Accent.copy(alpha = 0.60f)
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
                if (visibleRecords.isEmpty()) {
                    item {
                        Box(Modifier.fillParentMaxSize(), contentAlignment = Alignment.Center) {
                            Column(
                                Modifier.fillMaxWidth().padding(vertical = 32.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Download,
                                    contentDescription = null,
                                    tint = Accent,
                                    modifier = Modifier.size(52.dp)
                                )
                                Text(
                                    if (records.isEmpty()) "Ready for your first download" else "No downloads in this view",
                                    color = InkPrimary,
                                    style = MaterialTheme.typography.titleMedium
                                )
                                if (records.isEmpty()) {
                                    GlassButton("Paste Link") {
                                        clipboardLink = readClipboardDownloadLink(context)
                                        url = clipboardLink.orEmpty()
                                        showAddDialog = true
                                    }
                                    GlassButton("Open Browser", onOpenBrowser)
                                    GlassButton("Pick .torrent") {
                                        torrentPicker.launch("application/x-bittorrent")
                                    }
                                }
                            }
                        }
                    }
                } else items(visibleRecords, key = DownloadRecord::id) { record ->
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
                clipboardLink = readClipboardDownloadLink(context)
                url = clipboardLink.orEmpty()
                pendingTorrentUri = null
                requestHeaders = null
                showAddDialog = true
            },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = 16.dp)
                .liquidPress(),
            containerColor = Accent,
            contentColor = InkPrimary
        ) {
            Icon(Icons.Rounded.Add, contentDescription = "Add download")
        }
    }

    FluidVisibility(showAddDialog, "addDownloadDialog") {
        val automaticCategory = if (settings.enableCategories) {
            categoryForFileName(saveAs, settings.categoryRules)
        } else null
        val destinationCategory = selectedCategoryId?.let { id ->
            settings.categoryRules.firstOrNull { it.id == id }
        } ?: automaticCategory
        val dialogCategoryOrder = listOf("programs", "video", "audio", "archives", "documents", "images")
        val destinationPath = listOf(dialogBasePath, destinationCategory?.subfolder)
            .filterNotNull().filter(String::isNotBlank).joinToString("/")
        val freeBytes = runCatching {
            StatFs(Environment.getExternalStorageDirectory().path).availableBytes
        }.getOrNull()
        val extension = saveAs.substringAfterLast('.', "").takeIf(String::isNotBlank)?.uppercase()

        fun dismissDialog() {
            showAddDialog = false
            pendingTorrentUri = null
            requestHeaders = null
        }

        fun enqueueFromDialog(startPaused: Boolean) {
            try {
                val torrentUri = pendingTorrentUri
                if (torrentUri != null) {
                    scope.launch {
                        try {
                            val torrent = withContext(Dispatchers.IO) { cacheTorrent(context, torrentUri) }
                            DownloadService.enqueueTorrent(context, torrent.absolutePath)
                            records = DownloadHistory.all(context)
                            dismissDialog()
                        } catch (error: Exception) {
                            Toast.makeText(context, error.message ?: "Unable to add torrent", Toast.LENGTH_LONG).show()
                        }
                    }
                } else {
                    DownloadService.enqueue(
                        context,
                        url.trim(),
                        userAgent = userAgentText.ifBlank { null },
                        threads = threadCount.toInt(),
                        referer = refererText.ifBlank { null },
                        cookie = cookieText.ifBlank { null },
                        title = saveAs.trim().ifBlank { null },
                        dashRepresentationId = requestHeaders?.dashRepresentationId,
                        categoryId = selectedCategoryId,
                        startPaused = startPaused,
                        wifiOnly = wifiOnly
                    )
                    records = DownloadHistory.all(context)
                    dismissDialog()
                }
            } catch (error: IllegalArgumentException) {
                Toast.makeText(context, error.message ?: "Invalid URL", Toast.LENGTH_LONG).show()
            }
        }

        Dialog(
            onDismissRequest = ::dismissDialog,
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Column(
                Modifier
                    .fillMaxWidth(0.92f)
                    .widthIn(max = 440.dp)
                    .heightIn(max = 760.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .background(GlassSurface)
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (pendingTorrentUri != null) "Add torrent" else "Download File",
                        style = MaterialTheme.typography.titleLarge,
                        color = InkPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    if (extension != null) {
                        Text(
                            extension,
                            modifier = Modifier.glassPanel(CircleShape)
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            color = Accent,
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedTextField(
                        value = saveAs,
                        onValueChange = { saveAs = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Save as") },
                        singleLine = true
                    )
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Size: ${
                                if (probeLoading) "Calculating..."
                                else downloadProbe?.sizeBytes?.let(::formatExactBytes) ?: "Unavailable"
                            }",
                            color = InkPrimary,
                            style = MaterialTheme.typography.bodySmall
                        )
                        val resume = downloadProbe?.supportsResume
                        Text(
                            "Resume: ${if (resume == true) "Yes" else if (resume == false) "No" else "Unknown"}",
                            modifier = Modifier.glassPanel(CircleShape)
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            color = if (resume == true) Color(0xFF047857) else Color(0xFFB45309),
                            style = MaterialTheme.typography.labelMedium
                        )
                        Text(
                            "${freeBytes?.let(::formatExactBytes) ?: "Storage unavailable"} free",
                            color = InkSecondary,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = url,
                            onValueChange = {
                                url = it
                                pendingTorrentUri = null
                                requestHeaders = null
                            },
                            modifier = Modifier.weight(1f),
                            placeholder = { Text("URL", maxLines = 1) },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodySmall
                        )
                        IconButton(
                            onClick = {
                                context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(
                                    ClipData.newPlainText("Download URL", url)
                                )
                            },
                            enabled = url.isNotBlank()
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy URL")
                        }
                        IconButton(
                            onClick = {
                                context.startActivity(
                                    Intent.createChooser(
                                        Intent(Intent.ACTION_SEND).setType("text/plain")
                                            .putExtra(Intent.EXTRA_TEXT, url),
                                        "Share download URL"
                                    )
                                )
                            },
                            enabled = url.isNotBlank()
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = "Share URL")
                        }
                        IconButton(onClick = {
                            val clipboard = context.getSystemService(ClipboardManager::class.java)
                            url = clipboard?.primaryClip?.takeIf { it.itemCount > 0 }
                                ?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                            pendingTorrentUri = null
                            requestHeaders = null
                            refererText = ""
                            userAgentText = ""
                            cookieText = ""
                        }) {
                            Icon(Icons.Rounded.ContentPaste, contentDescription = "Paste URL")
                        }
                    }
                    TextButton(
                        onClick = {
                            dismissDialog()
                            torrentPicker.launch("application/x-bittorrent")
                        }
                    ) { Text("Choose torrent file", maxLines = 1) }
                    TextButton(onClick = { headersExpanded = !headersExpanded }) {
                        Text(if (headersExpanded) "Hide Referrer / Headers" else "Referrer / Headers")
                        Icon(Icons.Rounded.ExpandMore, contentDescription = null)
                    }
                    if (headersExpanded) {
                        OutlinedTextField(
                            refererText, { refererText = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Referrer") }, singleLine = true
                        )
                        OutlinedTextField(
                            userAgentText, { userAgentText = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("User-Agent") }, singleLine = true
                        )
                        OutlinedTextField(
                            cookieText, { cookieText = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Cookie") }, singleLine = true
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Folder, contentDescription = null, tint = Accent)
                        Text("Destination", color = InkPrimary, modifier = Modifier.weight(1f))
                        IconButton(onClick = {
                            categoryFolderPicker.launch(
                                DocumentsContract.buildTreeDocumentUri(
                                    "com.android.externalstorage.documents", "primary:Download"
                                )
                            )
                        }) { Icon(Icons.Rounded.FolderOpen, contentDescription = "Choose download folder") }
                    }
                    Text(
                        "/storage/emulated/0/$destinationPath",
                        modifier = Modifier.fillMaxWidth().glassPanel(RoundedCornerShape(14.dp))
                            .padding(12.dp),
                        color = Accent,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item {
                            FilterChip(
                                selected = selectedCategoryId == null,
                                onClick = { selectedCategoryId = null },
                                label = { Text("Auto", maxLines = 1) }
                            )
                        }
                        items(dialogCategoryOrder.mapNotNull { id ->
                            settings.categoryRules.firstOrNull { it.id == id }
                        }) { rule ->
                            FilterChip(
                                selected = selectedCategoryId == rule.id ||
                                    (selectedCategoryId == null && automaticCategory?.id == rule.id),
                                onClick = { selectedCategoryId = rule.id },
                                label = { Text(rule.name, maxLines = 1) }
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Wi-Fi only", color = InkPrimary, modifier = Modifier.weight(1f))
                        Switch(checked = wifiOnly, onCheckedChange = { wifiOnly = it })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Connections", color = InkPrimary)
                        Slider(
                            value = threadCount,
                            onValueChange = { threadCount = it },
                            valueRange = 1f..64f,
                            steps = 62,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            threadCount.toInt().toString(),
                            color = Accent,
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        modifier = Modifier.height(44.dp),
                        onClick = ::dismissDialog
                    ) { Text("Cancel", maxLines = 1) }
                    OutlinedButton(
                        modifier = Modifier.weight(1f).height(44.dp),
                        onClick = { enqueueFromDialog(true) },
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(
                            horizontal = 8.dp,
                            vertical = 0.dp
                        )
                    ) { Text("Queue", maxLines = 1) }
                    Button(
                        modifier = Modifier.widthIn(min = 104.dp).height(44.dp),
                        onClick = { enqueueFromDialog(false) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AccentBright,
                            contentColor = Color.White
                        )
                    ) {
                        Text("Start", maxLines = 1, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                    }
                }
            }
        }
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
        Text(record.title, style = MaterialTheme.typography.titleMedium, color = InkPrimary)
        Text(record.state, color = InkPrimary.copy(alpha = 0.84f))
        if (nativeProgress != null) {
            LinearProgressIndicator(
                progress = { (nativeProgress!!.percent / 100.0).toFloat().coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
                color = Accent,
                trackColor = InkPrimary.copy(alpha = 0.18f)
            )
            val stats = nativeProgress!!
            val isHttp = record.url.startsWith("http://", true) ||
                record.url.startsWith("https://", true)
            val totalBytes = stats.totalBytes?.takeIf { it > 0uL }
            val remainingBytes = totalBytes?.minus(stats.downloadedBytes.coerceAtMost(totalBytes))
            val eta = remainingBytes?.takeIf { stats.downloadSpeedBytesPerSecond > 0uL }
                ?.let { formatTimeRemaining(it, stats.downloadSpeedBytesPerSecond) }
            Text(
                if (isHttp) {
                    buildString {
                        append(stats.percent.toInt()).append("% · ")
                        if (totalBytes != null) {
                            append(formatBytes(stats.downloadedBytes)).append(" / ")
                                .append(formatBytes(totalBytes)).append(" · ")
                        }
                        append(formatTransferSpeed(stats.downloadSpeedBytesPerSecond))
                        if (eta != null) append(" · ").append(eta)
                    }
                } else {
                    "${stats.percent.toInt()}% · ↓ ${formatTransferSpeed(stats.downloadSpeedBytesPerSecond)} · " +
                        "↑ ${formatTransferSpeed(stats.uploadSpeedBytesPerSecond)} · ${stats.peerCount} peers"
                },
                style = MaterialTheme.typography.bodySmall,
                color = InkPrimary.copy(alpha = 0.82f)
            )
        }
        if (record.error != null) Text(record.error, color = Color(0xFFB91C1C))
        Text(record.url, style = MaterialTheme.typography.bodySmall, maxLines = 2, color = InkPrimary.copy(alpha = 0.70f))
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
private fun BrowserScreen(
    session: BrowserSession,
    onDownloadRequested: (ExternalDownloadRequest) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val tabs = session.tabs
    val nextTabId by session.nextTabId
    var selectedTabId by session.selectedTabId
    var showTabSheet by remember { mutableStateOf(false) }
    var showBookmarks by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    var showMediaSheet by remember { mutableStateOf(false) }
    var showFind by remember { mutableStateOf(false) }
    var showShieldDialog by remember { mutableStateOf(false) }
    var addressBarFocused by remember { mutableStateOf(false) }
    var findText by remember { mutableStateOf("") }
    var adBlockEnabled by remember {
        mutableStateOf(DownloadSettingsStore.read(context).adBlockEnabled)
    }
    var filterCount by remember { mutableIntStateOf(HostBlocklist.size()) }
    var updatingFilters by remember { mutableStateOf(false) }
    var mediaQualities by remember { mutableStateOf<Map<String, List<DownloadQuality>>>(emptyMap()) }
    var loadingQualityUrl by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val activeTab = tabs.firstOrNull { it.id == selectedTabId } ?: tabs.first()

    fun updateTabLocation(tab: BrowserTab, url: String?, title: String? = null) {
        url?.takeIf(String::isNotBlank)?.let {
            tab.url = it
            if (selectedTabId == tab.id && !addressBarFocused) tab.address = it
        }
        title?.takeIf(String::isNotBlank)?.let { tab.title = it }
    }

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
        activeTab.url = target
        activeTab.address = target
        activeTab.detectedMedia.clear()
        activeTab.blockedCount = 0
        mediaQualities = emptyMap()
        activeTab.webView?.loadUrl(target)
    }

    fun setAdBlockEnabled(enabled: Boolean) {
        val settings = DownloadSettingsStore.read(context).copy(adBlockEnabled = enabled)
        DownloadSettingsStore.write(context, settings)
        adBlockEnabled = enabled
        tabs.forEach { it.webView?.reload() }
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

    fun requestMediaDownload(media: DetectedMedia, url: String = media.url, dashId: String? = null) {
        onDownloadRequested(
            ExternalDownloadRequest(
                url = url,
                userAgent = media.userAgent,
                referer = media.referer,
                // Pass the browser cookie captured at sniff time (falls back to same-origin cookie).
                cookie = media.cookie ?: sameOriginCookie(url, media.referer),
                title = ensureProperExtension(
                    Uri.parse(url).lastPathSegment ?: GrabberSniffer.fileNameFor(url, media.mimeType),
                    media.mimeType,
                    url
                ),
                dashRepresentationId = dashId,
                requestId = System.nanoTime()
            )
        )
        activeTab.detectedMedia.remove(media)
        mediaQualities = mediaQualities - media.url
        if (activeTab.detectedMedia.isEmpty()) showMediaSheet = false
    }

    fun enqueueQuality(media: DetectedMedia, quality: DownloadQuality) {
        try {
            requestMediaDownload(media, quality.url, quality.dashRepresentationId)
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
                modifier = Modifier.weight(1f).onFocusChanged { state ->
                    addressBarFocused = state.isFocused
                    if (!state.isFocused) activeTab.address = activeTab.url
                },
                label = { Text("Search or enter address") },
                singleLine = true,
                shape = RoundedCornerShape(20.dp),
                colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                    focusedTextColor = InkPrimary,
                    unfocusedTextColor = InkPrimary,
                    focusedLabelColor = AccentBright,
                    unfocusedLabelColor = InkPrimary.copy(alpha = 0.72f),
                    focusedBorderColor = Accent,
                    unfocusedBorderColor = InkPrimary.copy(alpha = 0.30f),
                    focusedContainerColor = GlassSurface.copy(alpha = 0.72f),
                    unfocusedContainerColor = GlassSurface.copy(alpha = 0.62f),
                    cursorColor = AccentBright
                )
            )
            IconButton(
                modifier = Modifier.liquidPress(),
                onClick = { navigate(activeTab.address) }
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowForward, "Go", tint = InkPrimary)
            }
        }
        if (activeTab.progress < 100) {
            androidx.compose.material3.LinearProgressIndicator(
                progress = { activeTab.progress / 100f },
                modifier = Modifier.fillMaxWidth().height(2.dp),
                color = Accent,
                trackColor = InkPrimary.copy(alpha = 0.18f)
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
                    activeTab.url = session.homepageUrl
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
                if (activeTab.detectedMedia.isNotEmpty()) {
                    BadgedBox(
                        badge = {
                            Badge(
                                containerColor = AccentBright,
                                contentColor = Color.White
                            ) { Text(activeTab.detectedMedia.size.toString()) }
                        }
                    ) {
                        IconButton(
                            modifier = Modifier.liquidPress(),
                            onClick = { showMediaSheet = true }
                        ) {
                            Icon(Icons.Rounded.Download, "Media Grabber", tint = Accent)
                        }
                    }
                }
            }
            item {
                BadgedBox(
                    badge = {
                        if (activeTab.blockedCount > 0) {
                            Badge(containerColor = Accent, contentColor = Color.White) {
                                Text(activeTab.blockedCount.toString())
                            }
                        }
                    }
                ) {
                    IconButton(
                        modifier = Modifier.liquidPress(),
                        onClick = { showShieldDialog = true }
                    ) {
                        Icon(
                            Icons.Rounded.Security,
                            contentDescription = "uBlock Shield",
                            tint = if (adBlockEnabled) Accent else InkSecondary
                        )
                    }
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
                IconButton(
                    modifier = Modifier.liquidPress(),
                    onClick = { activeTab.webView?.findNext(true) }
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowForward, "Next match", tint = InkPrimary)
                }
                IconButton(modifier = Modifier.liquidPress(), onClick = {
                    activeTab.webView?.clearMatches()
                    showFind = false
                }) {
                    Icon(Icons.Rounded.Close, "Close find", tint = InkPrimary)
                }
            }
        }
        Box(
            Modifier.weight(1f).fillMaxWidth()
                .background(
                    if (activeTab.forceDark) Color(0xFF0F172A) else Color.White,
                    RoundedCornerShape(20.dp)
                )
                .clip(RoundedCornerShape(20.dp))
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
                            setBackgroundColor(
                                if (tab.forceDark) AndroidColor.rgb(15, 23, 42) else AndroidColor.WHITE
                            )
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            settings.safeBrowsingEnabled = true
                            settings.setSupportMultipleWindows(true)
                            settings.javaScriptCanOpenWindowsAutomatically = false
                            tab.defaultUserAgent = settings.userAgentString
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                            addJavascriptInterface(
                                LumiseraGrabberBridge(
                                    onMediaFound = { target, mimeType ->
                                        if (MediaSniffer.isMedia(target, mimeType)) {
                                            (context as? ComponentActivity)?.runOnUiThread {
                                                tab.addMedia(
                                                    target,
                                                    tab.webView?.settings?.userAgentString ?: tab.defaultUserAgent,
                                                    tab.webView?.url ?: tab.url,
                                                    mimeType
                                                )
                                            }
                                        }
                                    },
                                    onCosmeticBlocks = { count ->
                                        (context as? ComponentActivity)?.runOnUiThread {
                                            tab.blockedCount += count.coerceIn(0, 10_000)
                                        }
                                    }
                                ),
                                "LumiseraGrabber"
                            )
                            addJavascriptInterface(
                                LumiseraBlobBridge(
                                    context = context,
                                    onError = { message ->
                                        (context as? ComponentActivity)?.runOnUiThread {
                                            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                                        }
                                    }
                                ),
                                "LumiseraBlobBridge"
                            )
                            webChromeClient = object : WebChromeClient() {
                                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                    tab.progress = newProgress
                                }

                                override fun onReceivedTitle(view: WebView?, title: String?) {
                                    updateTabLocation(tab, view?.url, title)
                                }

                                override fun onCreateWindow(
                                    view: WebView?,
                                    isDialog: Boolean,
                                    isUserGesture: Boolean,
                                    resultMsg: android.os.Message?
                                ): Boolean {
                                    // Allow pop-up windows to be created, but route any download that
                                    // starts inside them (target="_blank" file links, etc.) through
                                    // Lumisera's download confirmation dialog instead of opening a
                                    // blank tab or failing silently.
                                    val popup = WebView(view?.context ?: context).apply {
                                        settings.apply {
                                            javaScriptEnabled = true
                                            domStorageEnabled = true
                                            setSupportMultipleWindows(true)
                                            javaScriptCanOpenWindowsAutomatically = false
                                        }
                                        setDownloadListener(DownloadListener { target, userAgent, contentDisposition, mimeType, _ ->
                                            val fileName = URLUtil.guessFileName(target, contentDisposition, mimeType)
                                            onDownloadRequested(
                                                ExternalDownloadRequest(
                                                    url = target,
                                                    userAgent = userAgent,
                                                    referer = view?.url,
                                                    cookie = CookieManager.getInstance()
                                                        .getCookie(target)
                                                        .takeIf(String::isNotBlank),
                                                    title = ensureProperExtension(fileName, mimeType, target),
                                                    requestId = System.nanoTime()
                                                )
                                            )
                                        })
                                    }
                                    (resultMsg?.obj as? WebView.WebViewTransport)?.let { it.webView = popup }
                                    resultMsg?.sendToTarget()
                                    return true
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
                                            tab.blockedCount++
                                        }
                                        return WebResourceResponse(
                                            "text/plain",
                                            "utf-8",
                                            ByteArrayInputStream(ByteArray(0))
                                        )
                                    }
                                    val userAgent = request.requestHeaders["User-Agent"] ?: tab.defaultUserAgent
                                    val referer = request.requestHeaders["Referer"] ?: tab.url
                                    val cookie = CookieManager.getInstance()
                                        .getCookie(target)
                                        .takeIf(String::isNotBlank)
                                    val mimeType = mimeTypeFor(target)
                                    if (GrabberSniffer.isDownloadable(target, mimeType)) {
                                        val kind = GrabberSniffer.kindFor(target, mimeType)
                                        runCatching {
                                            (context as? ComponentActivity)?.runOnUiThread {
                                                tab.addMedia(
                                                    target,
                                                    userAgent,
                                                    referer,
                                                    mimeType,
                                                    cookie = cookie,
                                                    kind = kind
                                                )
                                            }
                                        }
                                        // Probe Content-Length / HEAD so the grabber sheet can show file size.
                                        scope.launch {
                                            val sizeBytes = withContext(Dispatchers.IO) {
                                                runCatching {
                                                    probeDownloadMetadata(
                                                        target,
                                                        userAgent,
                                                        referer,
                                                        cookie
                                                    )
                                                }.getOrNull()?.sizeBytes
                                            }
                                            runCatching {
                                                (context as? ComponentActivity)?.runOnUiThread {
                                                    tab.addMedia(
                                                        target,
                                                        userAgent,
                                                        referer,
                                                        mimeType,
                                                        sizeBytes = sizeBytes,
                                                        cookie = cookie,
                                                        kind = kind
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    return super.shouldInterceptRequest(view, request)
                                }

                                override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                                    tab.progress = 0
                                    tab.loadError = null
                                    tab.detectedMedia.clear()
                                    tab.blockedCount = 0
                                    updateTabLocation(tab, url)
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    tab.progress = 100
                                    updateTabLocation(tab, url ?: view?.url, view?.title)
                                    view?.let { BrowserHistory.add(context, tab.title, tab.url) }
                                    tab.swipeRefresh?.isRefreshing = false
                                    view?.evaluateJavascript(MEDIA_SNIFFER_SCRIPT, null)
                                    if (DownloadSettingsStore.read(context).adBlockEnabled) {
                                        view?.evaluateJavascript(COSMETIC_AD_BLOCK_SCRIPT, null)
                                    } else {
                                        view?.evaluateJavascript(REMOVE_COSMETIC_AD_BLOCK_SCRIPT, null)
                                    }
                                }

                                override fun doUpdateVisitedHistory(
                                    view: WebView?,
                                    url: String?,
                                    isReload: Boolean
                                ) {
                                    updateTabLocation(tab, url ?: view?.url, view?.title)
                                }

                                override fun onReceivedError(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                    error: android.webkit.WebResourceError?
                                ) {
                                    if (request?.isForMainFrame == true) {
                                        tab.loadError = error?.description?.toString()
                                            ?: "This page could not be loaded."
                                    }
                                }
                            }
                            setDownloadListener(
                                DownloadListener { target, userAgent, contentDisposition, mimeType, _ ->
                                    val fileName = URLUtil.guessFileName(target, contentDisposition, mimeType)
                                    val pageUrl = tab.webView?.url ?: tab.url
                                    val pageCookie = pageUrl
                                        .takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
                                        ?.let(CookieManager.getInstance()::getCookie)
                                    when {
                                        target.startsWith("blob:", ignoreCase = true) -> {
                                            val script = """
                                                (function() {
                                                  const source = ${org.json.JSONObject.quote(target)};
                                                  fetch(source).then(function(response) {
                                                    if (!response.ok) throw new Error('Unable to read downloaded file');
                                                    return response.blob();
                                                  }).then(function(blob) {
                                                    const reader = new FileReader();
                                                    reader.onload = function() {
                                                      window.LumiseraBlobBridge.save(
                                                        reader.result,
                                                        ${org.json.JSONObject.quote(fileName)},
                                                        ${org.json.JSONObject.quote(mimeType.orEmpty())},
                                                        ${org.json.JSONObject.quote(target)}
                                                      );
                                                    };
                                                    reader.onerror = function() {
                                                      window.LumiseraBlobBridge.failed('Unable to read downloaded file');
                                                    };
                                                    reader.readAsDataURL(blob);
                                                  }).catch(function(error) {
                                                    window.LumiseraBlobBridge.failed(String(error));
                                                  });
                                                })();
                                            """.trimIndent()
                                            tab.webView?.evaluateJavascript(script, null)
                                        }
                                        target.startsWith("data:", ignoreCase = true) -> {
                                            DownloadService.enqueueDataUrl(
                                                context,
                                                target,
                                                fileName,
                                                mimeType,
                                                onError = { message ->
                                                    (context as? ComponentActivity)?.runOnUiThread {
                                                        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                                                    }
                                                }
                                            )
                                        }
                                        target.startsWith("http://", true) ||
                                            target.startsWith("https://", true) ||
                                            target.startsWith("magnet:", true) -> {
                                            onDownloadRequested(
                                                ExternalDownloadRequest(
                                                    url = target,
                                                    userAgent = userAgent
                                                        ?: tab.webView?.settings?.userAgentString
                                                        ?: tab.defaultUserAgent,
                                                    referer = pageUrl,
                                                    cookie = pageCookie,
                                                    title = ensureProperExtension(fileName, mimeType, target),
                                                    requestId = System.nanoTime()
                                                )
                                            )
                                        }
                                    }
                                }
                            )
                            tab.webView = this
                        }
                        val refresh = SwipeRefreshLayout(viewContext).apply {
                            setColorSchemeColors(AndroidColor.rgb(14, 165, 233))
                            setProgressBackgroundColorSchemeColor(AndroidColor.WHITE)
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
                        if (tab.url == "https://") webView.loadUrl(session.homepageUrl) else webView.loadUrl(tab.url)
                        refresh
                    },
                    update = { view ->
                        view.layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        view.visibility = if (tab.id == selectedTabId) View.VISIBLE else View.GONE
                        tab.webView?.setBackgroundColor(
                            if (tab.forceDark) AndroidColor.rgb(15, 23, 42) else AndroidColor.WHITE
                        )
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
            activeTab.loadError?.let { error ->
                Column(
                    Modifier.align(Alignment.Center).fillMaxWidth(0.88f)
                        .glassPanel().padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Unable to load this page", style = MaterialTheme.typography.titleMedium, color = InkPrimary)
                    Text(error, color = InkSecondary)
                    GlassButton("Retry") { activeTab.webView?.reload() }
                }
            }
        }
    }

    FluidVisibility(showTabSheet, "browserTabsSheet") {
        ModalBottomSheet(onDismissRequest = { showTabSheet = false }) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Browser tabs", style = MaterialTheme.typography.titleLarge)
                tabs.forEach { tab ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(
                            modifier = Modifier.weight(1f).liquidPress(),
                            onClick = {
                                selectedTabId = tab.id
                                showTabSheet = false
                            },
                        ) {
                            Column(Modifier.fillMaxWidth()) {
                                Text(tab.title.ifBlank { tab.url }, maxLines = 1)
                                Text(tab.url, maxLines = 1, color = InkSecondary)
                            }
                        }
                        IconButton(
                            modifier = Modifier.liquidPress(),
                            onClick = { closeTab(tab) }
                        ) {
                            Icon(Icons.Rounded.Close, "Close tab")
                        }
                    }
                }
                Button(
                    onClick = { newTab() },
                    modifier = Modifier.fillMaxWidth().liquidPress()
                ) {
                    Icon(Icons.Rounded.Add, null)
                    Text("New tab")
                }
            }
        }
    }

    FluidVisibility(showBookmarks, "bookmarksDialog") {
        val bookmarks = BrowserBookmarks.read(context)
        AlertDialog(
            onDismissRequest = { showBookmarks = false },
            title = { Text("Bookmarks") },
            text = {
                LazyColumn {
                    items(bookmarks, key = Bookmark::url) { bookmark ->
                        TextButton(
                            onClick = {
                                activeTab.url = bookmark.url
                                activeTab.address = bookmark.url
                                activeTab.webView?.loadUrl(bookmark.url)
                                showBookmarks = false
                            },
                            modifier = Modifier.fillMaxWidth().liquidPress()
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
                TextButton(modifier = Modifier.liquidPress(), onClick = { showBookmarks = false }) {
                    Text("Done")
                }
            }
        )
    }

    FluidVisibility(showHistory, "historyDialog") {
        val history = BrowserHistory.read(context)
        AlertDialog(
            onDismissRequest = { showHistory = false },
            title = { Text("History") },
            text = {
                LazyColumn {
                    items(history, key = Bookmark::url) { entry ->
                        TextButton(
                            onClick = {
                                activeTab.url = entry.url
                                activeTab.address = entry.url
                                activeTab.webView?.loadUrl(entry.url)
                                showHistory = false
                            },
                            modifier = Modifier.fillMaxWidth().liquidPress()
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
                TextButton(modifier = Modifier.liquidPress(), onClick = {
                    BrowserHistory.clear(context)
                    showHistory = false
                }) { Text("Clear history") }
            }
        )
    }

    FluidVisibility(showMediaSheet, "mediaSheet") {
        ModalBottomSheet(
            onDismissRequest = { showMediaSheet = false },
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            containerColor = Color.White.copy(alpha = 0.96f),
            contentColor = InkPrimary
        ) {
            Column(
                Modifier.fillMaxWidth()
                    .animateContentSize(
                        animationSpec = spring(dampingRatio = 0.80f, stiffness = 350f)
                    )
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Media Grabber", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    TextButton(modifier = Modifier.liquidPress(), onClick = {
                        activeTab.detectedMedia.clear()
                        mediaQualities = emptyMap()
                    }) { Text("Clear list", color = Accent) }
                }
                Text(
                    "Same-origin cookies are used only for the active Lumisera request and are not saved. Android's system fallback does not receive cookies.",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSecondary
                )
                DetectedMediaType.entries.forEach { mediaType ->
                    val matchingMedia = activeTab.detectedMedia.filter {
                        MediaSniffer.typeFor(it.url, it.mimeType) == mediaType
                    }
                    if (matchingMedia.isNotEmpty()) {
                        Text(mediaType.label, style = MaterialTheme.typography.titleMedium, color = Accent)
                        matchingMedia.forEach { media ->
                            Column(Modifier.fillMaxWidth().glassPanel().padding(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        mediaType.label,
                                        color = InkPrimary,
                                        style = MaterialTheme.typography.labelLarge,
                                        modifier = Modifier.weight(1f)
                                    )
                                    mediaQualityBadge(media.url)?.let { quality ->
                                        Text(
                                            quality,
                                            color = Accent,
                                            style = MaterialTheme.typography.labelLarge
                                        )
                                    }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    media.kind?.let { kind ->
                                        val icon = when (kind) {
                                            GrabbedKind.VIDEO -> Icons.Rounded.Movie
                                            GrabbedKind.AUDIO -> Icons.Rounded.MusicNote
                                            GrabbedKind.STREAM -> Icons.Rounded.Refresh
                                            GrabbedKind.DOCUMENT -> Icons.Rounded.Description
                                            GrabbedKind.ARCHIVE -> Icons.Rounded.Archive
                                            GrabbedKind.PACKAGE -> Icons.Rounded.Apps
                                            GrabbedKind.BINARY -> Icons.Rounded.Brightness4
                                            else -> Icons.Rounded.Folder
                                        }
                                        Icon(imageVector = icon, contentDescription = null,
                                            modifier = Modifier.size(16.dp), tint = Accent)
                                        Text(
                                            kind.label + (media.sizeBytes?.let { " · ${formatExactBytes(it)}" }.orEmpty()),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = InkSecondary
                                        )
                                    }
                                }
                                Text(media.url, maxLines = 2, color = InkSecondary)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    GlassButton("Copy URL") {
                                        context.getSystemService(ClipboardManager::class.java)
                                            ?.setPrimaryClip(ClipData.newPlainText("Media URL", media.url))
                                        Toast.makeText(context, "Media URL copied", Toast.LENGTH_SHORT).show()
                                    }
                                    GlassButton("Download File") {
                                        try {
                                            requestMediaDownload(media)
                                        } catch (error: IllegalArgumentException) {
                                            Toast.makeText(
                                                context,
                                                error.message ?: "Unsupported media URL",
                                                Toast.LENGTH_LONG
                                            ).show()
                                        }
                                    }
                                }
                                if (mediaType in setOf(DetectedMediaType.HLS, DetectedMediaType.DASH) &&
                                    DownloadSettingsStore.read(context).hlsDashPluginEnabled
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
                                                    if (index == 0) " · Preferred" else ""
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

    FluidVisibility(showShieldDialog, "shieldDialog") {
        AlertDialog(
            onDismissRequest = { showShieldDialog = false },
            modifier = Modifier.animateContentSize(
                animationSpec = spring(dampingRatio = 0.80f, stiffness = 350f)
            ),
            shape = RoundedCornerShape(24.dp),
            containerColor = Color.White.copy(alpha = 0.96f),
            titleContentColor = InkPrimary,
            textContentColor = InkSecondary,
            title = { Text("uBlock Shield") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SettingsToggle("Block Ads & Trackers", adBlockEnabled, ::setAdBlockEnabled)
                    Text("${activeTab.blockedCount} blocked on this page", color = Accent)
                    Text("$filterCount active filter rules", color = InkSecondary)
                    GlassButton(if (updatingFilters) "Updating filters…" else "Update uBlock Origin Filters") {
                        if (!updatingFilters) {
                            scope.launch {
                                updatingFilters = true
                                try {
                                    filterCount = withContext(Dispatchers.IO) {
                                        HostBlocklist.update(context)
                                    }
                                    Toast.makeText(
                                        context,
                                        "Filters updated: $filterCount active rules",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                } catch (error: Exception) {
                                    Toast.makeText(
                                        context,
                                        error.message ?: "Unable to update filters",
                                        Toast.LENGTH_LONG
                                    ).show()
                                } finally {
                                    updatingFilters = false
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    modifier = Modifier.liquidPress(),
                    onClick = { showShieldDialog = false }
                ) { Text("Done", color = Accent) }
            }
        )
    }
}

private const val DESKTOP_USER_AGENT =
    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

private val MEDIA_SNIFFER_SCRIPT = """
    (function () {
      if (window.__lumiseraGrabberInstalled) return;
      window.__lumiseraGrabberInstalled = true;
      function capture(value, mimeType) {
        try {
          var url = new URL(value, document.baseURI);
          if ((url.protocol === 'http:' || url.protocol === 'https:') &&
              window.LumiseraGrabber && window.LumiseraGrabber.capture) {
            window.LumiseraGrabber.capture(url.href, mimeType || '');
          }
        } catch (_) {}
      }
      function inspect(node) {
        if (!node || node.nodeType !== 1) return;
        if (node.matches('video, audio, source')) {
          var type = node.tagName === 'AUDIO' ? 'audio/*' :
            (node.tagName === 'VIDEO' ? 'video/*' : node.type);
          capture(node.currentSrc || node.src || node.getAttribute('src'), type);
        }
        node.querySelectorAll && node.querySelectorAll('video, audio, source').forEach(function (item) {
          var type = item.tagName === 'AUDIO' ? 'audio/*' :
            (item.tagName === 'VIDEO' ? 'video/*' : item.type);
          capture(item.currentSrc || item.src || item.getAttribute('src'), type);
        });
      }
      document.querySelectorAll('video, audio, source').forEach(inspect);
      document.addEventListener('play', function (event) { inspect(event.target); }, true);
      new MutationObserver(function (records) {
        records.forEach(function (record) {
          if (record.type === 'attributes') inspect(record.target);
          record.addedNodes.forEach(inspect);
        });
      }).observe(document.documentElement, {
        childList: true, subtree: true, attributes: true, attributeFilter: ['src']
      });
      if (window.fetch) {
        var originalFetch = window.fetch;
        window.fetch = function (input) {
          var requestedUrl = typeof input === 'string' ? input : input && input.url;
          capture(requestedUrl);
          return originalFetch.apply(this, arguments).then(function (response) {
            capture(response.url || requestedUrl,
              response.headers && response.headers.get('content-type'));
            return response;
          });
        };
      }
      var originalOpen = XMLHttpRequest.prototype.open;
      XMLHttpRequest.prototype.open = function (method, url) {
        capture(url);
        this.addEventListener('load', function () {
          capture(url, this.getResponseHeader('content-type'));
        });
        return originalOpen.apply(this, arguments);
      };
    })();
""".trimIndent()

private val COSMETIC_AD_BLOCK_SCRIPT = """
    (function () {
      var selectors = 'ins.adsbygoogle, [id^="div-gpt-ad"], .ad-banner, .popup-overlay, ' +
        '[class*="sponsored"], iframe[src*="doubleclick"], iframe[src*="ads"]';
      var styleId = 'lumisera-cosmetic-ad-block';
      if (!document.getElementById(styleId)) {
        var style = document.createElement('style');
        style.id = styleId;
        style.textContent = selectors + ' { display: none !important; visibility: hidden !important; }';
        (document.head || document.documentElement).appendChild(style);
        function inspect(node) {
          if (!node || node.nodeType !== 1) return 0;
          var count = 0;
          if (node.matches(selectors) && !node.hasAttribute('data-lumisera-blocked')) {
            node.setAttribute('data-lumisera-blocked', 'true');
            count++;
          }
          node.querySelectorAll && node.querySelectorAll(selectors).forEach(function (item) {
            if (!item.hasAttribute('data-lumisera-blocked')) {
              item.setAttribute('data-lumisera-blocked', 'true');
              count++;
            }
          });
          if (count && window.LumiseraGrabber && window.LumiseraGrabber.reportBlocked) {
            window.LumiseraGrabber.reportBlocked(count);
          }
        }
        inspect(document.documentElement);
        window.__lumiseraCosmeticObserver = new MutationObserver(function (records) {
          records.forEach(function (record) {
            if (record.type === 'attributes') inspect(record.target);
            record.addedNodes.forEach(inspect);
          });
        });
        window.__lumiseraCosmeticObserver.observe(document.documentElement, {
          childList: true,
          subtree: true,
          attributes: true,
          attributeFilter: ['class', 'id', 'src']
        });
      }
    })();
""".trimIndent()

private const val REMOVE_COSMETIC_AD_BLOCK_SCRIPT =
    "(function () { " +
        "document.getElementById('lumisera-cosmetic-ad-block')?.remove(); " +
        "window.__lumiseraCosmeticObserver?.disconnect(); " +
        "delete window.__lumiseraCosmeticObserver; " +
        "document.querySelectorAll('[data-lumisera-blocked]').forEach(function (node) { " +
        "node.removeAttribute('data-lumisera-blocked'); }); })();"

private class LumiseraGrabberBridge(
    private val onMediaFound: (String, String?) -> Unit,
    private val onCosmeticBlocks: (Int) -> Unit
) {
    @JavascriptInterface
    fun capture(url: String?, mimeType: String?) {
        url?.takeIf(String::isNotBlank)?.let { onMediaFound(it, mimeType) }
    }

    @JavascriptInterface
    fun reportBlocked(count: Int) {
        if (count > 0) onCosmeticBlocks(count)
    }
}

private class LumiseraBlobBridge(
    private val context: Context,
    private val onError: (String) -> Unit
) {
    @JavascriptInterface
    fun save(dataUrl: String, fileName: String, mimeType: String, sourceUrl: String) {
        DownloadService.enqueueDataUrl(
            context,
            dataUrl,
            fileName,
            mimeType,
            sourceUrl,
            onError
        )
    }

    @JavascriptInterface
    fun failed(message: String) {
        onError(message.ifBlank { "Unable to save downloaded file" })
    }
}

private class BrowserSession(homepage: String) {
    var homepageUrl by mutableStateOf(homepage)
    val tabs = mutableStateListOf(BrowserTab(1L, homepage))
    val nextTabId = mutableStateOf(2L)
    val selectedTabId = mutableStateOf(1L)

    fun updateHomepage(homepage: String) {
        val previous = homepageUrl
        homepageUrl = homepage
        tabs.filter { it.url == previous }.forEach { tab ->
            tab.address = homepage
            tab.url = homepage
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
    var url by mutableStateOf(homepage)
    var progress by mutableIntStateOf(100)
    var desktopMode by mutableStateOf(false)
    var forceDark by mutableStateOf(false)
    var blockedCount by mutableIntStateOf(0)
    var loadError by mutableStateOf<String?>(null)
    val detectedMedia = mutableStateListOf<DetectedMedia>()

    fun addMedia(
        url: String,
        userAgent: String?,
        referer: String?,
        mimeType: String? = null,
        sizeBytes: Long? = null,
        cookie: String? = null,
        kind: GrabbedKind? = null
    ) {
        val existingIndex = detectedMedia.indexOfFirst { it.url == url }
        if (existingIndex < 0) {
            detectedMedia.add(DetectedMedia(url, userAgent, referer, mimeType, sizeBytes, cookie, kind))
        } else {
            val existing = detectedMedia[existingIndex]
            detectedMedia[existingIndex] = existing.copy(
                mimeType = mimeType ?: existing.mimeType,
                sizeBytes = sizeBytes ?: existing.sizeBytes,
                cookie = cookie ?: existing.cookie,
                kind = kind ?: existing.kind
            )
        }
    }
}

private data class DetectedMedia(
    val url: String,
    val userAgent: String?,
    val referer: String?,
    val mimeType: String? = null,
    val sizeBytes: Long? = null,
    val cookie: String? = null,
    val kind: GrabbedKind? = null
)
private data class DownloadQuality(
    val label: String,
    val url: String,
    val dashRepresentationId: String?
)
private data class Bookmark(val title: String, val url: String)

private fun mimeTypeFor(url: String): String? {
    val ext = try {
        java.net.URI(url).rawPath.orEmpty()
            .substringAfterLast('.')
            .lowercase()
    } catch (_: Exception) {
        return null
    }
    return when (ext) {
        "mp4" -> "video/mp4"
        "mkv" -> "video/x-matroska"
        "webm" -> "video/webm"
        "mov" -> "video/quicktime"
        "m3u8" -> "application/vnd.apple.mpegurl"
        "mpd" -> "application/dash+xml"
        "mp3" -> "audio/mpeg"
        "m4a" -> "audio/mp4"
        "aac" -> "audio/aac"
        "flac" -> "audio/flac"
        "ogg" -> "audio/ogg"
        "wav" -> "audio/wav"
        "opus" -> "audio/opus"
        "pdf" -> "application/pdf"
        "zip" -> "application/zip"
        "rar" -> "application/x-rar-compressed"
        "7z" -> "application/x-7z-compressed"
        "apk" -> "application/vnd.android.package-archive"
        "apks" -> "application/vnd.android.package-archive"
        "xapk" -> "application/vnd.android.package-archive"
        "tar" -> "application/x-tar"
        "gz" -> "application/gzip"
        "exe" -> "application/octet-stream"
        "msi" -> "application/x-msi"
        "dmg" -> "application/x-apple-diskimage"
        "pkg" -> "application/octet-stream"
        "deb" -> "application/vnd.debian.binary-package"
        "rpm" -> "application/x-rpm"
        "iso" -> "application/x-iso9660-image"
        "img" -> "application/octet-stream"
        "bin" -> "application/octet-stream"
        "torrent" -> "application/x-bittorrent"
        "dat" -> "application/octet-stream"
        "so" -> "application/octet-stream"
        "jar" -> "application/java-archive"
        "doc" -> "application/msword"
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "ppt" -> "application/vnd.ms-powerpoint"
        "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
        "xls" -> "application/vnd.ms-excel"
        "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        "epub" -> "application/epub+zip"
        "mobi" -> "application/x-mobipocket-ebook"
        "txt" -> "text/plain"
        "csv" -> "text/csv"
        "json" -> "application/json"
        "vtt" -> "text/vtt"
        "srt" -> "application/x-subrip"
        "md" -> "text/markdown"
        "html", "htm" -> "text/html"
        "apng" -> "image/apng"
        "avif" -> "image/avif"
        "bmp" -> "image/bmp"
        "gif" -> "image/gif"
        "ico" -> "image/x-icon"
        "jpeg", "jpg" -> "image/jpeg"
        "png" -> "image/png"
        "svg" -> "image/svg+xml"
        "webp" -> "image/webp"
        "heic", "heif" -> "image/heic"
        "tif", "tiff" -> "image/tiff"
        "cbz" -> "application/x-cbz"
        "cbr" -> "application/x-cbr"
        "djvu" -> "image/vnd.djvu"
        else -> null
    }
}

private fun sameOriginCookie(targetUrl: String, pageUrl: String?): String? {
    if (!isSameOrigin(targetUrl, pageUrl)) return null
    return CookieManager.getInstance().getCookie(targetUrl)?.takeIf(String::isNotBlank)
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
    IconButton(modifier = Modifier.liquidPress(), onClick = onClick, enabled = enabled) {
        Icon(
            icon,
            contentDescription = description,
            tint = if (enabled) InkPrimary else InkPrimary.copy(alpha = 0.35f)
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
    var showCategories by remember { mutableStateOf(false) }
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

    if (showCategories) {
        CategoryManagementScreen(
            settings = settings,
            update = ::update,
            onBack = { showCategories = false }
        )
    } else if (showPermissions) {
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
                IconButton(
                    modifier = Modifier.liquidPress(),
                    onClick = { showPermissions = false }
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to settings")
                }
                Text("Permissions", style = MaterialTheme.typography.headlineMedium, color = InkPrimary)
            }
            SettingsSection("Access") {
                PermissionStatusCard(
                    "Storage access",
                    if (storageGranted) "Granted" else "Tap to grant",
                    if (storageGranted) "Choose download folder" else "Choose folder"
                ) { directoryPicker.launch(initialDownloadTree) }
                Text(
                    "Storage uses Android's scoped Downloads access; broad all-files access is not required.",
                    color = InkPrimary.copy(alpha = 0.72f),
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
            message?.let { Text(it, color = Color(0xFFB91C1C)) }
        }
    } else {
    Column(
        modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineMedium, color = InkPrimary)
        GlassTextField(settingsSearch, { settingsSearch = it }, "Search settings...")
        if (settingsSearch.matchesSettingsFilter("browser privacy search engine ad block ublock filter cache history")) {
            SettingsSection(
                "Browser & uBlock Shield",
                summary = "${settings.searchEngine.label} · Shield ${if (settings.adBlockEnabled) "on" else "off"}",
                initiallyExpanded = true
            ) {
                Text("Default search engine", color = InkPrimary)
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
                    color = InkSecondary,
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
        if (settingsSearch.matchesSettingsFilter(
                "download storage save path location folder category categories file type extensions concurrent connections speed limit duplicate overwrite skip missing tasks auto speed up reassignment size modification time"
            )
        ) {
        SettingsSection("Download & Storage", summary = settings.saveDirectory) {
            SettingsToggle(
                "Enable categories (Automatically sort into subdirectories by file type)",
                settings.enableCategories
            ) { update(settings.copy(enableCategories = it)) }
            GlassButton("Category Management · ${settings.categoryRules.size} categories") {
                showCategories = true
            }
            Text("Download location", color = InkPrimary)
            Text(
                "/storage/emulated/0/${settings.saveDirectory}",
                color = InkPrimary.copy(alpha = 0.78f),
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                "Choose a folder inside Android's Download collection.",
                color = InkPrimary.copy(alpha = 0.68f),
                style = MaterialTheme.typography.bodySmall
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlassButton("Choose folder") { directoryPicker.launch(initialDownloadTree) }
                IconButton(
                    modifier = Modifier.liquidPress(),
                    onClick = { update(settings.copy(saveDirectory = "Download/Lumisera")) }
                ) {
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
                color = InkPrimary.copy(alpha = 0.68f),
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

        if (settingsSearch.matchesSettingsFilter("download plugins mediafire google drive github huggingface hls dash stream resolution bittorrent p2p dht tracker internet archive")) {
            DownloadPluginsSection(settings, settingsSearch, ::update)
        }

        if (settingsSearch.matchesSettingsFilter("permissions diagnostics storage notifications battery")) {
            SettingsSection("Permissions", summary = "Review access") {
                Text(
                    "Review the access Lumisera uses for downloads and notifications.",
                    color = InkPrimary.copy(alpha = 0.72f)
                )
                GlassButton("Manage permissions") {
                    showPermissions = true
                    permissionRefresh++
                }
            }
            if (settingsSearch.matchesSettingsFilter("network engine wi-fi http tls work stealing bittorrent")) {
                SettingsSection("Network & Engine", summary = "Network and engine status") {
                    SettingsToggle("Wi-Fi only", settings.wifiOnly) {
                        update(settings.copy(wifiOnly = it))
                    }
                    EngineStatusRow("HTTP/2 & TLS", "TLS 1.2–1.3 verified · HTTP/2 where supported")
                    EngineStatusRow("Work-stealing engine", "Tokio multi-thread scheduler · active")
                    EngineStatusRow("BitTorrent engine", "Available for magnet and .torrent tasks")
                }
            }
        }
        message?.let { Text(it, color = Color(0xFFB91C1C)) }
    }
    }
}

@Composable
private fun CategoryManagementScreen(
    settings: DownloadSettings,
    update: (DownloadSettings) -> Unit,
    onBack: () -> Unit
) {
    var editing by remember { mutableStateOf<CategoryRule?>(null) }
    var name by remember { mutableStateOf("") }
    var subfolder by remember { mutableStateOf("") }
    var extensions by remember { mutableStateOf("") }
    var editorError by remember { mutableStateOf<String?>(null) }
    var creating by remember { mutableStateOf(false) }

    fun openEditor(rule: CategoryRule?, isCreating: Boolean) {
        editing = rule
        creating = isCreating
        name = rule?.name.orEmpty()
        subfolder = rule?.subfolder.orEmpty()
        extensions = rule?.extensions?.joinToString(", ").orEmpty()
        editorError = null
    }

    Column(
        Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(modifier = Modifier.liquidPress(), onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to settings")
            }
            Text("Category Management", style = MaterialTheme.typography.headlineSmall, color = InkPrimary)
        }
        SettingsToggle(
            "Enable categories (Automatically sort into subdirectories by file type)",
            settings.enableCategories
        ) { update(settings.copy(enableCategories = it)) }
        settings.categoryRules.forEach { rule ->
            Column(
                Modifier.fillMaxWidth().glassPanel(RoundedCornerShape(14.dp)).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        when (rule.iconKey) {
                            "video" -> Icons.Rounded.Movie
                            "audio" -> Icons.Rounded.MusicNote
                            "image" -> Icons.Rounded.Image
                            "subtitles" -> Icons.Rounded.Subtitles
                            "documents" -> Icons.Rounded.Description
                            "archives" -> Icons.Rounded.Archive
                            "programs" -> Icons.Rounded.Apps
                            else -> Icons.Rounded.Folder
                        },
                        contentDescription = null,
                        tint = Accent
                    )
                    Column(Modifier.weight(1f).padding(start = 10.dp)) {
                        Text(rule.name, style = MaterialTheme.typography.titleMedium, color = InkPrimary)
                        Text("Subfolder: ${rule.subfolder}", color = InkSecondary)
                    }
                    IconButton(modifier = Modifier.liquidPress(), onClick = { openEditor(rule, false) }) {
                        Icon(Icons.Rounded.Settings, contentDescription = "Edit ${rule.name}", tint = Accent)
                    }
                    IconButton(
                        modifier = Modifier.liquidPress(),
                        onClick = {
                            val defaultRule = DefaultCategoryRules.firstOrNull { it.id == rule.id }
                            val next = if (defaultRule != null) {
                                settings.categoryRules.map { if (it.id == rule.id) defaultRule else it }
                            } else {
                                settings.categoryRules.filterNot { it.id == rule.id }
                            }
                            update(settings.copy(categoryRules = next))
                        }
                    ) {
                        Icon(
                            if (DefaultCategoryRules.any { it.id == rule.id }) Icons.Rounded.Refresh else Icons.Rounded.Close,
                            contentDescription = if (DefaultCategoryRules.any { it.id == rule.id }) "Reset ${rule.name}" else "Delete ${rule.name}",
                            tint = Accent
                        )
                    }
                }
                Text(
                    if (rule.extensions.isEmpty()) "Fallback category" else rule.extensions.joinToString(", "),
                    color = InkPrimary.copy(alpha = 0.72f),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
        GlassButton("+ Add category") { openEditor(null, true) }
    }

    if (editing != null || creating) {
        AlertDialog(
            onDismissRequest = { creating = false; editing = null },
            title = { Text(if (creating) "Add category" else "Edit category") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                    OutlinedTextField(subfolder, { subfolder = it }, label = { Text("Subfolder") }, singleLine = true)
                    OutlinedTextField(extensions, { extensions = it }, label = { Text("Extensions, comma-separated") })
                    editorError?.let { Text(it, color = Color(0xFFB91C1C)) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val normalizedFolder = subfolder.trim().trim('/')
                    val parsedExtensions = extensions.split(',').map { it.trim().lowercase().removePrefix(".") }
                        .filter(String::isNotBlank).distinct()
                    if (name.isBlank() || normalizedFolder.isBlank() ||
                        normalizedFolder.split('/').any { it == "." || it == ".." } ||
                        parsedExtensions.any { !it.matches(Regex("[a-z0-9]+")) }
                    ) {
                        editorError = "Enter a name, safe subfolder, and valid extensions."
                    } else {
                        val edited = editing
                        val replacement = (edited ?: CategoryRule(
                            "custom-${System.currentTimeMillis()}", name.trim(), normalizedFolder,
                            parsedExtensions, "other"
                        )).copy(
                            name = name.trim(),
                            subfolder = normalizedFolder,
                            extensions = parsedExtensions
                        )
                        val next = if (creating) settings.categoryRules + replacement else {
                            settings.categoryRules.map { if (it.id == edited?.id) replacement else it }
                        }
                        update(settings.copy(categoryRules = next))
                        creating = false
                        editing = null
                    }
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { creating = false; editing = null }) { Text("Cancel") }
            },
            containerColor = GlassSurface,
            titleContentColor = InkPrimary,
            textContentColor = InkPrimary
        )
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
    val enabledPlugins = listOf(
        settings.mediaFireResolverEnabled,
        settings.googleDriveResolverEnabled,
        settings.githubHuggingFaceAcceleratorEnabled,
        settings.hlsDashPluginEnabled,
        settings.torrentP2pPluginEnabled,
        settings.internetArchivePluginEnabled
    ).count { it }
    SettingsSection("Download Plugins", summary = "$enabledPlugins active") {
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
        if (visibleCount == 0) Text("No download plugins match this search.", color = InkPrimary.copy(alpha = 0.72f))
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
        Modifier.fillMaxWidth().glassPanel(RoundedCornerShape(16.dp)).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = InkPrimary, modifier = Modifier.weight(1f))
            Text(
                if (!active) "INACTIVE" else if (enabled) "ON" else "OFF",
                color = if (enabled && active) AccentBright else InkPrimary.copy(alpha = 0.6f),
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(end = 8.dp)
            )
            Switch(
                checked = enabled,
                onCheckedChange = onCheckedChange,
                enabled = active,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = Accent,
                    uncheckedThumbColor = Color.White.copy(alpha = 0.80f),
                    uncheckedTrackColor = InkPrimary.copy(alpha = 0.24f)
                )
            )
        }
        Text(description, color = InkPrimary.copy(alpha = 0.72f), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun SettingsSection(
    title: String,
    summary: String? = null,
    initiallyExpanded: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    var expanded by remember(title) { mutableStateOf(initiallyExpanded) }
    val icon = when {
        title.contains("Browser", ignoreCase = true) -> Icons.Rounded.Security
        title.contains("Download", ignoreCase = true) -> Icons.Rounded.Download
        title.contains("Network", ignoreCase = true) -> Icons.Rounded.Language
        else -> Icons.Rounded.Settings
    }
    Column(
        Modifier.fillMaxWidth()
            .glassPanel()
            .animateContentSize(
                animationSpec = spring(
                    dampingRatio = 0.82f,
                    stiffness = 360f
                )
            )
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().liquidPress().clickable { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = Accent, modifier = Modifier.size(20.dp))
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                color = InkPrimary,
                modifier = Modifier.weight(1f).padding(start = 8.dp)
            )
            summary?.let {
                Text(
                    it,
                    color = Accent,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    modifier = Modifier
                        .background(AccentBright.copy(alpha = 0.12f), CircleShape)
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
            Icon(
                if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = if (expanded) "Collapse $title" else "Expand $title",
                tint = InkSecondary
            )
        }
        if (expanded) content()
    }
}

@Composable
private fun EngineStatusRow(title: String, status: String) {
    Column(
        Modifier.fillMaxWidth().glassPanel(RoundedCornerShape(16.dp)).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(title, color = InkPrimary)
        Text(status, style = MaterialTheme.typography.bodySmall, color = InkPrimary.copy(alpha = 0.72f))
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
        Modifier.fillMaxWidth().glassPanel(RoundedCornerShape(16.dp)).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(title, color = InkPrimary)
        Text(status, style = MaterialTheme.typography.bodySmall, color = InkPrimary.copy(alpha = 0.72f))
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
        Text(title, color = InkPrimary)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Slider(
                value,
                onValueChange,
                valueRange = range,
                steps = steps,
                modifier = Modifier.weight(1f),
                colors = SliderDefaults.colors(
                    thumbColor = AccentBright,
                    activeTrackColor = Accent,
                    inactiveTrackColor = InkPrimary.copy(alpha = 0.24f),
                    activeTickColor = Color.White,
                    inactiveTickColor = Color.White.copy(alpha = 0.30f)
                )
            )
            Text(valueText, color = InkPrimary, modifier = Modifier.padding(start = 8.dp))
        }
    }
}

@Composable
private fun SettingsToggle(title: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, color = InkPrimary, modifier = Modifier.weight(1f))
        Switch(
            checked,
            onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = Accent,
                uncheckedThumbColor = Color.White.copy(alpha = 0.80f),
                uncheckedTrackColor = InkPrimary.copy(alpha = 0.24f)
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
        Text("Search", style = MaterialTheme.typography.headlineMedium, color = InkPrimary)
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
                        Text(result.title, style = MaterialTheme.typography.titleMedium, color = InkPrimary)
                        Text(
                            "Internet Archive · ${result.sizeBytes?.let(::formatBytes) ?: "Size unavailable"} · " +
                                if (result.seeders == null) "Live seed counts unavailable" else
                                    "${result.seeders} seeders · ${result.leechers ?: 0u} leechers",
                            color = InkPrimary.copy(alpha = 0.78f)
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
                        Text(result.title, style = MaterialTheme.typography.titleMedium, color = InkPrimary)
                        Text(
                            "${result.language} · ${result.release} · ${result.fileName}",
                            color = InkPrimary.copy(alpha = 0.78f)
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

private fun formatTransferSpeed(bytesPerSecond: ULong): String =
    if (bytesPerSecond >= 1_048_576uL) {
        "%.2f MB/s".format(java.util.Locale.US, bytesPerSecond.toDouble() / 1_048_576.0)
    } else {
        "%.0f KB/s".format(java.util.Locale.US, bytesPerSecond.toDouble() / 1_024.0)
    }

private fun formatTimeRemaining(bytes: ULong, bytesPerSecond: ULong): String {
    val seconds = kotlin.math.ceil(bytes.toDouble() / bytesPerSecond.toDouble())
        .toLong().coerceAtLeast(1)
    return when {
        seconds < 60 -> "${seconds}s left"
        seconds < 3_600 -> "${seconds / 60}m ${seconds % 60}s left"
        else -> "${seconds / 3_600}h ${(seconds % 3_600) / 60}m left"
    }
}

private data class DownloadProbe(val fileName: String, val sizeBytes: Long?, val supportsResume: Boolean)

private fun formatExactBytes(bytes: Long): String {
    val units = listOf("B", "KB", "MB", "GB", "TB")
    var amount = bytes.toDouble()
    var unit = 0
    while (amount >= 1024.0 && unit < units.lastIndex) {
        amount /= 1024.0
        unit++
    }
    return "%.2f %s".format(amount, units[unit])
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
        modifier = Modifier.liquidPress(),
        shape = RoundedCornerShape(50),
        colors = ButtonDefaults.buttonColors(
            containerColor = Accent.copy(alpha = 0.22f),
            contentColor = InkPrimary
        ),
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            Brush.verticalGradient(
                listOf(Color.White.copy(alpha = 0.85f), Color.White.copy(alpha = 0.30f))
            )
        )
    ) {
        Text(label)
    }
}

@Composable
private fun FluidVisibility(
    visible: Boolean,
    label: String,
    content: @Composable () -> Unit
) {
    AnimatedContent(
        targetState = visible,
        transitionSpec = {
            (
                slideInVertically(
                    animationSpec = spring(dampingRatio = 0.80f, stiffness = 350f),
                    initialOffsetY = { it / 16 }
                ) + fadeIn(animationSpec = spring(dampingRatio = 0.80f, stiffness = 350f))
            ) togetherWith (
                slideOutVertically(
                    animationSpec = spring(dampingRatio = 0.80f, stiffness = 350f),
                    targetOffsetY = { -it / 16 }
                ) + fadeOut(animationSpec = spring(dampingRatio = 0.80f, stiffness = 350f))
            )
        },
        label = label
    ) { isVisible ->
        if (isVisible) content()
    }
}
