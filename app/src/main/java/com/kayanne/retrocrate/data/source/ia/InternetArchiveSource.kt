package com.kayanne.retrocrate.data.source.ia

import android.content.Context
import android.util.Log
import com.kayanne.retrocrate.data.network.HttpClient
import com.kayanne.retrocrate.data.persistence.SettingsStore
import com.kayanne.retrocrate.data.source.ArchiveVolumes
import com.kayanne.retrocrate.data.source.DownloadCandidate
import com.kayanne.retrocrate.data.source.ResolveQuery
import com.kayanne.retrocrate.data.source.ResolvedDownload
import com.kayanne.retrocrate.data.source.RomMatcher
import com.kayanne.retrocrate.data.source.RomSource
import com.kayanne.retrocrate.domain.model.Platform
import com.kayanne.retrocrate.domain.model.isSwitchFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import java.io.File
import java.util.concurrent.ConcurrentHashMap

// Resolves a game to a downloadable ROM on Internet Archive. Public; an optional archive.org sign-in
// (Settings) also opens the copies the Archive keeps for signed-in users.
//
// Two complementary strategies, both gated on confidence so we never hand back a random file:
//  1. File match — score every file in an item against the requested game (exact No-Intro name or
//     normalized-title match). This nails multi-ROM "full set" items, returning the one right file.
//  2. Item-title trust — when an item's *title* clearly matches the game, take its largest real
//     payload even if the file is an archive (.tar.gz, .zip, .xci, .nsp). This is how big Switch /
//     disc dumps live on IA, packaged as one archive per item. Junk items (amiibo prints, mods,
//     wikis) fail the title match, so they're still rejected.
object InternetArchiveSource : RomSource {

    private const val TAG = "IaSource"
    override val siteName: String = "Internet Archive"

    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    // Archive wrappers a whole-game dump is commonly packaged as on IA, beyond bare ROM extensions.
    // All of these are formats DownloadCoordinator can unwrap: tar/gz/zip stream-extract, .7z and
    // .rar (the latter RAR5, via the native 7-Zip engine) buffer-then-extract. Returning one we can't
    // open would land a useless archive on disk, so the set is kept in sync with the coordinator.
    private val ARCHIVE_EXTENSIONS = setOf("tar", "gz", "tgz", "zip", "7z", "rar")

    // Multi-game items (a whole console's set, someone's personal collection) are named for the
    // console, not the game ("Wii-U (Personal Collection)", "Sony PlayStation 3 - A (Part 1)"), so a
    // title search can't reach them. Find them the way a person would: search IA for the console's
    // name and match their files one by one with RomMatcher. Every one of them, not just the first
    // few: a full PS3 or Xbox 360 set alone spans dozens of items, split by letter. New collections show up and dead ones drop out without anyone editing the app. Found
    // once per console per session.
    private const val POPULAR_ROWS = 100
    private const val LARGEST_ROWS = 200
    private val collectionsByPlatform = ConcurrentHashMap<Platform, List<String>>()
    // Collection file lists, read once and kept for the session; also on disk for a week, so a
    // console's whole set is fetched once a week, not on every launch.
    private val collectionFiles = ConcurrentHashMap<String, IaItem>()
    private const val LIST_FETCHES_AT_ONCE = 8
    private const val LIST_KEPT_FOR_MS = 7L * 24 * 60 * 60 * 1000
    @Volatile private var cacheDir: File? = null

    /** Where collection file lists are kept between launches. */
    fun initialize(context: Context) {
        cacheDir = File(context.cacheDir, "ia-collections").apply { mkdirs() }
    }

    private fun collectionsFor(platform: Platform): List<String> {
        collectionsByPlatform[platform]?.let { return it }
        val q = "mediatype:(software OR data) AND title:(${quote(platform.displayName)})"
        // The most downloaded (the collections people actually use) and the largest (the parts of
        // full sets, hundreds of GB each, whose letters with fewer games rank low on downloads).
        val found = (fetchDocs(q, sort = "downloads desc", rows = POPULAR_ROWS) + fetchDocs(q, sort = "item_size desc", rows = LARGEST_ROWS))
            .filter { doc -> doc.title != null && RomMatcher.titleNamesPlatform(doc.title, platform) }
            .map { it.identifier }
            .distinct()
        // Don't remember a failed lookup as "no collections".
        if (found.isNotEmpty()) collectionsByPlatform[platform] = found
        return found
    }

    /** Reads this console's collections ahead of a download, so it doesn't wait on them. */
    suspend fun warm(platform: Platform) {
        withContext(Dispatchers.IO) { loadCollections(platform) }
    }

    // Every collection's file list for this console, fetching the missing ones several at a time.
    private suspend fun loadCollections(platform: Platform): List<Pair<String, List<IaFile>>> = coroutineScope {
        val ids = collectionsFor(platform)
        val gate = Semaphore(LIST_FETCHES_AT_ONCE)
        ids.map { id -> async { gate.withPermit { id to collectionFilesOf(id) } } }.awaitAll()
            .filter { it.second.isNotEmpty() }
    }

    // Kept whole, login-only or not, so signing in later needs no refetch.
    private fun readCachedList(identifier: String): IaItem? {
        val file = cacheDir?.let { File(it, "$identifier.item.json") }?.takeIf { it.exists() } ?: return null
        if (System.currentTimeMillis() - file.lastModified() > LIST_KEPT_FOR_MS) return null
        return runCatching { json.decodeFromString<IaItem>(file.readText()) }.getOrNull()
    }

    private fun writeCachedList(identifier: String, item: IaItem) {
        val dir = cacheDir ?: return
        runCatching { File(dir, "$identifier.item.json").writeText(json.encodeToString(item)) }
    }

    private fun collectionFilesOf(identifier: String): List<IaFile> {
        val item = collectionFiles[identifier]
            ?: readCachedList(identifier)?.also { collectionFiles[identifier] = it }
            ?: fetchItem(identifier)
                // Only what matching needs: a list of a whole set is thousands of entries.
                ?.let { it.copy(files = it.files.map { f -> IaFile(f.name, f.size) }) }
                ?.also {
                    collectionFiles[identifier] = it
                    writeCachedList(identifier, it)
                }
        return item?.usableFiles().orEmpty()
    }

    override suspend fun resolve(query: ResolveQuery): ResolvedDownload? = withContext(Dispatchers.IO) {
        // Strategy 0: multi-game collections for this console that a title search can't reach
        // because they're named for the collection, not the game. Scan their files and take a
        // confident, platform-correct match.
        for ((identifier, files) in loadCollections(query.platform)) {
            matchSet(files, query)?.let { return@withContext downloadAll(identifier, it) }
        }

        // Switch dumps on IA are catalogued by Title ID, not the game name — try that first.
        query.titleId?.takeIf { it.isNotBlank() }?.let { tid ->
            resolveByTitleId(tid)?.let { return@withContext it }
        }

        val docs = search(query).take(12)
        if (docs.isEmpty()) {
            Log.w(TAG, "No IA search results for \"${query.title}\"")
            return@withContext null
        }

        val filesByDoc = HashMap<String, List<IaFile>>()
        fun filesFor(doc: IaSearchDoc) = filesByDoc.getOrPut(doc.identifier) { metadataFiles(doc.identifier) }

        // Strategy 1 (all items first): an exact / strongly-scored file that carries the requested
        // platform's extension. This is the strongest, platform-safe signal, so a real N64 .z64 in
        // any item beats a title-only archive guess from a Game Boy Color item of the same name.
        for (doc in docs) {
            val files = filesFor(doc)
            if (files.isEmpty()) continue
            matchSet(files, query)?.let { return@withContext downloadAll(doc.identifier, it) }
        }

        // Strategy 2: the item's *title* names exactly this game — take its main payload (how big
        // disc/Switch dumps live on IA, packaged as one archive per item). An item that only borrows
        // the name (a logo print, a soundtrack) fails itemNamesGame. pickPayload enforces platform.
        for (doc in docs) {
            if (doc.title == null || !RomMatcher.itemNamesGame(doc.title, query.title)) continue
            val files = filesFor(doc)
            if (files.isEmpty()) continue
            pickPayload(files, query.platform)?.let {
                return@withContext downloadAll(doc.identifier, ArchiveVolumes.setOf(it, files) { f -> f.name })
            }
        }
        Log.w(TAG, "No IA item confidently matched \"${query.title}\"")
        null
    }

    // Every usable file across the matching items, as pickable candidates — this is the fix for "IA
    // auto-grabbed a junk file": the user sees the actual files (with size + which item) and chooses,
    // or backs out. We only filter out sidecars and non-ROM/non-archive files (no auto-scoring here);
    // picking is the user's call.
    override suspend fun listCandidates(query: ResolveQuery): List<DownloadCandidate> = withContext(Dispatchers.IO) {
        val out = ArrayList<DownloadCandidate>()
        val platformExts = RomMatcher.extensionsFor(query.platform)

        fun addFrom(identifier: String, itemTitle: String?) {
            if (out.size >= MAX_CANDIDATES) return
            // A split set is one choice, named for the set, that downloads every volume.
            val files = metadataFiles(identifier).filterNot { isSidecar(it.name) }
            for ((setName, members) in files.groupBy { ArchiveVolumes.setDisplayName(it.name) }) {
                val ext = extensionOf(setName)
                if (ext !in platformExts && ext !in ARCHIVE_EXTENSIONS) continue
                val set = ArchiveVolumes.setOf(members.first(), members) { it.name }
                out.add(
                    DownloadCandidate(
                        sourceName = siteName,
                        label = setName,
                        region = null,
                        sizeBytes = setSize(set),
                        extra = itemTitle,
                        resolve = { downloadAll(identifier, set) },
                    ),
                )
            }
        }

        // Collections hold many unrelated games, and a search hit whose title doesn't name the game
        // may be one too, so from those only surface files whose name matches the request.
        fun addMatchingFrom(identifier: String, files: List<IaFile>) {
            for ((setName, members) in files.filterNot { isSidecar(it.name) }.groupBy { ArchiveVolumes.setDisplayName(it.name) }) {
                if (out.size >= MAX_CANDIDATES) break
                val ext = extensionOf(setName)
                if (ext !in platformExts && ext !in ARCHIVE_EXTENSIONS) continue
                val set = ArchiveVolumes.setOf(members.first(), members) { it.name }
                val matches = RomMatcher.bestMatch(
                    title = query.title,
                    platform = query.platform,
                    romFileName = query.romFileName,
                    preferredRegion = query.preferredRegion,
                    candidates = listOf(RomMatcher.Candidate(setName, setSize(set))),
                ) != null
                if (!matches) continue
                out.add(
                    DownloadCandidate(
                        sourceName = siteName,
                        label = setName,
                        region = null,
                        sizeBytes = setSize(set),
                        extra = identifier,
                        resolve = { downloadAll(identifier, set) },
                    ),
                )
            }
        }
        for ((identifier, files) in loadCollections(query.platform)) addMatchingFrom(identifier, files)

        // Switch dumps are catalogued by Title ID, so list those items too.
        query.titleId?.takeIf { it.isNotBlank() }?.let { tid ->
            val t = tid.lowercase()
            for (doc in fetchDocs(tid).take(4)) {
                if (t !in alnum(doc.identifier) && t !in alnum(doc.title ?: "")) continue
                addFrom(doc.identifier, doc.title)
            }
        }
        for (doc in search(query).take(8)) {
            if (out.size >= MAX_CANDIDATES) break
            if (doc.title != null && RomMatcher.itemNamesGame(doc.title, query.title)) {
                addFrom(doc.identifier, doc.title)
            } else {
                addMatchingFrom(doc.identifier, metadataFiles(doc.identifier))
            }
        }

        out.distinctBy { it.label }
            .sortedWith(
                compareBy<DownloadCandidate> { RomMatcher.regionRank(it.label) }
                    .thenByDescending { it.sizeBytes ?: 0L },
            )
            .take(MAX_CANDIDATES)
    }

    private const val MAX_CANDIDATES = 40

    // The Archive caps each connection, not each person: one file comes several times faster over a
    // few connections. Kept to a few, as the Archive asks of automated downloaders.
    private const val CONNECTIONS = 4

    // The best confident match among an item's files, with a split set matched by the name the set
    // goes by ("Game.part1.rar" → "Game.rar") and returned whole, in volume order.
    private fun matchSet(files: List<IaFile>, query: ResolveQuery): List<IaFile>? {
        val groups = files.filterNot { isSidecar(it.name) }.groupBy { ArchiveVolumes.setDisplayName(it.name) }
        val best = RomMatcher.bestMatch(
            title = query.title,
            platform = query.platform,
            romFileName = query.romFileName,
            preferredRegion = query.preferredRegion,
            candidates = groups.map { (name, members) -> RomMatcher.Candidate(name, setSize(members)) },
        )?.takeIf { isUsablePayload(it.filename, query.platform) } ?: return null
        val members = groups[best.filename] ?: return null
        return ArchiveVolumes.setOf(members.first(), members) { it.name }
    }

    private fun setSize(files: List<IaFile>): Long? {
        val sizes = files.map { it.size?.toLongOrNull() ?: return null }
        return sizes.sum()
    }

    // One file, or the first volume of a split set carrying the rest.
    private fun downloadAll(identifier: String, files: List<IaFile>): ResolvedDownload {
        val volumes = files.map { download(identifier, it.name, it.size?.toLongOrNull()) }
        return volumes.first().copy(moreVolumes = volumes.drop(1))
    }

    private fun download(identifier: String, filename: String, size: Long?): ResolvedDownload {
        val url = "https://archive.org/download/$identifier/${urlEncodePath(filename)}"
        Log.i(TAG, "Resolved -> $url")
        // A signed-in account's cookies go with every Archive download: they're what opens sign-in-only
        // copies, and they're harmless on open ones.
        val headers = SettingsStore.archive.value?.let { mapOf("Cookie" to it.cookieHeader) }.orEmpty()
        return ResolvedDownload(
            siteName = siteName,
            filename = filename,
            downloadUrl = url,
            sizeBytes = size,
            headers = headers,
            connections = CONNECTIONS,
        )
    }

    // Largest genuine payload in an item, ignoring IA's derived sidecar files (_meta.xml, torrents,
    // checksums, etc.). A file carrying this platform's own extension always wins — so a title-matched
    // item that turns out to be the wrong console's version (its files don't fit the platform) is
    // rejected, not downloaded. Only when no native-extension file exists do we fall back to a generic
    // archive wrapper (how disc / Switch / Wii U dumps ship), gated on plausible size.
    private fun pickPayload(files: List<IaFile>, platform: Platform): IaFile? {
        val platformExts = RomMatcher.extensionsFor(platform)
        val real = files.filterNot { isSidecar(it.name) }
        val native = real.filter { extensionOf(it.name) in platformExts }
        val pool = when {
            native.isNotEmpty() -> native
            else -> real.filter {
                extensionOf(it.name) in ARCHIVE_EXTENSIONS &&
                    RomMatcher.isPlausibleSize(it.size?.toLongOrNull(), platform)
            }
        }
        return pool
            // Prefer an English/USA copy, then fall back to the largest payload.
            .sortedWith(
                compareBy<IaFile> { RomMatcher.regionRank(it.name) }
                    .thenByDescending { it.size?.toLongOrNull() ?: 0L },
            )
            .firstOrNull()
    }

    // A file we can actually use: this platform's native ROM extension, or an archive the coordinator
    // can unwrap (tar/gz/zip/7z/rar). Switch archives are now fair game — the .7z/.rar extractors mean
    // an IA Switch dump packaged as one no longer has to be passed over for debrid.
    private fun isUsablePayload(filename: String, platform: Platform): Boolean {
        val ext = extensionOf(filename)
        if (ext in RomMatcher.extensionsFor(platform)) return true
        return ext in ARCHIVE_EXTENSIONS
    }

    private fun isSidecar(name: String): Boolean {
        val lower = name.lowercase()
        if (lower.endsWith("_meta.xml") || lower.endsWith("_files.xml") ||
            lower.endsWith("_meta.sqlite") || lower.endsWith("_reviews.xml") ||
            lower.endsWith("_archive.torrent")
        ) return true
        return extensionOf(name) in setOf("md5", "sha1", "xml", "sqlite", "torrent")
    }

    // Finds the IA item whose title/identifier carries the Switch Title ID and returns its main
    // payload (the dump, usually a .zip/.nsp). Title-ID match is unambiguous, so we trust the
    // archive and let ArchiveExtractor pull the .nsp out of it.
    private fun resolveByTitleId(titleId: String): ResolvedDownload? {
        val tid = titleId.lowercase()
        for (doc in fetchDocs(titleId).take(8)) {
            if (tid !in alnum(doc.identifier) && tid !in alnum(doc.title ?: "")) continue
            val files = metadataFiles(doc.identifier)
            val file = pickTitleIdPayload(files, tid) ?: continue
            Log.i(TAG, "Resolved Title ID $titleId -> ${doc.identifier}/${file.name}")
            return downloadAll(doc.identifier, ArchiveVolumes.setOf(file, files) { it.name })
        }
        return null
    }

    // Largest payload that carries the Title ID (so we get the right game, not a DLC/other title in
    // a shared item), falling back to the largest payload overall.
    private fun pickTitleIdPayload(files: List<IaFile>, tid: String): IaFile? {
        // A direct Switch / Switch 2 ROM, or an extractable archive wrapping one (tar/gz/zip/7z/rar).
        val switchExts = Platform.entries.filter { it.isSwitchFamily }.flatMap { RomMatcher.extensionsFor(it) }.toSet()
        val candidates = files.filter {
            !isSidecar(it.name) &&
                (extensionOf(it.name) in switchExts || extensionOf(it.name) in ARCHIVE_EXTENSIONS)
        }
        val withTid = candidates.filter { tid in alnum(it.name) }
        return withTid.ifEmpty { candidates }.maxByOrNull { it.size?.toLongOrNull() ?: 0L }
    }

    private fun alnum(s: String): String = s.lowercase().filter { it.isLetterOrDigit() }

    private fun search(query: ResolveQuery): List<IaSearchDoc> {
        val titleClause = "title:(${quote(query.title)})"
        val fileClause = query.romFileName?.let { "title:(${quote(baseName(it))})" }
        val q = buildString {
            append("mediatype:(software OR data) AND (")
            append(titleClause)
            if (fileClause != null && fileClause != titleClause) append(" OR ").append(fileClause)
            append(")")
        }
        return fetchDocs(q)
    }

    private fun fetchDocs(q: String, sort: String? = null, rows: Int = 25): List<IaSearchDoc> {
        val url = "https://archive.org/advancedsearch.php".toHttpUrl().newBuilder()
            .addQueryParameter("q", q)
            .addQueryParameter("fl[]", "identifier")
            .addQueryParameter("fl[]", "title")
            .addQueryParameter("rows", rows.toString())
            .addQueryParameter("output", "json")
            .apply { if (sort != null) addQueryParameter("sort[]", sort) }
            .build()
        val request = Request.Builder().url(url).header("Accept", "application/json").build()
        return runCatching {
            HttpClient.get().newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@runCatching emptyList()
                val body = response.body?.string() ?: return@runCatching emptyList()
                val docs = json.parseToJsonElement(body)
                    .jsonObject["response"]?.jsonObject?.get("docs")?.jsonArray
                    ?: return@runCatching emptyList()
                docs.mapNotNull { element ->
                    val obj = element.jsonObject
                    val id = obj["identifier"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                    val title = when (val t = obj["title"]) {
                        is JsonPrimitive -> t.contentOrNull
                        is JsonArray -> t.firstOrNull()?.jsonPrimitive?.contentOrNull
                        else -> null
                    }
                    IaSearchDoc(id, title)
                }
            }
        }.getOrElse {
            Log.w(TAG, "IA search failed for query \"$q\"", it)
            emptyList()
        }
    }

    // An item's files, or none when it can't be downloaded (it's for signed-in archive.org users
    // only and nobody is signed in, so the Archive would answer 401) or couldn't be read.
    private fun metadataFiles(identifier: String): List<IaFile> = fetchItem(identifier)?.usableFiles().orEmpty()

    private fun IaItem.usableFiles(): List<IaFile> = if (loginOnly && SettingsStore.archive.value == null) emptyList() else files

    // An item's files and whether it's login-only. Null when the Archive couldn't be reached.
    private fun fetchItem(identifier: String): IaItem? {
        val request = Request.Builder()
            .url("https://archive.org/metadata/$identifier")
            .header("Accept", "application/json")
            .build()
        return runCatching {
            HttpClient.get().newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@runCatching null
                val body = response.body?.string() ?: return@runCatching null
                val meta = json.decodeFromString<IaMetadata>(body)
                IaItem(meta.files, loginOnly = meta.metadata?.restricted() == true)
            }
        }.getOrElse {
            Log.w(TAG, "IA metadata fetch failed for $identifier", it)
            null
        }
    }

    private fun extensionOf(name: String): String =
        name.substringAfterLast('.', "").lowercase().trim()

    private fun quote(s: String): String = "\"${s.replace("\"", "")}\""

    private fun baseName(romFileName: String): String =
        romFileName.substringBeforeLast('.').replace(Regex("\\s*[\\(\\[][^\\)\\]]*[\\)\\]]"), "").trim()

    private fun urlEncodePath(s: String): String =
        java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}

private data class IaSearchDoc(val identifier: String, val title: String? = null)

@Serializable
private data class IaMetadata(val files: List<IaFile> = emptyList(), val metadata: IaItemMetadata? = null)

// "access-restricted-item": downloads need a signed-in archive.org account (401 otherwise).
@Serializable
private data class IaItemMetadata(
    @kotlinx.serialization.SerialName("access-restricted-item") val accessRestricted: kotlinx.serialization.json.JsonElement? = null,
) {
    fun restricted(): Boolean = (accessRestricted as? JsonPrimitive)?.contentOrNull?.equals("true", ignoreCase = true) == true
}

@Serializable
internal data class IaItem(val files: List<IaFile>, val loginOnly: Boolean = false)

@Serializable
internal data class IaFile(
    val name: String,
    val size: String? = null,
    val format: String? = null,
)
