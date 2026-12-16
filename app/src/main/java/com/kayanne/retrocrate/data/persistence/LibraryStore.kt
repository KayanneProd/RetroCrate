package com.kayanne.retrocrate.data.persistence

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json

// The user's wishlist: games they've added to their Library to grab later. RetroCrate is a downloader,
// not a launcher — so this is intentionally just "games I want", with no install-state or play-history
// tracking (the frontend emulator owns launching). Persisted, newest-added first.
object LibraryStore {

    private val KEY = stringPreferencesKey("wishlist_ids")
    private val COLLECTIONS_KEY = stringPreferencesKey("saved_collection_ids")
    private val json = Json { ignoreUnknownKeys = true }

    private lateinit var dataStore: DataStore<Preferences>

    // Game ids in add order (newest last); exposed newest-first to the UI.
    private val _wishlist = MutableStateFlow<List<String>>(emptyList())
    val wishlist: StateFlow<List<String>> = _wishlist.asStateFlow()

    // Franchise collections the user saved to follow a series (ids = franchise keywords), add order.
    private val _savedCollections = MutableStateFlow<List<String>>(emptyList())
    val savedCollections: StateFlow<List<String>> = _savedCollections.asStateFlow()

    fun initialize(context: Context) {
        if (::dataStore.isInitialized) return
        val appContext = context.applicationContext
        dataStore = PreferenceDataStoreFactory.create(
            produceFile = { appContext.preferencesDataStoreFile("library") },
        )
    }

    suspend fun load() {
        if (!::dataStore.isInitialized) return
        val prefs = dataStore.data.first()
        prefs[KEY]?.let { raw ->
            _wishlist.value = runCatching { json.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())
        }
        prefs[COLLECTIONS_KEY]?.let { raw ->
            _savedCollections.value = runCatching { json.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())
        }
    }

    fun isWishlisted(gameId: String): Boolean = gameId in _wishlist.value

    suspend fun toggle(gameId: String) {
        if (!::dataStore.isInitialized || gameId.isBlank()) return
        val current = _wishlist.value
        val updated = if (gameId in current) current - gameId else current + gameId
        _wishlist.value = updated
        dataStore.edit { it[KEY] = json.encodeToString(updated) }
    }

    suspend fun toggleCollection(collectionId: String) {
        if (!::dataStore.isInitialized || collectionId.isBlank()) return
        val current = _savedCollections.value
        val updated = if (collectionId in current) current - collectionId else current + collectionId
        _savedCollections.value = updated
        dataStore.edit { it[COLLECTIONS_KEY] = json.encodeToString(updated) }
    }
}
