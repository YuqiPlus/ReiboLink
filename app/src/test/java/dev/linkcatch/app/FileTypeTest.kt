package dev.linkcatch.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

class FileTypeTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun fileHeaderTakesPrecedenceOverSuffix() {
        val file = tmp.newFile("post.mp4")
        file.writeText("RIFFxxxxWEBPVP8X")
        assertEquals("image/webp", identify(file).mime)
        file.writeText("xxxxftypisom")
        assertEquals("video/mp4", identify(file).mime)
        file.writeText("xxxxftypavif")
        assertEquals("image/avif", identify(file).mime)
    }

    @Test fun rejectsHtmlOrEmptyFile() {
        val file = tmp.newFile("post.jpg")
        assertThrows(IOException::class.java) { identify(file) }
        file.writeText("<html>error 403</html>")
        assertThrows(IOException::class.java) { identify(file) }
    }
}
