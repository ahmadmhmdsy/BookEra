package app.bookera.data.scan

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.core.content.IntentCompat
import app.bookera.core.contracts.BookFormat
import app.bookera.core.contracts.BookSource
import app.bookera.data.local.dao.BookDao
import app.bookera.data.local.entity.BookEntity
import app.bookera.engines.common.BookSourceOpener
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class IncomingBookIntent(
    val uri: Uri,
    val mimeType: String?
)

object ExternalBookIntentOpener {

    fun extractIncomingBookIntent(intent: Intent?): IncomingBookIntent? {
        if (intent == null) return null
        val uri: Uri? = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> {
                IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                    ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
                    ?: intent.data
            }
            else -> null
        }
        val validUri = uri?.takeIf {
            val scheme = it.scheme?.lowercase(Locale.ROOT)
            scheme == "content" || scheme == "file"
        } ?: return null

        return IncomingBookIntent(
            uri = validUri,
            mimeType = intent.type?.lowercase(Locale.ROOT)
        )
    }

    suspend fun resolveAndIndex(
        appContext: Context,
        request: IncomingBookIntent,
        bookDao: BookDao,
        metadataExtractor: MetadataExtractionCoordinator? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val uri = request.uri
            val uriStr = uri.toString()
            val scheme = uri.scheme?.lowercase(Locale.ROOT)

            if (scheme == "content") {
                StorageAccessHelper.takePersistableReadPermission(appContext.contentResolver, uri)
            }

            val displayName: String
            val fileSizeBytes: Long
            val lastModifiedMs: Long
            val headerBytes: ByteArray
            val fileHash: String

            if (scheme == "file") {
                val path = uri.path ?: error("Invalid file URI: $uri")
                val file = File(path)
                require(file.exists() && file.canRead()) { "File not accessible: $path" }
                displayName = file.name.ifBlank { "document" }
                fileSizeBytes = file.length()
                lastModifiedMs = file.lastModified()
                headerBytes = file.inputStream().use { readHeaderBytes(it) }
                fileHash = FileHasher.computeHashFromFile(file)
            } else {
                val details = StorageAccessHelper.queryStandaloneDocumentDetails(
                    appContext.contentResolver,
                    uri
                )
                val fallbackName = queryOpenableDisplayName(appContext, uri)
                    ?: uri.lastPathSegment?.substringAfterLast('/')
                    ?: defaultFileNameForMime(request.mimeType ?: appContext.contentResolver.getType(uri))
                displayName = details?.displayName?.takeIf { it.isNotBlank() } ?: fallbackName
                fileSizeBytes = details?.sizeBytes?.takeIf { it > 0L }
                    ?: queryOpenableSize(appContext, uri)
                lastModifiedMs = details?.lastModifiedMs ?: System.currentTimeMillis()
                headerBytes = appContext.contentResolver.openInputStream(uri)?.use {
                    readHeaderBytes(it)
                } ?: ByteArray(0)
                fileHash = FileHasher.computeHashForContentUri(appContext.contentResolver, uri)
            }

            val detectedByContent = BookFormatDetector.detectFormat(
                displayName = displayName,
                headerBytes = headerBytes,
                openStream = {
                    runCatching {
                        if (scheme == "file") {
                            File(uri.path!!).inputStream()
                        } else {
                            appContext.contentResolver.openInputStream(uri)
                        }
                    }.getOrNull()
                }
            )
            val resolvedFormat = if (detectedByContent != BookFormat.UNKNOWN) {
                detectedByContent
            } else {
                formatFromMimeType(request.mimeType ?: appContext.contentResolver.getType(uri))
                    ?: error("Unsupported book format for $displayName")
            }

            val existingMatches = bookDao.getByFileHash(fileHash)
            val now = System.currentTimeMillis()
            val usableExisting = existingMatches.firstOrNull { row ->
                !row.isInTrash && BookSourceOpener.isSourceAccessible(
                    appContext,
                    BookSource(
                        uri = row.uri,
                        fileHash = row.fileHash,
                        format = row.format,
                        displayName = row.displayName
                    )
                )
            }

            if (usableExisting != null) {
                bookDao.updateLastOpenedAt(usableExisting.id, now)
            } else {
                val reusableRow = existingMatches.firstOrNull()
                if (reusableRow != null) {
                    bookDao.update(
                        reusableRow.copy(
                            uri = uriStr,
                            displayName = displayName,
                            format = resolvedFormat,
                            fileSizeBytes = fileSizeBytes,
                            lastModifiedMs = lastModifiedMs,
                            isAvailable = true,
                            isInTrash = false,
                            lastOpenedAt = now,
                            updatedAt = now
                        )
                    )
                } else {
                    val folderPath = if (scheme == "file") {
                        File(uri.path!!).parentFile?.absolutePath
                    } else {
                        null
                    }
                    bookDao.insert(
                        BookEntity(
                            uri = uriStr,
                            fileHash = fileHash,
                            displayName = displayName,
                            title = BookFormatDetector.titleFromDisplayName(displayName),
                            format = resolvedFormat,
                            fileSizeBytes = fileSizeBytes,
                            lastModifiedMs = lastModifiedMs,
                            folderPath = folderPath,
                            isAvailable = true,
                            addedAt = now,
                            lastOpenedAt = now,
                            updatedAt = now
                        )
                    )
                }
                metadataExtractor?.enqueueAfterScan(setOf(uriStr))
            }

            fileHash
        }
    }

    private fun readHeaderBytes(input: java.io.InputStream, maxBytes: Int = 2048): ByteArray {
        val buf = ByteArray(maxBytes)
        var total = 0
        while (total < maxBytes) {
            val read = input.read(buf, total, maxBytes - total)
            if (read <= 0) break
            total += read
        }
        return if (total == buf.size) buf else buf.copyOf(total)
    }

    private fun queryOpenableDisplayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else null
        }
    }.getOrNull()

    private fun queryOpenableSize(context: Context, uri: Uri): Long = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else 0L
        } ?: 0L
    }.getOrDefault(0L)

    private fun defaultFileNameForMime(mimeType: String?): String {
        val ext = mimeType?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
        return if (!ext.isNullOrBlank()) "document.$ext" else "document"
    }

    fun formatFromMimeType(mimeType: String?): BookFormat? = when (mimeType?.lowercase(Locale.ROOT)?.substringBefore(';')?.trim()) {
        "application/pdf" -> BookFormat.PDF
        "application/epub+zip" -> BookFormat.EPUB
        "text/plain" -> BookFormat.TXT
        "application/x-fictionbook+xml" -> BookFormat.FB2
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> BookFormat.DOCX
        "application/vnd.comicbook+zip" -> BookFormat.CBZ
        else -> null
    }
}
