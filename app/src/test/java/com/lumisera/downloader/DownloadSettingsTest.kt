package com.lumisera.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DownloadSettingsTest {
    @Test
    fun mapsOnlyFoldersInsidePrimaryDownloads() {
        assertEquals("Download", downloadPathForDocumentId("primary:Download"))
        assertEquals(
            "Download/Lumisera/Movies",
            downloadPathForDocumentId("primary:Download/Lumisera/Movies")
        )
        assertNull(downloadPathForDocumentId("primary:Documents"))
        assertNull(downloadPathForDocumentId("primary:Download/../Documents"))
        assertNull(downloadPathForDocumentId("primary:Download//Movies"))
    }
}
