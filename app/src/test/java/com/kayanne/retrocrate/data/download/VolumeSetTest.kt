package com.kayanne.retrocrate.data.download

import net.sf.sevenzipjbinding.ExtractOperationResult
import net.sf.sevenzipjbinding.SevenZip
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.FileChannel

// Real split archives (made with RAR 7, 7-Zip and split(1); see test resources "volumes"), opened
// with the real 7-Zip engine. Each holds Game.nsp, also kept alongside for comparison.
class VolumeSetTest {

    companion object {
        @BeforeClass
        @JvmStatic
        fun engine() {
            SevenZip.initSevenZipFromPlatformJAR()
        }
    }

    private val dir = File(requireNotNull(javaClass.classLoader?.getResource("volumes")).toURI())
    private val expected = File(dir, "Game.nsp").readBytes()
    private val opened = ArrayList<FileChannel>()

    private fun channelFor(name: String): FileChannel? =
        File(dir, name).takeIf { it.exists() }?.let { RandomAccessFile(it, "r").channel.also(opened::add) }

    private fun extractOnlyItem(result: VolumeSet.Opened): ByteArray {
        val archive = (result as VolumeSet.Opened.Archive).archive
        try {
            val item = archive.simpleInterface.archiveItems.single { !it.isFolder }
            assertEquals("Game.nsp", item.path)
            val out = ByteArrayOutputStream()
            assertEquals(ExtractOperationResult.OK, item.extractSlow { out.write(it); it.size })
            return out.toByteArray()
        } finally {
            archive.close()
            opened.forEach { it.close() }
        }
    }

    @Test
    fun `a RAR set split into parts opens as one archive, whatever order the parts arrived in`() {
        val names = listOf("Game.part3.rar", "Game.part1.rar", "Game.part2.rar")
        assertArrayEquals(expected, extractOnlyItem(VolumeSet.open(names, ::channelFor)))
    }

    @Test
    fun `a 7z split into numbered pieces opens as one archive`() {
        val names = listOf("Seven.7z.001", "Seven.7z.002", "Seven.7z.003")
        val result = VolumeSet.open(names, ::channelFor)
        assertEquals("Seven.7z", (result as VolumeSet.Opened.Archive).name)
        assertArrayEquals(expected, extractOnlyItem(result))
    }

    @Test
    fun `a game file split into numbered pieces joins back into the file`() {
        val names = listOf("Raw.nsp.002", "Raw.nsp.001", "Raw.nsp.003")
        val result = VolumeSet.open(names, ::channelFor)
        assertTrue(result is VolumeSet.Opened.Joined)
        result as VolumeSet.Opened.Joined
        assertEquals("Raw.nsp", result.name)
        val out = ByteArrayOutputStream()
        result.channels.forEach { ch -> out.write(ByteArray(ch.size().toInt()).also { ch.read(java.nio.ByteBuffer.wrap(it), 0) }) }
        opened.forEach { it.close() }
        assertArrayEquals(expected, out.toByteArray())
    }

    @Test
    fun `the joined stream reads across piece boundaries`() {
        val channels = listOf("Raw.nsp.001", "Raw.nsp.002", "Raw.nsp.003").map { channelFor(it)!! }
        val stream = VolumeSet.ConcatInStream(channels)
        stream.seek(25_600L - 10, net.sf.sevenzipjbinding.ISeekableStream.SEEK_SET)
        val buf = ByteArray(30)
        assertEquals(30, stream.read(buf))
        assertArrayEquals(expected.copyOfRange(25_590, 25_620), buf)
        opened.forEach { it.close() }
    }
}
