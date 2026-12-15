package dev.linkcatch.app.extract.yt

import dev.linkcatch.app.PickKind
import dev.linkcatch.app.SkippedLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.concurrent.CancellationException

class YtEngineTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun normalizesSingleVideoAndDropsPlaylistAndTracking() {
        val id = "abcdefgh-_1"
        listOf("https://www.youtube.com/watch?v=$id&list=PL123", "http://youtu.be/$id?si=secret",
            "https://m.youtube.com/shorts/$id", "https://youtube.com/live/$id").forEach {
            assertEquals("https://www.youtube.com/watch?v=$id", mediaLink(it).toString())
        }
        assertEquals("https://www.instagram.com/p/A1_b-2/", mediaLink("https://instagr.am/p/A1_b-2/?igsh=foo").toString())
        assertEquals("/reel/A1_b-2/", mediaLink("https://www.instagram.com/creator/reel/A1_b-2/").encodedPath)
        assertEquals("/share/reel/A1_b-2/", mediaLink("https://instagram.com/share/reel/A1_b-2?igsh=foo").encodedPath)
    }

    @Test fun rejectsChannelsPlaylistsAndLookalikes() {
        listOf("https://youtube.com/playlist?list=PL123", "https://youtube.com/@channel",
            "https://www.instagram.com/user/", "https://instagram.com.evil.com/p/123/",
            "https://user@youtube.com/watch?v=abcdefgh-_1", "--exec").forEach {
            assertThrows(IOException::class.java) { mediaLink(it) }
        }
    }

    @Test fun requestsSingleNonLiveVideoAndMuxedOutput() {
        val request = videoRequest(mediaLink("https://b23.tv/Cv3xN"), temp.root)
        assertTrue(request.hasOption("--no-playlist"))
        assertEquals("1", request.getOption("--playlist-end"))
        assertTrue(request.getOption("-f")!!.contains("+ba"))
        assertTrue(request.getOption("--merge-output-format")!!.startsWith("mp4"))
        assertEquals("!is_live", request.getOption("--match-filters"))
        val instagram = videoRequest(mediaLink("https://www.instagram.com/p/abc/"), temp.root)
        assertEquals("1", instagram.getOption("--playlist-end"))
        assertEquals("!is_live & !playlist_index", instagram.getOption("--match-filters"))
    }

    @Test fun onlyReturnsFinalFilesInTaskDirectory() {
        val directory = temp.newFolder()
        val output = File(directory, "旅行.mp4").apply { writeText("merged") }
        File(directory, "旅行.f137.mp4").writeText("video-only")
        val manifest = File(directory, "complete.txt")
        manifest.writeText(temp.newFile("outside.mp4").apply { writeText("outside") }.absolutePath)
        assertThrows(IOException::class.java) { completedFiles(directory) }
        manifest.writeText(output.absolutePath)
        assertEquals(listOf(output.canonicalFile), completedFiles(directory))
    }

    @Test fun reportsAudioAndVideoEvenWhenEtaIsUnknown() {
        val results = mutableListOf<Pair<Int, String>>()
        for (line in listOf("[download] Destination: /tmp/name", "LC_PROGRESS:avc1.64000b: 50.0%",
            "LC_PROGRESS:none:100.0%", "[Merger] Merging formats")) {
            reportProgress(line) { pct, text -> results.add(pct to text) }
        }
        assertEquals(listOf(50 to "正在下载视频", 99 to "正在下载音频", -1 to "正在合并画面和声音"), results)
    }

    @Test fun instagramFallbackRefusesUnconfirmedMultipleFiles() {
        val directory = temp.newFolder()
        val manifest = File(directory, "complete.txt")
        val files = (1..2).map { File(directory, "video$it.mp4").apply { writeText("clip") } }
        manifest.writeText(files.joinToString("\n") { it.absolutePath })
        assertThrows(IOException::class.java) { completedFiles(directory, singleInstagramVideo = true) }
        manifest.writeText(files.first().absolutePath)
        assertEquals(listOf(files.first().canonicalFile), completedFiles(directory, singleInstagramVideo = true))
    }

    @Test fun readsMatchingPostOnlyAndKeepsCarouselOrder() {
        val post = """<script type="application/json">
            {"data":[
              {"code":"other","display_url":"https://cdn.cdninstagram.com/unrelated.jpg"},
              {"code":"abc","carousel_media":[
                {"media_type":1,"image_versions2":{"candidates":[
                   {"url":"https://cdn.cdninstagram.com/thumb.jpg","width":300},
                   {"url":"https://cdn.cdninstagram.com/photo.jpg","width":1200}]}},
                {"media_type":2,"video_versions":[{"url":"https://cdn.fbcdn.net/clip.mp4","width":1080}]}
              ]}
            ]}</script>"""
        assertEquals(listOf(InstagramPost.Item("https://cdn.cdninstagram.com/photo.jpg", false, "https://cdn.cdninstagram.com/thumb.jpg"),
            InstagramPost.Item("https://cdn.fbcdn.net/clip.mp4", true)), InstagramPost.parse(post, "abc"))
        assertTrue(InstagramPost.parse(post, "missing").isEmpty())
        assertThrows(IOException::class.java) { InstagramPost.parse(post.replace("cdn.fbcdn.net", "localhost"), "abc") }
    }

    @Test fun instagramCarouselOffersStaticPreviewsAndPreservesOriginalPositions() {
        val post = """<script>{"shortcode":"abc","display_url":"https://cdn.fbcdn.net/cover.jpg"}</script>
            <script>{"shortcode":"abc","edge_sidecar_to_children":{"count":3,"edges":[
            {"node":{"is_video":true,"video_url":"https://cdn.fbcdn.net/one.mp4",
                "display_url":"https://cdn.fbcdn.net/poster.jpg","video_duration":7}},
            {"node":{"display_url":"https://cdn.cdninstagram.com/two.jpg"}},
            {"node":{"is_video":true,"video_url":"https://cdn.fbcdn.net/three.mp4",
                "thumbnail_src":"https://cdn.fbcdn.net.attacker.org/unsafe.jpg"}}
            ]}}</script>"""
        val media = InstagramPost.parse(post, "abc")
        var calls = 0
        val chosen = InstagramPost.choose("标题", media) { title, items ->
            calls++
            assertEquals("标题", title)
            assertEquals(listOf(1, 2, 3), items.map { it.number })
            assertEquals(listOf(PickKind.VIDEO, PickKind.IMAGE, PickKind.VIDEO), items.map { it.kind })
            assertEquals(listOf("https://cdn.fbcdn.net/poster.jpg", "https://cdn.cdninstagram.com/two.jpg", null),
                items.map { it.preview?.url })
            assertEquals(7L, items.first().durationSeconds)
            assertEquals(false, items.first().preview?.isVideo)
            assertEquals("https://www.instagram.com/", items.first().preview?.headers?.get("Referer"))
            listOf(2, 0, 2)
        }
        assertEquals(1, calls)
        assertEquals(listOf(0, 2), chosen.map { it.index })
        assertEquals(listOf("https://cdn.fbcdn.net/one.mp4", "https://cdn.fbcdn.net/three.mp4"),
            chosen.map { it.value.url })
    }

    @Test fun incompleteInstagramCarouselNeverBecomesASingleFile() {
        val cover = """<script>{"code":"abc","display_url":"https://cdn.fbcdn.net/cover.jpg"}</script>"""
        val partial = """<script>{"code":"abc","carousel_media_count":2,
            "carousel_media":[{"display_url":"https://cdn.fbcdn.net/one.jpg"}]}</script>"""
        for (bad in listOf(partial, """<script>{"shortcode":"abc","__typename":"GraphSidecar"}</script>""",
            """<script>{"code":"abc","media_type":8,"carousel_media":[]}</script>""")) {
            assertThrows(IOException::class.java) { InstagramPost.parse(cover + bad, "abc") }
        }
        assertEquals(1, InstagramPost.parse(cover + partial.replace("abc", "other"), "abc").size)
    }

    @Test fun allVideoInstagramCarouselRequiresSelectionAndPropagatesCancellation() {
        val videos = listOf("one", "two").map { InstagramPost.Item("https://cdn.fbcdn.net/$it.mp4", true) }
        val chosen = InstagramPost.choose("abc", videos) { _, items ->
            assertTrue(items.all { it.kind == PickKind.VIDEO && it.preview == null })
            listOf(1)
        }
        assertEquals(videos.last(), chosen.single().value)
        assertThrows(SkippedLink::class.java) { InstagramPost.choose("abc", videos) { _, _ -> throw SkippedLink() } }
        assertThrows(CancellationException::class.java) { InstagramPost.choose("abc", videos) { _, _ -> emptyList() } }
        assertThrows(IOException::class.java) { InstagramPost.choose("abc", videos) { _, _ -> listOf(-1, 1) } }
        val one = InstagramPost.choose("abc", videos.take(1)) { _, _ -> error("single file needs no picker") }
        assertEquals(videos.first(), one.single().value)
    }

    @Test fun ignoresPostersAndUntrustedMediaWhileRecognizingGraphImages() {
        val post = """<script>{"shortcode":"aaa","is_video":false,"display_url":"https://s.cdninstagram.com/a.jpg"}</script>"""
        assertEquals(1, InstagramPost.parse(post, "aaa").size)
        assertTrue(InstagramPost.parse(post.replace("false", "true"), "aaa").isEmpty())
        assertTrue(InstagramPost.parse(post.replace("s.cdninstagram.com", "cdninstagram.com.attacker.net"), "aaa").isEmpty())
        assertTrue(InstagramPost.parse("<meta property='og:image' content='https://s.cdninstagram.com/a.jpg'>", "aaa").isEmpty())
    }
}
