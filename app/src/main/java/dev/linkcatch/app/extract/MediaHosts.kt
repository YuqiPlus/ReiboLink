package dev.linkcatch.app.extract

import dev.linkcatch.app.Site
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import java.io.IOException

/** Only for media returned by the corresponding extractor. Never a list of valid share links. */
internal object MediaHosts {
    private val roots = mapOf(
        Site.DOUYIN to setOf(
            "douyin.com", "iesdouyin.com", "douyinpic.com", "douyinvod.com", "douyinstatic.com",
            "douyincdn.com", "idouyinpic.com", "idouyinvod.com", "idouyinstatic.com",
            "snssdk.com", "amemv.com", "byteimg.com", "byteimgc.com", "pstatp.com",
            "zjcdn.com", "zjfcdn.com", "zijiecdn.cn", "zijiecdn.com", "zijiecdn.net",
            "bytecdn.cn", "bytecdn.com", "bytecdn.net", "bytevcloudvod.com", "toscdn.com",
            "ixigua.com", "ixiguavideo.com", "ixgvideo.com", "bdxiguavod.com",
            "toutiaocdn.com", "toutiaovod.com", "huoshanvod.com", "huoshancdn.com"
        ),
        Site.REDNOTE to setOf(
            "xhscdn.com", "xhscdn.net", "xhsrcdn.com", "xiaohongshu.com", "rednotecdn.com"
        ),
        Site.BILIBILI to setOf(
            "bilivideo.com", "bilivideo.cn", "bilivideo.net", "acgvideo.com",
            "bilicdn1.com", "bilicdn2.com", "bilicdn3.com", "bilicdn4.com", "bilicdn5.com",
            "hdslb.com", "hdslb.org", "biliimg.com"
        ),
        Site.TIKTOK to setOf(
            "tiktok.com", "tiktokv.com", "tiktokv.us", "tiktokv.eu", "tiktokcdn.com",
            "tiktokcdn-us.com", "tiktokcdn-eu.com", "tiktokeu-cdn.com", "tiktokrow-cdn.com",
            "muscdn.com", "ttcdn-us.com", "ibyteimg.com", "tiktokcdn.com.akamaized.net",
            "tiktokcdn.com.edgesuite.net", "tiktokcdn-us.com.edgesuite.net"
        ),
        Site.INSTAGRAM to setOf("cdninstagram.com", "fbcdn.net", "igcdn.com", "fbsbx.com")
    )

    // Multi-tenant CDNs must not be allowed wholesale.
    private val exact = mapOf(
        Site.BILIBILI to setOf("upos-hz-mirrorakam.akamaized.net"),
        Site.TIKTOK to setOf("p16-tiktokcdn-com.akamaized.net")
    )

    fun accepts(site: Site, url: HttpUrl): Boolean {
        if (!url.isHttps || url.port != 443 || url.username.isNotEmpty() || url.password.isNotEmpty()) return false
        val host = url.host
        if (host.startsWith('.') || ".." in host) return false
        return host in exact[site].orEmpty() || roots[site].orEmpty().any { host == it || host.endsWith(".$it") }
    }

    fun parse(site: Site, raw: String): HttpUrl? {
        val url = (if (raw.startsWith("//")) "https:$raw" else raw).toHttpUrlOrNull() ?: return null
        val secure = if (!url.isHttps && url.port == 80 && site in upgrade) {
            url.newBuilder().scheme("https").port(443).build()
        } else url
        return secure.takeIf { accepts(site, it) }
    }

    private val upgrade = setOf(Site.DOUYIN, Site.REDNOTE, Site.BILIBILI)

    /** Check each GET before DNS / connection and never follow an HTTPS downgrade. */
    fun client(base: OkHttpClient, site: Site): OkHttpClient {
        val builder = base.newBuilder().followRedirects(false)
        builder.interceptors().add(0, okhttp3.Interceptor { chain ->
            var request = chain.request()
            repeat(7) {
                val url = request.url
                if (!accepts(site, url)) throw IOException(site.label + " 媒体地址不受支持，请重新分享作品")
                val response = chain.proceed(request)
                if (!response.isRedirect) return@Interceptor response
                val next = response.use { it.header("Location")?.let(url::resolve) }
                    ?: throw IOException("媒体地址跳转失败")
                request = request.newBuilder().url(next).build()
            }
            throw IOException("媒体地址跳转次数过多")
        })
        return builder.build()
    }
}
