package com.kayanne.retrocrate.ui

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.kayanne.retrocrate.core.designsystem.RetroCrateTheme
import com.kayanne.retrocrate.domain.model.Game
import com.kayanne.retrocrate.domain.model.Platform
import com.kayanne.retrocrate.feature.home.HomeContent
import com.kayanne.retrocrate.feature.home.HomeUiState
import com.kayanne.retrocrate.feature.detail.DownloadPicker
import com.kayanne.retrocrate.feature.detail.GameDetailUiState
import com.kayanne.retrocrate.feature.detail.GamePage
import com.kayanne.retrocrate.core.ui.BackButton
import com.kayanne.retrocrate.domain.model.DownloadState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.kayanne.retrocrate.feature.detail.SourceSheetContent
import com.kayanne.retrocrate.feature.search.SearchActions
import com.kayanne.retrocrate.feature.search.SearchContent
import com.kayanne.retrocrate.feature.search.SearchUiState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.kayanne.retrocrate.navigation.AppChrome
import com.kayanne.retrocrate.navigation.TopLevelDestination
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Drives the real app frame and Home with D-pad presses sent through the activity, the way the
 * Thor delivers them — starting from nothing focused, as after launch.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w854dp-h480dp-land-xxhdpi")
class ControllerNavigationTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun game(id: String, title: String) =
        Game(id = id, title = title, platform = Platform.SNES, releaseYear = 1995, genres = listOf("RPG"), developer = "Dev", description = "A pitch.")

    private val games = (1..8).map { game("g$it", "Game $it") }

    private fun press(code: Int) {
        compose.runOnUiThread {
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        }
        compose.waitForIdle()
    }

    private fun focusedLabel(): String {
        val nodes = compose.onAllNodes(isFocused(), useUnmergedTree = false).fetchSemanticsNodes()
        val node = nodes.firstOrNull() ?: return "<nothing>"
        val config = node.config
        val text = config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }
        val desc = config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString()
        return text ?: desc ?: "<unlabelled>"
    }

    private fun render(onNavigate: (TopLevelDestination) -> Unit = {}) {
        compose.setContent {
            RetroCrateTheme {
                AppChrome(topLevel = TopLevelDestination.HOME, onNavigateTop = onNavigate, onOpenDownloads = {}) { padding ->
                    HomeContent(
                        uiState = HomeUiState(featured = games.take(3), newArrivals = games, popular = (1..8).map { game("p$it", "Popular $it") }),
                        contentPadding = padding,
                        onOpenGame = {}, onInstallGame = {}, onOpenBrowse = { _, _ -> }, onOpenCollections = {},
                        onHeroGame = {}, onShelfGame = {},
                    )
                }
            }
        }
        compose.waitForIdle()
        // The device's first D-pad press takes the window out of touch mode (the system eats that
        // press); requestFocusFromTouch does the same thing here.
        compose.runOnUiThread {
            compose.activity.findViewById<android.view.ViewGroup>(android.R.id.content).getChildAt(0).requestFocusFromTouch()
        }
        compose.waitForIdle()
    }

    @Test
    fun dpadGoesFromTheTabsIntoHomeAndBack() {
        render()
        // Launch: the first press lands on the top bar.
        assertEquals("Home", focusedLabel())
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        // Into the spotlight — whichever of its buttons sits nearest the tab.
        assertTrue(focusedLabel() in listOf("Install", "Details"))
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals("Install", focusedLabel())
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals("Game 1", focusedLabel().substringBefore(","))
        press(KeyEvent.KEYCODE_DPAD_UP)
        assertTrue(focusedLabel() in listOf("Install", "Details"))
        press(KeyEvent.KEYCODE_DPAD_UP)
        assertTrue(focusedLabel() in TopLevelDestination.entries.map { it.label })
    }

    @Test
    fun yGoesStraightToATypingReadySearchField() {
        var searchFocused = false
        var shortcutUsed = false
        compose.setContent {
            RetroCrateTheme {
                var onSearch by remember { mutableStateOf(false) }
                AppChrome(
                    topLevel = if (onSearch) TopLevelDestination.SEARCH else TopLevelDestination.HOME,
                    onNavigateTop = {},
                    onOpenDownloads = {},
                    onSearchShortcut = { shortcutUsed = true; onSearch = true },
                ) { padding ->
                    if (onSearch) {
                        SearchContent(
                            query = "", state = SearchUiState(), recentSearches = emptyList(), contentPadding = padding,
                            actions = SearchActions(), focusField = !searchFocused, onFieldFocused = { searchFocused = true },
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.runOnUiThread {
            compose.activity.findViewById<android.view.ViewGroup>(android.R.id.content).getChildAt(0).requestFocusFromTouch()
        }
        press(KeyEvent.KEYCODE_BUTTON_Y)
        assertTrue(shortcutUsed)
        assertTrue(searchFocused)
        assertEquals("Search games", focusedLabel())
    }

    // The spotlight's pitch line appears nowhere else on the page.
    // (Scrolled right off, it isn't composed at all: counts as far above.)
    private fun heroTop() = compose.onAllNodesWithText("A pitch.").fetchSemanticsNodes().firstOrNull()?.boundsInRoot?.top ?: Float.NEGATIVE_INFINITY

    @Test
    fun upAfterScrollingShowsTheTopOfThePageBeforeTheTabs() {
        render()
        press(KeyEvent.KEYCODE_DPAD_DOWN) // into the spotlight
        val topAtRest = heroTop()
        repeat(3) { press(KeyEvent.KEYCODE_DPAD_DOWN) } // down through the shelves; the page scrolls
        compose.mainClock.advanceTimeBy(1_000)
        assertTrue("page should have scrolled", heroTop() < topAtRest)
        // Back up: the spotlight comes fully back into view before focus reaches the tabs.
        repeat(3) { press(KeyEvent.KEYCODE_DPAD_UP) }
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        assertEquals(topAtRest, heroTop(), 0.5f)
        press(KeyEvent.KEYCODE_DPAD_UP)
        assertTrue(focusedLabel() in TopLevelDestination.entries.map { it.label })
    }

    @Test
    fun dpadPagesTheFeaturedCarousel() {
        render()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        repeat(2) { press(KeyEvent.KEYCODE_DPAD_LEFT) }
        assertEquals("Install", focusedLabel())
        press(KeyEvent.KEYCODE_DPAD_LEFT) // past Install: previous game (wraps to the last)
        compose.mainClock.advanceTimeBy(1_000)
        assertTrue(compose.onAllNodesWithText("Game 3").fetchSemanticsNodes().isNotEmpty())
        assertEquals("Install", focusedLabel())
    }

    @Test
    fun dpadMovesThroughTheSourcePicker() {
        compose.setContent {
            RetroCrateTheme {
                SourceSheetContent(
                    state = DownloadPicker.Sources(listOf("Vimm's Lair", "Internet Archive")),
                    gameTitle = "Super Metroid",
                    onAuto = {}, onSourceSelected = {}, onCandidateSelected = {}, onNxbrewGameSelected = {},
                    onNxbrewFileSelected = {}, onStepBack = {}, onDismiss = {},
                )
            }
        }
        compose.waitForIdle()
        compose.runOnUiThread {
            compose.activity.findViewById<android.view.ViewGroup>(android.R.id.content).getChildAt(0).requestFocusFromTouch()
        }
        compose.waitForIdle()
        val trail = mutableListOf(focusedLabel())
        repeat(3) { press(KeyEvent.KEYCODE_DPAD_DOWN); trail += focusedLabel() }
        assertTrue("trail $trail", trail[0].startsWith("Check every source"))
        assertTrue("trail $trail", trail.any { "Vimm" in it } && trail.any { "Internet Archive" in it })
        press(KeyEvent.KEYCODE_DPAD_UP)
        assertTrue(focusedLabel(), "Vimm" in focusedLabel())
    }

    @Test
    fun dpadDownLeavesTheBackButtonOnTheGamePage() {
        compose.setContent {
            RetroCrateTheme {
                Box(Modifier.fillMaxSize()) {
                    GamePage(
                        state = GameDetailUiState.Loaded(
                            game = game("g1", "Game 1"),
                            downloadState = DownloadState.InProgress(1_000, 2_000),
                            moreDownloadsLabel = "More downloads",
                        ),
                        isWishlisted = false,
                        onInstall = {}, onStop = {}, onToggleWishlist = {}, onOpenDownloads = {},
                        onOpenUrl = {}, onScreenshotClick = {},
                    )
                    BackButton(onBack = {}, modifier = Modifier.align(Alignment.TopStart))
                }
            }
        }
        compose.waitForIdle()
        compose.runOnUiThread {
            compose.activity.findViewById<android.view.ViewGroup>(android.R.id.content).getChildAt(0).requestFocusFromTouch()
        }
        compose.waitForIdle()
        repeat(3) { press(KeyEvent.KEYCODE_DPAD_UP) }
        assertTrue(focusedLabel(), focusedLabel().endsWith("Back"))
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue(focusedLabel(), !focusedLabel().endsWith("Back") && focusedLabel() != "<nothing>")
    }

    @Test
    fun dpadLeftRightWalksTheTabs() {
        render()
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals("Library", focusedLabel())
    }

}
