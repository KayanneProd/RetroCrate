package com.kayanne.retrocrate.data.download

import com.kayanne.retrocrate.data.source.ResolvedDownload
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceRaceTest {

    private fun found(site: String, size: Long? = null) =
        ResolvedDownload(siteName = site, filename = "game.iso", downloadUrl = "https://$site/game.iso", sizeBytes = size)

    private fun after(ms: Long, download: ResolvedDownload?): suspend () -> ResolvedDownload? = { delay(ms); download }

    private val speeds = mutableMapOf<String, Double?>()
    private val speedOf: suspend (ResolvedDownload) -> Double? = { speeds[it.siteName] }

    @Test
    fun `the fastest source wins, not the first to answer`() = runBlocking {
        speeds += mapOf("vimm" to 280_000.0, "archive" to 18_000_000.0)
        val picked = DownloadSourceResolver.race(
            lookups = listOf(after(10, found("vimm")), after(200, found("archive", 6_700_000_000))),
            speedOf = speedOf, sizeHint = null,
        )
        assertEquals("archive", picked?.siteName)
    }

    @Test
    fun `a small game starts without waiting on slower lookups`() = runBlocking {
        speeds += mapOf("vimm" to 300_000.0)
        val started = System.nanoTime()
        // 300 KB at 300 KB/s: about a second's download, so not worth a 20-second wait for the rest.
        val picked = DownloadSourceResolver.race(
            lookups = listOf(after(10, found("vimm", 300_000)), after(20_000, found("archive"))),
            speedOf = speedOf, sizeHint = null,
        )
        assertEquals("vimm", picked?.siteName)
        assertTrue((System.nanoTime() - started) / 1_000_000 < 5_000)
    }

    @Test
    fun `a source of unknown speed ranks behind a measured one, ahead of nothing`() = runBlocking {
        speeds += mapOf("archive" to 1_000_000.0)
        val both = DownloadSourceResolver.race(
            lookups = listOf(after(10, found("vimm")), after(50, found("archive", 1_000_000_000))),
            speedOf = speedOf, sizeHint = null,
        )
        assertEquals("archive", both?.siteName)
        val alone = DownloadSourceResolver.race(
            lookups = listOf(after(10, found("vimm")), after(50, null)),
            speedOf = speedOf, sizeHint = null,
        )
        assertEquals("vimm", alone?.siteName)
    }

    @Test
    fun `with no speeds known, the fallback order decides`() = runBlocking {
        val picked = DownloadSourceResolver.race(
            lookups = listOf(after(100, found("vimm")), after(10, found("debrid")), after(10, found("archive"))),
            speedOf = { null }, sizeHint = null,
        )
        assertEquals("vimm", picked?.siteName)
    }

    @Test
    fun `nothing found anywhere is nothing`() = runBlocking {
        assertNull(DownloadSourceResolver.race(listOf(after(5, null), after(5, null)), speedOf, sizeHint = null))
    }

    @Test
    fun `a pick doesn't wait for a lookup stuck in a blocking request`() = runBlocking {
        speeds += mapOf("vimm" to 300_000.0)
        val started = System.nanoTime()
        val picked = DownloadSourceResolver.race(
            lookups = listOf(after(10, found("vimm", 300_000)), { Thread.sleep(10_000); found("archive") }),
            speedOf = speedOf, sizeHint = null,
        )
        assertEquals("vimm", picked?.siteName)
        assertTrue((System.nanoTime() - started) / 1_000_000 < 5_000)
    }

    @Test
    fun `a source that refuses the file is no source at all`() = runBlocking {
        speeds += mapOf("archive" to DownloadSourceResolver.UNAVAILABLE)
        val picked = DownloadSourceResolver.race(
            lookups = listOf(after(10, found("vimm")), after(10, found("archive", 1_000_000_000))),
            speedOf = speedOf, sizeHint = null,
        )
        assertEquals("vimm", picked?.siteName)
    }
}
