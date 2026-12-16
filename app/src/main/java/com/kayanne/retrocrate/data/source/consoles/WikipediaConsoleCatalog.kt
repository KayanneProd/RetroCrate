package com.kayanne.retrocrate.data.source.consoles

import android.content.Context
import android.util.Log
import com.kayanne.retrocrate.data.source.feed.PublishedFeed
import com.kayanne.retrocrate.data.source.vimms.VimmsPaths
import com.kayanne.retrocrate.domain.model.Game
import com.kayanne.retrocrate.domain.model.Platform
import com.kayanne.retrocrate.domain.model.Source
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The catalog for consoles that no ROM-naming project covers well: libretro has box art for 67 PS3
 * and 12 Xbox 360 games, and titledb knows about 70 Switch 2 games. Wikipedia covers them all.
 *
 * A weekly GitHub Actions job (tools/consoles, .github/workflows/consoles.yml) lists every game
 * Wikidata says runs on each of these consoles and has an English Wikipedia article, with its
 * cover, release date, publisher, genres and opening paragraph, and publishes one file. The app
 * downloads that file.
 */
object WikipediaConsoleCatalog {

    private const val TAG = "ConsoleCatalog"

    // The consoles catalogued this way. The weekly job reads this list (through
    // tools/popularity/catalog_sources.json) and finds each console by its display name.
    val PLATFORMS: List<Platform> = listOf(Platform.PS3, Platform.XBOX_360, Platform.SWITCH_2)

    private val feed = PublishedFeed("consoles.json", TAG)
    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()

    private val _games = MutableStateFlow<List<Game>>(emptyList())
    val games: StateFlow<List<Game>> = _games.asStateFlow()

    @Serializable
    internal data class Feed(val generated: String = "", val consoles: Map<String, List<Entry>> = emptyMap())

    @Serializable
    internal data class Entry(
        val title: String,
        val article: String = "",
        val art: String? = null,
        val year: Int? = null,
        val date: Int? = null,
        val publisher: String? = null,
        val genres: List<String> = emptyList(),
        val description: String? = null,
    )

    internal fun parse(body: String, today: Int = todayStamp()): List<Game> {
        val feed = json.decodeFromString<Feed>(body)
        return PLATFORMS.flatMap { platform ->
            feed.consoles[platform.displayName].orEmpty().filter { it.isOut(today) }.map { it.toGame(platform) }
        }.distinctBy { it.id }
    }

    /**
     * Only games that are already out: there's nothing to download for an announced one. Known to
     * be out when its release day has come, or, with only a year known, when that year is over.
     * With no date at all, it isn't shown. Checked against today's date on the device, so a game
     * appears on its release day, without waiting for the next weekly catalog.
     */
    private fun Entry.isOut(today: Int): Boolean = when {
        date != null -> date <= today
        year != null -> year < today / 10000
        else -> false
    }

    private fun todayStamp(): Int {
        val c = java.util.Calendar.getInstance()
        return c.get(java.util.Calendar.YEAR) * 10000 +
            (c.get(java.util.Calendar.MONTH) + 1) * 100 + c.get(java.util.Calendar.DAY_OF_MONTH)
    }

    private fun Entry.toGame(platform: Platform): Game = Game(
        id = "wiki:${platform.name.lowercase()}:${slug(article.ifBlank { title })}",
        title = title,
        platform = platform,
        releaseYear = year,
        releaseDate = date,
        publisher = publisher,
        genres = genres,
        description = description,
        boxArtUrl = art,
        heroArtUrl = art,
        sources = listOf(
            Source(
                id = "wiki-rom:${platform.name.lowercase()}:${slug(title)}",
                siteName = if (VimmsPaths.vaults(platform)) "Vimm's Lair" else "Internet Archive",
                region = null,
                sizeBytes = null,
                resolveUrl = title,
            ),
        ),
    )

    private fun slug(s: String): String = s.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')

    /** The last download, read before the catalog is first shown. */
    suspend fun loadCached(context: Context) = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (_games.value.isEmpty()) {
                feed.cached(context)?.let { body -> runCatching { _games.value = parse(body) } }
            }
        }
    }

    /** Fetches a newer catalog if one is due. */
    suspend fun refresh(context: Context) = withContext(Dispatchers.IO) {
        loadCached(context)
        mutex.withLock {
            feed.refreshIfDue(context) { body ->
                val parsed = runCatching { parse(body) }.onFailure { Log.w(TAG, "consoles.json unreadable", it) }.getOrDefault(emptyList())
                if (parsed.isNotEmpty()) {
                    _games.value = parsed
                    Log.i(TAG, "Console catalog: ${parsed.size} games")
                }
                parsed.isNotEmpty()
            }
        }
    }
}
