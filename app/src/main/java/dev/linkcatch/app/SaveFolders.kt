package dev.linkcatch.app

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.IOException

internal enum class FolderTarget(val request: Int) { IMAGES(101), VIDEOS(102), BOTH(103) }

// A null tree keeps the system gallery destination for that media type.
internal data class SaveFolders(
    val images: String? = null,
    val videos: String? = null,
    val bySite: Boolean = false
) {
    fun select(target: FolderTarget, tree: String?) = when (target) {
        FolderTarget.IMAGES -> copy(images = tree)
        FolderTarget.VIDEOS -> copy(videos = tree)
        FolderTarget.BOTH -> copy(images = tree, videos = tree)
    }

    fun tree(video: Boolean) = if (video) videos else images
    fun albumPath(video: Boolean, site: String): String {
        val base = if (video) "Movies/LinkCatch" else "Pictures/LinkCatch"
        return if (bySite) "$base/$site" else base
    }

    fun description(video: Boolean): String {
        val tree = tree(video) ?: return albumPath(video, "〈平台名〉")
        val uri = Uri.parse(tree)
        val id = DocumentsContract.getTreeDocumentId(uri)
        val path = if (uri.authority == "com.android.externalstorage.documents") {
            id.replaceFirst("primary:", "内部存储/").replaceFirst(":", "/")
        } else "${uri.authority} / $id"
        return if (bySite) "$path/〈平台名〉" else path
    }
}

internal const val FOLDER_ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

// Keep read access for earlier posts even after the user changes the download folder.
internal fun ContentResolver.releaseUnusedFolders(folders: SaveFolders, history: List<SavedPost>) {
    val active = setOf(folders.images, folders.videos)
    val unused = persistedUriPermissions.filter {
        DocumentsContract.isTreeUri(it.uri) && it.uri.toString() !in active
    }
    if (unused.isEmpty()) return
    val retained = history.flatMap { post -> post.entries.map { it.uri.substringBefore("/document/") } }.toSet()
    for (grant in unused) {
        val flags = if (grant.uri.toString() in retained) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else FOLDER_ACCESS
        if (grant.isWritePermission || flags == FOLDER_ACCESS) {
            runCatching { releasePersistableUriPermission(grant.uri, flags) }
        }
    }
}

internal class DocumentFolder(private val resolver: ContentResolver) {
    private val directories = mutableMapOf<Pair<String, String?>, Uri>()

    fun create(tree: String, subfolder: String?, type: MediaType, name: String): Uri {
        try {
            val parent = directories.getOrPut(tree to subfolder) {
                val uri = Uri.parse(tree)
                val root = DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
                if (subfolder == null) root else childDirectory(root, subfolder)
            }
            return DocumentsContract.createDocument(resolver, parent, type.mime, name)
                ?: throw IOException("无法创建文件")
        } catch (e: Exception) {
            throw IOException("无法写入所选文件夹，请在设置中重新选择保存位置", e)
        }
    }

    private fun childDirectory(root: Uri, name: String): Uri {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(root, DocumentsContract.getDocumentId(root))
        val columns = arrayOf(Document.COLUMN_DISPLAY_NAME, Document.COLUMN_DOCUMENT_ID, Document.COLUMN_MIME_TYPE)
        val cursor = resolver.query(children, columns, null, null, null) ?: throw IOException("无法读取文件夹")
        cursor.use {
            while (it.moveToNext()) {
                if (it.getString(0) != name) continue
                if (it.getString(2) != Document.MIME_TYPE_DIR) throw IOException("存在同名文件")
                return DocumentsContract.buildDocumentUriUsingTree(root, it.getString(1))
            }
            if (it.extras.getBoolean(DocumentsContract.EXTRA_LOADING)) throw IOException("文件夹加载中")
        }
        return DocumentsContract.createDocument(resolver, root, Document.MIME_TYPE_DIR, name)
            ?: throw IOException("无法创建平台文件夹")
    }
}
