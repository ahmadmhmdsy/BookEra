package app.bookera.data.scan

import android.content.ContentResolver
import android.net.Uri
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.math.max
import kotlin.math.min

object FileHasher {

    const val WINDOW_BYTES: Int = 64 * 1024 // 64 KB

    fun computeHashFromBytes(bytes: ByteArray): String {
        val size = bytes.size.toLong()
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(longToBigEndian(size))

        val headLen = min(WINDOW_BYTES, bytes.size)
        if (headLen > 0) {
            digest.update(bytes, 0, headLen)
        }

        val tailStart = max(0, bytes.size - WINDOW_BYTES)
        val tailLen = bytes.size - tailStart
        if (tailLen > 0) {
            digest.update(bytes, tailStart, tailLen)
        }

        return digest.digest().toLowerHex()
    }

    fun computeHashFromFile(file: File): String =
        RandomAccessFile(file, "r").use { raf ->
            computeHashFromRandomAccess(raf)
        }

    fun computeHashFromRandomAccess(raf: RandomAccessFile): String {
        val size = raf.length()
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(longToBigEndian(size))

        if (size > 0L) {
            val buffer = ByteArray(WINDOW_BYTES)
            val headLen = min(WINDOW_BYTES.toLong(), size).toInt()
            raf.seek(0L)
            readFully(raf, buffer, headLen)
            digest.update(buffer, 0, headLen)

            val tailOffset = max(0L, size - WINDOW_BYTES.toLong())
            val tailLen = (size - tailOffset).toInt()
            raf.seek(tailOffset)
            readFully(raf, buffer, tailLen)
            digest.update(buffer, 0, tailLen)
        }

        return digest.digest().toLowerHex()
    }

    fun computeHashForContentUri(contentResolver: ContentResolver, uri: Uri): String {
        val pfd = runCatching { contentResolver.openFileDescriptor(uri, "r") }.getOrNull()
        if (pfd != null) {
            pfd.use { descriptor ->
                val channelResult = runCatching {
                    FileInputStream(descriptor.fileDescriptor).channel.use { channel ->
                        val size = channel.size()
                        if (size >= 0L) {
                            val digest = MessageDigest.getInstance("SHA-256")
                            digest.update(longToBigEndian(size))
                            if (size > 0L) {
                                val headLen = min(WINDOW_BYTES.toLong(), size).toInt()
                                val headBuf = ByteBuffer.allocate(headLen)
                                channel.position(0L)
                                while (headBuf.hasRemaining()) {
                                    val read = channel.read(headBuf)
                                    if (read <= 0) break
                                }
                                digest.update(headBuf.array(), 0, headBuf.position())

                                val tailOffset = max(0L, size - WINDOW_BYTES.toLong())
                                val tailLen = (size - tailOffset).toInt()
                                val tailBuf = ByteBuffer.allocate(tailLen)
                                channel.position(tailOffset)
                                while (tailBuf.hasRemaining()) {
                                    val read = channel.read(tailBuf)
                                    if (read <= 0) break
                                }
                                digest.update(tailBuf.array(), 0, tailBuf.position())
                            }
                            digest.digest().toLowerHex()
                        } else {
                            null
                        }
                    }
                }.getOrNull()
                if (channelResult != null) return channelResult
            }
        }

        return contentResolver.openInputStream(uri)?.use { stream ->
            computeHashFromStream(stream)
        } ?: error("Unable to open URI for hashing: $uri")
    }

    fun computeHashFromStream(input: InputStream): String {
        val firstChunk = ByteArray(WINDOW_BYTES)
        var firstFilled = 0

        // Circular ring buffer retaining the trailing 64 KB
        val tailRing = ByteArray(WINDOW_BYTES)
        var totalBytes = 0L

        val readBuffer = ByteArray(16 * 1024)
        while (true) {
            val read = input.read(readBuffer)
            if (read <= 0) break

            if (firstFilled < WINDOW_BYTES) {
                val toCopy = min(read, WINDOW_BYTES - firstFilled)
                System.arraycopy(readBuffer, 0, firstChunk, firstFilled, toCopy)
                firstFilled += toCopy
            }

            var srcPos = 0
            var remaining = read
            while (remaining > 0) {
                val ringPos = (totalBytes % WINDOW_BYTES).toInt()
                val chunk = min(remaining, WINDOW_BYTES - ringPos)
                System.arraycopy(readBuffer, srcPos, tailRing, ringPos, chunk)
                totalBytes += chunk
                srcPos += chunk
                remaining -= chunk
            }
        }

        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(longToBigEndian(totalBytes))

        if (firstFilled > 0) {
            digest.update(firstChunk, 0, firstFilled)
        }

        val tailLen = min(WINDOW_BYTES.toLong(), totalBytes).toInt()
        if (tailLen > 0) {
            if (totalBytes <= WINDOW_BYTES.toLong()) {
                digest.update(tailRing, 0, tailLen)
            } else {
                val startIndex = (totalBytes % WINDOW_BYTES).toInt()
                val firstPart = WINDOW_BYTES - startIndex
                digest.update(tailRing, startIndex, firstPart)
                if (startIndex > 0) {
                    digest.update(tailRing, 0, startIndex)
                }
            }
        }

        return digest.digest().toLowerHex()
    }

    private fun readFully(raf: RandomAccessFile, dest: ByteArray, length: Int) {
        var offset = 0
        while (offset < length) {
            val read = raf.read(dest, offset, length - offset)
            if (read <= 0) break
            offset += read
        }
    }

    private fun longToBigEndian(value: Long): ByteArray =
        ByteBuffer.allocate(8)
            .order(ByteOrder.BIG_ENDIAN)
            .putLong(value)
            .array()

    private fun ByteArray.toLowerHex(): String = buildString(size * 2) {
        for (b in this@toLowerHex) {
            val v = b.toInt() and 0xFF
            append(HEX_CHARS[v ushr 4])
            append(HEX_CHARS[v and 0x0F])
        }
    }

    private const val HEX_CHARS = "0123456789abcdef"
}
