package app.bookera.data.scan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.bookera.core.contracts.BookFormat
import app.bookera.core.contracts.BookMetadata
import app.bookera.core.contracts.BookSource
import app.bookera.core.contracts.DocumentEngine
import app.bookera.core.contracts.OpenedDocument
import app.bookera.data.cache.CoverCacheManager
import app.bookera.data.debug.SampleDocumentGenerator
import app.bookera.data.diagnostics.RingBufferLogger
import app.bookera.data.diagnostics.ScanStatsTracker
import app.bookera.data.local.BookEraDatabase
import app.bookera.data.repository.DefaultEngineRegistry
import app.bookera.data.repository.SettingsRepository
import app.bookera.domain.model.ReadingStatus
import app.bookera.domain.model.StorageAccessTier
import app.bookera.engines.comic.CbzDocumentEngine
import app.bookera.engines.docx.DocxDocumentEngine
import app.bookera.engines.epub.EpubDocumentEngine
import app.bookera.engines.fb2.Fb2DocumentEngine
import app.bookera.engines.pdf.PdfDocumentEngine
import app.bookera.engines.text.TxtDocumentEngine
import app.bookera.testsupport.CloseAppDataRule
import app.bookera.testsupport.TestRuleOrder
import app.bookera.testsupport.closeWhenIdle
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BackgroundMetadataExtractionTest {

    @get:Rule(order = TestRuleOrder.TEMP_FILES)
    val tempFolder = TemporaryFolder()

    @get:Rule(order = TestRuleOrder.CLOSE_APP_DATA)
    val closeAppDataRule = CloseAppDataRule { closeWhenIdle(listOf(database)) }

    private lateinit var context: Context
    private lateinit var database: BookEraDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        File(context.cacheDir, "covers").deleteRecursively()
        database = Room.inMemoryDatabaseBuilder(context, BookEraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        File(context.cacheDir, "covers").deleteRecursively()
    }

    @Test
    fun `cover cache manager scales oversized cover to max 600 px height WebP keyed by fileHash`() {
        val manager = CoverCacheManager(context)

        // 1. Oversized 800x1200 PNG should be scaled to 400x600 WebP
        val tallPng = pngBytes(800, 1200, Color.rgb(0, 105, 92))
        val cachedPath = manager.cacheCover("hash_tall_123", tallPng)
        assertNotNull(cachedPath)
        val cachedFile = File(cachedPath!!)
        assertTrue(cachedFile.isFile)
        assertEquals("hash_tall_123.webp", cachedFile.name)
        assertEquals(context.cacheDir.resolve("covers").absolutePath, cachedFile.parentFile?.absolutePath)
        assertEquals(Bitmap.CompressFormat.WEBP_LOSSY, manager.preferredWebpFormat())

        val decoded = BitmapFactory.decodeFile(cachedFile.absolutePath)
        assertNotNull(decoded)
        assertEquals(600, decoded.height)
        assertEquals(400, decoded.width)
        decoded.recycle()

        // 2. Smaller 240x320 cover should stay <= 600 px without upscaling
        val smallPng = pngBytes(240, 320, Color.rgb(244, 185, 66))
        val smallPath = manager.cacheCover("hash_small_456", smallPng)!!
        val decodedSmall = BitmapFactory.decodeFile(smallPath)
        assertNotNull(decodedSmall)
        assertEquals(320, decodedSmall.height)
        assertEquals(240, decodedSmall.width)
        decodedSmall.recycle()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `scan discovers books first, then background extractor updates metadata and cached covers incrementally`() = runTest {
        val root = tempFolder.newFolder("storage_root")
        val booksDir = File(root, "Books").apply { mkdirs() }
        File(booksDir, "raw_epub_name.epub").writeBytes(SampleDocumentGenerator.generateEpubBytes())
        File(booksDir, "raw_fb2_name.fb2").writeBytes(SampleDocumentGenerator.generateFb2Bytes())
        File(booksDir, "raw_cbz_name.cbz").writeBytes(SampleDocumentGenerator.generateCbzBytes())

        val dataStoreFile = File(tempFolder.newFolder(), "bg_meta_prefs.preferences_pb")
        val settingsRepo = SettingsRepository(
            PreferenceDataStoreFactory.create(scope = backgroundScope, produceFile = { dataStoreFile })
        )
        settingsRepo.setStorageAccessTier(StorageAccessTier.ALL_FILES)

        val epubGate = CompletableDeferred<Unit>()
        val realEpub = EpubDocumentEngine(context)
        val gatedEpubEngine = object : DocumentEngine {
            override val formats: Set<BookFormat> = setOf(BookFormat.EPUB)
            override suspend fun readMetadata(source: BookSource): BookMetadata {
                epubGate.await()
                return realEpub.readMetadata(source)
            }
            override suspend fun open(source: BookSource): OpenedDocument = realEpub.open(source)
        }

        val registry = DefaultEngineRegistry(
            listOf(
                gatedEpubEngine,
                Fb2DocumentEngine(context),
                DocxDocumentEngine(context),
                PdfDocumentEngine(context),
                CbzDocumentEngine(context),
                TxtDocumentEngine(context)
            )
        )

        val testDispatcher = StandardTestDispatcher(testScheduler)
        val coverCacheManager = CoverCacheManager(context)
        val logger = RingBufferLogger()
        val coordinator = LibraryScanCoordinator(
            appContext = context,
            bookDao = database.bookDao(),
            watchedFolderDao = database.watchedFolderDao(),
            settingsRepository = settingsRepo,
            engineRegistry = registry,
            logger = logger,
            scanStatsTracker = ScanStatsTracker(),
            localStorageRootProvider = { root },
            hasAllFilesAccessProvider = { true },
            ioDispatcher = testDispatcher,
            coverCacheManager = coverCacheManager
        )

        // 1. Scan finishes WITHOUT blocking on gated EPUB metadata
        val scanResult = coordinator.triggerManualScanAndAwait("test_async")
        assertNotNull(scanResult)
        assertEquals(3, scanResult!!.inserted)

        val immediatelyAfterScan = database.bookDao().getAllBooks()
        val epubBeforeMeta = immediatelyAfterScan.first { it.format == BookFormat.EPUB }
        assertEquals("raw_epub_name", epubBeforeMeta.title)
        assertNull(epubBeforeMeta.author)
        assertNull(epubBeforeMeta.coverPath)

        // User marks EPUB as favorite and READING_NOW before background metadata finishes
        database.bookDao().updateReadingStatus(epubBeforeMeta.id, ReadingStatus.READING_NOW)
        database.bookDao().setFavorite(epubBeforeMeta.id, true)

        // 2. Unblock background metadata extraction and await completion
        epubGate.complete(Unit)
        testScheduler.advanceUntilIdle()
        coordinator.awaitMetadataExtraction()

        val epubAfterMeta = database.bookDao().getById(epubBeforeMeta.id)!!
        assertEquals("BookEra EPUB 3 Sample", epubAfterMeta.title)
        assertEquals("BookEra Fixtures", epubAfterMeta.author)
        assertEquals("en", epubAfterMeta.language)
        assertNotNull(epubAfterMeta.coverPath)
        assertTrue(File(epubAfterMeta.coverPath!!).isFile)
        // User flags were NOT overwritten by metadata extraction
        assertEquals(ReadingStatus.READING_NOW, epubAfterMeta.readingStatus)
        assertTrue(epubAfterMeta.isFavorite)

        val fb2AfterMeta = database.bookDao().getAllBooks().first { it.format == BookFormat.FB2 }
        assertEquals("Bilingual FictionBook Sample", fb2AfterMeta.title)
        assertEquals("BookEra Fixtures", fb2AfterMeta.author)
        assertNotNull(fb2AfterMeta.coverPath)
        assertTrue(File(fb2AfterMeta.coverPath!!).isFile)

        val cbzAfterMeta = database.bookDao().getAllBooks().first { it.format == BookFormat.CBZ }
        assertNotNull(cbzAfterMeta.coverPath)
        assertTrue(File(cbzAfterMeta.coverPath!!).isFile)
    }

    private fun pngBytes(width: Int, height: Int, color: Int): ByteArray {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawColor(color)
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        bmp.recycle()
        return out.toByteArray()
    }
}
