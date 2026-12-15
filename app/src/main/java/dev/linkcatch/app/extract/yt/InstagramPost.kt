package dev.linkcatch.app.extract.yt

import dev.linkcatch.app.PickItem
import dev.linkcatch.app.PickKind
import dev.linkcatch.app.Site
import dev.linkcatch.app.extract.MediaHosts
import dev.linkcatch.app.extract.RemoteMedia
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.IOException
import java.util.concurrent.CancellationException

/** Public page data only. Recommendations and profile images must never be saved as post media. */
internal object InstagramPost {
    data class Item(
        val url: String,
        val video: Boolean,
        val previewUrl: String? = if (video) null else url,
        val durationSeconds: Long = 0
    )

    private val scripts = Regex("""<script\b[^>]*>(.*?)</script\s*>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val headers = mapOf("Referer" to "https://www.instagram.com/", "User-Agent" to INSTAGRAM_USER_AGENT)

    fun parse(html: String, code: String): List<Item> {
        // A compact post stub can appear before the complete carousel in another script.
        var single: Item? = null
        var incomplete = false
        for (match in scripts.findAll(html)) {
            val payload = match.groupValues[1].trim()
            if (code !in payload || !(payload.startsWith('{') || payload.startsWith('['))) continue
            val node = try {
                JSONTokener(payload).nextValue()
            } catch (_: org.json.JSONException) {
                continue
            }
            val matches = mutableListOf<JSONObject>()
            collectPosts(node, code, 0, matches)
            for (post in matches) {
                val sidecar = post.optJSONObject("edge_sidecar_to_children")
                val children = post.optJSONArray("carousel_media") ?: sidecar?.optJSONArray("edges")
                val count = post.optInt("carousel_media_count", sidecar?.optInt("count", 0) ?: 0)
                if (children != null || count > 0 || sidecar != null ||
                    post.optInt("media_type") == 8 || post.optString("__typename").contains("Sidecar")) {
                    incomplete = true
                    if (children == null || children.length() !in 1..20 ||
                        sidecar?.optJSONObject("page_info")?.optBoolean("has_next_page") == true ||
                        (count > 0 && count != children.length())) continue
                    val items = (0 until children.length()).mapNotNull { i ->
                        val child = children.optJSONObject(i) ?: return@mapNotNull null
                        item(child.optJSONObject("node") ?: child)
                    }
                    if (items.size == children.length()) return items
                } else if (single == null) {
                    single = item(post)
                }
            }
        }
        if (incomplete) throw IOException("未能读取完整的 Instagram 轮播，请重新分享帖子链接")
        return listOfNotNull(single)
    }

    private fun collectPosts(value: Any?, code: String, depth: Int, matches: MutableList<JSONObject>) {
        if (depth > 60) return
        when (value) {
            is JSONObject -> {
                if (value.optString("code") == code || value.optString("shortcode") == code) matches.add(value)
                val keys = value.keys()
                while (keys.hasNext()) collectPosts(value.opt(keys.next()), code, depth + 1, matches)
            }
            is JSONArray -> for (i in 0 until value.length()) collectPosts(value.opt(i), code, depth + 1, matches)
        }
    }

    private fun mediaUrl(raw: String): String? = MediaHosts.parse(Site.INSTAGRAM, raw)?.toString()

    private data class Source(val url: String, val width: Int)

    private fun sources(candidates: JSONArray?): List<Source> {
        if (candidates == null) return emptyList()
        return (0 until candidates.length()).mapNotNull { i ->
            val candidate = candidates.optJSONObject(i) ?: return@mapNotNull null
            val url = mediaUrl(candidate.optString("url", candidate.optString("src"))) ?: return@mapNotNull null
            Source(url, candidate.optInt("width", candidate.optInt("config_width")))
        }
    }

    private fun item(obj: JSONObject): Item? {
        val video = obj.optInt("media_type") == 2 || obj.optBoolean("is_video") ||
            obj.optString("__typename").contains("Video") || (obj.optJSONArray("video_versions")?.length() ?: 0) > 0 ||
            (!obj.isNull("video_url") && obj.optString("video_url").isNotBlank())
        val images = sources(obj.optJSONObject("image_versions2")?.optJSONArray("candidates")
            ?: obj.optJSONArray("display_resources"))
        val candidates = if (video) sources(obj.optJSONArray("video_versions")) else images
        val url = candidates.maxByOrNull { it.width }?.url
            ?: mediaUrl(obj.optString(if (video) "video_url" else "display_url")) ?: return null
        val preview = images.filter { it.width > 0 }.minByOrNull { kotlin.math.abs(it.width - 480) }?.url
            ?: images.firstOrNull()?.url ?: mediaUrl(obj.optString("thumbnail_src"))
            ?: mediaUrl(obj.optString("display_url")) ?: url.takeUnless { video }
        return Item(url, video, preview, obj.optLong("video_duration", 0).coerceAtLeast(0))
    }

    /** Return original positions so a filtered set can still use the original filenames. */
    fun choose(
        title: String,
        media: List<Item>,
        select: (String, List<PickItem>) -> List<Int>
    ): List<IndexedValue<Item>> {
        if (media.size < 2) return media.withIndex().toList()
        val options = media.mapIndexed { index, item ->
            val preview = item.previewUrl?.let { RemoteMedia(it, title, false, headers) }
            PickItem(if (item.video) PickKind.VIDEO else PickKind.IMAGE, index + 1,
                durationSeconds = item.durationSeconds, preview = preview)
        }
        val selected = select(title, options).toSet()
        if (selected.isEmpty()) throw CancellationException()
        if (selected.any { it !in media.indices }) throw IOException("Instagram 选择的项目不存在")
        return media.withIndex().filter { it.index in selected }
    }
}
