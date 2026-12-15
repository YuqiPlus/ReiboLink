package dev.linkcatch.app

import android.content.Context
import dev.linkcatch.app.extract.MediaHosts
import dev.linkcatch.app.extract.RemoteMedia
import dev.linkcatch.app.extract.StorageFailure
import dev.linkcatch.app.extract.china.BiliExtractor
import dev.linkcatch.app.extract.china.ChinaExtractor
import dev.linkcatch.app.extract.china.VisitorSession
import dev.linkcatch.app.extract.yt.TikTokPage
import dev.linkcatch.app.extract.yt.TikTokPhotoException
import dev.linkcatch.app.extract.yt.YtEngine
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeUnit

internal class AlreadySaved : Exception()

internal class DownloadRun(context: Context, private val present: (PickRequest) -> Unit) {
    private val app = context.applicationContext
    private val engine = YtEngine(app)
    private val saved = mutableSetOf<Pair<Site, String>>()
    @Volatile var cancelled = false
        private set
    @Volatile private var pending: PickRequest? = null

    private val client = OkHttpClient.Builder()
        .followSslRedirects(false)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(false)
        .addInterceptor { chain ->
            checkActive()
            chain.proceed(chain.request())
        }.build()

    fun cancel() {
        cancelled = true
        pending?.skip()
        client.dispatcher.cancelAll()
        engine.cancel()
    }

    fun update(): String = engine.update()

    fun checkActive() {
        if (cancelled) throw CancellationException()
    }

    private fun choose(request: PickRequest): List<Int> {
        pending = request
        return try {
            if (cancelled) request.skip() else present(request)
            request.awaitChoice().also { checkActive() }
        } finally {
            pending = null
        }
    }

    fun save(
        link: ShareLink,
        batch: String,
        onSaved: (SavedPost) -> Unit,
        onProgress: (Int, String) -> Unit
    ) {
        checkActive()
        if (link.site != Site.BILIBILI) {
            onSaved(saveOne(link, batch, onProgress = onProgress))
            return
        }
        onProgress(-1, "正在获取分集列表")
        val bili = BiliExtractor(client)
        val page = bili.resolve(link.url)
        val pageKey = link.site to ShareLinks.identity(link.site, page)
        if (pageKey in saved) throw AlreadySaved()
        val parts = bili.parts(page)
        if (parts.isEmpty()) throw IOException("未能获取哔哩哔哩分集列表，请稍后重试")
        if (parts.size == 1) {
            onSaved(saveOne(link.copy(url = page.toString()), batch, bili, onProgress = onProgress))
            return
        }
        val requested = page.queryParameter("p")?.toInt() ?: 1
        val chosen = choose(PickRequest.parts(parts, requested, batch)).map { parts[it] }
        var completed = 0
        val failed = mutableListOf<Int>()
        var reason: IOException? = null
        // Each part is a separate post. A later error or cancellation keeps earlier successes.
        chosen.forEachIndexed { index, part ->
            checkActive()
            val prefix = "P" + part.number + (if (chosen.size > 1) " (" + (index + 1) + "/" + chosen.size + ")" else "")
            val label = "P" + part.number + " · " + part.title + " · " + part.videoTitle
            try {
                onProgress(-1, prefix + " · 正在获取视频")
                val post = saveOne(link.copy(url = part.page.toString()), batch, bili, label) { pct, step ->
                    onProgress(pct, prefix + " · " + step)
                }
                onSaved(post)
                completed++
            } catch (_: AlreadySaved) {
                // Another link in this batch already saved this exact part.
            } catch (e: IOException) {
                checkActive()
                failed.add(part.number)
                reason = e
            }
        }
        if (failed.isNotEmpty()) {
            val partsText = failed.take(5).joinToString("、") { "P" + it }
            val detail = reason?.message?.takeIf { "://" !in it && it.any { ch -> ch in '一'..'龥' } }
            throw IOException(partsText + (if (failed.size > 5) " 等" else "") + " 保存失败" +
                (detail?.let { " · " + it } ?: ""), reason)
        }
        if (completed == 0) throw AlreadySaved()
    }

    private fun saveOne(
        link: ShareLink,
        batch: String,
        bili: BiliExtractor? = null,
        partTitle: String? = null,
        onProgress: (Int, String) -> Unit
    ): SavedPost {
        checkActive()
        // Short URLs can only be compared after the platform reveals their destination.
        // Only mark a work as saved after the entire set has reached MediaStore.
        var key = link.site to ShareLinks.identity(link.site, link.url.toHttpUrl())
        fun resolved(page: HttpUrl) {
            key = link.site to ShareLinks.identity(link.site, page)
            if (key in saved) throw AlreadySaved()
        }
        if (key in saved) throw AlreadySaved()
        val staging = File(app.cacheDir, "transfers")
        if (!staging.isDirectory && !staging.mkdirs()) throw IOException("无法创建下载目录")
        val temp = java.nio.file.Files.createTempDirectory(staging.toPath(), "post-").toFile()
        try {
            val session = if (link.site == Site.TIKTOK) {
                client.newBuilder().cookieJar(VisitorSession()).build()
            } else client
            var target = link.url
            val sources = when (link.site) {
                Site.DOUYIN, Site.REDNOTE -> {
                    onProgress(-1, "正在解析分享链接")
                    ChinaExtractor(session).extract(link.url, ::resolved).ifEmpty { throw IOException("没有可保存的图片或视频") }
                }
                Site.BILIBILI -> {
                    try { checkNotNull(bili).candidates(link.url.toHttpUrl()) } catch (_: IOException) { emptyList() }
                }
                Site.TIKTOK -> {
                    onProgress(-1, "正在读取 TikTok 作品")
                    var videoPage: String? = null
                    try {
                        TikTokPage(session).extract(link.url) {
                            resolved(it.toHttpUrl())
                            videoPage = it
                        }
                    } catch (e: TikTokPhotoException) {
                        throw e
                    } catch (e: IOException) {
                        // Only hand the engine a validated video page, never an unresolved short URL.
                        if (videoPage == null) throw e
                        emptyList()
                    }.also { target = videoPage ?: target }
                }
                else -> emptyList()
            }
            val mediaSession = MediaHosts.client(session, link.site)
            fun select(title: String, items: List<PickItem>): List<Int> =
                choose(PickRequest(link.site, title, items, batch, session = mediaSession.takeUnless { link.site == Site.YOUTUBE }))

            val files: List<File>
            val title: String
            if (link.site.localParser || sources.firstOrNull()?.isVideo == false) {
                // Photo sets need every item in order. Alternate video streams need only one.
                title = sources.first().title
                val chosen = if (sources.size == 1) sources else {
                    val items = sources.mapIndexed { index, source ->
                        PickItem(PickKind.IMAGE, index + 1, preview = source)
                    }
                    select(title, items).map { sources[it] }
                }
                files = chosen.mapIndexed { i, item ->
                    checkActive()
                    val label = if (chosen.size == 1) "正在下载" else "正在下载第 " + (i + 1) + " / " + chosen.size + " 项"
                    val output = File(temp, "media-$i")
                    download(item, output, mediaSession) { pct ->
                        onProgress(if (pct == -1) -1 else (i * 100 + pct) / chosen.size, label)
                    }
                    output
                }
            } else {
                val output = File(temp, "video.mp4")
                val selected = sources.firstOrNull { source ->
                    checkActive()
                    try {
                        download(source, output, mediaSession) { pct -> onProgress(pct, "正在下载视频") }
                        true
                    } catch (e: StorageFailure) {
                        throw e
                    } catch (_: IOException) {
                        output.delete()
                        false
                    }
                }
                checkActive()
                if (selected != null) {
                    files = listOf(output)
                    title = selected.title
                } else {
                    files = engine.download(target, temp, ::resolved, ::select, onProgress)
                    title = files.first().nameWithoutExtension.substringBeforeLast(" [")
                }
            }
            checkActive()
            onProgress(100, "正在保存到相册")
            val display = (partTitle ?: title).replace(Regex("""\s+"""), " ").trim().take(140).ifBlank { link.site.label + "作品" }
            return Album(app).publish(link.site.label, display, files, ::checkActive).also { saved.add(key) }
        } finally {
            temp.deleteRecursively()
        }
    }

    private fun download(item: RemoteMedia, output: File, session: OkHttpClient, progress: (Int) -> Unit) {
        item.downloadFromSources(::checkActive) { url ->
            try {
                downloadFile(url, item, output, session, progress)
            } catch (e: IOException) {
                output.delete()
                throw e
            }
        }
    }

    private fun downloadFile(url: String, item: RemoteMedia, output: File, session: OkHttpClient, progress: (Int) -> Unit) {
        val request = Request.Builder().url(url).apply {
            item.headers.forEach { (name, value) -> header(name, value) }
        }.build()
        progress(0)
        session.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("媒体下载失败（HTTP " + response.code + "），请重新分享作品")
            val body = response.body ?: throw IOException("返回内容为空")
            val length = body.contentLength()
            if (length > 0 && length > output.parentFile!!.usableSpace / 2) throw StorageFailure()
            val buffer = ByteArray(128 * 1024)
            var bytes = 0L
            var last = 0
            body.byteStream().use { input ->
                output.outputStream().use { out ->
                    while (true) {
                        checkActive()
                        val count = input.read(buffer)
                        if (count == -1) break
                        out.write(buffer, 0, count)
                        bytes += count
                        val pct = if (length > 0) (bytes * 100 / length).toInt() else -1
                        if (last != pct) progress(pct)
                        last = pct
                    }
                }
            }
            if (bytes == 0L || (length >= 0 && bytes != length)) throw IOException("文件下载不完整，请重试")
        }
        if (identify(output).isVideo != item.isVideo) throw IOException("平台未返回预期的媒体类型")
    }
}
