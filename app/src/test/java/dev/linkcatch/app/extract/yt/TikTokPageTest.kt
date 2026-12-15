package dev.linkcatch.app.extract.yt

import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class TikTokPageTest {
    private val id = "7123456789012345678"
    private val high = "https://v16-webapp-prime.tiktok.com/source?token=a%2Fb"
    private val backup = "https://v19-webapp-prime.tiktok.com/another"
    private fun html(video: String, status: Int = 0) = """
        <script type='application/json' id='__UNIVERSAL_DATA_FOR_REHYDRATION__'>
        {"__DEFAULT_SCOPE__":{"webapp.video-detail":{"statusCode":$status,"itemInfo":{"itemStruct":{
          "id":"$id","desc":"旅行","video":{$video}
        }}}}}
        </script>
    """.trimIndent()

    @Test fun ranksPlaybackStreamsAndNeverChoosesDownload() {
        val data = html("""
            "downloadAddr":"https://v16-webapp-prime.tiktok.com/logo",
            "playAddr":"$backup",
            "bitrateInfo":[
              {"Bitrate":500,"PlayAddr":{"UrlKey":"h264_540p","UrlList":["$backup"]}},
              {"Bitrate":1500,"PlayAddr":{"UrlKey":"h264_720p","UrlList":["$high","https://tiktok.com.example.org/a"]}},
              {"Bitrate":2000,"PlayAddr":{"UrlKey":"bytevc1_1080p","UrlList":["https://v16.tiktok.com/media-video-hvc1/"]}}
            ]
        """)
        val items = TikTokPage(OkHttpClient()).parse(data,id)
        assertEquals(listOf(high, backup), items.map { it.url })
        assertTrue(items.all { it.title == "旅行" && it.isVideo && it.headers["Referer"] == "https://www.tiktok.com/" })
    }

    @Test fun rejectsUnavailableDifferentOrUntrustedPosts() {
        val page = TikTokPage(OkHttpClient())
        for (data in listOf(
            html(""""playAddr":"$high"""", 10222),
            html(""""playAddr":"$high"""").replace(id, "999"),
            html(""""downloadAddr":"$backup""""),
            html(""""playAddr":"https://evil.org/media""""),
            html(""""playAddr":"http://v16.tiktok.com/media""""),
            "<html>login</html>"
        )) assertThrows(IOException::class.java) { page.parse(data, id) }
    }

    @Test fun onlyFollowsValidatedTikTokShortLinks() {
        val calls = mutableListOf<String>()
        var target = "https://www.tiktok.com/@user/video/$id"
        val page = TikTokPage(OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            calls.add(request.url.host)
            val response = Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("OK")
            if (request.url.host == "vt.tiktok.com") {
                response.code(301).header("Location", target).body("".toResponseBody()).build()
            } else {
                response.code(200).body(html(""""playAddr":[{"src":"$high"}]""").toResponseBody()).build()
            }
        }.build())
        assertEquals(high, page.extract("https://vt.tiktok.com/Example/").single().url)
        assertEquals(listOf("vt.tiktok.com", "www.tiktok.com"), calls)
        target = "https://www.tiktok.com.evil.org/@user/video/$id"
        assertThrows(IOException::class.java) { page.extract("https://vt.tiktok.com/Example/") }
        assertEquals(3, calls.size)
    }
}
