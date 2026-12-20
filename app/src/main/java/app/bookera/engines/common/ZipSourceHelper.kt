package app.bookera.engines.common

import android.content.Context
import app.bookera.core.contracts.BookSource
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
        val stream = BookSourceOpener.openInputStream(context, source) ?: return false
        return runCatching {
            stream.use { input ->
                ZipInputStream(input).use { zip ->
                    zip.nextEntry != null
                }
            }
        }.getOrDefault(false)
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

    fun readEntryBytes(
        context: Context,
        source: BookSource,
        entryName: String,
        ignoreCaseFallback: Boolean = true,
        readBudget: BookReadBudget? = null
    ): ByteArray? {
        val normalizedTarget = normalizeZipPath(entryName)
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
                    matched?.let { zip.getInputStream(it).use { input -> input.readBoundedEntry(readBudget) } }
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
                                return@use zip.readBoundedEntry(readBudget)
                            } else if (ignoreCaseFallback &&
                                caseInsensitiveBytes == null &&
                                currentNorm.equals(normalizedTarget, ignoreCase = true)
                            ) {
                                caseInsensitiveBytes = zip.readBoundedEntry(readBudget)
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
