package com.kayanne.retrocrate.data.source.series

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

/** A real game series, as Wikidata records it: "Mario Kart", "Pokémon", "Mega Man". */
data class Series(val id: String, val name: String)

/** Which series each game belongs to, looked up by title. */
class SeriesIndex internal constructor(private val byTitle: Map<String, List<Series>>) {

    val isEmpty: Boolean get() = byTitle.isEmpty()

    /** The series a catalog title belongs to; also tried without its bracketed tags ("(Disc 1)"). */
    fun seriesOf(title: String): List<Series> {
        byTitle[RomMatcher.normalizeTitle(title)]?.let { return it }
        val bare = title.replace(BRACKETS, " ").trim()
        return if (bare != title) byTitle[RomMatcher.normalizeTitle(bare)].orEmpty() else emptyList()
    }

    companion object {
        val EMPTY = SeriesIndex(emptyMap())
        private val BRACKETS = Regex("[(\\[][^)\\]]*[)\\]]")
    }
}

/**
 * Game series from Wikidata, built weekly in GitHub Actions (tools/series,
 * .github/workflows/series.yml) and published as one file the app downloads. Collections come
 * from it, so they are real series, never a word several titles happen to share.
 */
object GameSeries {

    private const val TAG = "Series"
    private val feed = PublishedFeed("series.json", TAG)
    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()

    private val _index = MutableStateFlow(SeriesIndex.EMPTY)
    val index: StateFlow<SeriesIndex> = _index.asStateFlow()

    // series: Wikidata id -> name. games: [[names the game goes by], [ids of its series]].
    @Serializable
    internal data class Feed(
        val generated: String = "",
        val series: Map<String, String> = emptyMap(),
        val games: List<List<List<String>>> = emptyList(),
    )

    /**
     * Series are keyed by their normalized name, so Wikidata's separate "Pokémon" franchise and
     * "Pokémon" game series are one collection, and the key stays the same from week to week.
     */
    internal fun parse(body: String): SeriesIndex {
        val feed = json.decodeFromString<Feed>(body)
        val series = HashMap<String, Series>()
        for ((_, name) in feed.series.entries.sortedBy { it.key.removePrefix("Q").toLongOrNull() ?: Long.MAX_VALUE }) {
            val key = RomMatcher.normalizeTitle(name)
            if (key.isNotBlank()) series.putIfAbsent(key, Series(key, name))
        }
        val byTitle = HashMap<String, MutableList<Series>>(feed.games.size * 2)
        for (game in feed.games) {
            val names = game.getOrNull(0) ?: continue
            val ids = game.getOrNull(1) ?: continue
            val its = ids.mapNotNull { id -> feed.series[id]?.let { series[RomMatcher.normalizeTitle(it)] } }.distinct()
            if (its.isEmpty()) continue
            for (name in names) {
                val list = byTitle.getOrPut(RomMatcher.normalizeTitle(name)) { ArrayList(2) }
                for (s in its) if (s !in list) list.add(s)
            }
        }
        byTitle.remove("")
        return SeriesIndex(byTitle)
    }

    /** Shows the last download straight away, then fetches a newer one if it's due. */
    /** The last download, read from disk. Done with the catalog at startup. */
    suspend fun loadCached(context: Context) = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (_index.value.isEmpty) {
                feed.cached(context)?.let { body -> runCatching { _index.value = parse(body) } }
            }
        }
    }

    suspend fun refresh(context: Context) = withContext(Dispatchers.IO) {
        loadCached(context)
        mutex.withLock {
            feed.refreshIfDue(context) { body ->
                val parsed = runCatching { parse(body) }.onFailure { Log.w(TAG, "series.json unreadable", it) }.getOrNull()
                if (parsed != null && !parsed.isEmpty) {
                    _index.value = parsed
                    Log.i(TAG, "Series data refreshed")
                }
                parsed != null && !parsed.isEmpty
            }
        }
    }
}
