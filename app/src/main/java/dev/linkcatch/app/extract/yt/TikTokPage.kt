package dev.linkcatch.app.extract.yt

import dev.linkcatch.app.Site
import dev.linkcatch.app.extract.MediaHosts
import dev.linkcatch.app.extract.RemoteMedia
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException

/** A photo post must never fall back to downloading the soundtrack or a preview as a video. */
internal class TikTokPhotoException(cause: IOException? = null) :
    IOException("TikTok 未提供完整的公开图文，请检查作品是否需要登录或验证", cause)

/** The caller shares its short-lived visitor session with the CDN. */
internal class TikTokPage(private val client: OkHttpClient) {
    private val headers = mapOf(
        "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
        "Referer" to "https://www.tiktok.com/"
    )

    fun extract(url: String, onResolved: (String) -> Unit = {}): List<RemoteMedia> {
        var photo = false
        var requestedId: String? = null
        var next = url.toHttpUrlOrNull() ?: throw IOException("TikTok 分享链接格式错误")
        val session = client.newBuilder().followRedirects(false).build()
        try {
            repeat(5) {
                val link = tikTokLink(next)
                val id = if (link.pathSegments.first().startsWith("@")) link.pathSegments[2] else null
                if (requestedId != null && requestedId != id) throw IOException("TikTok 链接跳转到了其他作品")
                requestedId = id
                // The public /photo/ shell omits itemStruct. The same ID's /video/ route
                // exposes the ordered imagePost list via webapp.video-detail.
                if (id != null && link.pathSegments[1] == "photo") photo = true
                val page = if (photo) link.newBuilder().setPathSegment(1, "video").build() else link
                val req = Request.Builder().url(page)
                    .header("User-Agent", headers.getValue("User-Agent"))
                    .header("Accept", "text/html,application/xhtml+xml")
                    .build()
                session.newCall(req).execute().use { response ->
                    if (response.isRedirect) {
                        next = response.header("Location")?.let(page::resolve)
                            ?: throw IOException("TikTok 短链跳转失败")
                        return@repeat
                    }
                    if (id == null) throw IOException(unavailable)
                    onResolved(link.toString())
                    if (!response.isSuccessful) throw IOException(unavailable)
                    val body = response.peekBody(limit + 1)
                    if (body.contentLength() > limit) throw IOException("TikTok 分享页过大")
                    return parse(body.string(), id, photo)
                }
            }
            throw IOException("TikTok 分享链接跳转次数过多")
        } catch (e: IOException) {
            if (photo && e !is TikTokPhotoException) throw TikTokPhotoException(e)
            throw e
        }
    }

    internal fun parse(html: String, id: String, expectPhotos: Boolean = false): List<RemoteMedia> {
        val start = dataTag.find(html)?.range?.last?.plus(1) ?: throw IOException(unavailable)
        val end = html.indexOf("</script", start, ignoreCase = true)
        if (end <= start) throw IOException(unavailable)
        val detail = try {
            JSONObject(html.substring(start, end)).optJSONObject("__DEFAULT_SCOPE__")
                ?.optJSONObject("webapp.video-detail") ?: throw IOException(unavailable)
        } catch (e: JSONException) {
            throw IOException(unavailable, e)
        }
        if (detail.optInt("statusCode", 0) != 0) throw IOException(unavailable)
        val item = detail.optJSONObject("itemInfo")?.optJSONObject("itemStruct") ?: throw IOException(unavailable)
        val photos = expectPhotos || !item.isNull("imagePost")
        if (item.optString("id") != id || item.optBoolean("privateItem") || item.optBoolean("isContentClassified")) {
            if (photos) throw TikTokPhotoException()
            throw IOException(unavailable)
        }
        if (photos) return pictures(item, id)
        val video = item.optJSONObject("video") ?: throw IOException(unavailable)
        val title = item.optString("desc").trim().ifBlank { "TikTok 视频 $id" }
        val candidates = linkedSetOf<String>()
        fun add(raw: String) {
            val parsed = mediaUrl(raw) ?: return
            if (!parsed.encodedPath.endsWith("/media-video-hvc1/")) candidates.add(parsed.toString())
        }
        // Prefer a muxed H.264 stream at the highest published bitrate. Do not use downloadAddr.
        val rates = video.optJSONArray("bitrateInfo")
        val variants = (0 until (rates?.length() ?: 0)).mapNotNull { rates?.optJSONObject(it) }
            .filter { variant ->
                val key = variant.optJSONObject("PlayAddr")?.optString("UrlKey").orEmpty()
                !variant.optBoolean("HasWatermark") && ("h264" in key || variant.optString("CodecType") == "h264")
            }.sortedByDescending { it.optLong("Bitrate") }
        for (variant in variants) {
            val urls = variant.optJSONObject("PlayAddr")?.optJSONArray("UrlList") ?: continue
            for (i in 0 until urls.length()) add(urls.optString(i))
        }
        when (val primary = video.opt("playAddr")) {
            is String -> add(primary)
            is org.json.JSONArray -> for (i in 0 until primary.length()) add(primary.optJSONObject(i)?.optString("src").orEmpty())
        }
        if (candidates.isEmpty()) throw IOException(unavailable)
        return candidates.take(5).map { RemoteMedia(it, title, true, headers) }
    }

    private fun pictures(item: JSONObject, id: String): List<RemoteMedia> {
        val post = item.optJSONObject("imagePost") ?: throw TikTokPhotoException()
        val images = post.optJSONArray("images") ?: throw TikTokPhotoException()
        if (images.length() == 0) throw TikTokPhotoException()
        val title = item.optString("desc").trim().ifBlank { post.optString("title").trim() }.ifBlank { "TikTok 图文 $id" }
        return (0 until images.length()).map { index ->
            val entry = images.optJSONObject(index) ?: throw TikTokPhotoException()
            val urls = entry.optJSONObject("imageURL")?.optJSONArray("urlList")
                ?: throw TikTokPhotoException()
            val imagesForItem = (0 until urls.length()).mapNotNull { mediaUrl(urls.optString(it))?.toString() }.distinct()
            val image = imagesForItem.firstOrNull()
                ?: throw TikTokPhotoException()
            val thumb = entry.optJSONObject("thumbnail")?.optJSONArray("urlList")?.let { values ->
                (0 until values.length()).firstNotNullOfOrNull { mediaUrl(values.optString(it)) }
            }
            RemoteMedia(image, title, false, headers, thumb?.toString(), imagesForItem.drop(1))
        }
    }

    private fun mediaUrl(raw: String): HttpUrl? = MediaHosts.parse(Site.TIKTOK, raw)

    private companion object {
        const val unavailable = "TikTok 未提供公开作品，请检查作品是否需要登录或验证"
        const val limit = 8L * 1024 * 1024
        val dataTag = Regex("""<script\b[^>]*\bid\s*=\s*["']__UNIVERSAL_DATA_FOR_REHYDRATION__["'][^>]*>""", RegexOption.IGNORE_CASE)
    }
}
