package com.kayanne.retrocrate.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.kayanne.retrocrate.core.designsystem.RetroCrateTheme
import com.kayanne.retrocrate.core.ui.AmbientBackdrop
import com.kayanne.retrocrate.core.ui.ControllerHints
import com.kayanne.retrocrate.core.ui.GameRail
import com.kayanne.retrocrate.core.ui.Hint
import com.kayanne.retrocrate.domain.model.Game
import com.kayanne.retrocrate.domain.model.Platform
import com.kayanne.retrocrate.feature.home.HeroSpotlight
import com.kayanne.retrocrate.feature.detail.ExtraDownload
import com.kayanne.retrocrate.feature.detail.GameDetailUiState
import com.kayanne.retrocrate.feature.detail.GamePage
import com.kayanne.retrocrate.feature.detail.SourcePanel
import com.kayanne.retrocrate.feature.detail.SourceCheck
import com.kayanne.retrocrate.feature.detail.DownloadPicker
import com.kayanne.retrocrate.data.source.DownloadCandidate
import com.kayanne.retrocrate.core.ui.BackButton
import com.kayanne.retrocrate.feature.library.LibraryContent
import com.kayanne.retrocrate.feature.settings.SettingsContent
import com.kayanne.retrocrate.feature.settings.SettingsSection
import com.kayanne.retrocrate.feature.settings.SettingsValues
import com.kayanne.retrocrate.feature.settings.SettingsActions
import com.kayanne.retrocrate.feature.settings.PlatformFolderRow
import com.kayanne.retrocrate.data.persistence.DebridSettings
import com.kayanne.retrocrate.feature.search.SearchContent
import com.kayanne.retrocrate.feature.search.SearchActions
import com.kayanne.retrocrate.feature.search.SearchUiState
import com.kayanne.retrocrate.feature.library.SavedCollection
import com.kayanne.retrocrate.feature.browse.BrowseContent
import com.kayanne.retrocrate.feature.browse.BrowseUiState
import com.kayanne.retrocrate.domain.model.GameCollection
import com.kayanne.retrocrate.feature.downloads.DownloadsContent
import com.kayanne.retrocrate.feature.downloads.DownloadsUiState
import com.kayanne.retrocrate.feature.downloads.DownloadRow
import com.kayanne.retrocrate.feature.downloads.FinishedRow
import com.kayanne.retrocrate.data.download.DownloadCoordinator
import com.kayanne.retrocrate.data.persistence.DownloadHistoryStore
import com.kayanne.retrocrate.data.library.LibraryFile
import com.kayanne.retrocrate.feature.library.LibrarySort
import com.kayanne.retrocrate.feature.library.LibraryTab
import com.kayanne.retrocrate.feature.library.LibraryUiState
import com.kayanne.retrocrate.feature.library.OwnedGame
import androidx.compose.foundation.layout.PaddingValues
import com.kayanne.retrocrate.domain.model.DownloadState
import com.kayanne.retrocrate.domain.model.Source
import androidx.compose.foundation.background
import com.kayanne.retrocrate.core.designsystem.CrateColors
import com.kayanne.retrocrate.navigation.CrateTopBar
import com.kayanne.retrocrate.navigation.TopLevelDestination
import java.io.File
import org.junit.Before
import com.kayanne.retrocrate.navigation.AppChrome
import com.kayanne.retrocrate.feature.home.HomeContent
import com.kayanne.retrocrate.feature.home.HomeUiState
import org.junit.Rule
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.request.allowHardware
import kotlinx.coroutines.Dispatchers
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders real Compose screens to PNG on the JVM — the "what you'll see on the device" check that
 * pairs with the HTML mockups in design/mockups. Thor main screen: 960×540 dp at 2× = 1920×1080.
 *
 * Art: set RC_ART_DIR to a folder of libretro thumbnails named like `chrono_Named_Boxarts.png`
 * (see design/mockups/games.js for the set). Without it, the typographic art fallback renders.
 *
 * Run: ./gradlew :app:testDebugUnitTest --tests '*ScreenRenderTest*' -Droborazzi.test.record=true
 * Output: app/build/outputs/roborazzi/
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// The Thor main screen: 1920x1080 at ~360 dpi, about 854x480 dp.
@Config(sdk = [34], qualifiers = "w854dp-h480dp-land-360dpi")
class ScreenRenderTest {

    @get:Rule
    val compose = createComposeRule()

    private val artDir = System.getenv("RC_ART_DIR")?.let(::File)?.takeIf { it.isDirectory }

    private fun art(key: String, kind: String = "Boxarts") =
        artDir?.let { File(it, "${key}_Named_$kind.png") }?.takeIf { it.exists() }?.let { "file://${it.absolutePath}" }

    private fun game(key: String, title: String, platform: Platform, year: Int, genre: String, dev: String, pitch: String? = null) =
        Game(
            id = key, title = title, platform = platform, releaseYear = year, genres = listOf(genre), developer = dev,
            description = pitch, boxArtUrl = art(key), screenshots = listOfNotNull(art(key, "Snaps")),
        )

    private val chrono = game(
        "chrono", "Chrono Trigger", Platform.SNES, 1995, "RPG", "Square",
        "A band of unlikely heroes leaps across eras to stop the end of the world. 13 endings, one of the best soundtracks ever written.",
    )
    private val shelf = listOf(
        game("oot", "The Legend of Zelda: Ocarina of Time", Platform.N64, 1998, "Adventure", "Nintendo EAD"),
        game("sotn", "Castlevania: Symphony of the Night", Platform.PS1, 1997, "Action", "Konami"),
        game("smetroid", "Super Metroid", Platform.SNES, 1994, "Action", "Nintendo R&D1"),
        game("sonic2", "Sonic the Hedgehog 2", Platform.GENESIS, 1992, "Platformer", "Sonic Team"),
        game("fusion", "Metroid Fusion", Platform.GAME_BOY_ADVANCE, 2002, "Action", "Nintendo R&D1"),
        game("earthbound", "EarthBound", Platform.SNES, 1995, "RPG", "Ape / HAL"),
        game("sor2", "Streets of Rage 2", Platform.GENESIS, 1992, "Beat 'em up", "Sega"),
    )

    @Composable
    private fun HomeFrame() {
        var backdrop by remember { mutableStateOf<String?>(null) }
        // Behave like the Thor after a D-pad press: buttons are focusable only in keyboard mode.
        val inputMode = LocalInputModeManager.current
        LaunchedEffect(Unit) { inputMode.requestInputMode(InputMode.Keyboard) }
        RetroCrateTheme {
            // The real app frame around the real Home content.
            AppChrome(topLevel = TopLevelDestination.HOME, onNavigateTop = {}, onOpenDownloads = {}) { padding ->
                Box(Modifier.fillMaxSize()) {
                    AmbientBackdrop(imageUrl = backdrop)
                    HomeContent(
                        uiState = HomeUiState(
                            featured = listOf(chrono, shelf[2], shelf[0], shelf[1], shelf[5]),
                            newArrivals = shelf,
                            popular = shelf.reversed(),
                        ),
                        contentPadding = padding,
                        onOpenGame = {}, onInstallGame = {}, onOpenBrowse = { _, _ -> }, onOpenCollections = {},
                        onHeroGame = { backdrop = it.screenshots.firstOrNull() ?: it.boxArtUrl },
                        onShelfGame = { backdrop = it.boxArtUrl },
                    )
                }
            }
        }
    }

    private fun settle() {
        // Let Coil decode off-thread art, then advance a few frames for crossfades/springs.
        repeat(6) {
            Thread.sleep(150)
            compose.mainClock.advanceTimeBy(250)
            compose.waitForIdle()
        }
    }

    @Before
    fun softwareBitmaps() {
        // Robolectric can't draw GPU bitmaps; the device can. Software-only for renders.
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        // Decode on the main thread too: Robolectric's native bitmap code crashes when called from
        // Coil's background decoder threads (JNI "Class not found: java/nio/ShortBuffer").
        SingletonImageLoader.setUnsafe(
            ImageLoader.Builder(context)
                .allowHardware(false)
                .fetcherCoroutineContext(Dispatchers.Main.immediate)
                .decoderCoroutineContext(Dispatchers.Main.immediate)
                .build(),
        )
    }

    @Test
    fun home() {
        compose.mainClock.autoAdvance = false
        compose.setContent { HomeFrame() }
        settle()
        compose.onNodeWithText("Install").requestFocus()
        compose.onNodeWithText("Install").assertIsFocused()
        // Focus pauses the spotlight's timer, so real time can run now (Coil's crossfades need it).
        compose.mainClock.autoAdvance = true
        settle()
        // Coil's crossfade starts on first draw; draw once, let it finish, then capture for real.
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/home.png")
        settle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/home.png")
    }

    @Composable
    private fun GameFrame(download: DownloadState, picker: DownloadPicker? = null, extras: List<ExtraDownload> = emptyList()) {
        val inputMode = LocalInputModeManager.current
        LaunchedEffect(Unit) { inputMode.requestInputMode(InputMode.Keyboard) }
        val metroid = Game(
            id = "smetroid", title = "Super Metroid", platform = Platform.SNES, releaseYear = 1994,
            genres = listOf("Action", "Exploration"), developer = "Nintendo R&D1", publisher = "Nintendo",
            description = "Samus returns to Zebes to recover the last Metroid. A dark, wordless descent " +
                "through a planet that slowly opens up as you find new abilities — the game that " +
                "defined a genre.",
            boxArtUrl = art("smetroid"),
            sources = listOf(Source("v", "Vimm's Lair", "USA", 3_145_728, "")),
        )
        RetroCrateTheme {
            Box(Modifier.fillMaxSize().background(CrateColors.Bg)) {
                GamePage(
                    state = GameDetailUiState.Loaded(
                        game = metroid,
                        downloadState = download,
                        screenshots = listOfNotNull(art("smetroid", "Titles"), art("smetroid", "Snaps")),
                        trailerUrl = "https://example.invalid",
                        sourceNames = listOf("Vimm's Lair", "Internet Archive"),
                        extras = extras,
                        moreDownloadsLabel = if (download is DownloadState.NotStarted) null else "More downloads",
                    ),
                    isWishlisted = false,
                    onInstall = {}, onStop = {}, onToggleWishlist = {}, onOpenDownloads = {},
                    onOpenUrl = {}, onScreenshotClick = {},
                )
                BackButton(onBack = {}, modifier = Modifier.align(Alignment.TopStart))
                ControllerHints(
                    hints = listOf(Hint("A", "Select"), Hint("X", "Wishlist"), Hint("B", "Back")),
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
                if (picker != null) {
                    Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.55f)))
                    SourcePanel(
                        state = picker, gameTitle = "Super Metroid",
                        onAuto = {}, onSourceSelected = {}, onCandidateSelected = {},
                        onNxbrewGameSelected = {}, onNxbrewFileSelected = {}, onStepBack = {},
                        modifier = Modifier.align(Alignment.CenterEnd),
                    )
                }
            }
        }
    }

    private fun renderGame(download: DownloadState, name: String, focus: String, extras: List<ExtraDownload> = emptyList()) {
        compose.setContent { GameFrame(download, extras = extras) }
        settle()
        compose.onNodeWithText(focus).requestFocus()
        settle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
        settle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    @Test
    fun game() = renderGame(DownloadState.NotStarted, "game", "Install")

    // Other screen shapes: the layout follows the screen it's on, not the Thor's.
    @Test
    @Config(qualifiers = "w800dp-h360dp-land-xxhdpi") // a 20:9 phone
    fun gameOnWidePhone() = renderGame(DownloadState.NotStarted, "game-wide-phone", "Install")

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-xhdpi") // a 16:10 tablet
    fun gameOnTablet() = renderGame(DownloadState.NotStarted, "game-tablet", "Install")

    @Test
    fun gameDownloading() = renderGame(
        DownloadState.InProgress(2_202_009, 3_145_728), "game-downloading", "Watch trailer",
        extras = listOf(
            ExtraDownload("smetroid::rev-1", "Rev 1 · Europe", DownloadState.InProgress(1_048_576, 3_145_728)),
            ExtraDownload("smetroid::jp", "Japan", DownloadState.Completed(""), "Super Metroid (Japan).sfc"),
        ),
    )

    @Composable
    private fun LibraryFrame(tab: LibraryTab = LibraryTab.ON_DEVICE) {
        val inputMode = LocalInputModeManager.current
        LaunchedEffect(Unit) { inputMode.requestInputMode(InputMode.Keyboard) }
        val owned = listOf(
            game("sonic2", "Sonic the Hedgehog 2", Platform.GENESIS, 1992, "Platformer", "Sonic Team"),
            game("alttp", "The Legend of Zelda: A Link to the Past", Platform.SNES, 1991, "Adventure", "Nintendo"),
            game("sm64", "Super Mario 64", Platform.N64, 1996, "Platformer", "Nintendo EAD"),
            game("sotc", "Shadow of the Colossus", Platform.PS2, 2005, "Adventure", "Team Ico"),
            game("crash", "Crash Bandicoot", Platform.PS1, 1996, "Platformer", "Naughty Dog"),
            game("goldeneye", "GoldenEye 007", Platform.N64, 1997, "Shooter", "Rare"),
            game("sotn", "Castlevania: Symphony of the Night", Platform.PS1, 1997, "Action", "Konami"),
            game("halo3", "Halo 3", Platform.XBOX_360, 2007, "Shooter", "Bungie"),
            game("mkworld", "Mario Kart World", Platform.SWITCH_2, 2025, "Racing", "Nintendo"),
            game("emerald", "Pokémon Emerald", Platform.GAME_BOY_ADVANCE, 2004, "RPG", "Game Freak"),
        )
        val state = LibraryUiState(
            configuredPlatforms = setOf(Platform.SNES, Platform.N64),
            onDevice = owned.mapIndexed { i, g -> OwnedGame(g, 100L - i, "${g.title}.zip") },
            wishlist = listOf(chrono, shelf[2], shelf[5]),
            otherFiles = listOf(LibraryFile("Chrono Trigger (USA) [hack].sfc", Platform.SNES, 4_194_304, "x")),
            scanned = true,
            collections = listOf(
                SavedCollection(GameCollection("metroid", "Metroid", 4, listOfNotNull(art("smetroid"), art("fusion"))), owned = 2, total = 4),
                SavedCollection(GameCollection("mario", "Super Mario", 23, listOfNotNull(art("smw"), art("sm64"))), owned = 2, total = 23),
                SavedCollection(GameCollection("zelda", "The Legend of Zelda", 14, listOfNotNull(art("alttp"), art("oot"))), owned = 14, total = 14),
                SavedCollection(GameCollection("castlevania", "Castlevania", 18, listOfNotNull(art("sotn"))), owned = 1, total = 18),
                SavedCollection(GameCollection("sonic", "Sonic the Hedgehog", 31, listOfNotNull(art("sonic2"))), owned = 1, total = 31),
            ),
        )
        RetroCrateTheme {
            AppChrome(topLevel = TopLevelDestination.LIBRARY, onNavigateTop = {}, onOpenDownloads = {}) { padding ->
                LibraryContent(
                    state = state, tab = tab, onTab = {}, platform = null, onPlatform = {},
                    sort = LibrarySort.RECENT, onSort = {}, contentPadding = padding,
                    onOpenGame = {}, onOpenFile = {}, onOpenSettings = {}, onOpenHome = {},
                )
            }
        }
    }

    @Test
    fun library() {
        compose.setContent { LibraryFrame() }
        settle()
        compose.onNodeWithContentDescription("Sonic the Hedgehog 2", substring = true).requestFocus()
        settle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/library.png")
        settle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/library.png")
    }

    @Composable
    private fun DownloadsFrame() {
        val inputMode = LocalInputModeManager.current
        LaunchedEffect(Unit) { inputMode.requestInputMode(InputMode.Keyboard) }
        val gb = 1024L * 1024 * 1024
        val sotc = game("sotc", "Shadow of the Colossus", Platform.PS2, 2005, "Adventure", "Team Ico")
        val oot = shelf[0]
        val earthbound = shelf[5]
        val goldeneye = game("goldeneye", "GoldenEye 007", Platform.N64, 1997, "Shooter", "Rare")
        val now = System.currentTimeMillis()
        fun done(g: Game, size: Long, ago: Long) = FinishedRow(
            g, DownloadHistoryStore.Entry(g.id, g.title, g.platform.name, "${g.title}.zip", size, now - ago),
            "content://x/tree/primary%3AROMs%2F${g.platform.name.lowercase()}",
        )
        val state = DownloadsUiState(
            current = DownloadRow(sotc, DownloadState.InProgress((1.3 * gb).toLong(), (2.1 * gb).toLong()), DownloadCoordinator.DownloadInfo("sotc.iso", (2.1 * gb).toLong())),
            upNext = listOf(
                DownloadRow(earthbound, DownloadState.Queued(1), DownloadCoordinator.DownloadInfo("eb.zip", 4L * 1024 * 1024)),
                DownloadRow(oot, DownloadState.Queued(2), DownloadCoordinator.DownloadInfo("oot.zip", 32L * 1024 * 1024)),
                DownloadRow(goldeneye, DownloadState.Failed("Couldn't reach Vimm's Lair")),
            ),
            finished = listOf(
                done(shelf[1], 540L * 1024 * 1024, 3_600_000),
                done(shelf[2], 3L * 1024 * 1024, 90_000_000),
                done(shelf[3], 1L * 1024 * 1024, 400_000_000),
            ),
        )
        RetroCrateTheme { DownloadsContent(state, onBack = {}, onOpenGame = { _, _ -> }, onCancel = {}) }
    }

    @Test
    fun downloads() {
        compose.setContent { DownloadsFrame() }
        settle()
        compose.onNodeWithText("Stop").requestFocus()
        settle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/downloads.png")
        settle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/downloads.png")
    }

    @Test
    fun libraryCollections() {
        compose.setContent { LibraryFrame(LibraryTab.COLLECTIONS) }
        settle()
        compose.onNodeWithText("Metroid").requestFocus()
        settle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/library-collections.png")
        settle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/library-collections.png")
    }

    @Test
    fun collection() {
        val members = listOf(
            game("smetroid", "Super Metroid", Platform.SNES, 1994, "Action", "Nintendo R&D1"),
            game("fusion", "Metroid Fusion", Platform.GAME_BOY_ADVANCE, 2002, "Action", "Nintendo R&D1"),
            Game(id = "zm", title = "Metroid: Zero Mission", platform = Platform.GAME_BOY_ADVANCE, releaseYear = 2004),
            Game(id = "prime", title = "Metroid Prime", platform = Platform.GAMECUBE, releaseYear = 2002),
        )
        compose.setContent {
            val inputMode = LocalInputModeManager.current
            LaunchedEffect(Unit) { inputMode.requestInputMode(InputMode.Keyboard) }
            RetroCrateTheme {
                BrowseContent(
                    BrowseUiState(
                        title = "Metroid", games = members, loaded = true, collectionId = "metroid",
                        isSaved = true, ownedCount = 2, nextToGet = members[2],
                    ),
                    onBack = {}, onOpenGame = {}, onToggleSaved = {},
                )
            }
        }
        settle()
        compose.onNodeWithText("Saved to Library").requestFocus()
        settle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/collection.png")
        settle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/collection.png")
    }

    @Composable
    private fun SearchFrame(query: String, state: SearchUiState) {
        val inputMode = LocalInputModeManager.current
        LaunchedEffect(Unit) { inputMode.requestInputMode(InputMode.Keyboard) }
        RetroCrateTheme {
            AppChrome(topLevel = TopLevelDestination.SEARCH, onNavigateTop = {}, onOpenDownloads = {}) { padding ->
                SearchContent(
                    query = query, state = state,
                    recentSearches = listOf("metroid", "chrono trigger", "castlevania", "sonic"),
                    contentPadding = padding, actions = SearchActions(),
                )
            }
        }
    }

    private val searchFacets = SearchUiState(
        availablePlatforms = listOf(Platform.NES, Platform.SNES, Platform.N64, Platform.GAMECUBE, Platform.GAME_BOY_ADVANCE, Platform.GENESIS, Platform.PS1, Platform.PS2, Platform.PS3, Platform.XBOX_360, Platform.SWITCH, Platform.SWITCH_2),
        availableGenres = listOf("Action", "Adventure", "Fighting", "Platformer", "Puzzle", "Racing", "RPG", "Shooter", "Sports", "Strategy"),
        catalogSize = 18204,
    )

    @Test
    fun searchStart() {
        compose.setContent { SearchFrame("", searchFacets) }
        settle()
        compose.onNodeWithContentDescription("Search for metroid").requestFocus()
        settle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/search.png")
        settle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/search.png")
    }

    @Test
    fun searchResults() {
        val results = listOf(
            game("smetroid", "Super Metroid", Platform.SNES, 1994, "Action", "Nintendo R&D1"),
            game("fusion", "Metroid Fusion", Platform.GAME_BOY_ADVANCE, 2002, "Action", "Nintendo R&D1"),
            Game(id = "zm", title = "Metroid: Zero Mission", platform = Platform.GAME_BOY_ADVANCE, releaseYear = 2004),
            Game(id = "prime", title = "Metroid Prime", platform = Platform.GAMECUBE, releaseYear = 2002),
            Game(id = "nes", title = "Metroid", platform = Platform.NES, releaseYear = 1986),
            Game(id = "m2", title = "Metroid II: Return of Samus", platform = Platform.GAME_BOY, releaseYear = 1991),
        )
        val state = searchFacets.copy(
            submittedQuery = "metroid", hasFilter = true, results = results,
            collections = listOf(GameCollection("metroid", "Metroid", 11, listOfNotNull(art("smetroid"), art("fusion")))),
        )
        compose.setContent { SearchFrame("metroid", state) }
        settle()
        compose.onNodeWithContentDescription("Super Metroid", substring = true).requestFocus()
        settle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/search-results.png")
        settle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/search-results.png")
    }

    @Composable
    private fun SettingsFrame(section: SettingsSection) {
        val inputMode = LocalInputModeManager.current
        LaunchedEffect(Unit) { inputMode.requestInputMode(InputMode.Keyboard) }
        val folders = listOf(Platform.NES, Platform.SNES, Platform.N64, Platform.GAMECUBE, Platform.GAME_BOY_ADVANCE, Platform.GENESIS, Platform.PS1, Platform.PS2)
            .map { p ->
                val set = p in setOf(Platform.SNES, Platform.N64, Platform.PS1)
                PlatformFolderRow(p, if (set) "content://x/tree/primary%3AROMs%2F${p.name.lowercase()}" else null)
            }
        RetroCrateTheme {
            AppChrome(topLevel = TopLevelDestination.SETTINGS, onNavigateTop = {}, onOpenDownloads = {}) { padding ->
                SettingsContent(
                    section = section, onSection = {},
                    values = SettingsValues(folders, uiSounds = true, scrollHaptics = false, debrid = DebridSettings(realDebridApiKey = "ABCD1234EF56"), version = "2.0.1"),
                    actions = SettingsActions(), contentPadding = padding,
                )
            }
        }
    }

    private fun renderSettings(section: SettingsSection, name: String, focus: () -> Unit) {
        compose.setContent { SettingsFrame(section) }
        settle()
        focus()
        settle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    @Test
    fun settingsFolders() = renderSettings(SettingsSection.FOLDERS, "settings") {
        compose.onAllNodesWithText("Change")[0].requestFocus()
    }

    @Test
    fun settingsInterface() = renderSettings(SettingsSection.INTERFACE, "settings-interface") {
        compose.onNodeWithText("Navigation sounds").requestFocus()
    }

    @Test
    fun settingsDebrid() = renderSettings(SettingsSection.DEBRID, "settings-debrid") {
        compose.onNodeWithContentDescription("Premiumize API key").requestFocus()
    }

    private fun renderPicker(picker: DownloadPicker, name: String, focus: String) {
        compose.setContent { GameFrame(DownloadState.NotStarted, picker) }
        settle()
        compose.onNodeWithContentDescription(focus, substring = true).requestFocus()
        settle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
        settle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    @Test
    fun pickerAvailability() = renderPicker(
        DownloadPicker.Availability(
            listOf(
                SourceCheck("Vimm's Lair", SourceCheck.Status.NOT_FOUND),
                SourceCheck("Debrid", SourceCheck.Status.FOUND, sizeBytes = 6_400_000_000, speed = 2_400_000.0, speedFromPast = true),
                SourceCheck("Internet Archive", SourceCheck.Status.FOUND, sizeBytes = 6_400_000_000, speed = 18_900_000.0),
                SourceCheck("NXBrew (DDL)", SourceCheck.Status.UNREACHABLE, testable = false),
            ),
        ),
        "picker-availability", "Internet Archive",
    )

    @Test
    fun pickerSources() = renderPicker(
        DownloadPicker.Sources(listOf("Vimm's Lair", "Internet Archive"), hint = null),
        "picker", "Check every source",
    )

    @Test
    fun pickerFiles() = renderPicker(
        DownloadPicker.Candidates(
            "Vimm's Lair",
            listOf(
                DownloadCandidate("Vimm's Lair", "Super Metroid (Japan, USA)", "USA", 3_145_728, null) { null },
                DownloadCandidate("Vimm's Lair", "Super Metroid (Europe)", "Europe", 3_145_728, null) { null },
                DownloadCandidate("Vimm's Lair", "Super Metroid (Japan, USA) (Rev 1)", "USA", 3_145_728, null) { null },
            ),
        ),
        "picker-files", "Super Metroid (Japan, USA). USA",
    )
}
