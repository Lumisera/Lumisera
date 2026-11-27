package com.lumisera.downloader

import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaSnifferTest {
    @Test
    fun detectsMediaByExtensionAndMimeType() {
        assertTrue(MediaSniffer.isMedia("https://cdn.example/video.m3u8?token=x", null))
        assertTrue(MediaSniffer.isMedia("https://cdn.example/audio.flac", null))
        assertTrue(MediaSniffer.isMedia("https://cdn.example/play", "audio/mpeg"))
        assertTrue(MediaSniffer.isMedia("https://cdn.example/play", "video/mp4"))
        assertFalse(MediaSniffer.isMedia("https://cdn.example/article.html", "text/html"))
    }

    @Test
    fun blocksOnlyKnownAdHostsAndSubdomains() {
        assertTrue(MediaSniffer.shouldBlock("https://ads.google-analytics.com/pixel"))
        assertFalse(MediaSniffer.shouldBlock("https://notdoubleclick.net/video.mp4"))
        assertFalse(MediaSniffer.shouldBlock("https://example.com/video.mp4"))
    }

    @Test
    fun browserInputDistinguishesUrlsAndSearches() {
        assertEquals("https://example.com/path", normalizeBrowserInput("example.com/path"))
        assertEquals("http://example.com", normalizeBrowserInput("http://example.com"))
        assertEquals("https://www.google.com/search?q=hello+world", normalizeBrowserInput("hello world"))
        assertEquals(
            "https://duckduckgo.com/?q=hello+world",
            normalizeBrowserInput("hello world", SearchEngine.DUCKDUCKGO)
        )
        assertNull(normalizeBrowserInput(""))
        assertNull(normalizeBrowserInput("javascript:alert(1)"))
    }

    @Test
    fun searchEnginesExposeTheirHomepageAndSearchUrls() {
        assertEquals("https://duckduckgo.com/", SearchEngine.DUCKDUCKGO.homepageUrl)
        assertEquals("https://www.bing.com/", SearchEngine.BING.homepageUrl)
        assertEquals("https://search.brave.com/", SearchEngine.BRAVE.homepageUrl)
        assertEquals("https://www.google.com/", SearchEngine.GOOGLE.homepageUrl)
        assertEquals(
            "https://search.brave.com/search?q=hello+world",
            normalizeBrowserInput("hello world", SearchEngine.BRAVE)
        )
    }

    @Test
    fun preferredResolutionRanksBestAvailableAtOrBelowTheSelectedLimitFirst() {
        assertTrue(preferredResolutionRank("1080p", PreferredResolution.BEST) >
            preferredResolutionRank("720p", PreferredResolution.BEST))
        assertTrue(preferredResolutionRank("1080p", PreferredResolution.P1080) >
            preferredResolutionRank("720p", PreferredResolution.P1080))
        assertTrue(preferredResolutionRank("720p", PreferredResolution.P720) >
            preferredResolutionRank("480p", PreferredResolution.P720))
        assertTrue(preferredResolutionRank("480p", PreferredResolution.P720) >
            preferredResolutionRank("1080p", PreferredResolution.P720))
    }

    @Test
    fun blocklistMatchesExactAndParentDomains() {
        val hosts = setOf("ads.example", "tracker.test")
        assertTrue(HostBlocklist.matches("ads.example", hosts))
        assertTrue(HostBlocklist.matches("sub.ads.example", hosts))
        assertFalse(HostBlocklist.matches("notads.example", hosts))
    }

    @Test
    fun sessionCookiesAreRestrictedToSameOriginMedia() {
        assertTrue(isSameOrigin("https://example.com:443/video.m3u8", "https://EXAMPLE.com/page"))
        assertFalse(isSameOrigin("https://cdn.example/video.m3u8", "https://example.com/page"))
        assertFalse(isSameOrigin("http://example.com/video.mp4", "https://example.com/page"))
        assertFalse(isSameOrigin("javascript:alert(1)", "https://example.com/page"))
    }
}
