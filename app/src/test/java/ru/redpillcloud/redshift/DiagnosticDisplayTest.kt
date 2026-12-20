package ru.redpillcloud.redshift

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.redpillcloud.redshift.ui.shortenUrl

class DiagnosticDisplayTest {
    @Test fun hidesShortLegacyAndTokenLinks() {
        for (link in listOf(
            "https://example.test/sub/12345",
            "https://example.test/abc/sensitive/",
            "https://user:pass@example.test/sub/abc?query=private#fragment",
        )) assertEquals("example.test/…", shortenUrl(link))
        assertEquals("example.test:444/…", shortenUrl("https://example.test:444/sub/12345"))
    }
    @Test fun neverEchoesMalformedInputOrKey() {
        for (bad in listOf("private","https:///private","https://[bad","vpn://private","custom://private"))
            assertEquals("…", shortenUrl(bad))
    }
}
