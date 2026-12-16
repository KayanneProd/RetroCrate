package com.kayanne.retrocrate.feature.library

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kayanne.retrocrate.data.persistence.DownloadHistoryStore
import com.kayanne.retrocrate.data.persistence.LibraryStore
import com.kayanne.retrocrate.data.persistence.SettingsStore
import com.kayanne.retrocrate.data.repository.GameCatalogRepository
import com.kayanne.retrocrate.domain.model.Game
import com.kayanne.retrocrate.domain.model.GameCollection
import com.kayanne.retrocrate.domain.model.Platform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class LibraryViewModel : ViewModel() {

    // null until the first folder scan finishes — until then we can't tell a deleted file from an unscanned one.
    private val _files = MutableStateFlow<List<LibraryFile>?>(null)

    private val base = combine(
        SettingsStore.platformFolders,
        _files,
        LibraryStore.wishlist,
        GameCatalogRepository.catalog,
        DownloadHistoryStore.history,
    ) { folders, files, wishlistIds, catalog, history ->
        buildState(folders.keys, files, wishlistIds, catalog, history)
    }.flowOn(Dispatchers.Default)

    // Saved series and their members; how many are on the device is worked out against onDevice below.
    private val savedSeries = combine(
        LibraryStore.savedCollections,
        GameCatalogRepository.collections,
        GameCatalogRepository.filteredCatalog,
    ) { savedIds, collections, _ ->
        val byId = collections.associateBy { it.id }
        savedIds.asReversed().mapNotNull { id ->
            val collection = byId[id] ?: return@mapNotNull null
            collection to GameCatalogRepository.collectionMembers(id).map { it.id }
        }
    }.flowOn(Dispatchers.Default)

    val uiState: StateFlow<LibraryUiState> = combine(base, savedSeries) { state, series ->
        val owned = state.onDevice.map { it.game.id }.toSet()
        state.copy(collections = series.map { (c, members) -> SavedCollection(c, owned = members.count { it in owned }, total = members.size) })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryUiState())

    init {
        viewModelScope.launch { GameCatalogRepository.ensureLoaded() }
    }

    fun refresh(context: Context) {
        viewModelScope.launch {
            val folders = SettingsStore.platformFolders.value
            if (folders.isEmpty()) {
                _files.value = emptyList()
                return@launch
            }
            _files.value = withContext(Dispatchers.IO) {
                folders.flatMap { (platform, uriString) ->
                    listFilesInTree(context, platform, Uri.parse(uriString))
                }.sortedBy { it.name.lowercase() }
            }
        }
    }

    private fun listFilesInTree(
        context: Context,
        platform: Platform,
        uri: Uri,
    ): List<LibraryFile> {
        val tree = DocumentFile.fromTreeUri(context, uri) ?: return emptyList()
        return tree.listFiles()
            .filter { it.isFile && it.name != HISTORY_MANIFEST }
            .mapNotNull { file ->
                val name = file.name ?: return@mapNotNull null
                LibraryFile(
                    name = name,
                    platform = platform,
                    sizeBytes = file.length(),
                    uri = file.uri.toString(),
                    modifiedAt = file.lastModified(),
                )
            }
    }
}

private const val HISTORY_MANIFEST = "retrocrate_history.json"

/**
 * Pure so it can be tested: joins what RetroCrate downloaded (history) with what's actually in the
 * folders (files). A game counts as on device only while its file is still there. Files RetroCrate
 * didn't download are matched to the catalog by [FileMatcher] (Title ID or exact title on the same
 * system); only what still can't be matched is listed as other files.
 */
internal fun buildState(
    configured: Set<Platform>,
    files: List<LibraryFile>?,
    wishlistIds: List<String>,
    catalog: List<Game>,
    history: List<DownloadHistoryStore.Entry>,
): LibraryUiState {
    val byId = catalog.associateBy { it.id }
    val present = files?.groupBy({ it.platform }, { it.name })?.mapValues { it.value.toSet() }
    val onDevice = history.mapNotNull { entry ->
        val platform = runCatching { Platform.valueOf(entry.platform) }.getOrNull() ?: return@mapNotNull null
        // Only drop an entry when we've scanned its folder and the file is gone.
        if (present != null && platform in configured && entry.filename !in present[platform].orEmpty()) {
            return@mapNotNull null
        }
        val game = byId[entry.gameId] ?: Game(id = entry.gameId, title = entry.title, platform = platform)
        OwnedGame(game, entry.completedAt, entry.filename)
    }
    val known = history.map { it.platform to it.filename }.toSet()
    val unknown = files.orEmpty().filter { (it.platform.name to it.name) !in known }
    val matcher = if (unknown.isEmpty()) null else FileMatcher(catalog)
    val seen = onDevice.map { it.game.id }.toMutableSet()
    val recognized = mutableListOf<OwnedGame>()
    val otherFiles = unknown.filter { file ->
        val game = matcher?.match(file.name, file.platform) ?: return@filter true
        // An update or DLC file for a game already shown just folds into it.
        if (seen.add(game.id)) recognized += OwnedGame(game, file.modifiedAt, file.name)
        false
    }
    // Newest-added first; drop ids no longer in the catalog.
    val wishlist = wishlistIds.asReversed().mapNotNull { byId[it] }
    return LibraryUiState(
        configuredPlatforms = configured,
        files = files.orEmpty(),
        wishlist = wishlist,
        onDevice = onDevice + recognized,
        otherFiles = otherFiles,
        scanned = files != null,
    )
}

data class LibraryUiState(
    val configuredPlatforms: Set<Platform> = emptySet(),
    val files: List<LibraryFile> = emptyList(),
    val wishlist: List<Game> = emptyList(),
    val onDevice: List<OwnedGame> = emptyList(),
    val otherFiles: List<LibraryFile> = emptyList(),
    val scanned: Boolean = false,
    val collections: List<SavedCollection> = emptyList(),
)

data class SavedCollection(val collection: GameCollection, val owned: Int, val total: Int)

data class OwnedGame(val game: Game, val addedAt: Long, val filename: String)

data class LibraryFile(
    val name: String,
    val platform: Platform,
    val sizeBytes: Long,
    val uri: String,
    val modifiedAt: Long = 0,
)
