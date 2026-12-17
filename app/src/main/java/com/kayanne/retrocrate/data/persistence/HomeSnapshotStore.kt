package com.kayanne.retrocrate.data.persistence

import android.content.Context
import com.kayanne.retrocrate.domain.model.Game
import com.kayanne.retrocrate.domain.model.GameCollection
import com.kayanne.retrocrate.domain.model.Platform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** What Home showed last time: a hundred-odd games, read in a blink at the next launch. */
@Serializable
data class HomeSnapshot(
    val featured: List<Game> = emptyList(),
    val newArrivals: List<Game> = emptyList(),
    val popular: List<Game> = emptyList(),
    val trendingClassics: List<Game> = emptyList(),
    val discover: List<Game> = emptyList(),
    val genres: List<String> = emptyList(),
    val platforms: List<Platform> = emptyList(),
    val collections: List<GameCollection> = emptyList(),
)

/**
 * Keeps the last Home on disk, so the next launch opens straight onto it while the full catalog
 * (tens of thousands of games) loads behind. The live rails replace it the moment they're ready.
 */
object HomeSnapshotStore {

    private const val VERSION = 1
    private var file: File? = null
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    fun initialize(context: Context) {
        if (file == null) file = File(context.applicationContext.filesDir, "home_snapshot_v$VERSION.json")
    }

    suspend fun load(): HomeSnapshot? = withContext(Dispatchers.IO) {
        val f = file?.takeIf { it.exists() } ?: return@withContext null
        runCatching { json.decodeFromString<HomeSnapshot>(f.readText()) }.getOrNull()
    }

    suspend fun save(snapshot: HomeSnapshot) = withContext(Dispatchers.IO) {
        val f = file ?: return@withContext
        val temp = File(f.path + ".tmp")
        runCatching {
            temp.writeText(json.encodeToString(snapshot))
            if (!temp.renameTo(f)) { f.delete(); temp.renameTo(f) }
        }.onFailure { temp.delete() }
    }
}
