package dev.linkcatch.app.extract

import dev.linkcatch.app.ShareLinks
import dev.linkcatch.app.Site
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CancellationException

class MediaHostsTest {
    private val play = "https://aweme.snssdk.com/aweme/v1/play/?video_id=abc&line=0"

    @Test fun acceptsPlatformMediaOnlyAndKeepsSignedQuery() {
        val examples = mapOf(
            Site.DOUYIN to listOf("zjcdn.com", "v5-a.zjcdn.com", "v1.idouyinvod.com", "p3.douyincdn.com",
                "v1.bytecdn.net", "v2.bytevcloudvod.com", "v5-coldy.douyinvod.com", "p6.idouyinpic.com"),
            Site.REDNOTE to listOf("sns.xhscdn.net", "a.xhsrcdn.com", "a.rednotecdn.com"),
            Site.BILIBILI to listOf("a.bilivideo.cn", "a.bilivideo.net", "v.bilicdn1.com", "upos-hz-mirrorakam.akamaized.net"),
            Site.TIKTOK to listOf("v.tiktokcdn-eu.com", "p.tiktokcdn-us.com", "v.tiktokrow-cdn.com", "v.tiktokv.us"),
            Site.INSTAGRAM to listOf("a.igcdn.com", "scontent.fbcdn.net", "scontent.cdninstagram.com", "a.fbsbx.com")
        )
        for ((site, hosts) in examples) for (host in hosts) {
            val url = "https://$host/path?sig=a%2Fb%3D&b=1&b=2"
            assertEquals(url, MediaHosts.parse(site, url)?.toString())
            Site.entries.filter { it != site }.forEach { assertNull(MediaHosts.parse(it, url)) }
        }
        assertThrows(IOException::class.java) { ShareLinks.parse("https://v1.zjcdn.com/video/7700000000000000001") }
        assertNull(MediaHosts.parse(Site.BILIBILI, "https://other.akamaized.net/x"))
        assertNull(MediaHosts.parse(Site.TIKTOK, "https://whatever.edgesuite.net/x"))
    }

    private fun client(target: String, seen: MutableList<String>): OkHttpClient {
        val base = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val url = request.url.toString()
            seen.add(url)
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("OK")
                .apply {
                    if (url == play) code(302).header("Location", target) else code(200)
                }.body("test".toResponseBody()).build()
        }.build()
        return MediaHosts.client(base, Site.DOUYIN)
    }

    @Test fun followsRealisticDouyinRedirectToZJCDN() {
        val seen = mutableListOf<String>()
        val target = "https://v3-dy.zjcdn.com/video/123?sig=a%2Fb"
        client(target, seen).newCall(Request.Builder().url(play).build()).execute().use {
            assertTrue(it.isSuccessful)
        }
        assertEquals(listOf(play, target), seen)
    }

    @Test fun failsBeforeSendingRequestToUntrustedOrCrossPlatformRedirect() {
        for (url in listOf("https://zjcdn.com.evil.invalid/video", "https://notzjcdn.com/a",
            "https://p3.xhscdn.com/a", "https://user@a.zjcdn.com/x", "https://127.0.0.1/",
            "http://v1.zjcdn.com/x", "https://v1.zjcdn.com:444/x", "https://a.zjcdn.com@evil.invalid/x")) {
            val seen = mutableListOf<String>()
            assertThrows(IOException::class.java) {
                client(url, seen).newCall(Request.Builder().url(play).build()).execute().close()
            }
            assertEquals(listOf(play), seen)
        }
    }

    @Test fun blockedPrimaryRedirectUsesOneBackupAndStops() {
        val seen = mutableListOf<String>()
        val client = client("https://unknown.invalid/media", seen)
        val backup = "https://v5.zjcdn.com/a"
        val media = RemoteMedia(play, "Test", true, backupUrls = listOf(play, backup, "https://v2.zjcdn.com/b"))
        val value = media.downloadFromSources({}) { raw ->
            client.newCall(Request.Builder().url(raw).build()).execute().use { it.body!!.string() }
        }
        assertEquals("test", value)
        assertEquals(listOf(play, backup), seen)
    }

    @Test fun neverRetriesStorageErrorsOrCancellation() {
        val media = RemoteMedia(play, "Test", true, backupUrls = listOf("https://v1.zjcdn.com/x"))
        var calls = 0
        assertThrows(StorageFailure::class.java) {
            media.downloadFromSources({}) { calls++; throw StorageFailure() }
        }
        assertEquals(1, calls)
        assertThrows(CancellationException::class.java) {
            media.downloadFromSources({ throw CancellationException() }) { calls++ }
        }
        assertEquals(1, calls)
    }
}
