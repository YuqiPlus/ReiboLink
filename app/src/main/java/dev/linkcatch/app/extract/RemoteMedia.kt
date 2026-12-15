package dev.linkcatch.app.extract

import java.io.IOException

data class RemoteMedia(
    val url: String,
    val title: String,
    val isVideo: Boolean,
    val headers: Map<String, String> = emptyMap(),
    val thumbnailUrl: String? = null,
    val backupUrls: List<String> = emptyList()
) {
    val urls get() = (listOf(url) + backupUrls).distinct().take(6)

    internal fun <T> downloadFromSources(checkActive: () -> Unit, attempt: (String) -> T): T {
        var failure: IOException? = null
        for (source in urls) {
            checkActive()
            try {
                return attempt(source)
            } catch (e: IOException) {
                checkActive()
                if (e is StorageFailure) throw e
                failure = e
            }
        }
        throw checkNotNull(failure)
    }
}

internal class StorageFailure : IOException("存储空间不足，请清理后重试")
