package com.kayanne.retrocrate.data.source.ddl

import android.content.Context
import android.util.Log
import com.kayanne.retrocrate.data.network.HttpClient
import com.kayanne.retrocrate.data.persistence.DebridSettings
import com.kayanne.retrocrate.data.persistence.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.io.File

// File hosts a debrid service can turn into a direct link, as the services themselves publish them:
// Real-Debrid's public host list and Premiumize's public services list. When a service adds or drops
// a host, the app follows the next day; nothing here names a host.
//
// The WebView ad-gate flow watches for a navigation to one of these and captures that URL; NXBrew
// rows are kept only when their label names one.
object HosterLinks {

    private const val TAG = "Hosters"
    private const val REAL_DEBRID = "Real-Debrid"
    private const val PREMIUMIZE = "Premiumize"
    private const val REAL_DEBRID_URL = "https://api.real-debrid.com/rest/1.0/hosts/domains"
    private const val PREMIUMIZE_URL = "https://www.premiumize.me/api/services/list"
    private const val CACHE_FILE = "hoster_domains.json"
    private const val REFRESH_MS = 24L * 60 * 60 * 1000

    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()

    // Service name -> the domains it unlocks.
    @Serializable
    internal data class Directory(val services: Map<String, List<String>> = emptyMap())

    @Volatile private var directory = Directory()

    /** Loads the saved lists, then fetches fresh ones when they're a day old (or missing). */
    suspend fun refresh(context: Context?) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val file = context?.let { File(it.filesDir, CACHE_FILE) }
            if (directory.services.isEmpty() && file?.exists() == true) {
                runCatching { directory = json.decodeFromString<Directory>(file.readText()) }
                    .onFailure { Log.w(TAG, "Saved host list unreadable", it) }
            }
            val fresh = file?.exists() == true && System.currentTimeMillis() - file.lastModified() < REFRESH_MS
            if (fresh && directory.services.isNotEmpty()) return@withLock

            val fetched = buildMap {
                fetchRealDebrid()?.let { put(REAL_DEBRID, it) }
                fetchPremiumize()?.let { put(PREMIUMIZE, it) }
            }
            if (fetched.isEmpty()) return@withLock // offline: keep what we had
            directory = Directory(directory.services + fetched)
            file?.let { f -> runCatching { f.writeText(json.encodeToString(Directory.serializer(), directory)) } }
            Log.i(TAG, "Host lists: ${fetched.mapValues { it.value.size }}")
        }
    }

    /** Makes sure there's a host list before a page's links are read (first launch, offline start). */
    suspend fun ensureLoaded() {
        if (directory.services.isEmpty()) refresh(null)
    }

    internal fun useForTest(services: Map<String, List<String>>) {
        directory = Directory(services)
    }

    // The services whose hosts count: the ones the user has set up, or all of them when none is
    // (so the list still shows what a debrid account would unlock).
    // Memoized per (host lists, settings): the WebView asks on every resource it loads.
    @Volatile private var memo: Triple<Directory, DebridSettings, Map<String, Int>>? = null

    private fun activeDomains(settings: DebridSettings = SettingsStore.debrid.value): Map<String, Int> {
        val dir = directory
        memo?.let { (d, s, m) -> if (d === dir && s == settings) return m }
        return computeActive(dir, settings).also { memo = Triple(dir, settings, it) }
    }

    private fun computeActive(directory: Directory, settings: DebridSettings): Map<String, Int> {
        val configured = buildSet {
            if (!settings.realDebridApiKey.isNullOrBlank()) add(REAL_DEBRID)
            if (!settings.premiumizeApiKey.isNullOrBlank()) add(PREMIUMIZE)
        }
        val services = directory.services.filterKeys { configured.isEmpty() || it in configured }
            .ifEmpty { directory.services }
        val support = HashMap<String, Int>()
        for (domains in services.values) for (d in domains.toSet()) support[d] = (support[d] ?: 0) + 1
        return support
    }

    // True once the WebView has left the ad-shortener and landed on a file host a debrid service
    // unlocks — the signal to capture the URL and hand it to debrid.
    fun isHosterUrl(url: String): Boolean {
        val host = url.toHttpUrlOrNull()?.host?.lowercase() ?: return false
        return activeDomains().keys.any { host == it || host.endsWith(".$it") }
    }

    // The site's own label for a link ("1Fichier", "MEGA") when it names a host a debrid service
    // unlocks; null for gateways and hosts no service can open, so those rows are left out.
    fun hostLabel(text: String): String? {
        val label = text.trim()
        return label.takeIf { it.isNotEmpty() && domainFor(it) != null }
    }

    // How many of the user's services unlock this host: more is a safer bet, so it sorts first.
    fun supportCount(label: String): Int = domainFor(label)?.let { activeDomains()[it] } ?: 0

    // The host domain a label names. A label names a domain when one of its words, or all of it run
    // together, is the domain's name ("MEGA" -> mega.nz, "Pixel Drain" -> pixeldrain.com). The longest
    // name wins, so a short generic one can't steal a match from the real host.
    internal fun domainFor(label: String): String? {
        val words = label.lowercase().split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return null
        val joined = words.joinToString("")
        return activeDomains().keys.asSequence()
            .flatMap { domain -> namesOf(domain).map { name -> name to domain } }
            .filter { (name, _) -> name == joined || name in words }
            .maxByOrNull { (name, _) -> name.length }
            ?.second
    }

    // "drive.google.com" -> ["drive", "google"]: the labels before the TLD, punctuation dropped,
    // skipping two-letter labels like the "co" of "example.co.uk".
    private fun namesOf(domain: String): List<String> =
        domain.lowercase().split('.').dropLast(1)
            .map { it.replace(Regex("[^a-z0-9]"), "") }
            .filter { it.length > 2 }

    private fun fetchRealDebrid(): List<String>? = fetch(REAL_DEBRID_URL) { body ->
        (json.parseToJsonElement(body) as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }
    }

    // Premiumize lists hosts it can fetch directly and hosts it caches; either unlocks a link.
    private fun fetchPremiumize(): List<String>? = fetch(PREMIUMIZE_URL) { body ->
        val obj = json.parseToJsonElement(body) as? JsonObject ?: return@fetch null
        listOf("directdl", "cache").flatMap { key ->
            (obj[key] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
        }
    }

    private fun fetch(url: String, parse: (String) -> List<String>?): List<String>? = runCatching {
        val request = Request.Builder().url(url).header("Accept", "application/json").build()
        HttpClient.get().newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("HTTP ${response.code}")
            parse(response.body?.string().orEmpty())
                ?.map { it.trim().lowercase() }
                ?.filter { it.isNotEmpty() }
                ?.distinct()
                ?.takeIf { it.isNotEmpty() }
        }
    }.getOrElse {
        Log.w(TAG, "Host list fetch failed: $url", it)
        null
    }
}
