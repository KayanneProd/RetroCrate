package com.kayanne.retrocrate.data.source.titledb

import android.content.Context
import android.util.JsonReader
import android.util.JsonToken
import android.util.Log
import com.kayanne.retrocrate.data.network.HttpClient
import com.kayanne.retrocrate.domain.model.Game
import com.kayanne.retrocrate.domain.model.Platform
import com.kayanne.retrocrate.domain.model.Source
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

// Live, auto-updating Switch and Switch 2 releases sourced from the public blawar/titledb database (the same
// database every Switch library tool uses). It's the authoritative list of what Switch games exist
// and their eShop art, and it updates as new games release — so when a new title comes out, it
// shows up here without anyone editing the app.
//
// The file is large (~86 MB), so we stream-parse it with android.util.JsonReader (constant memory,
// proper JSON), keep only recent, real games, and cache the small result. The download runs in the
// background at most once a week; the bundled Switch catalog is the always-available fallback.
object TitledbSource {

    private const val TAG = "Titledb"
    private const val URL = "https://raw.githubusercontent.com/blawar/titledb/master/US.en.json"
    // Versioned filename: bump the suffix to invalidate stale caches when the inclusion gate or the
    // cap changes (old file is simply ignored; a fresh refresh rebuilds with the new rules).
    // v2 = broad searchable catalog (publisher/description gate moved to New Arrivals only).
    // v3 = uncapped catalog (every English retail base title, not just the 8000 newest — the 8000 cap
    // dropped pre-~2022 games like Yoshi's Crafted World off the tail).
    // v4 = gates read titledb's own fields (languages, isDemo, shared program id) instead of word lists.
    private const val CACHE_FILE = "titledb_switch_v4.json"
    private const val REFRESH_INTERVAL_MS = 24L * 60 * 60 * 1000

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    // Outcome of a sync attempt, so the catalog can show the user whether the full Switch library is
    // present (UP_TO_DATE / UPDATED) or whether we're running on the bundled fallback (FAILED).
    enum class SyncOutcome { UP_TO_DATE, UPDATED, FAILED }

    fun hasCache(context: Context): Boolean = File(context.filesDir, CACHE_FILE).exists()

    // Stream-decode the cache: the full catalog is tens of MB, so reading it as one big String (then
    // decoding) risks OutOfMemory on a handheld — the write side hit exactly that. decodeFromStream
    // parses incrementally off the file, mirroring the JsonReader stream-parse of the source download.
    @OptIn(ExperimentalSerializationApi::class)
    fun loadCached(context: Context): List<Game> {
        val file = File(context.filesDir, CACHE_FILE)
        if (!file.exists()) return emptyList()
        return runCatching {
            file.inputStream().buffered().use { json.decodeFromStream<Cache>(it) }.games.map { it.toGame() }
        }.getOrElse {
            Log.w(TAG, "Failed to read titledb cache", it)
            emptyList()
        }
    }

    // Fetches the live Switch catalog if it's missing or stale. UP_TO_DATE = cache already current
    // (no network); UPDATED = cache rewritten (caller should reload the Switch catalog); FAILED = the
    // download/parse failed (caller keeps whatever cache it has, or the bundled fallback). `force`
    // bypasses the freshness gate for an explicit user-driven retry.
    @OptIn(ExperimentalSerializationApi::class)
    suspend fun sync(context: Context, force: Boolean = false): SyncOutcome = withContext(Dispatchers.IO) {
        val file = File(context.filesDir, CACHE_FILE)
        val fresh = file.exists() && (System.currentTimeMillis() - file.lastModified() < REFRESH_INTERVAL_MS)
        if (fresh && !force) return@withContext SyncOutcome.UP_TO_DATE

        val entries = runCatching { downloadAndParse() }.getOrElse {
            Log.w(TAG, "titledb sync failed", it)
            return@withContext SyncOutcome.FAILED
        }
        if (entries.isEmpty()) return@withContext SyncOutcome.FAILED

        // Drop announced-but-unreleased titles (titledb carries future release dates) — a game the
        // user can't download yet shouldn't lead "New Arrivals".
        val today = todayStamp()
        val newest = onePerProgram(entries.filter { (it.releaseDate ?: 0) <= today })
            .sortedByDescending { it.releaseDate ?: 0 }
            .distinctBy { it.name.lowercase().replace(Regex("[^a-z0-9]+"), "") }
        // Stream the JSON straight to the file. encodeToString builds the entire ~50 MB document as
        // one growing in-memory char array first, which OOMs on a handheld with 18k games — caught
        // on-device. encodeToStream writes incrementally with no giant intermediate String.
        runCatching {
            file.outputStream().buffered().use { out ->
                json.encodeToStream(Cache(games = newest), out)
            }
        }.onFailure {
            Log.w(TAG, "Failed to write titledb cache", it)
            runCatching { file.delete() }
            return@withContext SyncOutcome.FAILED
        }
        Log.i(TAG, "Refreshed titledb cache: ${newest.size} Switch games")
        SyncOutcome.UPDATED
    }

    private fun downloadAndParse(): List<Entry> {
        val client = HttpClient.get().newBuilder()
            .callTimeout(8, TimeUnit.MINUTES)
            .readTimeout(2, TimeUnit.MINUTES)
            .build()
        val request = Request.Builder().url(URL).header("Accept", "application/json").build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("HTTP ${response.code} fetching titledb")
            val body = response.body ?: error("empty titledb body")
            return JsonReader(body.charStream().buffered()).use { reader -> parse(reader) }
        }
    }

    // titledb is one big object keyed by nsuId; each value is a game record.
    private fun parse(reader: JsonReader): List<Entry> {
        val out = ArrayList<Entry>(4096)
        reader.beginObject()
        while (reader.hasNext()) {
            reader.nextName() // nsuId key (discarded)
            val entry = readEntry(reader)
            if (entry != null && entry.isCatalogGame()) out.add(entry)
        }
        reader.endObject()
        Log.i(TAG, "Parsed ${out.size} candidate Switch games from titledb")
        return out
    }

    // Several eShop listings can sell the same program: a "Nintendo Switch 2 Edition", a bundle, a
    // deluxe pack. They share the base game's program id, so keep one listing per id: the first one
    // released, which is the game itself; on a tie, the shortest name (the bundle adds words).
    internal fun <T> onePerProgram(entries: List<T>, id: (T) -> String, date: (T) -> Int?, name: (T) -> String): List<T> =
        entries.groupBy { id(it).uppercase() }.values.map { listings ->
            listings.minWith(compareBy<T> { date(it) ?: Int.MAX_VALUE }.thenBy { name(it).length })
        }

    private fun onePerProgram(entries: List<Entry>): List<Entry> =
        onePerProgram(entries, { it.id }, { it.releaseDate }, { it.name })

    private fun readEntry(reader: JsonReader): Entry? {
        if (reader.peek() == JsonToken.NULL) {
            reader.nextNull()
            return null
        }
        var id: String? = null
        var name: String? = null
        var icon: String? = null
        var publisher: String? = null
        var description: String? = null
        var releaseDate: Int? = null
        var players: Int? = null
        var demo = false
        val languages = ArrayList<String>()
        val genres = ArrayList<String>()
        val screenshots = ArrayList<String>()

        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "id" -> id = reader.nextStringOrNull()
                "name" -> name = reader.nextStringOrNull()
                "iconUrl" -> icon = reader.nextStringOrNull()
                "publisher" -> publisher = reader.nextStringOrNull()
                "description" -> description = reader.nextStringOrNull()
                // titledb stores the date as YYYYMMDD; keep the whole thing so newest sorts first.
                "releaseDate" -> releaseDate = reader.nextStringOrNull()?.filter { it.isDigit() }?.take(8)?.toIntOrNull()
                "numberOfPlayers" -> players = reader.nextIntOrNull()
                "category" -> genres.addAll(reader.readStringArray())
                "screenshots" -> screenshots.addAll(reader.readStringArray())
                "languages" -> languages.addAll(reader.readStringArray())
                "isDemo" -> demo = if (reader.peek() == JsonToken.BOOLEAN) reader.nextBoolean() else { reader.skipValue(); false }
                else -> reader.skipValue()
            }
        }
        reader.endObject()

        if (id == null || name == null || demo) return null
        return Entry(
            id, cleanName(name), icon, publisher, description, releaseDate, players, genres, screenshots,
            languages.map { it.lowercase() }.distinct(),
        )
    }

    private fun JsonReader.readStringArray(): List<String> {
        if (peek() == JsonToken.NULL) { nextNull(); return emptyList() }
        val items = ArrayList<String>()
        beginArray()
        while (hasNext()) nextStringOrNull()?.let { items.add(it) }
        endArray()
        return items
    }

    private fun JsonReader.nextStringOrNull(): String? =
        if (peek() == JsonToken.NULL) { nextNull(); null } else nextString()

    private fun JsonReader.nextIntOrNull(): Int? =
        if (peek() == JsonToken.NULL) { nextNull(); null } else nextInt()

    private fun cleanName(raw: String): String {
        val cleaned = raw.replace("™", "").replace("®", "")
            // titledb prefixes per-language SKUs with "(English) " / "(French) " etc. Strip a leading
            // parenthetical so language variants collapse to one base name and match the rest of
            // the catalog.
            .replace(Regex("^\\s*\\([^)]*\\)\\s*"), "")
            .trim()
        return cleaned.ifBlank { raw.replace("™", "").replace("®", "").trim() }
    }

    private fun todayStamp(): Int {
        val c = java.util.Calendar.getInstance()
        return c.get(java.util.Calendar.YEAR) * 10000 +
            (c.get(java.util.Calendar.MONTH) + 1) * 100 +
            c.get(java.util.Calendar.DAY_OF_MONTH)
    }

    @Serializable
    private data class Cache(val games: List<Entry>)

    @Serializable
    private data class Entry(
        val id: String,
        val name: String,
        val icon: String? = null,
        val publisher: String? = null,
        val description: String? = null,
        val releaseDate: Int? = null,
        val players: Int? = null,
        val genres: List<String> = emptyList(),
        val screenshots: List<String> = emptyList(),
        val languages: List<String> = emptyList(),
    ) {
        // A Switch game worth putting in the searchable catalog: a base program (application ids end
        // in 000; updates and DLC don't) with eShop art and a release date, playable in English by
        // titledb's own language list (per-language SKUs like the French-only "Rouge Feu" are not).
        // Deliberately broad so indies and older games are findable; Home's quality cuts live in
        // CatalogQuality and are worked out from data, not lists.
        fun isCatalogGame(): Boolean =
            id.endsWith("000", ignoreCase = true) &&
                !icon.isNullOrBlank() &&
                releaseDate != null &&
                isPlayableInEnglish(languages)

        fun toGame(): Game = Game(
            id = "${gameIdPrefix(platformOfProgram(id))}:${name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')}",
            title = name,
            platform = platformOfProgram(id),
            titleId = id,
            releaseYear = releaseDate?.div(10000),
            releaseDate = releaseDate,
            publisher = publisher,
            genres = genres,
            description = description,
            boxArtUrl = icon,
            heroArtUrl = icon,
            screenshots = screenshots,
            sources = listOf(
                Source(
                    id = "switch-rom:$name",
                    siteName = "Internet Archive",
                    region = "World",
                    sizeBytes = null,
                    resolveUrl = "$name (World).nsp",
                ),
            ),
        )
    }
}

// Which console a program id belongs to, read from the id itself: Switch programs are numbered
// 01xxxxxxxxxxxxxx and Switch 2 programs 04xxxxxxxxxxxxxx. titledb lists both in one file.
internal fun platformOfProgram(id: String): Platform =
    if (id.startsWith("04")) Platform.SWITCH_2 else Platform.SWITCH

// Switch games keep the ids they've always had, so history and library matches survive.
private fun gameIdPrefix(platform: Platform): String =
    if (platform == Platform.SWITCH) "switch" else platform.name.lowercase()

// titledb lists the languages a game supports; an empty list means titledb doesn't know, so keep it.
internal fun isPlayableInEnglish(languages: List<String>): Boolean =
    languages.isEmpty() || languages.any { it.equals("en", ignoreCase = true) }
