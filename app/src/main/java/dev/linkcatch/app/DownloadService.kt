package dev.linkcatch.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.io.File
import java.io.IOException
import java.util.concurrent.CancellationException
import kotlin.concurrent.thread

internal data class TransferState(
    val message: String = "",
    val percent: Int = -1,
    val busy: Boolean = false,
    val failed: Boolean = false,
    val pick: PickRequest? = null
)

/** Observed only while the activity is started. The service owns the task across rotations. */
internal object Transfers {
    var state = TransferState()
        private set
    var observe: ((TransferState) -> Unit)? = null
    fun show(value: TransferState) {
        state = value
        observe?.invoke(value)
    }
}

class DownloadService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }
    private var current: DownloadRun? = null
    private var lastShown = 0L
    private var lastNotification = 0L

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null || intent.action == CANCEL) {
            current?.cancel() ?: stopSelf()
            return START_NOT_STICKY
        }
        if (current != null) return START_NOT_STICKY
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, "下载进度", NotificationManager.IMPORTANCE_LOW)
        )
        val updating = intent.action == UPDATE
        val initial = TransferState(if (updating) "正在检查下载引擎" else "正在准备下载", busy = true)
        startForeground(NOTIFICATION, notification(initial))
        Transfers.show(initial)
        val run = DownloadRun(this) { request ->
            main.post {
                if (!request.pending) return@post
                val action = when {
                    request.quality -> "请选择视频清晰度"
                    request.site == Site.BILIBILI -> "请选择分集"
                    else -> "请选择要保存的内容"
                }
                val state = TransferState(request.site.label + " · " + action, busy = true, pick = request)
                Transfers.show(state)
                notifications.notify(NOTIFICATION, notification(state))
            }
        }
        current = run
        thread(name = "linkcatch-download") {
            val result = try {
                // Clean up abandoned temporary files from an interrupted process.
                File(cacheDir, "transfers").listFiles()?.forEach { it.deleteRecursively() }
                if (updating) TransferState(run.update()) else download(run, intent.getStringExtra(LINKS).orEmpty())
            } catch (_: CancellationException) {
                TransferState("已取消")
            } catch (e: Exception) {
                if (run.cancelled) TransferState("已取消") else TransferState(readable(e), failed = true)
            }
            main.post {
                if (current === run) {
                    current = null
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    Transfers.show(result)
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun download(run: DownloadRun, text: String): TransferState {
        val links = ShareLinks.parse(text)
        val library = Library(this)
        val failures = mutableListOf<String>()
        var images = 0
        var videos = 0
        var duplicates = 0
        var skipped = 0
        links.forEachIndexed { index, link ->
            if (run.cancelled) return@forEachIndexed
            val batch = if (links.size > 1) "" + (index + 1) + "/" + links.size else ""
            val prefix = if (batch.isNotEmpty()) batch + " · " else ""
            try {
                run.save(link, batch, onSaved = { post ->
                    library.add(post)
                    val videoCount = post.entries.count { it.mime.startsWith("video/") }
                    images += post.entries.size - videoCount
                    videos += videoCount
                }) { pct, message ->
                    val value = TransferState(prefix + link.site.label + " · " + message, pct, busy = true)
                    main.post {
                        if (current !== run || run.cancelled) return@post
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastShown >= 120 || Transfers.state.message != value.message) {
                            lastShown = now
                            Transfers.show(value)
                        }
                        if (now - lastNotification >= 800) {
                            lastNotification = now
                            notifications.notify(NOTIFICATION, notification(value))
                        }
                    }
                }
            } catch (_: SkippedLink) {
                if (!run.cancelled) skipped++
            } catch (_: AlreadySaved) {
                duplicates++
            } catch (e: Exception) {
                if (!run.cancelled) failures.add(link.site.label + " · " + readable(e))
            }
        }
        val counts = listOfNotNull(
            if (images > 0) "$images 张图片" else null, if (videos > 0) "$videos 个视频" else null
        ).joinToString("、")
        val message = listOfNotNull(
            if (run.cancelled) "已取消" else null,
            if (counts.isNotEmpty()) "已保存 $counts 到相册" else null,
            if (duplicates > 0) "已跳过 $duplicates 条重复链接" else null,
            if (skipped == 0) null else if (links.size == 1) "已取消选择" else "已跳过 $skipped 条链接",
            if (failures.isNotEmpty()) failures.distinct().joinToString("\n") else null
        ).joinToString("\n")
        return TransferState(message, failed = failures.isNotEmpty())
    }

    private fun readable(error: Exception): String {
        val message = error.message.orEmpty()
        return when {
            "ENOSPC" in message || "No space left" in message -> "存储空间不足，请清理后重试"
            error is IOException && message.any { it in '\u4e00'..'\u9fff' } && "://" !in message -> message.take(140)
            error is IOException -> "网络连接或文件写入失败，请检查网络和可用空间"
            else -> "暂时无法保存，请重新复制完整的作品链接"
        }
    }

    private fun notification(value: TransferState): Notification {
        val app = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val cancel = PendingIntent.getService(this, 1, Intent(this, DownloadService::class.java).setAction(CANCEL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle("拾链")
            .setContentText(value.message)
            .apply {
                if (value.pick == null) setProgress(100, value.percent.coerceAtLeast(0), value.percent < 0)
                else setContentTitle("拾链 · 点按返回选择")
            }
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(app)
            .addAction(Notification.Action.Builder(null, "取消", cancel).build())
            .build()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        current?.cancel()
        current = null
        Transfers.show(TransferState("系统已暂停长时间下载，请稍后重试", failed = true))
        stopSelf()
    }

    override fun onDestroy() {
        current?.cancel()
        current = null
        super.onDestroy()
    }

    companion object {
        private const val NOTIFICATION = 45
        private const val CHANNEL = "transfer"
        const val LINKS = "links"
        const val CANCEL = "dev.linkcatch.app.cancel"
        const val UPDATE = "dev.linkcatch.app.update"
    }
}
