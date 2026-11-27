package com.lumisera.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.StringReader

class HostBlocklistTest {
    @Test
    fun parsesDomainRulesAndHostsEntriesButIgnoresCommentsAndExceptions() {
        val parsed = HostBlocklist.parseRules(
            BufferedReader(
                StringReader(
                    """
                    ! EasyList comment
                    # hosts comment
                    ||ads.example^
                    ||tracker.example^${'$'}third-party
                    @@||allowed.example^
                    0.0.0.0 blocked.example alias.example
                    127.0.0.1 router.example localhost
                    ||bad_domain.example^
                    """.trimIndent()
                )
            )
        )

        assertEquals(
            setOf("ads.example", "tracker.example", "blocked.example", "alias.example", "router.example"),
            parsed
        )
    }

    @Test
    fun matchesExactAndParentDomainsWithoutMatchingSuffixLookalikes() {
        val hosts = setOf("ads.example")

        assertTrue(HostBlocklist.matches("ads.example.", hosts))
        assertTrue(HostBlocklist.matches("sub.ads.example", hosts))
        assertFalse(HostBlocklist.matches("notads.example", hosts))
    }
}
