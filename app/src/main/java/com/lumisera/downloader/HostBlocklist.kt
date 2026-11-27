package com.lumisera.downloader

import android.content.Context
import java.util.Collections

object HostBlocklist {
    @Volatile
    private var hosts: Set<String> = emptySet()

    fun initialize(context: Context) {
        if (hosts.isNotEmpty()) return
        synchronized(this) {
            if (hosts.isNotEmpty()) return
            val loaded = context.resources.openRawResource(R.raw.adblock_hosts).bufferedReader().useLines { lines ->
                lines.map(String::trim)
                    .filter { it.isNotEmpty() && !it.startsWith("#") && '.' in it }
                    .map(String::lowercase)
                    .toHashSet()
            }
            hosts = Collections.unmodifiableSet(loaded)
        }
    }

    fun contains(host: String): Boolean {
        return matches(host, hosts)
    }

    internal fun matches(host: String, entries: Set<String>): Boolean {
        val normalized = host.trimEnd('.').lowercase()
        if (normalized.isEmpty()) return false
        var candidate = normalized
        while (true) {
            if (entries.contains(candidate)) return true
            val separator = candidate.indexOf('.')
            if (separator < 0) return false
            candidate = candidate.substring(separator + 1)
        }
    }

    fun size(): Int = hosts.size
}
