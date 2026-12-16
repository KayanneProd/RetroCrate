package com.kayanne.retrocrate.data.download

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import com.kayanne.retrocrate.data.network.HttpClient
import com.kayanne.retrocrate.data.persistence.DownloadHistoryStore
import com.kayanne.retrocrate.data.persistence.SettingsStore
import com.kayanne.retrocrate.data.source.DownloadCandidate
import com.kayanne.retrocrate.data.source.debrid.DebridRomSource
import com.kayanne.retrocrate.data.source.toResolveQuery
import com.kayanne.retrocrate.domain.model.DownloadState
import com.kayanne.retrocrate.domain.model.Game
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import com.kayanne.retrocrate.domain.model.Platform
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import net.sf.sevenzipjbinding.ExtractOperationResult
import net.sf.sevenzipjbinding.IInArchive
import com.kayanne.retrocrate.data.source.ResolvedDownload
import com.kayanne.retrocrate.data.source.ia.InternetArchiveSource
import com.kayanne.retrocrate.data.source.RomMatcher
import com.kayanne.retrocrate.data.source.ArchiveVolumes
import net.sf.sevenzipjbinding.IInStream
import net.sf.sevenzipjbinding.ISeekableStream
import net.sf.sevenzipjbinding.SevenZip
import net.sf.sevenzipjbinding.SevenZipException
import net.sf.sevenzipjbinding.simple.ISimpleInArchiveItem
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

// Singleton download orchestrator. Lives outside the activity / ViewModel lifecycle so
// downloads keep running when the user navigates away. Writes directly to the SAF tree the
// user picked in Settings (via SettingsStore).
object DownloadCoordinator {

    private const val TAG = "Download"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // The shared HttpClient caps every call at 60s (fine for scraping, fatal for a multi-GB ROM).
    // Downloads get no overall call timeout — only a stall timeout: fail if the stream goes quiet
    // for a while, but never just because the transfer is large and slow.
    private val downloadClient: OkHttpClient by lazy {
        HttpClient.get().newBuilder()
            .callTimeout(0, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .writeTimeout(90, TimeUnit.SECONDS)
            .build()
    }

    private val _downloads = MutableStateFlow<Map<String, DownloadState>>(emptyMap())
    // Which site each running download comes from, for the progress shown on screen.
    private val sourceOf = java.util.concurrent.ConcurrentHashMap<String, String>()

    // One download at a time; the rest wait their turn and show their place in line.
    private val queue = DownloadQueue { waiting ->
        waiting.forEachIndexed { i, key ->
            val state = _downloads.value[key]
            if (state is DownloadState.Queued && state.position != i + 1) update(key, DownloadState.Queued(i + 1))
        }
    }
    val downloads: StateFlow<Map<String, DownloadState>> = _downloads.asStateFlow()

    // The actual file each game resolves to (the extracted ROM name) and its download size, so the
    // Downloads screen can show "what am I getting and how big is it".
    private val _info = MutableStateFlow<Map<String, DownloadInfo>>(emptyMap())
    val info: StateFlow<Map<String, DownloadInfo>> = _info.asStateFlow()

    data class DownloadInfo(val filename: String, val totalBytes: Long?)

    // Per-game handles so a download can be stopped: the coroutine (cancels the resolve/suspend work)
    // and the in-flight OkHttp call (cancels the blocking transfer read, which a coroutine cancel alone
    // can't interrupt). `cancelling` marks a stop in progress so the coroutine's own error/progress
    // updates are suppressed and the cancel sets the final state.
    private val jobs = ConcurrentHashMap<String, Job>()
    private val calls = ConcurrentHashMap<String, Call>()
    private val cancelling = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())

    fun stateFor(gameId: String): DownloadState =
        _downloads.value[gameId] ?: DownloadState.NotStarted

    // Stop an active download: interrupt the transfer + resolve, drop it from the active list (so the UI
    // shows Install again), and let the coroutine's finally clean up any partial file / temp archive.
    fun cancel(gameId: String) {
        if (_downloads.value[gameId] == null) return
        Log.i(TAG, "Cancelling download $gameId")
        cancelling.add(gameId)
        runCatching { calls.remove(gameId)?.cancel() }
        jobs.remove(gameId)?.cancel()
        _downloads.update { it - gameId }
        _info.update { it - gameId }
    }

    // Auto: resolve the best source via the chain (with the debrid non-cached fallback).
    fun startDownload(game: Game, context: Context) = start(game, context, candidate = null)

    // The games behind every download key, including extras (an update or DLC is shown as
    // "Game · Update 1.0.2"), so Downloads can name a key the catalog doesn't know.
    private val _targets = MutableStateFlow<Map<String, Game>>(emptyMap())
    val targets: StateFlow<Map<String, Game>> = _targets.asStateFlow()

    // Manual: download the specific source/file the user picked in the source sheet.
    // [extraLabel] makes this an extra download for the game (an update, DLC, another version) with
    // its own slot, instead of the game's own download.
    fun startDownload(game: Game, candidate: DownloadCandidate, context: Context, extraLabel: String? = null) =
        start(game, context, candidate, extraLabel = extraLabel)

    // DDL path: a file-host link captured from a site (after its ad-shortener) — unlock it via debrid,
    // then download + extract like anything else. [subfolder] routes updates/DLC into their own folder
    // under the platform tree (base games pass null and land at the root).
    fun startDownloadFromLink(
        game: Game,
        hosterUrl: String,
        context: Context,
        subfolder: String? = null,
        extraLabel: String? = null,
    ) = startDownloadFromLinks(game, listOf(hosterUrl), context, subfolder, extraLabel)

    // A download made of several links: a big game split into volumes (Part1, Part2, …). Every link is
    // unlocked and downloaded, and the set is opened as one archive, so the player gets one game.
    fun startDownloadFromLinks(
        game: Game,
        hosterUrls: List<String>,
        context: Context,
        subfolder: String? = null,
        extraLabel: String? = null,
    ) = start(game, context, candidate = null, hosterLinks = hosterUrls, subfolder = subfolder, extraLabel = extraLabel)

    private fun start(
        original: Game,
        context: Context,
        candidate: DownloadCandidate?,
        hosterLinks: List<String> = emptyList(),
        subfolder: String? = null,
        extraLabel: String? = null,
    ) {
        // An extra runs as its own "game": its own key, named "Game · Label" everywhere it shows.
        val game = if (extraLabel == null) {
            original
        } else {
            original.copy(id = DownloadKeys.extra(original.id, extraLabel), title = "${original.title} · $extraLabel")
        }
        _targets.update { it + (game.id to game) }
        val current = _downloads.value[game.id]
        if (current is DownloadState.InProgress || current is DownloadState.Queued) {
            Log.i(TAG, "Already downloading ${game.title}; ignoring duplicate request.")
            return
        }
        val appContext = context.applicationContext
        cancelling.remove(game.id) // fresh start clears any stale stop flag from a prior cancel
        update(game.id, DownloadState.Queued(position = 1))
        // Start the foreground service while we're still in the foreground (user just tapped
        // Install) so the download survives the screen turning off or the app being backgrounded.
        DownloadService.start(appContext)
        val job = scope.launch {
            try {
                queue.run(game.id) { runDownload(game, appContext, candidate, hosterLinks, subfolder) }
            } catch (t: Throwable) {
                if (game.id in cancelling) {
                    Log.i(TAG, "Download stopped for ${game.title}")
                } else {
                    Log.w(TAG, "Download failed for ${game.title}", t)
                    update(game.id, DownloadState.Failed(t.message ?: "Download failed"))
                }
            } finally {
                jobs.remove(game.id)
                calls.remove(game.id)
            }
            // One place to fire the terminal notification: the user may have walked away (screen off,
            // another game), so tell them here rather than relying on an in-app snackbar.
            when (val terminal = _downloads.value[game.id]) {
                is DownloadState.Completed ->
                    DownloadNotifier.notifyComplete(appContext, game, _info.value[game.id]?.filename)
                is DownloadState.Failed ->
                    DownloadNotifier.notifyFailed(appContext, game, terminal.reason)
                else -> Unit
            }
        }
        jobs[game.id] = job
    }

    private suspend fun runDownload(
        game: Game,
        context: Context,
        candidate: DownloadCandidate?,
        hosterLinks: List<String>,
        subfolder: String? = null,
    ) {
        val hosterLink = hosterLinks.firstOrNull()
        val storageUriString = SettingsStore.folderFor(game.platform)
        if (storageUriString.isNullOrBlank()) {
            update(
                game.id,
                DownloadState.Failed(
                    "Pick a ${game.platform.displayName} folder in Settings first."
                ),
            )
            return
        }
        val storageUri = Uri.parse(storageUriString)
        val root = DocumentFile.fromTreeUri(context, storageUri)
        if (root == null || !root.canWrite()) {
            update(
                game.id,
                DownloadState.Failed(
                    "Your ${game.platform.displayName} folder is no longer accessible. Pick it again in Settings."
                ),
            )
            return
        }
        // Updates / DLC land in their own subfolder of the platform tree; base games at the root.
        val tree = if (subfolder != null) {
            (root.findFile(subfolder)?.takeIf { it.isDirectory } ?: root.createDirectory(subfolder)) ?: root
        } else {
            root
        }

        update(
            game.id,
            DownloadState.Preparing(
                when {
                    hosterLink != null -> "Unlocking link…"
                    candidate != null -> "Getting ${candidate.sourceName}…"
                    else -> "Finding source…"
                },
            ),
        )

        var resolved = when {
            // DDL: unlock the captured file-host link(s) via the user's debrid service. Several links
            // are the volumes of one split game; all of them must unlock.
            hosterLink != null -> unlockAll(hosterLinks)
            // Manual pick: resolve exactly what the user chose. No chain, no fallback — if it doesn't
            // resolve, tell them, so they can pick another option.
            candidate != null -> runCatching { candidate.resolve() }.getOrNull()
                ?: run {
                    update(game.id, DownloadState.Failed("Couldn't get \"${candidate.label}\" from ${candidate.sourceName}. Try another option."))
                    return
                }
            // Auto, fast path: a directly-downloadable URL (Vimm's, a cached debrid torrent, or IA).
            else -> DownloadSourceResolver.resolve(game, context)
        }

        // Auto, slow path: nothing was instantly available — have debrid fetch the torrent server-side
        // (shown as "Preparing"), then download the finished file. Only does anything if the user
        // configured a debrid service and a matching torrent exists.
        if (resolved == null && candidate == null && hosterLink == null) {
            update(game.id, DownloadState.Preparing("Preparing on debrid…"))
            resolved = DebridRomSource.resolveNonCached(game.toResolveQuery()) { progress ->
                update(game.id, DownloadState.Preparing("Preparing on debrid…", progress))
            }
        }

        if (resolved == null) {
            val message = if (hosterLink != null) {
                "Couldn't unlock that link with your debrid service — it may not support the file host, or you've hit a limit."
            } else {
                "No download source found for ${game.title}."
            }
            update(game.id, DownloadState.Failed(message, noSource = hosterLink == null && candidate == null))
            return
        }
        Log.i(TAG, "Downloading ${game.title} from ${resolved.siteName}: ${resolved.downloadUrl}")
        sourceOf[game.id] = resolved.siteName

        // A multi-volume set (a big game split for its file host): fetch every volume, then open them
        // together. The player sees one download with one progress bar.
        val volumes = listOf(resolved) + resolved.moreVolumes
        if (volumes.size > 1) {
            downloadVolumeSet(game, context, tree, volumes)
            return
        }

        update(game.id, DownloadState.InProgress(bytesDone = 0, bytesTotal = null))

        val request = Request.Builder()
            .url(resolved.downloadUrl)
            .header("Accept", "*/*")
            .apply { resolved.headers.forEach { (name, value) -> header(name, value) } }
            .build()

        val call = downloadClient.newCall(request)
        calls[game.id] = call // so cancel() can interrupt the blocking transfer read
        call.execute().use { response ->
            if (!response.isSuccessful) {
                val reason = when (response.code) {
                    401, 403 -> refusedReason(resolved)
                    404, 410 -> "${resolved.siteName} no longer has this file. Try another source."
                    else -> "HTTP ${response.code} from ${resolved.siteName}"
                }
                update(game.id, DownloadState.Failed(reason))
                return
            }
            val body = response.body ?: run {
                update(game.id, DownloadState.Failed("Empty response body"))
                return
            }
            // Some hosts answer 200 with an HTML page instead of the file — Vimm's free tier serves a
            // download-limit / "please wait" notice this way, and Internet Archive a soft error page.
            // Unzipping that throws a cryptic ZipException, so detect it and fail with something the
            // user can act on (the source picker lets them just back out and try another source).
            val contentType = response.header("Content-Type").orEmpty()
            Log.i(TAG, "${resolved.siteName} responded ${response.code} $contentType (${body.contentLength()} bytes)")
            if (contentType.contains("html", ignoreCase = true)) {
                Log.w(TAG, "${resolved.siteName} returned a web page, not a file, for ${game.title}")
                update(
                    game.id,
                    DownloadState.Failed(
                        "${resolved.siteName} returned a web page, not the file — it may be rate-limiting " +
                            "downloads. Try another source.",
                    ),
                )
                return
            }
            // Progress tracks raw bytes pulled over the wire (the compressed total for archives).
            val total = body.contentLength().takeIf { it > 0 } ?: resolved.sizeBytes
            // If the connection drops (screen off, Wi-Fi blip), pick up at the same byte instead of
            // failing and making the player start a multi-GB download over.
            val validator = response.header("ETag")?.takeUnless { it.startsWith("W/") }
                ?: response.header("Last-Modified")
            // Hosts that cap each connection get the file in parallel parts, when they serve byte
            // ranges; everything else streams over the one connection already open.
            val parallel = parallelStream(game, context, resolved, response.request, total, validator)
            val wire: InputStream = if (parallel != null) {
                body.close()
                parallel
            } else {
                ResumingInputStream(
                    initial = body.byteStream(),
                    isCancelled = { game.id in cancelling },
                    waitBeforeRetry = { attempt ->
                        Log.w(TAG, "Connection lost for ${game.title}; retry $attempt")
                        waitToReconnect(context, game.id, attempt)
                    },
                    onResumed = { offset -> Log.i(TAG, "Resumed ${game.title} at $offset bytes") },
                    reopen = { offset -> reopenAt(game.id, request, offset, validator) },
                )
            }
            val started = System.nanoTime()
            val counting = CountingInputStream(wire)

            // Trust the server's real filename for format detection — Vimm's serves larger/disc games
            // as .7z (not the .zip our resolver guesses), and the extension decides the decompressor.
            val archiveName = filenameFromContentDisposition(response.header("Content-Disposition"))
                ?: resolved.filename

            // Disc systems can ship a game as a multi-file set (a .cue + its .bin tracks) or as several
            // discs in one archive — we must extract the whole set into a per-game folder, not just the
            // first file. Cartridge systems are always one file, so they keep the fast single-file path.
            val multiFile = isDiscBased(game.platform)

            // .7z and .rar are random-access (index at the end), so they buffer to disk first, then
            // decode with the native 7-Zip engine. Native decoding is what makes this safe on a
            // handheld: a 7z can carry a very large LZMA dictionary (Vimm's ships 3DS/DS/disc games as
            // .7z with a 256 MB dictionary) that the native engine holds in native memory — the
            // pure-Java XZ decoder allocated it on the ~256 MB app heap and threw OutOfMemoryError.
            if (archiveName.endsWith(".7z", ignoreCase = true) ||
                archiveName.endsWith(".rar", ignoreCase = true)
            ) {
                extractNativeArchive(game, context, tree, archiveName, counting, total, multiFile)
                recordSpeedIfDone(game, context, resolved.siteName, counting.count, started)
                return
            }

            // Disc set in a .zip/.tar(.gz): extract every part into a folder named after the game.
            if (multiFile && ArchiveExtractor.isContainer(archiveName)) {
                val container = ArchiveExtractor.newContainerStream(archiveName, counting)
                if (container != null) {
                    container.use { ais ->
                        extractSet(
                            game, context, tree, folderName(archiveName), total, counting,
                            nextEntry = { ais.nextEntry?.let { Ent(it.name, it.isDirectory) } },
                            readEntry = { ais.read(it) },
                        )
                    }
                    recordSpeedIfDone(game, context, resolved.siteName, counting.count, started)
                    return
                }
            }

            // Unwrap streamable archives on the fly so the real ROM lands in the folder, not a .tar.gz.
            val rom = ArchiveExtractor.open(archiveName, counting) ?: run {
                update(game.id, DownloadState.Failed("Couldn't find a ROM inside $archiveName."))
                return
            }

            _info.update { it + (game.id to DownloadInfo(rom.romName, total)) }

            tree.findFile(rom.romName)?.delete()
            val outFile = tree.createFile(mimeFor(rom.romName), rom.romName) ?: run {
                update(game.id, DownloadState.Failed("Couldn't create ${rom.romName} in the chosen folder."))
                return
            }
            val output = context.contentResolver.openOutputStream(outFile.uri) ?: run {
                outFile.delete()
                update(game.id, DownloadState.Failed("Couldn't open output stream"))
                return
            }

            try {
                output.use { sink ->
                    rom.stream.use { src ->
                        var lastReported = 0L
                        ArchiveExtractor.copyRomAndDrain(src, counting, sink) {
                            val pulled = counting.count
                            if (pulled - lastReported >= 262_144L) {
                                update(game.id, DownloadState.InProgress(pulled, total))
                                lastReported = pulled
                            }
                        }
                    }
                }
            } catch (t: Throwable) {
                outFile.delete()
                throw t
            }
            // Guard against a silently-short transfer writing a truncated ROM an emulator then rejects
            // ("no bootable game present"). Log the byte counts so a recurrence pins the cause, and
            // reject a file that's provably incomplete.
            Log.i(TAG, "Wrote ${rom.romName}: ${counting.count} wire bytes (expected ${total ?: "?"})")
            if (total != null && counting.count < total) {
                outFile.delete()
                update(
                    game.id,
                    DownloadState.Failed(
                        "Download was incomplete (${counting.count} of $total bytes). Try again, or pick another source.",
                    ),
                )
                return
            }
            if (!verifyRom(game, context, outFile, rom.romName)) return
            SourceSpeeds.record(context, resolved.siteName, counting.count, System.nanoTime() - started)
            update(game.id, DownloadState.Completed(outFile.uri.toString()))
            DownloadHistoryStore.add(
                context,
                DownloadHistoryStore.Entry(
                    gameId = game.id,
                    title = game.title,
                    platform = game.platform.name,
                    filename = rom.romName,
                    sizeBytes = total,
                    completedAt = System.currentTimeMillis(),
                ),
            )
            Log.i(TAG, "Downloaded ${game.title} -> ${outFile.uri} (${rom.romName})")
        }
    }

    // Random-access archives (.7z, .rar) can't be unwrapped from a stream — their index lives at the
    // end — so we first buffer the whole download to a temp file on the user's chosen volume (same
    // volume as the final ROM, so there's room and no internal-storage cap), tracking wire progress.
    // Returns the temp DocumentFile, or null after reporting failure (caller must delete it when done).
    private suspend fun bufferArchiveToTemp(
        game: Game,
        context: Context,
        tree: DocumentFile,
        archiveName: String,
        mimeType: String,
        counting: CountingInputStream,
        total: Long?,
    ): DocumentFile? {
        // Keep the original archive extension so SAF doesn't append a second one (a name ending in
        // ".part" makes it create "name.part.7z"); the "rc_tmp_" prefix marks it ours so a leftover
        // from a killed download can be cleaned.
        val tmpName = "rc_tmp_" + safeName(archiveName)
        // Sweep any leftover temp archives from an extraction that was killed before its cleanup ran
        // (e.g. the process was frozen while the screen was off) so they don't accumulate in the folder.
        tree.listFiles().forEach { f ->
            if (f.name?.startsWith("rc_tmp_") == true) runCatching { f.delete() }
        }
        val tmpDoc = tree.createFile(mimeType, tmpName) ?: run {
            update(game.id, DownloadState.Failed("Couldn't create a temp file in the chosen folder."))
            return null
        }
        val sink = context.contentResolver.openOutputStream(tmpDoc.uri) ?: run {
            tmpDoc.delete()
            update(game.id, DownloadState.Failed("Couldn't open output stream"))
            return null
        }
        sink.use { out ->
            val buf = ByteArray(64 * 1024)
            var lastReported = 0L
            while (true) {
                val n = counting.read(buf)
                if (n == -1) break
                out.write(buf, 0, n)
                val pulled = counting.count
                if (pulled - lastReported >= 262_144L) {
                    update(game.id, DownloadState.InProgress(pulled, total))
                    lastReported = pulled
                }
            }
        }
        // A short buffer (stream ended before Content-Length) would extract to a truncated ROM. Catch it
        // here rather than handing a corrupt archive to the extractor.
        Log.i(TAG, "Buffered $archiveName: ${counting.count} wire bytes (expected ${total ?: "?"})")
        if (total != null && counting.count < total) {
            tmpDoc.delete()
            update(
                game.id,
                DownloadState.Failed(
                    "Download was incomplete (${counting.count} of $total bytes). Try again, or pick another source.",
                ),
            )
            return null
        }
        return tmpDoc
    }

    // .7z and .rar are random-access (index at the end), so they buffer to disk first, then decode with
    // the native 7-Zip engine. Native decoding is what makes this safe on a handheld: a 7z can carry a
    // very large LZMA dictionary (Vimm's ships 3DS/DS/disc games as .7z with a 256 MB dictionary) that
    // the native engine holds in native memory — the pure-Java XZ decoder allocated it on the ~256 MB
    // app heap and threw OutOfMemoryError, so every Vimm's .7z game failed. The native engine is also
    // the only thing that reads RAR5 (modern Switch/Wii U releases). Multi-volume sets go through
    // downloadVolumeSet instead, which fetches every volume first.
    private suspend fun extractNativeArchive(
        game: Game,
        context: Context,
        tree: DocumentFile,
        archiveName: String,
        counting: CountingInputStream,
        total: Long?,
        multiFile: Boolean,
    ) {
        val mime = if (archiveName.endsWith(".rar", ignoreCase = true)) {
            "application/x-rar-compressed"
        } else {
            "application/x-7z-compressed"
        }
        val tmpDoc = bufferArchiveToTemp(game, context, tree, archiveName, mime, counting, total)
            ?: return
        var succeeded = false
        try {
            update(game.id, DownloadState.Preparing("Extracting…"))
            context.contentResolver.openFileDescriptor(tmpDoc.uri, "r")?.use { pfd ->
                val channel = FileInputStream(pfd.fileDescriptor).channel
                val archive = SevenZip.openInArchive(null, ChannelInStream(channel))
                try {
                    succeeded = extractOpenedArchive(game, context, tree, archive, archiveName, total, multiFile)
                    return
                } finally {
                    archive.close()
                }
            }
            update(game.id, DownloadState.Failed("Couldn't open $archiveName."))
        } catch (t: Throwable) {
            Log.w(TAG, "Native extraction failed for ${game.title}", t)
            update(
                game.id,
                DownloadState.Failed(
                    "Couldn't open $archiveName. It may be corrupt, or one volume of a split set; " +
                        "try another host or source.",
                ),
            )
        } finally {
            // The transfer itself completed (a short one never gets past bufferArchiveToTemp), so if
            // extraction failed the archive is still good data — keep it for manual extraction
            // instead of deleting it. Cancelled downloads are cleaned up as before.
            if (succeeded || game.id in cancelling) {
                tmpDoc.delete()
            } else {
                keepArchiveForManualExtraction(game, tree, tmpDoc, archiveName)
            }
        }
    }

    // Pulls the game out of an archive the native engine has open (one file, a disc set, or a
    // multi-volume set opened as one). True when the game landed; false after reporting the failure.
    private suspend fun extractOpenedArchive(
        game: Game,
        context: Context,
        tree: DocumentFile,
        archive: IInArchive,
        archiveName: String,
        total: Long?,
        multiFile: Boolean,
    ): Boolean {
        val items = archive.simpleInterface.archiveItems
        if (multiFile &&
            ArchiveExtractor.needsSetFolder(items.mapNotNull { if (it.isFolder) null else it.path })
        ) {
            return extractNativeSet(game, context, tree, folderName(archiveName), total, items)
        }
        val item = items.firstOrNull {
            val p = it.path
            !it.isFolder && p != null && ArchiveExtractor.isRomEntry(p)
        } ?: run {
            update(game.id, DownloadState.Failed("Couldn't find a ROM inside $archiveName."))
            return false
        }
        val romName = ArchiveExtractor.romName(item.path)
        _info.update { it + (game.id to DownloadInfo(romName, total)) }
        tree.findFile(romName)?.delete()
        val outFile = tree.createFile(mimeFor(romName), romName) ?: run {
            update(game.id, DownloadState.Failed("Couldn't create $romName in the chosen folder."))
            return false
        }
        var written = 0L
        val extracted = context.contentResolver.openOutputStream(outFile.uri)?.use { out ->
            item.extractSlow { data -> written += data.size; out.write(data); data.size } == ExtractOperationResult.OK
        }
        if (extracted != true) {
            outFile.delete()
            update(game.id, DownloadState.Failed("Couldn't extract $romName from $archiveName. The archive may be corrupt; try another host or source."))
            return false
        }
        // If the engine reports OK but wrote fewer bytes than the archive declares, the source
        // archive was truncated — writing that half-file would boot to "no bootable game".
        val declared = runCatching { item.size }.getOrNull()
        Log.i(TAG, "Extracted $romName: wrote $written bytes (archive declares ${declared ?: "?"})")
        if (declared != null && written < declared) {
            outFile.delete()
            update(
                game.id,
                DownloadState.Failed(
                    "Download was incomplete — the archive was truncated ($written of $declared bytes). " +
                        "Try again, or pick another host/source.",
                ),
            )
            return false
        }
        if (!verifyRom(game, context, outFile, romName)) return false
        update(game.id, DownloadState.Completed(outFile.uri.toString()))
        DownloadHistoryStore.add(
            context,
            DownloadHistoryStore.Entry(
                gameId = game.id,
                title = game.title,
                platform = game.platform.name,
                filename = romName,
                sizeBytes = total,
                completedAt = System.currentTimeMillis(),
            ),
        )
        Log.i(TAG, "Extracted ${game.title} from ${archiveName.substringAfterLast('.')} -> ${outFile.uri} ($romName)")
        return true
    }

    // ---- Multi-volume sets ----------------------------------------------------------------------

    // Unlocks every link of a split download. A set missing a volume can't be opened, so one failure
    // fails the whole unlock (reported by the caller as a debrid unlock failure).
    private suspend fun unlockAll(links: List<String>): ResolvedDownload? {
        val unlocked = links.map { DebridRomSource.unlockHosterLink(it) ?: return null }
        return unlocked.first().copy(moreVolumes = unlocked.drop(1))
    }

    // Downloads every volume of a split archive to temp files beside the final game (same volume, so
    // there's room), with one progress bar across them all, then opens the set as one archive and
    // extracts the game. The volumes are removed afterwards; if extraction fails they're kept under
    // their real names so the player can extract them by hand.
    private suspend fun downloadVolumeSet(game: Game, context: Context, tree: DocumentFile, volumes: List<ResolvedDownload>) {
        val sizes = volumes.mapNotNull { it.sizeBytes }
        val total: Long? = if (sizes.size == volumes.size) sizes.sum() else null
        sweepTemps(tree)
        val buffered = ArrayList<Pair<String, DocumentFile>>()
        var succeeded = false
        try {
            var doneBefore = 0L
            for (volume in volumes) {
                val fetched = fetchVolume(game, context, tree, volume, doneBefore, total) ?: return
                buffered += fetched.first to fetched.second
                doneBefore += fetched.third
            }
            update(game.id, DownloadState.Preparing("Extracting…"))
            succeeded = openVolumeSet(game, context, tree, buffered, total ?: doneBefore)
        } catch (t: Throwable) {
            if (game.id in cancelling) throw t
            Log.w(TAG, "Multi-volume extraction failed for ${game.title}", t)
            update(game.id, DownloadState.Failed("Couldn't open ${game.title}'s download. It may be corrupt; try another host or source."))
        } finally {
            val complete = buffered.size == volumes.size
            if (succeeded || game.id in cancelling || !complete) {
                buffered.forEach { (_, doc) -> runCatching { doc.delete() } }
            } else {
                // Keep the whole set under its real names; the message names the first volume, the
                // one an archiver opens.
                buffered.drop(1).forEach { (name, doc) ->
                    runCatching { tree.findFile(safeName(name))?.delete() }
                    if (!runCatching { doc.renameTo(safeName(name)) }.getOrDefault(false)) doc.delete()
                }
                buffered.firstOrNull()?.let { (name, doc) -> keepArchiveForManualExtraction(game, tree, doc, name) }
            }
        }
    }

    private fun sweepTemps(tree: DocumentFile) {
        tree.listFiles().forEach { f -> if (f.name?.startsWith("rc_tmp_") == true) runCatching { f.delete() } }
    }

    // One volume to a temp file. Returns (real name, temp file, bytes) or null after reporting failure.
    private fun fetchVolume(
        game: Game,
        context: Context,
        tree: DocumentFile,
        volume: ResolvedDownload,
        doneBefore: Long,
        total: Long?,
    ): Triple<String, DocumentFile, Long>? {
        val request = Request.Builder()
            .url(volume.downloadUrl)
            .header("Accept", "*/*")
            .apply { volume.headers.forEach { (name, value) -> header(name, value) } }
            .build()
        val call = downloadClient.newCall(request)
        calls[game.id] = call
        call.execute().use { response ->
            if (!response.isSuccessful) {
                update(game.id, DownloadState.Failed("HTTP ${response.code} from ${volume.siteName}"))
                return null
            }
            val body = response.body
            if (response.header("Content-Type").orEmpty().contains("html", ignoreCase = true)) {
                update(game.id, DownloadState.Failed("${volume.siteName} returned a web page, not the file. Try another source."))
                return null
            }
            val expected = body.contentLength().takeIf { it > 0 } ?: volume.sizeBytes
            val name = filenameFromContentDisposition(response.header("Content-Disposition")) ?: volume.filename
            val validator = response.header("ETag")?.takeUnless { it.startsWith("W/") } ?: response.header("Last-Modified")
            val counting = CountingInputStream(
                ResumingInputStream(
                    initial = body.byteStream(),
                    isCancelled = { game.id in cancelling },
                    waitBeforeRetry = { attempt -> waitToReconnect(context, game.id, attempt) },
                    onResumed = { offset -> Log.i(TAG, "Resumed $name at $offset bytes") },
                    reopen = { offset -> reopenAt(game.id, request, offset, validator) },
                ),
            )
            val doc = tree.createFile("application/octet-stream", "rc_tmp_" + safeName(name)) ?: run {
                update(game.id, DownloadState.Failed("Couldn't create a temp file in the chosen folder."))
                return null
            }
            val sink = context.contentResolver.openOutputStream(doc.uri) ?: run {
                doc.delete()
                update(game.id, DownloadState.Failed("Couldn't open output stream"))
                return null
            }
            try {
                sink.use { out ->
                    val buf = ByteArray(64 * 1024)
                    var lastReported = 0L
                    while (true) {
                        val n = counting.read(buf)
                        if (n == -1) break
                        out.write(buf, 0, n)
                        if (counting.count - lastReported >= 262_144L) {
                            update(game.id, DownloadState.InProgress(doneBefore + counting.count, total))
                            lastReported = counting.count
                        }
                    }
                }
            } catch (t: Throwable) {
                doc.delete()
                throw t
            }
            Log.i(TAG, "Buffered volume $name: ${counting.count} bytes (expected ${expected ?: "?"})")
            if (expected != null && counting.count < expected) {
                doc.delete()
                update(game.id, DownloadState.Failed("Download was incomplete (${counting.count} of $expected bytes). Try again, or pick another source."))
                return null
            }
            return Triple(name, doc, counting.count)
        }
    }

    // Opens the downloaded volumes as one archive and extracts the game. RAR volumes are handed to the
    // engine one by one as it asks for them by name; a byte split (.001, .002) is read as one joined
    // stream, which is either an archive (.7z.001) or the game file itself (.nsp.001).
    private suspend fun openVolumeSet(
        game: Game,
        context: Context,
        tree: DocumentFile,
        volumes: List<Pair<String, DocumentFile>>,
        total: Long,
    ): Boolean {
        val names = ArchiveVolumes.ordered(volumes.map { it.first })
        val byName = volumes.associate { it.first.lowercase() to it.second }
        val open = ArrayList<android.os.ParcelFileDescriptor>()
        fun channelOf(doc: DocumentFile): FileChannel {
            val pfd = context.contentResolver.openFileDescriptor(doc.uri, "r") ?: throw IOException("Couldn't read ${doc.name}")
            open += pfd
            return FileInputStream(pfd.fileDescriptor).channel
        }
        val multiFile = isDiscBased(game.platform)
        try {
            return when (val opened = VolumeSet.open(names) { name -> byName[name.lowercase()]?.let(::channelOf) }) {
                is VolumeSet.Opened.Archive -> try {
                    extractOpenedArchive(game, context, tree, opened.archive, opened.name, total, multiFile)
                } finally {
                    opened.archive.close()
                }
                is VolumeSet.Opened.Joined -> writeJoined(game, context, tree, opened.name, opened.channels, total)
            }
        } finally {
            open.forEach { runCatching { it.close() } }
        }
    }

    // A byte split of the game file itself: write the pieces back to back as the file.
    private suspend fun writeJoined(
        game: Game,
        context: Context,
        tree: DocumentFile,
        name: String,
        channels: List<FileChannel>,
        total: Long,
    ): Boolean {
        val romName = safeName(name)
        if (!RomMatcher.hasRomExtension(romName)) {
            update(game.id, DownloadState.Failed("Couldn't find a ROM inside $romName."))
            return false
        }
        tree.findFile(romName)?.delete()
        val outFile = tree.createFile(mimeFor(romName), romName) ?: run {
            update(game.id, DownloadState.Failed("Couldn't create $romName in the chosen folder."))
            return false
        }
        _info.update { it + (game.id to DownloadInfo(romName, total)) }
        val ok = runCatching {
            context.contentResolver.openOutputStream(outFile.uri)!!.use { out ->
                val buf = ByteBuffer.allocate(256 * 1024)
                for (channel in channels) {
                    channel.position(0)
                    while (true) {
                        buf.clear()
                        if (channel.read(buf) < 0) break
                        out.write(buf.array(), 0, buf.position())
                    }
                }
            }
        }.isSuccess
        if (!ok) {
            outFile.delete()
            update(game.id, DownloadState.Failed("Couldn't write $romName."))
            return false
        }
        if (!verifyRom(game, context, outFile, romName)) return false
        update(game.id, DownloadState.Completed(outFile.uri.toString()))
        DownloadHistoryStore.add(
            context,
            DownloadHistoryStore.Entry(game.id, game.title, game.platform.name, romName, total, System.currentTimeMillis()),
        )
        Log.i(TAG, "Joined ${channels.size} pieces of ${game.title} -> $romName")
        return true
    }

    // Renames the fully-downloaded temp archive to its real name (so the rc_tmp_ sweep won't reap it)
    // and tells the user where it is, appended to the already-reported failure. If the rename fails,
    // fall back to deleting — never leave an rc_tmp_ file to be swept mid-manual-extraction later.
    private fun keepArchiveForManualExtraction(
        game: Game,
        tree: DocumentFile,
        tmpDoc: DocumentFile,
        archiveName: String,
    ) {
        val keptName = safeName(archiveName)
        runCatching { tree.findFile(keptName)?.delete() }
        val renamed = runCatching { tmpDoc.renameTo(keptName) }.getOrDefault(false)
        if (!renamed) {
            tmpDoc.delete()
            return
        }
        Log.i(TAG, "Kept archive for manual extraction: $keptName")
        val state = _downloads.value[game.id]
        if (state is DownloadState.Failed) {
            update(
                game.id,
                DownloadState.Failed(
                    state.reason + " The downloaded archive was kept as \"$keptName\" in your " +
                        "${game.platform.displayName} folder, so you can extract it yourself.",
                ),
            )
        }
    }

    // Disc-set .7z/.rar decoded by the native engine (a PS2/GameCube/Saturn disc image shipped as one
    // random-access archive): extract every keepable part into a per-game folder, mirroring the zip
    // set path. Returns true only when the set landed completely, so the caller knows whether to
    // delete the buffered archive or keep it for manual extraction.
    private suspend fun extractNativeSet(
        game: Game,
        context: Context,
        tree: DocumentFile,
        folderName: String,
        total: Long?,
        items: Array<ISimpleInArchiveItem>,
    ): Boolean {
        tree.findFile(folderName)?.delete()
        val subDir = tree.createDirectory(folderName) ?: run {
            update(game.id, DownloadState.Failed("Couldn't create a folder for ${game.title}."))
            return false
        }
        val written = ArrayList<String>()
        for (item in items) {
            val path = item.path
            if (item.isFolder || path == null || !ArchiveExtractor.isKeepableDiscEntry(path)) continue
            val outName = ArchiveExtractor.romName(path)
            val outFile = subDir.createFile(mimeFor(outName), outName) ?: run {
                subDir.delete()
                update(game.id, DownloadState.Failed("Couldn't write $outName for ${game.title}."))
                return false
            }
            val ok = context.contentResolver.openOutputStream(outFile.uri)?.use { out ->
                item.extractSlow { data -> out.write(data); data.size } == ExtractOperationResult.OK
            }
            if (ok != true) {
                subDir.delete()
                update(game.id, DownloadState.Failed("Couldn't extract ${game.title} from $folderName."))
                return false
            }
            written.add(outName)
        }
        if (written.isEmpty()) {
            subDir.delete()
            update(game.id, DownloadState.Failed("Couldn't find a ROM inside ${game.title}."))
            return false
        }
        completeSet(game, context, tree, subDir, folderName, total, written)
        return true
    }

    // Tiny archive-entry descriptor shared by the zip/tar and 7z extraction loops.
    private data class Ent(val name: String, val isDirectory: Boolean)

    // Extracts an entire disc set into a per-game subfolder of the platform's download tree: every
    // keepable part (the .cue + its .bin tracks, multiple discs, audio tracks, an .m3u). For a genuine
    // multi-disc set with no playlist of its own, writes an .m3u so the emulator can swap discs.
    // [counting] non-null → progress reflects wire bytes (streaming archives); null → already on disk (7z).
    private suspend fun extractSet(
        game: Game,
        context: Context,
        tree: DocumentFile,
        folderName: String,
        total: Long?,
        counting: CountingInputStream?,
        nextEntry: () -> Ent?,
        readEntry: (ByteArray) -> Int,
    ) {
        tree.findFile(folderName)?.delete()
        val subDir = tree.createDirectory(folderName) ?: run {
            update(game.id, DownloadState.Failed("Couldn't create a folder for ${game.title}."))
            return
        }
        val written = ArrayList<String>()
        var lastReported = 0L
        var entry = nextEntry()
        while (entry != null) {
            val e = entry
            if (!e.isDirectory && ArchiveExtractor.isKeepableDiscEntry(e.name)) {
                val outName = ArchiveExtractor.romName(e.name)
                val outFile = subDir.createFile(mimeFor(outName), outName)
                if (outFile == null) {
                    subDir.delete()
                    update(game.id, DownloadState.Failed("Couldn't write $outName for ${game.title}."))
                    return
                }
                context.contentResolver.openOutputStream(outFile.uri)?.use { out ->
                    val buf = ByteArray(256 * 1024)
                    while (true) {
                        val n = readEntry(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        if (counting != null) {
                            val pulled = counting.count
                            if (pulled - lastReported >= 1_048_576L) {
                                update(game.id, DownloadState.InProgress(pulled, total))
                                lastReported = pulled
                            }
                        }
                    }
                }
                written.add(outName)
            }
            entry = nextEntry()
        }
        if (written.isEmpty()) {
            subDir.delete()
            update(game.id, DownloadState.Failed("Couldn't find a ROM inside ${game.title}."))
            return
        }
        completeSet(game, context, tree, subDir, folderName, total, written)
    }

    // Shared ending for both set-extraction paths: record what landed, mark Completed, and write the
    // disc-swap playlist when warranted. A "set" that turned out to be one file is first moved out of
    // its per-game folder — a lone disc image nested in a same-named folder is invisible to frontends
    // scanning the platform folder.
    private suspend fun completeSet(
        game: Game,
        context: Context,
        tree: DocumentFile,
        subDir: DocumentFile,
        folderName: String,
        total: Long?,
        written: List<String>,
    ) {
        val single = if (written.size == 1) promoteSingleFile(context, tree, subDir, written[0]) else null
        if (single == null) writeM3uIfMultiDisc(context, subDir, folderName, written)
        val filename = if (single != null) written[0] else folderName
        val uri = single?.uri ?: subDir.uri
        _info.update { it + (game.id to DownloadInfo(filename, total)) }
        update(game.id, DownloadState.Completed(uri.toString()))
        DownloadHistoryStore.add(
            context,
            DownloadHistoryStore.Entry(
                gameId = game.id,
                title = game.title,
                platform = game.platform.name,
                filename = filename,
                sizeBytes = total,
                completedAt = System.currentTimeMillis(),
            ),
        )
        Log.i(TAG, "Extracted ${game.title} -> $uri (${written.size} files)")
    }

    // Moves the lone file out of its per-game folder into the platform tree and drops the folder.
    // Same-volume SAF move is a rename (instant, even for a multi-GB image); if the provider
    // refuses, fall back to copy + delete. Returns null when promotion isn't possible — the caller
    // keeps the folder layout rather than failing a download that already extracted fine.
    private fun promoteSingleFile(
        context: Context,
        tree: DocumentFile,
        subDir: DocumentFile,
        fileName: String,
    ): DocumentFile? {
        val src = subDir.findFile(fileName) ?: return null
        tree.findFile(fileName)?.delete()
        val movedUri = runCatching {
            DocumentsContract.moveDocument(context.contentResolver, src.uri, subDir.uri, tree.uri)
        }.getOrNull()
        val promoted = if (movedUri != null) {
            tree.findFile(fileName) ?: DocumentFile.fromSingleUri(context, movedUri)
        } else {
            val dst = tree.createFile(mimeFor(fileName), fileName) ?: return null
            val copied = runCatching {
                context.contentResolver.openInputStream(src.uri)!!.use { input ->
                    context.contentResolver.openOutputStream(dst.uri)!!.use { out -> input.copyTo(out) }
                }
            }.isSuccess
            if (!copied) {
                dst.delete()
                return null
            }
            src.delete()
            dst
        }
        if (promoted != null) runCatching { subDir.delete() }
        return promoted
    }

    // RetroArch swaps discs from an .m3u listing each disc. If the set has ≥2 loadable disc images and
    // didn't already ship a playlist, write one (relative names; the .m3u lives beside the discs).
    private fun writeM3uIfMultiDisc(
        context: Context,
        subDir: DocumentFile,
        folderName: String,
        written: List<String>,
    ) {
        if (written.any { it.endsWith(".m3u", ignoreCase = true) }) return
        val discs = written.filter { ArchiveExtractor.isDiscImageEntry(it) }.sorted()
        if (discs.size < 2) return
        val m3u = subDir.createFile("application/octet-stream", "$folderName.m3u") ?: return
        runCatching {
            context.contentResolver.openOutputStream(m3u.uri)?.use { it.write(discs.joinToString("\n").toByteArray()) }
        }
    }

    // The game folder name for a multi-file extract — the archive's base name, minus archive
    // extensions and illegal characters (e.g. "Final Fantasy IX (USA).7z" -> "Final Fantasy IX (USA)").
    private fun folderName(archiveName: String): String {
        var name = archiveName
        for (ext in listOf(".tar.gz", ".tgz", ".tar", ".zip", ".7z", ".gz")) {
            if (name.endsWith(ext, ignoreCase = true)) { name = name.dropLast(ext.length); break }
        }
        return safeName(name).trim().ifBlank { "game" }
    }

    private fun safeName(name: String): String = name.replace(Regex("[\\\\/:*?\"<>|]"), "_")

    private fun isDiscBased(platform: Platform): Boolean = when (platform) {
        Platform.PS1, Platform.PS2, Platform.PSP, Platform.SATURN, Platform.DREAMCAST,
        Platform.SEGA_CD, Platform.THREEDO, Platform.GAMECUBE, Platform.WII -> true
        else -> false
    }

    // Pulls the real filename out of a Content-Disposition header (e.g. attachment; filename="X.7z").
    private fun filenameFromContentDisposition(header: String?): String? {
        if (header.isNullOrBlank()) return null
        val match = Regex("filename\\*?=(?:UTF-8'')?\"?([^\";]+)\"?", RegexOption.IGNORE_CASE).find(header)
        return match?.groupValues?.get(1)?.trim()?.takeIf { it.isNotBlank() }
    }

    // Waits out a dropped connection: first for the device to be back online (up to 5 min — e.g.
    // Wi-Fi reconnecting after the screen turns off), then a short backoff before trying again.
    private fun waitToReconnect(context: Context, gameId: String, attempt: Int) {
        val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val deadline = System.currentTimeMillis() + 5 * 60_000L
        while (gameId !in cancelling && System.currentTimeMillis() < deadline) {
            val caps = connectivity.getNetworkCapabilities(connectivity.activeNetwork)
            if (caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true) break
            Thread.sleep(1_000)
        }
        val backoff = minOf(2_000L shl (attempt - 1).coerceAtMost(4), 30_000L)
        val until = System.currentTimeMillis() + backoff
        while (gameId !in cancelling && System.currentTimeMillis() < until) Thread.sleep(250)
    }

    // Remembers how fast this source delivered, once the game is actually on the device.
    private fun recordSpeedIfDone(game: Game, context: Context, site: String, bytes: Long, startedNanos: Long) {
        if (_downloads.value[game.id] is DownloadState.Completed) {
            SourceSpeeds.record(context, site, bytes, System.nanoTime() - startedNanos)
        }
    }

    // A parallel-parts stream for a host that allows several connections, after checking with a
    // one-byte request that it really serves ranges of this file (at the address any redirect led
    // to, so the parts skip the redirect). Null means stream it over one connection instead.
    private fun parallelStream(
        game: Game,
        context: Context,
        resolved: ResolvedDownload,
        fileRequest: Request,
        total: Long?,
        validator: String?,
    ): InputStream? {
        if (resolved.connections <= 1 || total == null || total < 2 * ParallelRangeInputStream.DEFAULT_PART_SIZE) return null
        val probe = fileRequest.newBuilder().header("Range", "bytes=0-0").build()
        val ranged = runCatching {
            downloadClient.newCall(probe).execute().use { it.code == 206 }
        }.getOrDefault(false)
        if (!ranged) {
            Log.i(TAG, "${resolved.siteName} doesn't serve ranges here; one connection for ${game.title}")
            return null
        }
        Log.i(TAG, "Downloading ${game.title} over ${resolved.connections} connections")
        return ParallelRangeInputStream(
            client = downloadClient,
            request = fileRequest,
            total = total,
            validator = validator,
            connections = resolved.connections,
            isCancelled = { game.id in cancelling },
            waitBeforeRetry = { attempt ->
                Log.w(TAG, "A part of ${game.title} lost its connection; retry $attempt")
                waitToReconnect(context, game.id, attempt)
            },
        )
    }

    // Asks the server for the rest of the file from [offset]. Null when it can't continue from there
    // (no range support, or the file changed); throws IOException when it's worth trying again.
    private fun reopenAt(gameId: String, original: Request, offset: Long, validator: String?): InputStream? {
        val request = original.newBuilder()
            .header("Range", "bytes=$offset-")
            .apply { if (validator != null) header("If-Range", validator) }
            .build()
        val call = downloadClient.newCall(request)
        calls[gameId] = call
        if (gameId in cancelling) call.cancel()
        val response = call.execute()
        val start = response.header("Content-Range")
            ?.let { Regex("bytes (\\d+)-").find(it)?.groupValues?.get(1)?.toLongOrNull() }
        if (response.code == 206 && start == offset) return response.body.byteStream()
        response.close()
        if (response.code == 408 || response.code == 429 || response.code >= 500) {
            throw IOException("HTTP ${response.code} while resuming")
        }
        Log.w(TAG, "Can't resume: HTTP ${response.code}, Content-Range start $start, wanted $offset")
        return null
    }

    // Counts raw bytes read so download progress reflects network transfer even when the stream is
    // wrapped in gzip/tar decoders that emit a different number of decompressed bytes.
    private class CountingInputStream(private val wrapped: InputStream) : InputStream() {
        @Volatile var count: Long = 0L
            private set

        override fun read(): Int {
            val b = wrapped.read()
            if (b >= 0) count++
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = wrapped.read(b, off, len)
            if (n > 0) count += n
            return n
        }

        override fun available(): Int = wrapped.available()
        override fun close() = wrapped.close()
    }

    // Bridges a SAF temp file's FileChannel to the native 7-Zip engine's random-access input, so a
    // multi-GB .rar is read straight off disk (never loaded into memory) and needs no real path.
    private class ChannelInStream(private val channel: FileChannel) : IInStream {
        override fun seek(offset: Long, seekOrigin: Int): Long = try {
            val newPos = when (seekOrigin) {
                ISeekableStream.SEEK_SET -> offset
                ISeekableStream.SEEK_CUR -> channel.position() + offset
                ISeekableStream.SEEK_END -> channel.size() + offset
                else -> throw SevenZipException("Unknown seek origin: $seekOrigin")
            }
            channel.position(newPos)
            newPos
        } catch (e: IOException) {
            throw SevenZipException("seek failed", e)
        }

        override fun read(data: ByteArray): Int = try {
            val buf = ByteBuffer.wrap(data)
            var totalRead = 0
            while (buf.hasRemaining()) {
                val n = channel.read(buf)
                if (n < 0) break
                totalRead += n
            }
            totalRead
        } catch (e: IOException) {
            throw SevenZipException("read failed", e)
        }

        // No-op: the underlying file descriptor is owned by the caller's `openFileDescriptor(...).use`,
        // which closes it. Closing the channel here would close that fd early and double-close it.
        override fun close() {}
    }

    // Verify a freshly-written ROM isn't truncated before we call it done. Today: Switch .nsp (PFS0) — a
    // cut-off program NCA is exactly why an emulator reports "no bootable game present". Reads the small
    // header, compares the file's actual size against the size the container's table requires, and on a
    // shortfall deletes the file + marks Failed. Returns true when OK or not checkable (never blocks a
    // format we can't parse). Cheap: only the leading bytes are read, not the multi-GB body.
    private fun verifyRom(game: Game, context: Context, outFile: DocumentFile, romName: String): Boolean {
        if (!romName.endsWith(".nsp", ignoreCase = true)) return true
        val header = runCatching {
            context.contentResolver.openInputStream(outFile.uri)?.use { input ->
                val buf = ByteArray(64 * 1024)
                var read = 0
                while (read < buf.size) {
                    val n = input.read(buf, read, buf.size - read)
                    if (n < 0) break
                    read += n
                }
                buf.copyOf(read)
            }
        }.getOrNull() ?: return true
        val required = NspIntegrity.requiredSize(header) ?: return true
        val actual = outFile.length()
        if (actual < required) {
            Log.w(TAG, "Truncated NSP for ${game.title}: $actual bytes, container needs $required (short ${required - actual})")
            outFile.delete()
            update(
                game.id,
                DownloadState.Failed(
                    "The downloaded game file is incomplete (truncated). Try again, or pick another host/source.",
                ),
            )
            return false
        }
        Log.i(TAG, "NSP integrity OK for ${game.title}: $actual bytes >= required $required")
        return true
    }

    private fun update(gameId: String, state: DownloadState) {
        // Once a stop is in flight, ignore the coroutine's trailing progress/error updates — cancel()
        // has already set the final (absent) state and these would just flicker it back.
        if (gameId in cancelling) return
        // Every progress update names where the file comes from, without each call site passing it.
        val named = if (state is DownloadState.InProgress && state.source == null) state.copy(source = sourceOf[gameId]) else state
        _downloads.update { it + (gameId to named) }
    }

    private fun mimeFor(filename: String): String {
        val ext = filename.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "zip" -> "application/zip"
            "7z" -> "application/x-7z-compressed"
            else -> "application/octet-stream"
        }
    }
}

// Why a host refused a file, and what the person can do about it. The Archive's sign-in lives in
// Settings, so its refusals point there; a refusal while signed in means the sign-in has lapsed.
private fun refusedReason(resolved: ResolvedDownload): String = when {
    resolved.siteName != InternetArchiveSource.siteName ->
        "${resolved.siteName} only lets signed-in users download this copy. Try another source."
    SettingsStore.archive.value == null ->
        "${resolved.siteName} only lets signed-in members download this copy. Sign in under Settings › Internet Archive, or try another source."
    else ->
        "${resolved.siteName} turned down your sign-in for this copy. Sign out and back in under Settings › Internet Archive, or try another source."
}
