package app.bookera.data.scan

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import androidx.annotation.VisibleForTesting
import app.bookera.core.contracts.BookFormat
import app.bookera.core.contracts.EngineRegistry
import app.bookera.data.cache.CoverCacheManager
import app.bookera.data.diagnostics.RingBufferLogger
import app.bookera.data.diagnostics.ScanStatsTracker
import app.bookera.data.local.dao.BookDao
import app.bookera.data.local.dao.WatchedFolderDao
import app.bookera.data.local.entity.BookEntity
import app.bookera.data.local.entity.WatchedFolderEntity
import app.bookera.data.repository.SettingsRepository
import app.bookera.domain.model.StorageAccessTier
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

data class ScanProgressState(
    val isScanning: Boolean = false,
    val processedCount: Int = 0,
    val totalCount: Int = 0,
    val lastError: String? = null
)

class LibraryScanCoordinator(
    private val appContext: Context,
    private val bookDao: BookDao,
    private val watchedFolderDao: WatchedFolderDao,
    private val settingsRepository: SettingsRepository,
    private val engineRegistry: EngineRegistry,
    private val logger: RingBufferLogger,
    private val scanStatsTracker: ScanStatsTracker,
    private val localStorageRootProvider: () -> File = { Environment.getExternalStorageDirectory() },
    private val hasAllFilesAccessProvider: () -> Boolean = {
        StorageAccessHelper.hasAllFilesAccess(appContext)
    },
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val coverCacheManager: CoverCacheManager = CoverCacheManager(appContext),
    private val metadataExtractor: MetadataExtractionCoordinator = MetadataExtractionCoordinator(
        appContext = appContext,
        bookDao = bookDao,
        engineRegistry = engineRegistry,
        coverCacheManager = coverCacheManager,
        logger = logger,
        ioDispatcher = ioDispatcher
    )
) {
    companion object {
        const val AUTO_SCAN_THROTTLE_MS: Long = 5L * 60L * 1000L
        const val HASH_PARALLELISM: Int = 4
        private const val LOG_TAG = "BookScanner"
    }

    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val scanMutex = Mutex()
    private val localWalker = LocalStorageWalker()
    private val safWalker = SafStorageWalker(appContext.contentResolver)
    private val reconciler = BookReconciler(bookDao)

    @Volatile
    private var lastAutoScanAttemptMs: Long = 0L

    private val _scanState = MutableStateFlow(ScanProgressState())
    val scanState: StateFlow<ScanProgressState> = _scanState.asStateFlow()

    fun scanOnStartOrForeground() {
        scope.launch {
            runAutoScanIfDue()
        }
    }

    suspend fun runAutoScanIfDue(): Boolean {
        val now = clockMs()
        if (lastAutoScanAttemptMs > 0L && (now - lastAutoScanAttemptMs) < AUTO_SCAN_THROTTLE_MS) {
            return false
        }

        val currentSettings = settingsRepository.settings.first()
        val watchedFolders = watchedFolderDao.getAll()
        val canScanTierA = currentSettings.storageAccessTier == StorageAccessTier.ALL_FILES &&
            hasAllFilesAccessProvider()
        val canScanTierB = currentSettings.storageAccessTier == StorageAccessTier.SCOPED_SAF &&
            (watchedFolders.isNotEmpty() || currentSettings.standaloneDocumentUris.isNotEmpty())

        if (!canScanTierA && !canScanTierB) {
            return false
        }

        lastAutoScanAttemptMs = now
        withContext(ioDispatcher) { performScan(reason = "foreground") }
        return true
    }

    fun triggerManualScan(reason: String = "manual") {
        scope.launch {
            performScan(reason = reason)
        }
    }

    // Callers may be on the main thread (pull-to-refresh); the walk reads the disk.
    suspend fun triggerManualScanAndAwait(reason: String = "manual"): ReconciliationResult? {
        return withContext(ioDispatcher) { performScan(reason = reason) }
    }

    /** Waits for the scans and metadata extraction already started; tests close the database after it. */
    @VisibleForTesting
    suspend fun awaitBackgroundWork() {
        scope.coroutineContext.job.children.forEach { it.join() }
        metadataExtractor.awaitIdle()
    }

    suspend fun awaitMetadataExtraction() {
        metadataExtractor.awaitIdle()
    }

    suspend fun addSafFolder(treeUri: Uri): WatchedFolderEntity {
        StorageAccessHelper.takePersistableReadPermission(appContext.contentResolver, treeUri)
        val displayName = StorageAccessHelper.resolveTreeDisplayName(appContext.contentResolver, treeUri)
        val folder = WatchedFolderEntity(
            treeUri = treeUri.toString(),
            displayName = displayName,
            lastScannedAt = 0L,
            bookCount = 0
        )
        watchedFolderDao.upsert(folder)
        val settings = settingsRepository.settings.first()
        if (settings.storageAccessTier == StorageAccessTier.UNSET) {
            settingsRepository.setStorageAccessTier(StorageAccessTier.SCOPED_SAF)
        }
        logger.i(LOG_TAG, "Added SAF folder: $displayName ($treeUri)")
        triggerManualScan("saf_folder_added")
        return folder
    }

    suspend fun removeSafFolder(treeUri: String) {
        watchedFolderDao.deleteByTreeUri(treeUri)
        runCatching {
            appContext.contentResolver.releasePersistableUriPermission(
                Uri.parse(treeUri),
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        logger.i(LOG_TAG, "Removed SAF folder: $treeUri")
        triggerManualScan("saf_folder_removed")
    }

    suspend fun addStandaloneDocuments(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val uriStrings = uris.map { uri ->
            StorageAccessHelper.takePersistableReadPermission(appContext.contentResolver, uri)
            uri.toString()
        }
        settingsRepository.addStandaloneDocumentUris(uriStrings)
        val settings = settingsRepository.settings.first()
        if (settings.storageAccessTier == StorageAccessTier.UNSET) {
            settingsRepository.setStorageAccessTier(StorageAccessTier.SCOPED_SAF)
        }
        logger.i(LOG_TAG, "Added ${uriStrings.size} standalone document(s)")
        triggerManualScan("open_files")
    }

    private suspend fun performScan(reason: String): ReconciliationResult? = scanMutex.withLock {
        val startTimeMs = clockMs()
        _scanState.value = ScanProgressState(isScanning = true, processedCount = 0, totalCount = 0)

        return try {
            val settings = settingsRepository.settings.first()
            val existingByUri: Map<String, BookEntity> = bookDao.getAllBooks().associateBy { it.uri }
            val shouldSkipHashing: (String, Long, Long) -> Boolean = { uri, size, lastMod ->
                val existing = existingByUri[uri]
                existing != null &&
                    existing.fileSizeBytes == size &&
                    existing.lastModifiedMs == lastMod &&
                    lastMod > 0L &&
                    existing.format != BookFormat.UNKNOWN
            }

            val unchangedUris = LinkedHashSet<String>()
            val candidates = mutableListOf<DiscoveredCandidate>()
            val scannedTreeUris = LinkedHashSet<String>()
            val scannedStandaloneUris = LinkedHashSet<String>()
            val treeSeenCounts = LinkedHashMap<String, Int>()
            var scannedLocalStorage = false
            var markUnscannedTreesUnavailable = false

            val tierAAllowed = settings.storageAccessTier == StorageAccessTier.ALL_FILES &&
                hasAllFilesAccessProvider()

            if (tierAAllowed) {
                scannedLocalStorage = true
                val localResult = localWalker.walk(
                    rootDir = localStorageRootProvider(),
                    excludedFolders = settings.excludedFolders,
                    shouldSkipHashing = shouldSkipHashing
                )
                unchangedUris.addAll(localResult.unchangedUris)
                candidates.addAll(localResult.candidatesToHash)
            }

            if (settings.storageAccessTier == StorageAccessTier.SCOPED_SAF) {
                markUnscannedTreesUnavailable = true
                val folders = watchedFolderDao.getAll()
                for (folder in folders) {
                    val treeUri = runCatching { Uri.parse(folder.treeUri) }.getOrNull() ?: continue
                    val result = safWalker.walkTree(
                        treeUri = treeUri,
                        rootDisplayName = folder.displayName,
                        excludedFolders = settings.excludedFolders,
                        shouldSkipHashing = shouldSkipHashing
                    )
                    scannedTreeUris.add(folder.treeUri)
                    unchangedUris.addAll(result.unchangedUris)
                    candidates.addAll(result.candidatesToHash)
                    treeSeenCounts[folder.treeUri] =
                        result.unchangedUris.size + result.candidatesToHash.size
                }
            }

            if (settings.standaloneDocumentUris.isNotEmpty()) {
                for (uriStr in settings.standaloneDocumentUris) {
                    val uri = runCatching { Uri.parse(uriStr) }.getOrNull() ?: continue
                    scannedStandaloneUris.add(uriStr)
                    val (unchangedUri, candidate) = safWalker.inspectStandaloneUri(
                        uri = uri,
                        shouldSkipHashing = shouldSkipHashing
                    )
                    if (unchangedUri != null) {
                        unchangedUris.add(unchangedUri)
                    } else if (candidate != null) {
                        candidates.add(candidate)
                    }
                }
            }

            _scanState.update {
                it.copy(isScanning = true, processedCount = 0, totalCount = candidates.size)
            }

            // Bounded parallelism of 4 for hashing
            val semaphore = Semaphore(HASH_PARALLELISM)
            val completedCount = AtomicInteger(0)
            val payloads = coroutineScope {
                candidates.map { candidate ->
                    async(ioDispatcher) {
                        semaphore.withPermit {
                            val payload = buildPayload(candidate)
                            val done = completedCount.incrementAndGet()
                            _scanState.update { state -> state.copy(processedCount = done) }
                            payload
                        }
                    }
                }.awaitAll().filterNotNull()
            }

            val completedAtMs = clockMs()
            val result = reconciler.reconcile(
                unchangedUris = unchangedUris,
                scannedPayloads = payloads,
                scope = ScannedScope(
                    scannedLocalStorage = scannedLocalStorage,
                    scannedTreeUris = scannedTreeUris,
                    scannedStandaloneUris = scannedStandaloneUris,
                    markUnscannedTreesUnavailable = markUnscannedTreesUnavailable
                ),
                nowMs = completedAtMs
            )

            if (treeSeenCounts.isNotEmpty()) {
                val foldersByUri = watchedFolderDao.getAll().associateBy { it.treeUri }
                for ((treeUriStr, count) in treeSeenCounts) {
                    val existingFolder = foldersByUri[treeUriStr] ?: continue
                    watchedFolderDao.upsert(
                        existingFolder.copy(
                            lastScannedAt = completedAtMs,
                            bookCount = count
                        )
                    )
                }
            }

            val durationMs = (completedAtMs - startTimeMs).coerceAtLeast(0L)
            scanStatsTracker.recordScan(completedAtMs = completedAtMs, durationMs = durationMs)
            logger.i(
                LOG_TAG,
                "Scan ($reason) finished in ${durationMs} ms: " +
                    "+${result.inserted} new, ${result.moved} moved, " +
                    "${result.restored} restored, ${result.updated} updated, " +
                    "${result.skippedUnchanged} unchanged, ${result.markedUnavailable} unavailable"
            )
            _scanState.value = ScanProgressState(isScanning = false)
            metadataExtractor.enqueueAfterScan(
                dirtyUris = payloads.mapTo(HashSet(payloads.size)) { it.uri }
            )
            result
        } catch (t: Throwable) {
            val durationMs = (clockMs() - startTimeMs).coerceAtLeast(0L)
            logger.e(LOG_TAG, "Scan ($reason) failed after ${durationMs} ms: ${t.message}")
            _scanState.value = ScanProgressState(isScanning = false, lastError = t.message)
            null
        }
    }

    private suspend fun buildPayload(candidate: DiscoveredCandidate): ScannedBookPayload? {
        val fileHash = runCatching {
            val local = candidate.localFile
            if (local != null) {
                FileHasher.computeHashFromFile(local)
            } else {
                FileHasher.computeHashForContentUri(
                    appContext.contentResolver,
                    Uri.parse(candidate.uri)
                )
            }
        }.onFailure { err ->
            logger.w(LOG_TAG, "Failed hashing ${candidate.displayName}: ${err.message}")
        }.getOrNull() ?: return null

        val fallbackTitle = BookFormatDetector.titleFromDisplayName(candidate.displayName)

        return ScannedBookPayload(
            uri = candidate.uri,
            treeUri = candidate.treeUri,
            fileHash = fileHash,
            displayName = candidate.displayName,
            title = fallbackTitle,
            author = null,
            series = null,
            seriesIndex = null,
            language = null,
            format = candidate.format,
            coverPath = coverCacheManager.existingCoverPath(fileHash),
            fileSizeBytes = candidate.fileSizeBytes,
            lastModifiedMs = candidate.lastModifiedMs,
            folderPath = candidate.folderPath
        )
    }
}
