package com.kayanne.retrocrate.feature.browse

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.kayanne.retrocrate.data.library.LocalLibrary
import com.kayanne.retrocrate.data.persistence.LibraryStore
import com.kayanne.retrocrate.data.repository.GameCatalogRepository
import com.kayanne.retrocrate.domain.model.Game
import com.kayanne.retrocrate.domain.model.Platform
import com.kayanne.retrocrate.navigation.BrowseRoute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class BrowseViewModel(
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val repository = GameCatalogRepository
    private val route = savedStateHandle.toRoute<BrowseRoute>()

    private val listing = repository.filteredCatalog
        .map { games ->
            when (route.kind) {
                "new" -> BrowseUiState(
                    title = route.value,
                    // Same "New Arrivals" definition as the Home rail (shared so they can't diverge),
                    // just a deeper list — newest first, Switch shovelware gated out.
                    games = repository.newArrivalsFrom(games, NEW_LIMIT),
                )
                "genre" -> BrowseUiState(
                    title = route.value,
                    games = games
                        .filter { game -> game.genres.any { it.equals(route.value, ignoreCase = true) } }
                        .sortedBy { it.title.lowercase() },
                )
                "platform" -> {
                    val platform = runCatching { Platform.valueOf(route.value) }.getOrNull()
                    BrowseUiState(
                        title = titleFor(route.kind, route.value),
                        games = games
                            .filter { it.platform == platform }
                            .sortedBy { it.title.lowercase() },
                    )
                }
                "collection" -> {
                    BrowseUiState(
                        title = titleFor(route.kind, route.value),
                        // Members in series order — by actual release date, oldest first — so a
                        // franchise reads chronologically and the user can pick where to start.
                        games = repository.collectionMembers(route.value)
                            .sortedWith(
                                compareBy<Game> { it.releaseDate ?: (it.releaseYear?.times(10000) ?: Int.MAX_VALUE) }
                                    .thenBy { it.title.lowercase() },
                            ),
                    )
                }
                else -> BrowseUiState(title = route.value, games = emptyList())
            }.copy(loaded = true)
        }
        .flowOn(Dispatchers.Default)

    val uiState: StateFlow<BrowseUiState> = combine(
        listing,
        LibraryStore.savedCollections,
        LocalLibrary.onDeviceIds, // downloaded here or already in your folders
    ) { base, saved, owned ->
        if (route.kind != "collection") return@combine base
        base.copy(
            collectionId = route.value,
            isSaved = route.value in saved,
            ownedCount = base.games.count { it.id in owned },
            // Series order is release order, so the first one you don't have is the next to get.
            nextToGet = base.games.firstOrNull { it.id !in owned },
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        // The page's title is known straight away; its games follow once they're worked out.
        BrowseUiState(title = titleFor(route.kind, route.value)),
    )

    private fun titleFor(kind: String, value: String): String = when (kind) {
        "platform" -> runCatching { Platform.valueOf(value) }.getOrNull()?.displayName ?: value
        "collection" -> repository.collections.value.find { it.id == value }?.name
            ?: value.replaceFirstChar { it.uppercase() }
        else -> value
    }

    fun onToggleSaved() {
        val id = uiState.value.collectionId ?: return
        viewModelScope.launch { LibraryStore.toggleCollection(id) }
    }

    init {
        viewModelScope.launch { repository.ensureLoaded() }
    }
}

private const val NEW_LIMIT = 300

data class BrowseUiState(
    val title: String = "",
    val games: List<Game> = emptyList(),
    // False until the list is worked out, so the page doesn't claim "0 games" while it loads.
    val loaded: Boolean = false,
    // Collection pages only.
    val collectionId: String? = null,
    val isSaved: Boolean = false,
    val ownedCount: Int = 0,
    val nextToGet: Game? = null,
)
