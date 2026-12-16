package com.kayanne.retrocrate.data.persistence

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import com.kayanne.retrocrate.domain.model.Game
import com.kayanne.retrocrate.domain.model.Platform
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import java.io.File

// Persists parsed catalogs, one file per platform, so a cold start reads them all at once in
// parallel and streams each off disk (no tens-of-MB string in memory). A small header line carries
// the version, which invalidates stale snapshots when the Game schema changes (kotlinx-serialization
// will happily decode old shapes but fields may be missing).
//
// Earlier versions kept every platform in one Preferences DataStore blob, which had to be read whole
// before any platform could decode and rewritten whole on each save. Those are moved over to files
// the first time each platform is read, then dropped from the DataStore.
object CatalogStore {

    // Bump on any change to how Game is built so old snapshots get re-fetched.
    // v1 = Vimm's-shaped catalog (no genres). v2 = OpenVGDB-shaped (genres, descriptions, etc.).
    // v3 = real-art only (verified cover required; junk/fake titles filtered out).
    // v4 = adds Game.releaseDate (YYYYMMDD) for accurate newest-first sorting.
    // v5 = broadened catalog (cover-less real titles with description+genre now included).
    private const val CURRENT_VERSION = 5
    private lateinit var dataStore: DataStore<Preferences>
    private lateinit var dir: File

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

    fun initialize(context: Context) {
        if (::dataStore.isInitialized) return
        val appContext = context.applicationContext
        dir = File(appContext.filesDir, "catalog").apply { mkdirs() }
        dataStore = PreferenceDataStoreFactory.create(
            produceFile = { appContext.preferencesDataStoreFile("catalog") },
        )
    }

    // Moves run one at a time: each rewrites the old DataStore file, and doing them all at once
    // held several copies of a tens-of-MB catalog in memory together.
    private val migrating = Mutex()

    // Never throws: a catalog that can't be read is simply not cached, and gets fetched again.
    suspend fun load(platform: Platform): List<Game>? = withContext(Dispatchers.IO) {
        if (!::dataStore.isInitialized) return@withContext null
        readFile(platform) ?: runCatching { migrating.withLock { migrate(platform) } }
            .onFailure { Log.w("CatalogStore", "Couldn't move the old $platform catalog", it) }
            .getOrNull()
    }

    suspend fun save(platform: Platform, games: List<Game>) = withContext(Dispatchers.IO) {
        if (!::dataStore.isInitialized) return@withContext
        writeFile(platform, games)
    }

    @OptIn(ExperimentalSerializationApi::class)
    private fun readFile(platform: Platform): List<Game>? {
        val file = fileOf(platform)
        if (!file.exists()) return null
        return runCatching {
            file.inputStream().buffered(1 shl 16).use { input ->
                val header = readLine(input)
                if (header.toIntOrNull() != CURRENT_VERSION) return null
                json.decodeFromStream<List<Game>>(input)
            }
        }.getOrNull()
    }

    @OptIn(ExperimentalSerializationApi::class)
    private fun writeFile(platform: Platform, games: List<Game>) {
        val file = fileOf(platform)
        val temp = File(file.path + ".tmp")
        runCatching {
            temp.outputStream().buffered(1 shl 16).use { out ->
                out.write("$CURRENT_VERSION\n".toByteArray())
                json.encodeToStream(games, out)
            }
            if (!temp.renameTo(file)) { file.delete(); temp.renameTo(file) }
        }.onFailure { temp.delete() }
    }

    // A platform still in the old DataStore blob: decoded once, written as its own file, then dropped.
    private suspend fun migrate(platform: Platform): List<Game>? {
        val prefs = dataStore.data.first()
        if (prefs[catalogKey(platform)] == null) return null
        val games = prefs[catalogKey(platform)]
            ?.takeIf { prefs[versionKey(platform)] == CURRENT_VERSION }
            ?.let { raw -> runCatching { json.decodeFromString<List<Game>>(raw) }.getOrNull() }
        if (games != null) writeFile(platform, games)
        // Only once the file is safely written; otherwise the old copy stays for next time.
        if (games == null || fileOf(platform).exists()) {
            dataStore.edit { it.remove(catalogKey(platform)); it.remove(versionKey(platform)) }
        }
        return games
    }

    private fun readLine(input: java.io.InputStream): String {
        val sb = StringBuilder()
        while (true) {
            val b = input.read()
            if (b < 0 || b == '\n'.code) break
            sb.append(b.toChar())
        }
        return sb.toString().trim()
    }

    // Internal for tests.
    internal fun fileOf(platform: Platform) = File(dir, "${platform.name.lowercase()}.json")

    private fun catalogKey(platform: Platform) =
        stringPreferencesKey("catalog_${platform.name.lowercase()}")

    private fun versionKey(platform: Platform) =
        intPreferencesKey("catalog_version_${platform.name.lowercase()}")
}
