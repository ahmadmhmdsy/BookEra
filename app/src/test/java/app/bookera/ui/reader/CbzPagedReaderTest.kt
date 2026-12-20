package app.bookera.ui.reader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.bookera.core.contracts.BookFormat
import app.bookera.core.contracts.LayoutKind
import app.bookera.data.debug.SampleDocumentGenerator
import app.bookera.data.local.BookEraDatabase
import app.bookera.data.repository.AnnotationRepository
import app.bookera.data.repository.DefaultEngineRegistry
import app.bookera.data.repository.LibraryRepository
import app.bookera.data.repository.SettingsRepository
import app.bookera.domain.model.LibraryBook
import app.bookera.domain.model.PageTurnDirection
import app.bookera.engines.comic.CbzDocumentEngine
import app.bookera.reader.reflow.ReflowPaginator
import app.bookera.ui.screens.reader.ReaderContentState
import app.bookera.ui.screens.reader.ReaderScreen
import app.bookera.ui.screens.reader.ReaderViewModel
import app.bookera.ui.screens.reader.TapZone
import app.bookera.ui.theme.BookEraTheme
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class CbzPagedReaderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @get:Rule
    val composeRule = createComposeRule()

    private val testDispatcher = StandardTestDispatcher()
    private val viewModelStore = ViewModelStore()
    private lateinit var context: Context
    private lateinit var database: BookEraDatabase
    private lateinit var libraryRepository: LibraryRepository
    private lateinit var annotationRepository: AnnotationRepository
    private lateinit var settingsRepository: SettingsRepository

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, BookEraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        libraryRepository = LibraryRepository(
            bookDao = database.bookDao(),
            readingProgressDao = database.readingProgressDao(),
            collectionDao = database.collectionDao(),
            watchedFolderDao = database.watchedFolderDao()
        )
        annotationRepository = AnnotationRepository(database.annotationDao())
        val prefsFile = File(tempFolder.newFolder(), "cbz_reader_test.preferences_pb")
        settingsRepository = SettingsRepository(
            PreferenceDataStoreFactory.create(produceFile = { prefsFile })
        )
    }

    @After
    fun tearDown() {
        viewModelStore.clear()
        testDispatcher.scheduler.advanceUntilIdle()
        Thread.sleep(100)
        database.close()
        Dispatchers.resetMain()
    }

    private suspend fun seedCbzBook(
        name: String,
        bytes: ByteArray = SampleDocumentGenerator.generateCbzBytes()
    ): LibraryBook {
        val file = File(tempFolder.newFolder(), name).apply { writeBytes(bytes) }
        val book = LibraryBook(
            uri = file.toURI().toString(),
            fileHash = "hash_$name",
            displayName = name,
            title = name.substringBeforeLast('.'),
            format = BookFormat.CBZ,
            fileSizeBytes = file.length()
        )
        libraryRepository.insertBook(book)
        return book
    }

    private fun createVm(
        key: String,
        fileHash: String,
        registry: DefaultEngineRegistry,
        debounceSaveDelayMs: Long = 1_000L
    ): ReaderViewModel {
        val factory = object : androidx.lifecycle.ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T {
                return ReaderViewModel(
                    fileHash = fileHash,
                    initialLocatorJson = null,
                    libraryRepository = libraryRepository,
                    engineRegistry = registry,
                    settingsRepository = settingsRepository,
                    annotationRepository = annotationRepository,
                    typefaceProvider = { Typeface.SERIF },
                    paginator = ReflowPaginator(),
                    debounceSaveDelayMs = debounceSaveDelayMs
                ) as T
            }
        }
        return androidx.lifecycle.ViewModelProvider(viewModelStore, factory)[key, ReaderViewModel::class.java]
    }

    private suspend fun awaitReady(
        vm: ReaderViewModel,
        predicate: (ReaderContentState.Ready) -> Boolean = { true }
    ): ReaderContentState.Ready {
        val deadline = System.currentTimeMillis() + 6_000L
        while (System.currentTimeMillis() < deadline) {
            testDispatcher.scheduler.advanceUntilIdle()
            val state = vm.uiState.value.contentState
            if (state is ReaderContentState.Ready && !state.isLoadingUnit && predicate(state)) {
                return state
            }
            Thread.sleep(15)
        }
        throw AssertionError("Timed out waiting for Ready; current=${vm.uiState.value.contentState}")
    }

    private suspend fun <T> awaitCondition(
        timeoutMs: Long = 6_000L,
        block: suspend () -> T?
    ): T {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            testDispatcher.scheduler.advanceUntilIdle()
            val value = block()
            if (value != null) return value
            Thread.sleep(15)
        }
        throw AssertionError("Timed out waiting for condition")
    }

    @Test
    fun `cbz reader caps decoded bitmaps at 3, saves and restores Locator page, and obeys manga RTL order`() = runTest(testDispatcher) {
        val book = seedCbzBook("comic_12.cbz")
        val registry = DefaultEngineRegistry(listOf(CbzDocumentEngine(context)))

        val vm = createVm("cbz_vm_1", book.fileHash, registry)
        vm.updateViewport(720, 1280, 2f, 2f)

        val initial = awaitReady(vm) { it.pageBitmap != null }
        assertEquals(LayoutKind.PAGED, initial.layoutKind)
        assertEquals(12, initial.totalUnits)
        assertFalse(initial.isRtlPageTurn)
        assertTrue(initial.pagedBitmaps.size <= ReaderViewModel.MAX_PAGED_DECODED_PAGES)

        // Navigate pages 0 -> 4 via paged page selection & verify 3-page memory cap holds
        for (target in 1..4) {
            vm.onPagedPageSelected(target)
            val ready = awaitReady(vm) {
                it.currentUnitIndex == target && it.pagedBitmaps.containsKey(target)
            }
            assertTrue(
                "Expected <= 3 decoded pages at page $target, was ${ready.pagedBitmaps.size}",
                ready.pagedBitmaps.size <= ReaderViewModel.MAX_PAGED_DECODED_PAGES
            )
        }

        // Wait debounce and verify saved Locator uses Locator.page == 4
        advanceTimeBy(1_100)
        val saved = awaitCondition {
            libraryRepository.getReadingProgress(book.fileHash)?.takeIf { it.locator.page == 4 }
        }
        assertEquals(4, saved.locator.page)

        // Reopen into a new ViewModel -> restores at page 4
        val reopened = createVm("cbz_vm_2", book.fileHash, registry)
        reopened.updateViewport(720, 1280, 2f, 2f)
        val restored = awaitReady(reopened) { it.currentUnitIndex == 4 && it.pageBitmap != null }
        assertEquals(4, restored.currentUnitIndex)
        assertEquals(0, restored.currentPageInUnit)

        // Enable RTL page order (manga) -> LEFT advances page, RIGHT goes back
        reopened.setPageTurnDirection(PageTurnDirection.RTL)
        val rtlReady = awaitReady(reopened) { it.isRtlPageTurn }
        assertTrue(rtlReady.isRtlPageTurn)

        reopened.onTapZone(TapZone.LEFT)
        val afterLeft = awaitReady(reopened) { it.currentUnitIndex == 5 }
        assertEquals(5, afterLeft.currentUnitIndex)

        reopened.onTapZone(TapZone.RIGHT)
        val afterRight = awaitReady(reopened) { it.currentUnitIndex == 4 }
        assertEquals(4, afterRight.currentUnitIndex)

        advanceTimeBy(1_100)
        viewModelStore.clear()
        advanceUntilIdle()
        Thread.sleep(100)
    }

    @Test
    fun `cbz UI renders paged viewer, thumbnail strip navigation, continuous vertical mode, and settings button`() = runTest(testDispatcher) {
        val tinyPng = createPngBytes(120, 180, Color.rgb(18, 90, 82))
        val comicInfo = """
            <ComicInfo><Title>Manga RTL</Title><Manga>YesAndRightToLeft</Manga></ComicInfo>
        """.trimIndent().toByteArray(Charsets.UTF_8)
        val mangaCbzBytes = ByteArrayOutputStream().use { baos ->
            ZipOutputStream(baos).use { zip ->
                zip.putNextEntry(ZipEntry("ComicInfo.xml"))
                zip.write(comicInfo)
                zip.closeEntry()
                for (i in 1..6) {
                    zip.putNextEntry(ZipEntry("$i.png"))
                    zip.write(tinyPng)
                    zip.closeEntry()
                }
            }
            baos.toByteArray()
        }

        val book = seedCbzBook("manga_rtl.cbz", mangaCbzBytes)
        val registry = DefaultEngineRegistry(listOf(CbzDocumentEngine(context)))
        val vm = createVm("cbz_ui_vm", book.fileHash, registry)
        vm.updateViewport(720, 1280, 2f, 2f)

        composeRule.setContent {
            BookEraTheme {
                ReaderScreen(
                    viewModel = vm,
                    onNavigateBack = {}
                )
            }
        }

        val ready = awaitReady(vm) { it.pageBitmap != null }
        assertTrue("ComicInfo <Manga>YesAndRightToLeft</Manga> should default to RTL", ready.isRtlPageTurn)

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reader_paged_viewer").assertIsDisplayed()
        composeRule.onNodeWithTag("reader_paged_horizontal_pager").assertIsDisplayed()
        composeRule.onNodeWithTag("reader_thumbnail_strip").assertIsDisplayed()
        // Compact top bar keeps reader actions in the overflow menu.
        composeRule.onNodeWithTag("reader_overflow_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reader_settings_button").assertIsDisplayed()
        composeRule.onNodeWithTag("reader_overflow_button").performClick()
        composeRule.waitForIdle()

        // Tap thumbnail 3 -> jumps to page index 3 (4th page)
        composeRule.onNodeWithTag("paged_thumbnail_3").performClick()
        val afterThumb = awaitReady(vm) { it.currentUnitIndex == 3 }
        assertEquals(3, afterThumb.currentUnitIndex)

        // Toggle continuous vertical scroll mode -> LazyColumn viewer appears and persists Locator.page
        settingsRepository.setContinuousScroll(true)
        awaitCondition {
            if (vm.uiState.value.settings.continuousScroll) Unit else null
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reader_paged_continuous_list").assertIsDisplayed()

        vm.onPagedContinuousPageChanged(5)
        vm.onPause()
        val savedContinuous = awaitCondition {
            libraryRepository.getReadingProgress(book.fileHash)?.takeIf { it.locator.page == 5 }
        }
        assertEquals(5, savedContinuous.locator.page)

        advanceTimeBy(1_100)
        viewModelStore.clear()
        advanceUntilIdle()
        Thread.sleep(100)
    }

    private fun createPngBytes(width: Int, height: Int, color: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(color)
        return ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            bitmap.recycle()
            out.toByteArray()
        }
    }
}
