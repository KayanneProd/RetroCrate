package com.kayanne.retrocrate.data.download

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream

class ResumingInputStreamTest {

    private val data = ByteArray(10_000) { (it % 251).toByte() }

    /** Serves [data] from [offset], then throws after [failAfter] bytes (like a dropped socket). */
    private fun flaky(offset: Int, failAfter: Int): InputStream = object : InputStream() {
        private var pos = offset
        private var served = 0
        override fun read(): Int = throw UnsupportedOperationException()
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (pos >= data.size) return -1
            if (served >= failAfter) throw IOException("connection reset")
            val n = minOf(len, data.size - pos, failAfter - served)
            System.arraycopy(data, pos, b, off, n)
            pos += n
            served += n
            return n
        }
    }

    @Test
    fun continuesFromTheExactByteAfterEachDrop() {
        val offsets = mutableListOf<Long>()
        val stream = ResumingInputStream(
            initial = flaky(0, failAfter = 3_000),
            isCancelled = { false },
            waitBeforeRetry = {},
            reopen = { offset -> offsets += offset; flaky(offset.toInt(), failAfter = 3_000) },
        )
        assertArrayEquals(data, stream.readBytes())
        assertEquals(listOf(3_000L, 6_000L, 9_000L), offsets)
    }

    @Test
    fun keepsWaitingWhileStillOffline() {
        var attempts = 0
        val stream = ResumingInputStream(
            initial = flaky(0, failAfter = 500),
            isCancelled = { false },
            waitBeforeRetry = {},
            reopen = { offset ->
                attempts++
                if (attempts < 4) throw IOException("no network") else ByteArrayInputStream(data, offset.toInt(), data.size)
            },
        )
        assertArrayEquals(data, stream.readBytes())
        assertEquals(4, attempts)
    }

    @Test
    fun givesUpAfterTooManyFailuresInARow() {
        val stream = ResumingInputStream(
            initial = flaky(0, failAfter = 100),
            maxRetries = 3,
            isCancelled = { false },
            waitBeforeRetry = {},
            reopen = { throw IOException("no network") },
        )
        assertThrows(IOException::class.java) { stream.readBytes() }
    }

    @Test
    fun failsWhenTheServerCantResume() {
        val stream = ResumingInputStream(
            initial = flaky(0, failAfter = 100),
            isCancelled = { false },
            waitBeforeRetry = {},
            reopen = { null },
        )
        val error = assertThrows(IOException::class.java) { stream.readBytes() }
        assertEquals("connection reset", error.message)
    }

    @Test
    fun aStoppedDownloadIsNeverRetried() {
        var reopened = false
        val stream = ResumingInputStream(
            initial = flaky(0, failAfter = 100),
            isCancelled = { true },
            waitBeforeRetry = {},
            reopen = { reopened = true; null },
        )
        assertThrows(IOException::class.java) { stream.readBytes() }
        assertEquals(false, reopened)
    }
}
