package com.kayanne.retrocrate.feature.library

import com.kayanne.retrocrate.data.library.LibraryFile
import com.kayanne.retrocrate.data.persistence.DownloadHistoryStore
import com.kayanne.retrocrate.domain.model.Game
import com.kayanne.retrocrate.domain.model.Platform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class LibraryStateTest {

    private val catalog = listOf(
        Game(id = "a", title = "Alpha", platform = Platform.SNES),
        Game(id = "b", title = "Beta", platform = Platform.N64),
    )
    private fun entry(id: String, title: String, platform: Platform, file: String, at: Long) =
        DownloadHistoryStore.Entry(id, title, platform.name, file, null, at)

    private fun file(name: String, platform: Platform) = LibraryFile(name, platform, 1, "$platform/$name")

    @Test
    fun deletedFileDropsOutOnceScanned() {
        val history = listOf(entry("a", "Alpha", Platform.SNES, "alpha.sfc", 2), entry("b", "Beta", Platform.N64, "beta.z64", 1))
        val state = buildState(setOf(Platform.SNES, Platform.N64), listOf(file("alpha.sfc", Platform.SNES)), emptyList(), catalog, history)
        assertEquals(listOf("a"), state.onDevice.map { it.game.id })
    }

    @Test
    fun beforeScanEverythingInHistoryCounts() {
        val history = listOf(entry("a", "Alpha", Platform.SNES, "alpha.sfc", 2))
        val state = buildState(setOf(Platform.SNES), null, emptyList(), catalog, history)
        assertEquals(1, state.onDevice.size)
        assertFalse(state.scanned)
    }

    @Test
    fun unmatchedFilesAreListedSeparately_andUnknownGamesKeepTheirTitle() {
        val history = listOf(entry("gone", "Removed From Catalog", Platform.SNES, "x.sfc", 1))
        val files = listOf(file("x.sfc", Platform.SNES), file("hack.sfc", Platform.SNES))
        val state = buildState(setOf(Platform.SNES), files, listOf("b", "a"), catalog, history)
        assertEquals("Removed From Catalog", state.onDevice.single().game.title)
        assertEquals(listOf("hack.sfc"), state.otherFiles.map { it.name })
        assertEquals(listOf("a", "b"), state.wishlist.map { it.id }) // newest-added first
    }
}
