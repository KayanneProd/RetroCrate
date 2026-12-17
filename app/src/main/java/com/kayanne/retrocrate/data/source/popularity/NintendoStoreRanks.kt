package com.kayanne.retrocrate.data.source.popularity

import android.content.Context
import android.util.Log
import com.kayanne.retrocrate.data.network.HttpClient
import com.kayanne.retrocrate.data.source.RomMatcher
import com.kayanne.retrocrate.domain.model.Platform
import com.kayanne.retrocrate.domain.model.isSwitchFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.net.URI

/** Where a Switch or Switch 2 game stands in Nintendo's own store right now (1 = most popular). */
@Serializable
data class StoreRank(val popularity: Int, val trending: Int? = null)

/**
 * What Switch and Switch 2 players are buying and looking at: the order Nintendo's US store lists
 * games in when you sort by popularity. Updated by Nintendo every day, it puts brand-new releases
 * (Mario Kart World, a 2026 remake) where they belong, which Wikipedia's monthly article views
 * can't do for a game a week old.
 *
 * The store's game search is public and needs no account: its address and read-only key are the
 * ones Nintendo's own store page loads, read from that page rather than written down here, so a
 * new key is picked up on its own. One request per Switch platform, once a day.
 */
object NintendoStoreRanks {

    private const val TAG = "StoreRanks"
    private const val STORE_PAGE = "https://www.nintendo.com/us/store/games/"
    private const val GAMES_INDEX = "store_game_en_us"
    // Deep enough for every rail and console page, small enough to stay one request per platform.
    private const val DEPTH = 1000
    private const val REFRESH_EVERY_MS = 24L * 60 * 60 * 1000
    private const val RANKS_FILE = "nintendo_ranks.json"
    private const val KEY_FILE = "nintendo_search_key.json"

    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()

    // Keyed by [key] of the store title, so catalog titles look themselves up the same way.
    private val _ranks = MutableStateFlow<Map<String, StoreRank>>(emptyMap())
    val ranks: StateFlow<Map<String, StoreRank>> = _ranks.asStateFlow()

    @Serializable
    internal data class Hit(val title: String = "", val popularityRank: Int? = null, val trendingRank: Int? = null)

    @Serializable
    internal data class Answer(val hits: List<Hit> = emptyList())

    @Serializable
    internal data class SearchKey(val appId: String, val apiKey: String)

    /**
     * The title a store listing and a catalog entry share. Drops the year a catalog adds to tell a
     * remake from its original ("… Ocarina of Time (2026)"), and the edition a listing names after
     * a dash ("Stardew Valley: Nintendo Switch 2 Edition", "… – Nintendo Switch™ 2 Edition + …"),
     * since the catalog keeps one entry per game.
     */
    fun key(title: String): String {
        val noBrackets = BRACKETS.replace(title, " ")
        val noEdition = EDITION.replace(noBrackets, "")
        return RomMatcher.normalizeTitle(noEdition)
    }

    private val BRACKETS = Regex("""\([^)]*\)|\[[^\]]*]""")
    private val EDITION = Regex("""\s*[-–—:]\s*[^-–—:]*\bedition\b.*$""", RegexOption.IGNORE_CASE)

    /** A catalog game's place in the store, if the store lists it. */
    fun rankOf(title: String, ranks: Map<String, StoreRank>): StoreRank? = ranks[key(title)]

    /** The store's answers for every platform, merged: one entry per title, its best place. */
    internal fun index(answers: List<String>): Map<String, StoreRank> {
        val out = HashMap<String, StoreRank>()
        for (body in answers) {
            val hits = runCatching { json.decodeFromString<Answer>(body).hits }.getOrDefault(emptyList())
            for (hit in hits) {
                val popularity = hit.popularityRank?.takeIf { it > 0 } ?: continue
                val k = key(hit.title).ifEmpty { continue }
                val rank = StoreRank(popularity, hit.trendingRank?.takeIf { it > 0 })
                val existing = out[k]
                if (existing == null || rank.popularity < existing.popularity) out[k] = rank
            }
        }
        return out
    }

    /** The search key in one of the store page's scripts, if this is the one that holds it. */
    internal fun searchKeyIn(script: String): SearchKey? =
        KEY_IN_SCRIPT.find(script)?.let { SearchKey(it.groupValues[1], it.groupValues[2]) }

    private val KEY_IN_SCRIPT = Regex("""appId\s*:\s*"([A-Za-z0-9]+)"\s*,\s*appKey\s*:\s*"([A-Za-z0-9]+)"""")

    /** The scripts a page loads, as absolute addresses, the app's own bundle first. */
    internal fun scriptsOf(html: String, page: String): List<String> {
        val base = URI(page)
        return SCRIPT_SRC.findAll(html)
            .map { base.resolve(it.groupValues[1].replace("&amp;", "&")).toString() }
            .distinct()
            .sortedBy { if ("_app" in it) 0 else 1 }
            .toList()
    }

    private val SCRIPT_SRC = Regex("""<script[^>]*\ssrc="([^"]+)"""")

    /** The search request for one platform: its most popular games, best first. */
    internal fun queryFor(platform: Platform): String {
        val filter = """["platform:${platform.displayName}"]"""
        val params = "query=&hitsPerPage=$DEPTH&distinct=false" +
            "&facetFilters=${java.net.URLEncoder.encode(filter, "UTF-8")}" +
            "&numericFilters=${java.net.URLEncoder.encode("popularityRank>0", "UTF-8")}" +
            "&attributesToRetrieve=${java.net.URLEncoder.encode("""["title","popularityRank","trendingRank"]""", "UTF-8")}" +
            "&attributesToHighlight=${java.net.URLEncoder.encode("[]", "UTF-8")}"
        return json.encodeToString(mapOf("params" to params))
    }

    /** The last ranks fetched, read from disk. Done with the catalog at startup, so Home ranks once. */
    suspend fun loadCached(context: Context) = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (_ranks.value.isEmpty()) {
                File(context.filesDir, RANKS_FILE).takeIf { it.exists() }?.let { file ->
                    runCatching { _ranks.value = json.decodeFromString<Map<String, StoreRank>>(file.readText()) }
                        .onFailure { Log.w(TAG, "Cached store ranks unreadable", it) }
                }
            }
        }
    }

    /** Shows the last ranks straight away, then asks the store again once a day. */
    suspend fun refresh(context: Context) = withContext(Dispatchers.IO) {
        loadCached(context)
        mutex.withLock {
            val file = File(context.filesDir, RANKS_FILE)
            if (file.exists() && System.currentTimeMillis() - file.lastModified() < REFRESH_EVERY_MS) return@withLock
            val fresh = runCatching { fetch(context) }
                .onFailure { Log.w(TAG, "Nintendo's store unreachable; keeping the last ranks", it) }
                .getOrNull()
            if (!fresh.isNullOrEmpty()) {
                _ranks.value = fresh
                runCatching { file.writeText(json.encodeToString(fresh)) }
                Log.i(TAG, "Store ranks: ${fresh.size} Switch games")
            }
        }
    }

    // With the key from last time; if the store turns it away (a new key), read the page again.
    private fun fetch(context: Context): Map<String, StoreRank> {
        val keyFile = File(context.filesDir, KEY_FILE)
        val saved = runCatching { json.decodeFromString<SearchKey>(keyFile.readText()) }.getOrNull()
        saved?.let { key -> search(key)?.let { return it } }
        val found = discoverKey() ?: error("no search key on Nintendo's store page")
        runCatching { keyFile.writeText(json.encodeToString(found)) }
        return search(found) ?: error("Nintendo's store refused the search")
    }

    // Null when the key is refused; throws when the store can't be reached at all.
    private fun search(key: SearchKey): Map<String, StoreRank>? {
        val host = "https://${key.appId.lowercase()}-dsn.algolia.net"
        val answers = Platform.entries.filter { it.isSwitchFamily }.map { platform ->
            val request = Request.Builder()
                .url("$host/1/indexes/$GAMES_INDEX/query")
                .header("x-algolia-application-id", key.appId)
                .header("x-algolia-api-key", key.apiKey)
                .post(queryFor(platform).toRequestBody("application/json".toMediaType()))
                .build()
            HttpClient.get().newCall(request).execute().use { response ->
                if (response.code == 401 || response.code == 403) return null
                if (!response.isSuccessful) error("store search answered HTTP ${response.code}")
                response.body.string()
            }
        }
        return index(answers)
    }

    private fun discoverKey(): SearchKey? {
        val html = text(STORE_PAGE) ?: return null
        searchKeyIn(html)?.let { return it }
        for (script in scriptsOf(html, STORE_PAGE)) {
            text(script)?.let(::searchKeyIn)?.let { return it }
        }
        return null
    }

    private fun text(url: String): String? =
        HttpClient.get().newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (response.isSuccessful) response.body.string() else null
        }
}
