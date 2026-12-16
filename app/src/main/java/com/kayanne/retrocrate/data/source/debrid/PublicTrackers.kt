package com.kayanne.retrocrate.data.source.debrid

import android.content.Context
import android.util.Log
import com.kayanne.retrocrate.data.network.HttpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File

// Public BitTorrent trackers to put in a magnet so a not-yet-cached torrent can find peers. Trackers
// come and go, so instead of a fixed list we use ngosang/trackerslist, a community list re-tested
// every day, and keep the last copy for offline starts. Indexers add their own site's trackers to
// each result (see TorrentCandidate.trackers). Debrid cache checks key on the info hash alone, so
// trackers only matter on the slow, server-side fetch path.
object PublicTrackers {

    private const val TAG = "Trackers"
    private const val LIST_URL = "https://raw.githubusercontent.com/ngosang/trackerslist/master/trackers_best.txt"
    private const val CACHE_FILE = "trackers_best.txt"
    private const val REFRESH_MS = 24L * 60 * 60 * 1000

    private val mutex = Mutex()
    @Volatile var current: List<String> = emptyList()
        private set

    internal fun parse(body: String): List<String> =
        body.lineSequence().map { it.trim() }
            .filter { it.contains("://") && !it.startsWith("#") }
            .distinct().toList()

    /** Loads the saved list, then fetches a fresh one when it's a day old (or missing). */
    suspend fun refresh(context: Context?) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val file = context?.let { File(it.filesDir, CACHE_FILE) }
            if (current.isEmpty() && file?.exists() == true) current = parse(file.readText())
            val fresh = file?.exists() == true && System.currentTimeMillis() - file.lastModified() < REFRESH_MS
            if (fresh && current.isNotEmpty()) return@withLock
            runCatching {
                val request = Request.Builder().url(LIST_URL).build()
                HttpClient.get().newCall(request).execute().use { response ->
                    if (!response.isSuccessful) error("HTTP ${response.code}")
                    response.body?.string().orEmpty()
                }
            }.onSuccess { body ->
                val list = parse(body)
                if (list.isNotEmpty()) {
                    current = list
                    file?.let { runCatching { it.writeText(body) } }
                }
            }.onFailure { Log.w(TAG, "Tracker list fetch failed; keeping the last one", it) }
        }
    }

    /** Makes sure there's a list before a magnet is built (first launch, offline start). */
    suspend fun ensureLoaded() {
        if (current.isEmpty()) refresh(null)
    }
}
