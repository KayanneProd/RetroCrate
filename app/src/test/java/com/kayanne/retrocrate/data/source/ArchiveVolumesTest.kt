package com.kayanne.retrocrate.data.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArchiveVolumesTest {

    @Test
    fun `recognizes the archivers' volume names`() {
        assertEquals(ArchiveVolumes.Volume("zelda totk", 2, ArchiveVolumes.Kind.RAR_PARTS), ArchiveVolumes.of("Zelda TotK.part02.rar"))
        assertEquals(1, ArchiveVolumes.of("x.r00")?.index)
        assertEquals(0, ArchiveVolumes.of("x.rar")?.index)
        assertEquals(ArchiveVolumes.Kind.SPLIT, ArchiveVolumes.of("Game.nsp.001")?.kind)
        assertNull(ArchiveVolumes.of("Game.nsp"))
        assertNull(ArchiveVolumes.of("Game.7z"))
    }

    @Test
    fun `finds a picked volume's whole set in order, and leaves a lone archive alone`() {
        val files = listOf("Game.part2.rar", "readme.txt", "Game.part10.rar", "Game.part1.rar", "Other.part1.rar")
        assertEquals(listOf("Game.part1.rar", "Game.part2.rar", "Game.part10.rar"), ArchiveVolumes.setOf("Game.part2.rar", files) { it })
        assertEquals(listOf("Solo.rar"), ArchiveVolumes.setOf("Solo.rar", listOf("Solo.rar", "x.nsp")) { it })
        assertEquals(listOf("Old.rar", "Old.r00", "Old.r01"), ArchiveVolumes.setOf("Old.r00", listOf("Old.r01", "Old.rar", "Old.r00")) { it })
    }

    @Test
    fun `a set needs every name to be a distinct volume of one set`() {
        assertTrue(ArchiveVolumes.isSet(listOf("a.part1.rar", "a.part2.rar")))
        assertFalse(ArchiveVolumes.isSet(listOf("a.part1.rar", "b.part2.rar")))
        assertFalse(ArchiveVolumes.isSet(listOf("a.part1.rar")))
        assertTrue(ArchiveVolumes.isSplit(listOf("g.nsp.001", "g.nsp.002")))
        assertEquals("g.nsp", ArchiveVolumes.joinedName("g.nsp.001"))
        assertEquals("Game.rar", ArchiveVolumes.setDisplayName("Game.part3.rar"))
        assertEquals("Game.7z", ArchiveVolumes.setDisplayName("Game.7z.002"))
        assertEquals("Game.nsp", ArchiveVolumes.setDisplayName("Game.nsp"))
    }
}
