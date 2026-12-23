package app.bookera.ui.reader

import android.content.Context
import android.graphics.Typeface
import android.util.Size
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.bookera.core.contracts.BookFormat
import app.bookera.data.local.BookEraDatabase
import app.bookera.data.repository.AnnotationRepository
import app.bookera.data.repository.DefaultEngineRegistry
import app.bookera.data.repository.LibraryRepository
import app.bookera.data.repository.SettingsRepository
import app.bookera.domain.model.LibraryBook
import app.bookera.engines.pdf.FakePdfFile
import app.bookera.engines.pdf.FakePdfOpener
import app.bookera.engines.pdf.PdfDocumentEngine
import app.bookera.engines.pdf.PdfOutlineItem
import app.bookera.reader.reflow.ReflowPaginator
import app.bookera.testsupport.CloseAppDataRule
import app.bookera.testsupport.ComposeUiDispatcherRule
import app.bookera.testsupport.InMemoryPreferencesDataStore
import app.bookera.testsupport.TestRuleOrder
import app.bookera.testsupport.closeWhenIdle
import app.bookera.ui.screens.reader.ReaderContentState
import app.bookera.ui.screens.reader.ReaderScreen
import app.bookera.ui.screens.reader.ReaderViewModel
import app.bookera.ui.theme.BookEraTheme
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class PdfReaderTest {

    @get:Rule(order = TestRuleOrder.UI_DISPATCHER)
    val uiDispatcherRule = ComposeUiDispatcherRule()

    @get:Rule(order = TestRuleOrder.TEMP_FILES)
    val tempFolder = TemporaryFolder()

    @get:Rule(order = TestRuleOrder.CLOSE_APP_DATA)
    val closeAppDataRule = CloseAppDataRule {
        closeWhenIdle(viewModelStore, testDispatcher, libraryRepository, database)
    }

    @get:Rule
    val composeRule = createComposeRule()

    private val a4 = Size(1190, 1684)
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
        settingsRepository = SettingsRepository(InMemoryPreferencesDataStore())
    }

    private suspend fun seedPdf(name: String): LibraryBook {
        val file = File(tempFolder.newFolder(), name).apply { writeText("%PDF-1.4") }
        val book = LibraryBook(
            uri = file.toURI().toString(),
            fileHash = "hash_$name",
            displayName = name,
            title = name.substringBeforeLast('.'),
            format = BookFormat.PDF,
            fileSizeBytes = file.length()
        )
        libraryRepository.insertBook(book)
        return book
    }

    private fun showReader(vm: ReaderViewModel) {
        vm.updateViewport(720, 1280, 2f, 2f)
        composeRule.setContent {
            BookEraTheme {
                ReaderScreen(viewModel = vm, onNavigateBack = {})
            }
        }
    }

    private fun awaitTag(tag: String) {
        composeRule.waitUntil(6_000L) {
            testDispatcher.scheduler.advanceUntilIdle()
            composeRule.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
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

    @Test
    fun `a locked book asks for its password until it is right`() = runTest(testDispatcher) {
        val book = seedPdf("locked.pdf")
        val opener = FakePdfOpener(FakePdfFile(List(3) { a4 }), password = "secret")
        val vm = createVm("locked", book.fileHash, DefaultEngineRegistry(listOf(PdfDocumentEngine(context, opener))))
        showReader(vm)

        awaitTag("reader_password_card")
        composeRule.onNodeWithTag("reader_password_wrong", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("reader_password_submit").assertIsNotEnabled()
        composeRule.onNodeWithTag("reader_password_input").performTextInput("guess")
        composeRule.onNodeWithTag("reader_password_submit").performClick()

        awaitTag("reader_password_wrong")
        composeRule.onNodeWithTag("reader_password_input").performTextInput("secret")
        composeRule.onNodeWithTag("reader_password_submit").performClick()

        assertEquals(3, awaitReady(vm) { it.pageBitmap != null }.totalUnits)
        awaitTag("reader_paged_viewer")
        composeRule.onNodeWithTag("reader_password_card").assertDoesNotExist()
        advanceTimeBy(1_100)
    }

    @Test
    fun `the page grid opens the chosen page and survives a page without a picture`() = runTest(testDispatcher) {
        val book = seedPdf("grid.pdf")
        val outline = listOf(PdfOutlineItem("Start", 0), PdfOutlineItem("Middle", 3))
        val file = FakePdfFile(List(8) { if (it == 2) null else a4 }, outline)
        val vm = createVm(
            "grid",
            book.fileHash,
            DefaultEngineRegistry(listOf(PdfDocumentEngine(context, FakePdfOpener(file))))
        )
        showReader(vm)
        awaitReady(vm) { it.pageBitmap != null }

        awaitTag("reader_page_grid_button")
        composeRule.onNodeWithTag("reader_page_grid_button").performClick()
        awaitTag("reader_page_grid_cell_4")
        vm.requestPagedThumbnailIfNeeded(2)
        val ready = awaitReady(vm) { it.pagedThumbnails.containsKey(4) }
        assertFalse(ready.pagedThumbnails.containsKey(2))
        assertEquals("Start", ready.unitTitle)

        composeRule.onNodeWithTag("reader_page_grid_cell_4").performClick()
        assertEquals("Middle", awaitReady(vm) { it.currentUnitIndex == 4 }.unitTitle)
        composeRule.waitUntil(6_000L) {
            testDispatcher.scheduler.advanceUntilIdle()
            composeRule.onAllNodes(hasTestTag("reader_page_grid_sheet")).fetchSemanticsNodes().isEmpty()
        }
        advanceTimeBy(1_100)
    }
}
