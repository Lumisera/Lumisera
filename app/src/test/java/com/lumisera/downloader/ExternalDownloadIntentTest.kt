package com.lumisera.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExternalDownloadIntentTest {
    @Test
    fun extractsFirstHttpUrlFromSharedText() {
        assertEquals(
            "https://example.com/archive.zip?token=abc",
            extractSharedDownloadUrl("Download this: https://example.com/archive.zip?token=abc. Thanks!")
        )
    }

    @Test
    fun extractsMagnetUrlFromSharedText() {
        assertEquals(
            "magnet:?xt=urn:btih:abcdef&dn=Example",
            extractSharedDownloadUrl("Torrent magnet:?xt=urn:btih:abcdef&dn=Example")
        )
    }

    @Test
    fun returnsNullWhenSharedTextHasNoDownloadUrl() {
        assertNull(extractSharedDownloadUrl("Just a shared page title"))
    }
}
