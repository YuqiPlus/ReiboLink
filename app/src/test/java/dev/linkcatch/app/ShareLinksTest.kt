package dev.linkcatch.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class ShareLinksTest {
    @Test fun copiedTextAndMarkdownBatch() {
        val input = "7.97 复制打开抖音，看看【分享的图文作品】 https://v.douyin.com/AbC123/ 01/09 K@W.zT :5pm pqe:/ ，" +
            "[http://xhslink.com/o/Example123](http://xhslink.com/o/Example123)这是小红书"
        assertEquals(listOf(
            ShareLink(Site.DOUYIN, "https://v.douyin.com/AbC123/"),
            ShareLink(Site.REDNOTE, "https://xhslink.com/o/Example123")
        ), ShareLinks.parse(input))
    }

    @Test fun preservesNoteSignatureButStripsPunctuationAndFragment() {
        val url = "https://www.xiaohongshu.com/explore/6123456789abcdef01234567?xsec_token=A%2BB%3D&xsec_source=pc_share"
        assertEquals(url, ShareLinks.parse("分享【" + url + "#top】！").single().url)
    }

    @Test fun rejectsUntrustedUrls() {
        for (url in listOf("file:///abc", "http://localhost:8080/", "https://douyin.com.example.org/a",
            "https://user@xhslink.com/abc", "https://youtube.com/playlist?list=foo", "https://douyin.com:8000/a")) {
            assertThrows(IOException::class.java) { ShareLinks.parse(url) }
        }
    }

    @Test fun enforcesBatchLimit() {
        assertThrows(IOException::class.java) {
            ShareLinks.parse((1..11).joinToString(" ") { "https://v.douyin.com/$it/" })
        }
    }

    @Test fun escapedTextProtocolRelativePlayersAndEncodedUrls() {
        val input = """推荐👉HTTPS:\/\/V.DOUYIN.COM\/AbC123\/复制打开，
            <iframe src="//player.bilibili.com/player.html?aid=123&amp;p=2"></iframe>
            小红书【xhslink.com/o/Abc123】 https%3A%2F%2Fyoutu.be%2Fabcdefgh-_1%3Fsi%3Dtest
            www.bilibili.com/video/av123?name=text\u0026p=2,https://m.twitter.com/user/status/123😃
            <a href="https://www.bilibili.com/video/av123?name=test&#x26;p=2">同一分集</a>
        """.trimIndent()
        val parsed = ShareLinks.parse(input)
        assertEquals(listOf(
            "https://v.douyin.com/AbC123/",
            "https://www.bilibili.com/video/av123?p=2",
            "https://xhslink.com/o/Abc123",
            "https://www.youtube.com/watch?v=abcdefgh-_1",
            "https://x.com/user/status/123"
        ), parsed.map { it.url })
        assertEquals(parsed, ShareLinks.parse(parsed.joinToString("\n") { it.url }))
    }

    @Test fun eightPlatformBatchSurvivesServiceReparse() {
        val note = "6123456789abcdef01234567"
        val input = listOf(
            "分享抖音：www.douyin.com/search/彩虹?modal_id=7123456789123456789",
            "REDNOTE.com/zh/discovery/item/$note?xsec_token=b%2Bc%3D",
            "https://m.instagram.com/creator/reels/ABC-123/embed/",
            "youtu.\u200Bbe/abcdefgh-_1",
            "//player.bilibili.com/player.html?bvid=BV1abcdefgh9&amp;page=2",
            "https://www.tiktokv.com/share/video/7123456789123456789/",
            "mobile.twitter.com/i/web/status/12345",
            "vimeo.com/channels/staffpicks/12345678"
        )
        val parsed = ShareLinks.parse(input.joinToString("，"))
        assertEquals(Site.entries.toList(), parsed.map { it.site })
        assertEquals(parsed, ShareLinks.parse(parsed.joinToString("\n") { it.url }))
    }

    @Test fun separatesLinksJoinedByChineseTextWithoutLosingSearchTerms() {
        val text = "先看https://v.douyin.com/Abcd1/这是另一个xhslink.com/o/aBc2点这里" +
            "https://www.douyin.com/search/晚霞?keyword=晚霞&modal_id=7123456789123456789复制打开"
        val parsed = ShareLinks.parse(text)
        assertEquals(listOf(Site.DOUYIN, Site.REDNOTE, Site.DOUYIN), parsed.map { it.site })
        assertEquals("https://v.douyin.com/Abcd1/", parsed.first().url)
        assertEquals("https://xhslink.com/o/aBc2", parsed[1].url)
        assertEquals(true, parsed.last().url.contains("/share/video/7123456789123456789/"))
        assertEquals(parsed, ShareLinks.parse(parsed.joinToString("\n") { it.url }))
    }

    @Test fun dedupesAliasesWithoutDroppingTokenOrPartOrVideoIndex() {
        val id = "7123456789123456789"
        val note = "6123456789abcdef01234567"
        val signed = "https://www.xiaohongshu.com/discovery/item/$note?xsec_token=A%2BB%3D%2F&xsec_source=pc_share"
        val input = listOf(
            "xiaohongshu.com/explore/$note", "www.douyin.com/?modal_id=$id",
            "instagram.com/p/Abc123/", "instagram.com/author/reels/Abc123",
            "bilibili.com/video/av123", "bilibili.com/video/av123?p=1", "bilibili.com/video/av123?p=2",
            "x.com/a/status/123/video/2", "twitter.com/i/web/status/123/video/2", "x.com/a/status/123/video/3",
            "tiktok.com/embed/v2/$id", "www.tiktok.com/@creator/video/$id",
            "vimeo.com/123", "player.vimeo.com/video/123?h=deadbeef&autoplay=1",
            "www.douyin.com/note/$id", signed,
        )
        val urls = ShareLinks.parse(input.joinToString(" ")).map { it.url }
        assertEquals(listOf(
            signed, "https://www.iesdouyin.com/share/note/$id/", "https://www.instagram.com/p/Abc123/",
            "https://www.bilibili.com/video/av123", "https://www.bilibili.com/video/av123?p=2",
            "https://x.com/a/status/123/video/2", "https://x.com/a/status/123/video/3",
            "https://www.tiktok.com/@creator/video/$id/", "https://player.vimeo.com/video/123?h=deadbeef&autoplay=1"
        ), urls)
    }

    @Test fun ignoresMalformedUrlsButKeepsTheNextRealLink() {
        val valid = "https://youtu.be/abcdefgh-_1"
        for (bad in listOf(
            "ftp://youtu.be/abcdefgh-_1", "https://example.org/?q=$valid",
            "https://user@youtu.be/abcdefgh-_1", "evil.youtu.be/abcdefgh-_1",
            "http://example.org/www.youtube.com/watch?v=abcdefgh-_1",
            "evil.example/redirect?next=//youtu.be/abcdefgh-_1",
            "www.youtube.com.example.org/watch?v=abcdefgh-_1",
            "https%3A%2F%2Fyoutu.be%2Fabcdefgh-_1%ZZ",
            "https://xhslink.com:8123/o/abc", "https://unknown.douyin.com/video/7123456789123456789"
        )) {
            assertThrows(bad, IOException::class.java) { ShareLinks.parse(bad) }
            assertEquals(Site.REDNOTE, ShareLinks.parse("$bad；xhslink.com/o/abc").single().site)
        }
    }
}
