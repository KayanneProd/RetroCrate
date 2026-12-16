package com.kayanne.retrocrate.data.library

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.kayanne.retrocrate.data.persistence.DownloadHistoryStore
import com.kayanne.retrocrate.data.persistence.SettingsStore
import com.kayanne.retrocrate.data.repository.GameCatalogRepository
import com.kayanne.retrocrate.domain.model.Platform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A file found in one of the user's platform folders. */
data class LibraryFile(
    val name: String,
    val platform: Platform,
    val sizeBytes: Long,
    val uri: String,
    val modifiedAt: Long = 0,
)

/**
 * What's actually in the user's platform folders, for the whole app: the Library lists it, and
 * every game box shows the on-device check from [onDeviceIds] — whether RetroCrate downloaded the
 * game or it was already there. Scanned at launch and whenever the app comes back to the front.
 */
object LocalLibrary {

    private const val HISTORY_MANIFEST = "retrocrate_history.json"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // null until the first scan finishes — until then a missing file can't be told from an unscanned one.
    private val _files = MutableStateFlow<List<LibraryFile>?>(null)
    val files: StateFlow<List<LibraryFile>?> = _files.asStateFlow()

    /** Catalog games found in the folders that RetroCrate didn't download ([FileMatcher]). */
    val recognizedIds: StateFlow<Set<String>> = combine(
        _files,
        GameCatalogRepository.catalog,
        DownloadHistoryStore.history,
    ) { files, catalog, history ->
        val known = history.map { it.platform to it.filename }.toSet()
        val unknown = files.orEmpty().filter { (it.platform.name to it.name) !in known }
        if (unknown.isEmpty() || catalog.isEmpty()) return@combine emptySet()
        val matcher = FileMatcher(catalog)
        unknown.mapNotNull { matcher.match(it.name, it.platform)?.id }.toSet()
    }.stateIn(scope, SharingStarted.Eagerly, emptySet())

    /** Every game on the device: downloaded by RetroCrate, or recognized in the folders. */
    val onDeviceIds: StateFlow<Set<String>> = combine(DownloadHistoryStore.history, recognizedIds) { history, recognized ->
        history.mapTo(HashSet()) { it.gameId } + recognized
    }.stateIn(scope, SharingStarted.Eagerly, emptySet())

    /** Fire-and-forget rescan (app start / resume). */
    fun rescan(context: Context) {
        val app = context.applicationContext
        scope.launch { scan(app) }
    }

    suspend fun scan(context: Context) {
        val folders = SettingsStore.platformFolders.value
        _files.value = if (folders.isEmpty()) {
            emptyList()
        } else {
            withContext(Dispatchers.IO) {
                folders.flatMap { (platform, uriString) -> listFilesInTree(context, platform, Uri.parse(uriString)) }
                    .sortedBy { it.name.lowercase() }
            }
        }
    }

    private fun listFilesInTree(context: Context, platform: Platform, uri: Uri): List<LibraryFile> {
        val tree = runCatching { DocumentFile.fromTreeUri(context, uri) }.getOrNull() ?: return emptyList()
        return runCatching { tree.listFiles().toList() }.getOrDefault(emptyList())
            .filter { it.isFile && it.name != HISTORY_MANIFEST }
            .mapNotNull { file ->
                val name = file.name ?: return@mapNotNull null
                LibraryFile(name = name, platform = platform, sizeBytes = file.length(), uri = file.uri.toString(), modifiedAt = file.lastModified())
            }
    }
}
