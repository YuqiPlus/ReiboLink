package dev.linkcatch.app

import dev.linkcatch.app.extract.china.ChinaLinks
import dev.linkcatch.app.extract.yt.mediaLink
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException
import java.net.URLDecoder

enum class Site(val label: String, vararg val domains: String) {
    DOUYIN("抖音", "douyin.com", "iesdouyin.com"),
    REDNOTE("小红书", "xiaohongshu.com", "xhslink.com", "xhslink.cn", "rednote.com"),
    INSTAGRAM("Instagram", "instagram.com", "instagr.am"),
    YOUTUBE("YouTube", "youtube.com", "youtu.be", "youtube-nocookie.com"),
    BILIBILI("哔哩哔哩", "bilibili.com", "b23.tv", "bili2233.cn"),
    TIKTOK("TikTok", "tiktok.com", "tiktokv.com"),
    X("X", "twitter.com", "x.com"),
    VIMEO("Vimeo", "vimeo.com");

    val localParser get() = this == DOUYIN || this == REDNOTE

    companion object {
        // Route by domain here. Each platform validates its exact hosts and supported paths.
        fun forHost(host: String) = entries.firstOrNull { site ->
            site.domains.any { host == it || host.endsWith(".$it") }
        }
    }
}

data class ShareLink(val site: Site, val url: String)

object ShareLinks {
    const val LIMIT = 10
    const val MAX_TEXT = 32768

    // Consume the entire URL even on unsupported sites. Never extract a second host
    // out of user info, a path, or a URL inside an arbitrary redirect parameter.
    private const val START = """(?:https?://|https?%3a%2f%2f|(?<!:)(?://|[a-z0-9][a-z0-9.-]{0,126}\.[a-z]{2,15}(?=[/?#])))"""
    private val adjacent = Regex("""(?i)(?<=[^\x00-\x7f])(?=$START)""")
    private val pattern = Regex(
        """(?i)(?<![a-z0-9_.+/@%=?#&-])$START""" +
            """[^\s\p{Z}\p{Cc}，。、《》【】“”‘’！？：；（）…「」『』〈〉<>"'\\\[\](){},;|`]+"""
    )
    private val invisible = Regex("[\u200B-\u200F\u2060\uFEFF]")
    private val escapedAmp = Regex("""(?i)&(?:amp|#0*38|#x0*26);|\\u0026""")

    private fun candidate(raw: String): HttpUrl? {
        // Some share messages append Chinese instructions or emoji without a space.
        // Keep search terms in paths such as /search/彩虹?modal_id=...
        val tail = maxOf(raw.lastIndexOf('?'), raw.lastIndexOf('&')) + 1
        val end = (tail until raw.length).firstOrNull { raw[it].code > 127 } ?: raw.length
        val value = raw.substring(0, end).trimEnd('.', ':', '!', '?', '#')
        val address = when {
            value.startsWith("https%3a", true) || value.startsWith("http%3a", true) ->
                try { URLDecoder.decode(value.replace("+", "%2B"), "UTF-8") }
                catch (_: IllegalArgumentException) { return null }
            value.startsWith("//") -> "https:$value"
            value.startsWith("http://", true) || value.startsWith("https://", true) -> value
            else -> "https://$value"
        }
        if (address.any { it <= ' ' || it == '\\' }) return null
        val parsed = address.toHttpUrlOrNull() ?: return null
        if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty() ||
            parsed.port != HttpUrl.defaultPort(parsed.scheme)) return null
        return parsed
    }

    internal fun containsAddress(text: String) = pattern.containsMatchIn(text)

    fun parse(text: String): List<ShareLink> {
        val result = linkedMapOf<Pair<Site, String>, HttpUrl>()
        var error: IOException? = null
        val input = text.take(MAX_TEXT).replace(invisible, "")
            .replace("\\:", ":").replace("\\/", "/").replace("\\_", "_").replace("\\&", "&")
            .replace(escapedAmp, "&").replace(adjacent, " ")
        for (match in pattern.findAll(input)) {
            val parsed = candidate(match.value) ?: continue
            val site = Site.forHost(parsed.host) ?: continue
            try {
                val url = if (site.localParser) ChinaLinks.normalize(parsed) else mediaLink(site, parsed)
                val key = site to identity(site, url)
                val prior = result[key]
                if (prior == null || prefer(site, url, prior)) result[key] = url
            } catch (e: IOException) {
                error = e
            }
            if (result.size > LIMIT) throw IOException("每次最多下载 $LIMIT 条链接，请分批粘贴")
        }
        if (result.isEmpty()) throw error ?: IOException("未找到支持的作品链接，请粘贴完整的分享文案")
        return result.map { (key, url) -> ShareLink(key.first, url.toString()) }
    }

    // Compare known work IDs without discarding parameters needed to actually load them.
    // Opaque short codes remain distinct until their destinations are known.
    internal fun identity(site: Site, url: HttpUrl): String {
        val path = url.pathSegments.filter(String::isNotEmpty)
        when (site) {
            Site.DOUYIN -> if (url.host == "www.iesdouyin.com") return path.last()
            Site.REDNOTE -> if (url.host == "www.xiaohongshu.com") return path.last()
            Site.INSTAGRAM -> if (path.firstOrNull() != "share") return path.last()
            Site.BILIBILI -> if (path.firstOrNull() == "video" && (url.query == null || url.query == "p=1")) {
                return url.encodedPath
            }
            Site.TIKTOK -> if (path.first().startsWith("@")) return path.last()
            Site.X -> return path.drop(path.lastIndexOf("status") + 1).joinToString("/")
            Site.VIMEO -> return if (url.host == "player.vimeo.com") path.last() else path.first()
            else -> Unit
        }
        return url.toString()
    }

    private fun prefer(site: Site, new: HttpUrl, old: HttpUrl): Boolean = when (site) {
        Site.REDNOTE -> !new.queryParameter("xsec_token").isNullOrBlank() && old.queryParameter("xsec_token").isNullOrBlank()
        Site.TIKTOK -> "photo" in new.pathSegments ||
            (old.pathSegments.first() == "@" && "photo" !in old.pathSegments)
        Site.DOUYIN -> "note" in new.pathSegments
        Site.VIMEO -> (new.host == "vimeo.com" || !new.queryParameter("h").isNullOrBlank()) &&
            old.host == "player.vimeo.com" && old.queryParameter("h").isNullOrBlank()
        else -> false
    }
}
