package com.kayanne.retrocrate.data.download

import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.Source
import okio.Timeout
import okio.buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

class ParallelRangeInputStreamTest {

    private val file = Random(7).nextBytes(5 * 1024 * 1024 + 12_345)
    private val request = Request.Builder().url("https://files.example/game.iso").build()

    // A host that serves byte ranges of [file]. [dropEvery]: every Nth request's body breaks off
    // halfway, the way a connection drops on a handheld going to sleep.
    private fun host(dropEvery: Int = 0, requests: AtomicInteger = AtomicInteger()) = OkHttpClient.Builder()
        .addInterceptor(Interceptor { chain ->
            val n = requests.incrementAndGet()
            val range = chain.request().header("Range")!!
            val (from, to) = Regex("bytes=(\\d+)-(\\d+)").find(range)!!.destructured
            val slice = file.copyOfRange(from.toInt(), to.toInt() + 1)
            val body = if (dropEvery > 0 && n % dropEvery == 0) {
                BrokenBody(slice.copyOf(slice.size / 2)).asBody()
            } else {
                slice.toResponseBody()
            }
            Response.Builder()
                .request(chain.request()).protocol(Protocol.HTTP_1_1).code(206).message("Partial Content")
                .header("Content-Range", "bytes $from-$to/${file.size}")
                .body(body)
                .build()
        })
        .build()

    @Test
    fun `parts arrive in order as one stream, whatever order they finish in`() {
        val stream = ParallelRangeInputStream(
            client = host(), request = request, total = file.size.toLong(), validator = null,
            connections = 3, isCancelled = { false }, waitBeforeRetry = {}, partSize = 256 * 1024,
        )
        assertArrayEquals(file, stream.use { it.readBytes() })
    }

    @Test
    fun `a part whose connection drops picks up where it stopped`() {
        val retries = AtomicInteger()
        val stream = ParallelRangeInputStream(
            client = host(dropEvery = 3), request = request, total = file.size.toLong(), validator = null,
            connections = 4, isCancelled = { false }, waitBeforeRetry = { retries.incrementAndGet() },
            partSize = 512 * 1024,
        )
        assertArrayEquals(file, stream.use { it.readBytes() })
        assertTrue("some parts should have had to retry", retries.get() > 0)
    }

    @Test
    fun `cancelling stops the download`() {
        var cancelled = false
        val stream = ParallelRangeInputStream(
            client = host(), request = request, total = file.size.toLong(), validator = null,
            connections = 2, isCancelled = { cancelled }, waitBeforeRetry = {}, partSize = 256 * 1024,
        )
        val first = ByteArray(1000)
        assertEquals(1000, stream.read(first, 0, 1000))
        cancelled = true
        val failed = runCatching { while (stream.read(first) >= 0) Unit }.exceptionOrNull()
        assertTrue(failed is IOException)
    }

    // A body that delivers its bytes, then fails as a dropped connection does.
    private class BrokenBody(private val bytes: ByteArray) {
        fun asBody() = object : okhttp3.ResponseBody() {
            override fun contentType() = null
            override fun contentLength() = -1L
            override fun source() = object : Source {
                private val buffer = Buffer().write(bytes)
                override fun read(sink: Buffer, byteCount: Long): Long {
                    if (buffer.size == 0L) throw IOException("connection reset")
                    return buffer.read(sink, byteCount)
                }
                override fun timeout() = Timeout.NONE
                override fun close() {}
            }.buffer()
        }
    }
}
