package dev.linkcatch.app.extract.yt

import dev.linkcatch.app.ShareLinks
import dev.linkcatch.app.Site
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

class VideoLinksTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun escapedBiliAndRepeatedTikTokWithPunctuation() {
        val text = """[分享视频-bilibili] https\://bili2233.cn/Example123，[https://vt.tiktok.com/ZExample/，](https://vt.tiktok.com/ZExample/，)试试"""
        val results = ShareLinks.parse(text)
        assertEquals(listOf(Site.BILIBILI, Site.TIKTOK), results.map { it.site })
        assertEquals("https://bili2233.cn/Example123", results.first().url)
        assertEquals("https://vt.tiktok.com/ZExample/", results.last().url)
        assertEquals(results, ShareLinks.parse(results.joinToString("\n") { it.url }))
    }

    @Test fun redirectKeepsCorrectPartAndDropsTracking() {
        val link = "https://bili2233.cn/Example123".toHttpUrl()
        val steps = mutableListOf<String>()
        val output = BiliLinks.resolve(link) {
            steps.add(it.host)
            if (it.host == "bili2233.cn") "https://b23.tv/Example123"
            else "https://m.bilibili.com/video/BV1234567890/?share_source=foo&p=2&share_session_id=secret"
        }
        assertEquals(listOf("bili2233.cn", "b23.tv"), steps)
        assertEquals("https://www.bilibili.com/video/BV1234567890?p=2", output.toString())
        assertEquals(output, mediaLink(output.toString()))
        assertEquals("https://www.bilibili.com/video/av123", mediaLink("http://bilibili.com/video/av123/").toString())
    }

    @Test fun rejectsForeignHostsLoopsAndInvalidParts() {
        val link = "https://b23.tv/abc".toHttpUrl()
        for (url in listOf("https://localhost/video/av123", "https://www.bilibili.com.example.org/video/av123",
            "https://user@www.bilibili.com/video/av123", "https://www.bilibili.com:9443/video/av123",
            "https://www.bilibili.com/video/av123?p=invalid", "https://b23.tv/abc",
            "https://www.bilibili.com/bangumi/play/ep123")) {
            assertThrows(IOException::class.java) { BiliLinks.resolve(link) { url } }
        }
    }

    @Test fun biliPagePlayerAndFestivalSelectTheSamePart() {
        val expected = "https://www.bilibili.com/video/BV1AbCdE1234?p=2"
        val variants = listOf(
            "http://m.bilibili.com/video/bv1AbCdE1234/?p=02&share_id=test",
            "https://www.bilibili.com/festival/summer?from=home&bvid=BV1AbCdE1234&p=2",
            "https://player.bilibili.com/player.html?aid=123&bvid=BV1AbCdE1234&page=2&autoplay=1",
            "https://player.bilibili.com/player.html?bvid=BV1AbCdE1234&p=2#t=3"
        )
        assertEquals(listOf(expected), ShareLinks.parse(variants.joinToString("\n")).map { it.url })
        assertEquals(expected, mediaLink(expected).toString())
        for (url in listOf("https://player.bilibili.com/player.html?aid=123&page=4",
            "https://bilibili.com/video/AV123/index_4.html",
            "https://m.bilibili.com/video/av123.html?p=4")) {
            assertEquals("https://www.bilibili.com/video/av123?p=4", mediaLink(url).toString())
        }
    }

    @Test fun shortUrlRetainsPartEvenIfRedirectOmitsIt() {
        val result = BiliLinks.resolve("https://b23.tv/BV1AbCdE1234?p=2&share_source=copy".toHttpUrl()) {
            "https://www.bilibili.com/video/BV1AbCdE1234?from=share"
        }
        assertEquals("https://www.bilibili.com/video/BV1AbCdE1234?p=2", result.toString())
    }

    @Test fun invalidMediaOrAmbiguousPartIsNotTreatedAsPartOne() {
        for (url in listOf(
            "https://www.bilibili.com/video/av123?p=1&p=2",
            "https://www.bilibili.com/video/av123?p",
            "https://www.bilibili.com/video/av123?cid=0&p=2",
            "https://player.bilibili.com/player.html?bvid=BV1234567890&page=-1",
            "https://player.bilibili.com/player.html?aid=123&episodeId=456",
            "https://player.bilibili.com/player.html?cid=123",
            "https://space.bilibili.com/video/av123",
            "https://other.b23.tv/abc",
            "https://player.bilibili.com/video/av123"
        )) assertThrows(url, IOException::class.java) { mediaLink(url) }
    }

    @Test fun tiktokExcludesMarkedFormatsEvenInFallback() {
        val format = videoRequest(mediaLink("https://vt.tiktok.com/ZExample/"), temp.root).getOption("-f")!!
        assertTrue(format.split('/').all { it.contains("[format_note!*=?watermarked]") })
        assertFalse(videoRequest(mediaLink("https://youtu.be/abcdefgh-_1"), temp.root).getOption("-f")!!.contains("watermarked"))
        assertTrue(videoError("Requested format is not available", true).contains("无水印"))
    }

    @Test fun normalizesXLegacyAndIndexedPosts() {
        val x = mediaLink("https://mobile.twitter.com/user/status/123456789/video/2?s=46&t=secret")
        assertEquals("https://x.com/user/status/123456789/video/2", x.toString())
        val request = videoRequest(x, temp.root)
        assertEquals("twitter:api=syndication", request.getOption("--extractor-args"))
        assertTrue(request.getOption("-f")!!.startsWith("b[protocol=https][ext=mp4]/"))
        assertEquals("https://x.com/i/web/status/12345", mediaLink("https://x.com/i/web/status/12345?s=20").toString())
        assertThrows(IOException::class.java) { mediaLink("https://x.com/user/status/not-a-number") }
        assertThrows(IOException::class.java) { mediaLink("https://x.com/user") }
    }

    @Test fun twitterCardsAndStatusAliasesUseTheOriginalTweetId() {
        val variants = listOf(
            "https://m.twitter.com/statuses/12345",
            "https://www.twitter.com/i/videos/tweet/12345",
            "https://mobile.x.com/i/videos/12345",
            "https://twitter.com/i/cards/tfw/v1/12345",
            "https://x.com/i/status/12345",
            "https://x.com/i/web/status/12345?s=46"
        )
        assertEquals(listOf("https://x.com/i/web/status/12345"),
            ShareLinks.parse(variants.joinToString("\n")).map { it.url })
        assertEquals("https://x.com/Name_1/status/12345/video/3",
            mediaLink("https://www.x.com/Name_1/statuses/12345/video/3/?s=20").toString())
        assertEquals("https://x.com/i/web/status/12345/video/2",
            mediaLink("https://m.x.com/i/status/12345/video/2").toString())
        for (url in listOf("https://ads.x.com/user/status/12345",
            "https://invalid.twitter.com/user/status/12345",
            "https://twitter.com/user/status/12345/photo/1",
            "https://x.com/user/status/12345/video/0")) {
            assertThrows(url, IOException::class.java) { mediaLink(url) }
        }
    }

    @Test fun publicVimeoPlayerAndExistingPaths() {
        val url = mediaLink("https://vimeo.com/12345678/?h=123abc")
        assertEquals("https://player.vimeo.com/video/12345678?h=123abc",url.toString())
        assertEquals(url, mediaLink(url.toString()))
        assertNull(videoRequest(url,temp.root).getOption("--extractor-args"))
        assertEquals("/12345678/abc",mediaLink("https://vimeo.com/12345678/abc").encodedPath)
        assertThrows(IOException::class.java) { ShareLinks.parse("https://vimeo.com/channels/staffpicks") }
    }

    @Test fun vimeoUsesTheVideoIdInsideChannelsGroupsAndShowcases() {
        val variants = listOf(
            "https://www.vimeo.com/22439234?share=copy",
            "https://vimeo.com/moogaloop.swf?clip_id=22439234",
            "https://vimeo.com/play_redirect_hls?clip_id=22439234",
            "https://vimeo.com/channels/staffpicks/22439234/",
            "https://vimeo.com/groups/travelhd/videos/22439234",
            "https://vimeo.com/album/2632481/video/22439234",
            "https://vimeo.com/showcase/3253534/video/22439234",
            "https://player.vimeo.com/video/22439234"
        )
        assertEquals(listOf("https://player.vimeo.com/video/22439234"),
            ShareLinks.parse(variants.joinToString("\n")).map { it.url })
        assertEquals("https://player.vimeo.com/video/22439234?h=abcdef1234&badge=0",
            mediaLink("https://player.vimeo.com/video/22439234?h=abcdef1234&badge=0&utm_source=test").toString())
        assertEquals("https://vimeo.com/22439234/abcdef1234",
            mediaLink("https://www.vimeo.com/22439234/abcdef1234?share=copy").toString())
        for (url in listOf("https://invalid.vimeo.com/22439234",
            "https://player.vimeo.com/album/123/video/22439234",
            "https://vimeo.com/showcase/3253534/embed", "https://vimeo.com/album/2632481",
            "https://vimeo.com/event/1234", "https://vimeo.com/ondemand/1234")) {
            assertThrows(url, IOException::class.java) { mediaLink(url) }
        }
    }
}
