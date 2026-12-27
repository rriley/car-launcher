package info.vsecurity.carlauncher

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatesTest {
    @Test
    fun comparesVersionsByNumber() {
        assertTrue(Updates.isNewer("0.6.3", "0.6.2"))
        assertTrue(Updates.isNewer("0.6.10", "0.6.9"))
        assertTrue(Updates.isNewer("1.0", "0.9.9"))
        assertTrue(Updates.isNewer("0.6.2.1", "0.6.2"))
        assertFalse(Updates.isNewer("0.6.2", "0.6.2"))
        assertFalse(Updates.isNewer("0.7", "0.7.0"))
        assertFalse(Updates.isNewer("0.6.9", "0.6.10"))
        assertFalse(Updates.isNewer("nonsense", "0.6.2"))
    }

    @Test
    fun notesLoseTheirMarkdown() {
        assertEquals(
            "New\n• See INSTALL.md for more\n• Tap the speed",
            Updates.plainNotes("## New\r\n- See [INSTALL.md](https://example.com/a) for **more**\r\n* Tap the `speed`\r\n"),
        )
    }

    @Test
    fun checksTheDownload() {
        val file = File.createTempFile("update", ".apk")
        try {
            file.writeText("abc")
            val sha = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
            fun complete(size: Long, sha256: String?) =
                Updates.isComplete(Release("1", "", "", size, sha256), file)
            assertTrue(complete(3, sha))
            assertTrue(complete(3, null))
            assertFalse(complete(4, sha))
            assertFalse(complete(3, sha.replace('b', 'c')))
        } finally {
            file.delete()
        }
    }
}
