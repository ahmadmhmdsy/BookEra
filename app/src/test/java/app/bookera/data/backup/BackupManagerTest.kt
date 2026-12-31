package app.bookera.data.backup

import android.content.Context
import android.net.Uri
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import app.bookera.core.contracts.BookFormat
import app.bookera.core.contracts.Locator
import app.bookera.data.diagnostics.RingBufferLogger
import app.bookera.data.diagnostics.ScanStatsTracker
import app.bookera.data.fonts.CustomFontImporter
import app.bookera.data.local.BookEraDatabase
import app.bookera.data.local.entity.AnnotationEntity
import app.bookera.data.local.entity.BookCollectionCrossRef
import app.bookera.data.local.entity.BookEntity
import app.bookera.data.local.entity.CollectionEntity
import app.bookera.data.local.entity.PageViewEntity
import app.bookera.data.local.entity.ReadingProgressEntity
import app.bookera.data.repository.DefaultEngineRegistry
import app.bookera.data.repository.SettingsRepository
import app.bookera.data.scan.FileHasher
import app.bookera.data.scan.LibraryScanCoordinator
import app.bookera.domain.model.AnnotationColorKey
import app.bookera.domain.model.AnnotationKind
import app.bookera.domain.model.AppLanguage
import app.bookera.domain.model.ImportedFont
import app.bookera.domain.model.LibrarySortOption
import app.bookera.domain.model.PageRect
import app.bookera.domain.model.LibraryViewMode
import app.bookera.domain.model.ReaderColorMode
import app.bookera.domain.model.ReadingStatus
import app.bookera.domain.model.ShellThemePreset
import app.bookera.domain.model.StorageAccessTier
import app.bookera.testsupport.CloseAppDataRule
import app.bookera.testsupport.TestRuleOrder
import app.bookera.testsupport.closeWhenIdle
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BackupManagerTest {

    @get:Rule(order = TestRuleOrder.TEMP_FILES)
    val tempFolder = TemporaryFolder()

    @get:Rule(order = TestRuleOrder.CLOSE_APP_DATA)
    val closeAppDataRule = CloseAppDataRule { closeWhenIdle(dbs) }

    private lateinit var context: Context
    private val dbs = mutableListOf<BookEraDatabase>()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    private fun newDb(): BookEraDatabase =
        Room.inMemoryDatabaseBuilder(context, BookEraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
            .also { dbs.add(it) }

    private fun kotlinx.coroutines.test.TestScope.newSettings(name: String): SettingsRepository {
        val file = File(tempFolder.newFolder(), "$name.preferences_pb")
        return SettingsRepository(
            PreferenceDataStoreFactory.create(scope = backgroundScope, produceFile = { file })
        )
    }

    @Test
    fun `defaultBackupFileName formats ISO UTC date cleanly`() {
        val name = BackupManager.defaultBackupFileName(1_735_689_600_000L) // 2025-01-01T00:00:00Z
        assertEquals("BookEra-backup-2025-01-01.zip", name)
    }

    @Test
    fun `export creates valid archive and import restores settings, fonts, collections, and progress`() = runTest {
        val ioDispatcher = UnconfinedTestDispatcher(testScheduler)

        // Source setup
        val sourceDb = newDb()
        val sourceSettings = newSettings("source_prefs")
        val sourceFontsDir = tempFolder.newFolder("source_fonts")
        val fontFile = File(sourceFontsDir, "imported_serif.ttf").apply {
            // Minimal SFNT TTF header bytes
            writeBytes(byteArrayOf(0x00, 0x01, 0x00, 0x00, 0x00, 0x0A) + ByteArray(64) { 0x42 })
        }
        val importedFont = ImportedFont(
            id = "custom_serif_1",
            displayName = "Custom Serif",
            fileName = "imported_serif.ttf",
            filePath = fontFile.absolutePath
        )

        sourceSettings.setShellThemePreset(ShellThemePreset.SLATE_DARK)
        sourceSettings.setLanguage(AppLanguage.ARABIC)
        sourceSettings.setReaderColorMode(ReaderColorMode.SEPIA)
        sourceSettings.setFontSizeSp(22f)
        sourceSettings.setLibraryViewMode(LibraryViewMode.GRID)
        sourceSettings.setLibrarySort(LibrarySortOption.TITLE, ascending = true)
        sourceSettings.addImportedFont(importedFont, selectImmediately = true)

        val hash1 = "aaaa1111bbbb2222cccc3333dddd4444aaaa1111bbbb2222cccc3333dddd4444"
        sourceDb.bookDao().insert(
            BookEntity(
                uri = "file:///books/desert.epub",
                fileHash = hash1,
                displayName = "desert.epub",
                title = "Desert Tales",
                author = "A. Author",
                format = BookFormat.EPUB,
                readingStatus = ReadingStatus.READING_NOW,
                isFavorite = true,
                addedAt = 1000L,
                lastOpenedAt = 5000L,
                updatedAt = 5000L
            )
        )
        val loc1 = Locator(
            fileHash = hash1,
            href = "chapter_2.xhtml",
            charOffset = 420,
            progression = 0.4,
            totalProgression = 0.55
        )
        sourceDb.readingProgressDao().upsert(
            ReadingProgressEntity(
                fileHash = hash1,
                locatorJson = loc1,
                totalProgression = 0.55,
                updatedAt = 5200L
            )
        )
        sourceDb.annotationDao().insert(
            AnnotationEntity(
                fileHash = hash1,
                kind = AnnotationKind.NOTE,
                locatorJson = Locator(
                    fileHash = hash1,
                    href = "chapter_2.xhtml",
                    charOffset = 100,
                    highlight = "Golden dunes"
                ),
                quotedText = "Golden dunes",
                noteText = "Great passage",
                colorKey = AnnotationColorKey.GREEN,
                bookTitleSnapshot = "Desert Tales",
                createdAt = 5100L,
                updatedAt = 5100L,
                rects = listOf(PageRect(0.1f, 0.2f, 0.6f, 0.25f))
            )
        )
        val pageView = PageViewEntity(hash1, 0.1f, 0.05f, 0.12f, 0f, splitSpreads = true, updatedAt = 5200L)
        sourceDb.pageViewDao().upsert(pageView)
        val colId = sourceDb.collectionDao().insert(
            CollectionEntity(name = "Favorites Shelf", createdAt = 2000L)
        )
        sourceDb.collectionDao().addBookToCollection(
            BookCollectionCrossRef(collectionId = colId, fileHash = hash1)
        )

        val backupZip = File(tempFolder.newFolder(), "BookEra-backup-2026-12-16.zip")
        val sourceManager = BackupManager(
            appContext = context,
            database = sourceDb,
            settingsRepository = sourceSettings,
            customFontImporter = CustomFontImporter(context),
            ioDispatcher = ioDispatcher,
            validateImportedTypefaceWithSystem = false
        )

        val exportRes = sourceManager.exportToUri(Uri.fromFile(backupZip), nowMs = 1_765_843_200_000L)
            .getOrThrow()
        assertEquals(1, exportRes.bookCount)
        assertEquals(1, exportRes.progressCount)
        assertEquals(1, exportRes.annotationCount)
        assertEquals(1, exportRes.collectionCount)
        assertEquals(1, exportRes.fontCount)

        // Verify ZIP entries directly
        ZipFile(backupZip).use { zip ->
            assertNotNull(zip.getEntry(BackupSchema.ENTRY_BACKUP_JSON))
            assertNotNull(zip.getEntry(BackupSchema.ENTRY_SETTINGS_JSON))
            assertNotNull(zip.getEntry("${BackupSchema.FONTS_DIR_PREFIX}custom_serif_1.ttf"))
        }

        // Target fresh install
        val targetDb = newDb()
        val targetSettings = newSettings("target_prefs")
        val targetManager = BackupManager(
            appContext = context,
            database = targetDb,
            settingsRepository = targetSettings,
            customFontImporter = CustomFontImporter(context),
            ioDispatcher = ioDispatcher,
            validateImportedTypefaceWithSystem = false
        )

        val preview = targetManager.inspectBackup(Uri.fromFile(backupZip)).getOrThrow()
        assertEquals(BackupSchema.CURRENT_SCHEMA_VERSION, preview.schemaVersion)
        assertEquals(1, preview.bookCount)
        assertEquals(1, preview.progressCount)
        assertEquals(1, preview.annotationCount)
        assertEquals(1, preview.collectionCount)
        assertEquals(1, preview.fontCount)
        assertTrue(preview.hasSettings)

        val importRes = targetManager.importFromUri(Uri.fromFile(backupZip)).getOrThrow()
        assertEquals(1, importRes.booksUpdated)
        assertEquals(1, importRes.progressApplied)
        assertEquals(1, importRes.annotationsAdded)
        assertEquals(1, importRes.collectionsMerged)
        assertEquals(1, importRes.fontsRestored)
        assertTrue(importRes.settingsApplied)

        val restoredBook = targetDb.bookDao().getByFileHash(hash1).single()
        assertEquals("backup://$hash1", restoredBook.uri)
        assertEquals(ReadingStatus.READING_NOW, restoredBook.readingStatus)
        assertTrue(restoredBook.isFavorite)
        assertFalse(restoredBook.isAvailable)

        val restoredProg = targetDb.readingProgressDao().getByFileHash(hash1)!!
        assertEquals(0.55, restoredProg.totalProgression, 0.0001)
        assertEquals(420, restoredProg.locatorJson.charOffset)

        assertEquals(listOf(pageView), targetDb.pageViewDao().getAll())

        val restoredAnns = targetDb.annotationDao().getAll()
        assertEquals(1, restoredAnns.size)
        assertEquals("Great passage", restoredAnns.first().noteText)
        assertEquals(listOf(PageRect(0.1f, 0.2f, 0.6f, 0.25f)), restoredAnns.first().rects)

        val restoredCols = targetDb.collectionDao().getAllCollections()
        assertEquals(1, restoredCols.size)
        assertEquals("Favorites Shelf", restoredCols.first().name)
        assertEquals(1, targetDb.collectionDao().getAllCrossRefs().size)

        val appliedSettings = targetSettings.settings.first()
        assertEquals(ShellThemePreset.SLATE_DARK, appliedSettings.shellThemePreset)
        assertEquals(AppLanguage.ARABIC, appliedSettings.language)
        assertEquals(ReaderColorMode.SEPIA, appliedSettings.readerColorMode)
        assertEquals(22f, appliedSettings.fontSizeSp, 0.01f)
        assertEquals(LibraryViewMode.GRID, appliedSettings.libraryViewMode)
        assertEquals(LibrarySortOption.TITLE, appliedSettings.librarySortOption)
        assertEquals("custom_serif_1", appliedSettings.activeCustomFontId)
        assertEquals(1, appliedSettings.importedFonts.size)
        assertTrue(File(appliedSettings.importedFonts.first().filePath).isFile)
    }

    @Test
    fun `import merges by fileHash keeping newer updatedAt and never duplicating annotations`() = runTest {
        val ioDispatcher = UnconfinedTestDispatcher(testScheduler)
        val db = newDb()
        val settings = newSettings("merge_prefs")
        val manager = BackupManager(
            appContext = context,
            database = db,
            settingsRepository = settings,
            customFontImporter = CustomFontImporter(context),
            ioDispatcher = ioDispatcher,
            validateImportedTypefaceWithSystem = false
        )

        val hashWinIncoming = "1111".repeat(16)
        val hashKeepExisting = "2222".repeat(16)

        // Existing rows
        db.bookDao().insert(
            BookEntity(
                uri = "file:///book1.epub",
                fileHash = hashWinIncoming,
                displayName = "book1.epub",
                title = "Book 1",
                format = BookFormat.EPUB,
                readingStatus = ReadingStatus.TO_READ,
                isFavorite = false,
                updatedAt = 2000L
            )
        )
        db.bookDao().insert(
            BookEntity(
                uri = "file:///book2.epub",
                fileHash = hashKeepExisting,
                displayName = "book2.epub",
                title = "Book 2",
                format = BookFormat.EPUB,
                readingStatus = ReadingStatus.HAVE_READ,
                isFavorite = true,
                updatedAt = 9000L
            )
        )
        db.readingProgressDao().upsert(
            ReadingProgressEntity(
                fileHash = hashWinIncoming,
                locatorJson = Locator(fileHash = hashWinIncoming, charOffset = 10, totalProgression = 0.1),
                totalProgression = 0.1,
                updatedAt = 2000L
            )
        )
        db.readingProgressDao().upsert(
            ReadingProgressEntity(
                fileHash = hashKeepExisting,
                locatorJson = Locator(fileHash = hashKeepExisting, charOffset = 900, totalProgression = 0.9),
                totalProgression = 0.9,
                updatedAt = 9000L
            )
        )
        val sameLocator = Locator(
            fileHash = hashWinIncoming,
            href = "ch1",
            charOffset = 50,
            highlight = "Important quote"
        )
        // Same annotation already present with older updatedAt -> should update in place, NOT duplicate
        db.annotationDao().insert(
            AnnotationEntity(
                fileHash = hashWinIncoming,
                kind = AnnotationKind.HIGHLIGHT,
                locatorJson = sameLocator,
                quotedText = "Important quote",
                noteText = null,
                colorKey = AnnotationColorKey.YELLOW,
                bookTitleSnapshot = "Book 1",
                createdAt = 1000L,
                updatedAt = 2000L,
                rects = listOf(PageRect(0.1f, 0.2f, 0.6f, 0.25f))
            )
        )
        // Existing collection with case-insensitive name match
        val existingColId = db.collectionDao().insert(
            CollectionEntity(name = "History", createdAt = 1000L)
        )
        db.collectionDao().addBookToCollection(
            BookCollectionCrossRef(collectionId = existingColId, fileHash = hashKeepExisting)
        )

        val incomingArchive = BookEraBackupArchive(
            schemaVersion = BackupSchema.CURRENT_SCHEMA_VERSION,
            appVersionName = "1.0",
            exportedAt = 8000L,
            exportDate = "2026-12-16",
            books = listOf(
                BackupBookRecord(
                    fileHash = hashWinIncoming,
                    title = "Book 1",
                    status = ReadingStatus.READING_NOW,
                    favorite = true,
                    updatedAt = 8000L // newer -> wins
                ),
                BackupBookRecord(
                    fileHash = hashKeepExisting,
                    title = "Book 2",
                    status = ReadingStatus.TO_READ,
                    favorite = false,
                    updatedAt = 3000L // older -> ignored
                )
            ),
            readingProgress = listOf(
                BackupProgressRecord(
                    fileHash = hashWinIncoming,
                    locator = Locator(fileHash = hashWinIncoming, charOffset = 500, totalProgression = 0.5),
                    totalProgression = 0.5,
                    updatedAt = 8000L // newer -> wins
                ),
                BackupProgressRecord(
                    fileHash = hashKeepExisting,
                    locator = Locator(fileHash = hashKeepExisting, charOffset = 100, totalProgression = 0.2),
                    totalProgression = 0.2,
                    updatedAt = 3000L // older -> ignored
                )
            ),
            annotations = listOf(
                // Exact match on fileHash + locator + text, newer updatedAt -> updates note/color without duplicating
                BackupAnnotationRecord(
                    fileHash = hashWinIncoming,
                    kind = AnnotationKind.NOTE,
                    locator = sameLocator,
                    quotedText = "Important quote",
                    noteText = "Updated note from backup",
                    colorKey = AnnotationColorKey.BLUE,
                    bookTitleSnapshot = "Book 1",
                    createdAt = 1000L,
                    updatedAt = 8000L
                ),
                // Brand new annotation -> added
                BackupAnnotationRecord(
                    fileHash = hashKeepExisting,
                    kind = AnnotationKind.BOOKMARK,
                    locator = Locator(fileHash = hashKeepExisting, href = "ch3", charOffset = 12),
                    bookTitleSnapshot = "Book 2",
                    createdAt = 4000L,
                    updatedAt = 4000L
                )
            ),
            collections = listOf(
                BackupCollectionRecord(
                    name = "history", // matches existing "History"
                    bookFileHashes = listOf(hashKeepExisting, hashWinIncoming)
                )
            )
        )

        val zipFile = File(tempFolder.newFolder(), "merge.zip")
        ZipOutputStream(zipFile.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry(BackupSchema.ENTRY_BACKUP_JSON))
            zip.write(json.encodeToString(incomingArchive).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }

        val result = manager.importFromUri(Uri.fromFile(zipFile)).getOrThrow()
        assertEquals(1, result.booksUpdated)
        assertEquals(1, result.progressApplied)
        assertEquals(1, result.annotationsAdded)
        assertEquals(1, result.annotationsUpdated)

        // Re-importing the exact same backup a second time must add/update 0 annotations!
        val secondPass = manager.importFromUri(Uri.fromFile(zipFile)).getOrThrow()
        assertEquals(0, secondPass.annotationsAdded)
        assertEquals(0, secondPass.annotationsUpdated)

        val book1 = db.bookDao().getByFileHash(hashWinIncoming).single()
        assertEquals(ReadingStatus.READING_NOW, book1.readingStatus)
        assertTrue(book1.isFavorite)

        val book2 = db.bookDao().getByFileHash(hashKeepExisting).single()
        assertEquals(ReadingStatus.HAVE_READ, book2.readingStatus)
        assertTrue(book2.isFavorite)

        assertEquals(0.5, db.readingProgressDao().getByFileHash(hashWinIncoming)!!.totalProgression, 0.001)
        assertEquals(0.9, db.readingProgressDao().getByFileHash(hashKeepExisting)!!.totalProgression, 0.001)

        val allAnns = db.annotationDao().getAll()
        assertEquals(2, allAnns.size)
        val mergedQuote = allAnns.first { it.fileHash == hashWinIncoming }
        assertEquals("Updated note from backup", mergedQuote.noteText)
        assertEquals(AnnotationColorKey.BLUE, mergedQuote.colorKey)
        // An older backup knows no places on the page; the ones stored here stay.
        assertEquals(listOf(PageRect(0.1f, 0.2f, 0.6f, 0.25f)), mergedQuote.rects)

        // Collections weren't duplicated
        assertEquals(1, db.collectionDao().getAllCollections().size)
        assertEquals(2, db.collectionDao().getAllCrossRefs().size)
    }

    @Test
    fun `inspectBackup and importFromUri reject unsupported schemaVersion without modifying DB`() = runTest {
        val ioDispatcher = UnconfinedTestDispatcher(testScheduler)
        val db = newDb()
        val settings = newSettings("schema_prefs")
        val manager = BackupManager(
            appContext = context,
            database = db,
            settingsRepository = settings,
            customFontImporter = CustomFontImporter(context),
            ioDispatcher = ioDispatcher
        )

        val futureArchive = BookEraBackupArchive(
            schemaVersion = 99,
            appVersionName = "9.0",
            exportedAt = 1234L,
            exportDate = "2030-01-01",
            books = listOf(BackupBookRecord(fileHash = "abc", title = "Future"))
        )
        val zipFile = File(tempFolder.newFolder(), "future.zip")
        ZipOutputStream(zipFile.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry(BackupSchema.ENTRY_BACKUP_JSON))
            zip.write(json.encodeToString(futureArchive).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }

        val inspectResult = manager.inspectBackup(Uri.fromFile(zipFile))
        assertTrue(inspectResult.isFailure)
        assertTrue(inspectResult.exceptionOrNull() is UnsupportedBackupSchemaException)
        assertEquals(99, (inspectResult.exceptionOrNull() as UnsupportedBackupSchemaException).foundVersion)

        val importResult = manager.importFromUri(Uri.fromFile(zipFile))
        assertTrue(importResult.isFailure)
        assertTrue(importResult.exceptionOrNull() is UnsupportedBackupSchemaException)
        assertEquals(0, db.bookDao().getAllBooks().size)
    }

    @Test
    fun `scanning disk reconciles backup placeholder row into real discovered file`() = runTest {
        val ioDispatcher = UnconfinedTestDispatcher(testScheduler)
        val db = newDb()
        val settings = newSettings("reconcile_backup_prefs")
        settings.setStorageAccessTier(StorageAccessTier.ALL_FILES)

        val root = tempFolder.newFolder("reconcile_root")
        val txtFile = File(root, "Books/novel.txt").apply {
            parentFile?.mkdirs()
            writeText("Backup reconciliation verification text.", Charsets.UTF_8)
        }
        val fileHash = FileHasher.computeHashFromFile(txtFile)

        // Pre-seed backup placeholder row as created by BackupManager.importFromUri
        db.bookDao().insert(
            BookEntity(
                uri = "backup://$fileHash",
                fileHash = fileHash,
                displayName = "Restored Novel",
                title = "Restored Novel",
                format = BookFormat.TXT,
                readingStatus = ReadingStatus.READING_NOW,
                isFavorite = true,
                isAvailable = false,
                addedAt = 100L,
                updatedAt = 500L
            )
        )

        val coordinator = LibraryScanCoordinator(
            appContext = context,
            bookDao = db.bookDao(),
            watchedFolderDao = db.watchedFolderDao(),
            settingsRepository = settings,
            engineRegistry = DefaultEngineRegistry(emptyList()),
            logger = RingBufferLogger(),
            scanStatsTracker = ScanStatsTracker(),
            localStorageRootProvider = { root },
            hasAllFilesAccessProvider = { true },
            ioDispatcher = ioDispatcher
        )

        val scanResult = coordinator.triggerManualScanAndAwait("reconcile_backup")!!
        assertEquals(1, scanResult.moved)

        val books = db.bookDao().getAllBooks()
        assertEquals(1, books.size)
        val upgraded = books.single()
        assertEquals(Uri.fromFile(txtFile).toString(), upgraded.uri)
        assertTrue(upgraded.isAvailable)
        assertEquals(ReadingStatus.READING_NOW, upgraded.readingStatus)
        assertTrue(upgraded.isFavorite)
    }

    @Test
    fun `migrating a real v3 schema backfills updatedAt and keeps annotations`() = runBlocking {
        val dbFile = File(tempFolder.newFolder(), "mig34.db")
        val callback = object : SupportSQLiteOpenHelper.Callback(3) {
            override fun onCreate(db: SupportSQLiteDatabase) {
                // Real v3 schema (v4 entities minus books.updatedAt), including every table and index
                // Room validates when it opens the migrated database.
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `books` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `uri` TEXT NOT NULL,
                        `treeUri` TEXT,
                        `fileHash` TEXT NOT NULL,
                        `displayName` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `author` TEXT,
                        `series` TEXT,
                        `seriesIndex` REAL,
                        `language` TEXT,
                        `format` TEXT NOT NULL,
                        `coverPath` TEXT,
                        `fileSizeBytes` INTEGER NOT NULL,
                        `lastModifiedMs` INTEGER NOT NULL,
                        `folderPath` TEXT,
                        `readingStatus` TEXT NOT NULL,
                        `isFavorite` INTEGER NOT NULL,
                        `isAvailable` INTEGER NOT NULL,
                        `isInTrash` INTEGER NOT NULL,
                        `addedAt` INTEGER NOT NULL,
                        `lastOpenedAt` INTEGER
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_books_fileHash` ON `books` (`fileHash`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_books_readingStatus` ON `books` (`readingStatus`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_books_folderPath` ON `books` (`folderPath`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `reading_progress` (`fileHash` TEXT NOT NULL, `locatorJson` TEXT NOT NULL, `totalProgression` REAL NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`fileHash`))"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `annotations` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `fileHash` TEXT NOT NULL, `kind` TEXT NOT NULL, `locatorJson` TEXT NOT NULL, `endLocatorJson` TEXT, `quotedText` TEXT, `noteText` TEXT, `colorKey` TEXT NOT NULL, `bookTitleSnapshot` TEXT NOT NULL, `isOrphaned` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_annotations_fileHash` ON `annotations` (`fileHash`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `collections` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `book_collection_cross_ref` (`collectionId` INTEGER NOT NULL, `fileHash` TEXT NOT NULL, PRIMARY KEY(`collectionId`, `fileHash`))"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_book_collection_cross_ref_fileHash` ON `book_collection_cross_ref` (`fileHash`)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `watched_folders` (`treeUri` TEXT NOT NULL, `displayName` TEXT NOT NULL, `lastScannedAt` INTEGER NOT NULL, `bookCount` INTEGER NOT NULL, PRIMARY KEY(`treeUri`))"
                )
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbFile.absolutePath)
                .callback(callback)
                .build()
        )
        try {
            val v3 = helper.writableDatabase
            v3.execSQL(
                """
                INSERT INTO `books` (`uri`, `treeUri`, `fileHash`, `displayName`, `title`, `format`,
                                    `fileSizeBytes`, `lastModifiedMs`, `folderPath`, `readingStatus`,
                                    `isFavorite`, `isAvailable`, `isInTrash`, `addedAt`, `lastOpenedAt`)
                VALUES ('content://tree/books/a.txt', 'content://tree/books', 'hash_a', 'a.txt', 'Book A', 'TXT',
                        100, 200, '/Books', 'READING_NOW', 1, 1, 0, 1000, 4500)
                """.trimIndent()
            )
            v3.execSQL(
                """
                INSERT INTO `books` (`uri`, `fileHash`, `displayName`, `title`, `format`,
                                    `fileSizeBytes`, `lastModifiedMs`, `readingStatus`,
                                    `isFavorite`, `isAvailable`, `isInTrash`, `addedAt`, `lastOpenedAt`)
                VALUES ('file:///b.txt', 'hash_b', 'b.txt', 'Book B', 'TXT',
                        200, 300, 'NONE', 0, 1, 0, 2000, NULL)
                """.trimIndent()
            )
            v3.execSQL(
                """
                INSERT INTO `annotations` (`fileHash`, `kind`, `locatorJson`, `colorKey`, `bookTitleSnapshot`,
                                          `isOrphaned`, `createdAt`, `updatedAt`)
                VALUES ('hash_a', 'NOTE', '{"fileHash":"hash_a","charOffset":7}', 'GREEN', 'Book A', 0, 10, 20)
                """.trimIndent()
            )
        } finally {
            helper.close()
        }

        val migratedDb = Room.databaseBuilder(context, BookEraDatabase::class.java, dbFile.absolutePath)
            .addMigrations(
                BookEraDatabase.MIGRATION_3_4,
                BookEraDatabase.MIGRATION_4_5,
                BookEraDatabase.MIGRATION_5_6,
                BookEraDatabase.MIGRATION_6_7
            )
            .allowMainThreadQueries()
            .build()
        try {
            val books = migratedDb.bookDao().getAllBooks()
            assertEquals(2, books.size)
            val migratedWithLastOpened = books.single { it.fileHash == "hash_a" }
            assertEquals("Book A", migratedWithLastOpened.title)
            assertEquals("content://tree/books", migratedWithLastOpened.treeUri)
            assertEquals("content://tree/books/a.txt", migratedWithLastOpened.uri)
            assertEquals("/Books", migratedWithLastOpened.folderPath)
            assertEquals(4500L, migratedWithLastOpened.updatedAt)

            val migratedWithoutLastOpened = books.single { it.fileHash == "hash_b" }
            assertEquals(2000L, migratedWithoutLastOpened.updatedAt)

            val annotation = migratedDb.annotationDao().getAll().single()
            assertEquals(7, annotation.locatorJson.charOffset)
            assertEquals(null, annotation.rects)
        } finally {
            migratedDb.close()
        }
    }

    @Test
    fun `import rejects more than 50 fonts before changing the database`() = runTest {
        val ioDispatcher = UnconfinedTestDispatcher(testScheduler)
        val db = newDb()
        val settings = newSettings("font_count_prefs")
        val manager = BackupManager(
            appContext = context,
            database = db,
            settingsRepository = settings,
            customFontImporter = CustomFontImporter(context),
            ioDispatcher = ioDispatcher,
            validateImportedTypefaceWithSystem = false
        )
        val fontRecords = (0 until 51).map { index ->
            BackupImportedFontRecord(
                id = "font_$index",
                displayName = "Font $index",
                fileName = "font_$index.ttf",
                archivePath = "fonts/font_$index.ttf"
            )
        }
        val entries = linkedMapOf<String, ByteArray>()
        entries[BackupSchema.ENTRY_BACKUP_JSON] = json.encodeToString(
            BookEraBackupArchive(
                schemaVersion = BackupSchema.CURRENT_SCHEMA_VERSION,
                appVersionName = "1.0",
                exportedAt = 1000L,
                exportDate = "2026-12-20",
                books = listOf(BackupBookRecord(fileHash = "hash_many_fonts", title = "Many Fonts"))
            )
        ).toByteArray(Charsets.UTF_8)
        entries[BackupSchema.ENTRY_SETTINGS_JSON] = json.encodeToString(
            BackupSettingsRecord(importedFonts = fontRecords)
        ).toByteArray(Charsets.UTF_8)
        fontRecords.forEach { record ->
            entries[record.archivePath] = fontBytes(0x10)
        }
        val zip = File(tempFolder.newFolder(), "many_fonts.zip").also { writeBackupZip(it, entries) }

        val result = manager.importFromUri(Uri.fromFile(zip))

        val error = result.exceptionOrNull()
        assertTrue(
            "Expected InvalidBackupArchiveException but got $error",
            error is InvalidBackupArchiveException
        )
        assertTrue(error!!.message.orEmpty().contains("font", ignoreCase = true))
        assertEquals(0, db.bookDao().getAllBooks().size)
        assertTrue(settings.settings.first().importedFonts.isEmpty())
    }

    @Test
    fun `import rejects fonts over the total size cap while reading`() = runTest {
        val ioDispatcher = UnconfinedTestDispatcher(testScheduler)
        val db = newDb()
        val settings = newSettings("font_total_prefs")
        val manager = BackupManager(
            appContext = context,
            database = db,
            settingsRepository = settings,
            customFontImporter = CustomFontImporter(context),
            ioDispatcher = ioDispatcher,
            validateImportedTypefaceWithSystem = false,
            maxBackupFontTotalBytes = 250L
        )
        val fontRecords = (0 until 3).map { index ->
            BackupImportedFontRecord(
                id = "big_font_$index",
                displayName = "Big Font $index",
                fileName = "big_font_$index.ttf",
                archivePath = "fonts/big_font_$index.ttf"
            )
        }
        val entries = linkedMapOf<String, ByteArray>()
        entries[BackupSchema.ENTRY_BACKUP_JSON] = json.encodeToString(
            BookEraBackupArchive(
                schemaVersion = BackupSchema.CURRENT_SCHEMA_VERSION,
                appVersionName = "1.0",
                exportedAt = 1000L,
                exportDate = "2026-12-20",
                books = listOf(BackupBookRecord(fileHash = "hash_big_fonts", title = "Big Fonts"))
            )
        ).toByteArray(Charsets.UTF_8)
        entries[BackupSchema.ENTRY_SETTINGS_JSON] = json.encodeToString(
            BackupSettingsRecord(importedFonts = fontRecords)
        ).toByteArray(Charsets.UTF_8)
        fontRecords.forEach { record ->
            entries[record.archivePath] = ByteArray(100) { 0x41 }
        }
        val zip = File(tempFolder.newFolder(), "big_fonts.zip").also { writeBackupZip(it, entries) }

        val result = manager.importFromUri(Uri.fromFile(zip))

        val error = result.exceptionOrNull()
        assertTrue(
            "Expected InvalidBackupArchiveException but got $error",
            error is InvalidBackupArchiveException
        )
        assertTrue(error!!.message.orEmpty().contains("total", ignoreCase = true))
        assertEquals(0, db.bookDao().getAllBooks().size)
        assertTrue(settings.settings.first().importedFonts.isEmpty())
    }

    @Test
    fun `import keeps an existing font when the archive reuses its id`() = runTest {
        val ioDispatcher = UnconfinedTestDispatcher(testScheduler)
        val sourceDb = newDb()
        val sourceSettings = newSettings("collision_source_prefs")
        val sourceFontsDir = tempFolder.newFolder("collision_source_fonts")
        val sourceBytes = fontBytes(0x21)
        val sourceFontFile = File(sourceFontsDir, "shared_font.ttf").apply { writeBytes(sourceBytes) }
        sourceSettings.addImportedFont(
            ImportedFont(
                id = "shared_font",
                displayName = "Shared Font",
                fileName = "shared_font.ttf",
                filePath = sourceFontFile.absolutePath
            ),
            selectImmediately = true
        )
        val backupZip = File(tempFolder.newFolder(), "collision_backup.zip")
        BackupManager(
            appContext = context,
            database = sourceDb,
            settingsRepository = sourceSettings,
            customFontImporter = CustomFontImporter(context, fontsDir = sourceFontsDir),
            ioDispatcher = ioDispatcher,
            validateImportedTypefaceWithSystem = false
        ).exportToUri(Uri.fromFile(backupZip)).getOrThrow()

        val targetDb = newDb()
        val targetSettings = newSettings("collision_target_prefs")
        val targetFontsDir = tempFolder.newFolder("collision_target_fonts")
        val oldBytes = fontBytes(0x55)
        val oldFontFile = File(targetFontsDir, "shared_font.ttf").apply { writeBytes(oldBytes) }
        val targetManager = BackupManager(
            appContext = context,
            database = targetDb,
            settingsRepository = targetSettings,
            customFontImporter = CustomFontImporter(context, fontsDir = targetFontsDir),
            ioDispatcher = ioDispatcher,
            validateImportedTypefaceWithSystem = false
        )

        val result = targetManager.importFromUri(Uri.fromFile(backupZip)).getOrThrow()

        assertFalse(result.partial)
        assertEquals(1, result.fontsRestored)
        assertArrayEquals(oldBytes, oldFontFile.readBytes())
        val targetFiles = targetFontsDir.listFiles().orEmpty()
        assertEquals(2, targetFiles.size)
        val newFontFile = targetFiles.single { it.absolutePath != oldFontFile.absolutePath }
        assertArrayEquals(sourceBytes, newFontFile.readBytes())
        val applied = targetSettings.settings.first()
        val restoredFont = applied.importedFonts.single()
        assertTrue(restoredFont.id != "shared_font")
        assertEquals(newFontFile.absolutePath, restoredFont.filePath)
        assertEquals(restoredFont.id, applied.activeCustomFontId)
    }

    @Test
    fun `settings failure after the database commit reports a partial import and keeps rows`() = runTest {
        val ioDispatcher = UnconfinedTestDispatcher(testScheduler)
        val db = newDb()
        val failingSettings = newFailingSettings("partial_settings_prefs")
        val manager = BackupManager(
            appContext = context,
            database = db,
            settingsRepository = failingSettings,
            customFontImporter = CustomFontImporter(context),
            ioDispatcher = ioDispatcher,
            validateImportedTypefaceWithSystem = false
        )
        val entries = linkedMapOf<String, ByteArray>(
            BackupSchema.ENTRY_BACKUP_JSON to json.encodeToString(
                BookEraBackupArchive(
                    schemaVersion = BackupSchema.CURRENT_SCHEMA_VERSION,
                    appVersionName = "1.0",
                    exportedAt = 1000L,
                    exportDate = "2026-12-20",
                    books = listOf(BackupBookRecord(fileHash = "hash_partial", title = "Partial Book"))
                )
            ).toByteArray(Charsets.UTF_8),
            BackupSchema.ENTRY_SETTINGS_JSON to json.encodeToString(
                BackupSettingsRecord(shellThemePreset = ShellThemePreset.SLATE_DARK.storageKey)
            ).toByteArray(Charsets.UTF_8)
        )
        val zip = File(tempFolder.newFolder(), "partial_settings.zip").also { writeBackupZip(it, entries) }

        val result = manager.importFromUri(Uri.fromFile(zip)).getOrThrow()

        assertTrue(result.partial)
        assertEquals(listOf("settings"), result.failedParts)
        assertFalse(result.settingsApplied)
        assertEquals(1, result.booksUpdated)
        val rows = db.bookDao().getAllBooks()
        assertEquals(1, rows.size)
        assertEquals("Partial Book", rows.single().title)
    }

    @Test
    fun `font restore failure is reported as partial while settings still apply`() = runTest {
        val ioDispatcher = UnconfinedTestDispatcher(testScheduler)
        val db = newDb()
        val settings = newSettings("partial_fonts_prefs")
        val fontsDir = tempFolder.newFolder("partial_fonts_dir")
        val manager = BackupManager(
            appContext = context,
            database = db,
            settingsRepository = settings,
            customFontImporter = CustomFontImporter(context, fontsDir = fontsDir),
            ioDispatcher = ioDispatcher,
            validateImportedTypefaceWithSystem = false
        )
        val entries = linkedMapOf<String, ByteArray>(
            BackupSchema.ENTRY_BACKUP_JSON to json.encodeToString(
                BookEraBackupArchive(
                    schemaVersion = BackupSchema.CURRENT_SCHEMA_VERSION,
                    appVersionName = "1.0",
                    exportedAt = 1000L,
                    exportDate = "2026-12-20",
                    books = listOf(BackupBookRecord(fileHash = "hash_bad_font", title = "Bad Font"))
                )
            ).toByteArray(Charsets.UTF_8),
            BackupSchema.ENTRY_SETTINGS_JSON to json.encodeToString(
                BackupSettingsRecord(shellThemePreset = ShellThemePreset.SLATE_DARK.storageKey)
            ).toByteArray(Charsets.UTF_8),
            "fonts/bad_font.ttf" to "not a font".toByteArray(Charsets.UTF_8)
        )
        val zip = File(tempFolder.newFolder(), "partial_fonts.zip").also { writeBackupZip(it, entries) }

        val result = manager.importFromUri(Uri.fromFile(zip)).getOrThrow()

        assertTrue(result.partial)
        assertEquals(listOf("fonts"), result.failedParts)
        assertTrue(result.settingsApplied)
        assertEquals(1, result.booksUpdated)
        assertEquals(1, db.bookDao().getAllBooks().size)
        assertTrue(fontsDir.listFiles().orEmpty().isEmpty())
        val applied = settings.settings.first()
        assertEquals(ShellThemePreset.SLATE_DARK, applied.shellThemePreset)
        assertTrue(applied.importedFonts.isEmpty())
    }

    private fun newFailingSettings(name: String): SettingsRepository {
        val file = File(tempFolder.newFolder(), "$name.preferences_pb")
        val delegate = PreferenceDataStoreFactory.create(
            scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined),
            produceFile = { file }
        )
        return SettingsRepository(FailingSettingsDataStore(delegate))
    }

    private fun writeBackupZip(file: File, entries: Map<String, ByteArray>) {
        ZipOutputStream(file.outputStream()).use { zip ->
            entries.forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
    }

    private fun fontBytes(seed: Int): ByteArray =
        byteArrayOf(0x00, 0x01, 0x00, 0x00, 0x00, 0x0A) + ByteArray(64) { seed.toByte() }

    private class FailingSettingsDataStore(
        private val delegate: DataStore<Preferences>
    ) : DataStore<Preferences> {
        override val data: Flow<Preferences> = delegate.data

        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences {
            throw IOException("simulated settings write failure")
        }
    }
}
