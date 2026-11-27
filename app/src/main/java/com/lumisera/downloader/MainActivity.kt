package com.lumisera.downloader

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.app.DownloadManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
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
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Tab
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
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
import java.io.ByteArrayInputStream
import java.io.File
import java.net.URI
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
    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        setContent {
            MaterialTheme {
                LaunchedEffect(Unit) {
                    withContext(Dispatchers.IO) { HostBlocklist.initialize(applicationContext) }
                }
                Box(Modifier.fillMaxSize()) {
                    Image(
                        painter = painterResource(R.drawable.app_bg),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().blur(3.dp)
                    )
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.52f)))
                    DownloadManagerApp()
                }
            }
        }
    }
}

@Composable
private fun DownloadManagerApp() {
    var selected by remember { mutableStateOf(0) }
    val browserSession = remember { BrowserSession() }
    Scaffold(
        containerColor = Color.Transparent,
        bottomBar = {
            NavigationBar(
                modifier = Modifier
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .glassPanel(CircleShape, 0.14f),
                containerColor = Color.Transparent,
                contentColor = Color.White,
                tonalElevation = 0.dp
            ) {
                listOf("Downloads", "Browser", "Search", "Settings").forEachIndexed { index, label ->
                    NavigationBarItem(
                        selected = selected == index,
                        onClick = { selected = index },
                        icon = {
                            Icon(
                                when (index) {
                                    0 -> Icons.Rounded.Download
                                    1 -> Icons.Rounded.Language
                                    2 -> Icons.Rounded.Search
                                    else -> Icons.Rounded.Settings
                                },
                                contentDescription = label
                            )
                        },
                        label = { Text(label) },
                        colors = androidx.compose.material3.NavigationBarItemDefaults.colors(
                            selectedIconColor = Color.White,
                            selectedTextColor = Color.White,
                            unselectedIconColor = Color.White.copy(alpha = 0.68f),
                            unselectedTextColor = Color.White.copy(alpha = 0.68f),
                            indicatorColor = Color.White.copy(alpha = 0.16f)
                        )
                    )
                }
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (selected) {
                0 -> DownloadsScreen()
                1 -> BrowserScreen(browserSession)
                2 -> SearchScreen()
                else -> SettingsScreen()
            }
        }
    }
}

@Composable
private fun DownloadsScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var url by remember { mutableStateOf("") }
    val settings = remember { DownloadSettingsStore.read(context) }
    var threadCount by remember { mutableFloatStateOf(settings.defaultThreads.toFloat()) }
    var records by remember { mutableStateOf(DownloadHistory.all(context)) }
    val torrentPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val torrent = File(context.filesDir, "torrents/torrent-${System.currentTimeMillis()}.torrent")
            try {
                if (!torrent.parentFile!!.exists() && !torrent.parentFile!!.mkdirs()) {
                    error("Unable to create torrent cache")
                }
                val input = context.contentResolver.openInputStream(uri)
                    ?: error("Unable to read selected torrent")
                input.use { stream -> torrent.outputStream().use(stream::copyTo) }
                DownloadService.enqueueTorrent(context, torrent.absolutePath)
                records = DownloadHistory.all(context)
            } catch (error: Exception) {
                torrent.delete()
                Toast.makeText(context, error.message ?: "Unable to add torrent", Toast.LENGTH_LONG).show()
            }
        }
    }
    LaunchedEffect(context) {
        while (true) {
            records = DownloadHistory.all(context)
            kotlinx.coroutines.delay(1_000)
        }
    }
    Column(modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Downloads", style = MaterialTheme.typography.headlineMedium, color = Color.White)
        GlassTextField(value = url, onValueChange = { url = it }, label = "HTTP(S) URL or magnet link")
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
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassButton("Download") {
                try {
                    DownloadService.enqueue(context, url.trim(), threads = threadCount.toInt())
                    url = ""
                    records = DownloadHistory.all(context)
                } catch (error: IllegalArgumentException) {
                    Toast.makeText(context, error.message ?: "Invalid URL", Toast.LENGTH_LONG).show()
                }
            }
            GlassButton("Refresh") { records = DownloadHistory.all(context) }
            GlassButton("Torrent file") { torrentPicker.launch("application/x-bittorrent") }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(records, key = DownloadRecord::id) { record ->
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
                modifier = Modifier.fillMaxWidth()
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
        val tab = BrowserTab(nextTabId)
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
                mediaQualities = mediaQualities + (media.url to choices)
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
                    focusedLabelColor = Color.White,
                    unfocusedLabelColor = Color.White.copy(alpha = 0.72f),
                    focusedBorderColor = Color.White.copy(alpha = 0.72f),
                    unfocusedBorderColor = Color.White.copy(alpha = 0.30f),
                    focusedContainerColor = Color.White.copy(alpha = 0.12f),
                    unfocusedContainerColor = Color.White.copy(alpha = 0.08f),
                    cursorColor = Color.White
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
                color = Color.White,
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
            Modifier.weight(1f).fillMaxWidth().glassPanel(RoundedCornerShape(18.dp), 0.08f)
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
                            tab.defaultUserAgent = settings.userAgentString
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                            webChromeClient = object : WebChromeClient() {
                                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                    tab.progress = newProgress
                                }

                                override fun onReceivedTitle(view: WebView?, title: String?) {
                                    if (!title.isNullOrBlank()) tab.title = title
                                }
                            }
                            webViewClient = object : WebViewClient() {
                                override fun shouldInterceptRequest(
                                    view: WebView?,
                                    request: WebResourceRequest
                                ): WebResourceResponse? {
                                    val target = request.url.toString()
                                    if (DownloadSettingsStore.read(context).adBlockEnabled &&
                                        MediaSniffer.shouldBlock(target)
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
                        if (tab.address == "https://") webView.loadUrl(DEFAULT_HOME) else webView.loadUrl(tab.address)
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
                            if (media.url.substringBefore('?').endsWith(".m3u8", ignoreCase = true) ||
                                media.url.substringBefore('?').endsWith(".mpd", ignoreCase = true)
                            ) {
                                val qualities = mediaQualities[media.url]
                                if (qualities == null) {
                                    GlassButton(
                                        if (loadingQualityUrl == media.url) "Loading qualities…" else "Choose quality"
                                    ) {
                                        if (loadingQualityUrl == null) loadMediaQualities(media)
                                    }
                                } else {
                                    qualities.forEach { quality ->
                                        GlassButton("Download ${quality.label}") {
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

private const val DEFAULT_HOME = "https://www.google.com"
private const val DESKTOP_USER_AGENT =
    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

private class BrowserSession {
    val tabs = mutableStateListOf(BrowserTab(1L))
    val nextTabId = mutableStateOf(2L)
    val selectedTabId = mutableStateOf(1L)
}

private class BrowserTab(val id: Long) {
    var webView: WebView? = null
    var swipeRefresh: SwipeRefreshLayout? = null
    var defaultUserAgent: String? = null
    var title by mutableStateOf("New tab")
    var address by mutableStateOf(DEFAULT_HOME)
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
private fun SettingsScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var settings by remember { mutableStateOf(DownloadSettingsStore.read(context)) }
    var directory by remember { mutableStateOf(settings.saveDirectory) }
    var message by remember { mutableStateOf<String?>(null) }

    fun update(next: DownloadSettings) {
        DownloadSettingsStore.write(context, next)
        settings = next
        message = null
    }

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineMedium, color = Color.White)
        Column(Modifier.fillMaxWidth().glassPanel().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Save location", style = MaterialTheme.typography.titleMedium, color = Color.White)
            GlassTextField(directory, { directory = it }, "Download subdirectory")
            Text("Use a path beginning with Download/, for example Download/Lumisera.", color = Color.White.copy(alpha = 0.72f))
            GlassButton("Save directory") {
                try {
                    update(settings.copy(saveDirectory = directory.trim().trimEnd('/') + "/"))
                } catch (_: IllegalArgumentException) {
                    message = "Choose a safe path such as Download/Lumisera."
                }
            }
        }
        SettingsSlider(
            title = "Maximum concurrent downloads",
            value = settings.maxConcurrent.toFloat(),
            range = 1f..10f,
            steps = 8,
            valueText = settings.maxConcurrent.toString()
        ) { update(settings.copy(maxConcurrent = it.toInt())) }
        SettingsSlider(
            title = "Default connections per download",
            value = settings.defaultThreads.toFloat(),
            range = 1f..64f,
            steps = 62,
            valueText = settings.defaultThreads.toString()
        ) { update(settings.copy(defaultThreads = it.toInt())) }
        SettingsSlider(
            title = "Speed limit (KB/s, 0 = unlimited)",
            value = settings.speedLimitKbps.toFloat(),
            range = 0f..2048f,
            steps = 31,
            valueText = if (settings.speedLimitKbps == 0) "Unlimited" else "${settings.speedLimitKbps} KB/s"
        ) { update(settings.copy(speedLimitKbps = it.toInt())) }
        SettingsToggle("Wi-Fi only", settings.wifiOnly) {
            update(settings.copy(wifiOnly = it))
        }
        SettingsToggle("Block ads and trackers", settings.adBlockEnabled) {
            update(settings.copy(adBlockEnabled = it))
        }
        Column(Modifier.fillMaxWidth().glassPanel().padding(14.dp)) {
            Text("Default search engine", color = Color.White)
            GlassButton(settings.searchEngine.label) {
                val next = SearchEngine.entries[(settings.searchEngine.ordinal + 1) % SearchEngine.entries.size]
                update(settings.copy(searchEngine = next))
            }
        }
        message?.let { Text(it, color = Color(0xFFFFB4AB)) }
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
    Column(Modifier.fillMaxWidth().glassPanel().padding(14.dp)) {
        Text(title, color = Color.White)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Slider(value, onValueChange, valueRange = range, steps = steps, modifier = Modifier.weight(1f))
            Text(valueText, color = Color.White, modifier = Modifier.padding(start = 8.dp))
        }
    }
}

@Composable
private fun SettingsToggle(title: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().glassPanel().padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, color = Color.White, modifier = Modifier.weight(1f))
        Switch(checked, onCheckedChange)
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
        modifier.fillMaxSize().padding(16.dp),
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

@Composable
private fun GlassButton(label: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        colors = ButtonDefaults.buttonColors(
            containerColor = Color.White.copy(alpha = 0.15f),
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
