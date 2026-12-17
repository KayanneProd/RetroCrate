package com.kayanne.retrocrate.data.download

import android.content.Context
import android.util.Log
import com.kayanne.retrocrate.data.source.ResolvedDownload
import com.kayanne.retrocrate.data.source.RomSource
import com.kayanne.retrocrate.data.source.debrid.DebridRomSource
import com.kayanne.retrocrate.data.source.ia.InternetArchiveSource
import com.kayanne.retrocrate.data.source.vimms.VimmsDownloadSource
import com.kayanne.retrocrate.data.source.toResolveQuery
import com.kayanne.retrocrate.domain.model.Game
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

// Finds the game on every ROM source at once and downloads from the fastest. A source that throws,
// times out, or simply has nothing is skipped, so adding a flaky source can only help.
//
// "Fastest" is judged the way a person would: by how fast that source actually was on this device
// before (SourceSpeeds), or, where a short test download is harmless, by a few seconds of one. Vimm's
// Lair allows one download at a time and caps its speed, so it's never tested; it's judged by its past
// downloads, and until it has some its speed is unknown, which ranks behind any measured source.
//
// Looking costs time too, so the search stops once the best source found so far could already have
// delivered the file: a 1 MB cartridge game starts almost at once, a 6 GB disc waits a few seconds
// for every source to answer. With no speed known at all, the order below decides, as it always did:
// Vimm's (one exact game per page, platform-scoped), then debrid, then Internet Archive.
object DownloadSourceResolver {

    private const val TAG = "DownloadResolver"
    private const val VIMMS_RESOLVE_TIMEOUT_MS = 12_000L
    private const val DEBRID_RESOLVE_TIMEOUT_MS = 30_000L
    // The first look at a console on IA reads its collections' file lists (once a week).
    private const val IA_RESOLVE_TIMEOUT_MS = 90_000L
    // A speed test: up to this much, for at most this long.
    private const val TEST_BYTES = 2L shl 20
    private const val TEST_TIME_MS = 4_000L
    private val REFUSED = setOf(401, 403, 404, 410)
    /** A speed meaning the download turned out not to be available after all. */
    internal const val UNAVAILABLE = -1.0

    private val sources: List<Pair<RomSource, Long>> = listOf(
        VimmsDownloadSource to VIMMS_RESOLVE_TIMEOUT_MS,
        DebridRomSource to DEBRID_RESOLVE_TIMEOUT_MS,
        InternetArchiveSource to IA_RESOLVE_TIMEOUT_MS,
    )

    private val testClient: OkHttpClient by lazy {
        com.kayanne.retrocrate.data.network.HttpClient.get().newBuilder()
            .callTimeout(TEST_TIME_MS + 2_000L, TimeUnit.MILLISECONDS)
            .build()
    }

    /** The sources Auto checks, in fallback order. */
    val autoSources: List<RomSource> get() = sources.map { it.first }

    /** [source]'s download for [game], or null when it doesn't have it (or didn't answer in time). */
    suspend fun find(source: RomSource, game: Game): ResolvedDownload? {
        val timeoutMs = sources.firstOrNull { it.first == source }?.second ?: DEBRID_RESOLVE_TIMEOUT_MS
        return runCatching { withTimeoutOrNull(timeoutMs) { source.resolve(game.toResolveQuery()) } }
            .onFailure { Log.w(TAG, "${source.siteName} failed for \"${game.title}\"", it) }
            .getOrNull()
    }

    /**
     * A few seconds of [download], in bytes per second; [UNAVAILABLE] when the host refuses the file,
     * null when there's no telling. Not for hosts where a test would cost the real download
     * ([ResolvedDownload.speedTestable]).
     */
    suspend fun speedTest(download: ResolvedDownload): Double? = testSpeed(download)

    suspend fun resolve(game: Game, context: Context): ResolvedDownload? {
        val query = game.toResolveQuery()
        val lookups = sources.map { (source, timeoutMs) ->
            suspend {
                runCatching { withTimeoutOrNull(timeoutMs) { source.resolve(query) } }
                    .onFailure { Log.w(TAG, "${source.siteName} failed for \"${game.title}\"", it) }
                    .getOrNull()
            }
        }
        val slowestKnown = sources.mapNotNull { (source, _) -> SourceSpeeds.of(context, source.siteName) }.minOrNull()
        val picked = race(
            lookups = lookups,
            speedOf = { download -> speedOf(context, download) },
            sizeHint = game.sources.firstNotNullOfOrNull { it.sizeBytes },
            pessimisticSpeed = slowestKnown,
        )
        if (picked == null) Log.w(TAG, "No source could resolve \"${game.title}\"")
        else Log.i(TAG, "Resolved \"${game.title}\" via ${picked.siteName}")
        return picked
    }

    // Bytes per second this download can be expected to arrive at, or null if there's no telling.
    private suspend fun speedOf(context: Context, download: ResolvedDownload): Double? =
        SourceSpeeds.of(context, download.siteName) ?: if (download.speedTestable) testSpeed(download) else null

    // A short ranged download of the start of the file. A host that serves ranges will get the file
    // over all its connections, so the measured speed is scaled by them.
    private suspend fun testSpeed(download: ResolvedDownload): Double? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(download.downloadUrl)
            .header("Range", "bytes=0-${TEST_BYTES - 1}")
            .apply { download.headers.forEach { (name, value) -> header(name, value) } }
            .build()
        runCatching {
            val started = System.nanoTime()
            testClient.newCall(request).execute().use { response ->
                // The host refuses this file outright (login-only, gone): not a source at all.
                if (response.code in REFUSED) return@runCatching UNAVAILABLE
                if (!response.isSuccessful) return@runCatching null
                if (response.header("Content-Type").orEmpty().contains("html", ignoreCase = true)) return@runCatching null
                val stream = response.body.byteStream()
                val buffer = ByteArray(64 * 1024)
                var read = 0L
                val deadline = started + TEST_TIME_MS * 1_000_000
                while (read < TEST_BYTES && System.nanoTime() < deadline) {
                    val n = stream.read(buffer)
                    if (n < 0) break
                    read += n
                }
                val seconds = (System.nanoTime() - started) / 1e9
                val perConnection = read / seconds
                val connections = if (response.code == 206) download.connections else 1
                (perConnection * connections).also {
                    Log.i(TAG, "${download.siteName}: about ${(it / 1024).toLong()} KB/s")
                }
            }
        }.getOrNull()
    }

    /**
     * Runs every lookup at once ([lookups] in fallback order) and returns the fastest download found.
     * Stops looking once the best one so far would already have finished. A download whose speed is
     * unknown counts as [pessimisticSpeed] for that, and ranks behind every measured one.
     */
    internal suspend fun race(
        lookups: List<suspend () -> ResolvedDownload?>,
        speedOf: suspend (ResolvedDownload) -> Double?,
        sizeHint: Long?,
        pessimisticSpeed: Double? = null,
        now: () -> Long = System::nanoTime,
    ): ResolvedDownload? {
        val results = Channel<Found?>(Channel.UNLIMITED)
        // The lookups run on their own, so a pick never waits for a slower one to wind down (one in
        // the middle of a network request only notices it's cancelled once that request is done).
        val lookupScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        lookups.forEachIndexed { order, lookup ->
            lookupScope.launch {
                val download = lookup()
                val speed = download?.let { runCatching { speedOf(it) }.getOrNull() }
                val available = download != null && (speed == null || speed >= 0)
                results.send(if (available) Found(order, download!!, speed) else null)
            }
        }
        val started = now()
        val found = ArrayList<Found>()
        var waitingFor = lookups.size
        while (waitingFor > 0) {
            val wait = lookLongerMs(found, sizeHint, pessimisticSpeed, (now() - started) / 1_000_000)
            if (wait != null && wait <= 0) break
            val next = if (wait == null) results.receive() else withTimeoutOrNull(wait) { results.receive() } ?: break
            waitingFor--
            next?.let { found += it }
        }
        lookupScope.cancel()
        return best(found)?.download
    }

    internal data class Found(val order: Int, val download: ResolvedDownload, val speed: Double?)

    private fun best(found: List<Found>): Found? =
        found.maxWithOrNull(compareBy<Found> { it.speed != null }.thenBy { it.speed ?: 0.0 }.thenByDescending { it.order })

    // How much longer looking is worth: the best download's expected time, minus the time already
    // spent. Null when there's no telling (nothing found yet, or no size or speed), so wait for all.
    private fun lookLongerMs(found: List<Found>, sizeHint: Long?, pessimisticSpeed: Double?, elapsedMs: Long): Long? {
        val best = best(found) ?: return null
        val speed = best.speed ?: pessimisticSpeed ?: return null
        // Every source has the same game, so any of their sizes will do.
        val size = best.download.sizeBytes ?: found.firstNotNullOfOrNull { it.download.sizeBytes } ?: sizeHint ?: return null
        return (size / speed * 1000).toLong() - elapsedMs
    }
}
