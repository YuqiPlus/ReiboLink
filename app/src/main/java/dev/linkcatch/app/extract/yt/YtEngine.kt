package dev.linkcatch.app.extract.yt

import android.content.Context
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLException
import com.yausername.youtubedl_android.YoutubeDLRequest
import dev.linkcatch.app.PickItem
import dev.linkcatch.app.Site
import dev.linkcatch.app.extract.MediaHosts
import dev.linkcatch.app.identify
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeUnit

internal const val INSTAGRAM_USER_AGENT =
    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/128.0 Mobile Safari/537.36"

/** Blocking. One instance per task. Downloads and updates share the same on-device runtime. */
class YtEngine(context: Context) {
    private val app = context.applicationContext
    @Volatile private var cancelled = false
    @Volatile private var currentCall: Call? = null
    private var executing: Thread? = null

    @Synchronized
    fun cancel() {
        cancelled = true
        currentCall?.cancel()
        // The wrapper destroys its child when the thread waiting in execute() is interrupted.
        executing?.interrupt()
    }

    private fun checkActive() {
        if (cancelled || Thread.currentThread().isInterrupted) throw CancellationException()
    }

    internal fun download(
        url: String,
        directory: File,
        onResolved: (HttpUrl) -> Unit,
        select: (String, List<PickItem>) -> List<Int>,
        onProgress: (percent: Int, message: String) -> Unit
    ): List<File> = synchronized(runtime) {
        checkActive()
        val submitted = mediaLink(url)
        val target = if (submitted.host == "www.instagram.com" && submitted.encodedPath.startsWith("/share/")) {
            onProgress(-1, "正在读取 Instagram 分享链接")
            val resolved = fetch(submitted.toString(), "www.instagram.com") { _, finalUrl -> finalUrl }
            if (resolved.host != "www.instagram.com" || resolved.pathSegments.first() in setOf("share", "accounts")) {
                throw IOException("无法打开该分享链接，请复制公开的 Instagram 帖子地址")
            }
            mediaLink(resolved.toString())
        } else submitted
        onResolved(target)
        if (target.host == "www.instagram.com" && target.encodedPath.startsWith("/p/")) {
            onProgress(-1, "正在读取 Instagram 帖子")
            val html = try {
                fetch(target.toString(), "www.instagram.com") { body, _ ->
                    body.source().readByteArrayAtMost(8 * 1024 * 1024).decodeToString()
                }
            } catch (_: IOException) {
                checkActive()
                ""
            }
            // Parsing an incomplete carousel must fail before any media is downloaded.
            val code = target.pathSegments[1]
            val media = InstagramPost.parse(html, code)
            if (media.size > 1 || media.singleOrNull()?.video == false) {
                checkActive()
                val chosen = InstagramPost.choose("Instagram · $code", media, select)
                return@synchronized chosen.mapIndexed { index, (original, item) ->
                    checkActive()
                    val label = "正在下载第 ${index + 1} / ${chosen.size} 项"
                    onProgress(index * 100 / chosen.size, label)
                    fetch(item.url, "www.instagram.com") { body, _ ->
                        val ext = when (body.contentType()?.toString()?.substringBefore(';')) {
                            "image/jpeg" -> "jpg"
                            "image/webp" -> "webp"
                            "image/png" -> "png"
                            "image/avif" -> "avif"
                            "video/mp4" -> "mp4"
                            else -> throw IOException("Instagram 返回的文件格式无法识别")
                        }
                        val file = File(directory, "Instagram_${code}_${original + 1}.$ext")
                        val size = body.contentLength()
                        var last = -1
                        file.outputStream().use { output ->
                            val buffer = ByteArray(64 * 1024)
                            var total = 0L
                            val input = body.byteStream()
                            while (true) {
                                checkActive()
                                val count = input.read(buffer)
                                if (count < 0) break
                                output.write(buffer, 0, count)
                                total += count
                                if (size > 0) {
                                    val pct = ((index + total.toDouble() / size) * 100 / chosen.size).toInt()
                                    if (pct > last) onProgress(pct, label)
                                    last = pct
                                }
                            }
                            if (total == 0L || (size >= 0 && total != size)) throw IOException("未能下载完整文件")
                        }
                        if (identify(file).isVideo != item.video) throw IOException("Instagram 返回了错误的媒体类型")
                        file
                    }
                }
            }
        }

        onProgress(-1, "正在准备下载引擎")
        initialize()
        checkActive()
        val youtube = target.host == "www.youtube.com"
        onProgress(-1, if (youtube) "正在获取画质并检查最高可用版本" else "正在解析视频")
        synchronized(this) {
            checkActive()
            executing = Thread.currentThread()
        }
        try {
            val chosen = if (youtube) {
                val json = YoutubeDL.execute(qualityRequest(target)).out.trim()
                checkActive()
                if (json.isEmpty()) throw IOException("没有可用的 YouTube 视频，请确认作品公开且非直播")
                YouTubeQualities.choose(json, target, directory, select)
            } else null
            if (chosen != null) onProgress(-1, "正在准备 " + chosen.label + " 视频")
            for (attempt in 0..1) {
                checkActive()
                try {
                    YoutubeDL.execute(videoRequest(target, directory, chosen), null, false) { _, _, line ->
                        if (!cancelled) reportProgress(line) { progress, message ->
                            onProgress(progress, if (chosen == null) message else chosen.label + " · " + message)
                        }
                    }
                    break
                } catch (e: YoutubeDLException) {
                    checkActive()
                    // Restart once for an interrupted TLS stream, keeping partial files and certificate checks.
                    if (attempt != 0 || !e.message.orEmpty().contains("record layer failure", ignoreCase = true) ||
                        File(directory, "complete.txt").exists()) throw e
                    onProgress(-1, "连接中断，正在重试")
                }
            }
        } catch (_: InterruptedException) {
            throw CancellationException()
        } catch (e: YoutubeDLException) {
            checkActive()
            if (youtube && e.message.orEmpty().contains("requested format is not available", true))
                throw IOException("该清晰度暂时不可用，请重新解析或选择其他画质", e)
            throw IOException(videoError(e.message.orEmpty(), target.isTikTok()), e)
        } finally {
            synchronized(this) {
                executing = null
                if (cancelled) Thread.interrupted()
            }
        }
        checkActive()
        completedFiles(directory, singleInstagramVideo = target.host == "www.instagram.com")
    }

    private fun initialize() {
        try {
            YoutubeDL.init(app)
            FFmpeg.init(app)
        } catch (e: Exception) {
            throw IOException("无法初始化下载引擎，请检查可用空间和安装包", e)
        }
    }

    private fun <T> fetch(url: String, referer: String? = null, read: (ResponseBody, HttpUrl) -> T): T {
        val request = Request.Builder().url(url).apply {
            if (referer != null) {
                header("Referer", "https://$referer/")
                header("User-Agent", INSTAGRAM_USER_AGENT)
                if (url.startsWith("https://www.instagram.com/")) {
                    // Request the HTML document, including its public, server-rendered post data.
                    header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    header("Accept-Language", "en-us,en;q=0.5")
                    header("Sec-Fetch-Mode", "navigate")
                }
            } else {
                header("User-Agent", "LinkCatch-Android")
            }
        }.build()
        val client = if (referer != null && MediaHosts.accepts(Site.INSTAGRAM, request.url)) instagramMedia else http
        val call = client.newCall(request)
        currentCall = call
        try {
            checkActive()
            return call.execute().use { response ->
                if (!response.isSuccessful) throw IOException("服务器返回 ${response.code}")
                read(response.body ?: throw IOException("响应内容为空"), response.request.url)
            }
        } catch (e: IOException) {
            checkActive()
            throw IOException("网络请求失败，请检查连接后重试", e)
        } finally {
            currentCall = null
        }
    }

    /** Only an explicit user action reaches GitHub. Keep the active core until verification succeeds. */
    fun update(): String = synchronized(runtime) {
        checkActive()
        initialize()
        try {
            val release = fetch("https://api.github.com/repos/yt-dlp/yt-dlp/releases/latest") { body, _ ->
                JSONObject(body.source().readByteArrayAtMost(2 * 1024 * 1024).decodeToString())
            }
            val tag = release.getString("tag_name")
            require(tag.matches(Regex("""\d{4}\.\d{2}\.\d{2}(?:\.\d+)?""")))
            val assets = release.getJSONArray("assets")
            val asset = (0 until assets.length()).map { assets.getJSONObject(it) }
                .first { it.optString("name") == "yt-dlp" }
            val digest = asset.getString("digest")
            require(digest.matches(Regex("sha256:[0-9a-f]{64}")))
            val directory = File(File(app.noBackupFilesDir, YoutubeDL.baseName), YoutubeDL.ytdlpDirName)
            val binary = File(directory, YoutubeDL.ytdlpBin)
            val sha = MessageDigest.getInstance("SHA-256")
            fun verified(bytes: ByteArray) =
                "sha256:" + sha.digest(bytes).joinToString("") { "%02x".format(it) } == digest
            if (verified(binary.readBytes())) return@synchronized "下载引擎已是最新版本 $tag"
            val bytes = fetch("https://github.com/yt-dlp/yt-dlp/releases/download/$tag/yt-dlp") { body, _ ->
                body.source().readByteArrayAtMost(16 * 1024 * 1024)
            }
            require(verified(bytes))
            val temp = File.createTempFile("update-", ".zip", directory)
            try {
                temp.writeBytes(bytes)
                checkActive()
                check(temp.renameTo(binary))
            } finally {
                temp.delete()
            }
            "下载引擎已更新至 $tag"
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            throw IOException("更新失败，已保留原版本。请确认能连接 GitHub 后重试", e)
        }
    }

    private fun okio.BufferedSource.readByteArrayAtMost(limit: Int): ByteArray {
        if (request(limit.toLong() + 1)) throw IOException("响应过大")
        return readByteArray()
    }

    private companion object {
        val runtime = Any()
        val http = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .followSslRedirects(false)
            .addNetworkInterceptor { chain ->
                val url = chain.request().url
                val allowed = if (chain.call().request().header("Referer") == null) {
                    url.host in setOf("api.github.com", "github.com", "release-assets.githubusercontent.com",
                        "objects.githubusercontent.com")
                } else {
                    url.host == "www.instagram.com" || MediaHosts.accepts(Site.INSTAGRAM, url)
                }
                if (!allowed || !url.isHttps || url.port != 443 || url.username.isNotEmpty() || url.password.isNotEmpty()) {
                    throw IOException("目标地址不受支持")
                }
                chain.proceed(chain.request())
            }
            .build()
        val instagramMedia = MediaHosts.client(http, Site.INSTAGRAM)
    }
}

internal fun mediaLink(text: String): HttpUrl {
    val url = text.toHttpUrlOrNull() ?: throw IOException("链接格式有误")
    val site = Site.forHost(url.host) ?: throw IOException("暂不支持该平台")
    return mediaLink(site, url)
}

internal fun mediaLink(site: Site, url: HttpUrl): HttpUrl {
    if (url.username.isNotEmpty() || url.password.isNotEmpty() || url.port != HttpUrl.defaultPort(url.scheme)) {
        throw IOException("链接格式有误")
    }
    // Legacy YouTube mobile links can store the video route inside the fragment.
    if (site == Site.YOUTUBE) return YouTubeLinks.normalize(url)
    val clean = url.newBuilder().scheme("https").port(443).fragment(null).build()
    return when (site) {
        Site.INSTAGRAM -> instagramLink(clean)
        Site.TIKTOK -> tikTokLink(clean)
        Site.BILIBILI -> BiliLinks.normalize(clean)
        Site.X -> xPost(clean)
        Site.VIMEO -> vimeoVideo(clean)
        else -> throw IOException("暂不支持该平台")
    }
}

private fun HttpUrl.isTikTok() = host == "tiktok.com" || host.endsWith(".tiktok.com")

private fun videoFormats(url: HttpUrl): String {
    // Explicitly exclude renditions labelled as watermarked, including fallback formats.
    val clean = if (url.isTikTok()) "[format_note!*=?watermarked]" else ""
    val priority = if (url.host == "x.com") "b[protocol=https][ext=mp4]/" else ""
    return priority + "bv*$clean[ext=mp4]+ba[ext=m4a]/b$clean[ext=mp4]/bv*$clean+ba/b$clean/bv$clean"
}

internal fun videoRequest(url: HttpUrl, directory: File, chosen: YouTubeQuality? = null): YoutubeDLRequest {
    val youtube = url.host == "www.youtube.com"
    require(chosen == null || youtube)
    val request = if (chosen == null) YoutubeDLRequest(url.toString()) else
        YoutubeDLRequest(emptyList<String>()).addOption("--load-info-json", File(directory, "youtube.info.json").absolutePath)
    return request
        .apply {
            if (youtube) {
                addOption("--check-formats")
                addOption("--format-sort-force")
            }
            if (url.host == "x.com") addOption("--extractor-args", "twitter:api=syndication")
            if (url.host == "player.vimeo.com" || url.host == "vimeo.com") {
                addOption("--downloader", "m3u8:ffmpeg")
            }
        }
        .addOption("--ignore-config")
        .addOption("--no-playlist")
        .addOption("--playlist-end", 1)
        // Instagram playlists may omit photos and renumber videos. Only the native picker
        // can map a selected position reliably, so refuse any playlist in the fallback.
        .addOption("--match-filters", if (url.host == "www.instagram.com") "!is_live & !playlist_index" else "!is_live")
        .addOption("--abort-on-unavailable-fragments")
        .addOption("--socket-timeout", 18)
        .addOption("--retries", 2)
        .addOption("--fragment-retries", 2)
        .addOption("--newline")
        .addOption("--progress-template", "download:LC_PROGRESS:%(info.vcodec)s:%(progress._percent_str)s")
        .addOption("--progress-delta", "0.5")
        .addOption("--no-mtime")
        .addOption("-f", if (youtube) chosen?.selector() ?: YOUTUBE_BEST else videoFormats(url))
        .addOption("-S", if (youtube) YOUTUBE_SORT else "vcodec:h264,res,acodec:aac")
        .addOption("--merge-output-format", if (chosen?.webm == true) "webm/mp4" else "mp4/webm")
        .addOption("-o", File(directory, "%(title).42s [%(id).16s]-%(autonumber)02d.%(ext)s").absolutePath)
        .addCommands(listOf("--print-to-file", "after_move:%(filepath)s", File(directory, "complete.txt").absolutePath))
}

// The wrapper only recognizes progress that includes an ETA. DASH often has no ETA.
internal fun reportProgress(line: String, emit: (Int, String) -> Unit) {
    when {
        line.startsWith("[Merger]") -> emit(-1, "正在合并画面和声音")
        line.startsWith("LC_PROGRESS:") -> {
            val percent = line.substringAfterLast(':').trim().removeSuffix("%").toFloatOrNull()
            val label = if (line.startsWith("LC_PROGRESS:none:")) "正在下载音频" else "正在下载视频"
            emit(percent?.toInt()?.coerceIn(0, 99) ?: -1, label)
        }
    }
}

internal fun completedFiles(directory: File, singleInstagramVideo: Boolean = false): List<File> {
    val manifest = File(directory, "complete.txt")
    val files = if (manifest.isFile) manifest.readLines().map { File(it).canonicalFile } else emptyList()
    if (singleInstagramVideo && files.size != 1) {
        throw IOException("无法确认 Instagram 单条视频或完整轮播，请重新分享帖子链接")
    }
    if (files.isEmpty() || files.any {
            it.parentFile != directory.canonicalFile || !it.isFile || it.length() <= 0 ||
                it.extension.lowercase() !in setOf("mp4", "webm", "mkv", "mov", "m4v", "flv", "3gp")
        }) throw IOException("没有可保存的视频，暂不支持正在直播的内容")
    manifest.delete()
    return files.distinct()
}

internal fun videoError(detail: String, tiktok: Boolean = false): String {
    val message = detail.lowercase()
    return when {
        "no space left" in message -> "存储空间不足，请清理空间后重试"
        "private" in message || "sign in" in message || "login" in message || "cookies" in message ->
            "该平台要求登录或验证，暂时无法公开下载"
        "timed out" in message || "unreachable" in message || "resolve" in message || "connection" in message ||
            "record layer failure" in message || "[ssl]" in message ->
            "无法连接到平台，请检查网络后重试"
        "drm" in message -> "无法保存受保护的内容"
        tiktok && "requested format is not available" in message -> "未找到可下载的 TikTok 无水印视频源"
        "unavailable" in message || "not available" in message || "not found" in message ->
            "视频不可用，请确认链接仍有效且公开可见"
        else -> "视频解析或下载失败，请确认内容公开，或更新下载引擎后重试"
    }
}
