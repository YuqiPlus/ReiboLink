package dev.linkcatch.app

import dev.linkcatch.app.extract.china.BiliPart
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

class SelectionTest {
    private fun gallery() = PickRequest(Site.DOUYIN, "图集", (1..5).map {
        PickItem(PickKind.IMAGE, it)
    }, "")

    @Test fun galleryRequiresExplicitChoiceAndReturnsOnlySelectedInOriginalOrder() {
        val request = gallery()
        assertTrue(request.selected.isEmpty())
        request.confirm(emptyList())
        request.confirm(listOf(0, 5))
        request.confirm(listOf(-1))
        assertTrue(request.pending)
        request.confirm(listOf(3, 0, 3))
        request.skip()
        assertEquals(listOf(0, 3), request.awaitChoice())
        assertFalse(request.pending)
    }

    @Test fun cancellationUnblocksTheWaitingWorkerAndCannotBeReplacedWithAll() {
        val request = gallery()
        val stopped = CompletableFuture.supplyAsync {
            try { request.awaitChoice(); false } catch (_: SkippedLink) { true }
        }
        request.skip()
        request.confirm(request.items.indices.toList())
        assertTrue(stopped.get(2, TimeUnit.SECONDS))
    }

    @Test fun preselectsResolvedPartButCanChooseSeveralOthers() {
        val parts = (1..4).map {
            BiliPart("https://www.bilibili.com/video/av123?p=$it".toHttpUrl(), it, "分集 $it", "作品", it * 20L)
        }
        val request = PickRequest.parts(parts, 3, "1/2")
        assertEquals("作品", request.title)
        assertEquals(setOf(2), request.selected)
        assertEquals(60L, request.items[2].durationSeconds)
        assertEquals("分集 3", request.items[2].title)
        request.confirm(listOf(3, 1))
        assertEquals(listOf("2", "4"), request.awaitChoice().map { parts[it].page.queryParameter("p") })
        assertThrows(IOException::class.java) { PickRequest.parts(parts, 5, "") }
    }
}
