package dev.linkcatch.app

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

data class SavedFile(val uri: String, val mime: String, val size: Long)
data class SavedPost(val site: String, val title: String, val entries: List<SavedFile>, val time: Long = System.currentTimeMillis())

/** Keep just titles and content URIs. Never persist pasted text, signed links or visitor cookies. */
class Library(context: Context) {
    private val preferences = context.getSharedPreferences("library", Context.MODE_PRIVATE)
    var autoSave: Boolean
        get() = preferences.getBoolean("auto", false)
        set(value) = preferences.edit().putBoolean("auto", value).apply()
    var askedNotifications: Boolean
        get() = preferences.getBoolean("asked", false)
        set(value) = preferences.edit().putBoolean("asked", value).apply()

    fun all(): List<SavedPost> {
        val posts = runCatching { JSONArray(preferences.getString("posts", "[]")) }.getOrNull() ?: return emptyList()
        return (0 until posts.length()).mapNotNull { index ->
            runCatching {
                val post = posts.getJSONObject(index)
                val files = post.getJSONArray("files")
                val entries = (0 until files.length()).map { i ->
                    val file = files.getJSONObject(i)
                    SavedFile(file.getString("uri"), file.getString("mime"), file.getLong("size"))
                }
                SavedPost(post.getString("site"), post.getString("title"), entries, post.getLong("time"))
            }.getOrNull()?.takeIf { it.entries.isNotEmpty() }
        }
    }

    fun add(post: SavedPost) = synchronized(Library::class.java) {
        val data = JSONArray()
        for (entry in listOf(post) + all().take(99)) {
            val files = JSONArray()
            entry.entries.forEach {
                files.put(JSONObject().put("uri", it.uri).put("mime", it.mime).put("size", it.size))
            }
            data.put(JSONObject().put("site", entry.site).put("title", entry.title)
                .put("files", files).put("time", entry.time))
        }
        preferences.edit().putString("posts", data.toString()).apply()
    }

    fun clear() = synchronized(Library::class.java) { preferences.edit().remove("posts").apply() }
}

internal data class MediaType(val extension: String, val mime: String) {
    val isVideo get() = mime.startsWith("video/")
}

// Verify the bytes before publishing. A platform may return an HTML error page with HTTP 200.
internal fun identify(file: File): MediaType {
    val bytes = ByteArray(32)
    if (file.inputStream().buffered().use { it.read(bytes) } < 12) throw IOException("下载内容不完整")
    val header = String(bytes, Charsets.ISO_8859_1)
    val brand = header.substring(8, 12)
    return when {
        header.startsWith("\u00ff\u00d8\u00ff") -> MediaType("jpg", "image/jpeg")
        header.startsWith("\u0089PNG\r\n\u001a\n") -> MediaType("png", "image/png")
        header.startsWith("RIFF") && brand == "WEBP" -> MediaType("webp", "image/webp")
        header.startsWith("GIF8") -> MediaType("gif", "image/gif")
        header.startsWith("ftyp", 4) -> when (brand) {
            "avif", "avis" -> MediaType("avif", "image/avif")
            "heic", "heix", "mif1", "hevc", "msf1" -> MediaType("heic", "image/heic")
            "qt  " -> MediaType("mov", "video/quicktime")
            "M4A ", "M4B " -> throw IOException("未获取到视频画面")
            else -> MediaType("mp4", "video/mp4")
        }
        header.startsWith("\u001aE\u00df\u00a3") -> if (file.extension == "mkv")
            MediaType("mkv", "video/x-matroska") else MediaType("webm", "video/webm")
        header.startsWith("FLV") -> MediaType("flv", "video/x-flv")
        else -> throw IOException("平台没有返回有效的图片或视频，请重新分享作品")
    }
}

internal class Album(context: Context) {
    private val resolver = context.contentResolver

    /** Stage the entire post in MediaStore before exposing any of it in the gallery. */
    fun publish(site: String, title: String, files: List<File>, checkActive: () -> Unit): SavedPost {
        val now = System.currentTimeMillis()
        val created = mutableListOf<Uri>()
        val results = mutableListOf<SavedFile>()
        try {
            for ((index, source) in files.withIndex()) {
                checkActive()
                val type = identify(source)
                val collection = if (type.isVideo) MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                    else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                val folder = if (type.isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
                val name = "LinkCatch_" + site + "_" + now + "_" + (index + 1).toString().padStart(2, '0') + "." + type.extension
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(MediaStore.MediaColumns.MIME_TYPE, type.mime)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "$folder/LinkCatch")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val uri = resolver.insert(collection, values) ?: throw IOException("无法创建相册文件")
                created.add(uri)
                val output = resolver.openOutputStream(uri) ?: throw IOException("无法写入相册")
                output.use { out ->
                    source.inputStream().use { input ->
                        val buffer = ByteArray(128 * 1024)
                        while (true) {
                            checkActive()
                            val n = input.read(buffer)
                            if (n == -1) break
                            out.write(buffer, 0, n)
                        }
                    }
                }
                results.add(SavedFile(uri.toString(), type.mime, source.length()))
            }
            checkActive()
            val publish = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            created.forEach {
                if (resolver.update(it, publish, null, null) != 1) throw IOException("相册保存失败")
            }
            return SavedPost(site, title, results, now)
        } catch (error: Exception) {
            created.forEach { runCatching { resolver.delete(it, null, null) } }
            throw error
        }
    }
}
