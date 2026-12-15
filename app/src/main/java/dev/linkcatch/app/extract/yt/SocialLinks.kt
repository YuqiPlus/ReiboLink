package dev.linkcatch.app.extract.yt

import okhttp3.HttpUrl
import java.io.IOException

private val instagramHosts = setOf("instagram.com", "www.instagram.com", "m.instagram.com", "instagr.am", "www.instagr.am")
private val instagramKinds = setOf("p", "tv", "reel", "reels")
private val instagramCode = Regex("[A-Za-z0-9_-]{3,40}")
private val instagramUser = Regex("[A-Za-z0-9_.]{1,30}")

internal fun instagramLink(url: HttpUrl): HttpUrl {
    fun invalid(): Nothing = throw IOException("请分享单个 Instagram 帖子或 Reels 链接")
    if (!url.isSecurePage() || url.host !in instagramHosts) invalid()
    val parts = url.pathSegments.dropLastWhile { it.isEmpty() }
    val path = if (parts.firstOrNull() == "share") {
        // A share token is opaque. Only the redirect reveals the media shortcode.
        if (parts.size != 2 && !(parts.size == 3 && parts[1] in instagramKinds)) invalid()
        if (parts.last() in instagramKinds || !instagramCode.matches(parts.last())) invalid()
        parts.joinToString("/", "/", "/")
    } else {
        val start = if (parts.firstOrNull() in instagramKinds) 0 else {
            val user = parts.firstOrNull() ?: invalid()
            if (!instagramUser.matches(user) || user in setOf("accounts", "login", "stories", "explore")) invalid()
            1
        }
        val kind = parts.getOrNull(start)?.takeIf { it in instagramKinds } ?: invalid()
        val code = parts.getOrNull(start + 1)?.takeIf(instagramCode::matches) ?: invalid()
        if (code == "audio" && kind in setOf("reel", "reels")) invalid()
        val suffix = parts.drop(start + 2)
        if (suffix.isNotEmpty() && suffix != listOf("embed") && suffix != listOf("embed", "captioned")) invalid()
        "/${if (kind == "reels") "reel" else kind}/$code/"
    }
    return url.newBuilder().host("www.instagram.com").encodedPath(path).query(null).fragment(null).build()
}

private val tikTokHosts = setOf("tiktok.com", "www.tiktok.com", "m.tiktok.com", "www.tiktokv.com", "tiktokv.com")
private val tikTokShortHosts = setOf("vt.tiktok.com", "vm.tiktok.com")
private val tikTokToken = Regex("[A-Za-z0-9_-]{3,64}")
private val tikTokUser = Regex("@[A-Za-z0-9_.-]{0,80}")
private val tikTokId = Regex("[0-9]{10,22}")
private val tikTokKinds = setOf("video", "photo")

internal fun tikTokLink(url: HttpUrl): HttpUrl {
    fun invalid(): Nothing = throw IOException("请分享单个公开的 TikTok 视频或图文链接")
    if (!url.isSecurePage()) invalid()
    val clean = url.newBuilder().query(null).fragment(null)
    val parts = url.pathSegments.dropLastWhile { it.isEmpty() }
    val first = parts.firstOrNull() ?: invalid()
    if (url.host in tikTokShortHosts) {
        if (parts.size != 1 || !tikTokToken.matches(first)) invalid()
        return clean.encodedPath("/$first/").build()
    }
    if (url.host !in tikTokHosts) invalid()
    clean.host("www.tiktok.com")
    if (parts.size == 2 && first == "t" && tikTokToken.matches(parts[1])) {
        return clean.encodedPath("/t/${parts[1]}/").build()
    }

    val author = first.takeIf(tikTokUser::matches)
    val kind = parts.getOrNull(parts.size - 2)
    val id = when {
        parts.size == 3 && (author != null || first == "share") && kind in tikTokKinds -> parts.last()
        parts.size == 2 && (first in tikTokKinds || first == "embed") -> parts.last()
        parts.size == 3 && ((first == "player" && kind == "v1") || (first == "embed" && kind == "v2")) -> parts.last()
        parts.size == 2 && first == "v" -> parts.last().removeSuffix(".html")
        parts.size == 1 && first == "trending" -> url.queryParameterValues("shareId").singleOrNull()
        else -> null
    }?.takeIf(tikTokId::matches) ?: invalid()
    // Some posts only return the full public document with the trailing slash.
    val route = if (kind == "photo") "photo" else "video"
    val path = "/${author ?: "@"}/$route/$id/"
    return clean.encodedPath(path).build()
}

private fun HttpUrl.isSecurePage() = isHttps && port == 443 && username.isEmpty() && password.isEmpty()
