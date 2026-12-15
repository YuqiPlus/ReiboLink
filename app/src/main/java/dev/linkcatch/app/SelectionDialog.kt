package dev.linkcatch.app

import android.app.Dialog
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.ColorDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.TextView
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.Future

/** A request owns its selection so that rotating the activity only replaces the views. */
internal class SelectionDialog(
    private val ui: Ui,
    val request: PickRequest,
    private val onConfirm: (List<Int>) -> Unit,
    private val onCancel: () -> Unit
) {
    private val items = request.items
    private val parts = items.first().kind == PickKind.PART
    private val quality = request.quality
    private val rowsOnly = parts || quality
    private val photos = items.all { it.kind == PickKind.IMAGE }
    private val short = ui.resources.configuration.screenHeightDp < 480
    private val width = minOf(ui.screen - 24, if (short) 552 else 492)
    private val maxHeight = (ui.resources.configuration.screenHeightDp - 84).coerceAtLeast(208)
    private val columns = if (rowsOnly) 1 else minOf(items.size, when {
        width >= 440 -> 4
        width >= 310 -> 3
        else -> 2
    })
    private val rowHeight = if (rowsOnly) 66 else (width - 32 - 8 * (columns - 1)) / columns
    private val thumbnailWorkers = Executors.newFixedThreadPool(3)
    private val previewWorker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var closed = false
    val dialog = Dialog(ui)
    private var preview: Dialog? = null
    private val grid = GridView(ui).named(R.id.pick_list)
    private val selectAll = ui.label("", 14, blue, true).named(R.id.pick_all)
    private val count = ui.label("", 13, ink, true).named(R.id.pick_count)
    private val confirm = ui.label("", 16, white, true).named(R.id.pick_download)

    private fun <T : View> T.named(res: Int) = apply {
        id = res
        tag = resources.getResourceEntryName(res)
    }

    fun find(tag: String): View? = preview?.window?.decorView?.findViewWithTag<View>(tag)
        ?: dialog.window?.decorView?.findViewWithTag<View>(tag)

    fun show() = with(ui) {
        if (closed || dialog.isShowing) return@with
        val rows = (items.size + columns - 1) / columns
        val panelHeight = minOf(maxHeight, rows * (rowHeight + 8) - 8 + if (short) 118 else 190)
        val panel = column().apply {
            background = box(24)
            setPadding(16.dp, (if (short) 4 else 10).dp, 16.dp, (if (short) 8 else 16).dp)
            put(row().apply {
                put(Art(ui, request.site), 26, 26)
                val heading = when {
                    quality -> "选择清晰度"
                    parts -> "选择分集"
                    photos -> "选择图片"
                    else -> "选择内容"
                }
                put(label(heading, 19, ink, true), ui.wrap, left = 9)
                if (short) put(count, 0, ui.wrap, 1f, left = 12) else spring()
                if (!quality) put(selectAll.apply {
                    gravity = Gravity.CENTER
                    action {
                        val all = request.selected.size == items.size
                        request.selected.clear()
                        if (!all) request.selected.addAll(items.indices)
                        update()
                    }
                }, 78, 44)
            }, h = 44)
            if (!short) {
                val caption = listOf(request.batch, request.title.ifBlank { request.site.label })
                    .filter(String::isNotBlank).joinToString("  ·  ")
                put(label(caption, 13, muted).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                }, h = 22)
            }
            put(grid.apply {
                numColumns = columns
                horizontalSpacing = 8.dp
                verticalSpacing = 8.dp
                stretchMode = GridView.STRETCH_COLUMN_WIDTH
                selector = ColorDrawable(Color.TRANSPARENT)
                clipToOutline = true
                background = box(14)
                adapter = object : BaseAdapter() {
                    override fun getCount() = items.size
                    override fun getItem(position: Int) = items[position]
                    override fun getItemId(position: Int) = position.toLong()
                    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                        val cell = convertView as? Cell ?: if (rowsOnly) PartCell() else Tile()
                        cell.bind(position)
                        return cell
                    }
                }
                setRecyclerListener { (it as? Tile)?.release() }
            },  ui.full, 0, 1f, top = if (short) 4 else 10)
            if (!short) put(row().apply {
                put(count, 0, ui.wrap, 1f)
                val tip = when {
                    quality -> "默认最高可用画质"
                    parts -> "按分集顺序保存"
                    else -> "点按缩略图预览"
                }
                put(label(tip, 12, muted), ui.wrap)
            }, h = 40)
            put(row().apply {
                val cancel = if (request.batch.isBlank()) "取消" else "跳过此条"
                put(label(cancel, 15, ink, true).named(R.id.pick_cancel).apply {
                    gravity = Gravity.CENTER
                    action(14, color("EFF1F8")) { dialog.cancel() }
                }, 94, 48)
                put(confirm.apply {
                    gravity = Gravity.CENTER
                    action(14, blue) {
                        if (closed || request.selected.isEmpty()) return@action
                        val chosen = items.indices.filter { it in request.selected }
                        dismiss()
                        onConfirm(chosen)
                    }
                }, 0, 48, 1f, left = 10)
            }, h = 48, top = if (short) 10 else 0)
        }
        dialog.setCanceledOnTouchOutside(false)
        dialog.setOnCancelListener {
            if (!closed) {
                dismiss()
                onCancel()
            }
        }
        update()
        display(dialog, panel, panelHeight)
        if (rowsOnly) request.selected.minOrNull()?.let { grid.setSelection(maxOf(it - 1, 0)) }
    }

    private fun display(target: Dialog, panel: View, height: Int) = with(ui) {
        target.requestWindowFeature(Window.FEATURE_NO_TITLE)
        target.setContentView(panel)
        target.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.CENTER)
            setDimAmount(.4f)
            setLayout(this@SelectionDialog.width.dp, height.dp)
        }
        target.show()
    }

    fun dismiss() {
        if (closed) return
        closed = true
        preview?.dismiss()
        dialog.dismiss()
        thumbnailWorkers.shutdownNow()
        previewWorker.shutdownNow()
        main.removeCallbacksAndMessages(null)
    }

    private fun toggle(position: Int) {
        if (position !in items.indices) return
        if (quality) request.selected.clear()
        if (!request.selected.add(position)) request.selected.remove(position)
        update()
    }

    private fun update() {
        val size = request.selected.size
        val unit = if (parts) "集" else if (photos) "张" else "项"
        selectAll.text = if (size == items.size) "取消全选" else "全选"
        if (quality) {
            val level = items[request.selected.single()].title
            count.text = ui.getString(R.string.quality_selected, level)
            confirm.text = ui.getString(R.string.quality_download, level)
        } else {
            count.text = ui.getString(R.string.pick_count, size, items.size, unit)
            confirm.text = ui.getString(R.string.pick_download, size)
        }
        confirm.isEnabled = size > 0
        confirm.alpha = if (size > 0) 1f else .42f
        // Updating only visible checkmarks keeps current thumbnail requests and scroll position.
        for (i in 0 until grid.childCount) (grid.getChildAt(i) as? Cell)?.updateCheck()
    }

    private abstract inner class Cell : FrameLayout(ui) {
        val marker = Marker()
        var index = -1
        init {
            layoutParams = AbsListView.LayoutParams(ui.full, with(ui) { rowHeight.dp })
        }

        fun bind(position: Int) {
            if (position != index) {
                index = position
                render(items[position])
            }
            updateCheck()
        }

        abstract fun render(item: PickItem)

        fun updateCheck() = with(ui) {
            if (index !in items.indices) return@with
            val checked = index in request.selected
            marker.checked = checked
            foreground = if (checked) box(14, Color.TRANSPARENT).apply { setStroke(2.dp, blue) } else null
            val info = items[index]
            val name = when (info.kind) {
                PickKind.IMAGE -> "图片 " + info.number
                PickKind.VIDEO -> "视频 " + info.number
                PickKind.PART -> "P" + info.number + " " + info.title
                PickKind.QUALITY -> info.title + " " + info.subtitle
            }
            val check = if (rowsOnly) this@Cell else marker
            check.tag = "pick_toggle_" + index
            check.contentDescription = (if (checked && quality) "已选" else if (checked) "已选，取消选择" else "选择") + name
        }
    }

    private inner class PartCell : Cell() {
        private val badge = ui.label("", 13, blue, true)
        private val partTitle = ui.label("", 15, ink, true)
        private val duration = ui.label("", 12, muted)
        init {
            with(ui) {
                action(14, color("F6F7FC")) { toggle(index) }
                addView(row().apply {
                    setPadding(10.dp, 0, 0, 0)
                    put(badge.apply {
                        gravity = Gravity.CENTER
                        background = box(10, color("E8ECFF"))
                    }, if (quality) 68 else 50, 34)
                    put(column().apply {
                        put(partTitle.apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
                        put(duration, top = 4)
                    }, 0, ui.wrap, 1f, left = 10)
                    put(marker, 46, 46)
                }, LayoutParams(ui.full, ui.full))
            }
        }

        override fun render(item: PickItem) {
            if (quality) {
                badge.text = item.title
                partTitle.text = when {
                    index == 0 -> "最高画质"
                    item.number >= 2160 -> "超高清"
                    item.number >= 1440 -> "QHD"
                    item.number >= 1080 -> "全高清"
                    item.number >= 720 -> "高清"
                    item.number >= 480 -> "标清"
                    else -> "节省流量"
                }
                duration.text = item.subtitle
                return
            }
            badge.text = ui.getString(R.string.pick_part, item.number)
            partTitle.text = item.title.ifBlank { "第 " + item.number + " 集" }
            val seconds = item.durationSeconds
            duration.visibility = if (seconds > 0) VISIBLE else GONE
            duration.text = if (seconds >= 3600) {
                String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
            } else String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60)
        }
    }

    private inner class Tile : Cell() {
        private val picture = Picture(false)
        private val number = ui.label("", 11, white, true)
        init {
            with(ui) {
                action(14, color("EDF0FB")) { open(index) }
                clipToOutline = true
                addView(picture, LayoutParams(ui.full, ui.full))
                addView(number.apply {
                    gravity = Gravity.CENTER
                    background = box(8, color("A019203A"))
                    pad(6, 2)
                }, LayoutParams(ui.wrap, 21.dp, Gravity.BOTTOM or Gravity.START).apply {
                    setMargins(7.dp, 0, 0, 7.dp)
                })
                addView(marker.apply {
                    isFocusable = true
                    setOnClickListener { toggle(index) }
                }, LayoutParams(44.dp, 44.dp, Gravity.TOP or Gravity.END))
            }
        }

        override fun render(item: PickItem) {
            tag = "pick_open_" + index
            number.text = if (item.kind == PickKind.VIDEO) ui.getString(R.string.pick_video, item.number)
                else item.number.toString()
            contentDescription = "预览第 " + item.number + " 项"
            picture.image.tag = "pick_image_" + index
            picture.load(item)
        }

        fun release() {
            index = -1
            picture.clear()
        }
    }

    private inner class Marker : View(ui) {
        private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
        var checked = false
            set(value) { field = value; invalidate() }

        override fun onDraw(canvas: Canvas) {
            canvas.translate(width / 2f, height / 2f)
            val d = resources.displayMetrics.density
            canvas.scale(d, d)
            pen.style = Paint.Style.FILL
            pen.color = if (checked) blue else if (rowsOnly) white else color("60000000")
            canvas.drawCircle(0f, 0f, 11f, pen)
            pen.style = Paint.Style.STROKE
            pen.strokeWidth = 1.7f
            pen.color = if (rowsOnly && !checked) color("B1BAD4") else white
            canvas.drawCircle(0f, 0f, 11f, pen)
            if (checked && quality) {
                pen.style = Paint.Style.FILL
                canvas.drawCircle(0f, 0f, 4.5f, pen)
            } else if (checked) {
                pen.strokeWidth = 2.2f
                canvas.drawLine(-5f, 0f, -1f, 4f, pen)
                canvas.drawLine(-1f, 4f, 5f, -4f, pen)
            }
        }
    }

    private inner class Picture(private val large: Boolean) : FrameLayout(ui) {
        val image = ImageView(ui).apply {
            scaleType = if (large) ImageView.ScaleType.FIT_CENTER else ImageView.ScaleType.CENTER_CROP
        }
        private val hint = ui.label("", if (large) 14 else 12, if (large) white else muted)
        private var task: Future<*>? = null
        private var generation = 0
        init {
            addView(image, LayoutParams(ui.full, ui.full))
            hint.gravity = Gravity.CENTER
            addView(hint, LayoutParams(ui.full, ui.wrap, Gravity.CENTER))
        }
        fun clear() {
            generation++
            task?.cancel(true)
            task = null
            image.setImageDrawable(null)
        }
        fun load(item: PickItem) {
            clear()
            if (closed) return
            isClickable = false
            if (item.preview == null) {
                hint.text = if (item.kind == PickKind.VIDEO) "暂无封面" else "暂无预览"
                return
            }
            val ticket = generation
            hint.text = "加载中…"
            val workers = if (large) previewWorker else thumbnailWorkers
            val side = if (large) 1600 else with(ui) { rowHeight.dp.coerceAtMost(480) }
            task = workers.submit {
                val bitmap = try { request.loadPreview(item, side) } catch (_: Exception) { null }
                main.post {
                    if (closed || ticket != generation || ui.isDestroyed) return@post
                    if (bitmap != null) {
                        image.setImageBitmap(bitmap)
                        hint.text = ""
                    } else if (large) {
                        hint.text = "加载失败，点按重试"
                        setOnClickListener { load(item) }
                    } else hint.text = "预览失败"
                }
            }
        }
    }

    private fun open(initial: Int) = with(ui) {
        if (closed || preview != null || initial !in items.indices) return@with
        val target = Dialog(ui)
        preview = target
        var position = initial
        val picture = Picture(true).apply {
            image.named(R.id.pick_preview_image)
            background = box(14, ink)
            clipToOutline = true
        }
        val caption = label("", 17, ink, true)
        val previous = label("上一项", 14, blue, true).named(R.id.pick_preview_prev)
        val next = label("下一项", 14, blue, true).named(R.id.pick_preview_next)
        val choice = label("", 15, white, true).named(R.id.pick_preview_toggle)
        fun updateChoice() {
            choice.text = if (position in request.selected) "取消选择" else "选中此项"
        }
        fun showItem(index: Int) {
            if (index !in items.indices) return
            position = index
            val item = items[index]
            val format = if (item.kind == PickKind.VIDEO) R.string.pick_video_preview else R.string.pick_image_preview
            caption.text = ui.getString(format, position + 1, items.size)
            previous.isEnabled = index > 0
            next.isEnabled = index < items.lastIndex
            for (button in listOf(previous, next)) button.alpha = if (button.isEnabled) 1f else .4f
            updateChoice()
            picture.load(item)
        }
        val panel = column().apply {
            background = box(24)
            setPadding(12.dp, 6.dp, 12.dp, 12.dp)
            put(row().apply {
                put(caption, 0, ui.wrap, 1f, left = 6)
                put(iconButton(Icon.CROSS, "关闭预览") { target.dismiss() }.named(R.id.pick_preview_close), 44, 44)
            })
            put(picture, ui.full, 0, 1f, top = 4)
            put(row().apply {
                for (button in listOf(previous, choice, next)) button.gravity = Gravity.CENTER
                previous.action { showItem(position - 1) }
                next.action { showItem(position + 1) }
                choice.action(14, blue) { toggle(position); updateChoice() }
                put(previous, 0, 46, 1f)
                put(choice, 0, 46, 1.35f)
                put(next, 0, 46, 1f)
            }, h = 46, top = 8)
        }
        target.setOnDismissListener {
            picture.clear()
            preview = null
        }
        display(target, panel, minOf(maxHeight, 810))
        showItem(initial)
    }
}
