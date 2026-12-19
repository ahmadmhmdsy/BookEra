package app.bookera.data.scan

import app.bookera.core.contracts.BookFormat
import app.bookera.data.local.dao.BookDao
import app.bookera.data.local.entity.BookEntity

data class ScannedScope(
    val scannedLocalStorage: Boolean = false,
    val scannedTreeUris: Set<String> = emptySet(),
    val scannedStandaloneUris: Set<String> = emptySet(),
    val markUnscannedTreesUnavailable: Boolean = false
)

data class ScannedBookPayload(
    val uri: String,
    val treeUri: String? = null,
    val fileHash: String,
    val displayName: String,
    val title: String,
    val author: String? = null,
    val series: String? = null,
    val seriesIndex: Float? = null,
    val language: String? = null,
    val format: BookFormat,
    val coverPath: String? = null,
    val fileSizeBytes: Long,
    val lastModifiedMs: Long,
    val folderPath: String? = null
)

data class ReconciliationResult(
    val inserted: Int,
    val moved: Int,
    val restored: Int,
    val updated: Int,
    val skippedUnchanged: Int,
    val markedUnavailable: Int
)

class BookReconciler(
    private val bookDao: BookDao
) {
    suspend fun reconcile(
        unchangedUris: Set<String>,
        scannedPayloads: List<ScannedBookPayload>,
        scope: ScannedScope,
        nowMs: Long = System.currentTimeMillis()
    ): ReconciliationResult {
        val existingBooks = bookDao.getAllBooks()
        val existingByUri = existingBooks.associateBy { it.uri }

        val seenIds = HashSet<Long>()
        val toUpdate = mutableListOf<BookEntity>()
        val toInsert = mutableListOf<BookEntity>()
        val newUriPayloads = mutableListOf<ScannedBookPayload>()

        var skippedUnchanged = 0
        var restored = 0
        var updated = 0
        var moved = 0

        // 1. Handle unchanged files skipped before hashing
        for (uri in unchangedUris) {
            val existing = existingByUri[uri] ?: continue
            seenIds.add(existing.id)
            if (!existing.isAvailable) {
                toUpdate.add(existing.copy(isAvailable = true))
                restored++
            } else {
                skippedUnchanged++
            }
        }

        // 2. Handle hashed payloads whose URI already exists vs new URIs
        for (payload in scannedPayloads) {
            val existing = existingByUri[payload.uri]
            if (existing != null) {
                seenIds.add(existing.id)
                val wasUnavailable = !existing.isAvailable
                val updatedRow = existing.copy(
                    treeUri = payload.treeUri,
                    fileHash = payload.fileHash,
                    displayName = payload.displayName,
                    title = payload.title.ifBlank { existing.title },
                    author = payload.author ?: existing.author,
                    series = payload.series ?: existing.series,
                    seriesIndex = payload.seriesIndex ?: existing.seriesIndex,
                    language = payload.language ?: existing.language,
                    format = payload.format,
                    coverPath = payload.coverPath ?: existing.coverPath,
                    fileSizeBytes = payload.fileSizeBytes,
                    lastModifiedMs = payload.lastModifiedMs,
                    folderPath = payload.folderPath,
                    isAvailable = true
                )
                if (updatedRow != existing) {
                    toUpdate.add(updatedRow)
                    if (wasUnavailable) restored++ else updated++
                } else {
                    skippedUnchanged++
                }
            } else {
                newUriPayloads.add(payload)
            }
        }

        // 3. Identify existing books within the scanned scopes whose old URI disappeared
        val missingInScope = existingBooks
            .filter { book -> book.id !in seenIds && isBookInScope(book, scope) }
            .sortedWith(
                compareByDescending<BookEntity> { it.isAvailable }
                    .thenByDescending { it.lastOpenedAt ?: it.addedAt }
            )
            .toMutableList()

        // 4. Match new URIs against disappeared rows with the same fileHash (move detection).
        // If no disappeared row has that hash (e.g. a second copy exists alongside the original),
        // insert a new BookEntity so both available paths are preserved as duplicates.
        for (payload in newUriPayloads) {
            val matchIndex = missingInScope.indexOfFirst { it.fileHash == payload.fileHash }
            if (matchIndex >= 0) {
                val movedRow = missingInScope.removeAt(matchIndex)
                seenIds.add(movedRow.id)
                toUpdate.add(
                    movedRow.copy(
                        uri = payload.uri,
                        treeUri = payload.treeUri,
                        displayName = payload.displayName,
                        title = if (movedRow.title.isBlank()) payload.title else movedRow.title,
                        author = movedRow.author ?: payload.author,
                        series = movedRow.series ?: payload.series,
                        seriesIndex = movedRow.seriesIndex ?: payload.seriesIndex,
                        language = movedRow.language ?: payload.language,
                        format = payload.format,
                        coverPath = movedRow.coverPath ?: payload.coverPath,
                        fileSizeBytes = payload.fileSizeBytes,
                        lastModifiedMs = payload.lastModifiedMs,
                        folderPath = payload.folderPath,
                        isAvailable = true
                    )
                )
                moved++
            } else {
                toInsert.add(
                    BookEntity(
                        uri = payload.uri,
                        treeUri = payload.treeUri,
                        fileHash = payload.fileHash,
                        displayName = payload.displayName,
                        title = payload.title,
                        author = payload.author,
                        series = payload.series,
                        seriesIndex = payload.seriesIndex,
                        language = payload.language,
                        format = payload.format,
                        coverPath = payload.coverPath,
                        fileSizeBytes = payload.fileSizeBytes,
                        lastModifiedMs = payload.lastModifiedMs,
                        folderPath = payload.folderPath,
                        isAvailable = true,
                        addedAt = nowMs
                    )
                )
            }
        }

        // 5. Mark remaining disappeared rows in scanned scopes as isAvailable = false (never delete)
        var markedUnavailable = 0
        for (disappeared in missingInScope) {
            if (disappeared.isAvailable) {
                toUpdate.add(disappeared.copy(isAvailable = false))
                markedUnavailable++
            }
        }

        bookDao.applyReconciliation(toInsert = toInsert, toUpdate = toUpdate)

        return ReconciliationResult(
            inserted = toInsert.size,
            moved = moved,
            restored = restored,
            updated = updated,
            skippedUnchanged = skippedUnchanged,
            markedUnavailable = markedUnavailable
        )
    }

    private fun isBookInScope(book: BookEntity, scope: ScannedScope): Boolean {
        return when {
            book.uri.startsWith("backup://") -> true
            book.treeUri != null -> {
                book.treeUri in scope.scannedTreeUris || scope.markUnscannedTreesUnavailable
            }
            book.uri.startsWith("file://") -> scope.scannedLocalStorage
            book.uri.startsWith("content://") -> {
                book.uri in scope.scannedStandaloneUris || scope.markUnscannedTreesUnavailable
            }
            else -> false
        }
    }
}
