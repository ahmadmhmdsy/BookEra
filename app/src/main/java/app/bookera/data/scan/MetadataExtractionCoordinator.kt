package app.bookera.data.scan

import android.content.Context
import app.bookera.core.contracts.BookSource
import app.bookera.core.contracts.EngineRegistry
import app.bookera.data.cache.CoverCacheManager
import app.bookera.data.diagnostics.RingBufferLogger
import app.bookera.data.local.dao.BookDao
import app.bookera.data.local.entity.BookEntity
import java.io.File
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

data class MetadataExtractionState(
    val isExtracting: Boolean = false,
    val processedCount: Int = 0,
    val totalCount: Int = 0
)

class MetadataExtractionCoordinator(
    appContext: Context,
    private val bookDao: BookDao,
    private val engineRegistry: EngineRegistry,
    private val coverCacheManager: CoverCacheManager,
    private val logger: RingBufferLogger,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    companion object {
        const val EXTRACTION_PARALLELISM = 2
        private const val LOG_TAG = "MetadataExtractor"
        private const val INDEX_FILE_NAME = "metadata_extracted_v1.idx"
    }

    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val extractionMutex = Mutex()
    private val indexFile = File(appContext.cacheDir, "covers/$INDEX_FILE_NAME")
    private val processedKeys: MutableSet<String> = Collections.synchronizedSet(HashSet())

    @Volatile
    private var indexLoaded = false

    @Volatile
    private var activeJob: Job? = null

    private val _state = MutableStateFlow(MetadataExtractionState())
    val state: StateFlow<MetadataExtractionState> = _state.asStateFlow()

    fun enqueueAfterScan(dirtyUris: Set<String> = emptySet()) {
        val job = scope.launch {
            runExtraction(dirtyUris)
        }
        activeJob = job
    }

    suspend fun awaitIdle() {
        activeJob?.join()
    }

    suspend fun runExtraction(dirtyUris: Set<String> = emptySet()) {
        extractionMutex.withLock {
            if (!indexLoaded) {
                processedKeys.addAll(loadIndexKeys())
                indexLoaded = true
            }
            val allBooks = bookDao.getAllBooks()
            val candidates = allBooks.filter { book ->
                book.isAvailable &&
                    engineRegistry.engineFor(book.format) != null &&
                    needsExtraction(book, dirtyUris)
            }

            if (candidates.isEmpty()) {
                _state.value = MetadataExtractionState(isExtracting = false)
                return
            }

            _state.value = MetadataExtractionState(
                isExtracting = true,
                processedCount = 0,
                totalCount = candidates.size
            )

            val semaphore = Semaphore(EXTRACTION_PARALLELISM)
            val doneCounter = AtomicInteger(0)

            try {
                coroutineScope {
                    candidates.map { book ->
                        async(ioDispatcher) {
                            semaphore.withPermit {
                                extractSingleBook(book)
                                val done = doneCounter.incrementAndGet()
                                _state.value = MetadataExtractionState(
                                    isExtracting = true,
                                    processedCount = done,
                                    totalCount = candidates.size
                                )
                            }
                        }
                    }.awaitAll()
                }
                persistIndexKeys()
                logger.i(LOG_TAG, "Background metadata extraction finished for ${candidates.size} book(s)")
            } finally {
                _state.value = MetadataExtractionState(
                    isExtracting = false,
                    processedCount = doneCounter.get(),
                    totalCount = candidates.size
                )
            }
        }
    }

    private suspend fun extractSingleBook(book: BookEntity) {
        val engine = engineRegistry.engineFor(book.format) ?: return
        val metadata = runCatching {
            engine.readMetadata(
                BookSource(
                    uri = book.uri,
                    fileHash = book.fileHash,
                    format = book.format,
                    displayName = book.displayName
                )
            )
        }.onFailure { err ->
            logger.w(LOG_TAG, "Metadata failed for ${book.displayName}: ${err.message}")
        }.getOrNull()

        if (metadata == null) {
            return
        }

        val cachedCoverPath = runCatching {
            val bytes = metadata.coverBytes
            if (bytes != null && bytes.isNotEmpty()) {
                coverCacheManager.cacheCover(book.fileHash, bytes)
            } else {
                coverCacheManager.existingCoverPath(book.fileHash)
            }
        }.onFailure { err ->
            logger.w(LOG_TAG, "Cover cache failed for ${book.displayName}: ${err.message}")
        }.getOrNull()

        val resolvedTitle = metadata.title?.trim()?.takeIf { it.isNotEmpty() } ?: book.title
        val resolvedAuthor = metadata.author?.trim()?.takeIf { it.isNotEmpty() } ?: book.author
        val resolvedSeries = metadata.series?.trim()?.takeIf { it.isNotEmpty() } ?: book.series
        val resolvedSeriesIndex = metadata.seriesIndex ?: book.seriesIndex
        val resolvedLanguage = metadata.language?.trim()?.takeIf { it.isNotEmpty() } ?: book.language
        val resolvedCoverPath = cachedCoverPath ?: book.coverPath?.takeIf { File(it).isFile }

        bookDao.updateExtractedMetadata(
            bookId = book.id,
            title = resolvedTitle,
            author = resolvedAuthor,
            series = resolvedSeries,
            seriesIndex = resolvedSeriesIndex,
            language = resolvedLanguage,
            coverPath = resolvedCoverPath
        )

        processedKeys.add(keyFor(book))
    }

    private fun needsExtraction(book: BookEntity, dirtyUris: Set<String>): Boolean {
        if (book.uri in dirtyUris) return true
        if (book.coverPath != null && !File(book.coverPath).isFile) return true
        return keyFor(book) !in processedKeys
    }

    private fun keyFor(book: BookEntity): String =
        "${book.id}:${book.fileHash}:${book.lastModifiedMs}"

    private fun loadIndexKeys(): HashSet<String> {
        val loaded = HashSet<String>()
        if (indexFile.isFile) {
            runCatching {
                indexFile.forEachLine { line ->
                    val trimmed = line.trim()
                    if (trimmed.isNotEmpty()) {
                        loaded.add(trimmed)
                    }
                }
            }
        }
        return loaded
    }

    private fun persistIndexKeys() {
        runCatching {
            indexFile.parentFile?.mkdirs()
            val snapshot = synchronized(processedKeys) { processedKeys.toList() }
            indexFile.writeText(snapshot.joinToString("\n"))
        }
    }
}
