package dev.linkcatch.app.extract.china

import okhttp3.HttpUrl
import java.io.IOException

/** The same rules apply to pasted URLs and to every short-link redirect. */
internal object ChinaLinks {
    private val douyinHosts = setOf(
        "douyin.com", "www.douyin.com", "m.douyin.com", "so.douyin.com",
        "iesdouyin.com", "www.iesdouyin.com", "m.iesdouyin.com",
    )
    private val redHosts = setOf(
        "xiaohongshu.com", "www.xiaohongshu.com", "m.xiaohongshu.com",
        "rednote.com", "www.rednote.com", "m.rednote.com",
    )
    private val redShortHosts = setOf("xhslink.com", "www.xhslink.com", "xhslink.cn", "www.xhslink.cn")
    private val douyinShort = Regex("""/[A-Za-z0-9_-]{1,128}/?""")
    private val redShort = Regex("""/(?:[A-Za-z0-9_-]{1,16}/)?[A-Za-z0-9_-]{1,128}/?""")
    private const val DOUYIN_ID = "[0-9]{10,22}"
    private val douyinId = Regex(DOUYIN_ID)
    private val douyinPath = Regex(
        """/(?:share/)?(video|note|slides|shipin|lvdetail|vsdetail)/($DOUYIN_ID)/?"""
    )
    private val redPath = Regex(
        """/(?:(?:en|zh)/)?(?:discovery/item|explore|search_result|user/profile/[a-zA-Z0-9_-]{1,64})/([a-zA-Z0-9]{16,32})/?"""
    )

    // Short codes are opaque. Only a resolved work has an ID we can check against the HTML.
    data class Target(val url: HttpUrl, val isDouyin: Boolean, val id: String? = null)

    fun normalize(url: HttpUrl): HttpUrl = target(url).url

    fun target(url: HttpUrl): Target {
        if (!url.isStandardWebUrl()) throw IOException("分享链接格式不正确")
        // Preserve the raw encoded query, including signed parameters, duplicates and their order.
        val link = url.newBuilder().scheme("https").port(443).fragment(null).build()
        return when (link.host) {
            "v.douyin.com" -> {
                if (!douyinShort.matches(link.encodedPath)) throw IOException("请分享抖音的单个作品链接")
                Target(link, isDouyin = true)
            }
            in redShortHosts -> {
                if (!redShort.matches(link.encodedPath)) throw IOException("请分享小红书的单篇笔记链接")
                Target(link, isDouyin = false)
            }
            in douyinHosts -> douyin(link)
            in redHosts -> redNote(link)
            else -> throw IOException("分享链接指向了不支持的网站")
        }
    }

    private fun douyin(url: HttpUrl): Target {
        val match = douyinPath.matchEntire(url.encodedPath)
        val id = match?.groupValues?.get(2) ?: run {
            // The desktop feed, search results and profile overlays keep the work ID in the query.
            val keys = if (url.encodedPath.startsWith("/user/")) {
                listOf("modal_id", "aweme_id", "item_id", "vid")
            } else {
                listOf("modal_id", "aweme_id", "item_id")
            }
            keys.flatMap(url::queryParameterValues).distinct().singleOrNull()?.takeIf(douyinId::matches)
        } ?: throw IOException("请分享抖音的单个作品链接")
        val kind = when (match?.groupValues?.get(1) ?: url.encodedPath.trimEnd('/').substringAfterLast('/')) {
            "note", "slides" -> "note"
            else -> "video"
        }
        val page = url.newBuilder().host("www.iesdouyin.com").encodedPath("/share/$kind/$id/").build()
        return Target(page, isDouyin = true, id = id)
    }

    private fun redNote(url: HttpUrl): Target {
        if (url.encodedPath.startsWith("/website-login/")) throw IOException(RED_UNAVAILABLE)
        val id = redPath.matchEntire(url.encodedPath)?.groupValues?.get(1)
            ?: throw IOException("请分享小红书的单篇笔记链接")
        // The last segment of /user/profile/{user}/{note} identifies the note, not the author.
        val path = if (url.encodedPath.startsWith("/explore/")) "/explore/$id" else "/discovery/item/$id"
        val page = url.newBuilder().host("www.xiaohongshu.com").encodedPath(path).build()
        return Target(page, isDouyin = false, id = id)
    }
}
