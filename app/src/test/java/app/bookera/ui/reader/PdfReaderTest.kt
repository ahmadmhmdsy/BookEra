package app.bookera.ui.reader

import android.content.Context
import android.graphics.Typeface
import android.util.Size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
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
import app.bookera.ui.screens.reader.rectsFor
import app.bookera.ui.screens.reader.selectionToolbarTop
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
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp")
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
            watchedFolderDao = database.watchedFolderDao(),
            pageViewDao = database.pageViewDao()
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

    private val desertPages = mapOf(0 to "The desert wind blows", 2 to "One desert more")

    private fun desertRegistry() = DefaultEngineRegistry(
        listOf(PdfDocumentEngine(context, FakePdfOpener(FakePdfFile(List(4) { a4 }, texts = desertPages))))
    )

    /** Waits until the picture of the page is shown, and the text layer with it. */
    private suspend fun awaitPage(vm: ReaderViewModel, page: Int) {
        awaitReady(vm) { it.currentUnitIndex == page && it.pageBitmap != null }
        awaitTag("paged_text_overlay_$page")
    }

    private fun waitFor(condition: () -> Boolean) = composeRule.waitUntil(6_000L) {
        testDispatcher.scheduler.advanceUntilIdle()
        condition()
    }

    /** The middle of a letter as [FakePdfFile] sets it. */
    private fun TouchInjectionScope.letter(index: Int) =
        Offset(width * ((index % 10) + 0.5f) / 10f, height * (FakePdfFile.FIRST_LINE + (index / 10) / 10f + 0.025f))

    /** A page is drawn again when the reader learns the screen size, so it can be away for a moment. */
    private fun touchPage(block: TouchInjectionScope.() -> Unit) {
        awaitTag("paged_text_overlay_0")
        composeRule.onNodeWithTag("paged_text_overlay_0").performTouchInput(block)
    }

    @Test
    fun `a selected and highlighted word is still there after reopening the book`() = runTest(testDispatcher) {
        val book = seedPdf("select.pdf")
        val registry = desertRegistry()
        var vm by mutableStateOf(createVm("first", book.fileHash, registry))
        vm.updateViewport(720, 1280, 2f, 2f)
        composeRule.setContent {
            BookEraTheme { key(vm) { ReaderScreen(viewModel = vm, onNavigateBack = {}) } }
        }
        awaitPage(vm, 0)

        // Empty paper selects nothing.
        touchPage {
            longClick(Offset(width * 0.5f, height * 0.7f))
        }
        advanceUntilIdle()
        assertNull(vm.uiState.value.activeSelection)

        touchPage { longClick(letter(5)) }
        waitFor { vm.uiState.value.selectedText == "desert" }
        awaitTag("reader_selection_toolbar")
        composeRule.onNodeWithTag("selection_action_read_aloud", useUnmergedTree = true).assertDoesNotExist()

        // The end handle stands right of the "t" in "desert"; "wind" ends one line lower.
        touchPage {
            down(Offset(width * 0.99f, height * (FakePdfFile.FIRST_LINE + 0.025f)))
            moveTo(Offset(width * 0.7f, height * (FakePdfFile.FIRST_LINE + 0.125f)))
            moveTo(Offset(width * 0.49f, height * (FakePdfFile.FIRST_LINE + 0.125f)))
            up()
        }
        waitFor { vm.uiState.value.selectedText == "desert wind" }

        composeRule.onNodeWithTag("selection_highlight_green").performClick()
        waitFor { vm.uiState.value.quotesAndNotes.isNotEmpty() && vm.uiState.value.activeSelection == null }
        val saved = vm.uiState.value.quotesAndNotes.single()
        assertEquals("desert wind", saved.quotedText)
        assertEquals(0, saved.locator.page)
        assertEquals(4, saved.locator.charOffset)
        assertEquals(15, saved.endLocator?.charOffset)
        assertEquals(2, saved.rects.size)
        assertEquals(0, (vm.uiState.value.contentState as ReaderContentState.Ready).currentUnitIndex)

        vm = createVm("second", book.fileHash, registry).also { it.updateViewport(720, 1280, 2f, 2f) }
        awaitPage(vm, 0)
        waitFor { vm.uiState.value.quotesAndNotes == listOf(saved) }
        touchPage { click(letter(12)) }
        waitFor { vm.uiState.value.editingAnnotation == saved }
        awaitTag("edit_highlight_sheet")
        advanceTimeBy(1_100)
    }

    @Test
    @Config(sdk = [36], qualifiers = "w320dp-h470dp")
    fun `the toolbar moves below a word it would cover`() = runTest(testDispatcher) {
        val book = seedPdf("toolbar.pdf")
        val vm = createVm("toolbar", book.fileHash, desertRegistry())
        showReader(vm)
        awaitPage(vm, 0)

        touchPage { longClick(letter(5)) }
        waitFor { vm.uiState.value.activeSelection != null }
        awaitTag("reader_selection_toolbar")
        val page = composeRule.onNodeWithTag("paged_text_overlay_0").fetchSemanticsNode().boundsInRoot
        val wordBottom = page.top + page.height * (FakePdfFile.FIRST_LINE + 0.05f)
        waitFor {
            composeRule.onNodeWithTag("reader_selection_toolbar").fetchSemanticsNode().boundsInRoot.top > wordBottom
        }
        advanceTimeBy(1_100)
    }

    @Test
    fun `the toolbar only moves when it hides the selection and there is room below`() {
        fun top(selection: IntRange?) = selectionToolbarTop(100, 200, selection, screenHeight = 1000, gap = 10)
        assertEquals(100, top(null))
        assertEquals(100, top(400..440))
        assertEquals(290, top(240..280))
        assertEquals(100, top(150..900))
    }

    @Test
    fun `a tap outside a selection only clears it, and leaving the page does too`() = runTest(testDispatcher) {
        val book = seedPdf("clear.pdf")
        val vm = createVm("clear", book.fileHash, desertRegistry())
        showReader(vm)
        awaitPage(vm, 0)

        touchPage { longClick(letter(5)) }
        waitFor { vm.uiState.value.activeSelection != null }
        touchPage {
            click(Offset(width * 0.95f, height * 0.7f))
        }
        waitFor { vm.uiState.value.activeSelection == null }
        assertEquals(0, awaitReady(vm).currentUnitIndex)

        touchPage { longClick(letter(5)) }
        waitFor { vm.uiState.value.activeSelection != null }
        vm.nextPage()
        awaitPage(vm, 1)
        waitFor { vm.uiState.value.activeSelection == null }
        advanceTimeBy(1_100)
    }

    @Test
    fun `search lists the matches of all pages and opens their page`() = runTest(testDispatcher) {
        val book = seedPdf("search.pdf")
        val vm = createVm("search", book.fileHash, desertRegistry())
        showReader(vm)
        awaitPage(vm, 0)

        composeRule.onNodeWithTag("reader_overflow_button").performClick()
        awaitTag("reader_search_button")
        composeRule.onNodeWithTag("reader_search_button").performClick()
        awaitTag("reader_search_input")
        composeRule.onNodeWithTag("reader_search_input").performTextInput("desert")
        composeRule.onNodeWithTag("reader_search_submit_button").performClick()
        waitFor { vm.uiState.value.searchResults.size == 2 && !vm.uiState.value.isSearching }
        awaitTag("reader_search_counter")
        assertEquals(listOf(0, 2), vm.uiState.value.searchResults.map { it.page })
        composeRule.onNodeWithTag("reader_search_results_list").assertIsDisplayed()
        composeRule.onNodeWithTag("reader_search_next_button").performClick()
        awaitPage(vm, 2)
        val text = checkNotNull(awaitReady(vm) { 2 in it.pagedTexts }.pagedTexts[2])
        val match = vm.uiState.value.searchResults[1]
        assertEquals("desert", text.text.substring(checkNotNull(match.charOffset)).take(6))
        assertEquals(1, text.rectsFor(match).size)

        // The page is in view now; the field and the list come back on request.
        awaitTag("reader_search_expand_button")
        composeRule.onNodeWithTag("reader_search_results_list").assertDoesNotExist()
        composeRule.onNodeWithTag("reader_search_input").assertDoesNotExist()
        fun bounds(tag: String) = composeRule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
        waitFor { bounds("reader_paged_viewer").top >= bounds("reader_search_expand_button").bottom - 1f }
        composeRule.onNodeWithTag("reader_search_expand_button").performClick()
        awaitTag("reader_search_results_list")
        composeRule.onNodeWithTag("reader_search_input").assertIsDisplayed()
        advanceTimeBy(1_100)
    }

    @Test
    fun `in continuous scroll a search stays on the page until a match is chosen`() = runTest(testDispatcher) {
        settingsRepository.setContinuousScroll(true)
        val book = seedPdf("scroll.pdf")
        val vm = createVm("scroll", book.fileHash, desertRegistry())
        showReader(vm)
        awaitTag("reader_paged_continuous_list")
        awaitReady(vm)
        vm.requestPageTextIfNeeded(0)
        awaitReady(vm) { 0 in it.pagedTexts }
        composeRule.onNodeWithTag("reader_paged_continuous_list").performScrollToIndex(3)
        waitFor { (vm.uiState.value.contentState as? ReaderContentState.Ready)?.currentUnitIndex == 3 }

        vm.updateSearchQuery("desert")
        vm.executeSearch()
        waitFor { vm.uiState.value.searchResults.size == 2 && !vm.uiState.value.isSearching }
        repeat(3) {
            advanceUntilIdle()
            composeRule.waitForIdle()
        }
        assertEquals(3, awaitReady(vm).currentUnitIndex)

        vm.jumpToSearchMatchAt(0)
        waitFor { (vm.uiState.value.contentState as? ReaderContentState.Ready)?.currentUnitIndex == 0 }
        composeRule.onNodeWithTag("paged_continuous_page_0").assertIsDisplayed()
        advanceTimeBy(1_100)
    }

    @Test
    fun `in continuous scroll choosing a page that is partly visible moves to it`() = runTest(testDispatcher) {
        settingsRepository.setContinuousScroll(true)
        val book = seedPdf("choose.pdf")
        val vm = createVm("choose", book.fileHash, desertRegistry())
        showReader(vm)
        awaitTag("reader_paged_continuous_list")
        awaitReady(vm)
        val list = composeRule.onNodeWithTag("reader_paged_continuous_list").fetchSemanticsNode().boundsInRoot
        fun distanceFromMiddle(page: Int): Float {
            val bounds = composeRule.onNodeWithTag("paged_continuous_page_$page").getUnclippedBoundsInRoot()
            val middle = with(composeRule.density) { (bounds.top + bounds.bottom).toPx() / 2 }
            return kotlin.math.abs(middle - list.center.y)
        }
        composeRule.onNodeWithTag("paged_continuous_page_1").assertIsDisplayed()
        assertTrue(distanceFromMiddle(1) > 20f)

        vm.onPagedPageSelected(1)
        waitFor { distanceFromMiddle(1) < 5f }
        assertEquals(1, awaitReady(vm).currentUnitIndex)
        advanceTimeBy(1_100)
    }

    @Test
    fun `in continuous scroll a chosen short page at the end stays the current page`() = runTest(testDispatcher) {
        settingsRepository.setContinuousScroll(true)
        val book = seedPdf("slides.pdf")
        val slides = PdfDocumentEngine(context, FakePdfOpener(FakePdfFile(List(12) { Size(1600, 900) })))
        val vm = createVm("slides", book.fileHash, DefaultEngineRegistry(listOf(slides)))
        showReader(vm)
        awaitTag("reader_paged_continuous_list")
        awaitReady(vm)

        vm.onPagedPageSelected(9)
        waitFor { composeRule.onAllNodesWithTag("paged_continuous_page_9").fetchSemanticsNodes().isNotEmpty() }
        vm.onPagedPageSelected(11)
        waitFor {
            composeRule.onNodeWithTag("paged_continuous_page_11").getUnclippedBoundsInRoot().bottom <
                composeRule.onNodeWithTag("reader_paged_continuous_list").getUnclippedBoundsInRoot().bottom
        }
        composeRule.waitForIdle()
        assertEquals(11, awaitReady(vm).currentUnitIndex)

        // Scrolling by hand still changes the page.
        composeRule.onNodeWithTag("reader_paged_continuous_list").performTouchInput {
            // Starts below the top bar, which covers the top of the list.
            swipeDown(startY = height * 0.3f, endY = height * 0.75f)
        }
        waitFor { (vm.uiState.value.contentState as ReaderContentState.Ready).currentUnitIndex < 10 }
        advanceTimeBy(1_100)
    }
}
