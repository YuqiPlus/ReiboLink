package dev.linkcatch.app.extract.china

import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ChinaExtractorTest {
    private val dyId = "7700000000000000001"
    private val xhsId = "6abcdef00000000000000001"

    private fun douyin(item: String) = """
        <script>window._ROUTER_DATA = {"loaderData":{"note_layout":null,
          "note_(id)\u002Fpage":{"videoInfoRes":{"item_list":[
           {"aweme_id":"0000000000000000000","desc":"推荐内容"},
           {"aweme_id":"$dyId","desc":"日落","video":{"play_addr":{
            "url_list":["https://aweme.snssdk.com/aweme/v1/playwm/?video_id=movie&line=0"]
           }}$item}
          ]}}},"errors":null}</script>
    """.trimIndent()

    @Test fun slideshowTakesImagesInOrderInsteadOfBackgroundMusicOrDownloadUrls() {
        val html = douyin(""","images":[
            {"url_list":["https://p3.douyinpic.com/first.webp","https://p3.douyinpic.com/backup.webp"],
             "thumb_image":{"url_list":["https://p3.douyinpic.com/thumbnail.webp"]},
             "download_url_list":["https://p3.douyinpic.com/logo.webp"]},
            {"url_list":["//p3.douyinpic.com/second.webp"]}
        ]""")
        val media = parseDouyin(html, dyId)
        assertEquals(listOf("first.webp", "second.webp"), media.map { it.url.substringAfterLast('/') })
        assertEquals("https://p3.douyinpic.com/thumbnail.webp", media.first().thumbnailUrl)
        assertEquals(listOf("https://p3.douyinpic.com/backup.webp"), media.first().backupUrls)
        assertTrue(media.all { !it.isVideo && it.title == "日落" })
    }

    @Test fun douyinVideoUsesPlaybackEndpointAndChecksRequestedPost() {
        val html = douyin(""","images":null""")
        val video = parseDouyin(html, dyId).single()
        assertTrue(video.isVideo)
        assertEquals("https://aweme.snssdk.com/aweme/v1/play/?video_id=movie&line=0", video.url)
        assertEquals(listOf("https://aweme.snssdk.com/aweme/v1/play/?video_id=movie&line=1",
            "https://www.iesdouyin.com/aweme/v1/play/?video_id=movie&line=0"), video.backupUrls)
        assertThrows(IOException::class.java) { parseDouyin(html, "another") }
    }

    @Test fun douyinRetainsTrustedAlternativesAsOneVideoWithoutRewritingSignedUrls() {
        val html = douyin("").replace(
            """"https://aweme.snssdk.com/aweme/v1/playwm/?video_id=movie&line=0"""",
            """"https://v.zjcdn.com.evil.invalid/x","//v1.zjcdn.com/a?t=a%2Fb&line=0",
                "https://v1.zjcdn.com/a?t=a%2Fb&line=0","https://v2.idouyinvod.com/b"""")
        assertEquals(listOf("https://v1.zjcdn.com/a?t=a%2Fb&line=0", "https://v2.idouyinvod.com/b"),
            parseDouyin(html, dyId).single().urls)
    }

    @Test fun mobileNoteKeepsSignedImageParametersAndSkipsThumbnails() {
        val html = """
            <script>window.__INITIAL_STATE__={"extra":undefined,"noteData":{"data":{"noteData":{
             "noteId":"$xhsId","title":"夏天 undefined","imageList":[
              {"infoList":[{"imageScene":"H5_PRV","url":"https://sns.xhscdn.com/t.jpg"},
                           {"imageScene":"WB_DFT","url":"http:\u002F\u002Fsns.xhscdn.com/photos/1.jpg?t=foo%2Fbar"}]},
              {"url":"//sns.xhscdn.com/2.jpg"}]}}}}</script>
        """
        val media = parseRedNote(html, xhsId)
        assertEquals(2, media.size)
        assertEquals("夏天 undefined", media.first().title)
        assertEquals("https://sns.xhscdn.com/photos/1.jpg?t=foo%2Fbar", media.first().url)
        assertEquals("https://sns.xhscdn.com/t.jpg", media.first().thumbnailUrl)
        assertFalse(media.last().isVideo)
        assertEquals("https://sns.xhscdn.com/2.jpg", media.last().url)
    }

    @Test fun mobileNoteUsesPublicAssetIdInsteadOfTheH5LogoPreview() {
        val html = """
            <script>window.__INITIAL_STATE__={"noteData":{"data":{"noteData":{
              "noteId":"$xhsId","imageList":[
               {"fileId":"notes_pre_post/1234567890abcdef","url":"//sns.xhscdn.com/1!h5_1080jpg"},
               {"url":"https://sns.xhscdn.com/time/sign/notes_pre_post/1234567890fedcba!h5_1080jpg"}
              ]}}}}</script>
        """
        val result = parseRedNote(html, xhsId)
        assertEquals("https://ci.xiaohongshu.com/notes_pre_post/1234567890abcdef?imageView2/format/jpg", result.first().url)
        assertEquals("https://ci.xiaohongshu.com/notes_pre_post/1234567890fedcba?imageView2/format/jpg", result.last().url)
    }

    @Test fun desktopNoteChoosesMatchingVideoInsteadOfCoverOrRecommendations() {
        val html = """
            <script>window.__INITIAL_STATE__ = {"note":{"noteDetailMap":{
             "another":{"note":{}},
             "$xhsId":{"note":{"type":"video","desc":"音乐","imageList":[{"url":"//sns.xhscdn.com/cover.jpg"}],
              "video":{"media":{"stream":{"h264":[
                {"height":1080,"streamType":259,"masterUrl":"//sns.xhscdn.com/mini-app-with-logo.mp4"},
                {"height":360,"masterUrl":"//sns.xhscdn.com/small.mp4"},
                {"height":720,"masterUrl":"//sns.xhscdn.com/video.mp4",
                 "backupUrls":["//video.rednotecdn.com/movie.mp4","//p.xhscdn.net.evil.invalid/movie.mp4"]}
              ]}}}}}
            }}};</script>
        """
        val media = parseRedNote(html, xhsId).single()
        assertTrue(media.isVideo)
        assertEquals("https://sns.xhscdn.com/video.mp4", media.url)
        assertEquals(listOf("https://video.rednotecdn.com/movie.mp4", "https://sns.xhscdn.com/small.mp4"), media.backupUrls)
        assertEquals("音乐", media.title)
    }

    @Test fun videoUsesOriginFromEmbeddedMediaV2() {
        val html = """
            <script>window.__INITIAL_STATE__={"noteData":{"data":{"noteData":{
              "noteId":"$xhsId","type":"video","video":{
                "mediaV2":"{\"consumer\":{\"originVideoKey\":\"stream/original.mp4\"}}"
              }}}}}</script>
        """
        val video = parseRedNote(html, xhsId).single()
        assertTrue(video.isVideo)
        assertEquals("https://sns-video-bd.xhscdn.com/stream/original.mp4", video.url)
    }

    @Test fun missingPagesAndUntrustedMediaFailExplicitly() {
        assertThrows(IOException::class.java) { parseRedNote("<title>登录</title>", xhsId) }
        val html = douyin(""","images":[{"url_list":["https://douyinpic.com.evil.invalid/x.jpg"]}]""")
        assertThrows(IOException::class.java) { parseDouyin(html, dyId) }
        assertThrows(IOException::class.java) { parseDouyin("<script>window._ROUTER_DATA={}</script>", dyId) }
    }

    @Test fun shortLinkIsUpgradedAndUnsafeRedirectNeverRequested() {
        val seen = mutableListOf<String>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            seen.add(request.url.toString())
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("Found")
                .code(302).header("Location", "https://www.xiaohongshu.com.evil.invalid/")
                .body("".toResponseBody()).build()
        }.build()
        val extractor = ChinaExtractor(client)
        assertThrows(IOException::class.java) { extractor.extract("http://xhslink.com/o/abc") }
        assertThrows(IOException::class.java) { extractor.extract("https://user@v.douyin.com/abc") }
        assertEquals(listOf("https://xhslink.com/o/abc"), seen)
    }

    @Test fun slidesRedirectUsesNoteSharePageAndReloadsGuestShell() {
        val seen = mutableListOf<String>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            seen.add(request.url.toString())
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("OK").apply {
                if (seen.size == 1) {
                    code(302).header("Location", "https://www.iesdouyin.com/share/slides/$dyId/")
                        .body("".toResponseBody())
                } else if (seen.size == 2) {
                    code(200).body("""<script>window._ROUTER_DATA={"itemId":"$dyId"}</script>""".toResponseBody())
                } else {
                    code(200).body(douyin("").toResponseBody())
                }
            }.build()
        }.build()
        assertTrue(ChinaExtractor(client).extract("https://v.douyin.com/abc/").single().isVideo)
        assertEquals(3, seen.size)
        assertEquals("https://www.iesdouyin.com/share/note/$dyId/", seen.last())
    }

    @Test fun redShortLinkCanRedirectViaAProfileAndRetainSignedParameters() {
        val seen = mutableListOf<String>()
        val query = "xsec_token=A%2FB%3D&xsec_source=pc_user"
        val html = """
            <script>window.__INITIAL_STATE__={"noteData":{"data":{"noteData":{
                "noteId":"$xhsId","imageList":[{"url":"https://sns.xhscdn.com/1.jpg"}]
            }}}}</script>
        """
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            seen.add(request.url.toString())
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("OK").apply {
                if (seen.size == 1) {
                    code(302).header("Location", "//www.xiaohongshu.com/user/profile/author/$xhsId?$query")
                        .body("".toResponseBody())
                } else {
                    code(200).body(html.toResponseBody())
                }
            }.build()
        }.build()
        val url = "https://xhslink.cn/o/abc"
        val item = ChinaExtractor(client).extract(url).single()
        assertEquals("https://sns.xhscdn.com/1.jpg", item.url)
        assertEquals(listOf(url, "https://www.xiaohongshu.com/discovery/item/$xhsId?$query"), seen)
    }

    @Test fun rejectsRedirectsToAnotherSiteOrWorkBeforeRequestingIt() {
        for (location in listOf(
            "https://www.xiaohongshu.com/explore/$xhsId",
            "/share/video/7700000000000000002/",
            "https://www.iesdouyin.com:8443/share/video/$dyId/",
        )) {
            val seen = mutableListOf<String>()
            val client = OkHttpClient.Builder().addInterceptor { chain ->
                val request = chain.request()
                seen.add(request.url.toString())
                Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("Found")
                    .code(302).header("Location", location).body("".toResponseBody()).build()
            }.build()
            assertThrows(IOException::class.java) {
                ChinaExtractor(client).extract("https://www.douyin.com/jingxuan?modal_id=$dyId")
            }
            assertEquals(listOf("https://www.iesdouyin.com/share/video/$dyId/?modal_id=$dyId"), seen)
        }
    }
}
