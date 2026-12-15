package dev.linkcatch.app.extract.china

import dev.linkcatch.app.Site
import dev.linkcatch.app.extract.MediaHosts
import dev.linkcatch.app.extract.RemoteMedia
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException

internal const val RED_UNAVAILABLE = "小红书未提供公开笔记，请从 App 重新复制完整分享链接，确认笔记无需登录即可查看"
private const val DOUYIN_UNAVAILABLE = "抖音未提供作品内容，请检查链接是否有效、作品是否公开"
private val redImageKey = Regex("""(?:[A-Za-z0-9_-]+/){0,3}[A-Za-z0-9_-]{16,}(?:\.[A-Za-z0-9]+)?""")

private fun JSONObject.text(key: String) = if (isNull(key)) "" else optString(key).trim()
private fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

private fun JSONArray?.strings(): List<String> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { opt(it) as? String }

/** Read the server-rendered state only, without evaluating scripts on the device. */
private fun state(html: String, name: String, unavailable: String): JSONObject {
    val marker = Regex("""(?:window\.)?""" + name + """\s*=\s*(?=\{)""").find(html)
        ?: throw IOException(unavailable)
    val start = marker.range.last + 1
    val end = html.indexOf("</script", start, ignoreCase = true)
    if (end < 0) throw IOException(unavailable)
    // Both Android and the JVM JSON reader accept bare undefined as a non-JSON string.
    return JSONObject(html.substring(start, end).trim().removeSuffix(";"))
}

private fun Iterable<String>.publishedUrls(site: Site): List<String> =
    mapNotNull { MediaHosts.parse(site, it)?.toString() }.distinct()

private fun playbackUrls(sources: List<JSONObject>): List<String> {
    val published = sources.flatMap { it.optJSONObject("play_addr")?.optJSONArray("url_list").strings() }
        .publishedUrls(Site.DOUYIN).map { it.replace("/aweme/v1/playwm/", "/aweme/v1/play/") }.distinct()
    // Some mobile pages publish one routing endpoint only. Keep the same video ID,
    // ratio and all other parameters. Never mutate a signed CDN URL.
    val route = published.firstNotNullOfOrNull { raw ->
        raw.toHttpUrlOrNull()?.takeIf {
            it.host in setOf("aweme.snssdk.com", "www.iesdouyin.com") &&
                it.encodedPath == "/aweme/v1/play/" &&
                it.queryParameterValues("video_id").singleOrNull()?.matches(Regex("[a-zA-Z0-9_-]+")) == true &&
                it.queryParameterNames.all { key -> key in setOf("line", "video_id", "ratio", "logo_name") }
        }
    } ?: return published
    val otherLine = if (route.queryParameter("line") == "1") "0" else "1"
    val otherHost = if (route.host == "aweme.snssdk.com") "www.iesdouyin.com" else "aweme.snssdk.com"
    return (published + route.newBuilder().setQueryParameter("line", otherLine).build().toString() +
        route.newBuilder().host(otherHost).build().toString()).distinct()
}

private fun headers(referer: String) = mapOf("User-Agent" to MOBILE_UA, "Referer" to referer)

internal fun parseDouyin(html: String, id: String): List<RemoteMedia> {
    val loader = state(html, "_ROUTER_DATA", DOUYIN_UNAVAILABLE).optJSONObject("loaderData")
        ?: throw IOException(DOUYIN_UNAVAILABLE)
    val item = loader.keys().asSequence()
        .mapNotNull { loader.optJSONObject(it)?.optJSONObject("videoInfoRes") }
        .flatMap { it.optJSONArray("item_list").objects().asSequence() }
        .firstOrNull { it.text("aweme_id") == id }
        ?: throw IOException(DOUYIN_UNAVAILABLE)
    val title = item.text("desc").ifBlank { "抖音作品 $id" }
    val requestHeaders = headers("https://www.douyin.com/")
    // A slideshow's video field often points to background music, not a clip.
    val images = item.optJSONArray("images").objects().ifEmpty {
        item.optJSONObject("image_post_info")?.optJSONArray("images").objects()
    }
    if (images.isNotEmpty()) {
        return images.mapIndexed { index, image ->
            val source = image.optJSONObject("display_image") ?: image
            val urls = source.optJSONArray("url_list").strings().publishedUrls(Site.DOUYIN)
            val url = urls.firstOrNull()
                ?: throw IOException("抖音未提供第 ${index + 1} 张图片的公开原图")
            val thumbnail = image.optJSONObject("thumb_image")?.optJSONArray("url_list")
                .strings().publishedUrls(Site.DOUYIN).firstOrNull()
            RemoteMedia(url, title, false, requestHeaders, thumbnail, urls.drop(1))
        }
    }
    val video = item.optJSONObject("video") ?: throw IOException(DOUYIN_UNAVAILABLE)
    val sources = video.optJSONArray("bit_rate").objects().sortedByDescending { it.optLong("bit_rate") } + video
    val urls = playbackUrls(sources)
    val play = urls.firstOrNull() ?: throw IOException("抖音未提供公开视频地址")
    return listOf(RemoteMedia(play, title, true, requestHeaders, backupUrls = urls.drop(1)))
}

internal fun parseRedNote(html: String, id: String): List<RemoteMedia> {
    val root = state(html, "__INITIAL_STATE__", RED_UNAVAILABLE)
    val data = root.optJSONObject("noteData")?.optJSONObject("data")
    val note = data?.optJSONObject("noteData")
        ?: root.optJSONObject("note")?.optJSONObject("noteDetailMap")?.optJSONObject(id)?.optJSONObject("note")
        ?: data?.takeIf { it.text("noteId") == id }
        ?: throw IOException(RED_UNAVAILABLE)
    if (note.text("noteId").ifEmpty { id } != id) throw IOException(RED_UNAVAILABLE)
    val title = note.text("title").ifBlank { note.text("desc") }.ifBlank { "小红书笔记 $id" }
    val requestHeaders = headers("https://www.xiaohongshu.com/")
    val video = note.optJSONObject("video")
    val images = note.optJSONArray("imageList").objects()
    if (note.text("type") == "video" || (video != null && images.isEmpty())) {
        val urls = video?.let(::redVideoSources).orEmpty()
        val url = urls.firstOrNull()
            ?: throw IOException("小红书未提供无水印视频地址，请重新复制完整分享链接")
        return listOf(RemoteMedia(url, title, true, requestHeaders, backupUrls = urls.drop(1)))
    }
    if (images.isEmpty()) throw IOException(RED_UNAVAILABLE)
    return images.mapIndexed { index, image ->
        val detail = image.optJSONArray("infoList").objects()
            .filter { it.text("imageScene") in setOf("H5_DTL", "WB_DFT") }
            .map { it.text("url") }
        val previews = (detail + image.text("urlDefault") + image.text("url")).publishedUrls(Site.REDNOTE)
        val urls = previews.ifEmpty { listOf("") }.mapNotNull { redImageSource(image.text("fileId"), it.ifBlank { null }) }.distinct()
        val url = urls.firstOrNull()
            ?: throw IOException("小红书未提供第 ${index + 1} 张图片的公开原图")
        val thumbnails = image.optJSONArray("infoList").objects()
            .filter { it.text("imageScene") in setOf("H5_PRV", "WB_PRV") }
            .map { it.text("url") }
        val thumb = (thumbnails + image.text("urlPre")).publishedUrls(Site.REDNOTE).firstOrNull()
        RemoteMedia(url, title, false, requestHeaders, thumb, urls.drop(1))
    }
}

private fun redVideoSources(video: JSONObject): List<String> {
    val v2 = when (val value = video.opt("mediaV2")) {
        is JSONObject -> value
        is String -> try { JSONObject(value) } catch (_: JSONException) { null }
        else -> null
    }
    val key = listOfNotNull(video, v2).firstNotNullOfOrNull { source ->
        val consumer = source.optJSONObject("consumer") ?: return@firstNotNullOfOrNull null
        consumer.text("originVideoKey").ifBlank { consumer.text("origin_video_key") }
            .takeIf { it.matches(Regex("[a-zA-Z0-9_./-]+")) && ".." !in it && it != "undefined" }
    }
    val original = key?.let { "https://sns-video-bd.xhscdn.com/" + it.trimStart('/') }

    val streams = listOfNotNull(v2, video.optJSONObject("media")).mapNotNull { it.optJSONObject("stream") }
    val variants = listOf("h264", "h265", "av1").flatMap { codec ->
        streams.flatMap { it.optJSONArray(codec).objects() }
            .filterNot { it.optInt("streamType") in setOf(259, 309) || "MINI_APP" in it.text("streamDesc") }
            .sortedByDescending { it.optInt("height") }
            .flatMap { listOf(it.text("masterUrl")) + it.optJSONArray("backupUrls").strings() }
    }
    return (listOfNotNull(original) + variants).publishedUrls(Site.REDNOTE)
}

// The H5_DTL preview can have a platform logo in the center. The public image service
// accepts the note's fileId directly and returns a full-size rendition without that overlay.
private fun redImageSource(fileId: String, preview: String?): String? {
    val path = preview?.toHttpUrlOrNull()?.encodedPath?.substringBefore('!').orEmpty()
    val key = when {
        redImageKey.matches(fileId) -> fileId
        "/notes_pre_post/" in path -> "notes_pre_post/" + path.substringAfterLast("/notes_pre_post/")
        else -> path.substringAfterLast('/')
    }
    if (redImageKey.matches(key)) return "https://ci.xiaohongshu.com/$key?imageView2/format/jpg"
    return preview?.takeUnless { "!h5_" in it }
}
