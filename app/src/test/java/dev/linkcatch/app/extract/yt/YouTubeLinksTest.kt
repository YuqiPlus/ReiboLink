package dev.linkcatch.app.extract.yt

import dev.linkcatch.app.ShareLinks
import dev.linkcatch.app.Site
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class YouTubeLinksTest {
    private val id = "xYz_12345-6"
    private val expected = "https://www.youtube.com/watch?v=$id"

    @Test fun normalizesMobileMusicEmbedsAndWatchLinksIntoOneVideo() {
        val variants = listOf(
            "youtu.be/$id?si=foo", "WWW.YOUTU.BE/$id/",
            "https://m.youtube.com/watch?feature=share&v=$id&t=12",
            "music.youtube.com/watch?list=PL123&v=$id", "www.youtube.com/watch/$id",
            "youtube.com/shorts/$id?feature=share", "https://youtube.com/live/$id",
            "gaming.youtube.com/watch?v=$id", "http://www.youtube.com/v/$id",
            "//www.youtube.com/embed/$id?start=11", "youtube-nocookie.com/embed/$id",
            "https://www.youtube-nocookie.com/embed/$id?rel=0",
            "https://m.youtube.com/#/watch?v=$id", "www.youtube.com/#!watch?v=$id",
            "https://www.youtube.com/attribution_link?a=ab&u=%2Fwatch%3Fv%3D$id%26feature%3Dshare",
            "https://youtube.com/redirect?q=https%3A%2F%2Fyoutu.be%2F$id",
        )
        for (input in variants) {
            val link = ShareLinks.parse(input).single()
            assertEquals(input, Site.YOUTUBE, link.site)
            assertEquals(input, expected, link.url)
        }
        assertEquals(expected, ShareLinks.parse(variants.joinToString(" ")).single().url)
    }

    @Test fun noArbitraryRedirectsUnrelatedPagesOrAmbiguousVideos() {
        listOf(
            "youtube.com/@creator/live", "m.youtube.com/playlist?list=PL123",
            "youtube.com/watch?v=$id&v=abcdefghijk", "youtu.be/$id/other",
            "youtube.com/embed/videoseries?list=123", "youtube.com/clip/$id",
            "youtube-nocookie.com/shorts/$id", "evil.youtube.com/watch?v=$id",
            "youtube.com/redirect?q=https://example.org/watch?v=$id",
            "youtube.com/attribution_link?u=%2F%2Fuser%40youtu.be%2F$id",
            "youtube.com/redirect?q=http%3A%2F%2Fyoutu.be%3A1234%2F$id",
            "youtube.com/redirect?q=%2Fredirect%3Fq%3D%252Fwatch%253Fv%253D$id"
        ).forEach { url ->
            assertThrows(url, IOException::class.java) { ShareLinks.parse(url) }
        }
    }
}
