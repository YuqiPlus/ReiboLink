package dev.linkcatch.app.extract.yt

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class SocialLinksTest {
    private val id = "7123456789012345678"
    private val first = "https://p16-static.tiktokcdn.com/one?key=a%2Fb"
    private val second = "https://p19-static.tiktokcdn.com/two"

    @Test fun instagramPostAndEmbedForms() {
        val cases = mapOf(
            "instagr.am/p/A_b-c/" to "p/A_b-c",
            "www.instagram.com/me.12/p/A_b-c/embed/captioned/" to "p/A_b-c",
            "m.instagram.com/reels/A_b-c/embed/" to "reel/A_b-c",
            "instagram.com/creator/reel/A_b-c" to "reel/A_b-c",
            "instagram.com/tv/A_b-c/" to "tv/A_b-c",
            "www.instagram.com/share/A_b-c/" to "share/A_b-c",
            "instagram.com/share/reel/A_b-c" to "share/reel/A_b-c"
        )
        for ((path, post) in cases) {
            val link = instagramLink("https://$path?igsh=example#fragment".toHttpUrl())
            assertEquals("https://www.instagram.com/$post/", link.toString())
            assertEquals(link, instagramLink(link))
        }
    }

    @Test fun rejectsInstagramNavigationLinksAndBadHosts() {
        for (path in listOf(
            "instagram.com/name/", "instagram.com/reels/audio/12345", "instagram.com/reels/audio/",
            "instagram.com/share/reel/", "instagram.com/stories/name/1234", "instagram.com/login/p/abc",
            "instagram.com/accounts/login/?next=/p/abc", "instagram.com/p/abc/comments/",
            "instagram.com/p/abc%2Fmore/", "evil.instagram.com/p/abc/", "l.instagram.com/?u=https://example.org/",
            "www.instagram.com.evil.org/p/abc", "user@instagram.com/p/abc", "instagram.com:8080/p/abc"
        )) assertThrows(path, IOException::class.java) { instagramLink("https://$path".toHttpUrl()) }
    }

    @Test fun tikTokMobileShareAndEmbeddedPostForms() {
        for (path in listOf(
            "m.tiktok.com/v/$id.html", "tiktok.com/video/$id", "www.tiktok.com/@/video/$id/",
            "www.tiktok.com/share/video/$id/", "www.tiktokv.com/share/video/$id/",
            "www.tiktok.com/embed/$id", "www.tiktok.com/embed/v2/$id/",
            "www.tiktok.com/player/v1/$id?autoplay=1", "www.tiktok.com/trending?shareId=$id"
        )) {
            val link = tikTokLink("https://$path".toHttpUrl())
            assertEquals("https://www.tiktok.com/@/video/$id/", link.toString())
            assertEquals(link, tikTokLink(link))
        }
        for (kind in listOf("photo", "video")) {
            val link = tikTokLink("https://m.tiktok.com/%40a.b_12/$kind/$id/?lang=en#abc".toHttpUrl())
            assertEquals("https://www.tiktok.com/@a.b_12/$kind/$id/", link.toString())
            assertEquals(link, tikTokLink(link))
        }
        for (path in listOf("vt.tiktok.com", "vm.tiktok.com", "www.tiktok.com/t")) {
            val link = tikTokLink("https://$path/ZExample?_t=foo".toHttpUrl())
            assertEquals("https://$path/ZExample/", link.toString())
        }
    }

    @Test fun rejectsTikTokPagesOtherThanSinglePosts() {
        for (url in listOf(
            "https://www.tiktok.com/@user", "https://www.tiktok.com/@user/live",
            "https://www.tiktok.com/login?next=/@user/video/$id", "https://www.tiktok.com/@name/video/$id/more",
            "https://www.tiktok.com/player/v1/?listType=playlist&list=$id", "https://www.tiktok.com/embed/123",
            "https://www.tiktok.com/trending?shareId=$id&shareId=1234", "https://vt.tiktok.com/abc/def",
            "https://cdn.tiktok.com/@test/video/$id", "https://user@vm.tiktok.com/Example/",
            "https://www.tiktok.com:9999/@test/video/$id", "http://www.tiktok.com/@test/video/$id"
        )) assertThrows(url, IOException::class.java) { tikTokLink(url.toHttpUrl()) }
    }

    private fun post(extra: String) = """
        <script id="__UNIVERSAL_DATA_FOR_REHYDRATION__">
        {"__DEFAULT_SCOPE__":{"webapp.video-detail":{"itemInfo":{"itemStruct":{
            "id":"$id","desc":"示例图文","video":{"playAddr":"https://v16.tiktok.com/preview.mp4"}$extra
        }}}}}
        </script>
    """.trimIndent()

    private fun album() = post(""","imagePost":{"images":[
        {"imageURL":{"urlList":["https://tiktokcdn.com.evil.org/foo","$first"]}},
        {"imageURL":{"urlList":["$second"]}}
    ]}""")

    @Test fun shortLinkToPhotosUsesSameIdAndPreservesImageOrder() {
        val calls = mutableListOf<String>()
        var destination = "https://www.tiktok.com/@author/photo/$id?share=1"
        var html = album()
        val page = TikTokPage(OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            calls.add(request.url.encodedPath)
            val result = Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("OK")
            if (request.url.encodedPath.startsWith("/t/")) {
                result.code(302).header("Location", destination).body("".toResponseBody()).build()
            } else result.code(200).body(html.toResponseBody()).build()
        }.build())
        val short = "https://www.tiktok.com/t/ZExample/"
        var resolved: String? = null
        val images = page.extract(short) { resolved = it }
        assertEquals("https://www.tiktok.com/@author/photo/$id/", resolved)
        assertEquals(listOf("/t/ZExample/", "/@author/video/$id/"), calls)
        assertEquals(listOf(first, second), images.map { it.url })
        assertTrue(images.all { !it.isVideo && it.title == "示例图文" })

        html = post("")
        assertThrows(TikTokPhotoException::class.java) { page.extract(short) }
        destination = "https://other.tiktok.com/@author/video/$id"
        resolved = null
        assertThrows(IOException::class.java) { page.extract(short) { resolved = it } }
        assertNull(resolved)
        assertEquals(5, calls.size)
    }

    @Test fun detectsPhotoMetadataEvenFromVideoRoutesAndRejectsIncompleteAlbums() {
        val page = TikTokPage(OkHttpClient())
        assertEquals(listOf(first, second), page.parse(album(), id).map { it.url })
        for (html in listOf(
            album().replace(second, "https://untrusted.example/2"),
            album().replace(second, "http://p16.tiktokcdn.com/2"),
            album().replace(id, "0000000000000000000"),
            post(""","imagePost":{"images":[]}""")
        )) assertThrows(TikTokPhotoException::class.java) { page.parse(html, id) }
    }
}
