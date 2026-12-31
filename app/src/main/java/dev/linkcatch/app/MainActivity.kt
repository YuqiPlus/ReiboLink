package dev.linkcatch.app

import android.Manifest
import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.os.Bundle
import android.text.*
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.*

class MainActivity : Ui() {
    private val library by lazy { Library(this) }
    private val history by lazy { History(this, library) }
    private lateinit var input: EditText
    private lateinit var recognition: TextView
    private lateinit var clear: View
    private lateinit var download: LinearLayout
    private lateinit var status: TextView
    private lateinit var bar: ProgressBar
    private lateinit var recent: LinearLayout
    private lateinit var more: View
    private var submitted: String? = null
    internal var selection: SelectionDialog? = null
        private set
    private var resetting = false
    private val compact get() = screen < 370

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = FrameLayout(this)
        fitInsets(root)
        val page = column().apply {
            val margin = if (compact) 16 else 21
            setPadding(margin.dp, 14.dp, margin.dp, 32.dp)
            isFocusableInTouchMode = true
            put(topBar(),h=46)
            put(composer(),top=22)
            put(section("支持平台", "全部平台") { platforms() },top=23)
            put(platformRow(),top=11)
            val heading = section("最近下载","全部记录") { history.showAll() }
            more = heading.getChildAt(1)
            put(heading,top=22)
            recent = put(column(),top=11)
        }
        val scroller = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            isFillViewport = true
            addView(page)
        }
        root.addView(scroller,FrameLayout.LayoutParams(minOf(resources.displayMetrics.widthPixels,620.dp),full,Gravity.CENTER_HORIZONTAL))
        setContentView(root)
        page.requestFocus()
        if (savedInstanceState == null) receive(intent) else {
            submitted = savedInstanceState.getString("submitted")
            input.setText(savedInstanceState.getString("draft"))
        }
    }

    private fun topBar() = row().apply {
        put(ImageView(this@MainActivity).apply { setImageResource(R.drawable.ic_launcher) },37,37)
        put(label("拾链",24,bold=true),wrap,left=10)
        spring()
        put(iconButton(Icon.SETTINGS,"设置") { settings() },44,44)
    }

    private fun composer() = column().apply {
        val margin = if (compact) 14 else 18
        setPadding(margin.dp,4.dp,margin.dp,18.dp)
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(color("EEF2FF"),color("E0E7FF"),color("E8EBFF"))).apply {
            cornerRadius = 26.dp.toFloat()
            setStroke(1.dp,color("DFE6FE"))
        }
        put(row().apply {
            put(column().apply {
                setPadding(2.dp,0,0,0)
                put(label("链接下载",if(compact) 23 else 26,bold=true))
                put(label("图集和分集可多选",if(compact) 12 else 14,color("5D698B")),top=7)
            },0,wrap,1f)
            put(Art(this@MainActivity,"hero"),if(compact) 102 else 135,103)
        },h=110)
        put(column().apply {
            background = box(16)
            setPadding(14.dp,12.dp,10.dp,9.dp)
            input = put(EditText(this@MainActivity).apply {
                id=R.id.draft
                isSaveEnabled=false
                background = null
                pad(0)
                setTextColor(ink)
                setHintTextColor(color("929BB2"))
                hint = "粘贴分享链接或完整文案"
                textSize = 16f
                setLineSpacing(3.dp.toFloat(),1f)
                gravity = Gravity.TOP or Gravity.START
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                filters = arrayOf(InputFilter.LengthFilter(ShareLinks.MAX_TEXT))
                isVerticalScrollBarEnabled = true
                setOnTouchListener { view, event ->
                    if (view.canScrollVertically(1) || view.canScrollVertically(-1)) {
                        view.parent.requestDisallowInterceptTouchEvent(event.action != android.view.MotionEvent.ACTION_UP)
                    }
                    false
                }
            },h=65)
            put(row().apply {
                put(Art(this@MainActivity, Icon.LINK),16,16)
                recognition = put(label("自动识别平台",12,muted).apply {
                    id=R.id.recognition
                    maxLines=1
                    ellipsize=TextUtils.TruncateAt.END
                },0,wrap,1f,left=5)
                clear = put(label("清空",13,muted).apply {
                    gravity=Gravity.CENTER
                    action { input.text.clear(); focusOff() }
                    visibility=View.GONE
                },47,38)
                put(row().apply {
                    gravity=Gravity.CENTER
                    put(Art(this@MainActivity,Icon.PASTE),16,16)
                    put(label("粘贴",14,blue,true),wrap,left=4)
                    action(11,color("EEF1FF")) { paste() }
                },75,36)
            })
        })
        input.addTextChangedListener(object: TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                clear.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
                val links = runCatching { ShareLinks.parse(s.toString()) }.getOrNull()
                recognition.text = when {
                    s.isNullOrBlank() -> "自动识别平台"
                    links.isNullOrEmpty() -> "未识别到链接"
                    links.size == 1 -> "已识别 " + links[0].site.label
                    else -> "已识别 " + links.size + " 条链接"
                }
                recognition.setTextColor(if (links.isNullOrEmpty()) muted else blue)
                if (!resetting && !Transfers.state.busy && Transfers.state.message.isNotEmpty()) Transfers.show(TransferState())
            }
        })
        download = put(row().apply { id=R.id.submit; gravity = Gravity.CENTER },h=55,top=14)
        bar = put(ProgressBar(this@MainActivity,null,android.R.attr.progressBarStyleHorizontal).apply {
            max=100
            visibility=View.GONE
        },h=6,top=10)
        status = put(label("",13).apply {
            setLineSpacing(3.dp.toFloat(),1f)
            visibility=View.GONE
        },top=10)
        renderButton(false)
    }

    private fun renderButton(busy: Boolean) {
        download.removeAllViews()
        with(download) {
            put(Art(this@MainActivity,if (busy) Icon.CROSS else Icon.DOWN),22,22)
            put(label(if (busy) "取消任务" else "解析并下载",17,if (busy) blue else white,true),wrap,left=8)
            action(16, if (busy) white else blue) {
                if (Transfers.state.busy) {
                    startService(Intent(this@MainActivity,DownloadService::class.java).setAction(DownloadService.CANCEL))
                } else submit()
            }
            tag=busy
        }
    }

    private fun section(title: String, link: String, onTap: () -> Unit) = row().apply {
        put(label(title,19,bold=true),0,wrap,1f)
        put(row().apply {
            put(label(link,13,muted),wrap)
            put(Art(this@MainActivity,Icon.NEXT),14,14,left=4)
            action { onTap() }
        },wrap,34)
    }

    private fun platformRow() = row().apply {
        background = box(20)
        pad(5,7)
        for (site in Site.entries.take(if(screen < 350) 4 else 5)) {
            put(column().apply {
                gravity=Gravity.CENTER
                put(Art(this@MainActivity,site),39,39)
                put(label(site.label,if(compact) 11 else 12,ink),wrap,top=8)
                action { platformHelp(site) }
            },0,86,1f)
        }
    }

    private fun paste() {
        val clip = getSystemService(ClipboardManager::class.java).primaryClip
        val text = SharedText.read(clip)
        if (text.isBlank()) return message("剪贴板中没有文字，请先复制分享链接")
        input.setText(text)
        focusOff()
    }

    private fun focusOff() {
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(input.windowToken,0)
        input.clearFocus()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        receive(intent)
    }

    private fun receive(source: Intent) {
        if (source.action != Intent.ACTION_SEND && source.action != Intent.ACTION_SEND_MULTIPLE) return
        val data = SharedText.read(source.clipData, source)
        if (data.isBlank()) return message("分享内容里没有文字链接")
        input.setText(data)
        focusOff()
        if (library.autoSave && !Transfers.state.busy) input.post { if (!isFinishing) submit() }
    }

    private fun submit() {
        focusOff()
        val draft=input.text.toString()
        val links = try { ShareLinks.parse(draft) } catch (e: java.io.IOException) {
            Transfers.show(TransferState(e.message.orEmpty(),failed=true))
            return
        }
        submitted=draft
        startTask(Intent(this,DownloadService::class.java).putExtra(DownloadService.LINKS,links.joinToString("\n") { it.url }))
        if (Build.VERSION.SDK_INT >= 33 && !library.askedNotifications &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            library.askedNotifications = true
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS),10)
        }
    }

    private fun startTask(intent: Intent) {
        if (Transfers.state.busy) return message("请等待当前任务完成")
        try {
            startForegroundService(intent)
            Transfers.show(TransferState("准备中",busy=true))
        } catch (_: Exception) {
            Transfers.show(TransferState("无法启动下载，请回到应用内重试",failed=true))
        }
    }

    private fun render(state: TransferState) {
        val pick = state.pick?.takeIf { it.pending }
        if (pick !== selection?.request) {
            selection?.dismiss()
            selection = null
            if (pick != null && !isFinishing && !isDestroyed) {
                selection = SelectionDialog(this, pick, pick::confirm, pick::skip).also { it.show() }
            }
        }
        if (download.tag != state.busy) renderButton(state.busy)
        bar.visibility = if(state.busy && pick == null) View.VISIBLE else View.GONE
        bar.isIndeterminate=state.percent<0
        if (state.percent>=0) bar.progress=state.percent
        status.visibility = if (state.message.isEmpty()) View.GONE else View.VISIBLE
        status.text = if (state.busy && state.percent >= 0)
            getString(R.string.transfer_percent, state.message, state.percent) else state.message
        status.setTextColor(if(state.failed) color("AC354B") else if(state.busy) blue else color("176659"))
        if (!state.busy && state.message.isNotEmpty()) {
            if (state.message.startsWith("已保存") && !state.failed && submitted == input.text.toString()) {
                submitted=null
                resetting=true
                input.setText("")
                resetting=false
            }
            history.recent(recent,more)
        }
    }

    private fun platforms() = sheet("支持平台") { dialog ->
        put(label("一次可粘贴最多 10 条作品链接，点平台查看支持的链接格式。",14,muted),top=3)
        for (site in Site.entries) put(row().apply {
            put(Art(this@MainActivity,site),32,32)
            put(label(site.label,15,bold=true),0,wrap,1f,left=12)
            put(Art(this@MainActivity,Icon.NEXT),16,16)
            action { dialog.dismiss(); platformHelp(site) }
        },h=54,top=3)
        put(label("优先获取平台公开提供的无水印版本。已嵌入画面的水印会保留。仅保存有权使用的内容。",13,muted),top=10)
    }

    private fun platformHelp(site: Site) = sheet(site.label) { dialog ->
        val kind = when(site) {
            Site.DOUYIN -> "视频、图文作品"
            Site.REDNOTE -> "视频笔记、图文笔记"
            Site.INSTAGRAM -> "Reels、公开帖子和图片轮播"
            Site.YOUTUBE -> "普通视频、Shorts 和公开回放"
            Site.TIKTOK -> "视频和公开图文"
            Site.BILIBILI -> "视频和多分 P 选择"
            else -> "单个公开视频"
        }
        val formats = when (site) {
            Site.DOUYIN -> "支持抖音短链、视频页、图文页，以及带作品编号的搜索页和作者页。"
            Site.REDNOTE -> "支持 xhslink 短链、发现页和搜索结果中的单篇笔记。请保留链接中问号后的分享参数。"
            Site.INSTAGRAM -> "支持帖子、Reels、IGTV 和分享短链。请复制具体帖子，避免使用账号主页。"
            Site.YOUTUBE -> "支持短链、网页版、移动版、音乐版和嵌入链接。只保存当前视频，多档清晰度可选，默认最高可用画质。"
            Site.BILIBILI -> "支持 b23.tv、bili2233.cn、BV 或 av 视频页及嵌入播放器。多分 P 可勾选多集或全选，默认选中链接指向的分集。"
            Site.TIKTOK -> "支持 vt、vm、/t/ 短链，以及视频页、图文页和嵌入播放器。"
            Site.X -> "支持 x.com 和 twitter.com 的帖子链接。选择帖子中的某个视频时请保留 /video/ 后的序号。"
            Site.VIMEO -> "支持单个视频页、播放器，以及频道、群组或专辑内的作品链接。"
        }
        put(label("支持" + kind,17,bold=true),top=4)
        put(label(formats,15,muted).apply { setLineSpacing(5.dp.toFloat(),1f) },top=12)
        put(label("打开作品，点「分享」并选择「拾链」，或复制链接后回到这里粘贴。",15,muted).apply {
            setLineSpacing(5.dp.toFloat(),1f)
        },top=12)
        put(label("可用性取决于网络及平台的公开访问权限。暂不支持需要登录的内容。",14,muted),top=14)
        put(label("知道了",16,white,true).apply {
            gravity=Gravity.CENTER
            action(14,blue) { dialog.dismiss() }
        },h=48,top=22)
    }

    @Suppress("DEPRECATION")
    private fun pickFolder(target: FolderTarget, dialog: Dialog) {
        if (Transfers.state.busy) return message("请在当前任务结束后更改保存位置")
        val picker = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(FOLDER_ACCESS or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION)
            library.folders.tree(target == FolderTarget.VIDEOS)?.let {
                putExtra(DocumentsContract.EXTRA_INITIAL_URI, Uri.parse(it))
            }
        }
        try {
            startActivityForResult(picker, target.request)
            dialog.dismiss()
        } catch (_: ActivityNotFoundException) {
            message("未找到系统文件选择器")
        }
    }

    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val target = FolderTarget.entries.firstOrNull { it.request == requestCode } ?: return
        val tree = data?.data
        if (resultCode == RESULT_OK && tree != null) {
            when {
                Transfers.state.busy -> message("请在当前任务结束后更改保存位置")
                !DocumentsContract.isTreeUri(tree) || (data.flags and FOLDER_ACCESS) != FOLDER_ACCESS ->
                    message("请选择允许读写的文件夹")
                else -> try {
                    contentResolver.takePersistableUriPermission(tree, FOLDER_ACCESS)
                    library.folders = library.folders.select(target, tree.toString())
                } catch (_: SecurityException) {
                    message("无法保留文件夹权限，请重新选择")
                }
            }
        }
        settings()
    }

    private fun settings() = sheet("设置") { dialog ->
        put(Switch(this@MainActivity).apply {
            text="收到分享后自动解析"
            textSize=16f
            setTextColor(ink)
            isChecked=library.autoSave
            setOnCheckedChangeListener { _, enabled -> library.autoSave=enabled }
        },h=50)
        put(label("图集、多分 P 和有多档画质的 YouTube 视频会等你选择，其他单项直接保存。预览和下载可能使用移动数据。",13,muted))
        val paths = mutableMapOf<Boolean, TextView>()
        val reset = label("恢复默认",14,blue)
        val group = Switch(this@MainActivity)
        fun refreshFolders() {
            val folders = library.folders
            paths.forEach { (video, label) -> label.text = folders.description(video) }
            reset.visibility = if (folders == SaveFolders()) View.GONE else View.VISIBLE
            group.isChecked = folders.bySite
        }
        put(row().apply {
            put(label("保存位置",16,bold=true),0,wrap,1f)
            put(reset.apply {
                action {
                    if (Transfers.state.busy) message("请在当前任务结束后更改保存位置")
                    else {
                        library.folders = SaveFolders()
                        refreshFolders()
                    }
                }
            },wrap,46)
        },h=46,top=12)
        put(column().apply {
            background = box(16,color("F5F7FF"))
            pad(12,2)
            fun destination(video: Boolean) {
                val target = if (video) FolderTarget.VIDEOS else FolderTarget.IMAGES
                put(row().apply {
                    pad(0,12)
                    put(column().apply {
                        put(label(if (video) "视频" else "图片",15,bold=true))
                        paths[video] = put(label("",13,muted),top=4)
                    },0,wrap,1f)
                    put(label("更改",14,blue),wrap,left=10)
                    action { pickFolder(target, dialog) }
                })
            }
            destination(false)
            divider()
            destination(true)
        })
        put(label("图片和视频使用同一文件夹",15,blue,true).apply {
            action { pickFolder(FolderTarget.BOTH, dialog) }
        },h=48)
        put(group.apply {
            text="按平台创建子文件夹"
            textSize=15f
            setTextColor(ink)
            setOnCheckedChangeListener { _, enabled ->
                val folders = library.folders
                if (enabled != folders.bySite) {
                    if (Transfers.state.busy) message("请在当前任务结束后更改保存位置")
                    else library.folders = folders.copy(bySite=enabled)
                    refreshFolders()
                }
            }
        },h=48)
        refreshFolders()
        put(label("仅影响新下载的文件。自定义文件夹中的内容可能不会在相册中显示。",13,muted))
        put(label("检查下载引擎更新",16,blue,true).apply {
            action { dialog.dismiss(); startTask(Intent(this@MainActivity,DownloadService::class.java).setAction(DownloadService.UPDATE)) }
        },h=47,top=14)
        put(label("从 GitHub 检查并校验 yt-dlp 稳定版，用于 YouTube、Instagram 等平台。",13,muted))
        put(label("清空下载记录",16,color("B53650")).apply {
            action { history.confirmClear { dialog.dismiss(); history.recent(recent, more) } }
        },h=48,top=8)
        put(label("拾链 " + BuildConfig.VERSION_NAME + "  ·  开源组件",14,muted).apply {
            action {
                dialog.dismiss()
                sheet("开源组件") {
                    put(label("ReiboLink · 拾链  " + BuildConfig.VERSION_NAME + "\n© 2026 YuqiPlus · GPL-3.0-only",14,muted),top=8)
                    put(label("在 GitHub 查看源码和第三方组件",15,blue,true).apply {
                        action {
                            val url = android.net.Uri.parse("https://github.com/YuqiPlus/ReiboLink")
                            try {
                                startActivity(Intent(Intent.ACTION_VIEW, url))
                            } catch (_: android.content.ActivityNotFoundException) {
                                message(url.toString())
                            }
                        }
                    },h=48)
                    val notices = listOf(
                        "拾链与 youtubedl-android · GPL v3" to "GPL-3.0",
                        "yt-dlp 与 EJS · Unlicense" to "Unlicense",
                        "FFmpeg · 许可声明" to "FFmpeg",
                        "Python · 许可声明" to "Python",
                        "QuickJS · MIT" to "QuickJS",
                        "OkHttp、Okio 与 Kotlin · Apache 2.0" to "Apache-2.0",
                        "yt-dlp 第三方声明" to "yt-dlp"
                    )
                    notices.forEach { (title, file) ->
                        put(label(title,15,blue).apply {
                            action {
                                val content = assets.open("licenses/$file.txt").bufferedReader().use { it.readText() }
                                sheet("许可文本") {
                                    put(label(content,13).apply { setTextIsSelectable(true) })
                                }
                            }
                        },h=48)
                    }
                }
            }
        },h=40)
    }

    override fun onStart() {
        super.onStart()
        Transfers.observe=::render
        if (Transfers.state.busy || Transfers.state.message.isEmpty()) history.recent(recent,more)
        render(Transfers.state)
    }

    override fun onStop() {
        Transfers.observe=null
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("draft",input.text.toString())
        outState.putString("submitted",submitted)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        selection?.dismiss()
        selection = null
        history.close()
        super.onDestroy()
    }
}
