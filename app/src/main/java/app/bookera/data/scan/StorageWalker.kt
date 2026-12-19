package app.bookera.data.scan

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import app.bookera.core.contracts.BookFormat
import java.io.File
import java.io.FileInputStream
import java.util.Locale
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

data class DiscoveredCandidate(
    val uri: String,
    val treeUri: String?,
    val displayName: String,
    val folderPath: String?,
    val fileSizeBytes: Long,
    val lastModifiedMs: Long,
    val format: BookFormat,
    val localFile: File? = null
)

data class WalkResult(
    val unchangedUris: Set<String>,
    val candidatesToHash: List<DiscoveredCandidate>
)

class LocalStorageWalker {

    suspend fun walk(
        rootDir: File,
        excludedFolders: Set<String>,
        shouldSkipHashing: (uri: String, sizeBytes: Long, lastModifiedMs: Long) -> Boolean
    ): WalkResult {
        if (!rootDir.exists() || !rootDir.isDirectory) {
            return WalkResult(emptySet(), emptyList())
        }

        val normalizedRoot = normalizePath(rootDir.absolutePath)
        val normalizedExcluded = excludedFolders.map { normalizePath(it) }.toSet()
        val unchangedUris = LinkedHashSet<String>()
        val candidates = mutableListOf<DiscoveredCandidate>()
        val visitedCanonicalDirs = HashSet<String>()
        val queue = ArrayDeque<File>()
        queue.addLast(rootDir)

        while (queue.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val dir = queue.removeFirst()

            val canonicalDir = runCatching { dir.canonicalPath }.getOrNull() ?: dir.absolutePath
            if (!visitedCanonicalDirs.add(canonicalDir)) continue

            val children = dir.listFiles() ?: continue
            for (child in children) {
                currentCoroutineContext().ensureActive()
                val name = child.name
                if (name.startsWith(".")) continue

                if (child.isDirectory) {
                    if (!shouldSkipDirectory(child, normalizedRoot, normalizedExcluded)) {
                        queue.addLast(child)
                    }
                    continue
                }

                if (!child.isFile || !child.canRead()) continue
                if (!BookFormatDetector.isCandidateFileName(name)) continue

                val uri = Uri.fromFile(child).toString()
                val size = child.length()
                val lastModified = child.lastModified()

                if (shouldSkipHashing(uri, size, lastModified)) {
                    unchangedUris.add(uri)
                    continue
                }

                val header = readHeaderBytes(child)
                val format = BookFormatDetector.detectFormat(
                    displayName = name,
                    headerBytes = header,
                    openStream = { runCatching { FileInputStream(child) }.getOrNull() }
                )
                if (format == BookFormat.UNKNOWN) continue

                candidates.add(
                    DiscoveredCandidate(
                        uri = uri,
                        treeUri = null,
                        displayName = name,
                        folderPath = child.parentFile?.absolutePath,
                        fileSizeBytes = size,
                        lastModifiedMs = lastModified,
                        format = format,
                        localFile = child
                    )
                )
            }
        }

        return WalkResult(unchangedUris = unchangedUris, candidatesToHash = candidates)
    }

    internal fun shouldSkipDirectory(
        dir: File,
        normalizedRoot: String,
        normalizedExcluded: Set<String>
    ): Boolean {
        if (dir.name.startsWith(".")) return true
        val normalizedPath = normalizePath(dir.absolutePath)

        // Compute path relative to shared storage root
        val relative = if (normalizedPath.startsWith("$normalizedRoot/")) {
            normalizedPath.substring(normalizedRoot.length + 1)
        } else {
            ""
        }
        val lowerRel = relative.lowercase(Locale.ROOT)
        if (lowerRel == "android/data" || lowerRel.startsWith("android/data/") ||
            lowerRel == "android/obb" || lowerRel.startsWith("android/obb/")
        ) {
            return true
        }

        return normalizedExcluded.any { excluded ->
            normalizedPath == excluded || normalizedPath.startsWith("$excluded/")
        }
    }

    // Paths are compared with '/' separators (a no-op on Android; needed for JVM tests on Windows).
    private fun normalizePath(path: String): String =
        path.trim().replace(File.separatorChar, '/').trimEnd('/').ifEmpty { "/" }

    private fun readHeaderBytes(file: File, maxBytes: Int = 2048): ByteArray {
        return runCatching {
            FileInputStream(file).use { input ->
                val buf = ByteArray(maxBytes)
                var total = 0
                while (total < maxBytes) {
                    val read = input.read(buf, total, maxBytes - total)
                    if (read <= 0) break
                    total += read
                }
                if (total == maxBytes) buf else buf.copyOf(total)
            }
        }.getOrDefault(ByteArray(0))
    }
}

class SafStorageWalker(
    private val contentResolver: ContentResolver
) {
    private val projection = arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE,
        DocumentsContract.Document.COLUMN_SIZE,
        DocumentsContract.Document.COLUMN_LAST_MODIFIED
    )

    suspend fun walkTree(
        treeUri: Uri,
        rootDisplayName: String,
        excludedFolders: Set<String>,
        shouldSkipHashing: (uri: String, sizeBytes: Long, lastModifiedMs: Long) -> Boolean
    ): WalkResult {
        val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
            ?: return WalkResult(emptySet(), emptyList())

        val normalizedExcluded = excludedFolders.map { it.trim().trimEnd('/') }.toSet()
        val unchangedUris = LinkedHashSet<String>()
        val candidates = mutableListOf<DiscoveredCandidate>()
        val visitedDocIds = HashSet<String>()
        val queue = ArrayDeque<Pair<String, String>>()
        queue.addLast(rootDocId to rootDisplayName)

        while (queue.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val (parentDocId, currentFolderPath) = queue.removeFirst()
            if (!visitedDocIds.add(parentDocId)) continue

            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
            runCatching {
                contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                    val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

                    while (cursor.moveToNext()) {
                        currentCoroutineContext().ensureActive()
                        if (idIdx < 0 || nameIdx < 0) continue
                        val docId = cursor.getString(idIdx) ?: continue
                        val displayName = cursor.getString(nameIdx) ?: continue
                        if (displayName.startsWith(".")) continue

                        val mimeType = if (mimeIdx >= 0 && !cursor.isNull(mimeIdx)) {
                            cursor.getString(mimeIdx)
                        } else {
                            null
                        }

                        if (mimeType == DocumentsContract.Document.MIME_TYPE_DIR) {
                            val nextFolderPath = "$currentFolderPath/$displayName"
                            val skipDir = normalizedExcluded.any { ex ->
                                nextFolderPath == ex || nextFolderPath.startsWith("$ex/")
                            }
                            if (!skipDir) {
                                queue.addLast(docId to nextFolderPath)
                            }
                            continue
                        }

                        if (!BookFormatDetector.isCandidateFileName(displayName)) continue

                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                        val docUriStr = docUri.toString()
                        val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                            cursor.getLong(sizeIdx)
                        } else {
                            0L
                        }
                        val lastModified = if (modIdx >= 0 && !cursor.isNull(modIdx)) {
                            cursor.getLong(modIdx)
                        } else {
                            0L
                        }

                        if (shouldSkipHashing(docUriStr, size, lastModified)) {
                            unchangedUris.add(docUriStr)
                            continue
                        }

                        val header = readHeaderBytes(docUri)
                        val format = BookFormatDetector.detectFormat(
                            displayName = displayName,
                            headerBytes = header,
                            openStream = { runCatching { contentResolver.openInputStream(docUri) }.getOrNull() }
                        )
                        if (format == BookFormat.UNKNOWN) continue

                        candidates.add(
                            DiscoveredCandidate(
                                uri = docUriStr,
                                treeUri = treeUri.toString(),
                                displayName = displayName,
                                folderPath = currentFolderPath,
                                fileSizeBytes = size,
                                lastModifiedMs = lastModified,
                                format = format,
                                localFile = null
                            )
                        )
                    }
                }
            }
        }

        return WalkResult(unchangedUris = unchangedUris, candidatesToHash = candidates)
    }

    suspend fun inspectStandaloneUri(
        uri: Uri,
        shouldSkipHashing: (uri: String, sizeBytes: Long, lastModifiedMs: Long) -> Boolean
    ): Pair<String?, DiscoveredCandidate?> {
        currentCoroutineContext().ensureActive()
        val details = StorageAccessHelper.queryStandaloneDocumentDetails(contentResolver, uri)
            ?: return null to null

        val uriStr = uri.toString()
        if (shouldSkipHashing(uriStr, details.sizeBytes, details.lastModifiedMs)) {
            return uriStr to null
        }

        if (!BookFormatDetector.isCandidateFileName(details.displayName, allowAnyExtension = true)) {
            return null to null
        }

        val header = readHeaderBytes(uri)
        val format = BookFormatDetector.detectFormat(
            displayName = details.displayName,
            headerBytes = header,
            openStream = { runCatching { contentResolver.openInputStream(uri) }.getOrNull() }
        )
        if (format == BookFormat.UNKNOWN) return null to null

        return null to DiscoveredCandidate(
            uri = uriStr,
            treeUri = null,
            displayName = details.displayName,
            folderPath = null,
            fileSizeBytes = details.sizeBytes,
            lastModifiedMs = details.lastModifiedMs,
            format = format,
            localFile = null
        )
    }

    private fun readHeaderBytes(uri: Uri, maxBytes: Int = 2048): ByteArray {
        return runCatching {
            contentResolver.openInputStream(uri)?.use { input ->
                val buf = ByteArray(maxBytes)
                var total = 0
                while (total < maxBytes) {
                    val read = input.read(buf, total, maxBytes - total)
                    if (read <= 0) break
                    total += read
                }
                if (total == maxBytes) buf else buf.copyOf(total)
            } ?: ByteArray(0)
        }.getOrDefault(ByteArray(0))
    }
}
