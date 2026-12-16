package com.kayanne.retrocrate.feature.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kayanne.retrocrate.data.persistence.ArchiveAccount
import com.kayanne.retrocrate.data.persistence.CatalogFilters
import com.kayanne.retrocrate.data.persistence.DebridProvider
import com.kayanne.retrocrate.data.persistence.DebridSettings
import com.kayanne.retrocrate.data.persistence.DownloadHistoryStore
import com.kayanne.retrocrate.data.persistence.SettingsStore
import com.kayanne.retrocrate.data.repository.GameCatalogRepository
import com.kayanne.retrocrate.data.source.ia.ArchiveSignIn
import com.kayanne.retrocrate.domain.model.Platform
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel : ViewModel() {

    val uiState: StateFlow<SettingsUiState> = SettingsStore.platformFolders
        .map { folders ->
            SettingsUiState(
                rows = GameCatalogRepository.browsablePlatforms.map { platform ->
                    PlatformFolderRow(platform = platform, uri = folders[platform])
                },
            )
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    val debrid: StateFlow<DebridSettings> = SettingsStore.debrid

    val filters: StateFlow<CatalogFilters> = SettingsStore.filters

    val archive: StateFlow<ArchiveAccount?> = SettingsStore.archive

    private val _archiveSignIn = MutableStateFlow<ArchiveSignInState>(ArchiveSignInState.Idle)
    val archiveSignIn: StateFlow<ArchiveSignInState> = _archiveSignIn.asStateFlow()

    fun onArchiveSignIn(email: String, password: String) {
        if (_archiveSignIn.value == ArchiveSignInState.Working) return
        _archiveSignIn.value = ArchiveSignInState.Working
        viewModelScope.launch {
            _archiveSignIn.value = when (val result = ArchiveSignIn.signIn(email, password)) {
                is ArchiveSignIn.Result.SignedIn -> {
                    SettingsStore.setArchiveAccount(result.account)
                    ArchiveSignInState.Idle
                }
                is ArchiveSignIn.Result.Refused -> ArchiveSignInState.Failed(result.message)
                ArchiveSignIn.Result.Offline -> ArchiveSignInState.Failed("Couldn't reach archive.org. Check your connection and try again.")
            }
        }
    }

    fun onArchiveSignOut() {
        _archiveSignIn.value = ArchiveSignInState.Idle
        viewModelScope.launch { SettingsStore.setArchiveAccount(null) }
    }

    fun onSetDebridKey(provider: DebridProvider, key: String) {
        viewModelScope.launch { SettingsStore.setDebridKey(provider, key) }
    }

    val uiSounds = SettingsStore.uiSounds

    fun onSetUiSounds(enabled: Boolean) {
        viewModelScope.launch { SettingsStore.setUiSounds(enabled) }
    }

    val scrollHaptics = SettingsStore.scrollHaptics

    fun onSetScrollHaptics(enabled: Boolean) {
        viewModelScope.launch { SettingsStore.setScrollHaptics(enabled) }
        // Let them feel what they just turned on.
        if (enabled) com.kayanne.retrocrate.core.ui.UiSounds.tick(force = true)
    }

    fun onSetEnglishOnly(enabled: Boolean) {
        viewModelScope.launch { SettingsStore.setEnglishOnly(enabled) }
    }

    fun onSetHideShovelware(enabled: Boolean) {
        viewModelScope.launch { SettingsStore.setHideShovelware(enabled) }
    }

    fun onFolderPicked(context: Context, platform: Platform, uri: Uri) {
        val appContext = context.applicationContext
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        context.contentResolver.takePersistableUriPermission(uri, flags)
        viewModelScope.launch {
            SettingsStore.setPlatformFolder(platform, uri.toString())
            // Pull any download history this folder already holds (restores it after a reinstall).
            DownloadHistoryStore.mergeFolder(appContext, uri)
        }
    }

    fun onClearPlatformFolder(platform: Platform) {
        viewModelScope.launch { SettingsStore.setPlatformFolder(platform, null) }
    }
}

data class SettingsUiState(
    val rows: List<PlatformFolderRow> = emptyList(),
)

data class PlatformFolderRow(
    val platform: Platform,
    val uri: String?,
)

sealed interface ArchiveSignInState {
    data object Idle : ArchiveSignInState
    data object Working : ArchiveSignInState
    data class Failed(val message: String) : ArchiveSignInState
}
