package dev.linkcatch.app

import android.app.AlertDialog
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.text.TextUtils
import android.text.format.Formatter
import android.util.Size
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

internal class History(private val ui: Ui, private val library: Library) {
    private val images = Executors.newFixedThreadPool(2)
    private val dateFormat = SimpleDateFormat("MM-dd HH:mm",Locale.CHINA)

    fun recent(area: LinearLayout, more: View) = with(ui) {
        val posts = library.all()
        more.visibility = if (posts.isEmpty()) View.GONE else View.VISIBLE
        area.removeAllViews()
        area.background = box(20)
        area.pad(12,5)
        if (posts.isEmpty()) area.put(column().apply {
            gravity=Gravity.CENTER
            put(Art(ui,"empty"),96,61)
            put(label("还没有下载记录",15,ink,true),wrap,top=9)
            put(label("也可以从其他应用直接分享链接到拾链",13,muted).apply {
                gravity=Gravity.CENTER
            },wrap,top=7)
        },h=171) else posts.take(3).forEachIndexed { i, post ->
            if (i>0) area.divider()
            area.put(postRow(post),h=84)
        }
    }

    fun showAll() = with(ui) {
        sheet("下载记录") {
            val posts=library.all()
            put(label("共 " + posts.size + " 条 · 仅保留最近 100 条记录",13,muted))
            // Load the history in pages to bound thumbnail work.
            val list=put(column(),top=10)
            val more=put(label("加载更多",14,blue).apply { gravity=Gravity.CENTER },h=45)
            var count=0
            fun append() {
                for (post in posts.drop(count).take(12)) {
                    list.put(postRow(post),h=82)
                    count++
                }
                if(count>=posts.size) more.visibility=View.GONE
            }
            more.action { append() }
            append()
        }
    }

    private fun postRow(post: SavedPost) = with(ui) {
        row().apply {
            pad(3,0)
            put(thumbnail(post.entries.first()),56,56)
            put(column().apply {
                put(label(post.title,15,ink,true).apply {
                    maxLines=1
                    ellipsize=TextUtils.TruncateAt.END
                })
                val count = if (post.entries.size>1) " · " + post.entries.size + " 项" else ""
                put(label(post.site + count + " · " + dateFormat.format(Date(post.time)),12,muted),top=6)
            },0,wrap,1f,left=12)
            put(Art(ui,Icon.NEXT),17,17,left=4)
            action { details(post) }
        }
    }

    private fun details(post: SavedPost) = with(ui) {
        sheet(post.site + " · " + post.entries.size + " 项") {
            put(label(post.title,16,bold=true).apply { maxLines=3; ellipsize=TextUtils.TruncateAt.END })
            put(label("点按文件打开  ·  " + Formatter.formatFileSize(ui,post.entries.sumOf { it.size }),13,muted),top=8)
            put(label("分享" + if (post.entries.size>1) "全部" else "文件",15,white,true).apply {
                gravity=Gravity.CENTER
                action(14,blue) { share(post.entries) }
            },h=48,top=15)
            post.entries.forEachIndexed { i, file ->
                put(row().apply {
                    put(thumbnail(file),57,57)
                    val type=if(file.mime.startsWith("video/")) "视频" else "图片"
                    put(column().apply {
                        put(label(type + " " + (i+1),15,bold=true))
                        put(label(file.mime.substringAfter('/').uppercase() + " · " + Formatter.formatFileSize(ui,file.size),12,muted),top=4)
                    },0,wrap,1f,left=12)
                    put(iconButton(Icon.SHARE,"分享文件") { share(listOf(file)) },44,44)
                    action { open(file) }
                },h=74,top=5)
            }
        }
    }

    private fun thumbnail(file: SavedFile) = with(ui) {
        val image=ImageView(ui).apply {
            background=box(12,color("EEF1FB"))
            clipToOutline=true
            scaleType=ImageView.ScaleType.CENTER_CROP
            setImageResource(R.drawable.ic_launcher)
        }
        images.execute {
            val content = runCatching {
                ui.contentResolver.loadThumbnail(Uri.parse(file.uri), Size(180,180),null)
            }.getOrNull()
            image.post { if(content!=null && !ui.isDestroyed) image.setImageBitmap(content) }
        }
        image
    }

    private fun open(file: SavedFile) = with(ui) {
        val intent=Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(file.uri),file.mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            startActivity(intent)
        } catch (_: Exception) { message("文件已移动，或未安装可打开此文件的应用") }
    }

    private fun share(files: List<SavedFile>) = with(ui) {
        val uris=ArrayList(files.map { Uri.parse(it.uri) })
        val mime=files.map { it.mime.substringBefore('/') }.distinct().singleOrNull()?.plus("/*") ?: "*/*"
        val intent=if(uris.size==1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM,uris.first())
            else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM,uris)
        intent.type=mime
        intent.clipData=ClipData.newRawUri("媒体文件",uris.first()).apply {
            uris.drop(1).forEach { addItem(ClipData.Item(it)) }
        }
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            startActivity(Intent.createChooser(intent,"分享"))
        } catch (_: Exception) { message("暂时无法分享文件") }
    }

    fun confirmClear(onCleared: () -> Unit) {
        AlertDialog.Builder(ui).setTitle("清空下载记录？")
            .setMessage("相册中的图片和视频会保留。")
            .setNegativeButton("取消",null)
            .setPositiveButton("清空") { _,_ -> library.clear(); onCleared() }.show()
    }

    fun close() { images.shutdownNow() }
}
