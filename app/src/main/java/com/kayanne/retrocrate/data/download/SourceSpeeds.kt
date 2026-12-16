package com.kayanne.retrocrate.data.download

import android.content.Context

/**
 * How fast each source has actually delivered games on this device, remembered between launches.
 *
 * Used to choose between sources that have the same game: a host that can't be speed-tested
 * without it counting as a download (one allowed at a time) is judged by what it really did last
 * time. A running average, so one slow evening doesn't condemn a source for good.
 */
object SourceSpeeds {

    private const val PREFS = "source_speeds"
    // Small files measure the round trip, not the transfer; only downloads big enough to say
    // something about a source's speed count.
    private const val MIN_BYTES = 8L shl 20
    // Weight of the newest download in the running average.
    private const val NEWEST_WEIGHT = 0.4

    /** Bytes per second this source delivered, on average, or null if it hasn't been measured. */
    fun of(context: Context, site: String): Double? =
        prefs(context).getFloat(site, -1f).takeIf { it > 0f }?.toDouble()

    fun record(context: Context, site: String, bytes: Long, elapsedNanos: Long) {
        if (bytes < MIN_BYTES || elapsedNanos <= 0) return
        val speed = bytes / (elapsedNanos / 1e9)
        val average = of(context, site)?.let { it + NEWEST_WEIGHT * (speed - it) } ?: speed
        prefs(context).edit().putFloat(site, average.toFloat()).apply()
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
