package com.kayanne.retrocrate.feature.library

import com.kayanne.retrocrate.data.library.FileMatcher
import com.kayanne.retrocrate.data.library.LibraryFile
import com.kayanne.retrocrate.domain.model.Game
import com.kayanne.retrocrate.domain.model.Platform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FileMatcherTest {

    private val catalog = listOf(
        Game(id = "avalanche", title = "1080° Avalanche", platform = Platform.GAMECUBE),
        Game(id = "alttp", title = "The Legend of Zelda: A Link to the Past", platform = Platform.SNES),
        Game(id = "pokemon", title = "Pokémon Stadium", platform = Platform.N64),
        Game(id = "botw", title = "Some Switch Game", platform = Platform.SWITCH, titleId = "01007EF00011E000"),
        Game(id = "smetroid", title = "Super Metroid", platform = Platform.SNES),
    )
    private val matcher = FileMatcher(catalog)

    @Test fun noIntroNameWithRegionTags() = assertEquals("avalanche", matcher.match("1080 Avalanche (US).rvz", Platform.GAMECUBE)?.id)

    @Test fun trailingArticleAndSubtitle() =
        assertEquals("alttp", matcher.match("Legend of Zelda, The - A Link to the Past (USA) [!].sfc", Platform.SNES)?.id)

    @Test fun accentsIgnored() = assertEquals("pokemon", matcher.match("Pokemon Stadium (USA).z64", Platform.N64)?.id)

    @Test fun switchBaseTitleId() = assertEquals("botw", matcher.match("[01007EF00011E000][v1.6.0+2DLC].xci", Platform.SWITCH)?.id)

    @Test fun switchUpdateAndDlcFallBackToBase() {
        assertEquals("botw", matcher.match("Update [01007EF00011E800][v65536].nsp", Platform.SWITCH)?.id)
        assertEquals("botw", matcher.match("DLC [01007EF00011F001].nsp", Platform.SWITCH)?.id)
    }

    @Test fun wrongSystemDoesNotMatch() = assertNull(matcher.match("Super Metroid (USA).gba", Platform.GAME_BOY_ADVANCE))

    @Test fun textFilesAreNeverGames() = assertNull(matcher.match("Super Metroid.txt", Platform.SNES))

    @Test fun recognizedFilesJoinOnDevice() {
        val files = listOf(
            LibraryFile("1080 Avalanche (US).rvz", Platform.GAMECUBE, 1, "u1"),
            LibraryFile("--- TOP 100 SNES GAMES.txt", Platform.SNES, 1, "u2"),
        )
        val state = buildState(setOf(Platform.GAMECUBE, Platform.SNES), files, emptyList(), catalog, emptyList())
        assertEquals(listOf("avalanche"), state.onDevice.map { it.game.id })
        assertEquals(listOf("--- TOP 100 SNES GAMES.txt"), state.otherFiles.map { it.name })
    }
}
