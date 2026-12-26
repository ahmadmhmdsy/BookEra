package app.bookera.data.repository

import androidx.annotation.VisibleForTesting
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.map
import app.bookera.core.contracts.Locator
import app.bookera.data.local.dao.BookDao
import app.bookera.data.local.dao.BookWithProgress
import app.bookera.data.local.dao.CollectionDao
import app.bookera.data.local.dao.PageViewDao
import app.bookera.data.local.dao.ReadingProgressDao
import app.bookera.data.local.dao.WatchedFolderDao
import app.bookera.data.local.entity.BookCollectionCrossRef
import app.bookera.data.local.entity.BookEntity
import app.bookera.data.local.entity.CollectionEntity
import app.bookera.data.local.entity.PageViewEntity
import app.bookera.data.local.entity.ReadingProgressEntity
import app.bookera.data.local.entity.WatchedFolderEntity
import app.bookera.domain.model.BookCollection
import app.bookera.domain.model.DuplicateGroup
import app.bookera.domain.model.FolderCount
import app.bookera.domain.model.FormatCount
import app.bookera.domain.model.LibraryBook
import app.bookera.domain.model.LibraryFilter
import app.bookera.domain.model.LibrarySortConfig
import app.bookera.domain.model.NameCount
import app.bookera.domain.model.ReadingProgress
import app.bookera.domain.reader.PageMargins
import app.bookera.domain.reader.PageView
import app.bookera.domain.model.ReadingStatus
import app.bookera.domain.model.WatchedFolder
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class LibraryRepository(
    private val bookDao: BookDao,
    private val readingProgressDao: ReadingProgressDao,
    private val collectionDao: CollectionDao,
    private val watchedFolderDao: WatchedFolderDao,
    private val pageViewDao: PageViewDao
) {
    private val progressSaveScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val progressSaveLock = Any()
    private val latestProgressCache = ConcurrentHashMap<String, ReadingProgress>()
    private val inFlightProgressSaves = ConcurrentHashMap<String, Job>()
    private val pageViewSaveLock = Any()
    private var lastPageViewSave: Job? = null

    fun observePagedBooks(
        filter: LibraryFilter = LibraryFilter(),
        sort: LibrarySortConfig = LibrarySortConfig()
    ): Flow<PagingData<LibraryBook>> =
        Pager(
            config = PagingConfig(pageSize = 30, enablePlaceholders = false),
            pagingSourceFactory = {
                bookDao.pagingLibrary(
                    status = filter.status,
                    onlyFavorites = filter.onlyFavorites,
                    format = filter.format,
                    folderPath = filter.folderPath,
                    collectionId = filter.collectionId,
                    inTrash = filter.inTrash,
                    searchQuery = filter.searchQuery.trim(),
                    sortBy = sort.option.name,
                    ascending = sort.ascending,
                    author = filter.author,
                    series = filter.series,
                    onlyDuplicates = filter.onlyDuplicates
                )
            }
        ).flow.map { pagingData ->
            pagingData.map { it.toDomain() }
        }.flowOn(Dispatchers.IO)

    fun observeBookCount(): Flow<Int> =
        bookDao.observeCount().flowOn(Dispatchers.IO)

    fun observeAllBooks(): Flow<List<LibraryBook>> =
        bookDao.observeAllBooks()
            .map { rows -> rows.map { it.toDomain(progress = 0.0) } }
            .flowOn(Dispatchers.IO)

    fun observeAuthorsWithCounts(): Flow<List<NameCount>> =
        bookDao.observeAuthorsWithCounts()
            .map { rows -> rows.map { NameCount(it.name, it.count) } }
            .flowOn(Dispatchers.IO)

    fun observeSeriesWithCounts(): Flow<List<NameCount>> =
        bookDao.observeSeriesWithCounts()
            .map { rows -> rows.map { NameCount(it.name, it.count) } }
            .flowOn(Dispatchers.IO)

    fun observeFormatsWithCounts(): Flow<List<FormatCount>> =
        bookDao.observeFormatsWithCounts()
            .map { rows -> rows.map { FormatCount(it.format, it.count) } }
            .flowOn(Dispatchers.IO)

    fun observeFoldersWithCounts(): Flow<List<FolderCount>> =
        bookDao.observeFoldersWithCounts()
            .map { rows -> rows.map { FolderCount(it.folderPath, it.count) } }
            .flowOn(Dispatchers.IO)

    fun observeDuplicates(): Flow<List<DuplicateGroup>> =
        bookDao.observeDuplicates()
            .map { rows -> rows.map { DuplicateGroup(it.fileHash, it.count, it.sampleTitle) } }
            .flowOn(Dispatchers.IO)

    fun observeBooksByFileHash(fileHash: String): Flow<List<LibraryBook>> =
        bookDao.observeByFileHash(fileHash)
            .map { rows -> rows.map { it.toDomain(progress = 0.0) } }
            .flowOn(Dispatchers.IO)

    suspend fun insertBook(book: LibraryBook): Long = withContext(Dispatchers.IO) {
        bookDao.insert(book.toEntity())
    }

    suspend fun updateBook(book: LibraryBook) = withContext(Dispatchers.IO) {
        bookDao.update(book.toEntity())
    }

    suspend fun deleteBook(bookId: Long) = withContext(Dispatchers.IO) {
        bookDao.deleteById(bookId)
    }

    suspend fun deleteBooksByFileHash(fileHash: String) = withContext(Dispatchers.IO) {
        bookDao.deleteByFileHash(fileHash)
    }

    suspend fun updateReadingStatus(bookId: Long, status: ReadingStatus) = withContext(Dispatchers.IO) {
        bookDao.updateReadingStatus(bookId, status, System.currentTimeMillis())
    }

    suspend fun setFavorite(bookId: Long, isFavorite: Boolean) = withContext(Dispatchers.IO) {
        bookDao.setFavorite(bookId, isFavorite, System.currentTimeMillis())
    }

    suspend fun setInTrash(bookId: Long, inTrash: Boolean) = withContext(Dispatchers.IO) {
        bookDao.setInTrash(bookId, inTrash, System.currentTimeMillis())
    }

    suspend fun markBookUnavailable(bookId: Long) = withContext(Dispatchers.IO) {
        bookDao.setAvailableById(bookId, isAvailable = false, updatedAt = System.currentTimeMillis())
    }

    suspend fun markBookOpened(bookId: Long, openedAtMs: Long = System.currentTimeMillis()) =
        withContext(Dispatchers.IO) {
            bookDao.updateLastOpenedAt(bookId, openedAtMs)
        }

    fun saveReadingProgressAsync(
        fileHash: String,
        locator: Locator,
        totalProgression: Double,
        updatedAt: Long = System.currentTimeMillis()
    ): Job {
        val clamped = totalProgression.coerceIn(0.0, 1.0)
        val job: Job
        synchronized(progressSaveLock) {
            val prevUpdatedAt = latestProgressCache[fileHash]?.updatedAt ?: 0L
            val effectiveUpdatedAt = maxOf(updatedAt, prevUpdatedAt)
            val progress = ReadingProgress(
                fileHash = fileHash,
                locator = locator,
                totalProgression = clamped,
                updatedAt = effectiveUpdatedAt
            )
            latestProgressCache[fileHash] = progress
            val previousJob = inFlightProgressSaves[fileHash]
            job = progressSaveScope.launch {
                previousJob?.join()
                readingProgressDao.upsert(
                    ReadingProgressEntity(
                        fileHash = fileHash,
                        locatorJson = locator,
                        totalProgression = clamped,
                        updatedAt = effectiveUpdatedAt
                    )
                )
            }
            inFlightProgressSaves[fileHash] = job
            job.invokeOnCompletion {
                synchronized(progressSaveLock) {
                    inFlightProgressSaves.remove(fileHash, job)
                }
            }
        }
        return job
    }

    suspend fun saveReadingProgress(
        fileHash: String,
        locator: Locator,
        totalProgression: Double,
        updatedAt: Long = System.currentTimeMillis()
    ) {
        saveReadingProgressAsync(
            fileHash = fileHash,
            locator = locator,
            totalProgression = totalProgression,
            updatedAt = updatedAt
        ).join()
    }

    /** Waits until every progress save started so far is in the database, so it can be closed. */
    @VisibleForTesting
    suspend fun awaitPendingProgressSaves() {
        progressSaveScope.coroutineContext.job.children.forEach { it.join() }
    }

    fun observeReadingProgress(fileHash: String): Flow<ReadingProgress?> =
        readingProgressDao.observeByFileHash(fileHash)
            .map { entity -> entity?.toDomain() }
            .flowOn(Dispatchers.IO)

    suspend fun getReadingProgress(fileHash: String): ReadingProgress? = withContext(Dispatchers.IO) {
        while (true) {
            val job = synchronized(progressSaveLock) { inFlightProgressSaves[fileHash] } ?: break
            job.join()
        }
        val fromDb = readingProgressDao.getByFileHash(fileHash)?.toDomain()
        val cached = synchronized(progressSaveLock) { latestProgressCache[fileHash] }
        when {
            fromDb == null -> cached
            cached != null && cached.updatedAt >= fromDb.updatedAt -> cached
            else -> fromDb
        }
    }

    /** Saves in the order of the calls and goes on when the reader is closed. */
    fun savePageViewAsync(
        fileHash: String,
        view: PageView,
        updatedAt: Long = System.currentTimeMillis()
    ): Job = synchronized(pageViewSaveLock) {
        val previous = lastPageViewSave
        progressSaveScope.launch {
            previous?.join()
            pageViewDao.upsert(
                PageViewEntity(
                    fileHash = fileHash,
                    marginLeft = view.margins.left,
                    marginTop = view.margins.top,
                    marginRight = view.margins.right,
                    marginBottom = view.margins.bottom,
                    splitSpreads = view.splitSpreads,
                    updatedAt = updatedAt
                )
            )
        }.also { lastPageViewSave = it }
    }

    suspend fun getPageView(fileHash: String): PageView = withContext(Dispatchers.IO) {
        synchronized(pageViewSaveLock) { lastPageViewSave }?.join()
        pageViewDao.getByFileHash(fileHash)?.let { row ->
            PageView(
                margins = PageMargins(row.marginLeft, row.marginTop, row.marginRight, row.marginBottom).coerced(),
                splitSpreads = row.splitSpreads
            )
        } ?: PageView()
    }

    fun observeCollections(): Flow<List<BookCollection>> =
        collectionDao.observeAll()
            .map { rows ->
                rows.map { row ->
                    BookCollection(
                        id = row.id,
                        name = row.name,
                        createdAt = row.createdAt,
                        bookCount = row.bookCount
                    )
                }
            }
            .flowOn(Dispatchers.IO)

    fun observeCollectionIdsForBook(fileHash: String): Flow<List<Long>> =
        collectionDao.observeCollectionIdsForBook(fileHash).flowOn(Dispatchers.IO)

    suspend fun createCollection(name: String, createdAt: Long = System.currentTimeMillis()): Long =
        withContext(Dispatchers.IO) {
            collectionDao.insert(CollectionEntity(name = name.trim(), createdAt = createdAt))
        }

    suspend fun renameCollection(collectionId: Long, newName: String) = withContext(Dispatchers.IO) {
        val trimmed = newName.trim()
        if (trimmed.isNotEmpty()) {
            collectionDao.rename(collectionId, trimmed)
        }
    }

    suspend fun deleteCollection(collectionId: Long) = withContext(Dispatchers.IO) {
        collectionDao.deleteById(collectionId)
    }

    suspend fun addBookToCollection(collectionId: Long, fileHash: String) = withContext(Dispatchers.IO) {
        collectionDao.addBookToCollection(
            BookCollectionCrossRef(collectionId = collectionId, fileHash = fileHash)
        )
    }

    suspend fun removeBookFromCollection(collectionId: Long, fileHash: String) = withContext(Dispatchers.IO) {
        collectionDao.removeBookFromCollection(collectionId, fileHash)
    }

    fun observeWatchedFolders(): Flow<List<WatchedFolder>> =
        watchedFolderDao.observeAll()
            .map { rows -> rows.map { it.toDomain() } }
            .flowOn(Dispatchers.IO)

    suspend fun upsertWatchedFolder(folder: WatchedFolder) = withContext(Dispatchers.IO) {
        watchedFolderDao.upsert(folder.toEntity())
    }

    suspend fun deleteWatchedFolder(treeUri: String) = withContext(Dispatchers.IO) {
        watchedFolderDao.deleteByTreeUri(treeUri)
    }

    private fun BookWithProgress.toDomain(): LibraryBook =
        book.toDomain(progress = totalProgression ?: 0.0)

    private fun BookEntity.toDomain(progress: Double): LibraryBook = LibraryBook(
        id = id,
        uri = uri,
        treeUri = treeUri,
        fileHash = fileHash,
        displayName = displayName,
        title = title,
        author = author,
        series = series,
        seriesIndex = seriesIndex,
        language = language,
        format = format,
        coverPath = coverPath,
        fileSizeBytes = fileSizeBytes,
        lastModifiedMs = lastModifiedMs,
        folderPath = folderPath,
        readingStatus = readingStatus,
        isFavorite = isFavorite,
        isAvailable = isAvailable,
        isInTrash = isInTrash,
        addedAt = addedAt,
        lastOpenedAt = lastOpenedAt,
        updatedAt = updatedAt,
        progress = progress
    )

    private fun LibraryBook.toEntity(): BookEntity = BookEntity(
        id = id,
        uri = uri,
        treeUri = treeUri,
        fileHash = fileHash,
        displayName = displayName,
        title = title,
        author = author,
        series = series,
        seriesIndex = seriesIndex,
        language = language,
        format = format,
        coverPath = coverPath,
        fileSizeBytes = fileSizeBytes,
        lastModifiedMs = lastModifiedMs,
        folderPath = folderPath,
        readingStatus = readingStatus,
        isFavorite = isFavorite,
        isAvailable = isAvailable,
        isInTrash = isInTrash,
        addedAt = addedAt,
        lastOpenedAt = lastOpenedAt,
        updatedAt = updatedAt
    )

    private fun ReadingProgressEntity.toDomain(): ReadingProgress = ReadingProgress(
        fileHash = fileHash,
        locator = locatorJson,
        totalProgression = totalProgression,
        updatedAt = updatedAt
    )

    private fun WatchedFolderEntity.toDomain(): WatchedFolder = WatchedFolder(
        treeUri = treeUri,
        displayName = displayName,
        lastScannedAt = lastScannedAt,
        bookCount = bookCount
    )

    private fun WatchedFolder.toEntity(): WatchedFolderEntity = WatchedFolderEntity(
        treeUri = treeUri,
        displayName = displayName,
        lastScannedAt = lastScannedAt,
        bookCount = bookCount
    )
}
