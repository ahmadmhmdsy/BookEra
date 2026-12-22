package app.bookera.engines.common

import android.content.Context
import app.bookera.core.contracts.BookSource
import java.io.File
import java.io.InputStream
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

object ZipSourceHelper {

    fun isValidZipArchive(context: Context, source: BookSource): Boolean {
        val localFile = BookSourceOpener.resolveLocalFile(source)
        if (localFile != null) {
            if (!localFile.isFile || !localFile.canRead()) return false
            return runCatching {
                ZipFile(localFile).use { zip ->
                    zip.entries().hasMoreElements()
                }
            }.getOrDefault(false)
        }
        // A one-shot content stream cannot be rewound, and ZipInputStream only reads
        // local headers: it happily accepts a truncated archive whose central directory
        // is missing. Copy the stream to a bounded temp file so the same ZipFile check
        // used for local files rejects truncated archives on the transient path too.
        val tempFile = runCatching {
            val stream = BookSourceOpener.openInputStream(context, source) ?: return false
            copyStreamToTempFile(context, stream)
        }.getOrElse { err ->
            if (err is BookTooLargeException) throw err
            return false
        }
        return try {
            ZipFile(tempFile).use { zip ->
                zip.entries().hasMoreElements()
            }
        } catch (_: Throwable) {
            false
        } finally {
            tempFile.delete()
        }
    }

    private fun copyStreamToTempFile(context: Context, input: InputStream): File {
        val tempFile = File.createTempFile("bookera-archive-", ".zip", context.cacheDir)
        try {
            input.use { source ->
                tempFile.outputStream().buffered().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val read = source.read(buffer)
                        if (read < 0) break
                        if (read == 0) continue
                        total += read
                        if (total > BoundedRead.MAX_BOOK_BYTES) {
                            throw BookTooLargeException(
                                "Book archive exceeds the ${BoundedRead.MAX_BOOK_BYTES}-byte read limit"
                            )
                        }
                        output.write(buffer, 0, read)
                    }
                }
            }
            return tempFile
        } catch (err: Throwable) {
            tempFile.delete()
            throw err
        }
    }

    fun listEntryNames(context: Context, source: BookSource): List<String> {
        val localFile = BookSourceOpener.resolveLocalFile(source)
        if (localFile != null && localFile.isFile) {
            return runCatching {
                ZipFile(localFile).use { zip ->
                    val names = mutableListOf<String>()
                    val entries = zip.entries()
                    while (entries.hasMoreElements()) {
                        val entry = entries.nextElement()
                        if (!entry.isDirectory) {
                            names.add(entry.name)
                        }
                    }
                    names
                }
            }.getOrDefault(emptyList())
        }

        val stream = BookSourceOpener.openInputStream(context, source) ?: return emptyList()
        return runCatching {
            stream.use { input ->
                ZipInputStream(input).use { zip ->
                    val names = mutableListOf<String>()
                    var entry = zip.nextEntry
                    while (entry != null) {
                        if (!entry.isDirectory) {
                            names.add(entry.name)
                        }
                        zip.closeEntry()
                        entry = zip.nextEntry
                    }
                    names
                }
            }
        }.getOrDefault(emptyList())
    }

    /**
     * [countOnceFor] names the page, chapter or image being read: reading the same entry for it again
     * does not use up more of [readBudget]. The entry still counts for every other name.
     */
    fun readEntryBytes(
        context: Context,
        source: BookSource,
        entryName: String,
        ignoreCaseFallback: Boolean = true,
        readBudget: BookReadBudget? = null,
        countOnceFor: String? = null
    ): ByteArray? {
        val normalizedTarget = normalizeZipPath(entryName)
        fun InputStream.readEntry(actualName: String): ByteArray = readBoundedEntry(
            budget = readBudget,
            entryKey = countOnceFor?.let { "$it:${normalizeZipPath(actualName)}" }
        )
        val localFile = BookSourceOpener.resolveLocalFile(source)
        if (localFile != null && localFile.isFile) {
            return try {
                ZipFile(localFile).use { zip ->
                    val exact = zip.getEntry(normalizedTarget) ?: zip.getEntry(entryName)
                    val matched = exact ?: if (ignoreCaseFallback) {
                        val entries = zip.entries()
                        var found: java.util.zip.ZipEntry? = null
                        while (entries.hasMoreElements()) {
                            val candidate = entries.nextElement()
                            if (!candidate.isDirectory &&
                                normalizeZipPath(candidate.name).equals(normalizedTarget, ignoreCase = true)
                            ) {
                                found = candidate
                                break
                            }
                        }
                        found
                    } else {
                        null
                    }
                    matched?.let { zip.getInputStream(it).use { input -> input.readEntry(it.name) } }
                }
            } catch (err: BookTooLargeException) {
                throw err
            } catch (_: Throwable) {
                null
            }
        }

        val stream = BookSourceOpener.openInputStream(context, source) ?: return null
        return try {
            stream.use { input ->
                ZipInputStream(input).use { zip ->
                    var caseInsensitiveBytes: ByteArray? = null
                    var entry = zip.nextEntry
                    while (entry != null) {
                        if (!entry.isDirectory) {
                            val currentNorm = normalizeZipPath(entry.name)
                            if (currentNorm == normalizedTarget) {
                                return@use zip.readEntry(entry.name)
                            } else if (ignoreCaseFallback &&
                                caseInsensitiveBytes == null &&
                                currentNorm.equals(normalizedTarget, ignoreCase = true)
                            ) {
                                caseInsensitiveBytes = zip.readEntry(entry.name)
                            }
                        }
                        zip.closeEntry()
                        entry = zip.nextEntry
                    }
                    caseInsensitiveBytes
                }
            }
        } catch (err: BookTooLargeException) {
            throw err
        } catch (_: Throwable) {
            null
        }
    }

    fun readFirstMatchingEntry(
        context: Context,
        source: BookSource,
        predicate: (entryName: String) -> Boolean,
        readBudget: BookReadBudget? = null
    ): Pair<String, ByteArray>? {
        val localFile = BookSourceOpener.resolveLocalFile(source)
        if (localFile != null && localFile.isFile) {
            return try {
                ZipFile(localFile).use { zip ->
                    val entries = zip.entries()
                    while (entries.hasMoreElements()) {
                        val entry = entries.nextElement()
                        if (!entry.isDirectory && predicate(entry.name)) {
                            val bytes = zip.getInputStream(entry).use { it.readBoundedEntry(readBudget) }
                            return@use entry.name to bytes
                        }
                    }
                    null
                }
            } catch (err: BookTooLargeException) {
                throw err
            } catch (_: Throwable) {
                null
            }
        }

        val stream = BookSourceOpener.openInputStream(context, source) ?: return null
        return try {
            stream.use { input ->
                ZipInputStream(input).use { zip ->
                    var entry = zip.nextEntry
                    while (entry != null) {
                        if (!entry.isDirectory && predicate(entry.name)) {
                            return@use entry.name to zip.readBoundedEntry(readBudget)
                        }
                        zip.closeEntry()
                        entry = zip.nextEntry
                    }
                    null
                }
            }
        } catch (err: BookTooLargeException) {
            throw err
        } catch (_: Throwable) {
            null
        }
    }

    fun normalizeZipPath(path: String): String {
        val cleaned = path.replace('\\', '/').trimStart('/')
        val parts = ArrayDeque<String>()
        for (segment in cleaned.split('/')) {
            when (segment) {
                "", "." -> Unit
                ".." -> if (parts.isNotEmpty()) parts.removeLast()
                else -> parts.addLast(segment)
            }
        }
        return parts.joinToString("/")
    }
}
