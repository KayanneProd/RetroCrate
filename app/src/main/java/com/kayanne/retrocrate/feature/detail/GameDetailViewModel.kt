package com.kayanne.retrocrate.feature.detail

import android.content.Context
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.kayanne.retrocrate.data.download.DownloadCoordinator
import com.kayanne.retrocrate.data.download.DownloadKeys
import com.kayanne.retrocrate.data.persistence.DownloadHistoryStore
import com.kayanne.retrocrate.data.persistence.LibraryStore
import com.kayanne.retrocrate.data.persistence.SettingsStore
import com.kayanne.retrocrate.data.repository.GameCatalogRepository
import com.kayanne.retrocrate.data.repository.LoadStatus
import com.kayanne.retrocrate.data.source.DownloadCandidate
import com.kayanne.retrocrate.data.source.LibretroThumbnails
import com.kayanne.retrocrate.data.source.RomSource
import com.kayanne.retrocrate.data.source.ddl.NxbrewFile
import com.kayanne.retrocrate.data.source.ddl.NxbrewGame
import com.kayanne.retrocrate.data.source.ddl.NxbrewSection
import com.kayanne.retrocrate.data.source.ddl.NxbrewSource
import com.kayanne.retrocrate.data.source.screenshots.GameScreenshots
import com.kayanne.retrocrate.data.source.debrid.DebridRomSource
import com.kayanne.retrocrate.data.source.ia.InternetArchiveSource
import com.kayanne.retrocrate.data.source.toResolveQuery
import com.kayanne.retrocrate.data.source.vimms.VimmsDownloadSource
import com.kayanne.retrocrate.data.source.vimms.VimmsPaths
import com.kayanne.retrocrate.domain.model.DownloadState
import com.kayanne.retrocrate.domain.model.Game
import com.kayanne.retrocrate.domain.model.isSwitchFamily
import com.kayanne.retrocrate.navigation.GameDetailRoute
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.update
import com.kayanne.retrocrate.data.source.ResolvedDownload
import com.kayanne.retrocrate.data.download.SourceSpeeds
import com.kayanne.retrocrate.data.download.DownloadSourceResolver

class GameDetailViewModel(
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val repository = GameCatalogRepository
    private val route = savedStateHandle.toRoute<GameDetailRoute>()
    private val gameId: String = route.gameId
    private var autoInstallPending = route.install

    /** True once, the first time it's asked, when the screen was opened via an Install button. */
    fun consumeAutoInstall(): Boolean = autoInstallPending.also { autoInstallPending = false }

    // Screenshots that turned out missing or blank (a guessed snapshot the host doesn't have, a
    // black frame). Dropped from the page, so the shelf, the backdrop and the viewer only show real ones.
    private val unusableShots = MutableStateFlow<Set<String>>(emptySet())

    fun onScreenshotUnusable(url: String) {
        unusableShots.value = unusableShots.value + url
    }

    // Screenshots looked up when the page opens, for a game whose catalog entry has none.
    private val foundShots = MutableStateFlow<List<String>>(emptyList())
    private val shotChanges = combine(unusableShots, foundShots) { unusable, found -> unusable to found }

    val uiState: StateFlow<GameDetailUiState> = combine(
        repository.observeGame(gameId),
        repository.status,
        DownloadCoordinator.downloads,
        DownloadHistoryStore.history,
        shotChanges,
    ) { game, status, downloads, history, (unusable, found) ->
        val downloadState = downloads[gameId] ?: DownloadState.NotStarted
        when {
            game != null -> GameDetailUiState.Loaded(
                game = game,
                downloadState = downloadState,
                extras = extrasFor(game, downloads, history),
                moreDownloadsLabel = moreDownloadsLabel(game, downloadState),
                screenshots = screenshotsFor(game, found) - unusable,
                trailerUrl = trailerUrlFor(game),
                sourceNames = availableSources(game).map { it.first },
            )
            status is LoadStatus.Loading -> GameDetailUiState.Loading
            status is LoadStatus.Error -> GameDetailUiState.Error(status.message)
            else -> GameDetailUiState.NotFound(gameId)
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = GameDetailUiState.Loading,
    )

    private val _picker = MutableStateFlow<DownloadPicker>(DownloadPicker.Hidden)
    val picker: StateFlow<DownloadPicker> = _picker.asStateFlow()
    private var pickerJob: Job? = null
    private var lastNxbrewGames: List<NxbrewGame> = emptyList()
    private var pendingSubfolder: String? = null

    val isWishlisted: StateFlow<Boolean> = LibraryStore.wishlist
        .map { gameId in it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun onToggleWishlist() {
        viewModelScope.launch { LibraryStore.toggle(gameId) }
    }

    init {
        viewModelScope.launch { repository.ensureLoaded() }
        // No screenshots in the catalog (Switch 2 games, many others): look some up for this game.
        viewModelScope.launch {
            val game = uiState.filterIsInstance<GameDetailUiState.Loaded>().first().game
            if (game.screenshots.isEmpty()) foundShots.value = GameScreenshots.find(game)
        }
        // Reading a console's Internet Archive collections takes a while the first time each week;
        // start while the player reads the page, so Install doesn't wait on it.
        viewModelScope.launch(Dispatchers.IO) {
            val game = uiState.filterIsInstance<GameDetailUiState.Loaded>().first().game
            runCatching { InternetArchiveSource.warm(game.platform) }
        }
        // NXBrew answers slowly (tens of seconds a page right now); look the game up while the
        // player reads, so the picker and Auto's list find it already there.
        viewModelScope.launch(Dispatchers.IO) {
            val game = uiState.filterIsInstance<GameDetailUiState.Loaded>().first().game
            if (offersNxbrew(game)) runCatching { NxbrewSource.prefetch(game.title, game.platform) }
        }
    }

    private fun offersNxbrew(game: Game) = game.platform.isSwitchFamily && SettingsStore.debrid.value.anyConfigured

    // Sources offered for this game: Vimm's only where it actually vaults the platform; Debrid +
    // NXBrew only when a debrid key is configured (NXBrew needs debrid to unlock its file-host links,
    // and is Switch-only); Internet Archive always.
    private fun availableSources(game: Game): List<Pair<String, RomSource>> = buildList {
        if (VimmsPaths.vaults(game.platform)) add("Vimm's Lair" to VimmsDownloadSource)
        if (SettingsStore.debrid.value.anyConfigured) add("Debrid" to DebridRomSource)
        if (offersNxbrew(game)) {
            add(NxbrewSource.siteName to NxbrewSource)
        }
        add("Internet Archive" to InternetArchiveSource)
    }

    // This game's updates, DLC and other versions: what's running now, then what's on the device.
    private fun extrasFor(
        game: Game,
        downloads: Map<String, DownloadState>,
        history: List<DownloadHistoryStore.Entry>,
    ): List<ExtraDownload> {
        val prefix = "${game.title} · "
        val running = downloads
            .filterKeys { DownloadKeys.isExtraOf(it, gameId) }
            .filterValues { it !is DownloadState.Completed && it !is DownloadState.NotStarted }
            .map { (key, state) ->
                val title = DownloadCoordinator.targets.value[key]?.title.orEmpty()
                ExtraDownload(key, title.removePrefix(prefix).ifBlank { "Extra download" }, state)
            }
        val runningKeys = running.map { it.key }.toSet()
        val done = history
            .filter { DownloadKeys.isExtraOf(it.gameId, gameId) && it.gameId !in runningKeys }
            .map { ExtraDownload(it.gameId, it.title.removePrefix(prefix), DownloadState.Completed(""), it.filename) }
        return running + done
    }

    // Switch games get updates and DLC, so the button is always there. Elsewhere it appears once the
    // game itself is on its way or done: then it's for another version (region, revision).
    private fun moreDownloadsLabel(game: Game, base: DownloadState): String? = when {
        game.platform.isSwitchFamily -> "Updates & DLC"
        base is DownloadState.Completed || base is DownloadState.InProgress ||
            base is DownloadState.Preparing || base is DownloadState.Queued -> "More downloads"
        else -> null
    }

    // Opened from "Updates & DLC" / "More downloads": whatever is picked downloads alongside the game.
    private var extraMode = false
    private var pendingExtraLabel: String? = null

    fun onMoreDownloads() {
        val game = loadedGame() ?: return
        extraMode = true
        _picker.value = DownloadPicker.Sources(availableSources(game).map { it.first }, sourcesHint(game), extra = true)
    }

    // The game's own download slot is taken (running or done) or the picker was opened for extras:
    // the pick becomes an extra with its own label. Otherwise it's the game itself (null).
    private fun extraLabelFor(label: String): String? {
        val base = DownloadCoordinator.downloads.value[gameId]
        val baseBusy = base is DownloadState.Completed || base is DownloadState.InProgress ||
            base is DownloadState.Preparing || base is DownloadState.Queued
        return if (extraMode || baseBusy) label else null
    }

    private fun DownloadCandidate.extraName(): String =
        listOfNotNull(label, region?.takeIf { it.isNotBlank() && !label.contains(it, ignoreCase = true) })
            .joinToString(" · ")

    private fun loadedGame(): Game? = (uiState.value as? GameDetailUiState.Loaded)?.game

    fun onDownloadClicked() {
        val game = loadedGame() ?: return
        extraMode = false
        _picker.value = DownloadPicker.Sources(availableSources(game).map { it.first }, sourcesHint(game), extra = extraMode)
    }

    // A gentle nudge when a Switch game has no strong in-app source because debrid isn't set up — the
    // NXBrew/Debrid paths need a key to unlock, so without one only Internet Archive (sparse for Switch)
    // is offered. Points the user at Settings rather than leaving them with a silent dead end.
    private fun sourcesHint(game: Game): String? =
        if (game.platform.isSwitchFamily && !SettingsStore.debrid.value.anyConfigured) {
            "Add a Premiumize or Real-Debrid key in Settings to unlock NXBrew (updates & DLC too) for ${game.platform.displayName} games."
        } else {
            null
        }

    // Stop the in-flight download for this game (from the detail screen's progress button).
    fun onCancelDownload() {
        DownloadCoordinator.cancel(gameId)
    }

    // Stop an update/DLC download, or clear a failed one.
    fun onCancelExtra(key: String) {
        DownloadCoordinator.cancel(key)
    }

    // Auto: every source is asked at once, and each row fills in as its answer arrives. The player
    // picks where to download from, after a speed test if they like. Nothing waits on the slowest
    // source: a row that's still checking doesn't hold up the ones already found.
    private val found = java.util.concurrent.ConcurrentHashMap<String, ResolvedDownload>()
    private var availabilityJob: Job? = null
    private var appContext: Context? = null

    fun onAuto(context: Context) {
        val game = loadedGame() ?: return
        appContext = context.applicationContext
        availabilityJob?.cancel()
        found.clear()
        val sources = DownloadSourceResolver.autoSources
            .filter { source -> availableSources(game).any { it.second == source } }
        val names = sources.map { it.siteName } + listOfNotNull(NxbrewSource.siteName.takeIf { offersNxbrew(game) })
        _picker.value = DownloadPicker.Availability(names.map { SourceCheck(it) })
        availabilityJob = viewModelScope.launch {
            for (source in sources) launch {
                val download = DownloadSourceResolver.find(source, game)
                if (download != null) found[source.siteName] = download
                updateCheck(source.siteName) {
                    if (download == null) it.copy(status = SourceCheck.Status.NOT_FOUND)
                    else it.copy(
                        status = SourceCheck.Status.FOUND,
                        sizeBytes = download.sizeBytes,
                        speed = SourceSpeeds.of(context, download.siteName),
                        speedFromPast = true,
                        testable = download.speedTestable,
                    )
                }
            }
            if (offersNxbrew(game)) launch { checkNxbrew(game) }
        }
    }

    private suspend fun checkNxbrew(game: Game) {
        val games = withTimeoutOrNull(NXBREW_STEP_TIMEOUT_MS) {
            runCatching { NxbrewSource.searchGames(game.title, game.platform) }.getOrNull()
        }
        if (games != null) lastNxbrewGames = games
        updateCheck(NxbrewSource.siteName) {
            when {
                games == null -> it.copy(status = SourceCheck.Status.UNREACHABLE, note = null)
                games.any { g -> g.confident } -> it.copy(status = SourceCheck.Status.FOUND, testable = false, note = "Opens an ad page once")
                games.isNotEmpty() -> it.copy(status = SourceCheck.Status.FOUND, testable = false, note = "Possible matches")
                else -> it.copy(status = SourceCheck.Status.NOT_FOUND)
            }
        }
    }

    private fun updateCheck(name: String, change: (SourceCheck) -> SourceCheck) {
        _picker.update { picker ->
            if (picker !is DownloadPicker.Availability) picker
            else picker.copy(checks = picker.checks.map { if (it.source == name) change(it) else it })
        }
    }

    /** A short test download from every source found that can take one, run side by side. */
    fun onTestSpeeds() {
        val picker = _picker.value as? DownloadPicker.Availability ?: return
        val targets = picker.checks.filter { it.status == SourceCheck.Status.FOUND && it.testable && found[it.source] != null }
        if (targets.isEmpty()) return
        targets.forEach { t -> updateCheck(t.source) { it.copy(testing = true) } }
        viewModelScope.launch {
            targets.map { target ->
                launch {
                    val speed = found[target.source]?.let { DownloadSourceResolver.speedTest(it) }
                    updateCheck(target.source) {
                        when {
                            speed == DownloadSourceResolver.UNAVAILABLE -> {
                                found.remove(target.source)
                                it.copy(status = SourceCheck.Status.NOT_FOUND, testing = false, note = "Refused the download")
                            }
                            speed == null -> it.copy(testing = false, note = "Couldn't measure")
                            else -> it.copy(testing = false, speed = speed, speedFromPast = false, note = null)
                        }
                    }
                }
            }
        }
    }

    /** Download from the source the player picked in Auto's list. */
    fun onAvailabilitySelected(source: String) {
        val game = loadedGame() ?: return
        val check = (_picker.value as? DownloadPicker.Availability)?.checks?.firstOrNull { it.source == source }
        if (check?.status == SourceCheck.Status.UNREACHABLE) {
            // Ask again in place; the other rows keep their answers.
            updateCheck(source) { it.copy(status = SourceCheck.Status.CHECKING) }
            if (source == NxbrewSource.siteName) viewModelScope.launch { checkNxbrew(game) }
            return
        }
        if (source == NxbrewSource.siteName) {
            availabilityJob?.cancel()
            startNxbrewSearch(game)
            return
        }
        val download = found[source] ?: return
        val context = appContext ?: return
        availabilityJob?.cancel()
        val candidate = DownloadCandidate(sourceName = source, label = download.filename, sizeBytes = download.sizeBytes) { download }
        DownloadCoordinator.startDownload(game, candidate, context, extraLabelFor(download.filename))
        _picker.value = DownloadPicker.Hidden
    }

    fun onSourceSelected(sourceName: String) {
        val game = loadedGame() ?: return
        val source = availableSources(game).firstOrNull { it.first == sourceName }?.second ?: return
        // NXBrew has its own two-step flow (disambiguate the game, then Base/Update/DLC links).
        if (source == NxbrewSource) {
            startNxbrewSearch(game)
            return
        }
        pickerJob?.cancel()
        _picker.value = DownloadPicker.Loading(sourceName)
        pickerJob = viewModelScope.launch {
            val items = withTimeoutOrNull(SOURCE_LIST_TIMEOUT_MS) {
                runCatching { source.listCandidates(game.toResolveQuery()) }.getOrDefault(emptyList())
            }.orEmpty()
            _picker.value = if (items.isEmpty()) {
                DownloadPicker.Empty(sourceName)
            } else {
                DownloadPicker.Candidates(sourceName, items)
            }
        }
    }

    // NXBrew: search for the game. One unambiguous confident hit skips straight to its files; anything
    // ambiguous (a sequel/edition also matched, or nothing matched confidently) shows the game list so
    // the user picks the right one — the fix for "asked for Kill It With Fire, got Kill It With Fire 2".
    private fun startNxbrewSearch(game: Game, hint: String? = null, quietIfNone: Boolean = false) {
        pickerJob?.cancel()
        _picker.value = DownloadPicker.Loading(NxbrewSource.siteName)
        pickerJob = viewModelScope.launch {
            val games = withTimeoutOrNull(NXBREW_STEP_TIMEOUT_MS) {
                runCatching { NxbrewSource.searchGames(game.title, game.platform) }.getOrNull()
            }
            if (games == null) {
                _picker.value = if (quietIfNone) DownloadPicker.Hidden else DownloadPicker.Empty(NxbrewSource.siteName, unreachable = true)
                return@launch
            }
            lastNxbrewGames = games
            val confident = games.filter { it.confident }
            when {
                games.isEmpty() -> _picker.value = if (quietIfNone) DownloadPicker.Hidden else DownloadPicker.Empty(NxbrewSource.siteName)
                confident.size == 1 && games.size == 1 -> loadNxbrewFiles(confident.first(), hint)
                else -> _picker.value = DownloadPicker.NxbrewGames(games, hint)
            }
        }
    }

    fun onNxbrewGameSelected(nxGame: NxbrewGame) {
        pickerJob?.cancel()
        loadNxbrewFiles(nxGame)
    }

    private fun loadNxbrewFiles(nxGame: NxbrewGame, hint: String? = null) {
        _picker.value = DownloadPicker.Loading(NxbrewSource.siteName)
        pickerJob = viewModelScope.launch {
            val files = withTimeoutOrNull(NXBREW_STEP_TIMEOUT_MS) {
                runCatching { NxbrewSource.loadFiles(nxGame.pageUrl) }.getOrNull()
            }
            _picker.value = if (files.isNullOrEmpty()) {
                DownloadPicker.Empty(NxbrewSource.siteName, unreachable = files == null)
            } else {
                DownloadPicker.NxbrewFiles(nxGame, files, hint)
            }
        }
    }

    // A specific NXBrew Base/Update/DLC link — remember where it should land (updates/DLC get their own
    // folders), then hand off to the WebView ad-gate (its href is a shortener).
    fun onNxbrewFileSelected(file: NxbrewFile) {
        pendingSubfolder = subfolderForSection(file.section)
        // Updates and DLC are always extras: they never take the game's own slot.
        val label = nxbrewLabel(file)
        pendingExtraLabel = if (file.section == NxbrewSection.BASE) extraLabelFor(label) else label
        _picker.value = DownloadPicker.Unlock(file.ouoUrls)
    }

    // Switch updates and DLC install from their own locations, not mixed in with base ROMs, so route
    // them into subfolders of the platform's download tree. Base games stay at the root.
    private fun nxbrewLabel(file: NxbrewFile): String {
        val section = when (file.section) {
            NxbrewSection.BASE -> "Base game"
            NxbrewSection.UPDATE -> "Update"
            NxbrewSection.DLC -> "DLC"
        }
        val variant = file.variantLabel.trim()
        return when {
            variant.isBlank() -> section
            variant.contains(section, ignoreCase = true) -> variant
            else -> "$section · $variant"
        }
    }

    private fun subfolderForSection(section: NxbrewSection): String? = when (section) {
        NxbrewSection.BASE -> null
        NxbrewSection.UPDATE -> "Updates"
        NxbrewSection.DLC -> "DLC"
    }

    fun onCandidateSelected(candidate: DownloadCandidate, context: Context) {
        val game = loadedGame() ?: return
        // Behind a human check: show the page first; the download starts once it offers the file.
        candidate.webPage?.let { step ->
            _picker.value = DownloadPicker.WebPage(candidate, step.pageUrl)
            return
        }
        DownloadCoordinator.startDownload(game, candidate, context, extraLabelFor(candidate.extraName()))
        _picker.value = DownloadPicker.Hidden
    }

    // The source page cleared its check and offered the file: download it with the page's session.
    fun onWebPageDownload(downloadUrl: String, headers: Map<String, String>, context: Context) {
        val game = loadedGame() ?: return
        val page = _picker.value as? DownloadPicker.WebPage ?: return
        val step = page.candidate.webPage ?: return
        val resolved = step.finish(downloadUrl, headers)
        val direct = DownloadCandidate(
            sourceName = page.candidate.sourceName,
            label = page.candidate.label,
            region = page.candidate.region,
            resolve = { resolved },
        )
        DownloadCoordinator.startDownload(game, direct, context, extraLabelFor(page.candidate.extraName()))
        _picker.value = DownloadPicker.Hidden
    }

    // The WebView captured the real file-host link after the user cleared the ad page — unlock it via
    // debrid and download (handled inside the coordinator, shown as "Unlocking link…" then progress).
    // A game split into volumes has one ad page per volume: the dialog moves straight on to the next
    // one, and the download starts once every link is in hand, so it then runs on its own.
    fun onHosterCaptured(hosterUrl: String, context: Context) {
        val game = loadedGame() ?: return
        val unlock = _picker.value as? DownloadPicker.Unlock ?: return
        val captured = unlock.captured + hosterUrl
        if (captured.size < unlock.shortenerUrls.size) {
            _picker.value = unlock.copy(captured = captured)
            return
        }
        DownloadCoordinator.startDownloadFromLinks(game, captured, context, pendingSubfolder, pendingExtraLabel)
        pendingSubfolder = null
        pendingExtraLabel = null
        _picker.value = DownloadPicker.Hidden
    }

    fun onUnlockCancelled() {
        _picker.value = DownloadPicker.Hidden
    }

    fun onBackToSources() {
        val game = loadedGame() ?: return
        pickerJob?.cancel()
        _picker.value = DownloadPicker.Sources(availableSources(game).map { it.first }, sourcesHint(game), extra = extraMode)
    }

    // Back from an NXBrew game's files: return to the game list if the user disambiguated to get here,
    // otherwise to the source list (the single-confident-hit fast path skipped the game list).
    fun onBackFromNxbrewFiles() {
        pickerJob?.cancel()
        val games = lastNxbrewGames
        _picker.value = if (games.size > 1) DownloadPicker.NxbrewGames(games) else sourcesPicker()
    }

    private fun sourcesPicker(): DownloadPicker {
        val game = loadedGame() ?: return DownloadPicker.Hidden
        return DownloadPicker.Sources(availableSources(game).map { it.first }, sourcesHint(game), extra = extraMode)
    }

    fun onDismissPicker() {
        pickerJob?.cancel()
        availabilityJob?.cancel()
        _picker.value = DownloadPicker.Hidden
    }

    // Switch gets real eShop screenshots from titledb. Otherwise: the ones looked up when the page
    // opened (Steam or Wikipedia), then for retro a libretro gameplay snap derived from the exact
    // No-Intro filename (blank/404 ones just don't render).
    private fun screenshotsFor(game: Game, found: List<String>): List<String> {
        if (game.screenshots.isNotEmpty()) return game.screenshots
        val rom = game.sources.firstOrNull()?.resolveUrl?.takeIf { it.isNotBlank() }
        val snap = rom?.let { LibretroThumbnails.snapUrlFromBase(game.platform, it.substringBeforeLast('.')) }
        return (found + listOfNotNull(snap)).distinct()
    }

    // Keyless trailer: a YouTube search the user's YouTube app/browser opens — keeps the app from
    // embedding Google while still getting them to the trailer in one tap.
    private fun trailerUrlFor(game: Game): String {
        val query = "${game.title} ${game.platform.displayName} trailer"
        return "https://www.youtube.com/results?search_query=" + Uri.encode(query)
    }
}

private const val SOURCE_LIST_TIMEOUT_MS = 45_000L
// One NXBrew page: its server can be very slow, and the client itself gives up after 100 s.
private const val NXBREW_STEP_TIMEOUT_MS = 110_000L

// State of the "choose where to download from" sheet.
/** One source's row in Auto's list. [speed] in bytes per second: measured now, or from past downloads. */
data class SourceCheck(
    val source: String,
    val status: Status = Status.CHECKING,
    val sizeBytes: Long? = null,
    val speed: Double? = null,
    val speedFromPast: Boolean = false,
    val testable: Boolean = true,
    val testing: Boolean = false,
    val note: String? = null,
) {
    enum class Status { CHECKING, FOUND, NOT_FOUND, UNREACHABLE }
}

sealed interface DownloadPicker {
    data object Hidden : DownloadPicker
    // Auto: every source checked at once; the player picks one (optionally after a speed test).
    data class Availability(val checks: List<SourceCheck>) : DownloadPicker {
        val anyTestable: Boolean get() = checks.any { it.status == SourceCheck.Status.FOUND && it.testable && !it.testing }
        val testing: Boolean get() = checks.any { it.testing }
        val fastest: String? get() = checks.filter { it.status == SourceCheck.Status.FOUND && it.speed != null }.maxByOrNull { it.speed!! }?.source
    }
    // [hint] surfaces a gentle nudge (e.g. non-debrid Switch users only see Internet Archive).
    // [extra]: opened for updates, DLC or another version — no Auto, the pick downloads alongside.
    data class Sources(val sources: List<String>, val hint: String? = null, val extra: Boolean = false) : DownloadPicker
    data class Loading(val source: String) : DownloadPicker
    data class Candidates(val source: String, val items: List<DownloadCandidate>) : DownloadPicker
    data class Empty(val source: String, val unreachable: Boolean = false) : DownloadPicker
    // NXBrew disambiguation: pick which game (base vs. sequel vs. edition) before its download links.
    data class NxbrewGames(val games: List<NxbrewGame>, val hint: String? = null) : DownloadPicker
    // NXBrew game chosen: its Base / Update / DLC download links, grouped by section.
    data class NxbrewFiles(val game: NxbrewGame, val files: List<NxbrewFile>, val hint: String? = null) : DownloadPicker
    // A DDL pick whose file is behind an ad-shortener: the UI shows a WebView on this URL for one
    // human tap, then captures the file-host link it redirects to.
    data class Unlock(val shortenerUrls: List<String>, val captured: List<String> = emptyList()) : DownloadPicker {
        val current: String get() = shortenerUrls[captured.size]
        val step: Int get() = captured.size + 1
        val steps: Int get() = shortenerUrls.size
    }
    // A source page behind a human check (Vimm's): shown full screen until it offers the file.
    data class WebPage(val candidate: DownloadCandidate, val pageUrl: String) : DownloadPicker
}

sealed interface GameDetailUiState {
    data object Loading : GameDetailUiState
    data class Loaded(
        val game: Game,
        val downloadState: DownloadState = DownloadState.NotStarted,
        val screenshots: List<String> = emptyList(),
        val trailerUrl: String = "",
        // Where Install will look, in Auto's order — shown so it's clear before you press it.
        val sourceNames: List<String> = emptyList(),
        // Updates, DLC and other versions of this game, running or on the device.
        val extras: List<ExtraDownload> = emptyList(),
        // "Updates & DLC" / "More downloads", or null when there's nothing more to offer yet.
        val moreDownloadsLabel: String? = null,
    ) : GameDetailUiState
    data class NotFound(val gameId: String) : GameDetailUiState
    data class Error(val message: String) : GameDetailUiState
}

/** One extra download for a game: an update, DLC or another version. */
data class ExtraDownload(
    val key: String,
    val label: String,
    val state: DownloadState,
    val filename: String? = null,
)
