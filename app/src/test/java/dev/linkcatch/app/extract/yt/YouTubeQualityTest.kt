package dev.linkcatch.app.extract.yt

import dev.linkcatch.app.PickRequest
import dev.linkcatch.app.Site
import dev.linkcatch.app.SkippedLink
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class YouTubeQualityTest {
    @get:Rule val temp = TemporaryFolder()
    private val id = "xYz_12345-6"
    private val url = mediaLink("https://youtu.be/$id")
    private fun info(formats: String = "") = """{
        "id":"$id", "title":"Test", "width":3840, "height":2160,
        "vcodec":"vp9", "acodec":"opus", "fps":59.94, "formats":[$formats]
    }"""
    private fun video(w: Int, h: Int, extra: String = "") =
        """{"url":"https://example.org/media","vcodec":"avc1","width":$w,"height":$h$extra}"""
    private val audio = """{"vcodec":"none","acodec":"opus","url":"https://example.org/audio"}"""
    private val two = info("$audio,${video(1280, 720)}")

    @Test fun prefersTestedResolutionOverCodecsAndDropsUnusableLevels() {
        val json = info(listOf(audio, video(7680, 4320), video(3840, 2160), video(640, 360),
            video(1280, 720), video(1280, 720, ""","fps":60"""), video(1920, 1080),
            video(854, 480, ""","has_drm":true"""), video(256, 144, ",\"protocol\":\"mhtml\"")
        ).joinToString(","))
        val (title, levels) = YouTubeQualities.parse(json, id)
        assertEquals("Test", title)
        assertEquals(listOf(2160, 1080, 720, 360), levels.map { it.resolution })
        assertEquals(YouTubeQuality(3840, 2160, 60, true), levels.first())
        assertEquals(60, levels[2].fps)
    }

    @Test fun portraitShortsUseShortEdgeAndExactDimensions() {
        val json = two.replace("3840", "2160").replace("\"height\":2160", "\"height\":3840")
        val top = YouTubeQualities.parse(json, id).second.first()
        assertEquals("2160p", top.label)
        assertTrue(top.selector().split("/").all { "[width=2160][height=3840]" in it })
    }

    @Test fun singleLevelSkipsDialogAndVideoOnlyRequiresAudio() {
        val chosen = YouTubeQualities.choose(info(video(640, 360)), url, temp.root) { _, _ -> error("picker") }
        assertEquals(2160, chosen.resolution)
        assertEquals(2, YouTubeQualities.parse(info(video(640, 360, ",\"acodec\":\"aac\"")), id).second.size)
    }

    @Test fun refusesMismatchesAndMissingAudio() {
        for (bad in listOf("invalid", two.replace(id, "another"), two.replace("opus", "none"),
            two.replace("\"title\"", "\"is_live\":true,\"title\""))) {
            assertThrows(IOException::class.java) { YouTubeQualities.parse(bad, id) }
        }
    }

    @Test fun singleChoiceDefaultsToHighestAndRejectsInvalidSelections() {
        val items = YouTubeQualities.parse(two, id).second.map { it.option() }
        val request = PickRequest(Site.YOUTUBE, "Title", items, "")
        assertEquals(setOf(0), request.selected)
        for (bad in listOf(emptyList(), listOf(0, 1), listOf(2))) {
            request.confirm(bad)
            assertTrue(request.pending)
        }
        request.confirm(listOf(1))
        assertEquals(listOf(1), request.awaitChoice())
        assertThrows(SkippedLink::class.java) {
            YouTubeQualities.choose(two, url, temp.root) { _, _ -> throw SkippedLink() }
        }
        assertFalse(File(temp.root, "youtube.info.json").exists())
    }

    @Test fun reusesProbedFormatsAndNeverFallsBackToLowerResolution() {
        val probe = qualityRequest(url)
        assertTrue(probe.hasOption("--check-formats") && probe.hasOption("--dump-single-json"))
        assertTrue(probe.getOption("-S")!!.startsWith("res,fps,"))
        assertEquals("bv*+ba/b", probe.getOption("-f"))
        val chosen = YouTubeQualities.choose(two, url, temp.root) { _, items ->
            assertEquals(listOf("2160p", "720p"), items.map { it.title })
            listOf(1)
        }
        val request = videoRequest(url, temp.root, chosen)
        assertEquals(two, File(request.getOption("--load-info-json")!!).readText())
        assertEquals(probe.getOption("-S"), request.getOption("-S"))
        assertTrue(request.getOption("-f")!!.split("/").all { "[width=1280][height=720]" in it })
        assertEquals("mp4/webm", request.getOption("--merge-output-format"))
        val best = YouTubeQualities.parse(two, id).second.first()
        assertEquals("webm/mp4", videoRequest(url, temp.root, best).getOption("--merge-output-format"))
        assertThrows(IllegalArgumentException::class.java) {
            videoRequest(mediaLink("https://vimeo.com/123456"), temp.root, best)
        }
    }
}
