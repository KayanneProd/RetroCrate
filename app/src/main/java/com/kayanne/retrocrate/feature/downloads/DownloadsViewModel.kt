package com.kayanne.retrocrate.feature.downloads

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kayanne.retrocrate.data.download.DownloadCoordinator
import com.kayanne.retrocrate.data.download.DownloadKeys
import com.kayanne.retrocrate.data.persistence.DownloadHistoryStore
import com.kayanne.retrocrate.data.persistence.SettingsStore
import com.kayanne.retrocrate.data.repository.GameCatalogRepository
import com.kayanne.retrocrate.domain.model.DownloadState
import com.kayanne.retrocrate.domain.model.Game
import com.kayanne.retrocrate.domain.model.Platform
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

class DownloadsViewModel : ViewModel() {

    val uiState: StateFlow<DownloadsUiState> = combine(
        DownloadCoordinator.downloads,
        DownloadCoordinator.info,
        GameCatalogRepository.catalog,
        DownloadHistoryStore.history,
        SettingsStore.platformFolders,
    ) { downloads, info, catalog, history, folders ->
        buildDownloadsState(downloads, info, catalog, history, folders, DownloadCoordinator.targets.value)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DownloadsUiState())

    // Stop an in-flight download, take one out of the queue, or clear a failed one.
    fun cancel(gameId: String) = DownloadCoordinator.cancel(gameId)
}

internal fun buildDownloadsState(
    downloads: Map<String, DownloadState>,
    info: Map<String, DownloadCoordinator.DownloadInfo>,
    catalog: List<Game>,
    history: List<DownloadHistoryStore.Entry>,
    folders: Map<Platform, String>,
    targets: Map<String, Game> = emptyMap(),
): DownloadsUiState {
    val catalogById = catalog.associateBy { it.id }
    // An extra (update, DLC) isn't in the catalog: name it as it was started, with its game's art.
    val byId = object {
        operator fun get(key: String): Game? = catalogById[key] ?: targets[key]
            ?: catalogById[DownloadKeys.gameId(key)]?.takeIf { DownloadKeys.isExtra(key) }?.copy(id = key)
    }
    // Running first, then the queue in order, then anything that needs attention.
    val rows = downloads
        .filterValues { it !is DownloadState.Completed && it !is DownloadState.NotStarted }
        .mapNotNull { (id, state) -> byId[id]?.let { DownloadRow(it, state, info[id]) } }
        .sortedWith(
            compareBy<DownloadRow>(
                {
                    when (it.state) {
                        is DownloadState.InProgress, is DownloadState.Preparing -> 0
                        is DownloadState.Queued -> 1
                        else -> 2
                    }
                },
                { (it.state as? DownloadState.Queued)?.position ?: 0 },
                { it.game.title.lowercase() },
            ),
        )
    val finished = history.mapNotNull { entry ->
        val platform = runCatching { Platform.valueOf(entry.platform) }.getOrNull() ?: return@mapNotNull null
        FinishedRow(
            game = byId[entry.gameId]?.let { if (DownloadKeys.isExtra(entry.gameId)) it.copy(title = entry.title) else it }
                ?: Game(id = entry.gameId, title = entry.title, platform = platform),
            entry = entry,
            folderUri = folders[platform],
        )
    }
    val running = rows.firstOrNull()?.takeIf { it.state is DownloadState.InProgress || it.state is DownloadState.Preparing }
    return DownloadsUiState(
        current = running,
        upNext = rows.filter { it !== running },
        finished = finished,
    )
}

data class DownloadsUiState(
    val current: DownloadRow? = null,
    val upNext: List<DownloadRow> = emptyList(),
    val finished: List<FinishedRow> = emptyList(),
)

data class DownloadRow(
    val game: Game,
    val state: DownloadState,
    val info: DownloadCoordinator.DownloadInfo? = null,
)

data class FinishedRow(
    val game: Game,
    val entry: DownloadHistoryStore.Entry,
    val folderUri: String?,
)
