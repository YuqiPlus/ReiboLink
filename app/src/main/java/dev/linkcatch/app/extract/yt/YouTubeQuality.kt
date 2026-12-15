package dev.linkcatch.app.extract.yt

import com.yausername.youtubedl_android.YoutubeDLRequest
import dev.linkcatch.app.PickItem
import dev.linkcatch.app.PickKind
import okhttp3.HttpUrl
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException

// Rank resolution ahead of container and codec, including for portrait Shorts.
internal const val YOUTUBE_SORT = "res,fps,proto:https,vcodec:h264,acodec:aac"
internal const val YOUTUBE_BEST = "bv*+ba/b"

internal data class YouTubeQuality(val width: Int, val height: Int, val fps: Int, val webm: Boolean) {
    val resolution get() = minOf(width, height)
    val label get() = resolution.toString() + "p"

    fun option(): PickItem {
        val details = "$width × $height" + if (fps > 0) "  ·  $fps 帧/秒" else ""
        return PickItem(PickKind.QUALITY, resolution, label, subtitle = details)
    }

    fun selector(): String {
        // Restrict EVERY branch to the exact dimensions chosen. Never use a lower
        // progressive stream or a silent video-only stream as a fallback.
        val size = "[width=$width][height=$height]"
        val audio = if (webm) "webm" else "m4a"
        return "bv*$size+ba[ext=$audio]/bv*$size+ba/b$size"
    }
}

internal fun qualityRequest(url: HttpUrl): YoutubeDLRequest =
    YoutubeDLRequest(url.toString())
        .addOption("--ignore-config")
        .addOption("--no-playlist")
        .addOption("--match-filters", "!is_live")
        .addOption("--socket-timeout", 18)
        .addOption("--retries", 2)
        .addOption("--format-sort-force")
        .addOption("-S", YOUTUBE_SORT)
        .addOption("-f", YOUTUBE_BEST)
        .addOption("--check-formats")
        .addOption("--dump-single-json")

internal object YouTubeQualities {
    private fun JSONObject.hasCodec(field: String): Boolean =
        !isNull(field) && optString(field).let { it.isNotBlank() && it != "none" }

    private fun JSONObject.quality(): YouTubeQuality? {
        val w = optInt("width")
        val h = optInt("height")
        if (w <= 0 || h <= 0) return null
        return YouTubeQuality(w, h, optDouble("fps", 0.0).let { (it + 0.5).toInt() },
            optString("vcodec").startsWith("vp", true))
    }

    /** yt-dlp has already tested the highest ranked streams. Lower qualities are
     * verified when requested, avoiding a network probe for every listed codec. */
    fun parse(json: String, id: String): Pair<String, List<YouTubeQuality>> {
        val data = try { JSONObject(json) } catch (e: JSONException) {
            throw IOException("未能读取 YouTube 画质，请重新解析", e)
        }
        if (data.optString("id") != id || data.optString("_type", "video") != "video")
            throw IOException("未找到对应的 YouTube 视频")
        if (data.optBoolean("is_live")) throw IOException("暂不支持正在直播的内容")
        val best = data.quality() ?: throw IOException("未能确认可下载的最高画质")
        if (!data.hasCodec("vcodec") || !data.hasCodec("acodec") || data.optBoolean("has_drm"))
            throw IOException("未找到同时包含画面和声音的可用版本")
        val formats = data.optJSONArray("formats") ?: throw IOException("未找到 YouTube 视频格式")
        val usable = (0 until formats.length()).mapNotNull { formats.optJSONObject(it) }
            .filter { !it.optBoolean("has_drm") && it.optString("protocol") != "mhtml" &&
                it.optString("url").isNotBlank() }
        val audio = usable.any { !it.hasCodec("vcodec") && it.hasCodec("acodec") }
        // Formats come from yt-dlp in ascending preference. Take its preferred
        // variant at each size and keep the successfully probed choice at the top.
        val levels = usable.asReversed().mapNotNull { format ->
            if (format.hasCodec("vcodec") && (audio || format.hasCodec("acodec"))) format.quality() else null
        }.filter { it.resolution < best.resolution }
            .distinctBy { it.resolution }.sortedByDescending { it.resolution }
        return data.optString("title").trim().ifBlank { "YouTube" } to (listOf(best) + levels)
    }

    fun choose(
        json: String, url: HttpUrl, directory: File,
        select: (String, List<PickItem>) -> List<Int>
    ): YouTubeQuality {
        val (title, levels) = parse(json, url.queryParameter("v").orEmpty())
        val index = if (levels.size == 1) 0 else select(title, levels.map { it.option() }).singleOrNull()
        val quality = index?.let { levels.getOrNull(it) } ?: throw IOException("请选择一个清晰度")
        // Reuse the exact format list the user saw. The task's private temporary
        // directory is removed on success, failure and cancellation.
        File(directory, "youtube.info.json").writeText(json)
        return quality
    }
}
