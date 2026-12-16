package com.kayanne.retrocrate.data.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadKeysTest {
    @Test
    fun extrasGetTheirOwnKeyThatPointsBackToTheGame() {
        val update = DownloadKeys.extra("switch:0100ABC", "Update · v1.0.2")
        val dlc = DownloadKeys.extra("switch:0100ABC", "DLC · Expansion Pass")
        assertNotEquals(update, dlc)
        assertEquals("switch:0100ABC", DownloadKeys.gameId(update))
        assertTrue(DownloadKeys.isExtraOf(dlc, "switch:0100ABC"))
        assertFalse(DownloadKeys.isExtra("switch:0100ABC"))
        assertEquals("switch:0100ABC", DownloadKeys.gameId("switch:0100ABC"))
    }
}
