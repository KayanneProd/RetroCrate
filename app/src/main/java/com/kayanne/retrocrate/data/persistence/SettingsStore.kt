package com.kayanne.retrocrate.data.persistence

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import com.kayanne.retrocrate.domain.model.Platform
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

// Personal-backup debrid services (Premiumize / Real-Debrid). Keys are user-supplied and only ever
// sent to the service they belong to.
data class DebridSettings(
    val premiumizeApiKey: String? = null,
    val realDebridApiKey: String? = null,
) {
    val anyConfigured: Boolean get() = !premiumizeApiKey.isNullOrBlank() || !realDebridApiKey.isNullOrBlank()
}

enum class DebridProvider { PREMIUMIZE, REAL_DEBRID }

// A signed-in archive.org account: the two session cookies archive.org hands back at sign-in, plus
// the email to show who is signed in. The password is never stored. The cookies only ever go to
// archive.org, so its sign-in-only copies download.
data class ArchiveAccount(
    val email: String,
    val userCookie: String,
    val sigCookie: String,
) {
    val cookieHeader: String get() = "logged-in-user=$userCookie; logged-in-sig=$sigCookie"
}

// Catalog visibility toggles. The user speaks only English and doesn't want shovelware cluttering
// search/browse — both default ON. Applied as a runtime filter over the catalog (GameCatalogRepository),
// so toggling takes effect live without rebuilding anything.
data class CatalogFilters(
    val englishOnly: Boolean = true,
    val hideShovelware: Boolean = true,
)

// Persists one SAF DocumentTree URI per Platform. N64 ROMs go to the user's N64 folder,
// SNES to SNES, etc. — no shared bucket. Also holds optional debrid API keys.
object SettingsStore {

    private lateinit var dataStore: DataStore<Preferences>

    private val _platformFolders = MutableStateFlow<Map<Platform, String>>(emptyMap())
    val platformFolders: StateFlow<Map<Platform, String>> = _platformFolders.asStateFlow()

    private val _debrid = MutableStateFlow(DebridSettings())
    val debrid: StateFlow<DebridSettings> = _debrid.asStateFlow()

    private val _archive = MutableStateFlow<ArchiveAccount?>(null)
    val archive: StateFlow<ArchiveAccount?> = _archive.asStateFlow()
    private val archiveEmailKey = stringPreferencesKey("archive_email")
    private val archiveUserKey = stringPreferencesKey("archive_cookie_user")
    private val archiveSigKey = stringPreferencesKey("archive_cookie_sig")

    private val _filters = MutableStateFlow(CatalogFilters())
    val filters: StateFlow<CatalogFilters> = _filters.asStateFlow()

    // Navigation sounds (D-pad / stick moves, select, back). On by default — DESIGN.md §1 Delight.
    private val _uiSounds = MutableStateFlow(true)
    val uiSounds: StateFlow<Boolean> = _uiSounds.asStateFlow()
    private val uiSoundsKey = booleanPreferencesKey("ui_sounds")

    // Light vibration tick on each D-pad / stick move. Opt-in: DESIGN.md keeps haptics for commits
    // by default, but some people want scrolling to feel physical.
    private val _scrollHaptics = MutableStateFlow(false)
    val scrollHaptics: StateFlow<Boolean> = _scrollHaptics.asStateFlow()
    private val scrollHapticsKey = booleanPreferencesKey("scroll_haptics")

    private val premiumizeKey = stringPreferencesKey("debrid_premiumize")
    private val realDebridKey = stringPreferencesKey("debrid_realdebrid")
    private val englishOnlyKey = booleanPreferencesKey("filter_english_only")
    private val hideShovelwareKey = booleanPreferencesKey("filter_hide_shovelware")

    fun initialize(context: Context) {
        if (::dataStore.isInitialized) return
        val appContext = context.applicationContext
        dataStore = PreferenceDataStoreFactory.create(
            produceFile = { appContext.preferencesDataStoreFile("settings") },
        )
    }

    suspend fun load() {
        if (!::dataStore.isInitialized) return
        val prefs = dataStore.data.first()
        val map = HashMap<Platform, String>()
        for (platform in Platform.entries) {
            prefs[platformKey(platform)]?.let { map[platform] = it }
        }
        _platformFolders.value = map
        _debrid.value = DebridSettings(
            premiumizeApiKey = prefs[premiumizeKey]?.takeIf { it.isNotBlank() },
            realDebridApiKey = prefs[realDebridKey]?.takeIf { it.isNotBlank() },
        )
        val email = prefs[archiveEmailKey]
        val user = prefs[archiveUserKey]
        val sig = prefs[archiveSigKey]
        _archive.value = if (email != null && user != null && sig != null) ArchiveAccount(email, user, sig) else null
        _filters.value = CatalogFilters(
            englishOnly = prefs[englishOnlyKey] ?: true,
            hideShovelware = prefs[hideShovelwareKey] ?: true,
        )
        _uiSounds.value = prefs[uiSoundsKey] ?: true
        _scrollHaptics.value = prefs[scrollHapticsKey] ?: false
    }

    suspend fun setUiSounds(enabled: Boolean) {
        _uiSounds.value = enabled
        dataStore.edit { it[uiSoundsKey] = enabled }
    }

    suspend fun setScrollHaptics(enabled: Boolean) {
        _scrollHaptics.value = enabled
        dataStore.edit { it[scrollHapticsKey] = enabled }
    }

    suspend fun setEnglishOnly(enabled: Boolean) {
        if (!::dataStore.isInitialized) return
        dataStore.edit { it[englishOnlyKey] = enabled }
        _filters.value = _filters.value.copy(englishOnly = enabled)
    }

    suspend fun setHideShovelware(enabled: Boolean) {
        if (!::dataStore.isInitialized) return
        dataStore.edit { it[hideShovelwareKey] = enabled }
        _filters.value = _filters.value.copy(hideShovelware = enabled)
    }

    suspend fun setDebridKey(provider: DebridProvider, key: String?) {
        if (!::dataStore.isInitialized) return
        val trimmed = key?.trim()?.takeIf { it.isNotEmpty() }
        val prefKey = when (provider) {
            DebridProvider.PREMIUMIZE -> premiumizeKey
            DebridProvider.REAL_DEBRID -> realDebridKey
        }
        dataStore.edit { prefs -> if (trimmed == null) prefs.remove(prefKey) else prefs[prefKey] = trimmed }
        _debrid.value = when (provider) {
            DebridProvider.PREMIUMIZE -> _debrid.value.copy(premiumizeApiKey = trimmed)
            DebridProvider.REAL_DEBRID -> _debrid.value.copy(realDebridApiKey = trimmed)
        }
    }

    /** Saves the signed-in account, or signs out when [account] is null. */
    suspend fun setArchiveAccount(account: ArchiveAccount?) {
        if (!::dataStore.isInitialized) return
        dataStore.edit { prefs ->
            if (account == null) {
                prefs.remove(archiveEmailKey); prefs.remove(archiveUserKey); prefs.remove(archiveSigKey)
            } else {
                prefs[archiveEmailKey] = account.email
                prefs[archiveUserKey] = account.userCookie
                prefs[archiveSigKey] = account.sigCookie
            }
        }
        _archive.value = account
    }

    suspend fun setPlatformFolder(platform: Platform, uri: String?) {
        if (!::dataStore.isInitialized) return
        dataStore.edit { prefs ->
            val key = platformKey(platform)
            if (uri == null) prefs.remove(key) else prefs[key] = uri
        }
        _platformFolders.value = _platformFolders.value.toMutableMap().apply {
            if (uri == null) remove(platform) else put(platform, uri!!)
        }
    }

    suspend fun folderFor(platform: Platform): String? =
        _platformFolders.value[platform]
            ?: run {
                // First call before load() finished — fall back to a direct read.
                if (!::dataStore.isInitialized) return null
                dataStore.data.first()[platformKey(platform)]
            }

    fun observeFolder(platform: Platform): Flow<String?> =
        platformFolders.map { it[platform] }

    private fun platformKey(platform: Platform) =
        stringPreferencesKey("storage_${platform.name.lowercase()}")
}
