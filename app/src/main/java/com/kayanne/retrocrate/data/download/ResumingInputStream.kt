package com.kayanne.retrocrate.data.download

import java.io.IOException
import java.io.InputStream

/**
 * A download stream that survives the connection dropping.
 *
 * Turning the screen off, the Wi-Fi roaming, or the router hiccupping can cut a multi-GB transfer
 * mid-read. Instead of failing (and making the player start over), this waits, reopens the
 * transfer at the byte it stopped on and carries on, so everything reading it (the archive
 * extractors, the progress counter) never notices.
 *
 * [reopen] gets the offset to continue from and returns the new stream, returns null when the
 * server can't continue from there (the original error is then thrown), or throws an IOException
 * when it's still offline (counts as another failed attempt). [maxRetries] counts consecutive
 * failures: any byte read in between resets it, so a long download can survive many separate drops.
 */
internal class ResumingInputStream(
    initial: InputStream,
    private val maxRetries: Int = 8,
    private val isCancelled: () -> Boolean,
    private val waitBeforeRetry: (attempt: Int) -> Unit,
    private val onResumed: (offset: Long) -> Unit = {},
    private val reopen: (offset: Long) -> InputStream?,
) : InputStream() {

    private var current: InputStream = initial
    private var position = 0L
    private var failures = 0

    override fun read(): Int {
        val one = ByteArray(1)
        while (true) {
            val n = read(one, 0, 1)
            if (n < 0) return -1
            if (n == 1) return one[0].toInt() and 0xFF
        }
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        while (true) {
            val n = try {
                current.read(b, off, len)
            } catch (e: IOException) {
                recover(e)
                continue
            }
            if (n > 0) {
                position += n
                failures = 0
            }
            return n
        }
    }

    private fun recover(original: IOException) {
        var lastError = original
        while (true) {
            if (isCancelled() || failures >= maxRetries) throw lastError
            failures++
            runCatching { current.close() }
            waitBeforeRetry(failures)
            if (isCancelled()) throw lastError
            val next = try {
                reopen(position)
            } catch (e: IOException) {
                lastError = e
                continue
            } ?: throw original
            current = next
            onResumed(position)
            return
        }
    }

    override fun available(): Int = runCatching { current.available() }.getOrDefault(0)

    override fun close() = current.close()
}
