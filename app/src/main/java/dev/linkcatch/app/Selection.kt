package dev.linkcatch.app

import android.graphics.Bitmap
import dev.linkcatch.app.extract.RemoteMedia
import dev.linkcatch.app.extract.china.BiliPart
import okhttp3.OkHttpClient
import java.io.IOException
import java.util.concurrent.CompletableFuture

internal enum class PickKind { IMAGE, VIDEO, PART, QUALITY }

internal data class PickItem(
    val kind: PickKind,
    val number: Int,
    val title: String = "",
    val durationSeconds: Long = 0,
    val preview: RemoteMedia? = null,
    val subtitle: String = ""
)

internal class SkippedLink : Exception()

/** The service owns this request. Activities can detach without losing the draft or the answer. */
internal class PickRequest(
    val site: Site,
    val title: String,
    val items: List<PickItem>,
    val batch: String,
    initialIndex: Int? = null,
    session: OkHttpClient? = null
) {
    // The draft belongs to the UI thread. Only a validated copy goes back to the worker.
    val selected = mutableSetOf<Int>()
    private val answer = CompletableFuture<List<Int>>()
    private val previews = session?.let { PreviewLoader(it) }
    val pending get() = !answer.isDone
    val quality = items.firstOrNull()?.kind == PickKind.QUALITY

    init {
        require(items.size > 1)
        if (quality) {
            require(items.all { it.kind == PickKind.QUALITY })
            selected.add(0)
        } else if (initialIndex != null) {
            require(initialIndex in items.indices)
            selected.add(initialIndex)
        }
    }

    fun confirm(indices: List<Int>) {
        if (quality && indices.size != 1) return
        if (indices.isEmpty() || indices.any { it !in items.indices }) return
        answer.complete(indices.distinct().sorted())
    }

    fun skip() { answer.complete(emptyList()) }

    fun awaitChoice(): List<Int> = try {
        answer.get().ifEmpty { throw SkippedLink() }
    } finally {
        previews?.close()
    }

    fun loadPreview(item: PickItem, maxSide: Int): Bitmap? =
        if (pending && item.preview != null) previews?.load(item.preview, maxSide) else null

    companion object {
        fun parts(parts: List<BiliPart>, requested: Int, batch: String): PickRequest {
            val index = parts.indexOfFirst { it.number == requested }
            if (index < 0) throw IOException("未找到链接指定的分集")
            return PickRequest(Site.BILIBILI, parts.first().videoTitle, parts.map {
                PickItem(PickKind.PART, it.number, it.title, it.durationSeconds)
            }, batch, index)
        }
    }
}
