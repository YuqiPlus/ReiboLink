package dev.linkcatch.app.extract.china

import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class BiliExtractorTest {
    private val video = "https://www.bilibili.com/video/BV1234567890"
    private val defaultDetails = """{"title":"作品","pages":[
        {"page":1,"cid":10},{"page":2,"cid":20,"part":"第二集","duration":6}
    ]}"""
    private fun extractor(
        stream: String,
        details: String = defaultDetails,
        onRequest: (HttpUrl) -> Unit = {}
    ) = BiliExtractor(OkHttpClient.Builder().addInterceptor { chain ->
        val request = chain.request()
        onRequest(request.url)
        val response = Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
        val data = when(request.url.encodedPath) {
            "/Example" -> {
                response.code(302).header("Location","https://www.bilibili.com/video/BV1234567890?p=2&share_id=test")
                "{}"
            }
            "/x/web-interface/view" -> details
            "/x/player/playurl" -> {
                assertEquals("html5",request.url.queryParameter("platform"))
                stream
            }
            else -> error("unexpected request")
        }
        response.body("""{"code":0,"data":$data}""".toResponseBody()).build()
    }.build())

    @Test fun keepsPartAndUsesOnlyTrustedFullMp4Urls() {
        val site = extractor("""{"format":"mp4720","timelength":5600,"durl":[{
            "url":"https://cdn.bilivideo.com/movie.mp4",
            "backup_url":["http://mirror.bilivideo.com/movie.mp4","https://bilivideo.com.evil.org/video.mp4"]
        }]}""") { url ->
            if (url.host == "api.bilibili.com") assertEquals("BV1234567890", url.queryParameter("bvid"))
            if (url.encodedPath == "/x/player/playurl") assertEquals("20", url.queryParameter("cid"))
        }
        val result = site.candidates(site.resolve("https://bili2233.cn/Example"))
        assertEquals(listOf("https://cdn.bilivideo.com/movie.mp4","https://mirror.bilivideo.com/movie.mp4"),
            result.map { it.url })
        assertTrue(result.all { it.isVideo && it.title.contains("P2") })
    }

    @Test fun listsSortedPartsWithoutFetchingStreamsAndReusesCidLookupForChosenParts() {
        val requests = mutableListOf<HttpUrl>()
        val details = """{"title":"教程","bvid":"BV1234567890","videos":3,"pages":[
            {"page":3,"cid":33333333333,"part":"收尾","duration":65},
            {"page":1,"cid":11,"part":"开场","duration":3},
            {"page":2,"cid":22,"part":"演示","duration":23}
        ]}"""
        val stream = """{"format":"mp4720","durl":[{"url":"https://cdn.bilivideo.com/clip.mp4"}]}"""
        val site = extractor(stream, details) { requests.add(it) }
        val link = site.resolve("$video?cid=33333333333&p=1")
        assertEquals("$video?p=3", link.toString())
        val parts = site.parts(link)
        assertEquals(listOf(1, 2, 3), parts.map { it.number })
        assertEquals(listOf("开场", "演示", "收尾"), parts.map { it.title })
        assertTrue(parts.all { it.videoTitle == "教程" })
        assertEquals(listOf(3L, 23L, 65L), parts.map { it.durationSeconds })
        assertEquals(listOf("$video?p=1", "$video?p=2", "$video?p=3"), parts.map { it.page.toString() })
        assertEquals("/x/web-interface/view", requests.single().encodedPath)
        assertEquals("教程 · P1 开场", site.candidates(parts.first().page).single().title)
        assertEquals("教程 · P3 收尾", site.candidates(parts.last().page).single().title)
        assertEquals(listOf(null, "11", "33333333333"), requests.map { it.queryParameter("cid") })
    }

    @Test fun singlePartKeepsAvIdAndHasSafeFallbacksForOptionalFields() {
        val site = extractor("{}", """{"aid":123,"pages":[{"page":1,"cid":50,"duration":-1}]}""") {
            assertEquals("123", it.queryParameter("aid"))
        }
        val url = "https://www.bilibili.com/video/av123"
        val part = site.parts(site.resolve(url)).single()
        assertEquals("$url?p=1", part.page.toString())
        assertEquals("av123", part.videoTitle)
        assertEquals("第 1 集", part.title)
        assertEquals(0L, part.durationSeconds)
    }

    @Test fun unavailableListDoesNotInventAnEpisodeAndUnknownPartNeverDefaultsToFirst() {
        val unavailable = extractor("{}", "{}")
        assertTrue(unavailable.parts(unavailable.resolve(video)).isEmpty())
        val site = extractor("{}") { assertEquals("/x/web-interface/view", it.encodedPath) }
        val missing = site.resolve("$video?p=5")
        assertThrows(IOException::class.java) { site.parts(missing) }
        assertThrows(IOException::class.java) { site.candidates(missing) }
    }

    @Test fun rejectsInconsistentOrPartialMetadataBeforeSelection() {
        for (bad in listOf(
            """{"bvid":"BV0000000001","pages":[{"page":1,"cid":10}]}""",
            """{"videos":2,"pages":[{"page":1,"cid":10}]}""",
            """{"pages":[{"page":1,"cid":10},{"page":1,"cid":20}]}""",
            """{"pages":[{"page":1,"cid":10},{"page":3,"cid":30}]}""",
            """{"pages":[{"page":1,"cid":10},{"page":2,"cid":10}]}""",
            """{"pages":[{"page":1,"cid":0}]}""",
            """{"pages":[{"page":1,"cid":10},null]}"""
        )) {
            val site = extractor("{}", bad)
            assertThrows(bad, IOException::class.java) { site.parts(site.resolve(video)) }
        }
    }

    @Test fun iframeCidOverridesPageAndAlsoSelectsFallbackPart() {
        val site = extractor("""{"format":"mp4720","timelength":6000,"durl":[
            {"url":"https://cdn.bilivideo.com/movie.mp4"}
        ]}""")
        val page = site.resolve("https://player.bilibili.com/player.html?bvid=BV1234567890&cid=20&p=1")
        assertEquals("https://www.bilibili.com/video/BV1234567890?p=2", page.toString())
        assertTrue(site.candidates(page).single().title.contains("P2"))
    }

    @Test fun missingOrUnknownCidCannotFallBackToAPotentiallyWrongPart() {
        val site = extractor("{}")
        for (id in listOf("", "bad", "0", "999", "20&cid=10")) {
            val link = "https://player.bilibili.com/player.html?bvid=BV1234567890&p=1&cid=$id"
            assertThrows(link, IOException::class.java) { site.resolve(link) }
        }
    }

    @Test fun refusesPartialItemsAndPreviews() {
        val file = """{"url":"https://cdn.bilivideo.com/movie.mp4"}"""
        listOf(
            """{"format":"mp4720","timelength":1000,"durl":[$file]}""",
            """{"format":"mp4720","cid":10,"durl":[$file]}""",
            """{"format":"mp4720","is_preview":1,"durl":[$file]}""",
            """{"format":"mp4720","is_drm":true,"durl":[$file]}""",
            """{"format":"mp4720","durl":[$file,$file]}"""
        ).forEach {
            val site = extractor(it)
            assertTrue(site.candidates(site.resolve("https://b23.tv/Example")).isEmpty())
        }
    }
}
