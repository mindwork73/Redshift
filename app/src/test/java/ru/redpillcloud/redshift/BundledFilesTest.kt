package ru.redpillcloud.redshift

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import ru.redpillcloud.redshift.service.syncBundledFile
import java.io.IOException

class BundledFilesTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun copiesReplacesAndSkipsUnchanged() {
        val target = tmp.root.resolve("geoip-ru.srs")
        assertTrue(syncBundledFile(target) { "old".byteInputStream() })
        assertFalse(syncBundledFile(target) { "old".byteInputStream() })
        assertTrue(syncBundledFile(target) { "new".byteInputStream() })
        assertEquals("new", target.readText())
    }

    @Test fun failedReadKeepsTheOldFile() {
        val target = tmp.root.resolve("geoip-ru.srs").apply { writeText("old") }
        assertFalse(syncBundledFile(target) { throw IOException("no asset") })
        assertEquals("old", target.readText())
    }
}
