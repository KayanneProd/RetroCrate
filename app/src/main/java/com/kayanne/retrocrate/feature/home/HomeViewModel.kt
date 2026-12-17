package com.kayanne.retrocrate.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kayanne.retrocrate.data.repository.GameCatalogRepository
import com.kayanne.retrocrate.data.repository.LoadStatus
import com.kayanne.retrocrate.data.repository.SwitchSyncState
import com.kayanne.retrocrate.domain.model.Game
import com.kayanne.retrocrate.domain.model.GameCollection
import com.kayanne.retrocrate.domain.model.Platform
import com.kayanne.retrocrate.data.persistence.HomeSnapshot
import com.kayanne.retrocrate.data.persistence.HomeSnapshotStore
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private const val GENRE_CARD_COUNT = 8
private const val COLLECTION_RAIL_COUNT = 20
private const val SNAPSHOT_SETTLE_MS = 4_000L

private fun HomeUiState.withRailsFrom(s: HomeSnapshot) = copy(
    featured = s.featured,
    newArrivals = newArrivals.ifEmpty { s.newArrivals },
    popular = popular.ifEmpty { s.popular },
    trendingClassics = trendingClassics.ifEmpty { s.trendingClassics },
    discover = discover.ifEmpty { s.discover },
    genres = genres.ifEmpty { s.genres },
    platforms = platforms.ifEmpty { s.platforms },
    collections = collections.ifEmpty { s.collections },
)

private fun HomeUiState.toSnapshot() = HomeSnapshot(
    featured, newArrivals, popular, trendingClassics, discover, genres, platforms, collections,
)

@OptIn(FlowPreview::class)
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

    // Last launch's Home, shown until the live rails are ready (HomeSnapshotStore).
    private val snapshot = MutableStateFlow<HomeSnapshot?>(null)

    private val live = combine(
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
    }

    val uiState: StateFlow<HomeUiState> = combine(live, snapshot) { live, saved ->
        if (saved != null && live.featured.isEmpty()) live.withRailsFrom(saved) else live
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HomeUiState(),
    )

    init {
        viewModelScope.launch { if (snapshot.value == null) snapshot.value = HomeSnapshotStore.load() }
        // Once the live Home settles, it becomes the next launch's first screen.
        viewModelScope.launch {
            live.filter { it.status is LoadStatus.Ready && it.featured.isNotEmpty() && it.newArrivals.isNotEmpty() }
                .debounce(SNAPSHOT_SETTLE_MS)
                .distinctUntilChanged()
                .collect { HomeSnapshotStore.save(it.toSnapshot()) }
        }
    }

    init {
        refresh()
    }

    fun refresh() {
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
