package dev.linkcatch.app.extract.china

import dev.linkcatch.app.extract.RemoteMedia
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONException
import java.io.IOException

private const val MAX_HTML_BYTES = 4L * 1024 * 1024
internal const val MOBILE_UA = "Mozilla/5.0 (Linux; Android 13; Pixel 6) AppleWebKit/537.36 " +
    "(KHTML, like Gecko) Chrome/123.0.0.0 Mobile Safari/537.36"

/** A short-lived, anonymous session. No cookies survive an extraction. */
internal class VisitorSession : CookieJar {
    private val cookies = mutableMapOf<Triple<String, String, String>, Cookie>()

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        cookies.forEach { this.cookies[Triple(it.domain, it.path, it.name)] = it }
    }

    override fun loadForRequest(url: HttpUrl) =
        cookies.values.filter { it.expiresAt > System.currentTimeMillis() && it.matches(url) }
}

class ChinaExtractor(private val client: OkHttpClient) {
    @Throws(IOException::class)
    fun extract(url: String, onResolved: (HttpUrl) -> Unit = {}): List<RemoteMedia> {
        val input = url.toHttpUrlOrNull() ?: throw IOException("分享链接格式不正确")
        var next = ChinaLinks.target(input)
        val isDouyin = next.isDouyin
        val cookies = VisitorSession()
        val session = client.newBuilder().followRedirects(false).cookieJar(cookies).build()
        var guestReloads = 0
        repeat(7) {
            val page = next.url
            val hasSession = cookies.loadForRequest(page).isNotEmpty()
            val request = Request.Builder().url(page)
                .header("User-Agent", MOBILE_UA)
                .header("Accept", "text/html,application/xhtml+xml")
                .build()
            val response = try {
                session.newCall(request).execute()
            } catch (e: IOException) {
                throw IOException("无法打开分享页，请检查网络后重试", e)
            }
            response.use {
                if (it.isRedirect) {
                    val location = it.header("Location")?.takeIf(String::isNotBlank)?.let(page::resolve)
                        ?: throw IOException("分享链接跳转失败，请重新复制")
                    val redirected = ChinaLinks.target(location)
                    if (redirected.isDouyin != isDouyin || (next.id != null && redirected.id != next.id)) {
                        throw IOException("分享链接跳到了其他作品或网站，请重新复制")
                    }
                    next = redirected
                    return@repeat
                }
                if (!it.isSuccessful) throw IOException("分享页无法访问（HTTP ${it.code}），请检查作品是否公开")
                val id = next.id ?: throw IOException(if (isDouyin) "请分享抖音的单个作品链接" else RED_UNAVAILABLE)
                onResolved(page)
                val body = it.peekBody(MAX_HTML_BYTES + 1)
                if (body.contentLength() > MAX_HTML_BYTES) throw IOException("分享页过大，暂时无法解析")
                val html = body.string()
                // The guest cookie can arrive on the first or second visit. Only retry an
                // empty router shell, never a rejected request or an empty item list.
                if (isDouyin && !hasSession && guestReloads < 2 && "_ROUTER_DATA" in html &&
                    "itemId" in html && "videoInfoRes" !in html
                ) {
                    guestReloads++
                    return@repeat
                }
                try {
                    return if (isDouyin) parseDouyin(html, id) else parseRedNote(html, id)
                } catch (e: JSONException) {
                    throw IOException("平台分享页格式已变化，暂时无法解析", e)
                }
            }
        }
        throw IOException("分享页多次跳转，请重新复制作品链接")
    }
}

internal fun HttpUrl.https(): HttpUrl = newBuilder().scheme("https").port(443).build()

internal fun HttpUrl.isStandardWebUrl(): Boolean =
    username.isEmpty() && password.isEmpty() && port == HttpUrl.defaultPort(scheme)
