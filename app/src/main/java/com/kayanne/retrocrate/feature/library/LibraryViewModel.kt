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
import com.kayanne.retrocrate.domain.model.Platform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class LibraryViewModel : ViewModel() {

    // null until the first folder scan finishes — until then we can't tell a deleted file from an unscanned one.
    private val _files = MutableStateFlow<List<LibraryFile>?>(null)

    val uiState: StateFlow<LibraryUiState> = combine(
        SettingsStore.platformFolders,
        _files,
        LibraryStore.wishlist,
        GameCatalogRepository.catalog,
        DownloadHistoryStore.history,
    ) { folders, files, wishlistIds, catalog, history ->
        buildState(folders.keys, files, wishlistIds, catalog, history)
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
                )
            }
    }
}

private const val HISTORY_MANIFEST = "retrocrate_history.json"

/**
 * Pure so it can be tested: joins what RetroCrate downloaded (history) with what's actually in the
 * folders (files). A game counts as on device only while its file is still there; files RetroCrate
 * didn't download (or can't match) are listed separately rather than guessed at.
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
    val otherFiles = files.orEmpty().filter { (it.platform.name to it.name) !in known }
    // Newest-added first; drop ids no longer in the catalog.
    val wishlist = wishlistIds.asReversed().mapNotNull { byId[it] }
    return LibraryUiState(
        configuredPlatforms = configured,
        files = files.orEmpty(),
        wishlist = wishlist,
        onDevice = onDevice,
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
)

data class OwnedGame(val game: Game, val addedAt: Long, val filename: String)

data class LibraryFile(
    val name: String,
    val platform: Platform,
    val sizeBytes: Long,
    val uri: String,
)
