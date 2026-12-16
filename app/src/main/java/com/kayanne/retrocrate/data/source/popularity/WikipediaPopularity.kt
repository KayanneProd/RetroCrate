package com.kayanne.retrocrate.data.source.popularity

import android.content.Context
import android.util.Log
import com.kayanne.retrocrate.data.network.HttpClient
import com.kayanne.retrocrate.data.source.RomMatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import java.io.File
import java.io.IOException

/**
 * What's popular right now, measured by how many people looked each game up on English Wikipedia
 * over the last 30 days. No key, no account, nothing about the player is sent: only catalog titles.
 *
 * It replaces Internet Archive's all-time download counts, which ranked decades-old DOS and arcade
 * uploads (Oregon Trail, Lode Runner) as "popular now" and never changed.
 *
 * Refreshed at most weekly, in the background; the last result is cached on disk so Home has it
 * instantly at launch. Until the first refresh finishes, the popularity rails just don't show.
 */
object WikipediaPopularity {

    private const val TAG = "Popularity"
    private const val CACHE_FILE = "wiki_popularity.json"
    private const val MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000
    private const val BATCH = 50 // the API's limit on titles per request
    private const val USER_AGENT = "RetroCrate/2.1 (personal game catalog app for Android)"

    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()

    // Keyed by RomMatcher.normalizeTitle of the catalog title.
    private val _stats = MutableStateFlow<Map<String, WikiStat>>(emptyMap())
    val stats: StateFlow<Map<String, WikiStat>> = _stats.asStateFlow()

    @Serializable
    private data class Cache(val fetchedAt: Long, val stats: Map<String, WikiStat>)

    /** Shows the last result straight away (instant; local file). */
    suspend fun loadCache(context: Context) = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (_stats.value.isNotEmpty()) return@withLock
            readCache(context)?.let { _stats.value = it.stats }
        }
    }

    private fun readCache(context: Context): Cache? =
        runCatching { json.decodeFromString<Cache>(File(context.filesDir, CACHE_FILE).readText()) }.getOrNull()

    /**
     * Loads the cached result, and refetches if it's older than a week. [titles] are the catalog
     * titles worth asking about (English-region games with box art; quality Switch releases).
     */
    suspend fun refresh(context: Context, titles: Collection<String>) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val file = File(context.filesDir, CACHE_FILE)
            val cached = readCache(context)
            if (cached != null && _stats.value.isEmpty()) _stats.value = cached.stats
            if (cached != null && System.currentTimeMillis() - cached.fetchedAt < MAX_AGE_MS) return@withLock
            if (titles.isEmpty()) return@withLock

            val started = System.currentTimeMillis()
            val fetched = runCatching { fetchAll(titles) }.getOrElse {
                Log.w(TAG, "Wikipedia popularity fetch failed; keeping the last result", it)
                return@withLock
            }
            if (fetched.isEmpty()) return@withLock
            _stats.value = fetched
            runCatching { file.writeText(json.encodeToString(Cache(System.currentTimeMillis(), fetched))) }
                .onFailure { Log.w(TAG, "Couldn't cache popularity", it) }
            Log.i(TAG, "Popularity: ${fetched.size} games from ${titles.size} titles in ${(System.currentTimeMillis() - started) / 1000}s")
        }
    }

    private suspend fun fetchAll(titles: Collection<String>): Map<String, WikiStat> = coroutineScope {
        // One query per normalized title (the same game is often listed on several platforms).
        val byKey = LinkedHashMap<String, String>()
        for (title in titles) byKey.putIfAbsent(RomMatcher.normalizeTitle(title), title)
        val queries = byKey.values.toList()

        val result = HashMap<String, WikiStat>()
        val notAGame = mutableListOf<String>()
        // Two at a time: polite to Wikipedia, and the shared client caps each host at two anyway.
        for (pair in queries.chunked(BATCH).chunked(2)) {
            pair.map { batch -> async { batch to query(batch) } }.awaitAll().forEach { (batch, parsed) ->
                for (title in batch) parsed.stats[title]?.let { result[RomMatcher.normalizeTitle(title)] = it }
                notAGame += parsed.notAGame
            }
        }
        // "Cool World" is the film; "Cool World (video game)" redirects to the game. Second try only
        // for titles that hit an article about something else.
        val retries = notAGame.associateBy { "$it (video game)" }
        for (pair in retries.keys.toList().chunked(BATCH).chunked(2)) {
            pair.map { batch -> async { batch to query(batch) } }.awaitAll().forEach { (batch, parsed) ->
                for (alt in batch) {
                    val original = retries.getValue(alt)
                    parsed.stats[alt]?.let { result[RomMatcher.normalizeTitle(original)] = it }
                }
            }
        }
        result
    }

    private fun query(titles: List<String>): WikiPageviews.Result {
        val url = "https://en.wikipedia.org/w/api.php".toHttpUrl().newBuilder()
            .addQueryParameter("action", "query")
            .addQueryParameter("format", "json")
            .addQueryParameter("formatversion", "2")
            .addQueryParameter("redirects", "1")
            .addQueryParameter("prop", "pageviews|description")
            .addQueryParameter("pvipdays", "30")
            .addQueryParameter("titles", titles.joinToString("|"))
            .build()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Api-User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .build()
        repeat(3) { attempt ->
            try {
                HttpClient.get().newCall(request).execute().use { response ->
                    if (response.isSuccessful) return WikiPageviews.parse(response.body.string(), titles)
                    Log.w(TAG, "Wikipedia answered HTTP ${response.code}")
                }
            } catch (e: IOException) {
                Log.w(TAG, "Wikipedia request failed (try ${attempt + 1})", e)
            }
            Thread.sleep(2_000L * (attempt + 1))
        }
        throw IOException("Wikipedia unreachable")
    }
}
