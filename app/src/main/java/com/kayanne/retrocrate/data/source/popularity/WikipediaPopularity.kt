package com.kayanne.retrocrate.data.source.popularity

import android.content.Context
import android.util.Log
import com.kayanne.retrocrate.data.source.RomMatcher
import com.kayanne.retrocrate.data.source.feed.PublishedFeed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** How much attention a game's Wikipedia article got over the last 30 days. */
@Serializable
data class WikiStat(
    val views: Int,
    // The article the title resolved to: two catalog titles can land on the same one
    // ("Pokémon Red" and "Pokémon Blue"), and then they count once.
    val article: String,
    // The year in the article's description ("1994 video game"), used to pick the right platform's
    // copy of a game that was on several.
    val year: Int? = null,
)

/**
 * What's popular right now: how many people looked each game up on English Wikipedia over the
 * last 30 days.
 *
 * The lookup itself (hundreds of requests) runs weekly in GitHub Actions
 * (tools/popularity, .github/workflows/popularity.yml) and publishes one small file. The app just
 * downloads that file: one request, about a second, and nothing about the player is sent.
 */
object WikipediaPopularity {

    private const val TAG = "Popularity"
    private val feed = PublishedFeed("popularity.json", TAG)

    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()

    // Keyed by RomMatcher.normalizeTitle of the catalog title.
    private val _stats = MutableStateFlow<Map<String, WikiStat>>(emptyMap())
    val stats: StateFlow<Map<String, WikiStat>> = _stats.asStateFlow()

    @Serializable
    internal data class Feed(val generatedAt: String = "", val stats: Map<String, WikiStat> = emptyMap())

    /** The published file, keyed the way the catalog looks games up. */
    internal fun parse(body: String): Map<String, WikiStat> {
        val feed = json.decodeFromString<Feed>(body)
        val out = HashMap<String, WikiStat>(feed.stats.size)
        for ((title, stat) in feed.stats) {
            val key = RomMatcher.normalizeTitle(title)
            val existing = out[key]
            if (existing == null || stat.views > existing.views) out[key] = stat
        }
        return out
    }

    /** The last download, read from disk. Done with the catalog at startup, so Home ranks once. */
    suspend fun loadCached(context: Context) = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (_stats.value.isEmpty()) {
                feed.cached(context)?.let { body -> runCatching { _stats.value = parse(body) } }
            }
        }
    }

    /** Shows the last download straight away, then fetches a newer one if it's due. */
    suspend fun refresh(context: Context) = withContext(Dispatchers.IO) {
        loadCached(context)
        mutex.withLock {
            feed.refreshIfDue(context) { body ->
                val parsed = runCatching { parse(body) }.getOrDefault(emptyMap())
                if (parsed.isNotEmpty()) {
                    _stats.value = parsed
                    Log.i(TAG, "Popularity: ${parsed.size} games")
                }
                parsed.isNotEmpty()
            }
        }
    }
}
