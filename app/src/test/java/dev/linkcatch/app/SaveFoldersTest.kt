package dev.linkcatch.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SaveFoldersTest {
    @Test fun defaultsKeepOriginalAlbumPaths() {
        val folders = SaveFolders()
        assertNull(folders.tree(false))
        assertNull(folders.tree(true))
        assertEquals("Pictures/LinkCatch", folders.albumPath(false, "抖音"))
        assertEquals("Movies/LinkCatch", folders.albumPath(true, "抖音"))
    }

    @Test fun destinationsCanBeSharedSplitOrResetIndividually() {
        val shared = SaveFolders().select(FolderTarget.BOTH, "one")
        assertEquals("one", shared.tree(true))
        assertEquals("one", shared.tree(false))
        val split = shared.select(FolderTarget.IMAGES, "two")
        assertEquals("two", split.tree(false))
        assertEquals("one", split.tree(true))
        assertEquals(SaveFolders(images = "two"), split.select(FolderTarget.VIDEOS, null))
        assertEquals(SaveFolders(), split.select(FolderTarget.BOTH, null))
    }

    @Test fun platformSubfoldersWorkWithMixedDestinations() {
        val folders = SaveFolders(bySite = true).select(FolderTarget.IMAGES, "custom")
        assertEquals("custom", folders.tree(false))
        assertNull(folders.tree(true))
        assertEquals("Movies/LinkCatch/哔哩哔哩", folders.albumPath(true, Site.BILIBILI.label))
        assertEquals("Pictures/LinkCatch/YouTube", folders.albumPath(false, Site.YOUTUBE.label))
    }
}
