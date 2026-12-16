package com.kayanne.retrocrate.data.source.feed

import android.content.Context
import android.util.Log
import com.kayanne.retrocrate.data.network.HttpClient
import okhttp3.Request
import java.io.File

/**
 * A file the repo's weekly GitHub Actions jobs publish on the `data` branch (popularity.json,
 * series.json). The app keeps the last copy, and asks for a newer one at most every 12 hours with
 * its ETag, so an unchanged file costs one tiny request.
 */
internal class PublishedFeed(private val name: String, private val tag: String) {

    private val url = "https://raw.githubusercontent.com/KayanneProd/RetroCrate/data/$name"

    /** The copy downloaded last time, if any. */
    fun cached(context: Context): String? =
        File(context.filesDir, name).takeIf { it.exists() }?.let { file ->
            runCatching { file.readText() }.onFailure { Log.w(tag, "Cached $name unreadable", it) }.getOrNull()
        }

    /**
     * Downloads the file if the last check is old enough and it changed. [accept] parses the new
     * body and says whether it is worth keeping; only then does it replace the cached copy.
     */
    fun refreshIfDue(context: Context, accept: (String) -> Boolean) {
        val file = File(context.filesDir, name)
        if (file.exists() && System.currentTimeMillis() - file.lastModified() < CHECK_EVERY_MS) return
        val etagFile = File(context.filesDir, "$name.etag")
        val request = Request.Builder()
            .url(url)
            .apply { etagFile.takeIf { it.exists() && file.exists() }?.readText()?.let { header("If-None-Match", it) } }
            .build()
        runCatching {
            HttpClient.get().newCall(request).execute().use { response ->
                when {
                    response.code == 304 -> file.setLastModified(System.currentTimeMillis())
                    response.isSuccessful -> {
                        val body = response.body.string()
                        if (accept(body)) {
                            file.writeText(body)
                            response.header("ETag")?.let { etagFile.writeText(it) }
                        }
                    }
                    else -> Log.w(tag, "$name answered HTTP ${response.code}")
                }
            }
        }.onFailure { Log.w(tag, "$name unreachable; keeping the last one", it) }
    }

    private companion object {
        const val CHECK_EVERY_MS = 3L * 60 * 60 * 1000 // an unchanged file costs one tiny request (ETag), so a fixed or new file arrives within hours
    }
}
