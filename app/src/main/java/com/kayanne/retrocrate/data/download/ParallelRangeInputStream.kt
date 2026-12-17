package com.kayanne.retrocrate.data.download

import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * One file read over several connections at once, handed out in order as one ordinary stream.
 *
 * Many hosts cap each connection rather than each person: the Internet Archive serves one PS3 disc
 * at under 1 MB/s on a single connection and many times that across four. This fetches consecutive
 * parts of the file in parallel ([connections] at a time, a few parts ahead), and whatever reads
 * it (the archive extractors, the progress counter) sees the bytes in order, as if from one
 * connection. Memory stays bounded: only the parts in flight and the ones waiting are held.
 *
 * Each part survives the connection dropping on its own, retrying from the byte it stopped at,
 * like [ResumingInputStream]. [request] must point at the file itself (any redirect already
 * followed), and the host must have answered a byte-range request with 206.
 */
internal class ParallelRangeInputStream(
    private val client: OkHttpClient,
    private val request: Request,
    private val total: Long,
    private val validator: String?,
    private val connections: Int,
    private val isCancelled: () -> Boolean,
    private val waitBeforeRetry: (attempt: Int) -> Unit,
    private val partSize: Long = DEFAULT_PART_SIZE,
    private val maxRetries: Int = 8,
) : InputStream() {

    private val partCount = ((total + partSize - 1) / partSize).toInt()
    // Enough parts ahead that every connection stays busy while the reader catches up.
    private val ahead = connections + 2
    private val pool = Executors.newFixedThreadPool(connections) { r -> Thread(r, "download-part").apply { isDaemon = true } }
    private val pending = ArrayDeque<Future<ByteArray>>()
    private val calls: MutableSet<Call> = ConcurrentHashMap.newKeySet()
    private var nextPart = 0
    private var current = ByteArray(0)
    private var position = 0
    @Volatile private var closed = false

    init {
        schedule()
    }

    private fun schedule() {
        while (pending.size < ahead && nextPart < partCount) {
            val index = nextPart++
            pending.addLast(pool.submit<ByteArray> { fetch(index) })
        }
    }

    private fun fetch(index: Int): ByteArray {
        val start = index * partSize
        val end = minOf(total, start + partSize) - 1
        val part = ByteArray((end - start + 1).toInt())
        var got = 0
        var failures = 0
        while (got < part.size) {
            if (closed || isCancelled()) throw IOException("Cancelled")
            val before = got
            try {
                val ranged = request.newBuilder()
                    .header("Range", "bytes=${start + got}-$end")
                    .apply { if (validator != null) header("If-Range", validator) }
                    .build()
                val call = client.newCall(ranged)
                calls.add(call)
                try {
                    call.execute().use { response ->
                        val from = response.header("Content-Range")
                            ?.let { Regex("bytes (\\d+)-").find(it)?.groupValues?.get(1)?.toLongOrNull() }
                        if (response.code != 206 || from != start + got) {
                            val retryable = response.code == 408 || response.code == 429 || response.code >= 500
                            if (!retryable) throw PartRefused("HTTP ${response.code} for bytes ${start + got}-$end")
                            throw IOException("HTTP ${response.code} for a part")
                        }
                        val body = response.body.byteStream()
                        while (got < part.size) {
                            val n = body.read(part, got, part.size - got)
                            if (n < 0) break
                            got += n
                        }
                    }
                } finally {
                    calls.remove(call)
                }
                if (got < part.size) throw IOException("Part ended early at ${start + got} of $end")
            } catch (e: PartRefused) {
                throw e
            } catch (e: IOException) {
                if (closed || isCancelled()) throw e
                if (got > before) failures = 0
                if (++failures > maxRetries) throw e
                waitBeforeRetry(failures)
            }
        }
        return part
    }

    override fun read(): Int {
        val one = ByteArray(1)
        while (true) {
            val n = read(one, 0, 1)
            if (n < 0) return -1
            if (n == 1) return one[0].toInt() and 0xFF
        }
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        if (position >= current.size) {
            val next = pending.removeFirstOrNull() ?: return -1
            current = await(next)
            position = 0
            schedule()
        }
        val n = minOf(len, current.size - position)
        System.arraycopy(current, position, b, off, n)
        position += n
        return n
    }

    // Waits for the next part in order, noticing a cancel within half a second.
    private fun await(part: Future<ByteArray>): ByteArray {
        while (true) {
            if (closed || isCancelled()) {
                close()
                throw IOException("Cancelled")
            }
            try {
                return part.get(500, TimeUnit.MILLISECONDS)
            } catch (_: TimeoutException) {
                continue
            } catch (e: ExecutionException) {
                close()
                throw e.cause as? IOException ?: IOException(e.cause)
            }
        }
    }

    override fun available(): Int = current.size - position

    override fun close() {
        if (closed) return
        closed = true
        calls.forEach { runCatching { it.cancel() } }
        pending.forEach { it.cancel(true) }
        pending.clear()
        pool.shutdownNow()
    }

    private class PartRefused(message: String) : IOException(message)

    companion object {
        // Large enough that a request's round trip is small next to its transfer; small enough that
        // the parts held in memory stay a few tens of MB.
        const val DEFAULT_PART_SIZE = 4L shl 20
    }
}
