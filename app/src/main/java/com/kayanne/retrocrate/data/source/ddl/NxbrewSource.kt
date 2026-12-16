package com.kayanne.retrocrate.data.source.ddl

import android.util.Log
import com.kayanne.retrocrate.data.network.HttpClient
import com.kayanne.retrocrate.data.source.DownloadCandidate
import com.kayanne.retrocrate.data.source.ResolveQuery
import com.kayanne.retrocrate.data.source.ResolvedDownload
import com.kayanne.retrocrate.data.source.RomMatcher
import com.kayanne.retrocrate.data.source.RomSource
import com.kayanne.retrocrate.domain.model.Platform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.parser.Parser
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException

// NXBrew — a Switch and Switch 2 DDL index. Its per-game pages list host-labelled download links (Base / Update /
// DLC), but each href is an ouo.io ad-shortener, not a direct file-host URL (and debrid unlocks hosts,
// not shorteners). So NXBrew is offered through the **source picker** (and as a row in Auto's list
// of sources) and drives its own two-step flow: [searchGames] returns the matching game pages (the picker disambiguates
// when there's more than one — base vs. sequel vs. edition), then [loadFiles] returns that page's
// section-tagged links. Picking a link opens it in a WebView for one human ad-tap; the app captures the
// file-host link it redirects to and unlocks it via debrid. A human clears the gate, not a bot — the
// no-phone-home rule holds.
//
// Selectors here key on stable signals (the `ouo.io` href, the host keyword in the link text, the
// `/<slug>/` game-page shape) rather than brittle CSS classes — but the live site still drifts, so
// failures log loudly for on-device hardening (the way the Vimm's parser was fixed). Switch and Switch 2 only.
/** NXBrew didn't answer (it can take a minute a page), so whether it has the game is unknown. */
class NxbrewUnreachable : IOException("NXBrew didn't answer")

object NxbrewSource : RomSource {

    private const val TAG = "Nxbrew"
    private const val BASE = "https://nxbrew.net"

    override val siteName = "NXBrew (DDL)"

    private const val MAX_GAME_RESULTS = 8

    // NXBrew can take 20-30 s before it sends a page. The shared client gives up on a silent server
    // after 30 s, which turned a slow answer into "nothing found"; this one waits it out.
    private val client by lazy {
        HttpClient.get().newBuilder()
            .readTimeout(75, TimeUnit.SECONDS)
            .callTimeout(100, TimeUnit.SECONDS)
            .build()
    }

    // Answers are kept for a while and a request already on its way is shared, so the prefetch, a
    // tap on NXBrew and Auto's list never each wait on the same slow page. Only real answers are
    // kept: a failed or empty one is asked again next time.
    private const val KEEP_MS = 6L * 60 * 60 * 1000
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val searches = ConcurrentHashMap<String, Remembered<List<NxbrewGame>>>()
    private val pages = ConcurrentHashMap<String, Remembered<List<NxbrewFile>>>()

    private class Remembered<T>(val job: Deferred<T>, val at: Long = System.currentTimeMillis())

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun <T : List<*>> remembered(
        store: ConcurrentHashMap<String, Remembered<T>>,
        key: String,
        fetch: suspend () -> T,
    ): T {
        val now = System.currentTimeMillis()
        val entry = store.compute(key) { _, old ->
            val stale = old == null || now - old.at > KEEP_MS ||
                (old.job.isCompleted && runCatching { old.job.getCompleted().isEmpty() }.getOrDefault(true))
            if (stale) Remembered(scope.async { fetch() }) else old
        }!!
        return entry.job.await()
    }

    // Needs the WebView ad-tap, which the headless Auto chain can't do — picker only.
    override suspend fun resolve(query: ResolveQuery): ResolvedDownload? = null

    // Kept for the generic source-picker contract, but the detail flow drives NXBrew through
    // [searchGames] + [loadFiles] instead so it can disambiguate the game and split Base/Update/DLC.
    override suspend fun listCandidates(query: ResolveQuery): List<DownloadCandidate> = emptyList()

    // NXBrew search → every plausible game page, confident (real title match) ones first. Returning
    // several lets the UI disambiguate: "Kill It With Fire" and "Kill It With Fire 2" both surface, so
    // the user picks the one they mean instead of the resolver guessing (and guessing the sequel).
    // Results for the other Switch (a "Switch 2" page when this is a Switch game, or the reverse) are
    // kept but never confident and listed last, so the right console's page is the one picked.
    suspend fun searchGames(title: String, platform: Platform = Platform.SWITCH): List<NxbrewGame> =
        remembered(searches, "$platform|$title") { findGames(title, platform) }

    // The published list first: it answers at once. NXBrew itself is asked only when the list has no
    // clear match (a page newer than the list, or no list downloaded yet). Throws [NxbrewUnreachable]
    // when NXBrew didn't answer and the list had nothing, so "couldn't ask" never reads as "not there".
    private suspend fun findGames(title: String, platform: Platform): List<NxbrewGame> = withContext(Dispatchers.IO) {
        val listed = NxbrewIndex.entries.map { it.url to it.title }.filter { coverage(it.second, title) >= 0.5 }
        val fromList = rank(listed, title, platform)
        if (fromList.any { it.confident }) {
            Log.i(TAG, "NXBrew list has \"$title\": ${fromList.size} candidate(s)")
            return@withContext fromList
        }
        val asked = askNxbrew(title)
        if (asked == null) {
            if (fromList.isNotEmpty()) return@withContext fromList
            throw NxbrewUnreachable()
        }
        rank((listed + asked).distinctBy { it.first }, title, platform)
    }

    // NXBrew's search: its WordPress API (seconds) before its search page (up to a minute). Null when
    // neither answered.
    private fun askNxbrew(title: String): List<Pair<String, String>>? {
        val api = "$BASE/wp-json/wp/v2/posts".toHttpUrl().newBuilder()
            .addQueryParameter("search", searchTerm(title))
            .addQueryParameter("per_page", "20")
            .addQueryParameter("_fields", "link,title")
            .build().toString()
        fetchJson(api)?.let { body ->
            runCatching { parsePosts(body) }.getOrNull()?.let { posts ->
                Log.i(TAG, "NXBrew API search \"$title\": ${posts.size} result(s)")
                return posts
            }
        }
        val url = "$BASE/".toHttpUrl().newBuilder().addQueryParameter("s", searchTerm(title)).build().toString()
        val doc = fetchDoc(url) ?: return null
        // Select all anchors and filter in code (a Jsoup [href^=…] selector on a URL with `://` is a
        // parse-edge case); keep only same-host game-page links.
        val results = doc.select("a[href]")
            .mapNotNull { a ->
                val href = a.absUrl("href").substringBefore('#').substringBefore('?')
                val text = a.text().trim()
                if (text.isBlank() || !href.startsWith(BASE) || !isGamePagePath(href)) null else href to text
            }
            // A search result links its game page from several anchors — a thumbnail (no text) and a
            // comment-count "0" (the `#respond` link, which collapses onto the game href once the
            // fragment is stripped) both precede the title link. Keep the richest text per href so we
            // match against the actual title, not the "0" comment link that happens to come first.
            .groupBy({ it.first }, { it.second })
            .map { (href, texts) -> href to texts.maxByOrNull { it.length }.orEmpty() }
        Log.i(TAG, "NXBrew search page \"$title\": ${results.size} game-page candidate(s)")
        return results
    }

    // WordPress posts ([{link, title: {rendered}}]) as (page address, title).
    internal fun parsePosts(body: String): List<Pair<String, String>> =
        Json.parseToJsonElement(body).jsonArray.mapNotNull { post ->
            val obj = post.jsonObject
            val link = obj["link"]?.jsonPrimitive?.contentOrNull?.substringBefore('#')?.substringBefore('?') ?: return@mapNotNull null
            val title = obj["title"]?.jsonObject?.get("rendered")?.jsonPrimitive?.contentOrNull
                ?.let { Parser.unescapeEntities(it, false).trim() }
            if (title.isNullOrBlank() || !link.startsWith(BASE) || !isGamePagePath(link)) null else link to title
        }

    // Search hits → the game pages worth offering, the right console's real title matches first.
    internal fun rank(results: List<Pair<String, String>>, title: String, platform: Platform): List<NxbrewGame> {
        val games = results
            .map { (href, resultTitle) ->
                Triple(href, resultTitle, coverage(resultTitle, title))
            }
            // Drop clearly-unrelated results, but keep partial matches so the user can still pick if our
            // strict matcher missed the real title (the disambiguation fallback the user asked for).
            .filter { it.third >= 0.5 }
            .sortedWith(
                compareByDescending<Triple<String, String, Double>> { consoleOf(it.second) == platform && titleCovered(it.second, title) }
                    .thenByDescending { consoleOf(it.second) == platform }
                    .thenByDescending { it.third },
            )
            .take(MAX_GAME_RESULTS)
            .map { (href, resultTitle, _) ->
                NxbrewGame(
                    title = resultTitle,
                    pageUrl = href,
                    confident = consoleOf(resultTitle) == platform && titleCovered(resultTitle, title),
                )
            }
        if (games.none { it.confident } && games.isNotEmpty()) {
            Log.w(TAG, "No confident title match for \"$title\" among: ${games.take(6).joinToString { "\"${it.title}\"" }}")
        }
        return games
    }

    // Which Switch a page is for. NXBrew titles name the console without the maker ("… Switch 2 NUP"),
    // so the maker is put back before asking RomMatcher, which tells consoles apart by their names.
    internal fun consoleOf(resultTitle: String): Platform {
        val named = resultTitle.replace(Regex("(?i)(?<!nintendo )\\bswitch\\b"), "Nintendo Switch")
        return if (RomMatcher.titleNamesPlatform(named, Platform.SWITCH_2)) Platform.SWITCH_2 else Platform.SWITCH
    }

    // NXBrew's WordPress search chokes on punctuation: searching the titledb title verbatim —
    // "Kill It With Fire! 2" — returns nothing (the "!" breaks it), while "Kill It With Fire 2" finds
    // the game. Reduce the query to letters/digits/spaces (keeping accented letters, so "Pokémon"
    // survives) so the search actually matches. Matching against the raw title still happens later.
    internal fun searchTerm(title: String): String =
        title.replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim().ifBlank { title }

    // A game page's download links: every Base / Update / DLC variant, per host, USA region preferred.
    suspend fun loadFiles(pageUrl: String): List<NxbrewFile> = remembered(pages, pageUrl) { fetchFiles(pageUrl) }

    /**
     * Fetches this game's NXBrew results and, when one page clearly is the game, its files, so the
     * picker opens on them at once. Started when a Switch game's page opens: NXBrew can take tens
     * of seconds a page, and that wait then passes while the player reads.
     */
    suspend fun prefetch(title: String, platform: Platform) {
        val games = searchGames(title, platform)
        val confident = games.filter { it.confident }
        if (confident.size == 1) loadFiles(confident.first().pageUrl)
    }

    // The page's post body from NXBrew's WordPress API (seconds), else the page itself (up to a
    // minute). Throws [NxbrewUnreachable] when neither answered.
    private suspend fun fetchFiles(pageUrl: String): List<NxbrewFile> = withContext(Dispatchers.IO) {
        HosterLinks.ensureLoaded()
        val doc = postBody(pageUrl) ?: fetchDoc(pageUrl) ?: throw NxbrewUnreachable()
        val files = parseFiles(doc)
        if (files.isEmpty()) Log.w(TAG, "NXBrew page $pageUrl had no recognizable host links")
        else Log.i(TAG, "NXBrew page $pageUrl: ${files.size} link(s) across ${files.map { it.variantLabel }.distinct().size} variant(s); regions=${files.mapNotNull { it.region }.distinct()}")
        files
    }

    private fun postBody(pageUrl: String): Document? {
        val slug = pageUrl.removePrefix(BASE).trim('/').takeIf { it.isNotBlank() && '/' !in it } ?: return null
        val api = "$BASE/wp-json/wp/v2/posts".toHttpUrl().newBuilder()
            .addQueryParameter("slug", slug)
            .addQueryParameter("_fields", "content")
            .build().toString()
        val body = fetchJson(api) ?: return null
        return runCatching { postDocument(body, pageUrl) }.getOrNull()
    }

    // [{content: {rendered}}] → the post body as a document parseFiles reads, or null if there's none.
    internal fun postDocument(body: String, pageUrl: String): Document? {
        val html = Json.parseToJsonElement(body).jsonArray.firstOrNull()
            ?.jsonObject?.get("content")?.jsonObject?.get("rendered")?.jsonPrimitive?.contentOrNull
            ?.takeIf { it.isNotBlank() } ?: return null
        return Jsoup.parse("<article>$html</article>", pageUrl)
    }

    // NXBrew's download area is a flat run of <p>s: region headers ("Region USA [titleid]"), variant
    // headers ("Base Game NSP (443 MB)", "Update v1.0.2 (v131072)", "DLC Pack (5 DLCs)"), and link rows.
    // A link row is either one host per <p> (host in a <strong>, anchor text "Download") or several
    // comma-separated hosts in one <p> (host = anchor text). So we walk the <p>s in document order,
    // tracking the current region + variant, and emit a file per (region, variant, host). Tracking the
    // full variant label is what keeps three different update versions from collapsing into one.
    internal fun parseFiles(doc: Document): List<NxbrewFile> {
        var region: String? = null
        var section: NxbrewSection? = null
        var variantLabel: String? = null
        var variantIndex = 0
        val seen = LinkedHashSet<String>() // "region|variantLabel|host" — one link per host per variant
        val parts = HashMap<String, MutableList<Pair<Int, String>>>() // same key → (part number, link)
        val out = ArrayList<IndexedFile>()

        // Scope to the post body so a sidebar / related-post / comment link can't be mis-attributed to
        // the current section.
        val content = doc.selectFirst("article") ?: doc.body() ?: doc
        for (p in content.select("p, h2, h3, h4")) {
            val anchors = p.select("a[href*=ouo.io]")
            if (anchors.isEmpty()) {
                // A header row: a region header (can precede a Base header) or a variant header.
                val text = p.ownText().ifBlank { p.text() }.trim()
                val r = regionFrom(text)
                if (r != null) {
                    region = r
                } else {
                    sectionOf(text)?.let { sec ->
                        section = sec
                        variantLabel = text
                        variantIndex++
                    }
                }
                continue
            }
            val sec = section ?: continue
            val label = variantLabel ?: continue
            val strongHost = HosterLinks.hostLabel(p.selectFirst("strong")?.text().orEmpty())
            for (a in anchors) {
                val ouo = a.absUrl("href").ifBlank { a.attr("href") }
                if (ouo.isBlank()) continue
                // A big game is split into volumes: "1Fichier [Part1], [Part2], [Part3]". Every part
                // of one host is one download; the row the user sees is the same as for a small game.
                val part = partNumber(a.text())
                val host = (if (part == null) HosterLinks.hostLabel(a.text()) else null) ?: strongHost ?: continue
                val key = "$region|$label|$host"
                if (part != null) {
                    val existing = parts[key]
                    if (existing != null) {
                        existing += part to ouo
                        continue
                    }
                    parts[key] = mutableListOf(part to ouo)
                }
                if (!seen.add(key)) continue
                out.add(IndexedFile(variantIndex, NxbrewFile(sec, label, region, host, listOf(ouo)), key))
            }
        }

        // Put each split download's parts in order (the page lists them in order, but numbers win).
        val joined = out.map { indexed ->
            val list = parts[indexed.key] ?: return@map indexed
            indexed.copy(file = indexed.file.copy(ouoUrls = list.sortedBy { it.first }.map { it.second }.distinct()))
        }

        // "Always go for USA": if any USA variant exists, keep only USA; otherwise keep every region.
        val usable = if (joined.any { it.file.region == "USA" }) joined.filter { it.file.region == "USA" } else joined
        return usable
            .sortedWith(
                compareBy<IndexedFile> { it.file.section.ordinal }
                    .thenBy { it.variantIndex }
                    .thenByDescending { HosterLinks.supportCount(it.file.host) }
                    .thenBy { it.file.host },
            )
            .map { it.file }
    }

    private data class IndexedFile(val variantIndex: Int, val file: NxbrewFile, val key: String)

    // "Part1", "Part 2", "part3" → its number; anything else → null.
    internal fun partNumber(text: String): Int? =
        Regex("(?i)^\\s*part\\s*(\\d+)\\s*$").find(text)?.groupValues?.get(1)?.toIntOrNull()

    // The region a header names ("Region USA [0100…]" → "USA"), or null if it isn't a region header.
    private fun regionFrom(text: String): String? {
        val t = text.lowercase()
        if ("region" !in t) return null
        return when {
            "usa" in t || "america" in t || "ntsc-u" in t -> "USA"
            "europe" in t || "eur" in t || "pal" in t -> "Europe"
            "japan" in t || "jpn" in t -> "Japan"
            "asia" in t -> "Asia"
            "world" in t -> "World"
            "korea" in t -> "Korea"
            else -> "Other"
        }
    }

    // The section a variant header names, or null if the text isn't a variant header. Length-capped so a
    // prose paragraph mentioning "update"/"dlc" isn't mistaken for one. DLC before Update ("DLC Update"
    // is DLC); a header with none of these but starting "Base Game" is the base release.
    private fun sectionOf(text: String): NxbrewSection? {
        val t = text.trim().lowercase()
        if (t.isBlank() || t.length > 64) return null
        return when {
            "dlc" in t -> NxbrewSection.DLC
            "update" in t -> NxbrewSection.UPDATE
            "base game" in t || t == "base" -> NxbrewSection.BASE
            else -> null
        }
    }

    // Game pages are a single top-level hyphenated slug (`/cuphead-switch-nsp-eshop/`); WordPress
    // structural paths (categories, tags, pagination) are excluded.
    private fun isGamePagePath(url: String): Boolean {
        val path = url.removePrefix(BASE).trim('/')
        if (path.isBlank() || '/' in path) return false
        if (path in NON_GAME_SEGMENTS) return false
        return '-' in path
    }

    private val NON_GAME_SEGMENTS = setOf(
        "switch-games", "category", "tag", "page", "author", "feed", "comments",
        "about", "contact", "privacy-policy", "dmca", "wp-login.php",
    )

    // A result title matches only when the query's words are covered AND the sequel signatures agree.
    // The coverage test alone let "Kill It With Fire" match "Kill It With Fire 2" — the tokenizer drops
    // the lone "2", so every word of the base title is present in the sequel's. Comparing the numeric /
    // roman-numeral markers (which the tokenizer discards) rejects that: {} vs {2} disagree.
    internal fun titleCovered(resultTitle: String, queryTitle: String): Boolean {
        if (coverage(resultTitle, queryTitle) < 0.85) return false
        return sequelMarkers(queryTitle) == sequelMarkers(resultTitle)
    }

    // Fraction of the query's words present in the result title (ignoring format noise), used both to
    // gate confident matches and to rank the disambiguation list.
    private fun coverage(resultTitle: String, queryTitle: String): Double {
        val q = tokenize(stripNoise(queryTitle))
        if (q.isEmpty()) return 0.0
        val r = tokenize(resultTitle)
        return q.count { it in r }.toDouble() / q.size
    }

    private fun stripNoise(s: String): String = s.replace(Regex("\\([^)]*\\)"), " ")

    private fun tokenize(s: String): Set<String> =
        s.lowercase().split(Regex("[^a-z0-9]+")).filter { it.length >= 2 }.toSet()

    // The set of sequel numbers a title carries (a bare title implies none). Arabic 1..99 and a
    // conservative set of unambiguous roman numerals — deliberately excludes solo "v"/"x" (version
    // markers / the letter X in names). Used to keep a base game apart from its numbered sequels.
    //
    // Only the part of the title *before* the first format/section word ("Switch", "NSP", "Update",
    // "+", …) is scanned: a sequel number sits in the name ("Kill It With Fire 2 Switch NSP"), whereas
    // a version like "…Switch NSP + Update v1.0.1" comes after — counting its digits would wrongly
    // flag a base game as a mismatch.
    private fun sequelMarkers(title: String): Set<Int> {
        val core = MARKER_CUT.split(stripNoise(title)).firstOrNull().orEmpty()
        return core.lowercase()
            .split(Regex("[^a-z0-9]+"))
            .mapNotNull { token -> token.toIntOrNull()?.takeIf { it in 1..99 } ?: ROMAN_NUMERALS[token] }
            .toSet()
    }

    private val MARKER_CUT = Regex(
        "\\b(switch|nsp|nsz|xci|xcz|eshop|update|dlc|repack|rom)\\b|\\+",
        RegexOption.IGNORE_CASE,
    )

    private val ROMAN_NUMERALS = mapOf(
        "ii" to 2, "iii" to 3, "iv" to 4, "vi" to 6, "vii" to 7, "viii" to 8,
        "ix" to 9, "xi" to 11, "xii" to 12, "xiii" to 13,
    )

    private fun fetchJson(url: String): String? = runCatching {
        val request = Request.Builder().url(url).header("Accept", "application/json").build()
        client.newCall(request).execute().use { resp ->
            val body = resp.body?.string()
            if (!resp.isSuccessful || body == null) {
                Log.w(TAG, "fetch $url -> HTTP ${resp.code}")
                null
            } else body
        }
    }.getOrElse {
        Log.w(TAG, "fetch failed: $url", it)
        null
    }

    private fun fetchDoc(url: String): Document? = runCatching {
        val request = Request.Builder().url(url).header("Accept", "text/html").build()
        client.newCall(request).execute().use { resp ->
            val body = resp.body?.string()
            if (!resp.isSuccessful || body == null) {
                Log.w(TAG, "fetch $url -> HTTP ${resp.code} (${resp.header("Server")}), ${body?.length ?: 0} chars")
                return@runCatching null
            }
            Log.i(TAG, "fetch $url -> HTTP ${resp.code}, ${body.length} chars")
            Jsoup.parse(body, url)
        }
    }.getOrElse {
        Log.w(TAG, "fetch failed: $url", it)
        null
    }
}
