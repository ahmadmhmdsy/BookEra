package app.bookera.engines.common

import android.content.Context
import app.bookera.core.contracts.BookSource
import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipFile
import kotlinx.coroutines.CancellationException

/**
 * A checked zip book whose entries can be read in any order.
 *
 * A content URI only gives a stream, so reading one entry means going through everything before it.
 * For those books a copy is kept in the cache until [close].
 */
internal class OpenArchive private constructor(
    private val original: BookSource,
    private val copy: File?
) : Closeable {

    private val copySource = copy?.let { original.copy(uri = it.toURI().toString()) }

    /** Where to read from now: the original again if the system cleared the cache in the meantime. */
    val source: BookSource
        get() = if (copySource != null && copy?.isFile == true) copySource else original

    override fun close() {
        copy?.delete()
    }

    companion object {
        private const val COPIES_DIR = "open-books"
        private val leftoversCleared = AtomicBoolean(false)

        /**
         * Null when [source] can't be read or isn't a complete zip archive.
         * [checkActive] runs between blocks of a long copy and throws to stop it.
         */
        fun open(context: Context, source: BookSource, checkActive: () -> Unit = {}): OpenArchive? {
            BookSourceOpener.resolveLocalFile(source)?.let { file ->
                return if (file.isFile && file.canRead() && hasEntries(file)) OpenArchive(source, copy = null) else null
            }
            // ZipInputStream only reads local headers: it happily accepts a truncated archive whose
            // central directory is missing. ZipFile rejects it, and needs a file.
            val copy = try {
                val stream = BookSourceOpener.openInputStream(context, source) ?: return null
                copyToTempFile(context, stream, checkActive)
            } catch (err: BookTooLargeException) {
                throw err
            } catch (err: CancellationException) {
                throw err
            } catch (_: Throwable) {
                return null
            }
            if (!hasEntries(copy)) {
                copy.delete()
                return null
            }
            return OpenArchive(source, copy)
        }

        private fun hasEntries(file: File): Boolean = runCatching {
            ZipFile(file).use { zip -> zip.entries().hasMoreElements() }
        }.getOrDefault(false)

        @Synchronized
        private fun copiesDir(context: Context): File {
            val dir = File(context.cacheDir, COPIES_DIR)
            // Copies of books that were open when the app was last killed.
            if (leftoversCleared.compareAndSet(false, true)) dir.deleteRecursively()
            dir.mkdirs()
            return dir
        }

        private fun copyToTempFile(
            context: Context,
            input: InputStream,
            checkActive: () -> Unit
        ): File = input.use { source ->
            val tempFile = File.createTempFile("bookera-archive-", ".zip", copiesDir(context))
            try {
                tempFile.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        checkActive()
                        val read = source.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > BoundedRead.MAX_BOOK_BYTES) {
                            throw BookTooLargeException(
                                "Book archive exceeds the ${BoundedRead.MAX_BOOK_BYTES}-byte read limit"
                            )
                        }
                        output.write(buffer, 0, read)
                    }
                }
                tempFile
            } catch (err: Throwable) {
                tempFile.delete()
                throw err
            }
        }
    }
}
