package com.lumisera.downloader

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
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
import androidx.activity.compose.BackHandler
import androidx.activity.ComponentActivity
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.rounded.Refresh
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
import org.json.JSONArray
import org.json.JSONObject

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
                listOf("Downloads", "Browser", "Search").forEachIndexed { index, label ->
                    NavigationBarItem(
                        selected = selected == index,
                        onClick = { selected = index },
                        icon = { Text(label.take(1)) },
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
                else -> SearchScreen()
            }
        }
    }
}

@Composable
private fun DownloadsScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var url by remember { mutableStateOf("") }
    var threadCount by remember { mutableFloatStateOf(8f) }
    var records by remember { mutableStateOf(DownloadHistory.all(context)) }
    LaunchedEffect(context) {
        while (true) {
            records = DownloadHistory.all(context)
            kotlinx.coroutines.delay(1_000)
        }
    }
    Column(modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Downloads", style = MaterialTheme.typography.headlineMedium, color = Color.White)
        GlassTextField(value = url, onValueChange = { url = it }, label = "HTTP or HTTPS URL")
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
                    }
                )
            }
        }
    }
}

@Composable
private fun DownloadCard(record: DownloadRecord, onOpen: () -> Unit, onDelete: () -> Unit) {
    Column(Modifier.fillMaxWidth().glassPanel().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(record.title, style = MaterialTheme.typography.titleMedium, color = Color.White)
        Text(record.state, color = Color.White.copy(alpha = 0.84f))
        if (record.error != null) Text(record.error, color = Color(0xFFFFB4AB))
        Text(record.url, style = MaterialTheme.typography.bodySmall, maxLines = 2, color = Color.White.copy(alpha = 0.70f))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (record.mediaUri != null) GlassButton("Open", onOpen)
            if (record.state != "Downloading") GlassButton("Delete", onDelete)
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
    var showMediaSheet by remember { mutableStateOf(false) }
    var showFind by remember { mutableStateOf(false) }
    var findText by remember { mutableStateOf("") }
    var blockedCount by remember { mutableIntStateOf(0) }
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
        val target = normalizeBrowserInput(input)
        if (target == null) {
            Toast.makeText(context, "Enter a valid website or search query", Toast.LENGTH_LONG).show()
            return
        }
        activeTab.address = target
        activeTab.detectedMedia.clear()
        activeTab.webView?.loadUrl(target)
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
                        WebView(viewContext).apply {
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
                                    if (MediaSniffer.shouldBlock(target)) {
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
                                            tab.addMedia(target, request.requestHeaders["User-Agent"])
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
                                }
                            }
                            setDownloadListener(
                                DownloadListener { target, userAgent, _, mimeType, _ ->
                                    if (MediaSniffer.isMedia(target, mimeType)) {
                                        tab.addMedia(target, userAgent)
                                    } else {
                                        Toast.makeText(context, "Unsupported download type", Toast.LENGTH_LONG).show()
                                    }
                                }
                            )
                            tab.webView = this
                            if (tab.address == "https://") loadUrl(DEFAULT_HOME)
                            else loadUrl(tab.address)
                        }
                    },
                    update = { view ->
                        view.layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        view.visibility = if (tab.id == selectedTabId) View.VISIBLE else View.GONE
                    },
                    onRelease = { view ->
                        view.stopLoading()
                        view.destroy()
                        if (tab.webView === view) tab.webView = null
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

    if (showMediaSheet) {
        ModalBottomSheet(onDismissRequest = { showMediaSheet = false }) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Detected media", style = MaterialTheme.typography.titleLarge)
                Text(
                    "Only public URL and browser User-Agent are used. Cookies and Authorization headers are never exported.",
                    style = MaterialTheme.typography.bodySmall
                )
                activeTab.detectedMedia.forEach { media ->
                    Column(Modifier.fillMaxWidth().glassPanel().padding(12.dp)) {
                        Text(media.url, maxLines = 2)
                        GlassButton("Download") {
                            try {
                                DownloadService.enqueue(context, media.url, media.userAgent)
                                activeTab.detectedMedia.remove(media)
                                if (activeTab.detectedMedia.isEmpty()) showMediaSheet = false
                            } catch (error: IllegalArgumentException) {
                                Toast.makeText(context, error.message ?: "Unsupported media URL", Toast.LENGTH_LONG).show()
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
    var defaultUserAgent: String? = null
    var title by mutableStateOf("New tab")
    var address by mutableStateOf(DEFAULT_HOME)
    var progress by mutableIntStateOf(100)
    var desktopMode by mutableStateOf(false)
    var forceDark by mutableStateOf(false)
    val detectedMedia = mutableStateListOf<DetectedMedia>()

    fun addMedia(url: String, userAgent: String?) {
        if (detectedMedia.none { it.url == url }) detectedMedia.add(DetectedMedia(url, userAgent))
    }
}

private data class DetectedMedia(val url: String, val userAgent: String?)
private data class Bookmark(val title: String, val url: String)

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
private fun SearchScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    val records = DownloadHistory.all(context)
    val matches = records.filter {
        it.title.contains(query, ignoreCase = true) || it.url.contains(query, ignoreCase = true)
    }
    Column(modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Search downloads", style = MaterialTheme.typography.headlineMedium, color = Color.White)
        GlassTextField(value = query, onValueChange = { query = it }, label = "Filename or source URL")
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(matches, key = DownloadRecord::id) { record ->
                Column(Modifier.fillMaxWidth().glassPanel().padding(12.dp)) {
                    Text(record.title, style = MaterialTheme.typography.titleMedium, color = Color.White)
                    Text(record.state, color = Color.White.copy(alpha = 0.84f))
                    Text(record.url, style = MaterialTheme.typography.bodySmall, maxLines = 2, color = Color.White.copy(alpha = 0.70f))
                }
            }
        }
    }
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
