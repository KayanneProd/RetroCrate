package com.kayanne.retrocrate.data.persistence

import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import com.kayanne.retrocrate.domain.model.Game
import com.kayanne.retrocrate.domain.model.Platform
import com.kayanne.retrocrate.feature.detail.isBlankImage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CatalogStoreTest {

    @Test
    fun `a saved catalog reads back, and an older format reads as nothing`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        CatalogStore.initialize(context)
        val games = listOf(
            Game(id = "snes:a", title = "Alpha", platform = Platform.SNES, releaseYear = 1991, genres = listOf("Action")),
            Game(id = "snes:b", title = "Beta: The Sequel", platform = Platform.SNES),
        )
        CatalogStore.save(Platform.SNES, games)
        assertEquals(games, CatalogStore.load(Platform.SNES))
        assertNull(CatalogStore.load(Platform.N64))

        // A file from another schema version is ignored (and re-fetched by the caller).
        val file = CatalogStore.fileOf(Platform.SNES)
        file.writeText("1\n" + file.readText().substringAfter('\n'))
        assertNull(CatalogStore.load(Platform.SNES))
    }

    @Test
    fun `black or flat pictures count as blank, real ones don't`() {
        fun filled(color: Int) = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        assertTrue(isBlankImage(filled(0xFF000000.toInt())))
        assertTrue(isBlankImage(filled(0xFF0A0A0A.toInt())))
        assertTrue(isBlankImage(filled(0xFF7F7F7F.toInt())))
        val scene = filled(0xFF102040.toInt()).apply {
            for (x in 0 until 64) for (y in 0 until 24) setPixel(x, y, 0xFFE0C060.toInt())
        }
        assertFalse(isBlankImage(scene))
        assertFalse(isBlankImage(null))
    }
}
