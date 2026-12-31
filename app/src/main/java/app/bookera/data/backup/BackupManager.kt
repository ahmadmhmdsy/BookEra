package app.bookera.data.backup

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import app.bookera.core.contracts.Locator
import app.bookera.data.fonts.CustomFontImporter
import app.bookera.data.local.BookEraDatabase
import app.bookera.data.local.entity.AnnotationEntity
import app.bookera.data.local.entity.BookCollectionCrossRef
import app.bookera.data.local.entity.BookEntity
import app.bookera.data.local.entity.CollectionEntity
import app.bookera.data.local.entity.PageViewEntity
import app.bookera.data.local.entity.ReaderRouteEntity
import app.bookera.data.local.entity.ReadingProgressEntity
import app.bookera.data.repository.SettingsRepository
import app.bookera.domain.model.ImportedFont
import app.bookera.engines.common.BookTooLargeException
import app.bookera.engines.common.readBounded
import app.bookera.BuildConfig
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

sealed class BackupException(message: String, cause: Throwable? = null) : IOException(message, cause)

class InvalidBackupArchiveException(message: String, cause: Throwable? = null) :
    BackupException(message, cause)

class UnsupportedBackupSchemaException(val foundVersion: Int) :
    BackupException("Unsupported backup schema version: $foundVersion")

class BackupManager(
    private val appContext: Context,
    private val database: BookEraDatabase,
    private val settingsRepository: SettingsRepository,
    private val customFontImporter: CustomFontImporter,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val validateImportedTypefaceWithSystem: Boolean = true,
    private val maxBackupFonts: Int = MAX_BACKUP_FONTS,
    private val maxBackupFontTotalBytes: Long = MAX_BACKUP_FONT_TOTAL_BYTES
) {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    companion object {
        private const val MAX_JSON_ENTRY_BYTES = 32L * 1024L * 1024L
        private const val MAX_FONT_ENTRY_BYTES = 25L * 1024L * 1024L
        private const val MAX_BACKUP_FONTS = 50
        private const val MAX_BACKUP_FONT_TOTAL_BYTES = 200L * 1024L * 1024L

        fun defaultBackupFileName(epochMs: Long = System.currentTimeMillis()): String {
            val date = DateTimeFormatter.ISO_LOCAL_DATE
                .withZone(ZoneOffset.UTC)
                .format(Instant.ofEpochMilli(epochMs))
            return "BookEra-backup-$date.zip"
        }

        internal fun annotationDedupeKey(
            fileHash: String,
            locator: Locator,
            quotedText: String?,
            noteText: String?
        ): String {
            val locKey = buildString {
                append(locator.href.orEmpty())
                append('|')
                append(locator.page?.toString().orEmpty())
                append('|')
                append(locator.charOffset?.toString().orEmpty())
                if (locator.page == null && locator.charOffset == null) {
                    append('|')
                    append(String.format(Locale.US, "%.6f", locator.totalProgression))
                }
            }
            val textKey = quotedText?.trim()?.takeIf { it.isNotEmpty() }
                ?: noteText?.trim().orEmpty()
            return "$fileHash\u0000$locKey\u0000$textKey"
        }
    }

    suspend fun exportToUri(
        uri: Uri,
        nowMs: Long = System.currentTimeMillis()
    ): Result<BackupExportResult> = withContext(ioDispatcher) {
        runCatching {
            val bookDao = database.bookDao()
            val progressDao = database.readingProgressDao()
            val annotationDao = database.annotationDao()
            val collectionDao = database.collectionDao()

            val allBooks = bookDao.getAllBooks()
            val allProgress = progressDao.getAllProgress()
            val allAnnotations = annotationDao.getAll()
            val allCollections = collectionDao.getAllCollections()
            val allCrossRefs = collectionDao.getAllCrossRefs()
            val settings = settingsRepository.settings.first()

            // Collapse multiple physical copies sharing the same fileHash into one canonical record
            val bookRecords = allBooks
                .groupBy { it.fileHash }
                .values
                .map { group ->
                    val canonical = group.maxByOrNull { it.updatedAt } ?: group.first()
                    val bestUpdated = group.maxOf { it.updatedAt }
                    BackupBookRecord(
                        fileHash = canonical.fileHash,
                        title = canonical.title,
                        author = canonical.author,
                        format = canonical.format,
                        status = canonical.readingStatus,
                        favorite = group.any { it.isFavorite },
                        inTrash = group.all { it.isInTrash },
                        lastOpenedAt = group.mapNotNull { it.lastOpenedAt }.maxOrNull(),
                        addedAt = group.minOf { it.addedAt },
                        updatedAt = bestUpdated
                    )
                }

            val progressRecords = allProgress.map { row ->
                BackupProgressRecord(
                    fileHash = row.fileHash,
                    locator = row.locatorJson,
                    totalProgression = row.totalProgression,
                    updatedAt = row.updatedAt
                )
            }

            val annotationRecords = allAnnotations.map { row ->
                BackupAnnotationRecord(
                    fileHash = row.fileHash,
                    kind = row.kind,
                    locator = row.locatorJson,
                    endLocator = row.endLocatorJson,
                    quotedText = row.quotedText,
                    noteText = row.noteText,
                    colorKey = row.colorKey,
                    bookTitleSnapshot = row.bookTitleSnapshot,
                    isOrphaned = row.isOrphaned,
                    createdAt = row.createdAt,
                    updatedAt = row.updatedAt,
                    rects = row.rects
                )
            }

            val hashesByCollection = allCrossRefs.groupBy({ it.collectionId }, { it.fileHash })
            val collectionRecords = allCollections.map { col ->
                BackupCollectionRecord(
                    name = col.name,
                    createdAt = col.createdAt,
                    bookFileHashes = hashesByCollection[col.id].orEmpty().distinct()
                )
            }

            val exportDate = DateTimeFormatter.ISO_LOCAL_DATE
                .withZone(ZoneOffset.UTC)
                .format(Instant.ofEpochMilli(nowMs))

            val backupArchive = BookEraBackupArchive(
                schemaVersion = BackupSchema.CURRENT_SCHEMA_VERSION,
                appVersionName = BuildConfig.VERSION_NAME,
                appVersionCode = BuildConfig.VERSION_CODE,
                exportedAt = nowMs,
                exportDate = exportDate,
                books = bookRecords,
                readingProgress = progressRecords,
                annotations = annotationRecords,
                collections = collectionRecords,
                pageViews = database.pageViewDao().getAll().map { row ->
                    BackupPageViewRecord(
                        fileHash = row.fileHash,
                        marginLeft = row.marginLeft,
                        marginTop = row.marginTop,
                        marginRight = row.marginRight,
                        marginBottom = row.marginBottom,
                        splitSpreads = row.splitSpreads,
                        updatedAt = row.updatedAt
                    )
                },
                readerRoutes = database.readerRouteDao().getAll().map { row ->
                    BackupReaderRouteRecord(
                        fileHash = row.fileHash,
                        engine = row.engine,
                        updatedAt = row.updatedAt
                    )
                }
            )

            val fontEntriesToWrite = mutableListOf<Triple<BackupImportedFontRecord, String, ByteArray>>()
            settings.importedFonts.forEach { font ->
                val fontFile = File(font.filePath)
                if (fontFile.isFile && fontFile.canRead()) {
                    val bytes = runCatching {
                        fontFile.inputStream().use { it.readBounded(MAX_FONT_ENTRY_BYTES) }
                    }.getOrNull()
                    if (bytes != null && bytes.isNotEmpty()) {
                        val ext = fontFile.extension.ifBlank {
                            CustomFontImporter.inferExtension(font.fileName, bytes)
                        }
                        val archivePath = "${BackupSchema.FONTS_DIR_PREFIX}${font.id}.$ext"
                        fontEntriesToWrite.add(
                            Triple(
                                BackupImportedFontRecord(
                                    id = font.id,
                                    displayName = font.displayName,
                                    fileName = font.fileName,
                                    archivePath = archivePath
                                ),
                                archivePath,
                                bytes
                            )
                        )
                    }
                }
            }

            val settingsRecord = BackupSettingsRecord(
                schemaVersion = BackupSchema.CURRENT_SCHEMA_VERSION,
                shellThemePreset = settings.shellThemePreset.storageKey,
                languageTag = settings.language.languageTag,
                readerColorMode = settings.readerColorMode.storageKey,
                readerFont = settings.readerFont.storageKey,
                activeCustomFontId = settings.activeCustomFontId,
                importedFonts = fontEntriesToWrite.map { it.first },
                fontSizeSp = settings.fontSizeSp,
                fontWeight = settings.fontWeight.storageKey,
                lineSpacing = settings.lineSpacing,
                marginHorizontalDp = settings.marginHorizontalDp,
                marginVerticalDp = settings.marginVerticalDp,
                paragraphIndentEm = settings.paragraphIndentEm,
                paragraphSpacingEm = settings.paragraphSpacingEm,
                alignment = settings.alignment.storageKey,
                arabicAlignment = settings.arabicAlignment.storageKey,
                hyphenation = settings.hyphenation,
                pageTurnDirection = settings.pageTurnDirection.storageKey,
                continuousScroll = settings.continuousScroll,
                brightnessFollowSystem = settings.brightnessFollowSystem,
                manualBrightness = settings.manualBrightness,
                readerOrientation = settings.readerOrientation.storageKey,
                keepScreenOn = settings.keepScreenOn,
                volumeKeysTurnPages = settings.volumeKeysTurnPages,
                ttsSpeechRate = settings.ttsSpeechRate,
                ttsPitch = settings.ttsPitch,
                libraryViewMode = settings.libraryViewMode.storageKey,
                librarySortOption = settings.librarySortOption.storageKey,
                librarySortAscending = settings.librarySortAscending,
                storageAccessTier = settings.storageAccessTier.storageKey,
                excludedFolders = settings.excludedFolders
            )

            val outputStream = appContext.contentResolver.openOutputStream(uri)
                ?: throw IOException("Cannot open destination URI for backup export")

            ZipOutputStream(BufferedOutputStream(outputStream)).use { zip ->
                zip.putNextEntry(ZipEntry(BackupSchema.ENTRY_BACKUP_JSON))
                zip.write(json.encodeToString(backupArchive).toByteArray(Charsets.UTF_8))
                zip.closeEntry()

                zip.putNextEntry(ZipEntry(BackupSchema.ENTRY_SETTINGS_JSON))
                zip.write(json.encodeToString(settingsRecord).toByteArray(Charsets.UTF_8))
                zip.closeEntry()

                for ((_, archivePath, fontBytes) in fontEntriesToWrite) {
                    zip.putNextEntry(ZipEntry(archivePath))
                    zip.write(fontBytes)
                    zip.closeEntry()
                }
            }

            BackupExportResult(
                bookCount = bookRecords.size,
                progressCount = progressRecords.size,
                annotationCount = annotationRecords.size,
                collectionCount = collectionRecords.size,
                fontCount = fontEntriesToWrite.size
            )
        }
    }

    suspend fun inspectBackup(uri: Uri): Result<BackupPreviewSummary> = withContext(ioDispatcher) {
        runCatching {
            val parsed = readAndValidateArchive(uri)
            val archive = parsed.archive
            BackupPreviewSummary(
                schemaVersion = archive.schemaVersion,
                appVersionName = archive.appVersionName,
                exportDate = archive.exportDate,
                bookCount = archive.books.size,
                progressCount = archive.readingProgress.size,
                annotationCount = archive.annotations.size,
                collectionCount = archive.collections.size,
                hasSettings = parsed.settings != null,
                fontCount = parsed.fontEntries.size
            )
        }
    }

    suspend fun importFromUri(uri: Uri): Result<BackupImportResult> = withContext(ioDispatcher) {
        runCatching {
            val parsed = readAndValidateArchive(uri)
            val archive = parsed.archive

            val bookDao = database.bookDao()
            val progressDao = database.readingProgressDao()
            val annotationDao = database.annotationDao()
            val collectionDao = database.collectionDao()

            var booksUpdated = 0
            var progressApplied = 0
            var annotationsAdded = 0
            var annotationsUpdated = 0
            var collectionsMerged = 0

            database.withTransaction {
                // 1. Merge books by fileHash (keep newer updatedAt)
                for (incomingBook in archive.books) {
                    val hash = incomingBook.fileHash.trim()
                    if (hash.isEmpty()) continue
                    val existingCopies = bookDao.getByFileHash(hash)
                    if (existingCopies.isNotEmpty()) {
                        for (existing in existingCopies) {
                            if (incomingBook.updatedAt > existing.updatedAt) {
                                val mergedLastOpened = listOfNotNull(
                                    existing.lastOpenedAt,
                                    incomingBook.lastOpenedAt
                                ).maxOrNull()
                                bookDao.update(
                                    existing.copy(
                                        readingStatus = incomingBook.status,
                                        isFavorite = incomingBook.favorite,
                                        isInTrash = incomingBook.inTrash,
                                        lastOpenedAt = mergedLastOpened,
                                        updatedAt = incomingBook.updatedAt
                                    )
                                )
                                booksUpdated++
                            }
                        }
                    } else {
                        bookDao.insert(
                            BookEntity(
                                uri = "backup://$hash",
                                fileHash = hash,
                                displayName = incomingBook.title.ifBlank { hash },
                                title = incomingBook.title.ifBlank { hash },
                                author = incomingBook.author,
                                format = incomingBook.format,
                                readingStatus = incomingBook.status,
                                isFavorite = incomingBook.favorite,
                                isAvailable = false,
                                isInTrash = incomingBook.inTrash,
                                addedAt = incomingBook.addedAt.takeIf { it > 0L } ?: archive.exportedAt,
                                lastOpenedAt = incomingBook.lastOpenedAt,
                                updatedAt = incomingBook.updatedAt.takeIf { it > 0L } ?: archive.exportedAt
                            )
                        )
                        booksUpdated++
                    }
                }

                // 2. Merge reading progress by fileHash (keep newer updatedAt)
                for (incomingProgress in archive.readingProgress) {
                    val hash = incomingProgress.fileHash.trim()
                    if (hash.isEmpty()) continue
                    val existing = progressDao.getByFileHash(hash)
                    if (existing == null || incomingProgress.updatedAt > existing.updatedAt) {
                        progressDao.upsert(
                            ReadingProgressEntity(
                                fileHash = hash,
                                locatorJson = incomingProgress.locator,
                                totalProgression = incomingProgress.totalProgression.coerceIn(0.0, 1.0),
                                updatedAt = incomingProgress.updatedAt
                            )
                        )
                        progressApplied++
                    }
                }

                // Page views (crop and split) go the same way as reading progress
                val pageViewDao = database.pageViewDao()
                for (incoming in archive.pageViews) {
                    val hash = incoming.fileHash.trim()
                    if (hash.isEmpty()) continue
                    val existing = pageViewDao.getByFileHash(hash)
                    if (existing == null || incoming.updatedAt > existing.updatedAt) {
                        pageViewDao.upsert(
                            PageViewEntity(
                                fileHash = hash,
                                marginLeft = incoming.marginLeft,
                                marginTop = incoming.marginTop,
                                marginRight = incoming.marginRight,
                                marginBottom = incoming.marginBottom,
                                splitSpreads = incoming.splitSpreads,
                                updatedAt = incoming.updatedAt
                            )
                        )
                    }
                }

                // Reader routes: the newest route per book wins, like progress and page views.
                val readerRouteDao = database.readerRouteDao()
                for (incoming in archive.readerRoutes) {
                    val hash = incoming.fileHash.trim()
                    if (hash.isEmpty()) continue
                    val route = app.bookera.domain.reader.ReaderRoute.fromKey(incoming.engine) ?: continue
                    val existing = readerRouteDao.getByFileHash(hash)
                    if (existing == null || incoming.updatedAt > existing.updatedAt) {
                        readerRouteDao.upsert(
                            ReaderRouteEntity(
                                fileHash = hash,
                                engine = route.storageKey,
                                updatedAt = incoming.updatedAt
                            )
                        )
                    }
                }

                // 3. Merge annotations without duplicating (match on fileHash + locator + text)
                val existingAnnotationsByKey = HashMap<String, AnnotationEntity>()
                for (existing in annotationDao.getAll()) {
                    val key = annotationDedupeKey(
                        fileHash = existing.fileHash,
                        locator = existing.locatorJson,
                        quotedText = existing.quotedText,
                        noteText = existing.noteText
                    )
                    existingAnnotationsByKey.putIfAbsent(key, existing)
                }

                for (incoming in archive.annotations) {
                    val hash = incoming.fileHash.trim()
                    if (hash.isEmpty()) continue
                    val key = annotationDedupeKey(
                        fileHash = hash,
                        locator = incoming.locator,
                        quotedText = incoming.quotedText,
                        noteText = incoming.noteText
                    )
                    val matched = existingAnnotationsByKey[key]
                    if (matched == null) {
                        val insertedEntity = AnnotationEntity(
                            fileHash = hash,
                            kind = incoming.kind,
                            locatorJson = incoming.locator,
                            endLocatorJson = incoming.endLocator,
                            quotedText = incoming.quotedText,
                            noteText = incoming.noteText,
                            colorKey = incoming.colorKey,
                            bookTitleSnapshot = incoming.bookTitleSnapshot,
                            isOrphaned = incoming.isOrphaned,
                            createdAt = incoming.createdAt,
                            updatedAt = incoming.updatedAt,
                            rects = incoming.rects
                        )
                        val newId = annotationDao.insert(insertedEntity)
                        existingAnnotationsByKey[key] = insertedEntity.copy(id = newId)
                        annotationsAdded++
                    } else if (incoming.updatedAt > matched.updatedAt) {
                        val updatedEntity = matched.copy(
                            kind = incoming.kind,
                            endLocatorJson = incoming.endLocator ?: matched.endLocatorJson,
                            quotedText = incoming.quotedText ?: matched.quotedText,
                            noteText = incoming.noteText,
                            colorKey = incoming.colorKey,
                            bookTitleSnapshot = incoming.bookTitleSnapshot.ifBlank { matched.bookTitleSnapshot },
                            isOrphaned = incoming.isOrphaned,
                            updatedAt = incoming.updatedAt,
                            rects = incoming.rects ?: matched.rects
                        )
                        annotationDao.update(updatedEntity)
                        existingAnnotationsByKey[key] = updatedEntity
                        annotationsUpdated++
                    }
                }

                // 4. Merge collections and links without duplicating names or links
                val collectionsByNormalizedName = HashMap<String, CollectionEntity>()
                for (col in collectionDao.getAllCollections()) {
                    collectionsByNormalizedName.putIfAbsent(
                        col.name.trim().lowercase(Locale.ROOT),
                        col
                    )
                }

                for (incomingCol in archive.collections) {
                    val trimmedName = incomingCol.name.trim()
                    if (trimmedName.isEmpty()) continue
                    val normKey = trimmedName.lowercase(Locale.ROOT)
                    val targetCol = collectionsByNormalizedName[normKey] ?: run {
                        val newEntity = CollectionEntity(
                            name = trimmedName,
                            createdAt = incomingCol.createdAt.takeIf { it > 0L } ?: archive.exportedAt
                        )
                        val insertedId = collectionDao.insert(newEntity)
                        newEntity.copy(id = insertedId).also {
                            collectionsByNormalizedName[normKey] = it
                        }
                    }
                    collectionsMerged++
                    for (bookHash in incomingCol.bookFileHashes) {
                        val trimmedHash = bookHash.trim()
                        if (trimmedHash.isNotEmpty()) {
                            collectionDao.addBookToCollection(
                                BookCollectionCrossRef(
                                    collectionId = targetCol.id,
                                    fileHash = trimmedHash
                                )
                            )
                        }
                    }
                }
            }

            // 5. Restore imported fonts and settings. Each step is independent:
            // the database transaction above already committed, so a failure here
            // must be reported as a partial import instead of a silent success.
            val failedParts = mutableListOf<String>()
            val restoredFonts = mutableListOf<ImportedFont>()
            val actualFontIdByArchiveId = HashMap<String, String>()
            val fontRecordsByPath = parsed.settings?.importedFonts.orEmpty()
                .associateBy { normalizeEntryPath(it.archivePath) }

            var fontsFailed = false
            try {
                for ((entryPath, fontBytes) in parsed.fontEntries) {
                    val meta = fontRecordsByPath[entryPath]
                    val rawFileName = entryPath.substringAfterLast('/')
                    val fallbackId = rawFileName.substringBeforeLast('.')
                    val requestedId = meta?.id ?: fallbackId
                    val restored = customFontImporter.restoreFontFromBytes(
                        id = requestedId,
                        displayName = meta?.displayName ?: CustomFontImporter.cleanDisplayName(rawFileName),
                        fileName = meta?.fileName ?: rawFileName,
                        bytes = fontBytes,
                        validateSystemTypeface = validateImportedTypefaceWithSystem
                    )
                    if (restored == null) {
                        fontsFailed = true
                        continue
                    }
                    restoredFonts.add(restored)
                    if (restored.id != requestedId) {
                        actualFontIdByArchiveId[requestedId] = restored.id
                    }
                }
            } catch (err: CancellationException) {
                throw err
            } catch (_: Throwable) {
                fontsFailed = true
            }
            if (fontsFailed) failedParts.add("fonts")

            var settingsFailed = false
            val archiveSettings = parsed.settings
            if (archiveSettings != null) {
                try {
                    val restoredSettings = archiveSettings.toAppSettings()
                    val remappedActiveId = restoredSettings.activeCustomFontId?.let { archiveId ->
                        actualFontIdByArchiveId[archiveId] ?: archiveId
                    }
                    val settingsToApply = if (remappedActiveId != restoredSettings.activeCustomFontId) {
                        restoredSettings.copy(activeCustomFontId = remappedActiveId)
                    } else {
                        restoredSettings
                    }
                    settingsRepository.applyRestoredSettings(
                        restored = settingsToApply,
                        restoredFonts = restoredFonts
                    )
                } catch (err: CancellationException) {
                    throw err
                } catch (_: Throwable) {
                    settingsFailed = true
                }
            } else if (restoredFonts.isNotEmpty()) {
                try {
                    restoredFonts.forEach { font ->
                        settingsRepository.addImportedFont(font, selectImmediately = false)
                    }
                } catch (err: CancellationException) {
                    throw err
                } catch (_: Throwable) {
                    settingsFailed = true
                }
            }
            if (settingsFailed) failedParts.add("settings")

            BackupImportResult(
                booksUpdated = booksUpdated,
                progressApplied = progressApplied,
                annotationsAdded = annotationsAdded,
                annotationsUpdated = annotationsUpdated,
                collectionsMerged = collectionsMerged,
                fontsRestored = restoredFonts.size,
                settingsApplied = archiveSettings != null && !settingsFailed,
                partial = failedParts.isNotEmpty(),
                failedParts = failedParts.toList()
            )
        }
    }

    private data class ParsedArchiveBundle(
        val archive: BookEraBackupArchive,
        val settings: BackupSettingsRecord?,
        val fontEntries: Map<String, ByteArray>
    )

    private fun readAndValidateArchive(uri: Uri): ParsedArchiveBundle {
        val stream = appContext.contentResolver.openInputStream(uri)
            ?: throw InvalidBackupArchiveException("Cannot open selected backup file")

        var backupBytes: ByteArray? = null
        var settingsBytes: ByteArray? = null
        val fontEntries = LinkedHashMap<String, ByteArray>()
        var totalFontBytes = 0L

        try {
            ZipInputStream(BufferedInputStream(stream)).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory) {
                        val normPath = normalizeEntryPath(entry.name)
                        when {
                            normPath == BackupSchema.ENTRY_BACKUP_JSON -> {
                                backupBytes = readArchiveEntry(
                                    zip = zip,
                                    maxBytes = MAX_JSON_ENTRY_BYTES,
                                    exceedsMessage = "Backup entry exceeds the maximum size of $MAX_JSON_ENTRY_BYTES bytes"
                                )
                            }
                            normPath == BackupSchema.ENTRY_SETTINGS_JSON -> {
                                settingsBytes = readArchiveEntry(
                                    zip = zip,
                                    maxBytes = MAX_JSON_ENTRY_BYTES,
                                    exceedsMessage = "Backup entry exceeds the maximum size of $MAX_JSON_ENTRY_BYTES bytes"
                                )
                            }
                            normPath.startsWith(BackupSchema.FONTS_DIR_PREFIX) &&
                                !normPath.contains("..") -> {
                                if (fontEntries.size >= maxBackupFonts) {
                                    throw InvalidBackupArchiveException(
                                        "Backup contains more than the maximum of $maxBackupFonts fonts"
                                    )
                                }
                                val remainingTotal = (maxBackupFontTotalBytes - totalFontBytes)
                                    .coerceAtLeast(0L)
                                val entryCap = minOf(MAX_FONT_ENTRY_BYTES, remainingTotal)
                                val bytes = try {
                                    zip.readBounded(entryCap)
                                } catch (err: BookTooLargeException) {
                                    val message = if (remainingTotal < MAX_FONT_ENTRY_BYTES) {
                                        "Backup fonts exceed the maximum total size of $maxBackupFontTotalBytes bytes"
                                    } else {
                                        "Backup font entry exceeds the maximum size of $MAX_FONT_ENTRY_BYTES bytes"
                                    }
                                    throw InvalidBackupArchiveException(message, err)
                                }
                                totalFontBytes += bytes.size.toLong()
                                if (bytes.isNotEmpty()) {
                                    fontEntries[normPath] = bytes
                                }
                            }
                        }
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
        } catch (err: BackupException) {
            throw err
        } catch (err: Throwable) {
            throw InvalidBackupArchiveException("Backup file is not a valid ZIP archive", err)
        }

        val rawBackupJson = backupBytes
            ?: throw InvalidBackupArchiveException("Backup archive is missing backup.json")

        val archive = runCatching {
            json.decodeFromString<BookEraBackupArchive>(rawBackupJson.toString(Charsets.UTF_8))
        }.getOrElse { err ->
            throw InvalidBackupArchiveException("backup.json is unreadable or malformed", err)
        }

        if (archive.schemaVersion !in 1..BackupSchema.CURRENT_SCHEMA_VERSION) {
            throw UnsupportedBackupSchemaException(archive.schemaVersion)
        }

        val settingsRecord = settingsBytes?.let { raw ->
            runCatching {
                json.decodeFromString<BackupSettingsRecord>(raw.toString(Charsets.UTF_8))
            }.getOrElse { err ->
                throw InvalidBackupArchiveException("settings.json is malformed", err)
            }
        }
        if (settingsRecord != null &&
            settingsRecord.schemaVersion !in 1..BackupSchema.CURRENT_SCHEMA_VERSION
        ) {
            throw UnsupportedBackupSchemaException(settingsRecord.schemaVersion)
        }

        return ParsedArchiveBundle(
            archive = archive,
            settings = settingsRecord,
            fontEntries = fontEntries
        )
    }

    private fun readArchiveEntry(
        zip: ZipInputStream,
        maxBytes: Long,
        exceedsMessage: String
    ): ByteArray = try {
        zip.readBounded(maxBytes)
    } catch (err: BookTooLargeException) {
        throw InvalidBackupArchiveException(exceedsMessage, err)
    }

    private fun normalizeEntryPath(raw: String): String =
        raw.replace('\\', '/').trimStart('/')
}
