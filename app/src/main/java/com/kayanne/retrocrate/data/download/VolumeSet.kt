package com.kayanne.retrocrate.data.download

import com.kayanne.retrocrate.data.source.ArchiveVolumes
import net.sf.sevenzipjbinding.IArchiveOpenCallback
import net.sf.sevenzipjbinding.IArchiveOpenVolumeCallback
import net.sf.sevenzipjbinding.IInArchive
import net.sf.sevenzipjbinding.IInStream
import net.sf.sevenzipjbinding.ISeekableStream
import net.sf.sevenzipjbinding.PropID
import net.sf.sevenzipjbinding.SevenZip
import net.sf.sevenzipjbinding.SevenZipException
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

// Opens a downloaded multi-volume set as one archive. No Android here, so it's tested on the JVM
// against real archives. RAR volumes are handed to the 7-Zip engine one by one as it asks for them
// by name; a byte split (.001, .002) is read as one joined stream, which is either an archive
// (Game.7z.001) or the game file itself (Game.nsp.001).
internal object VolumeSet {

    sealed interface Opened {
        // An archive spanning the volumes; the caller extracts from it and closes it.
        class Archive(val archive: IInArchive, val name: String) : Opened
        // The pieces are the file itself, to be written back to back.
        class Joined(val name: String, val channels: List<FileChannel>) : Opened
    }

    // [names] are the volumes' real file names; [channelFor] opens one by name (null if it isn't
    // part of the download). Channels stay open until the caller is done; it owns closing them.
    fun open(names: List<String>, channelFor: (String) -> FileChannel?): Opened {
        val ordered = ArchiveVolumes.ordered(names)
        if (ArchiveVolumes.isSplit(ordered)) {
            val joinedName = ArchiveVolumes.joinedName(ordered.first())
            val channels = ordered.map { channelFor(it) ?: throw IOException("Missing volume $it") }
            val archive = runCatching { SevenZip.openInArchive(null, ConcatInStream(channels)) }.getOrNull()
            return if (archive != null) Opened.Archive(archive, joinedName) else Opened.Joined(joinedName, channels)
        }
        val first = ordered.first()
        val callback = VolumeCallback(first) { requested ->
            channelFor(requested.substringAfterLast('/').substringAfterLast('\\'))?.let { ChannelInStream(it) }
        }
        val stream = callback.getStream(first) ?: throw IOException("Missing volume $first")
        return Opened.Archive(SevenZip.openInArchive(null, stream, callback), first)
    }

    // Hands the 7-Zip engine each volume of a set when it asks for it by name.
    private class VolumeCallback(
        private var currentName: String,
        private val opener: (String) -> IInStream?,
    ) : IArchiveOpenVolumeCallback, IArchiveOpenCallback {
        override fun getProperty(propID: PropID): Any? = if (propID == PropID.NAME) currentName else null

        override fun getStream(filename: String): IInStream? {
            val stream = opener(filename) ?: return null
            currentName = filename
            return stream
        }

        override fun setTotal(files: Long?, bytes: Long?) {}
        override fun setCompleted(files: Long?, bytes: Long?) {}
    }

    // One file as a seekable stream for the engine. Each volume gets its own, so their positions
    // don't interfere.
    class ChannelInStream(private val channel: FileChannel) : IInStream {
        private var position = 0L

        override fun seek(offset: Long, seekOrigin: Int): Long {
            position = when (seekOrigin) {
                ISeekableStream.SEEK_SET -> offset
                ISeekableStream.SEEK_CUR -> position + offset
                ISeekableStream.SEEK_END -> channel.size() + offset
                else -> throw SevenZipException("Unknown seek origin: $seekOrigin")
            }
            return position
        }

        override fun read(data: ByteArray): Int = try {
            val n = channel.read(ByteBuffer.wrap(data), position)
            if (n <= 0) 0 else n.also { position += it }
        } catch (e: IOException) {
            throw SevenZipException("read failed", e)
        }

        override fun close() {}
    }

    // Several files read as one continuous, seekable stream: a byte-split archive put back together
    // without writing a joined copy to disk first.
    class ConcatInStream(private val parts: List<FileChannel>) : IInStream {
        private val sizes = parts.map { it.size() }
        private val total = sizes.sum()
        private var position = 0L

        override fun seek(offset: Long, seekOrigin: Int): Long {
            position = when (seekOrigin) {
                ISeekableStream.SEEK_SET -> offset
                ISeekableStream.SEEK_CUR -> position + offset
                ISeekableStream.SEEK_END -> total + offset
                else -> throw SevenZipException("Unknown seek origin: $seekOrigin")
            }
            return position
        }

        override fun read(data: ByteArray): Int = try {
            var filled = 0
            while (filled < data.size && position < total) {
                var start = 0L
                var index = 0
                while (index < parts.size && position >= start + sizes[index]) {
                    start += sizes[index]
                    index++
                }
                if (index >= parts.size) break
                val want = minOf((data.size - filled).toLong(), start + sizes[index] - position).toInt()
                val n = parts[index].read(ByteBuffer.wrap(data, filled, want), position - start)
                if (n <= 0) break
                filled += n
                position += n
            }
            filled
        } catch (e: IOException) {
            throw SevenZipException("read failed", e)
        }

        override fun close() {}
    }
}
