package com.lumisera.downloader

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.webkit.DownloadListener
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.core.content.ContextCompat
import java.io.ByteArrayInputStream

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
                1 -> BrowserScreen()
                else -> SearchScreen()
            }
        }
    }
}

@Composable
private fun DownloadsScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var url by remember { mutableStateOf("") }
    var records by remember { mutableStateOf(DownloadHistory.all(context)) }
    Column(modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Downloads", style = MaterialTheme.typography.headlineMedium, color = Color.White)
        GlassTextField(value = url, onValueChange = { url = it }, label = "HTTP or HTTPS URL")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassButton("Download") {
                try {
                    DownloadService.enqueue(context, url.trim())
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
private fun BrowserScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var address by remember { mutableStateOf("https://") }
    var detected by remember { mutableStateOf<Pair<String, String?>?>(null) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    Column(modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            GlassTextField(
                value = address,
                onValueChange = { address = it },
                label = "Website",
                modifier = Modifier.weight(1f)
            )
            GlassButton("Go") {
                val uri = Uri.parse(address.trim())
                if (uri.scheme == "http" || uri.scheme == "https") {
                    detected = null
                    webView?.loadUrl(uri.toString())
                } else {
                    Toast.makeText(context, "Enter an HTTP or HTTPS address", Toast.LENGTH_LONG).show()
                }
            }
        }
        detected?.let { (url, userAgent) ->
            GlassButton("Download detected media") {
                    try {
                        DownloadService.enqueue(context, url, userAgent)
                        detected = null
                    } catch (error: IllegalArgumentException) {
                        Toast.makeText(context, error.message ?: "Invalid media URL", Toast.LENGTH_LONG).show()
                    }
            }
        }
        AndroidView(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            factory = { viewContext ->
                WebView(viewContext).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.safeBrowsingEnabled = true
                    webChromeClient = WebChromeClient()
                    webViewClient = object : WebViewClient() {
                        override fun shouldInterceptRequest(
                            view: WebView?,
                            request: WebResourceRequest
                        ): WebResourceResponse? {
                            val target = request.url.toString()
                            if (MediaSniffer.shouldBlock(target)) {
                                return WebResourceResponse(
                                    "text/plain",
                                    "utf-8",
                                    ByteArrayInputStream(ByteArray(0))
                                )
                            }
                            if (MediaSniffer.isMedia(target, null)) {
                                (context as? ComponentActivity)?.runOnUiThread {
                                    detected = target to null
                                }
                            }
                            return super.shouldInterceptRequest(view, request)
                        }
                    }
                    setDownloadListener(
                        DownloadListener { target, userAgent, _, mimeType, _ ->
                            if (MediaSniffer.isMedia(target, mimeType)) {
                                detected = target to userAgent
                            } else {
                                Toast.makeText(context, "Unsupported download type", Toast.LENGTH_LONG).show()
                            }
                        }
                    )
                    webView = this
                }
            },
            onRelease = { view ->
                view.stopLoading()
                view.destroy()
                webView = null
            }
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
