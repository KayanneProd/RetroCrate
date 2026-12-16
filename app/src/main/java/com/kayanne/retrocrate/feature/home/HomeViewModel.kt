package com.kayanne.retrocrate.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kayanne.retrocrate.data.repository.GameCatalogRepository
import com.kayanne.retrocrate.data.repository.LoadStatus
import com.kayanne.retrocrate.data.repository.SwitchSyncState
import com.kayanne.retrocrate.domain.model.Game
import com.kayanne.retrocrate.domain.model.GameCollection
import com.kayanne.retrocrate.domain.model.Platform
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private const val GENRE_CARD_COUNT = 8
private const val COLLECTION_RAIL_COUNT = 20

class HomeViewModel : ViewModel() {

    private val repository = GameCatalogRepository

    private val rails = combine(
        repository.observeFeatured(),
        repository.observeNewArrivals(),
        repository.observePopular(),
        repository.observeTrendingClassics(),
        repository.observeDiscover(),
    ) { featured, newArrivals, popular, classics, discover ->
        Rails(featured, newArrivals, popular, classics, discover)
    }

    private val browse = combine(
        repository.observeTopGenres(GENRE_CARD_COUNT),
        repository.observePlatformsInCatalog(),
    ) { genres, platforms -> genres to platforms }

    val uiState: StateFlow<HomeUiState> = combine(
        repository.status,
        rails,
        browse,
        repository.observeCollections(),
        repository.switchSync,
    ) { status, rails, (genres, platforms), collections, switchSync ->
        HomeUiState(
            status = status,
            featured = rails.featured,
            newArrivals = rails.newArrivals,
            popular = rails.popular,
            trendingClassics = rails.classics,
            discover = rails.discover,
            genres = genres,
            platforms = platforms,
            collections = collections.take(COLLECTION_RAIL_COUNT),
            switchSync = switchSync,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HomeUiState(),
    )

    init {
        refresh()
    }

    fun refresh() {
        repository.reshuffleFeatured()
        viewModelScope.launch {
            repository.ensureLoaded()
        }
    }

    private data class Rails(
        val featured: List<Game>,
        val newArrivals: List<Game>,
        val popular: List<Game>,
        val classics: List<Game>,
        val discover: List<Game>,
    )
}

data class HomeUiState(
    val status: LoadStatus = LoadStatus.Idle,
    val featured: List<Game> = emptyList(),
    val newArrivals: List<Game> = emptyList(),
    val popular: List<Game> = emptyList(),
    // Older games getting attention this month.
    val trendingClassics: List<Game> = emptyList(),
    val discover: List<Game> = emptyList(),
    val genres: List<String> = emptyList(),
    val platforms: List<Platform> = emptyList(),
    val collections: List<GameCollection> = emptyList(),
    val switchSync: SwitchSyncState = SwitchSyncState.Idle,
)
