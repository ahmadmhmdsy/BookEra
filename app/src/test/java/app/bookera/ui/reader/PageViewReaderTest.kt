package app.bookera.ui.reader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.util.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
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
import app.bookera.domain.model.PageTurnDirection
import app.bookera.domain.reader.PageMargins
import app.bookera.domain.reader.PageRegion
import app.bookera.domain.reader.PageSlot
import app.bookera.domain.reader.PageText
import app.bookera.domain.reader.PageTextBuilder
import app.bookera.domain.reader.PageView
import app.bookera.engines.pdf.FakePdfFile
import app.bookera.engines.pdf.FakePdfOpener
import app.bookera.engines.pdf.PdfDocumentEngine
import app.bookera.engines.pdf.PdfFile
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
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
@Config(sdk = [36], qualifiers = "w411dp-h891dp")
class PageViewReaderTest {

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
    private val wide = Size(1684, 1190)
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

    private fun awaitTag(tag: String) {
        composeRule.waitUntil(6_000L) {
            testDispatcher.scheduler.advanceUntilIdle()
            composeRule.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun waitFor(condition: () -> Boolean) = composeRule.waitUntil(6_000L) {
        testDispatcher.scheduler.advanceUntilIdle()
        condition()
    }

    private suspend fun awaitCondition(timeoutMs: Long = 6_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            testDispatcher.scheduler.advanceUntilIdle()
            if (condition()) return
            Thread.sleep(15)
        }
        throw AssertionError("Timed out waiting for condition")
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

    private fun ready(vm: ReaderViewModel): ReaderContentState.Ready =
        vm.uiState.value.contentState as ReaderContentState.Ready

    /** A scanned page: white paper and a dark block inside the margins. */
    private class ScannedPdfFile(
        private val pages: List<Size>,
        private val margins: PageMargins
    ) : PdfFile {
        override val pageCount: Int get() = pages.size

        override fun outline(): List<PdfOutlineItem> = emptyList()

        override fun pageSize(index: Int): Size? = pages.getOrNull(index)

        override fun drawPage(index: Int, target: Bitmap) {
            target.eraseColor(Color.WHITE)
            val paint = Paint().apply {
                color = Color.rgb(40, 40, 40)
                style = Paint.Style.FILL
            }
            Canvas(target).drawRect(
                margins.left * target.width,
                margins.top * target.height,
                (1f - margins.right) * target.width,
                (1f - margins.bottom) * target.height,
                paint
            )
        }

        override fun pageText(index: Int): PageText = PageTextBuilder(aspectRatio = 1f).build()

        override fun close() = Unit
    }

    private val spreadPages = listOf(a4, wide, wide, a4)
    private val splitText = "The  sun   moon dog end"
    private val splitTexts = mapOf(1 to splitText, 2 to "One dessert more")

    private fun spreadRegistry() = DefaultEngineRegistry(
        listOf(PdfDocumentEngine(context, FakePdfOpener(FakePdfFile(spreadPages, texts = splitTexts))))
    )

    /** A point on the whole page, as fractions, in the middle of a letter of [FakePdfFile]. */
    private fun letter(index: Int): Offset = Offset(
        ((index % 10) + 0.5f) / 10f,
        FakePdfFile.FIRST_LINE + (index / 10) / 10f + 0.025f
    )

    /** Long-presses a point of the whole page through whatever part of it [region] shows. */
    private fun longPressOnRegion(tag: String, region: PageRegion, point: Offset) {
        assertTrue("Point $point is outside $region", point.x in region.left..region.right && point.y in region.top..region.bottom)
        composeRule.onNodeWithTag(tag, useUnmergedTree = true).performTouchInput {
            longClick(
                Offset(
                    width * ((point.x - region.left) / region.width),
                    height * ((point.y - region.top) / region.height)
                )
            )
        }
    }

    private fun openSettings() {
        composeRule.onNodeWithTag("reader_overflow_button").performClick()
        awaitTag("reader_settings_button")
        composeRule.onNodeWithTag("reader_settings_button").performClick()
        awaitTag("reader_page_view_auto_crop_button")
    }

    @Test
    fun `split spreads turn one half at a time and reopen on the second half`() = runTest(testDispatcher) {
        val book = seedPdf("spread_nav.pdf")
        val vm = createVm("split_nav_1", book.fileHash, spreadRegistry())
        vm.updateViewport(720, 1280, 2f, 2f)
        val initial = awaitReady(vm) { it.pageBitmap != null && it.pageSlots.count == 4 }
        assertFalse(initial.pageView.splitSpreads)
        assertFalse(initial.pageSlots.isSplit(1))

        vm.onSplitSpreadsChanged(true)
        val split = awaitReady(vm) { it.pageSlots.isSplit(1) && it.pageSlots.isSplit(2) && it.pageSlots.count == 6 }
        assertTrue(split.pageView.splitSpreads)
        assertEquals(listOf(PageSlot(0, 0), PageSlot(1, 0), PageSlot(1, 1), PageSlot(2, 0), PageSlot(2, 1), PageSlot(3, 0)), (0 until 6).map { split.pageSlots.slotAt(it) })
        assertEquals(0, split.pageSlots.indexOf(0, 1))
        assertEquals(PageView(splitSpreads = true), libraryRepository.getPageView(book.fileHash))

        // Forward through a spread: left half, right half, then the next page.
        vm.nextPage()
        var state = awaitReady(vm) { it.currentUnitIndex == 1 && it.currentHalf == 0 && it.pageBitmap != null }
        assertEquals(1, state.currentSlot)
        assertEquals(PageRegion(0f, 0f, 0.5f, 1f), state.currentRegion)

        vm.nextPage()
        state = awaitReady(vm) { it.currentUnitIndex == 1 && it.currentHalf == 1 && it.pageBitmap != null }
        assertEquals(2, state.currentSlot)
        assertEquals(PageRegion(0.5f, 0f, 1f, 1f), state.currentRegion)

        vm.nextPage()
        state = awaitReady(vm) { it.currentUnitIndex == 2 && it.currentHalf == 0 && it.pageBitmap != null }

        // Backward through the same places.
        vm.previousPage()
        state = awaitReady(vm) { it.currentUnitIndex == 1 && it.currentHalf == 1 && it.pageBitmap != null }
        vm.previousPage()
        state = awaitReady(vm) { it.currentUnitIndex == 1 && it.currentHalf == 0 && it.pageBitmap != null }
        vm.previousPage()
        state = awaitReady(vm) { it.currentUnitIndex == 0 && it.currentHalf == 0 && it.pageBitmap != null }

        // Jump to the last page; its previous place is the second half of the last spread.
        vm.onPagedPageSelected(3)
        state = awaitReady(vm) { it.currentUnitIndex == 3 && it.pageBitmap != null }
        vm.previousPage()
        state = awaitReady(vm) { it.currentUnitIndex == 2 && it.currentHalf == 1 && it.pageBitmap != null }
        vm.nextPage()
        state = awaitReady(vm) { it.currentUnitIndex == 3 && it.pageBitmap != null }

        // Leave the reader on the second half of page 1 and save it.
        vm.onPagedPageSelected(1, 1)
        state = awaitReady(vm) { it.currentUnitIndex == 1 && it.currentHalf == 1 && it.pageBitmap != null }
        vm.onPause()
        val saved = libraryRepository.getReadingProgress(book.fileHash)
        assertEquals(1, saved?.locator?.page)
        assertNull(saved?.locator?.charOffset)
        assertEquals(0.5, saved?.locator?.progression ?: -1.0, 0.0001)

        // A new ViewModel opens on that half with the split still on.
        val reopened = createVm("split_nav_2", book.fileHash, spreadRegistry())
        reopened.updateViewport(720, 1280, 2f, 2f)
        val restored = awaitReady(reopened) {
            it.currentUnitIndex == 1 && it.currentHalf == 1 && it.pageSlots.isSplit(1) && it.pageBitmap != null
        }
        assertEquals(2, restored.currentSlot)
        assertEquals(PageRegion(0.5f, 0f, 1f, 1f), restored.currentRegion)
        assertEquals(PageSlot(1, 1), restored.pageSlots.slotAt(restored.currentSlot))
        advanceTimeBy(1_100)
    }

    @Test
    fun `a split scan shows one half at a time and its text can be selected and highlighted`() = runTest(testDispatcher) {
        val book = seedPdf("split_ui.pdf")
        val vm = createVm("split_ui", book.fileHash, spreadRegistry())
        showReader(vm)
        awaitReady(vm) { it.pageBitmap != null && it.pageSlots.count == 4 }
        awaitTag("paged_text_overlay_0")

        vm.onSplitSpreadsChanged(true)
        awaitReady(vm) { it.pageSlots.isSplit(1) && it.pageSlots.isSplit(2) }
        vm.onPagedPageSelected(1, 0)
        val left = awaitReady(vm) { it.currentUnitIndex == 1 && it.currentHalf == 0 && it.pageBitmap != null }
        awaitTag("paged_text_overlay_1_0")
        composeRule.waitForIdle()
        // The left half is a window of half the page's width.
        val leftBounds = composeRule.onNodeWithTag("paged_text_overlay_1_0", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertEquals(1684f / 1190f / 2f, leftBounds.width / leftBounds.height, 0.05f)
        assertEquals(PageRegion(0f, 0f, 0.5f, 1f), left.currentRegion)

        // "The" is wholly in the left half, so pressing it on that half selects it.
        longPressOnRegion("paged_text_overlay_1_0", left.currentRegion, letter(1))
        waitFor { vm.uiState.value.selectedText == "The" }
        awaitTag("reader_selection_toolbar")

        // The other half is another place, so leaving drops the selection there.
        vm.onPagedPageSelected(1, 1)
        val right = awaitReady(vm) { it.currentUnitIndex == 1 && it.currentHalf == 1 && it.pageBitmap != null }
        awaitTag("paged_text_overlay_1_1")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("paged_text_overlay_1_1", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(PageRegion(0.5f, 0f, 1f, 1f), right.currentRegion)
        waitFor { vm.uiState.value.activeSelection == null }

        // "dog" is wholly in the right half.
        longPressOnRegion("paged_text_overlay_1_1", right.currentRegion, letter(17))
        waitFor { vm.uiState.value.selectedText == "dog" }
        awaitTag("reader_selection_toolbar")

        composeRule.onNodeWithTag("selection_highlight_green").performClick()
        waitFor { vm.uiState.value.quotesAndNotes.isNotEmpty() && vm.uiState.value.activeSelection == null }
        val saved = vm.uiState.value.quotesAndNotes.single()
        assertEquals("dog", saved.quotedText)
        assertEquals(1, saved.locator.page)
        // The page text builder joins the repeated spaces, so "The sun moon dog end" puts "dog" at 13.
        assertEquals(13, saved.locator.charOffset)
        assertEquals(16, saved.endLocator?.charOffset)
        assertEquals(1, saved.rects.size)
        assertEquals(1, ready(vm).currentUnitIndex)
        assertEquals(1, ready(vm).currentHalf)
        advanceTimeBy(1_100)
    }

    @Test
    fun `a search match on a split page opens the half that shows it in both directions`() = runTest(testDispatcher) {
        val book = seedPdf("split_search.pdf")
        val vm = createVm("split_search", book.fileHash, spreadRegistry())
        vm.updateViewport(720, 1280, 2f, 2f)
        awaitReady(vm) { it.pageBitmap != null }
        vm.onSplitSpreadsChanged(true)
        awaitReady(vm) { it.pageSlots.isSplit(1) }

        vm.toggleSearch(true)
        vm.updateSearchQuery("dog")
        vm.executeSearch()
        awaitCondition { vm.uiState.value.searchSubmittedQuery == "dog" && !vm.uiState.value.isSearching && vm.uiState.value.searchResults.isNotEmpty() }
        val match = vm.uiState.value.searchResults.single()
        assertEquals(1, match.page)

        // In a left-to-right book "dog" sits in the right half, the second half of the page.
        vm.jumpToSearchMatchAt(0)
        var state = awaitReady(vm) { it.currentUnitIndex == 1 && it.currentHalf == 1 && it.pageBitmap != null }
        assertEquals(2, state.currentSlot)
        assertEquals(PageRegion(0.5f, 0f, 1f, 1f), state.currentRegion)
        assertTrue(1 in state.pagedTexts)
        assertEquals(0, vm.uiState.value.activeSearchResultIndex)

        // In a right-to-left book the right half is read first.
        vm.setPageTurnDirection(PageTurnDirection.RTL)
        awaitReady(vm) { it.isRtlPageTurn }
        vm.onPagedPageSelected(0)
        awaitReady(vm) { it.currentUnitIndex == 0 && it.pageBitmap != null }
        vm.jumpToSearchMatchAt(0)
        state = awaitReady(vm) { it.currentUnitIndex == 1 && it.currentHalf == 0 && it.pageBitmap != null && it.isRtlPageTurn }
        assertEquals(1, state.currentSlot)
        assertEquals(PageRegion(0.5f, 0f, 1f, 1f), state.currentRegion)
        advanceTimeBy(1_100)
    }

    @Test
    fun `page view settings crop, auto-crop, reset, split, and follow the page turn direction`() = runTest(testDispatcher) {
        val book = seedPdf("scan_settings.pdf")
        val trueMargins = PageMargins(left = 0.10f, top = 0.05f, right = 0.10f, bottom = 0.08f)
        fun scanRegistry() = DefaultEngineRegistry(
            listOf(PdfDocumentEngine(context, FakePdfOpener(ScannedPdfFile(spreadPages, trueMargins))))
        )
        val vm = createVm("scan_settings", book.fileHash, scanRegistry())
        showReader(vm)
        val initial = awaitReady(vm) { it.pageBitmap != null }
        assertEquals(PageMargins.NONE, initial.pageView.margins)
        val initialWidth = initial.pageBitmap!!.width

        openSettings()
        composeRule.onNodeWithTag("reader_page_view_reset_button").performScrollTo().assertIsNotEnabled()
        composeRule.onNodeWithTag("reader_crop_start_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("reader_crop_top_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("reader_crop_end_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("reader_crop_bottom_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("reader_split_spreads_switch").performScrollTo().assertIsDisplayed()

        // Automatic crop finds the paper around the ink and draws the page larger.
        composeRule.onNodeWithTag("reader_page_view_auto_crop_button").performScrollTo().performClick()
        awaitCondition { ready(vm).pageView.margins != PageMargins.NONE }
        val detected = ready(vm).pageView.margins
        assertEquals(trueMargins.left, detected.left, 0.03f)
        assertEquals(trueMargins.top, detected.top, 0.03f)
        assertEquals(trueMargins.right, detected.right, 0.03f)
        assertEquals(trueMargins.bottom, detected.bottom, 0.03f)
        awaitCondition {
            val state = vm.uiState.value.contentState
            state is ReaderContentState.Ready && (state.pageBitmap?.width ?: 0) > initialWidth
        }
        val cropped = ready(vm)
        assertEquals(PageRegion(detected.left, detected.top, 1f - detected.right, 1f - detected.bottom), cropped.currentRegion)
        assertEquals(detected, libraryRepository.getPageView(book.fileHash).margins)

        // Reset crop cuts nothing but leaves the split switch alone.
        composeRule.onNodeWithTag("reader_split_spreads_switch").performScrollTo().performClick()
        awaitReady(vm) { it.pageView.splitSpreads && it.pageSlots.count == 6 }
        composeRule.onNodeWithTag("reader_page_view_reset_button").performScrollTo().performClick()
        awaitCondition { ready(vm).pageView.margins == PageMargins.NONE }
        assertTrue(ready(vm).pageView.splitSpreads)
        assertEquals(6, ready(vm).pageSlots.count)
        assertTrue(libraryRepository.getPageView(book.fileHash).splitSpreads)

        // Sliders speak of the start and end of the reading direction. In LTR start is the left side.
        composeRule.onNodeWithTag("reader_crop_start_slider").performScrollTo()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(0.15f) }
        composeRule.onNodeWithTag("reader_crop_end_slider").performScrollTo()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(0.20f) }
        awaitCondition { ready(vm).pageView.margins.left > 0.14f && ready(vm).pageView.margins.right > 0.19f }
        assertEquals(0.15f, ready(vm).pageView.margins.left, 0.02f)
        assertEquals(0.20f, ready(vm).pageView.margins.right, 0.02f)
        assertEquals(0f, ready(vm).pageView.margins.top, 0.0001f)
        assertEquals(0f, ready(vm).pageView.margins.bottom, 0.0001f)
        composeRule.onNodeWithTag("reader_crop_start_value", useUnmergedTree = true).performScrollTo().assertTextContains("15%", substring = true)
        composeRule.onNodeWithTag("reader_crop_end_value", useUnmergedTree = true).performScrollTo().assertTextContains("20%", substring = true)

        // In RTL the start side is the right margin and the end side is the left margin.
        vm.setPageTurnDirection(PageTurnDirection.RTL)
        waitFor { ready(vm).isRtlPageTurn }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reader_crop_start_slider").performScrollTo()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(0.25f) }
        composeRule.onNodeWithTag("reader_crop_end_slider").performScrollTo()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(0.10f) }
        awaitCondition { ready(vm).pageView.margins.right > 0.24f && ready(vm).pageView.margins.left < 0.11f }
        assertEquals(0.25f, ready(vm).pageView.margins.right, 0.02f)
        assertEquals(0.10f, ready(vm).pageView.margins.left, 0.02f)
        composeRule.onNodeWithTag("reader_crop_start_value", useUnmergedTree = true).performScrollTo().assertTextContains("25%", substring = true)
        composeRule.onNodeWithTag("reader_crop_end_value", useUnmergedTree = true).performScrollTo().assertTextContains("10%", substring = true)
        val savedView = libraryRepository.getPageView(book.fileHash)
        assertTrue(savedView.splitSpreads)
        assertEquals(0.25f, savedView.margins.right, 0.02f)
        assertEquals(0.10f, savedView.margins.left, 0.02f)

        // Reopening the book loads the crop, split and page turn direction again.
        vm.onPause()
        val reopened = createVm("scan_settings_2", book.fileHash, scanRegistry())
        reopened.updateViewport(720, 1280, 2f, 2f)
        val restored = awaitReady(reopened) {
            it.pageView.splitSpreads && it.pageView.margins.right > 0.24f && it.pageSlots.count == 6
        }
        assertTrue(restored.isRtlPageTurn)
        assertEquals(0.25f, restored.pageView.margins.right, 0.02f)
        assertEquals(0.10f, restored.pageView.margins.left, 0.02f)
        advanceTimeBy(1_100)
    }

    @Test
    fun `continuous scroll uses the halves of a split page and reports the one at the middle`() = runTest(testDispatcher) {
        settingsRepository.setContinuousScroll(true)
        val book = seedPdf("split_scroll.pdf")
        val vm = createVm("split_scroll", book.fileHash, spreadRegistry())
        showReader(vm)
        awaitTag("reader_paged_continuous_list")
        awaitReady(vm) { it.pageBitmap != null }

        vm.onSplitSpreadsChanged(true)
        awaitReady(vm) { it.pageSlots.isSplit(1) && it.pageSlots.count == 6 }
        composeRule.waitForIdle()
        // Slot 2 is the second half of page 1.
        composeRule.onNodeWithTag("reader_paged_continuous_list").performScrollToIndex(2)
        waitFor {
            val state = vm.uiState.value.contentState
            state is ReaderContentState.Ready && state.currentUnitIndex == 1 && state.currentHalf == 1
        }
        composeRule.waitForIdle()
        awaitTag("paged_continuous_page_1_1")
        composeRule.onNodeWithTag("paged_continuous_page_1_1").assertIsDisplayed()
        assertEquals(PageRegion(0.5f, 0f, 1f, 1f), ready(vm).currentRegion)
        advanceTimeBy(1_100)
    }

    @Test
    fun `text on a cropped page is selected and highlighted in page coordinates`() = runTest(testDispatcher) {
        val book = seedPdf("crop_select.pdf")
        val vm = createVm("crop_select", book.fileHash, spreadRegistry())
        showReader(vm)
        awaitReady(vm) { it.pageBitmap != null && it.pageSlots.count == 4 }

        val margins = PageMargins(left = 0.10f, top = 0.10f, right = 0.05f, bottom = 0.10f)
        vm.onPagedMarginsChanged(margins)
        vm.onPagedMarginsChangeFinished()
        val cropped = awaitReady(vm) { it.pageView.margins == margins && it.pageBitmap != null }
        assertEquals(PageRegion(0.10f, 0.10f, 0.95f, 0.90f), cropped.currentRegion)

        vm.onPagedPageSelected(1)
        val page = awaitReady(vm) { it.currentUnitIndex == 1 && it.pageBitmap != null }
        awaitTag("paged_text_overlay_1")
        composeRule.waitForIdle()

        // "dog" sits in the middle of the page, well inside the cropped window.
        longPressOnRegion("paged_text_overlay_1", page.currentRegion, letter(17))
        waitFor { vm.uiState.value.selectedText == "dog" }
        awaitTag("reader_selection_toolbar")
        composeRule.onNodeWithTag("selection_highlight_green").performClick()
        waitFor { vm.uiState.value.quotesAndNotes.isNotEmpty() && vm.uiState.value.activeSelection == null }

        // The highlight keeps the page's own fractions, not the cropped window's.
        val saved = vm.uiState.value.quotesAndNotes.single()
        assertEquals("dog", saved.quotedText)
        assertEquals(1, saved.locator.page)
        assertEquals(13, saved.locator.charOffset)
        val rect = saved.rects.single()
        assertEquals(0.6f, rect.left, 0.02f)
        assertEquals(0.9f, rect.right, 0.02f)
        assertEquals(0.4f, rect.top, 0.02f)
        assertEquals(0.45f, rect.bottom, 0.02f)
        advanceTimeBy(1_100)
    }
}
