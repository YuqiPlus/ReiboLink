package dev.linkcatch.app

import android.app.Activity
import android.app.Instrumentation
import android.content.ClipData
import android.content.ContentUris
import android.content.Intent
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.MediaStore
import java.io.File
import java.util.concurrent.CancellationException
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLException
import com.yausername.youtubedl_android.YoutubeDLRequest

/** Run with am instrument -w -e links 'URL1,URL2' [-e engine true] [-e keep true]. */
class SmokeRunner : Instrumentation() {
    private var options = Bundle()

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        options = arguments ?: Bundle()
        start() // Instrumentation starts onStart() on its own worker thread.
    }

    override fun onStart() {
        val links = options.getString("links").orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
        if (options.getString("folders").toBoolean()) {
            checkFolders()
            return
        }
        if (options.containsKey("pick")) {
            checkPicker(links)
            return
        }
        if (options.getString("share").toBoolean()) {
            // Test the app's own receiving activity. No chooser or external recipient is involved.
            checkShare(links)
            return
        }
        val keep = options.getString("keep").toBoolean()
        val engine = options.getString("engine").toBoolean()
        var failed = false
        var passed = 0
        var files = 0

        if (engine) {
            try {
                YoutubeDL.init(targetContext.applicationContext)
                FFmpeg.init(targetContext.applicationContext)
                val request = YoutubeDLRequest(emptyList<String>()).addOption("--ignore-config").addOption("--version")
                val result = YoutubeDL.execute(request)
                val version = result.out.trim()
                check(result.exitCode == 0 && version.matches(Regex("""\d{4}\.\d{2}\.\d{2}(?:\.\d+)?""")))
                report("yt-dlp $version OK")
            } catch (e: Throwable) {
                failed = true
                report("Engine FAILED ${e.javaClass.simpleName}")
            }
        } else if (links.isEmpty()) {
            failed = true
            report("Supply -e links 'URL1,URL2' or -e engine true")
        }

        links.forEachIndexed { index, url ->
            val label = "Link ${index + 1}"
            var stage = "parse"
            try {
                val link = ShareLinks.parse(url).single()
                stage = "download"
                report("$label ${link.site.name}")
                var lastStep = ""
                val posts = mutableListOf<SavedPost>()
                val run = DownloadRun(targetContext) { request ->
                    request.confirm(request.selected.toList().ifEmpty { request.items.indices.toList() })
                }
                run.save(link, "", posts::add) { _, step ->
                    if (step != lastStep) report("$label $step")
                    lastStep = step
                }
                val post = posts.single()
                try {
                    stage = "check entries"
                    check(post.entries.isNotEmpty())
                    post.entries.forEachIndexed { i, file ->
                        stage = "verify file ${i + 1}"
                        val (width, height) = verify(file)
                        files++
                        report("$label file ${i + 1} ${file.mime} ${width}x$height ${file.size} bytes OK")
                    }
                } finally {
                    if (!keep) {
                        for (file in post.entries) {
                            try {
                                deleteTestFile(file)
                            } catch (e: Exception) {
                                failed = true
                                report("$label cleanup FAILED ${e.javaClass.simpleName}")
                            }
                        }
                    }
                }
                passed++
            } catch (e: Throwable) {
                // Exception messages can include download URLs, titles, or private file paths.
                failed = true
                val chain = generateSequence(e) { it.cause }.take(4).joinToString("/") { it.javaClass.simpleName }
                val reason = e.message.orEmpty().takeIf { it.contains(Regex("[一-龥]")) && "://" !in it }.orEmpty()
                report("$label $stage FAILED $chain $reason")
                if (options.getString("diagnostics").toBoolean()) {
                    val detail = generateSequence(e) { it.cause }.filterIsInstance<YoutubeDLException>()
                        .firstOrNull()?.message.orEmpty()
                    detail.lineSequence().filter { "ERROR:" in it || "WARNING:" in it ||
                        it.contains("Retrying") || it.startsWith("[download]") ||
                        it.contains("blocked") || it.contains("denied") ||
                        it.contains("Error:") || it.contains("Exception:") }.toList().takeLast(24)
                        .forEach { line ->
                            val sanitized = line.replace(Regex("""https?://\S+"""), "<url>")
                                .replace(Regex("""/data/[^,"]+"""), "<file>")
                            report(sanitized.take(280))
                        }
                }
            }
        }

        val outcome = if (failed) "FAILED" else "OK"
        finish(if (failed) Activity.RESULT_CANCELED else Activity.RESULT_OK, Bundle().apply {
            putString(REPORT_KEY_STREAMRESULT, "Smoke $outcome ($passed/${links.size} links, $files files verified)\n")
        })
    }

    /** -e share true exercises the actual UI and Android service. Use on a disposable test device. */
    private fun checkShare(links: List<String>) {
        val library = Library(targetContext)
        val auto = library.autoSave
        val asked = library.askedNotifications
        val outcome = runCatching {
            val aliases = options.getString("aliases").toBoolean()
            require(links.size == if (aliases) 4 else 2)
            library.autoSave = false
            library.askedNotifications = true
            val text = if (aliases) links.joinToString("\n") else "[分享的视频] " + links[0].replace("://", "\\://") +
                "，[${links[1]}，](${links[1]}，)试试"
            val expected = ShareLinks.parse(text)
            check(expected.size == links.size)
            val clip = ClipData.newHtmlText("Title", "分享的作品", "<a href=\"${links[0]}\">分享的作品</a>")
            check(ShareLinks.parse(SharedText.read(clip)).single() == expected.first())
            val uris = ClipData.newRawUri("URL", Uri.parse(links[0]))
            uris.addItem(ClipData.Item(links[1]))
            check(ShareLinks.parse(SharedText.read(uris)) == expected.take(2))
            report("HTML and multi-item clipboard OK")
            val intent = Intent(targetContext, MainActivity::class.java)
                .setType("text/plain").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (aliases) {
                intent.action = Intent.ACTION_SEND_MULTIPLE
                intent.putCharSequenceArrayListExtra(Intent.EXTRA_TEXT, ArrayList<CharSequence>(links))
            } else {
                intent.action = Intent.ACTION_SEND
                intent.putExtra(Intent.EXTRA_TEXT, text)
            }
            val activity = startActivitySync(intent)
            waitForIdleSync()
            val started = System.currentTimeMillis()
            var accepted = false
            runOnMainSync {
                accepted = activity.findViewById<TextView>(R.id.draft).text.toString() == text &&
                    activity.findViewById<TextView>(R.id.recognition).text.toString().contains("${links.size} 条") &&
                    activity.findViewById<View>(R.id.submit).performClick()
            }
            check(accepted)
            report("Received ${links.size} links and started download")
            var state = TransferState()
            do {
                Thread.sleep(500)
                runOnMainSync {
                    state = Transfers.state
                    // Legacy share checks confirm every picture and the link's requested part.
                    val dialog = (activity as MainActivity).selection
                    if (dialog != null && dialog.request.pending) {
                        if (dialog.request.selected.isEmpty()) dialog.find("pick_all")?.performClick()
                        dialog.find("pick_download")?.performClick()
                    }
                }
            } while (state.busy && System.currentTimeMillis() - started < 180000L)
            val posts = library.all().filter { it.time >= started }
            check(!state.busy && !state.failed && posts.size == 2)
            if (aliases) {
                check(state.message.contains("跳过 2 条重复链接"))
                report("Skipped 2 aliases after resolving short URLs")
            }
            posts.forEach { post -> post.entries.forEach { verify(it) } }
            report("UI / foreground service / history OK, " + posts.sumOf { it.entries.size } + " files")
        }
        library.autoSave = auto
        library.askedNotifications = asked
        finish(if (outcome.isSuccess) Activity.RESULT_OK else Activity.RESULT_CANCELED, Bundle().apply {
            putString(REPORT_KEY_STREAMRESULT, outcome.fold({ "Share OK\n" }, {
                "Share FAILED ${it.javaClass.simpleName} at ${it.stackTrace.firstOrNull()?.lineNumber}\n"
            }))
        })
    }

    private fun <T> ui(block: () -> T): T {
        var result: Result<T>? = null
        runOnMainSync { result = runCatching(block) }
        return checkNotNull(result).getOrThrow()
    }

    private fun waitUntil(seconds: Int, condition: () -> Boolean) {
        val deadline = android.os.SystemClock.elapsedRealtime() + seconds * 1000
        while (!ui(condition)) {
            check(android.os.SystemClock.elapsedRealtime() < deadline)
            Thread.sleep(120)
        }
    }

    /** Exercise the real UI on a disposable device. This leaves the resulting posts for inspection. */
    private fun checkPicker(links: List<String>) {
        val mode = options.getString("pick")
        val auto = options.getString("auto").toBoolean()
        val library = Library(targetContext)
        val previousAuto = library.autoSave
        val asked = library.askedNotifications
        val result = runCatching {
            require(links.isNotEmpty())
            library.autoSave = auto
            library.askedNotifications = true
            val text = links.joinToString("\n")
            val started = System.currentTimeMillis()
            val intent = Intent(targetContext, MainActivity::class.java).setType("text/plain")
                .setAction(Intent.ACTION_SEND).putExtra(Intent.EXTRA_TEXT, text)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val activity = startActivitySync(intent) as MainActivity
            waitForIdleSync()
            if (!auto) check(ui { activity.findViewById<View>(R.id.submit).performClick() })
            var expectedPosts = 0
            var expectedFiles = 0
            var wantedQuality: Int? = null
            for (index in links.indices) {
                waitUntil(60) {
                    activity.selection?.request?.pending == true || !Transfers.state.busy
                }
                val picker = checkNotNull(ui { activity.selection })
                val request = picker.request
                val isParts = request.items.first().kind == PickKind.PART
                val size = request.items.size
                fun click(tag: String) = ui {
                    val view = checkNotNull(picker.find(tag))
                    check(view.isEnabled && view.performClick())
                }
                waitUntil(5) { picker.find("pick_toggle_0") != null }
                report("Picker " + request.site + " count=" + size + " default=" +
                    ui { request.selected.map { request.items[it].number } })
                check(library.all().count { it.time >= started } == expectedPosts)
                check(size >= 2)
                if (request.quality) {
                    val levels = request.items.map { it.number }
                    report("YouTube resolutions " + levels)
                    check(levels == levels.distinct().sortedDescending())
                    check(ui { request.selected == setOf(0) && picker.find("pick_all") == null })
                } else if (isParts) {
                    val part = options.getString("part")?.toIntOrNull()
                    if (part != null) check(ui { request.items[request.selected.single()].number == part })
                } else {
                    check(ui { request.selected.isEmpty() && picker.find("pick_download")?.isEnabled == false })
                    waitUntil(30) { (picker.find("pick_image_0") as? ImageView)?.drawable != null }
                    report("Thumbnail decoded")
                }
                Thread.sleep((options.getString("pause")?.toLongOrNull() ?: 0L) * 1000)
                if (mode == "cancel" || (mode == "skip" && index == 0)) {
                    click("pick_cancel")
                    waitUntil(5) { !request.pending }
                    continue
                }
                if (request.quality) {
                    val level = options.getString("quality")?.toIntOrNull() ?: request.items.first().number
                    val at = request.items.indexOfFirst { it.number == level }
                    check(at >= 0)
                    if (at != 0) {
                        if (ui { picker.find("pick_toggle_" + at) == null }) {
                            ui { (picker.find("pick_list") as android.widget.GridView).setSelection(at) }
                            waitUntil(5) { picker.find("pick_toggle_" + at) != null }
                        }
                        click("pick_toggle_" + at)
                    }
                    check(ui { request.selected == setOf(at) })
                    wantedQuality = level
                } else if (mode != "current" || !isParts) {
                    click("pick_all")
                    check(ui { request.selected.size == size })
                    click("pick_all")
                    check(ui { request.selected.isEmpty() && picker.find("pick_download")?.isEnabled == false })
                    if (isParts) {
                        click("pick_toggle_1")
                        click("pick_toggle_0")
                    } else {
                        click("pick_open_0")
                        waitUntil(30) { (picker.find("pick_preview_image") as? ImageView)?.drawable != null }
                        click("pick_preview_next")
                        click("pick_preview_toggle")
                        click("pick_preview_close")
                        waitForIdleSync()
                        check(ui { request.selected == setOf(1) })
                        if (size > 2) click("pick_toggle_2")
                        report("Full preview / next / selection OK")
                    }
                }
                val selected = ui { request.selected.sorted() }
                report("Confirmed numbers " + selected.map { request.items[it].number })
                expectedPosts += if (isParts) selected.size else 1
                expectedFiles += selected.size
                click("pick_download")
                waitUntil(5) { !request.pending }
            }
            waitUntil(160) { !Transfers.state.busy }
            val posts = library.all().filter { it.time >= started }
            val entries = posts.flatMap { it.entries }
            check(!ui { Transfers.state.failed })
            check(posts.size == expectedPosts && entries.size == expectedFiles)
            if (mode == "parts") {
                check(posts.map { it.title.substringBefore(" ") }.reversed() == listOf("P1","P2"))
            }
            entries.forEach {
                val (width, height) = verify(it)
                wantedQuality?.let { q ->
                    check(minOf(width, height) == q)
                    report("Selected " + q + "p decoded " + width + "x" + height)
                }
            }
            report("Verified " + posts.size + " records, " + entries.size + " decoded files")
        }
        library.autoSave = previousAuto
        library.askedNotifications = asked
        if (result.isFailure) {
            val e = result.exceptionOrNull()!!
            report(e.javaClass.simpleName + " " + e.stackTrace.take(6).joinToString { it.methodName + "(" + it.lineNumber + ")" })
            report(ui { Transfers.state.message }.takeIf { "://" !in it }.orEmpty().take(160))
            ui { (Transfers.state.pick)?.skip() }
        }
        finish(if (result.isSuccess) Activity.RESULT_OK else Activity.RESULT_CANCELED, Bundle().apply {
            putString(REPORT_KEY_STREAMRESULT, if (result.isSuccess) "Picker OK\n" else "Picker FAILED\n")
        })
    }

    private fun deleteTestFile(file: SavedFile) {
        val resolver = targetContext.contentResolver
        val uri = Uri.parse(file.uri)
        if (DocumentsContract.isTreeUri(uri)) {
            check(DocumentsContract.deleteDocument(resolver, uri))
        } else {
            check(uri.authority == MediaStore.AUTHORITY && ContentUris.parseId(uri) > 0)
            check(resolver.delete(uri, null, null) == 1)
        }
    }

    // Verify routing and byte-for-byte output without contacting a content platform.
    private fun checkFolders() {
        val outcome = runCatching {
            val folders = Library(targetContext).folders
            val dir = java.nio.file.Files.createTempDirectory(targetContext.cacheDir.toPath(), "folder-test").toFile()
            val files = listOf(File(dir, "image").apply { writeText("RIFFxxxxWEBPVP8X") },
                File(dir, "video").apply { writeText("xxxxftypisom") })
            try {
                val album = Album(targetContext)
                val post = album.publish("抖音", "test", files) {}
                try {
                    check(post.entries.size == 2)
                    post.entries.forEachIndexed { i, file ->
                        val uri = Uri.parse(file.uri)
                        val tree = folders.tree(i == 1)
                        if (tree == null) check(uri.authority == MediaStore.AUTHORITY)
                        else check(file.uri.startsWith("$tree/document/"))
                        val bytes = targetContext.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
                        check(bytes.contentEquals(files[i].readBytes()))
                    }
                    report("Image and video readback OK, custom=${folders.images != null}/${folders.videos != null}, grouped=${folders.bySite}")
                } finally {
                    post.entries.forEach(::deleteTestFile)
                }
                var checks = 0
                val cancelled = runCatching {
                    album.publish("抖音", "cancel", files) {
                        if (++checks == 4) throw CancellationException()
                    }
                }
                check(cancelled.exceptionOrNull() is CancellationException)
            } finally {
                dir.deleteRecursively()
            }
        }
        finish(if (outcome.isSuccess) Activity.RESULT_OK else Activity.RESULT_CANCELED, Bundle().apply {
            putString(REPORT_KEY_STREAMRESULT, outcome.fold({ "Folders OK\n" }, {
                "Folders FAILED ${it.javaClass.simpleName} at ${it.stackTrace.firstOrNull()}\n"
            }))
        })
    }

    private fun verify(file: SavedFile): Pair<Int, Int> {
        val resolver = targetContext.contentResolver
        val uri = Uri.parse(file.uri)
        check(file.size > 0)
        if (!DocumentsContract.isTreeUri(uri)) {
            check(uri.authority == MediaStore.AUTHORITY)
            val columns = arrayOf(MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.IS_PENDING)
            checkNotNull(resolver.query(uri, columns, null, null, null)).use { cursor ->
                check(cursor.moveToFirst() && cursor.getLong(0) == file.size && cursor.getInt(1) == 0)
            }
        }
        checkNotNull(resolver.openFileDescriptor(uri, "r")).use { descriptor ->
            check(descriptor.statSize == file.size)
            val fd = descriptor.fileDescriptor
            if (file.mime.startsWith("image/")) {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFileDescriptor(fd, null, bounds)
                val width = bounds.outWidth
                val height = bounds.outHeight
                check(width > 0 && height > 0)
                // Decode pixels as well as the header, with bounded memory for large galleries.
                val sample = BitmapFactory.Options().apply {
                    inSampleSize = 1
                    while (maxOf(width, height) / inSampleSize > 512) inSampleSize *= 2
                }
                checkNotNull(BitmapFactory.decodeFileDescriptor(fd, null, sample)).recycle()
                return width to height
            }
            check(file.mime.startsWith("video/"))
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(fd)
                val width = checkNotNull(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)).toInt()
                val height = checkNotNull(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)).toInt()
                check(width > 0 && height > 0)
                val duration = checkNotNull(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)).toLong()
                val audio = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"
                check(duration > 0)
                report("duration=${duration}ms audio=$audio")
                for (at in listOf(0L, duration * 500, duration * 900)) {
                    checkNotNull(retriever.getScaledFrameAtTime(at, MediaMetadataRetriever.OPTION_CLOSEST, 320, 320)).recycle()
                }
                return width to height
            } finally {
                retriever.release()
            }
        }
    }

    private fun report(message: String) {
        sendStatus(0, Bundle().apply { putString(REPORT_KEY_STREAMRESULT, "$message\n") })
    }
}
