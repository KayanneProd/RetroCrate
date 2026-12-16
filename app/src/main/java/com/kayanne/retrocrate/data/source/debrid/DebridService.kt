package com.kayanne.retrocrate.data.source.debrid

import com.kayanne.retrocrate.data.persistence.DebridSettings
import com.kayanne.retrocrate.data.source.ArchiveVolumes
import com.kayanne.retrocrate.data.source.ResolveQuery
import com.kayanne.retrocrate.data.source.ResolvedDownload
import com.kayanne.retrocrate.data.source.RomMatcher

// A debrid provider (Premiumize, Real-Debrid) that turns a cached torrent into a direct HTTPS link
// the normal download pipeline can fetch. Returns null when the user hasn't configured it or the
// torrent isn't instantly available — the resolver chain then moves on.
interface DebridService {
    val name: String
    fun isConfigured(settings: DebridSettings): Boolean

    // Fast path: resolve only if the torrent is already cached on the service.
    suspend fun resolve(
        candidate: TorrentCandidate,
        query: ResolveQuery,
        settings: DebridSettings,
    ): ResolvedDownload?

    // Slow path: have the service fetch the (not-yet-cached) torrent server-side, reporting progress
    // (0..1, or null when unknown), then resolve the finished file. Minutes, not seconds.
    suspend fun resolveNonCached(
        candidate: TorrentCandidate,
        query: ResolveQuery,
        settings: DebridSettings,
        onProgress: (Float?) -> Unit,
    ): ResolvedDownload?

    // Turn a plain file-host link (1fichier, mega, …) into a direct HTTPS link — the same unrestrict
    // endpoints the torrent path already uses, just fed a hoster URL instead of a torrent-internal one.
    // This is the DDL path (a link captured from a site behind its ad-shortener). Null if this service
    // can't unlock that host or isn't configured.
    suspend fun unlockHosterLink(url: String, settings: DebridSettings): ResolvedDownload?
}

// One file inside a torrent. `ref` is provider-specific: a direct URL for Premiumize, the RD file id
// for Real-Debrid.
internal data class DebridFile(val name: String, val sizeBytes: Long?, val ref: String)

// Last-resort filename when a debrid unlock doesn't hand one back. The coordinator still prefers the
// server's Content-Disposition, so this only seeds the temp name.
internal fun fileNameFromUrl(url: String): String =
    url.substringBefore('?').substringBefore('#').substringAfterLast('/').ifBlank { "download.bin" }

// Picks the correct file inside a (possibly multi-file) torrent, reusing RomMatcher's platform /
// title / size guarantees so a multi-game pack can't hand back the wrong game or wrong console. Falls
// back to the single platform-typed file when the torrent already title-matched and holds just one.
internal fun pickDebridFile(files: List<DebridFile>, query: ResolveQuery): DebridFile? {
    if (files.isEmpty()) return null
    val candidates = files.map { RomMatcher.Candidate(it.name, it.sizeBytes) }
    val best = RomMatcher.bestMatch(
        query.title, query.platform, query.romFileName, query.preferredRegion, candidates,
    )
    if (best != null) {
        return files.first { it.name == best.filename && it.sizeBytes == best.sizeBytes }
    }
    val exts = RomMatcher.extensionsFor(query.platform)
    val native = files.filter { it.name.substringAfterLast('.', "").lowercase() in exts }
    return native.maxByOrNull { it.sizeBytes ?: 0L }
}

// Like pickDebridFile, but a big game split into volumes (Game.part1.rar, part2, …) is matched by the
// name the set goes by ("Game.rar") and comes back whole, in volume order, so the download gets
// every volume. A single file comes back alone.
internal fun pickDebridSet(files: List<DebridFile>, query: ResolveQuery): List<DebridFile>? {
    if (files.isEmpty()) return null
    val bySetName = files.groupBy { ArchiveVolumes.setDisplayName(it.name) }
    val representatives = bySetName.map { (setName, members) ->
        DebridFile(setName, members.sumOf { it.sizeBytes ?: 0L }.takeIf { members.all { m -> m.sizeBytes != null } }, setName)
    }
    val picked = pickDebridFile(representatives, query) ?: return null
    val members = bySetName.getValue(picked.ref)
    return ArchiveVolumes.setOf(members.first(), members) { it.name }
}

// Debrid services serve a file to one person over several connections at once.
internal const val DEBRID_CONNECTIONS = 4

// A picked set as one download: the first volume, carrying the rest.
internal fun List<DebridFile>.toResolved(site: String, link: (DebridFile) -> String = { it.ref }): ResolvedDownload {
    val volumes = map { ResolvedDownload(site, it.name, link(it), it.sizeBytes, connections = DEBRID_CONNECTIONS) }
    return volumes.first().copy(moreVolumes = volumes.drop(1))
}
