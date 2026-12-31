package app.bookera.data.local

import android.content.Context
import androidx.paging.PagingSource
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.bookera.core.contracts.BookFormat
import app.bookera.core.contracts.Locator
import app.bookera.data.local.dao.AnnotationDao
import app.bookera.data.local.dao.BookDao
import app.bookera.data.local.dao.CollectionDao
import app.bookera.data.local.dao.ReadingProgressDao
import app.bookera.data.local.dao.WatchedFolderDao
import app.bookera.data.local.entity.AnnotationEntity
import app.bookera.data.local.entity.BookCollectionCrossRef
import app.bookera.data.local.entity.BookEntity
import app.bookera.data.local.entity.CollectionEntity
import app.bookera.data.local.entity.PageViewEntity
import app.bookera.data.local.entity.ReadingProgressEntity
import app.bookera.data.local.entity.WatchedFolderEntity
import app.bookera.domain.model.AnnotationColorKey
import app.bookera.domain.model.AnnotationKind
import app.bookera.domain.model.LibrarySortOption
import app.bookera.domain.model.ReadingStatus
import app.bookera.testsupport.CloseAppDataRule
import app.bookera.testsupport.TestRuleOrder
import app.bookera.testsupport.closeWhenIdle
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BookEraDaoTest {

    @get:Rule(order = TestRuleOrder.CLOSE_APP_DATA)
    val closeAppDataRule = CloseAppDataRule { closeWhenIdle(listOf(database)) }

    private lateinit var database: BookEraDatabase
    private lateinit var bookDao: BookDao
    private lateinit var progressDao: ReadingProgressDao
    private lateinit var annotationDao: AnnotationDao
    private lateinit var collectionDao: CollectionDao
    private lateinit var watchedFolderDao: WatchedFolderDao

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, BookEraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        bookDao = database.bookDao()
        progressDao = database.readingProgressDao()
        annotationDao = database.annotationDao()
        collectionDao = database.collectionDao()
        watchedFolderDao = database.watchedFolderDao()
    }

    @Test
    fun `deleting a book keeps its progress, annotations, and collection links`() = runTest {
        val hash = "sha256-book-1"
        val bookId = bookDao.insert(
            sampleBook(
                fileHash = hash,
                title = "Muqaddimah",
                author = "Ibn Khaldun",
                format = BookFormat.EPUB
            )
        )

        val locator = Locator(
            fileHash = hash,
            href = "chapter_03.xhtml",
            charOffset = 420,
            progression = 0.35,
            totalProgression = 0.42,
            textBefore = "مقدمة في ",
            highlight = "عمران العالم",
            textAfter = " وما يعرض فيه"
        )
        val endLocator = Locator(
            fileHash = hash,
            href = "chapter_03.xhtml",
            charOffset = 432,
            progression = 0.37,
            totalProgression = 0.43
        )

        progressDao.upsert(
            ReadingProgressEntity(
                fileHash = hash,
                locatorJson = locator,
                totalProgression = 0.42,
                updatedAt = 1_700_000_000L
            )
        )

        annotationDao.insert(
            AnnotationEntity(
                fileHash = hash,
                kind = AnnotationKind.HIGHLIGHT,
                locatorJson = locator,
                endLocatorJson = endLocator,
                quotedText = "عمران العالم",
                noteText = "Core thesis",
                colorKey = AnnotationColorKey.YELLOW,
                bookTitleSnapshot = "Muqaddimah",
                createdAt = 1_700_000_100L,
                updatedAt = 1_700_000_100L
            )
        )

        val pageView = PageViewEntity(
            fileHash = hash,
            marginLeft = 0.1f,
            marginTop = 0.05f,
            marginRight = 0.12f,
            marginBottom = 0f,
            splitSpreads = true,
            updatedAt = 1_700_000_200L
        )
        database.pageViewDao().upsert(pageView)

        val collectionId = collectionDao.insert(
            CollectionEntity(name = "History", createdAt = 1_700_000_000L)
        )
        collectionDao.addBookToCollection(BookCollectionCrossRef(collectionId, hash))

        // Delete book row by id
        bookDao.deleteById(bookId)
        assertTrue(bookDao.getByFileHash(hash).isEmpty())

        // Progress, annotations, and collection links must survive
        val savedProgress = progressDao.getByFileHash(hash)
        assertNotNull(savedProgress)
        assertEquals(0.42, savedProgress!!.totalProgression, 0.0001)
        assertEquals(locator, savedProgress.locatorJson)

        val savedAnnotations = annotationDao.observeByFileHash(hash).first()
        assertEquals(1, savedAnnotations.size)
        assertEquals(endLocator, savedAnnotations.first().endLocatorJson)
        assertEquals("عمران العالم", savedAnnotations.first().quotedText)

        val savedCollectionIds = collectionDao.getCollectionIdsForBook(hash)
        assertEquals(listOf(collectionId), savedCollectionIds)

        // Crop and split belong to the file, so they also survive the book leaving the library.
        assertEquals(pageView, database.pageViewDao().getByFileHash(hash))

        // Re-adding the book later automatically reattaches to its surviving progress
        bookDao.insert(
            sampleBook(
                fileHash = hash,
                title = "Muqaddimah (Re-added)",
                author = "Ibn Khaldun",
                format = BookFormat.EPUB
            )
        )
        val reloaded = loadLibraryPage()
        assertEquals(1, reloaded.size)
        assertEquals(0.42, reloaded.first().totalProgression ?: 0.0, 0.0001)
    }

    @Test
    fun `library paging supports all filters and sort orders`() = runTest {
        val b1Id = bookDao.insert(
            sampleBook(
                uri = "content://books/1",
                fileHash = "h1",
                title = "Alpha Design",
                author = "Zara",
                series = "Craft",
                format = BookFormat.EPUB,
                folderPath = "/Books/Design",
                fileSizeBytes = 500L,
                readingStatus = ReadingStatus.READING_NOW,
                isFavorite = true,
                isInTrash = false,
                addedAt = 100L,
                lastOpenedAt = 900L
            )
        )
        bookDao.insert(
            sampleBook(
                uri = "content://books/2",
                fileHash = "h2",
                title = "Beta Systems",
                author = "Adam",
                series = "Craft",
                format = BookFormat.PDF,
                folderPath = "/Books/Systems",
                fileSizeBytes = 2_000L,
                readingStatus = ReadingStatus.TO_READ,
                isFavorite = false,
                isInTrash = false,
                addedAt = 300L,
                lastOpenedAt = 500L
            )
        )
        bookDao.insert(
            sampleBook(
                uri = "content://books/3",
                fileHash = "h3",
                title = "Gamma Archive",
                author = "Mina",
                format = BookFormat.FB2,
                folderPath = "/Books/Systems",
                fileSizeBytes = 1_200L,
                readingStatus = ReadingStatus.HAVE_READ,
                isFavorite = false,
                isInTrash = true,
                addedAt = 200L,
                lastOpenedAt = null
            )
        )

        progressDao.upsert(
            ReadingProgressEntity("h1", Locator("h1", page = 1), 0.25, 1000L)
        )
        progressDao.upsert(
            ReadingProgressEntity("h2", Locator("h2", page = 5), 0.80, 1000L)
        )

        val colId = collectionDao.insert(CollectionEntity(name = "Study", createdAt = 100L))
        collectionDao.addBookToCollection(BookCollectionCrossRef(colId, "h2"))

        // Default non-trash
        assertEquals(2, loadLibraryPage().size)
        // Trash filter
        assertEquals(listOf("Gamma Archive"), loadLibraryPage(inTrash = true).map { it.book.title })
        // Status filter
        assertEquals(listOf("Alpha Design"), loadLibraryPage(status = ReadingStatus.READING_NOW).map { it.book.title })
        // Favorite filter
        assertEquals(listOf("Alpha Design"), loadLibraryPage(onlyFavorites = true).map { it.book.title })
        // Format filter
        assertEquals(listOf("Beta Systems"), loadLibraryPage(format = BookFormat.PDF).map { it.book.title })
        // Folder filter
        assertEquals(listOf("Beta Systems"), loadLibraryPage(folderPath = "/Books/Systems").map { it.book.title })
        // Collection filter & rename
        assertEquals(listOf("Beta Systems"), loadLibraryPage(collectionId = colId).map { it.book.title })
        collectionDao.rename(colId, "Renamed Study")
        assertEquals("Renamed Study", collectionDao.observeAll().first().first { it.id == colId }.name)
        // Author filter
        assertEquals(listOf("Alpha Design"), loadLibraryPage(author = "Zara").map { it.book.title })
        // Series filter
        assertEquals(2, loadLibraryPage(series = "Craft").size)
        // Duplicates filter
        bookDao.insert(
            sampleBook(
                uri = "content://books/1_dup",
                fileHash = "h1",
                title = "Alpha Design Copy",
                author = "Zara",
                format = BookFormat.EPUB,
                fileSizeBytes = 100L,
                addedAt = 50L,
                isInTrash = false
            )
        )
        assertEquals(
            setOf("Alpha Design", "Alpha Design Copy"),
            loadLibraryPage(onlyDuplicates = true).map { it.book.title }.toSet()
        )
        // Search query
        assertEquals(listOf("Beta Systems"), loadLibraryPage(searchQuery = "Beta Systems.pdf").map { it.book.title })

        // Sort checks
        assertEquals(
            listOf("Alpha Design", "Beta Systems", "Alpha Design Copy"),
            loadLibraryPage(sortBy = LibrarySortOption.LAST_OPENED, ascending = false).map { it.book.title }
        )
        assertEquals(
            listOf("Beta Systems", "Alpha Design", "Alpha Design Copy"),
            loadLibraryPage(sortBy = LibrarySortOption.AUTHOR, ascending = true).map { it.book.title }
        )
        assertEquals(
            listOf("Beta Systems", "Alpha Design", "Alpha Design Copy"),
            loadLibraryPage(sortBy = LibrarySortOption.SIZE, ascending = false).map { it.book.title }
        )
        assertEquals(
            listOf("Beta Systems", "Alpha Design", "Alpha Design Copy"),
            loadLibraryPage(sortBy = LibrarySortOption.PROGRESS, ascending = false).map { it.book.title }
        )
        assertEquals(
            listOf("Beta Systems", "Alpha Design", "Alpha Design Copy"),
            loadLibraryPage(sortBy = LibrarySortOption.ADDED, ascending = false).map { it.book.title }
        )
        assertEquals(
            listOf("Alpha Design", "Alpha Design Copy", "Beta Systems"),
            loadLibraryPage(sortBy = LibrarySortOption.TITLE, ascending = true).map { it.book.title }
        )
        assertTrue(b1Id > 0L)
    }

    @Test
    fun `annotations paging filters by book, color, and kind`() = runTest {
        annotationDao.insert(
            AnnotationEntity(
                fileHash = "b1",
                kind = AnnotationKind.HIGHLIGHT,
                locatorJson = Locator("b1", page = 0),
                quotedText = "First",
                colorKey = AnnotationColorKey.YELLOW,
                bookTitleSnapshot = "Book 1",
                createdAt = 100L,
                updatedAt = 100L
            )
        )
        annotationDao.insert(
            AnnotationEntity(
                fileHash = "b1",
                kind = AnnotationKind.NOTE,
                locatorJson = Locator("b1", page = 2),
                noteText = "Note 1",
                colorKey = AnnotationColorKey.GREEN,
                bookTitleSnapshot = "Book 1",
                createdAt = 200L,
                updatedAt = 200L
            )
        )
        annotationDao.insert(
            AnnotationEntity(
                fileHash = "b2",
                kind = AnnotationKind.BOOKMARK,
                locatorJson = Locator("b2", page = 4),
                colorKey = AnnotationColorKey.BLUE,
                bookTitleSnapshot = "Book 2",
                createdAt = 300L,
                updatedAt = 300L
            )
        )

        assertEquals(2, loadAnnotationsPage(fileHash = "b1").size)
        assertEquals(1, loadAnnotationsPage(colorKey = AnnotationColorKey.GREEN).size)
        assertEquals(1, loadAnnotationsPage(kind = AnnotationKind.BOOKMARK).size)
        assertEquals(3, loadAnnotationsPage().size)
    }

    @Test
    fun `facet flows and duplicates flow return accurate counts`() = runTest {
        bookDao.insert(
            sampleBook(uri = "u1", fileHash = "dup", title = "Book A", author = "Author 1", series = "Series X", format = BookFormat.EPUB, folderPath = "/F1")
        )
        bookDao.insert(
            sampleBook(uri = "u2", fileHash = "dup", title = "Book A Copy", author = "Author 1", series = "Series X", format = BookFormat.EPUB, folderPath = "/F2")
        )
        bookDao.insert(
            sampleBook(uri = "u3", fileHash = "unique", title = "Book B", author = "Author 2", series = null, format = BookFormat.PDF, folderPath = "/F1")
        )

        val authors = bookDao.observeAuthorsWithCounts().first()
        assertEquals(2, authors.size)
        assertEquals("Author 1", authors[0].name)
        assertEquals(2, authors[0].count)

        val series = bookDao.observeSeriesWithCounts().first()
        assertEquals(1, series.size)
        assertEquals("Series X", series[0].name)
        assertEquals(2, series[0].count)

        val formats = bookDao.observeFormatsWithCounts().first()
        assertEquals(2, formats.size)
        assertEquals(BookFormat.EPUB, formats[0].format)
        assertEquals(2, formats[0].count)

        val folders = bookDao.observeFoldersWithCounts().first()
        assertEquals(2, folders.size)
        assertEquals("/F1", folders[0].folderPath)
        assertEquals(2, folders[0].count)

        val duplicates = bookDao.observeDuplicates().first()
        assertEquals(1, duplicates.size)
        assertEquals("dup", duplicates[0].fileHash)
        assertEquals(2, duplicates[0].count)
    }

    @Test
    fun `watched folders can be inserted, observed, and deleted`() = runTest {
        val folder = WatchedFolderEntity(
            treeUri = "content://tree/books",
            displayName = "Books",
            lastScannedAt = 12345L,
            bookCount = 7
        )
        watchedFolderDao.upsert(folder)
        assertEquals(listOf(folder), watchedFolderDao.observeAll().first())
        assertEquals(folder, watchedFolderDao.getByTreeUri("content://tree/books"))

        watchedFolderDao.deleteByTreeUri("content://tree/books")
        assertNull(watchedFolderDao.getByTreeUri("content://tree/books"))
    }

    @Test
    fun `migrating from v1 schema to v2 succeeds and preserves existing books`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = context.getDatabasePath("migration_test_bookera.db")
        dbFile.parentFile?.mkdirs()
        dbFile.delete()

        val sqlite = android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `books` (`fileHash` TEXT NOT NULL, `uri` TEXT NOT NULL, `displayName` TEXT NOT NULL, `title` TEXT NOT NULL, `author` TEXT, `series` TEXT, `seriesIndex` REAL, `language` TEXT, `format` TEXT NOT NULL, `coverCachePath` TEXT, `lastLocatorJson` TEXT, `totalProgression` REAL NOT NULL, `addedAtEpochMs` INTEGER NOT NULL, `lastOpenedEpochMs` INTEGER, PRIMARY KEY(`fileHash`))"
        )
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY, identity_hash TEXT)"
        )
        sqlite.execSQL(
            "INSERT OR REPLACE INTO room_master_table (id, identity_hash) VALUES (42, 'dff60f26bd283b8a692c34cb27f6a3ef')"
        )
        sqlite.execSQL(
            "INSERT INTO `books` (`fileHash`, `uri`, `displayName`, `title`, `author`, `series`, `seriesIndex`, `language`, `format`, `coverCachePath`, `lastLocatorJson`, `totalProgression`, `addedAtEpochMs`, `lastOpenedEpochMs`) VALUES ('v1-hash', 'content://v1/book.epub', 'book.epub', 'Legacy Book', 'Author', NULL, NULL, 'en', 'EPUB', NULL, NULL, 0.0, 123456, NULL)"
        )
        sqlite.execSQL("PRAGMA user_version = 1")
        sqlite.close()

        val migratedDb = Room.databaseBuilder(context, BookEraDatabase::class.java, dbFile.name)
            .addMigrations(
                BookEraDatabase.MIGRATION_1_2,
                BookEraDatabase.MIGRATION_2_3,
                BookEraDatabase.MIGRATION_3_4,
                BookEraDatabase.MIGRATION_4_5,
                BookEraDatabase.MIGRATION_5_6,
                BookEraDatabase.MIGRATION_6_7
            )
            .allowMainThreadQueries()
            .build()

        val migratedRows = migratedDb.bookDao().getByFileHash("v1-hash")
        assertEquals(1, migratedRows.size)
        assertEquals("Legacy Book", migratedRows.first().title)
        assertEquals(BookFormat.EPUB, migratedRows.first().format)

        val annId = migratedDb.annotationDao().insert(
            AnnotationEntity(
                fileHash = "v1-hash",
                kind = AnnotationKind.HIGHLIGHT,
                locatorJson = Locator("v1-hash", href = "ch1.xhtml", charOffset = 10, highlight = "word"),
                quotedText = "word",
                colorKey = AnnotationColorKey.YELLOW,
                bookTitleSnapshot = "Legacy Book",
                createdAt = 100L,
                updatedAt = 100L
            )
        )
        assertEquals(false, migratedDb.annotationDao().getById(annId)?.isOrphaned)

        val pageView = PageViewEntity("v1-hash", 0.1f, 0.05f, 0.1f, 0f, splitSpreads = true, updatedAt = 200L)
        migratedDb.pageViewDao().upsert(pageView)
        assertEquals(pageView, migratedDb.pageViewDao().getByFileHash("v1-hash"))

        migratedDb.close()
        dbFile.delete()
    }

    private suspend fun loadLibraryPage(
        status: ReadingStatus? = null,
        onlyFavorites: Boolean = false,
        format: BookFormat? = null,
        folderPath: String? = null,
        collectionId: Long? = null,
        inTrash: Boolean = false,
        searchQuery: String = "",
        sortBy: LibrarySortOption = LibrarySortOption.LAST_OPENED,
        ascending: Boolean = false,
        author: String? = null,
        series: String? = null,
        onlyDuplicates: Boolean = false
    ) = (
        bookDao.pagingLibrary(
            status = status,
            onlyFavorites = onlyFavorites,
            format = format,
            folderPath = folderPath,
            collectionId = collectionId,
            inTrash = inTrash,
            searchQuery = searchQuery,
            sortBy = sortBy.name,
            ascending = ascending,
            author = author,
            series = series,
            onlyDuplicates = onlyDuplicates
        ).load(
            PagingSource.LoadParams.Refresh(
                key = null,
                loadSize = 50,
                placeholdersEnabled = false
            )
        ) as PagingSource.LoadResult.Page
        ).data

    private suspend fun loadAnnotationsPage(
        fileHash: String? = null,
        colorKey: AnnotationColorKey? = null,
        kind: AnnotationKind? = null
    ) = (
        annotationDao.pagingAnnotations(
            fileHash = fileHash,
            colorKey = colorKey,
            kind = kind
        ).load(
            PagingSource.LoadParams.Refresh(
                key = null,
                loadSize = 50,
                placeholdersEnabled = false
            )
        ) as PagingSource.LoadResult.Page
        ).data

    private fun sampleBook(
        fileHash: String,
        title: String,
        uri: String = "content://books/$fileHash",
        author: String? = null,
        series: String? = null,
        format: BookFormat = BookFormat.EPUB,
        folderPath: String? = "/Books",
        fileSizeBytes: Long = 1024L,
        readingStatus: ReadingStatus = ReadingStatus.NONE,
        isFavorite: Boolean = false,
        isInTrash: Boolean = false,
        addedAt: Long = 1000L,
        lastOpenedAt: Long? = null
    ) = BookEntity(
        uri = uri,
        treeUri = "content://tree/root",
        fileHash = fileHash,
        displayName = "$title.${format.name.lowercase()}",
        title = title,
        author = author,
        series = series,
        seriesIndex = if (series != null) 1.0f else null,
        language = "en",
        format = format,
        coverPath = null,
        fileSizeBytes = fileSizeBytes,
        lastModifiedMs = 1000L,
        folderPath = folderPath,
        readingStatus = readingStatus,
        isFavorite = isFavorite,
        isAvailable = true,
        isInTrash = isInTrash,
        addedAt = addedAt,
        lastOpenedAt = lastOpenedAt
    )
}
