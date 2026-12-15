package dev.linkcatch.app.extract.yt

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.IOException

/** Resolve a single work locally. Never follow a redirect endpoint or retain a queue. */
internal object YouTubeLinks {
    private val watchHosts = setOf("youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com",
        "gaming.youtube.com", "mobile.youtube.com")
    private val embedHosts = setOf("youtube-nocookie.com", "www.youtube-nocookie.com")
    private val shortHosts = setOf("youtu.be", "www.youtu.be")
    private val videoId = Regex("[a-zA-Z0-9_-]{11}")
    private val watch = "https://www.youtube.com/watch".toHttpUrl()

    fun normalize(input: HttpUrl): HttpUrl {
        val url = if (input.host in watchHosts) unwrap(input) else input
        if (url.username.isNotEmpty() || url.password.isNotEmpty() ||
            url.port != HttpUrl.defaultPort(url.scheme)) invalid()
        val path = url.pathSegments.dropLastWhile(String::isEmpty)
        val id = when {
            url.host in shortHosts -> path.singleOrNull()
            url.host in embedHosts -> path.takeIf { it.size == 2 && it.first() == "embed" }?.last()
            url.host !in watchHosts -> null
            path == listOf("watch") || path == listOf("movie") ->
                url.queryParameterValues("v").distinct().singleOrNull()
            path.size == 2 && path.first() in setOf("shorts", "live", "embed", "v", "e", "watch") ->
                path[1]
            else -> null
        }
        // "videoseries" is the playlist embed route and also happens to be 11 characters.
        if (id == null || id == "videoseries" || !videoId.matches(id)) invalid()
        return watch.newBuilder().addQueryParameter("v", id).build()
    }

    private fun unwrap(url: HttpUrl): HttpUrl {
        val target = when (url.encodedPath.trimEnd('/')) {
            "/attribution_link" -> url.queryParameter("u") ?: invalid()
            "/redirect" -> url.queryParameter("q") ?: url.queryParameter("url") ?: invalid()
            "" -> {
                val route = url.fragment?.removePrefix("!")?.removePrefix("/") ?: return url
                if (!route.startsWith("watch?")) invalid()
                "/$route"
            }
            else -> return url
        }
        // A wrapper may contain a root-relative route or a URL on another YouTube host.
        // The resulting address goes through the same strict host/path checks exactly once.
        return url.resolve(target) ?: invalid()
    }

    private fun invalid(): Nothing = throw IOException("请分享单个 YouTube 视频、Shorts 或直播回放链接")
}
