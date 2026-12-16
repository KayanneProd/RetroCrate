package com.kayanne.retrocrate.smoke

import android.os.Looper
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ActivityScenario
import com.kayanne.retrocrate.MainActivity
import com.kayanne.retrocrate.data.persistence.CatalogStore
import com.kayanne.retrocrate.data.repository.GameCatalogRepository
import com.kayanne.retrocrate.data.repository.LoadStatus
import com.kayanne.retrocrate.data.source.openvgdb.OpenVgdbSource
import com.kayanne.retrocrate.domain.model.Game
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Launches the whole app over a catalog saved the old way (one DataStore blob), as after an update. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w854dp-h480dp-land-xxhdpi")
class LaunchSmokeTest {
    @Suppress("UNCHECKED_CAST")
    @Test
    fun `launches over an old catalog and moves it to files`() {
        val field = CatalogStore::class.java.getDeclaredField("dataStore").apply { isAccessible = true }
        val store = field.get(CatalogStore) as DataStore<Preferences>
        val platforms = OpenVgdbSource.SUPPORTED_PLATFORMS
        runBlocking {
            store.edit { prefs ->
                for (p in platforms) {
                    val games = (0 until 1500).map { i ->
                        Game(id = "${p.name}:$i", title = "Game $i of ${p.displayName}", platform = p, releaseYear = 1990 + i % 20,
                            description = "A description that is long enough to look like the real thing. ".repeat(4), genres = listOf("Action"))
                    }
                    prefs[stringPreferencesKey("catalog_${p.name.lowercase()}")] = Json.encodeToString(games)
                    prefs[intPreferencesKey("catalog_version_${p.name.lowercase()}")] = 5
                }
            }
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            repeat(150) {
                shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(100)
                if (GameCatalogRepository.status.value is LoadStatus.Ready && GameCatalogRepository.catalog.value.size >= platforms.size * 1500) return@repeat
            }
            shadowOf(Looper.getMainLooper()).idle()
        }
        println("status=${GameCatalogRepository.status.value} catalog=${GameCatalogRepository.catalog.value.size}")
        assertTrue(platforms.all { CatalogStore.fileOf(it).exists() })
        assertTrue(GameCatalogRepository.catalog.value.size >= platforms.size * 1500)
    }
}
