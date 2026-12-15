package dev.linkcatch.app.extract.yt

import okhttp3.HttpUrl
import java.io.IOException

/** Short URLs can select a specific part in the redirect, even with no original query. */
internal object BiliLinks {
    private val shortHosts = setOf("b23.tv", "www.b23.tv", "bili2233.cn", "www.bili2233.cn")
    private val playHosts = setOf("bilibili.com", "www.bilibili.com", "m.bilibili.com")
    private val videoPath = Regex("""/video/([a-zA-Z0-9]{3,22})(?:\.html|/index_([0-9]+)\.html)?/?""")
    private val festivalPath = Regex("""/festival/[a-zA-Z0-9_-]+/?""")
    private val bv = Regex("""[Bb][Vv][a-zA-Z0-9]{10}""")
    private val av = Regex("""[Aa][Vv][1-9][0-9]{0,19}""")
    private val shortPath = Regex("""^/[a-zA-Z0-9_-]{2,64}/?$""")

    fun isShort(url: HttpUrl) = url.host in shortHosts

    fun normalize(url: HttpUrl): HttpUrl {
        if (url.username.isNotEmpty() || url.password.isNotEmpty() ||
            url.port != HttpUrl.defaultPort(url.scheme)) throw IOException("哔哩哔哩链接地址有误")
        val clean = url.newBuilder().scheme("https").port(443).fragment(null).query(null)
        val video = videoPath.matchEntire(url.encodedPath)
        val player = url.host == "player.bilibili.com" && url.encodedPath == "/player.html"
        if (!isShort(url) || !shortPath.matches(url.encodedPath)) {
            val raw = when {
                player && "episodeId" !in url.queryParameterNames && "seasonId" !in url.queryParameterNames ->
                    url.queryParameter("bvid") ?: url.queryParameter("aid")?.let { "av$it" }
                url.host in playHosts && festivalPath.matches(url.encodedPath) -> url.queryParameter("bvid")
                url.host in playHosts -> video?.groupValues?.get(1)
                else -> null
            }.orEmpty()
            val id = when {
                bv.matches(raw) -> "BV" + raw.drop(2) // Only the prefix is case-insensitive.
                av.matches(raw) -> "av" + raw.drop(2)
                else -> throw IOException("请分享哔哩哔哩的单个视频链接")
            }
            clean.host("www.bilibili.com").encodedPath("/video/$id")
        }
        // The official player gives cid priority over p. BiliExtractor resolves it to a page number.
        val selector = listOf("cid", "p", "page").firstOrNull { it in url.queryParameterNames }
        val value = if (selector != null) {
            url.queryParameterValues(selector).distinct().singleOrNull().orEmpty()
        } else video?.groups?.get(2)?.value
        if (value != null) {
            val index = value.toLongOrNull()?.takeIf { it > 0 && (selector == "cid" || it <= Int.MAX_VALUE) }
                ?: throw IOException("哔哩哔哩分集编号无效")
            clean.addQueryParameter(if (selector == "cid") "cid" else "p", index.toString())
        }
        return clean.build()
    }

    fun resolve(input: HttpUrl, redirect: (HttpUrl) -> String): HttpUrl {
        var next = normalize(input)
        val seen = mutableSetOf<HttpUrl>()
        while (isShort(next)) {
            if (!seen.add(next) || seen.size > 4) throw IOException("哔哩哔哩短链多次跳转，请复制视频页链接")
            val destination = next.resolve(redirect(next)) ?: throw IOException("哔哩哔哩短链无法打开")
            // Some redirects supply p while others drop the part in the original short URL.
            val target = normalize(destination)
            next = if (target.query == null && next.query != null) {
                target.newBuilder().encodedQuery(next.encodedQuery).build()
            } else target
        }
        return next
    }
}

private val postHost = Regex("""(?:(?:www|mobile|m)\.)?(?:x|twitter)\.com""")
private val postPath = Regex(
    """/(?:(?:(i/web|[a-zA-Z0-9_]{1,30})/)?status(?:es)?|i/videos(?:/tweet)?|i/cards/tfw/v1)""" +
        """/([1-9][0-9]{0,21})(?:/video/([1-9][0-9]*))?/?"""
)

internal fun xPost(url: HttpUrl): HttpUrl {
    val match = postPath.matchEntire(url.encodedPath)?.takeIf { postHost.matches(url.host) }
        ?: throw IOException("请分享包含视频的 X 帖子链接")
    val (handle, id, index) = match.destructured
    val account = handle.takeUnless { it.isEmpty() || it == "i" } ?: "i/web"
    val path = "/$account/status/$id" + if (index.isEmpty()) "" else "/video/$index"
    return url.newBuilder().host("x.com").encodedPath(path).query(null).build()
}

private val vimeoPath = Regex(
    """/(?:channels/[a-zA-Z0-9_-]+/(?:videos?/)?|(?:album|showcase|groups)/[a-zA-Z0-9_-]+/videos?/|videos?/)?""" +
        """([1-9][0-9]{0,14})(?:/([a-fA-F0-9]{3,32}))?/?"""
)
private val playerPath = Regex("""/video/([1-9][0-9]{0,14})/?""")
private val legacyPlayerPaths = setOf("/moogaloop.swf", "/play_redirect_hls")
private val legacyClipId = Regex("""([1-9][0-9]{0,14})""")

internal fun vimeoVideo(url: HttpUrl): HttpUrl {
    val match = when (url.host) {
        "vimeo.com", "www.vimeo.com" -> if (url.encodedPath in legacyPlayerPaths) {
            legacyClipId.matchEntire(url.queryParameter("clip_id").orEmpty())
        } else vimeoPath.matchEntire(url.encodedPath)
        "player.vimeo.com" -> playerPath.matchEntire(url.encodedPath)
        else -> null
    } ?: throw IOException("请分享单个 Vimeo 视频链接")
    val id = match.groupValues[1]
    val hash = match.groupValues.getOrNull(2).orEmpty()
    // Retain a supplied privacy hash, whether in the public URL path or the player query (h).
    val clean = url.newBuilder().removeAllQueryParameters("clip_id")
    url.queryParameterNames.filter { it == "share" || it.startsWith("utm_") }
        .forEach { clean.removeAllQueryParameters(it) }
    return if (hash.isNotEmpty()) {
        clean.host("vimeo.com").encodedPath("/$id/$hash").build()
    } else {
        clean.host("player.vimeo.com").encodedPath("/video/$id").build()
    }
}
