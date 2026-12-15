package dev.linkcatch.app.extract.china

import dev.linkcatch.app.Site
import dev.linkcatch.app.extract.MediaHosts
import dev.linkcatch.app.extract.RemoteMedia
import dev.linkcatch.app.extract.yt.BiliLinks
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException

internal data class BiliPart(
    val page: HttpUrl,
    val number: Int,
    val title: String,
    val videoTitle: String,
    val durationSeconds: Long
)

/** Request the public, already muxed MP4 for the selected part, including its CDN alternatives. */
internal class BiliExtractor(client: OkHttpClient) {
    private val session = client.newBuilder().followRedirects(false).build()
    private val headers = mapOf("User-Agent" to MOBILE_UA, "Referer" to "https://www.bilibili.com/")

    private data class Part(val info: BiliPart, val cid: Long)
    private class Video(val key: Pair<String, String>, val parts: List<Part>) {
        private val byCid = parts.associateBy { it.cid }

        init {
            // Validate the complete, sorted sequence before indexing it or generating yt-dlp URLs.
            if (byCid.size != parts.size || parts.indices.any { parts[it].info.number != it + 1 }) invalidParts()
        }

        fun selected(page: HttpUrl): Part {
            val cid = page.queryParameter("cid")
            val part = if (cid != null) byCid[cid.toLong()]
                else parts.getOrNull((page.queryParameter("p")?.toInt() ?: 1) - 1)
            return part ?: throw IOException("未找到对应的哔哩哔哩分集，请重新分享视频链接")
        }
    }

    private var lastVideo: Video? = null

    fun resolve(url: String): HttpUrl {
        val page = BiliLinks.resolve(url.toHttpUrl()) { link ->
            val request = Request.Builder().url(link).header("User-Agent", MOBILE_UA).build()
            session.newCall(request).execute().use { response ->
                response.header("Location")?.takeIf { response.isRedirect && it.isNotBlank() }
                    ?: throw IOException("无法展开哔哩哔哩短链，请重新复制视频链接")
            }
        }
        if (page.queryParameter("cid") == null) return page
        // yt-dlp selects parts by p. Resolve cid before both download paths to avoid defaulting to P1.
        val video = video(page) ?: throw IOException("无法核对哔哩哔哩视频分集，请稍后重试")
        return video.selected(page).info.page
    }

    /** Fetch only the part list. Playback URLs are requested later, for selected parts only. */
    fun parts(page: HttpUrl): List<BiliPart> {
        val video = video(page) ?: return emptyList()
        // An invalid requested part must not be silently replaced by the first row of the picker.
        video.selected(page)
        return video.parts.map { it.info }
    }

    private fun video(page: HttpUrl): Video? {
        val id = page.pathSegments[1]
        val key = if (id.startsWith("av")) "aid" to id.drop(2) else "bvid" to id
        lastVideo?.takeIf { it.key == key }?.let { return it }
        val details = api("web-interface/view", key) ?: return null
        if (details.has(key.first) && details.optString(key.first) != key.second) invalidParts()
        val pages = details.optJSONArray("pages") ?: return null
        if (pages.length() == 0) return null
        if (details.has("videos") && details.optString("videos").toIntOrNull() != pages.length()) invalidParts()
        val title = details.optString("title").trim().takeUnless { details.isNull("title") || it.isBlank() } ?: id
        val parts = (0 until pages.length()).map { i ->
            val row = pages.optJSONObject(i) ?: invalidParts()
            val number = row.optString("page").toIntOrNull()?.takeIf { it > 0 } ?: invalidParts()
            val cid = row.optString("cid").toLongOrNull()?.takeIf { it > 0 } ?: invalidParts()
            val url = page.newBuilder().query(null).addQueryParameter("p", number.toString()).build()
            val name = row.optString("part").trim().takeUnless { row.isNull("part") || it.isBlank() } ?: "第 $number 集"
            val seconds = row.optLong("duration").coerceIn(0L, Long.MAX_VALUE / 1000)
            Part(BiliPart(url, number, name, title, seconds), cid)
        }.sortedBy { it.info.number }
        return Video(key, parts).also { lastVideo = it }
    }

    fun candidates(page: HttpUrl): List<RemoteMedia> {
        val video = video(page) ?: return emptyList()
        val (part, cid) = video.selected(page)
        val stream = api("player/playurl", video.key, "cid" to cid.toString(),
            "qn" to "64", "fnval" to "0", "fnver" to "0", "platform" to "html5") ?: return emptyList()
        if (stream.has("cid") && stream.optString("cid").toLongOrNull() != cid) return emptyList()
        // Never publish a preview, an encrypted resource or a single segment of a multipart stream.
        val media = stream.optJSONArray("durl") ?: return emptyList()
        if (media.length() != 1 || !stream.optString("format").startsWith("mp4") ||
            stream.optBoolean("is_preview") || stream.optInt("is_preview") == 1 ||
            stream.optBoolean("has_paid") || stream.optBoolean("is_drm")) return emptyList()
        val source = media.optJSONObject(0) ?: return emptyList()
        val declared = part.durationSeconds * 1000L
        val actual = stream.optLong("timelength")
        if (declared > 0 && actual > 0 && actual + 2000 < declared) return emptyList()
        val title = part.videoTitle +
            if (video.parts.size > 1) " · P${part.number} " + part.title else ""
        val alternatives = source.optJSONArray("backup_url") ?: source.optJSONArray("backupUrl")
        val urls = listOf(source.optString("url")) +
            (0 until (alternatives?.length() ?: 0)).map { alternatives!!.optString(it) }
        return urls.distinct().mapNotNull { raw ->
            val url = MediaHosts.parse(Site.BILIBILI, raw) ?: return@mapNotNull null
            RemoteMedia(url.toString(), title, true, headers)
        }.distinctBy { it.url }
    }

    private fun api(path: String, vararg params: Pair<String,String>): JSONObject? {
        val url = "https://api.bilibili.com/x/$path".toHttpUrl().newBuilder().apply {
            params.forEach { (key, value) -> addQueryParameter(key, value) }
        }.build()
        val request = Request.Builder().url(url).apply { headers.forEach { (k,v) -> header(k,v) } }.build()
        return session.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val body = response.peekBody(2 * 1024 * 1024L)
            try {
                val result = JSONObject(body.string())
                result.optJSONObject("data")?.takeIf { result.optInt("code", -1) == 0 }
            } catch (_: JSONException) {
                null
            }
        }
    }
}

private fun invalidParts(): Nothing = throw IOException("哔哩哔哩分集信息不一致，请重新获取视频链接")
