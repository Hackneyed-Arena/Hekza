package com.hackneyed.hekza.downloader

import android.os.ParcelFileDescriptor
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * Random-access sink used by the segmented downloader. Both a plain file and a
 * SAF document expose positional writes, so segments can run in parallel
 * without coordinating a shared cursor.
 */
interface RandomAccessTarget : Closeable {
    val size: Long

    fun writeAt(offset: Long, data: ByteArray, length: Int)

    fun truncate(length: Long)

    fun flush()
}

class FileTarget(file: File) : RandomAccessTarget {
    private val raf = RandomAccessFile(file, "rw")

    override val size: Long
        get() = raf.length()

    @Synchronized
    override fun writeAt(offset: Long, data: ByteArray, length: Int) {
        raf.seek(offset)
        raf.write(data, 0, length)
    }

    @Synchronized
    override fun truncate(length: Long) {
        raf.setLength(length)
    }

    @Synchronized
    override fun flush() {
        raf.fd.sync()
    }

    @Synchronized
    override fun close() {
        raf.close()
    }
}

class SafTarget(
    private val descriptor: ParcelFileDescriptor,
    private val channel: FileChannel,
) : RandomAccessTarget {

    override val size: Long
        get() = channel.size()

    override fun writeAt(offset: Long, data: ByteArray, length: Int) {
        val buffer = ByteBuffer.wrap(data, 0, length)
        var position = offset
        while (buffer.hasRemaining()) {
            val written = channel.write(buffer, position)
            if (written <= 0) throw IOException("Unable to write to the selected folder")
            position += written
        }
    }

    override fun truncate(length: Long) {
        channel.truncate(length)
    }

    override fun flush() {
        channel.force(false)
    }

    override fun close() {
        runCatching { channel.close() }
        runCatching { descriptor.close() }
    }
}

/**
 * Opens the destination for a download, creating the SAF document on first
 * use. [resolvedFileName] can differ from the requested name when a file with
 * that name already exists. [fresh] tells the engine whether any previous
 * segment state is void.
 */
data class DownloadDestination(
    val target: RandomAccessTarget,
    val targetUri: String,
    val resolvedFileName: String,
    val fresh: Boolean,
)
