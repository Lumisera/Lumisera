package com.lumisera.downloader

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaSnifferTest {
    @Test
    fun detectsMediaByExtensionAndMimeType() {
        assertTrue(MediaSniffer.isMedia("https://cdn.example/video.m3u8?token=x", null))
        assertTrue(MediaSniffer.isMedia("https://cdn.example/play", "video/mp4"))
        assertFalse(MediaSniffer.isMedia("https://cdn.example/article.html", "text/html"))
    }

    @Test
    fun blocksOnlyKnownAdHostsAndSubdomains() {
        assertTrue(MediaSniffer.shouldBlock("https://ads.google-analytics.com/pixel"))
        assertFalse(MediaSniffer.shouldBlock("https://notdoubleclick.net/video.mp4"))
        assertFalse(MediaSniffer.shouldBlock("https://example.com/video.mp4"))
    }
}
