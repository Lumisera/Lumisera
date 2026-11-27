package com.lumisera.downloader

import android.content.Context
import java.io.BufferedReader
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Collections
import java.util.Locale

object HostBlocklist {
    private const val FILTER_FILE = "ublock_filters.txt"
    private const val FILTER_PREFS = "ublock_filters"
    private const val LAST_UPDATED_KEY = "last_updated"
    private val domainRule = Regex("^\\|\\|([a-z0-9.-]+)\\^", RegexOption.IGNORE_CASE)
    private val hostsAddress = Regex("^(?:\\d{1,3}\\.){3}\\d{1,3}$|^::1$", RegexOption.IGNORE_CASE)
    private val domainLabel = Regex("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?", RegexOption.IGNORE_CASE)
    private val whitespace = Regex("\\s+")

    @Volatile
    private var hosts: Set<String> = emptySet()

    fun initialize(context: Context) {
        if (hosts.isNotEmpty()) return
        synchronized(this) {
            if (hosts.isNotEmpty()) return
            val loaded = HashSet(
                context.resources.openRawResource(R.raw.adblock_hosts)
                .bufferedReader()
                .use { parseRules(it) }
            )
            val downloaded = File(context.filesDir, FILTER_FILE)
            if (downloaded.isFile) {
                downloaded.bufferedReader().use { loaded.addAll(parseRules(it)) }
            }
            hosts = Collections.unmodifiableSet(loaded)
        }
    }

    fun contains(host: String): Boolean = matches(host, hosts)

    fun size(): Int = hosts.size

    fun lastUpdated(context: Context): Long =
        context.getSharedPreferences(FILTER_PREFS, Context.MODE_PRIVATE).getLong(LAST_UPDATED_KEY, 0L)

    @Synchronized
    fun update(context: Context): Int {
        val downloadedHosts = buildSet {
            FILTER_SOURCES.forEach { source ->
                download(source).reader().buffered().use { addAll(parseRules(it)) }
            }
        }
        check(downloadedHosts.isNotEmpty()) { "The filter sources did not contain any supported domain rules" }

        val bundledHosts = context.resources.openRawResource(R.raw.adblock_hosts)
            .bufferedReader()
            .use { parseRules(it) }
        val activeHosts = HashSet<String>(bundledHosts.size + downloadedHosts.size).apply {
            addAll(bundledHosts)
            addAll(downloadedHosts)
        }
        val target = File(context.filesDir, FILTER_FILE)
        val temporary = File(context.filesDir, "$FILTER_FILE.tmp")
        try {
            temporary.bufferedWriter().use { writer ->
                activeHosts.sorted().forEach {
                    writer.append(it).append('\n')
                }
            }
            try {
                Files.move(
                    temporary.toPath(),
                    target.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            if (temporary.exists()) temporary.delete()
        }

        val updatedAt = System.currentTimeMillis()
        check(
            context.getSharedPreferences(FILTER_PREFS, Context.MODE_PRIVATE)
                .edit()
                .putLong(LAST_UPDATED_KEY, updatedAt)
                .commit()
        ) { "Unable to save the filter update timestamp" }
        hosts = Collections.unmodifiableSet(activeHosts)
        return activeHosts.size
    }

    internal fun parseRules(reader: BufferedReader): Set<String> = buildSet {
        reader.forEachLine { raw ->
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("!") || line.startsWith("#") || line.startsWith("@@")) {
                return@forEachLine
            }

            val ruleMatch = domainRule.find(line)
            if (ruleMatch != null) {
                normalizeDomain(ruleMatch.groupValues[1])?.let(::add)
                return@forEachLine
            }

            val hostname = normalizeDomain(line)
            if (hostname != null) {
                add(hostname)
                return@forEachLine
            }

            val fields = line.split(whitespace)
            val candidates = if (fields.size > 1 && hostsAddress.matches(fields.first())) fields.drop(1)
            else fields.take(1)
            candidates.forEach { normalizeDomain(it)?.let(::add) }
        }
    }

    internal fun matches(host: String, entries: Set<String>): Boolean {
        val normalized = host.trimEnd('.').lowercase(Locale.ROOT)
        if (normalized.isEmpty()) return false
        var candidate = normalized
        while (true) {
            if (entries.contains(candidate)) return true
            val separator = candidate.indexOf('.')
            if (separator < 0) return false
            candidate = candidate.substring(separator + 1)
        }
    }

    private fun normalizeDomain(value: String): String? {
        val domain = value.trimEnd('.').lowercase(Locale.ROOT)
        if (domain.length > 253 || '.' !in domain || domain.startsWith('.') || domain.endsWith('.')) return null
        if (hostsAddress.matches(domain)) return null
        if (domain.split('.').any { !domainLabel.matches(it) }) return null
        return domain
    }

    private fun download(source: String): String {
        val connection = URL(source).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 20_000
            connection.readTimeout = 45_000
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("User-Agent", "Lumisera Downloader")
            connection.setRequestProperty("Accept", "text/plain")
            if (connection.responseCode !in 200..299) {
                error("Filter download failed with HTTP ${connection.responseCode}: $source")
            }
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private val FILTER_SOURCES = listOf(
        "https://raw.githubusercontent.com/uBlockOrigin/uAssets/master/filters/filters.txt",
        "https://easylist.to/easylist/easylist.txt"
    )
}
