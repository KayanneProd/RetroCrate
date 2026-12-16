package com.kayanne.retrocrate.data.source.ddl

import android.content.Context
import android.util.Log
import com.kayanne.retrocrate.data.source.feed.PublishedFeed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Every game page NXBrew lists, built every 6 hours in GitHub Actions (tools/nxbrew,
 * .github/workflows/nxbrew.yml) and published as one file. NXBrew's own search can take a minute
 * to answer; looking a game up here is instant, so only the game's own page waits on NXBrew.
 */
object NxbrewIndex {

    private const val TAG = "NxbrewIndex"
    private val feed = PublishedFeed("nxbrew.json", TAG)
    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()

    /** One listed page: its WordPress post id, title and address. */
    data class Entry(val id: Int, val title: String, val url: String)

    @Serializable
    internal data class Feed(val generated: String = "", val games: List<Game> = emptyList())

    @Serializable
    internal data class Game(val id: Int, val t: String, val u: String)

    @Volatile
    var entries: List<Entry> = emptyList()
        private set

    internal fun parse(body: String): List<Entry> =
        json.decodeFromString<Feed>(body).games
            .filter { it.t.isNotBlank() && it.u.startsWith("https://nxbrew.net/") }
            .map { Entry(it.id, it.t, it.u) }

    /** The last download, read from disk. */
    suspend fun loadCached(context: Context) = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (entries.isEmpty()) {
                feed.cached(context)?.let { body -> runCatching { entries = parse(body) } }
            }
        }
    }

    suspend fun refresh(context: Context) = withContext(Dispatchers.IO) {
        loadCached(context)
        mutex.withLock {
            feed.refreshIfDue(context) { body ->
                val parsed = runCatching { parse(body) }.onFailure { Log.w(TAG, "nxbrew.json unreadable", it) }.getOrNull()
                if (!parsed.isNullOrEmpty()) {
                    entries = parsed
                    Log.i(TAG, "NXBrew list refreshed: ${parsed.size} pages")
                }
                !parsed.isNullOrEmpty()
            }
        }
    }

    internal fun useForTest(list: List<Entry>) {
        entries = list
    }
}
