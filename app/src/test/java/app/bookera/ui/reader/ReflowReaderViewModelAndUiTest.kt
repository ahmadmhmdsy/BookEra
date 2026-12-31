package app.bookera.ui.reader

import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.bookera.core.contracts.BookFormat
import app.bookera.data.local.BookEraDatabase
import app.bookera.data.repository.AnnotationRepository
import app.bookera.data.repository.DefaultEngineRegistry
import app.bookera.data.repository.LibraryRepository
import app.bookera.data.repository.SettingsRepository
import app.bookera.domain.model.AnnotationKind
import app.bookera.domain.model.LibraryBook
import app.bookera.domain.model.PageTurnDirection
import app.bookera.engines.text.TxtDocumentEngine
import app.bookera.reader.reflow.BookSpanTarget
import app.bookera.reader.reflow.ReflowPaginator
import app.bookera.testsupport.CloseAppDataRule
import app.bookera.testsupport.ComposeUiDispatcherRule
import app.bookera.testsupport.InMemoryPreferencesDataStore
import app.bookera.testsupport.TestRuleOrder
import app.bookera.testsupport.accessibleLabel
import app.bookera.testsupport.clickableNodes
import app.bookera.testsupport.closeWhenIdle
import app.bookera.testsupport.containsNode
import app.bookera.testsupport.effectiveTraversalIndex
import app.bookera.testsupport.isClickable
import app.bookera.testsupport.orderedTraversalGroupFor
import app.bookera.testsupport.testTagOrNull
import app.bookera.testsupport.textLayoutResult
import app.bookera.testsupport.traversalIndexOrNull
import app.bookera.testsupport.walkSemantics
import app.bookera.ui.screens.reader.ReaderContentState
import app.bookera.ui.screens.reader.ReaderScreen
import app.bookera.ui.screens.reader.ReaderViewModel
import app.bookera.ui.screens.reader.accessibleText
import app.bookera.ui.screens.reader.visibleLinkAddress
import app.bookera.ui.screens.reader.TapZone
import app.bookera.ui.theme.BookEraTheme
import java.io.File
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReflowReaderViewModelAndUiTest {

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

    private suspend fun seedTxtBook(name: String, content: String, language: String? = null): LibraryBook {
        val file = File(tempFolder.newFolder(), name).apply { writeText(content, Charsets.UTF_8) }
        val hash = "hash_$name"
        val book = LibraryBook(
            uri = file.toURI().toString(),
            fileHash = hash,
            displayName = name,
            title = name.substringBeforeLast('.'),
            language = language,
            format = BookFormat.TXT,
            fileSizeBytes = file.length()
        )
        libraryRepository.insertBook(book)
        return book
    }

    private suspend fun awaitReady(
        vm: ReaderViewModel,
        predicate: (ReaderContentState.Ready) -> Boolean = { true }
    ): ReaderContentState.Ready {
        val deadline = System.currentTimeMillis() + 5_000L
        while (System.currentTimeMillis() < deadline) {
            testDispatcher.scheduler.advanceUntilIdle()
            val state = vm.uiState.value.contentState
            if (state is ReaderContentState.Ready && !state.isLoadingUnit && predicate(state)) {
                return state
            }
            Thread.sleep(15)
        }
        throw AssertionError("Timed out waiting for ReaderContentState.Ready; current=${vm.uiState.value.contentState}")
    }

    private suspend fun <T> awaitCondition(
        timeoutMs: Long = 5_000L,
        block: suspend () -> T?
    ): T {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            testDispatcher.scheduler.advanceUntilIdle()
            val value = block()
            if (value != null) return value
            Thread.sleep(15)
        }
        throw AssertionError("Timed out waiting for non-null condition")
    }

    private fun createVm(
        key: String,
        fileHash: String,
        registry: DefaultEngineRegistry,
        debounceSaveDelayMs: Long = 1_000L,
        onLayoutStart: () -> Unit = {}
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
                    // The view model asks for the typeface right before it lays a chapter out.
                    typefaceProvider = {
                        onLayoutStart()
                        Typeface.SERIF
                    },
                    paginator = ReflowPaginator(),
                    debounceSaveDelayMs = debounceSaveDelayMs
                ) as T
            }
        }
        return androidx.lifecycle.ViewModelProvider(viewModelStore, factory)[key, ReaderViewModel::class.java]
    }

    @Test
    fun `tap zones follow book language RTL or LTR, debounces progress save by 1s, saves on pause, and preserves charOffset across font size change`() = runTest(testDispatcher) {
        val longBody = (1..30).joinToString("\n\n") { idx ->
            "Paragraph $idx: Careful reading requires steady margins and reliable locators that survive font changes across sessions."
        }
        val book = seedTxtBook("english_story.txt", "Chapter 1: Start\n\n$longBody", language = "en")
        val registry = DefaultEngineRegistry(listOf(TxtDocumentEngine(context)))

        val vm = createVm("vm_1", book.fileHash, registry)
        vm.updateViewport(720, 960, 2f, 2f)

        val initialReady = awaitReady(vm) { it.totalPagesInUnit >= 3 }
        assertFalse(initialReady.isRtlPageTurn)
        assertTrue(initialReady.totalPagesInUnit >= 3)
        assertTrue(vm.uiState.value.areBarsVisible)

        // Center tap toggles bars
        vm.onTapZone(TapZone.CENTER)
        assertFalse(vm.uiState.value.areBarsVisible)
        vm.onTapZone(TapZone.CENTER)
        assertTrue(vm.uiState.value.areBarsVisible)

        // LTR right tap advances page; progress is NOT saved before 1000ms
        vm.onTapZone(TapZone.RIGHT)
        advanceTimeBy(500)
        assertEquals(
            null,
            kotlinx.coroutines.runBlocking { libraryRepository.getReadingProgress(book.fileHash) }
        )

        // After 1000ms debounce, Locator with ~32 chars before and after is saved
        advanceTimeBy(600)
        val savedAfterTap = awaitCondition { libraryRepository.getReadingProgress(book.fileHash) }
        val savedCharOffset = savedAfterTap.locator.charOffset ?: 0
        assertTrue(savedCharOffset > 0)
        assertTrue((savedAfterTap.locator.textBefore?.length ?: 0) in 1..32)
        assertTrue((savedAfterTap.locator.textAfter?.length ?: 0) in 1..32)

        // Advance another page and pause immediately -> saves without waiting 1s
        vm.onTapZone(TapZone.RIGHT)
        vm.onPause()
        val savedOnPause = awaitCondition {
            libraryRepository.getReadingProgress(book.fileHash)
                ?.takeIf { (it.locator.charOffset ?: 0) > savedCharOffset }
        }
        val pauseOffset = savedOnPause.locator.charOffset ?: 0
        assertTrue(pauseOffset > savedCharOffset)

        // Change font size dramatically and re-open book: same charOffset must stay on screen
        settingsRepository.setFontSizeSp(28f)
        awaitCondition {
            if (vm.uiState.value.settings.fontSizeSp == 28f) Unit else null
        }

        val reopenedVm = createVm("vm_2", book.fileHash, registry)
        reopenedVm.updateViewport(720, 960, 2f, 2f)

        val reopenedReady = awaitReady(reopenedVm)
        val activePage = reopenedReady.paginatedUnit!!.pages[reopenedReady.currentPageInUnit]
        assertTrue(
            "Restored charOffset $pauseOffset must stay on screen [${activePage.startCharOffset}, ${activePage.endCharOffset}]",
            pauseOffset in activePage.startCharOffset..activePage.endCharOffset
        )

        // Also test RTL override: from current page (> 0), RIGHT goes backward and LEFT goes forward
        reopenedVm.setPageTurnDirection(PageTurnDirection.RTL)
        val rtlReady = awaitReady(reopenedVm) { it.isRtlPageTurn }
        assertTrue(rtlReady.isRtlPageTurn)
        val initialRtlPage = rtlReady.currentPageInUnit
        assertTrue("Expected reopened page > 0 to test RTL turn", initialRtlPage > 0)
        reopenedVm.onTapZone(TapZone.RIGHT) // In RTL, right tap turns backward
        val afterRightTap = awaitReady(reopenedVm) { it.currentPageInUnit == initialRtlPage - 1 }
        assertEquals(initialRtlPage - 1, afterRightTap.currentPageInUnit)
        reopenedVm.onTapZone(TapZone.LEFT) // In RTL, left tap turns forward
        val afterLeftTap = awaitReady(reopenedVm) { it.currentPageInUnit == initialRtlPage }
        assertEquals(initialRtlPage, afterLeftTap.currentPageInUnit)

        // Flush the pending debounced save
        advanceTimeBy(1_100)
    }

    @Test
    fun `reader screen displays bottom bar chapter title, page X of Y in chapter, total percent, slider, and top bar actions`() = runTest(testDispatcher) {
        val body = (1..12).joinToString("\n\n") { idx ->
            "Paragraph $idx: Calm serif typography on warm paper surfaces makes extended reading comfortable."
        }
        val book = seedTxtBook("ui_book.txt", "Chapter 1: Opening\n\n$body", language = "en")
        val registry = DefaultEngineRegistry(listOf(TxtDocumentEngine(context)))
        val vm = createVm("vm_ui", book.fileHash, registry)
        vm.updateViewport(720, 960, 2f, 2f)
        awaitReady(vm)

        composeRule.setContent {
            BookEraTheme {
                ReaderScreen(
                    viewModel = vm,
                    onNavigateBack = {}
                )
            }
        }
        composeRule.waitUntil(5_000L) {
            vm.uiState.value.contentState is ReaderContentState.Ready
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("reader_back_button").assertIsDisplayed()
        composeRule.onNodeWithTag("reader_overflow_button").assertIsDisplayed()
        composeRule.onNodeWithTag("reader_bottom_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("reader_progress_slider").assertIsDisplayed()
        composeRule.onNodeWithTag("reader_total_percent").assertIsDisplayed()
        composeRule.onNodeWithTag("reader_chapter_title").assertIsDisplayed()

        // Compact top bar keeps reader actions in the overflow menu.
        composeRule.onNodeWithTag("reader_overflow_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reader_toc_button").assertIsDisplayed()
        composeRule.onNodeWithTag("reader_read_aloud_button").assertIsDisplayed()
        composeRule.onNodeWithTag("reader_search_button").assertIsDisplayed()
        composeRule.onNodeWithTag("reader_bookmarks_button").assertIsDisplayed()
        composeRule.onNodeWithTag("reader_settings_button").assertIsDisplayed()
    }

    @Test
    fun `closing and immediately reopening preserves chapter, page, and charOffset in both paged and continuous scroll modes`() = runTest(testDispatcher) {
        val chapter1Body = (1..20).joinToString("\n\n") { idx ->
            "Opening chapter paragraph $idx: Quiet steady margins and reliable locators across sessions."
        }
        val chapter2Body = (1..25).joinToString("\n\n") { idx ->
            "Second chapter paragraph $idx: Returning to the exact same page after closing the book."
        }
        val book = seedTxtBook(
            name = "two_chapters.txt",
            content = "Chapter 1: First\n\n$chapter1Body\n\nChapter 2: Second\n\n$chapter2Body",
            language = "en"
        )
        val registry = DefaultEngineRegistry(listOf(TxtDocumentEngine(context)))

        // Open, jump to Chapter 2 and advance one page, then close immediately via onPause without waiting 1s
        val vm1 = createVm("close_reopen_1", book.fileHash, registry)
        vm1.updateViewport(720, 960, 2f, 2f)
        awaitReady(vm1)

        vm1.selectUnit(1)
        val ch2Initial = awaitReady(vm1) { it.currentUnitIndex == 1 && it.totalPagesInUnit >= 2 }
        assertEquals(0, ch2Initial.currentPageInUnit)

        vm1.onTapZone(TapZone.RIGHT)
        val ch2Page1 = awaitReady(vm1) { it.currentUnitIndex == 1 && it.currentPageInUnit == 1 }
        val savedOffset = ch2Page1.currentCharOffset
        assertTrue(savedOffset > 0)

        // Immediate pause & reopen (simulating quick Back -> reopen)
        vm1.onPause()
        val vm2 = createVm("close_reopen_2", book.fileHash, registry)
        vm2.updateViewport(720, 960, 2f, 2f)
        val reopenedPaged = awaitReady(vm2) { it.currentUnitIndex == 1 }
        assertEquals(1, reopenedPaged.currentUnitIndex)
        assertEquals(1, reopenedPaged.currentPageInUnit)
        assertEquals(savedOffset, reopenedPaged.currentCharOffset)

        // Now enable continuous scroll mode, close & reopen inside ReaderScreen, and ensure scroll viewer does NOT reset to 0
        settingsRepository.setContinuousScroll(true)
        awaitCondition { if (vm2.uiState.value.settings.continuousScroll) Unit else null }
        vm2.onPause()

        val vm3 = createVm("close_reopen_scroll", book.fileHash, registry)
        vm3.updateViewport(720, 960, 2f, 2f)
        awaitReady(vm3) { it.currentUnitIndex == 1 && it.currentPageInUnit == 1 }

        composeRule.setContent {
            BookEraTheme {
                ReaderScreen(
                    viewModel = vm3,
                    onNavigateBack = {}
                )
            }
        }
        composeRule.waitForIdle()
        advanceTimeBy(1_200)
        advanceUntilIdle()

        val afterScrollMount = awaitReady(vm3)
        assertEquals(1, afterScrollMount.currentUnitIndex)
        assertEquals(1, afterScrollMount.currentPageInUnit)
        assertEquals(savedOffset, afterScrollMount.currentCharOffset)

    }

    @Test
    fun `tapping footnote opens bottom sheet without leaving page, Go to note and TOC push history and show Back chip for 10s`() = runTest(testDispatcher) {
        val fb2File = File(tempFolder.newFolder(), "notes_and_toc.fb2").apply {
            writeBytes(app.bookera.data.debug.SampleDocumentGenerator.generateFb2Bytes())
        }
        val book = LibraryBook(
            uri = fb2File.toURI().toString(),
            fileHash = "hash_fb2_notes_history",
            displayName = fb2File.name,
            title = "FB2 Notes Book",
            language = "en",
            format = BookFormat.FB2,
            fileSizeBytes = fb2File.length()
        )
        libraryRepository.insertBook(book)
        val registry = DefaultEngineRegistry(
            listOf(app.bookera.engines.fb2.Fb2DocumentEngine(context))
        )

        val vm = createVm("vm_footnotes_history", book.fileHash, registry)
        vm.updateViewport(720, 960, 2f, 2f)
        val startReady = awaitReady(vm) { it.toc.size >= 2 }

        composeRule.setContent {
            BookEraTheme {
                ReaderScreen(
                    viewModel = vm,
                    onNavigateBack = {}
                )
            }
        }
        composeRule.waitForIdle()

        // 1. Tap footnote reference -> opens bottom sheet without jumping away from current page
        vm.onInteractiveSpanTap(app.bookera.reader.reflow.BookSpanTarget(footnoteRefId = "note1"))
        advanceUntilIdle()
        composeRule.waitForIdle()

        val activeFootnote = vm.uiState.value.activeFootnote
        assertNotNull(activeFootnote)
        assertEquals("note1", activeFootnote!!.id)
        assertEquals(startReady.currentUnitIndex, (vm.uiState.value.contentState as ReaderContentState.Ready).currentUnitIndex)
        assertEquals(startReady.currentCharOffset, (vm.uiState.value.contentState as ReaderContentState.Ready).currentCharOffset)
        composeRule.onNodeWithTag("reader_footnote_sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("footnote_go_to_note_button").assertIsDisplayed()

        // 2. Tap "Go to note" -> jumps to note and shows Back chip for 10 seconds
        vm.goToFootnote()
        testDispatcher.scheduler.runCurrent()
        val atNoteReady = vm.uiState.value.contentState as ReaderContentState.Ready
        assertTrue(atNoteReady.currentCharOffset != startReady.currentCharOffset || atNoteReady.currentUnitIndex != startReady.currentUnitIndex)
        assertTrue(vm.uiState.value.canNavigateBackInHistory)
        assertTrue(vm.uiState.value.isBackChipVisible)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reader_history_back_chip").assertIsDisplayed()

        // Chip remains visible at 9s and auto-hides after 10s
        advanceTimeBy(9_000)
        testDispatcher.scheduler.runCurrent()
        assertTrue(vm.uiState.value.isBackChipVisible)

        advanceTimeBy(1_500)
        testDispatcher.scheduler.runCurrent()
        assertFalse(vm.uiState.value.isBackChipVisible)
        assertTrue(vm.uiState.value.canNavigateBackInHistory)

        // Back navigates back to exact prior position and clears history stack
        assertTrue(vm.navigateBackInHistory())
        val restoredFromNote = awaitReady(vm) {
            it.currentUnitIndex == startReady.currentUnitIndex && it.currentCharOffset == startReady.currentCharOffset
        }
        assertEquals(startReady.currentCharOffset, restoredFromNote.currentCharOffset)
        assertFalse(vm.uiState.value.canNavigateBackInHistory)

        // 3. Follow a TOC entry (unit 1) -> pushes history and shows Back chip again
        val secondToc = atNoteReady.toc[1]
        vm.selectTocEntry(secondToc)
        val deadline = System.currentTimeMillis() + 5_000L
        while (System.currentTimeMillis() < deadline) {
            testDispatcher.scheduler.runCurrent()
            val cur = vm.uiState.value.contentState
            if (cur is ReaderContentState.Ready && !cur.isLoadingUnit && cur.currentUnitIndex == 1) {
                break
            }
            Thread.sleep(15)
        }
        val atSecondChapter = vm.uiState.value.contentState as ReaderContentState.Ready
        assertEquals(1, atSecondChapter.currentUnitIndex)
        assertTrue(vm.uiState.value.canNavigateBackInHistory)
        assertTrue(vm.uiState.value.isBackChipVisible)

        // Return via history
        assertTrue(vm.navigateBackInHistory())
        awaitReady(vm) { it.currentUnitIndex == startReady.currentUnitIndex && it.currentCharOffset == startReady.currentCharOffset }
        assertFalse(vm.uiState.value.canNavigateBackInHistory)

    }

    @Test
    @Config(sdk = [36], qualifiers = "w360dp-h800dp")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `compact reader top bar fits the title over two lines and moves actions into overflow at 360dp`() = runTest(testDispatcher) {
        val body = (1..12).joinToString("\n\n") { idx ->
            "Paragraph $idx: Calm serif typography on warm paper surfaces makes extended reading comfortable."
        }
        val longTitle = "compact_reader_book_with_a_title_that_needs_two_lines"
        val book = seedTxtBook("$longTitle.txt", "Chapter 1: Opening\n\n$body", language = "en")
        val registry = DefaultEngineRegistry(listOf(TxtDocumentEngine(context)))
        val vm = createVm("vm_compact_bar", book.fileHash, registry)
        vm.updateViewport(720, 960, 2f, 2f)
        awaitReady(vm)

        composeRule.setContent {
            BookEraTheme {
                ReaderScreen(viewModel = vm, onNavigateBack = {})
            }
        }
        composeRule.waitUntil(5_000L) { vm.uiState.value.contentState is ReaderContentState.Ready }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("reader_top_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("reader_back_button").assertIsDisplayed()
        composeRule.onNodeWithTag("reader_top_bar_title")
            .assertIsDisplayed()
            .assertTextEquals(longTitle)
        val titleLayout = composeRule.onNodeWithTag("reader_top_bar_title").textLayoutResult()
        assertFalse("reader title should not be clipped at 360dp", titleLayout.hasVisualOverflow)
        assertTrue("compact reader title should wrap to two lines", titleLayout.lineCount >= 2)
        composeRule.onNodeWithTag("reader_settings_button").assertDoesNotExist()

        composeRule.onNodeWithTag("reader_overflow_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reader_toc_button").assertIsDisplayed()
        composeRule.onNodeWithTag("reader_read_aloud_button").assertIsDisplayed()
        composeRule.onNodeWithTag("reader_search_button").assertIsDisplayed()
        composeRule.onNodeWithTag("reader_bookmarks_button").assertIsDisplayed()
        composeRule.onNodeWithTag("reader_settings_button").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [36], qualifiers = "w600dp-h900dp")
    fun `wide reader top bar keeps all five actions visible without overflow`() = runTest(testDispatcher) {
        val body = (1..12).joinToString("\n\n") { idx ->
            "Paragraph $idx: Calm serif typography on warm paper surfaces makes extended reading comfortable."
        }
        val book = seedTxtBook("wide_book.txt", "Chapter 1: Opening\n\n$body", language = "en")
        val registry = DefaultEngineRegistry(listOf(TxtDocumentEngine(context)))
        val vm = createVm("vm_wide_bar", book.fileHash, registry)
        vm.updateViewport(1200, 1800, 2f, 2f)
        awaitReady(vm)

        composeRule.setContent {
            BookEraTheme {
                ReaderScreen(viewModel = vm, onNavigateBack = {})
            }
        }
        composeRule.waitUntil(5_000L) { vm.uiState.value.contentState is ReaderContentState.Ready }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("reader_back_button").assertIsDisplayed()
        composeRule.onNodeWithTag("reader_toc_button").assertIsDisplayed()
        composeRule.onNodeWithTag("reader_read_aloud_button").assertIsDisplayed()
        composeRule.onNodeWithTag("reader_search_button").assertIsDisplayed()
        composeRule.onNodeWithTag("reader_bookmarks_button").assertIsDisplayed()
        composeRule.onNodeWithTag("reader_settings_button").assertIsDisplayed()
        composeRule.onNodeWithTag("reader_overflow_button").assertDoesNotExist()
        composeRule.onNodeWithTag("reader_top_bar_subtitle").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [36], qualifiers = "w360dp-h800dp")
    fun `selection toolbar sits below the compact top bar and keeps Note unclipped at 360dp`() = runTest(testDispatcher) {
        val body = (1..12).joinToString("\n\n") { idx ->
            "Paragraph $idx: Calm serif typography on warm paper surfaces makes extended reading comfortable."
        }
        val book = seedTxtBook("selection_chrome.txt", "Chapter 1: Opening\n\n$body", language = "en")
        val registry = DefaultEngineRegistry(listOf(TxtDocumentEngine(context)))
        val vm = createVm("vm_selection_chrome", book.fileHash, registry)
        vm.updateViewport(720, 960, 2f, 2f)
        val ready = awaitReady(vm)

        composeRule.setContent {
            BookEraTheme {
                ReaderScreen(viewModel = vm, onNavigateBack = {})
            }
        }
        composeRule.waitUntil(5_000L) { vm.uiState.value.contentState is ReaderContentState.Ready }
        composeRule.waitForIdle()

        val targetOffset = (ready.paginatedUnit?.pages?.firstOrNull()?.startCharOffset ?: 0) + 5
        vm.onLongPressAtCharOffset(targetOffset)
        composeRule.waitForIdle()
        testDispatcher.scheduler.runCurrent()
        composeRule.waitUntil(5_000L) {
            composeRule.onAllNodes(hasTestTag("reader_selection_toolbar")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("reader_selection_toolbar").assertIsDisplayed()
        val topBarBottom = composeRule.onNodeWithTag("reader_top_bar").fetchSemanticsNode().boundsInRoot.bottom
        val toolbarBounds = composeRule.onNodeWithTag("reader_selection_toolbar").fetchSemanticsNode().boundsInRoot
        assertTrue(
            "selection toolbar should sit below the reader top bar (barBottom=$topBarBottom, toolbarTop=${toolbarBounds.top})",
            toolbarBounds.top >= topBarBottom
        )
        composeRule.onNodeWithTag("selection_action_note").assertIsDisplayed()
        val noteLayout = composeRule.onNodeWithText("Note", useUnmergedTree = true).textLayoutResult()
        assertFalse("Note action label should not be ellipsized at 360dp", noteLayout.isLineEllipsized(0))
    }


    @Test
    @Config(sdk = [36], qualifiers = "w360dp-h800dp", fontScale = 2.0f)
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `compact reader top bar and chapter title stay unclipped at 200 percent font scale`() = runTest(testDispatcher) {
        val body = (1..30).joinToString("\n\n") { idx ->
            "Paragraph $idx: Calm serif typography on warm paper surfaces makes extended reading comfortable at any text size."
        }
        val book = seedTxtBook("Reader Title Wraps Over Lines.txt", "Chapter 1: Longer Title\n\n$body", language = "en")
        val registry = DefaultEngineRegistry(listOf(TxtDocumentEngine(context)))
        val vm = createVm("vm_large_font", book.fileHash, registry)
        vm.updateViewport(720, 960, 2f, 2f)
        awaitReady(vm) { it.totalPagesInUnit >= 2 }

        composeRule.setContent {
            BookEraTheme {
                ReaderScreen(viewModel = vm, onNavigateBack = {})
            }
        }
        composeRule.waitUntil(5_000L) { vm.uiState.value.contentState is ReaderContentState.Ready }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("reader_top_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("reader_back_button").assertIsDisplayed()
        composeRule.onNodeWithTag("reader_top_bar_title")
            .assertIsDisplayed()
            .assertTextEquals("Reader Title Wraps Over Lines")
        val titleLayout = composeRule.onNodeWithTag("reader_top_bar_title").textLayoutResult()
        assertFalse("reader title should not clip at 200% font scale", titleLayout.hasVisualOverflow)
        assertTrue("2x reader title should wrap to at most three lines", titleLayout.lineCount in 2..3)
        assertTrue("2x reader title should wrap beyond one line", titleLayout.lineCount > 1)
        val barBounds = composeRule.onNodeWithTag("reader_top_bar").fetchSemanticsNode().boundsInRoot
        val titleBounds = composeRule.onNodeWithTag("reader_top_bar_title").fetchSemanticsNode().boundsInRoot
        assertTrue(
            "reader title should stay inside the top bar at 200% (bar=$barBounds, title=$titleBounds)",
            titleBounds.top >= barBounds.top - 1f && titleBounds.bottom <= barBounds.bottom + 1f
        )
        composeRule.onNodeWithTag("reader_top_bar_subtitle").assertDoesNotExist()

        composeRule.onNodeWithTag("reader_chapter_title").assertIsDisplayed()
        val chapterLayout = composeRule.onNodeWithTag("reader_chapter_title").textLayoutResult()
        assertFalse("chapter title should not clip at 200% font scale", chapterLayout.hasVisualOverflow)
        assertTrue("chapter title should use at most two lines at 200%", chapterLayout.lineCount <= 2)
    }

    @Test
    @Config(sdk = [36], qualifiers = "w360dp-h800dp")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `reflow page exposes readable text and page actions to TalkBack`() = runTest(testDispatcher) {
        val body = (1..30).joinToString("\n\n") { idx ->
            "Paragraph $idx: Careful reading requires steady margins and reliable locators that survive font changes across sessions."
        }
        val book = seedTxtBook("talkback_pages.txt", "Chapter 1: Opening\n\n$body", language = "en")
        val registry = DefaultEngineRegistry(listOf(TxtDocumentEngine(context)))
        val vm = createVm("vm_talkback_pages", book.fileHash, registry)
        vm.updateViewport(720, 960, 2f, 2f)
        awaitReady(vm) { it.totalPagesInUnit >= 3 }

        composeRule.setContent {
            BookEraTheme {
                ReaderScreen(viewModel = vm, onNavigateBack = {})
            }
        }
        composeRule.waitUntil(5_000L) { vm.uiState.value.contentState is ReaderContentState.Ready }
        composeRule.waitForIdle()

        fun pageDescription(): String =
            composeRule.onNodeWithTag("reader_reflow_paged_canvas")
                .fetchSemanticsNode()
                .config[SemanticsProperties.ContentDescription]
                .joinToString(" ")

        // Wait until the canvas description matches the page the paginator currently shows
        // (the first layout may re-paginate once the screen reports its real size).
        composeRule.waitUntil(5_000L) {
            runCatching {
                val ready = vm.uiState.value.contentState as? ReaderContentState.Ready ?: return@waitUntil false
                val page = ready.paginatedUnit?.pages?.getOrNull(ready.currentPageInUnit) ?: return@waitUntil false
                val expected = "Page 1 of ${ready.paginatedUnit.pageCount}. ${page.accessibleText()}"
                pageDescription() == expected && expected.contains("Chapter 1")
            }.getOrDefault(false)
        }
        val firstDescription = pageDescription()
        assertTrue("page description should include the page's text: $firstDescription", firstDescription.contains("Chapter 1"))
        assertTrue("page description should start with the page number", firstDescription.startsWith("Page 1 of "))

        val pageNode = composeRule.onNodeWithTag("reader_reflow_paged_canvas").fetchSemanticsNode()
        val actions = pageNode.config[SemanticsActions.CustomActions]
        assertTrue("page should expose a Next page custom action", actions.any { it.label == "Next page" })
        assertTrue("page should expose a Previous page custom action", actions.any { it.label == "Previous page" })
        assertFalse(
            "Previous page action should report failure on the first page",
            actions.first { it.label == "Previous page" }.action()
        )

        assertTrue("Next page action should report success", actions.first { it.label == "Next page" }.action())
        composeRule.waitForIdle()
        testDispatcher.scheduler.runCurrent()
        composeRule.waitUntil(5_000L) {
            (vm.uiState.value.contentState as? ReaderContentState.Ready)?.currentPageInUnit == 1
        }
        composeRule.waitForIdle()
        composeRule.waitUntil(5_000L) { pageDescription().startsWith("Page 2 of ") }
        val secondNode = composeRule.onNodeWithTag("reader_reflow_paged_canvas").fetchSemanticsNode()
        assertTrue(
            "Previous page action should succeed on the second page",
            secondNode.config[SemanticsActions.CustomActions].first { it.label == "Previous page" }.action()
        )
        composeRule.waitForIdle()
        testDispatcher.scheduler.runCurrent()
        composeRule.waitUntil(5_000L) {
            (vm.uiState.value.contentState as? ReaderContentState.Ready)?.currentPageInUnit == 0
        }
        composeRule.waitForIdle()
        composeRule.waitUntil(5_000L) { pageDescription().startsWith("Page 1 of ") }
    }

    @Test
    @Config(sdk = [36], qualifiers = "w360dp-h800dp")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `continuous scroll pages expose their text and selection action to TalkBack`() = runTest(testDispatcher) {
        val body = (1..10).joinToString("\n\n") { idx ->
            "Paragraph ${idx}: Continuous scrolling keeps every page reachable and readable with TalkBack."
        }
        val book = seedTxtBook("talkback_continuous.txt", "Chapter 1: Opening\n\n$body", language = "en")
        settingsRepository.setContinuousScroll(true)
        val registry = DefaultEngineRegistry(listOf(TxtDocumentEngine(context)))
        val vm = createVm("vm_talkback_continuous", book.fileHash, registry)
        vm.updateViewport(720, 960, 2f, 2f)
        awaitReady(vm)

        composeRule.setContent {
            BookEraTheme {
                ReaderScreen(viewModel = vm, onNavigateBack = {})
            }
        }
        composeRule.waitUntil(5_000L) { vm.uiState.value.contentState is ReaderContentState.Ready }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reader_reflow_continuous_scroll").assertIsDisplayed()

        val root = composeRule.onRoot(useUnmergedTree = true).fetchSemanticsNode()
        val pageNode = root.walkSemantics().first { node ->
            node.config.contains(SemanticsProperties.ContentDescription) &&
                node.config[SemanticsProperties.ContentDescription].any { it.startsWith("Page 1 of ") }
        }
        val description = pageNode.config[SemanticsProperties.ContentDescription].joinToString(" ")
        assertTrue("continuous page description should start with the page number: $description", description.startsWith("Page 1 of "))
        assertTrue("continuous page description should include chapter text: $description", description.contains("Chapter 1"))
        assertTrue("continuous page description should include page text: $description", description.contains("Paragraph 1:"))

        val onLongClick = pageNode.config[SemanticsActions.OnLongClick].action
        assertNotNull("continuous page should expose a long-click selection action", onLongClick)
        assertTrue("continuous page long-click should select text", onLongClick!!.invoke())
        composeRule.waitForIdle()
        testDispatcher.scheduler.runCurrent()
        composeRule.waitUntil(5_000L) { vm.uiState.value.selectedText.isNotBlank() }
        assertTrue(
            "continuous long-click should select a word, was '${vm.uiState.value.selectedText}'",
            vm.uiState.value.selectedText.isNotBlank()
        )
    }

    @Test
    @Config(sdk = [36], qualifiers = "w360dp-h800dp")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `TalkBack long press on a reflow page selects text and saves a highlight`() = runTest(testDispatcher) {
        val text = "Chapter 1: Accessibility\n\nDeep focus illuminates quiet passages in classic literature across ages."
        val book = seedTxtBook("talkback_select.txt", text, language = "en")
        val registry = DefaultEngineRegistry(listOf(TxtDocumentEngine(context)))
        val vm = createVm("vm_talkback_select", book.fileHash, registry)
        vm.updateViewport(720, 960, 2f, 2f)
        awaitReady(vm)

        composeRule.setContent {
            BookEraTheme {
                ReaderScreen(viewModel = vm, onNavigateBack = {})
            }
        }
        composeRule.waitUntil(5_000L) { vm.uiState.value.contentState is ReaderContentState.Ready }
        composeRule.waitForIdle()

        val onLongClick = composeRule.onNodeWithTag("reader_reflow_paged_canvas")
            .fetchSemanticsNode()
            .config[SemanticsActions.OnLongClick]
            .action
        assertNotNull("page should expose a long-click selection action", onLongClick)
        assertTrue(onLongClick!!.invoke())
        composeRule.waitForIdle()
        testDispatcher.scheduler.runCurrent()
        composeRule.waitUntil(5_000L) { vm.uiState.value.selectedText.isNotBlank() }
        val selected = vm.uiState.value.selectedText
        assertTrue("long click should select the word nearest the page center, was '$selected'", selected.isNotBlank())

        composeRule.waitUntil(5_000L) {
            composeRule.onAllNodes(hasTestTag("reader_selection_toolbar")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()

        // The selection toolbar enters the TalkBack order after the page and before bottom chrome.
        val toolbarRoot = composeRule.onRoot(useUnmergedTree = true).fetchSemanticsNode()
        val selectionGroup = toolbarRoot.orderedTraversalGroupFor("selection_highlight_yellow")
        assertEquals("selection toolbar should follow the page", 3f, selectionGroup.traversalIndexOrNull())
        val toolbarClickables = selectionGroup.walkSemantics().filter { it.isClickable() }
        assertTrue("selection toolbar should expose clickable actions", toolbarClickables.isNotEmpty())
        toolbarClickables.forEach { node ->
            assertTrue(
                "toolbar action '${node.testTagOrNull()}' should belong to the selection group",
                selectionGroup.containsNode(node)
            )
            assertEquals(
                "toolbar action '${node.testTagOrNull()}' should inherit the selection traversal index",
                3f,
                node.effectiveTraversalIndex()
            )
        }
        composeRule.onNodeWithTag("selection_highlight_yellow").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        testDispatcher.scheduler.runCurrent()
        val saved = awaitCondition { vm.uiState.value.quotesAndNotes.firstOrNull() }
        assertEquals(AnnotationKind.HIGHLIGHT, saved.kind)
        assertEquals("highlight should cover the TalkBack-selected word", selected, saved.quotedText)
        assertTrue(vm.uiState.value.currentUnitHighlights.isNotEmpty())
    }

    @Test
    @Config(sdk = [36], qualifiers = "w360dp-h800dp")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `reader chrome exposes TalkBack labels and orders top bar before page and bottom bar`() = runTest(testDispatcher) {
        val body = (1..12).joinToString("\n\n") { idx ->
            "Paragraph $idx: Calm serif typography on warm paper surfaces makes extended reading comfortable."
        }
        val book = seedTxtBook("talkback_chrome.txt", "Chapter 1: Opening\n\n$body", language = "en")
        val registry = DefaultEngineRegistry(listOf(TxtDocumentEngine(context)))
        val vm = createVm("vm_talkback_chrome", book.fileHash, registry)
        vm.updateViewport(720, 960, 2f, 2f)
        awaitReady(vm)

        composeRule.setContent {
            BookEraTheme {
                ReaderScreen(viewModel = vm, onNavigateBack = {})
            }
        }
        composeRule.waitUntil(5_000L) { vm.uiState.value.contentState is ReaderContentState.Ready }
        composeRule.waitForIdle()

        val root = composeRule.onRoot(useUnmergedTree = false).fetchSemanticsNode()
        val unlabeled = root.clickableNodes().filter { it.accessibleLabel().isBlank() }
        assertTrue(
            "Clickable reader controls without text or contentDescription: " +
                unlabeled.joinToString { "tag=${it.testTagOrNull()} bounds=${it.boundsInRoot}" },
            unlabeled.isEmpty()
        )

        // Compose sorts accessibility nodes by traversalIndex carried by ordered traversal groups;
        // SemanticsNode.children itself stays in layout order.
        val unmergedRoot = composeRule.onRoot(useUnmergedTree = true).fetchSemanticsNode()
        val topBarGroup = unmergedRoot.orderedTraversalGroupFor("reader_back_button")
        val pageGroup = unmergedRoot.orderedTraversalGroupFor("reader_reflow_paged_canvas")
        val bottomGroup = unmergedRoot.orderedTraversalGroupFor("reader_chapter_title")
        assertEquals("top bar should be the first TalkBack group", 0f, topBarGroup.traversalIndexOrNull())
        assertEquals("reader page should follow the top bar", 2f, pageGroup.traversalIndexOrNull())
        assertEquals("bottom chrome should follow the page", 4f, bottomGroup.traversalIndexOrNull())

        val clickables = unmergedRoot.clickableNodes()
        assertTrue("reader should expose clickable controls", clickables.isNotEmpty())
        clickables.forEach { node ->
            val expected = when {
                topBarGroup.containsNode(node) -> 0f
                pageGroup.containsNode(node) -> 2f
                bottomGroup.containsNode(node) -> 4f
                else -> null
            }
            assertNotNull(
                "clickable '${node.testTagOrNull()}' is outside the ordered reader groups",
                expected
            )
            assertEquals(
                "clickable '${node.testTagOrNull()}' should inherit its container's traversal index",
                expected,
                node.effectiveTraversalIndex()
            )
        }
    }

    private fun longChapter(number: Int): String = "Chapter $number: Part $number\n\n" +
        (1..30).joinToString("\n\n") { "Paragraph $it: steady margins and reliable locators survive every session of careful reading." }

    /** Creates a view model that runs [action] once, while the next chapter layout is in progress. */
    private inner class LayoutProbe(key: String, book: LibraryBook) {
        var action: (ReaderViewModel.() -> Unit)? = null
        val vm: ReaderViewModel = createVm(
            key = key,
            fileHash = book.fileHash,
            registry = DefaultEngineRegistry(listOf(TxtDocumentEngine(context))),
            onLayoutStart = { runAction() }
        )

        private fun runAction() {
            val current = action ?: return
            action = null
            current(vm)
        }
    }

    @Test
    fun `next while the first chapter is still being laid out stays in the first chapter`() = runTest(testDispatcher) {
        val book = seedTxtBook("early_next.txt", longChapter(1) + "\n\n" + longChapter(2), language = "en")
        val probe = LayoutProbe("early_next", book)
        probe.vm.updateViewport(720, 960, 2f, 2f)
        probe.action = { nextPage() }

        awaitReady(probe.vm)
        assertEquals("the early page turn must have happened", null, probe.action)
        advanceTimeBy(2_000)
        val ready = awaitReady(probe.vm)
        assertEquals(0, ready.currentUnitIndex)
        probe.vm.onPause()
        advanceUntilIdle()
        libraryRepository.awaitPendingProgressSaves()
        val saved = libraryRepository.getReadingProgress(book.fileHash)
        assertEquals("the saved position must still be the start of the book", 0.0, saved?.locator?.totalProgression ?: 0.0, 0.0)

        probe.vm.nextPage()
        val turned = awaitReady(probe.vm)
        assertEquals(0, turned.currentUnitIndex)
        assertEquals(1, turned.currentPageInUnit)
    }

    @Test
    fun `next before pages are counted for the real screen stays in the first chapter`() = runTest(testDispatcher) {
        val book = seedTxtBook("provisional.txt", longChapter(1) + "\n\n" + longChapter(2), language = "en")
        val vm = LayoutProbe("provisional", book).vm
        vm.updateViewport(4_000, 12_000, 2f, 2f)
        assertEquals(1, awaitReady(vm).totalPagesInUnit)

        vm.updateViewport(720, 960, 2f, 2f)
        vm.nextPage()

        val ready = awaitReady(vm) { it.totalPagesInUnit > 1 }
        assertEquals(0, ready.currentUnitIndex)
    }

    @Test
    fun `page turns while another chapter loads do not skip a chapter`() = runTest(testDispatcher) {
        val book = seedTxtBook(
            "double_turn.txt",
            listOf(1, 2, 3).joinToString("\n\n") { longChapter(it) },
            language = "en"
        )
        val probe = LayoutProbe("double_turn", book)
        val vm = probe.vm
        vm.updateViewport(720, 960, 2f, 2f)
        val first = awaitReady(vm)
        vm.goToPageInUnit(first.totalPagesInUnit - 1)

        probe.action = { nextPage() }
        vm.nextPage()
        awaitCondition { if (probe.action == null) Unit else null }
        assertEquals(1, awaitReady(vm).currentUnitIndex)

        vm.selectUnit(2)
        awaitReady(vm) { it.currentUnitIndex == 2 }
        probe.action = { previousPage() }
        vm.previousPage()
        awaitCondition { if (probe.action == null) Unit else null }
        val back = awaitReady(vm)
        assertEquals(1, back.currentUnitIndex)
        assertEquals(back.totalPagesInUnit - 1, back.currentPageInUnit)
    }

    @Test
    fun `screen size change while a chapter is laid out keeps the loaded chapter details`() = runTest(testDispatcher) {
        val arabicBody = (1..30).joinToString("\n\n") { "الفقرة $it: القراءة المتأنية تحتاج إلى هوامش ثابتة ومواضع محفوظة بين الجلسات." }
        val book = seedTxtBook("resize.txt", "الفصل 1: البداية\n\n$arabicBody\n\nالفصل 2: النهاية\n\n$arabicBody")
        val probe = LayoutProbe("resize", book)
        val vm = probe.vm
        vm.updateViewport(1_080, 1_800, 2f, 2f)
        probe.action = { updateViewport(720, 960, 2f, 2f) }

        val first = awaitReady(vm)
        assertEquals(null, probe.action)
        assertTrue("Arabic book must turn pages right to left", first.isRtlContent && first.isRtlPageTurn)

        vm.selectUnit(1)
        awaitReady(vm) { it.currentUnitIndex == 1 }
        probe.action = { updateViewport(700, 900, 2f, 2f) }
        vm.previousPage()
        awaitCondition { if (probe.action == null) Unit else null }
        val back = awaitReady(vm)
        assertEquals(0, back.currentUnitIndex)
        assertEquals("previous must land on the last page", back.totalPagesInUnit - 1, back.currentPageInUnit)
        assertTrue(back.totalPagesInUnit > 1)

        vm.selectUnit(0)
        assertEquals("pages must be counted for the new size", awaitReady(vm).totalPagesInUnit, back.totalPagesInUnit)
    }

    private suspend fun showLinkReader(key: String): ReaderViewModel {
        val book = seedTxtBook("$key.txt", "A book with a link.")
        val vm = createVm(key, book.fileHash, DefaultEngineRegistry(listOf(TxtDocumentEngine(context))))
        vm.updateViewport(720, 960, 2f, 2f)
        awaitReady(vm)
        composeRule.setContent {
            BookEraTheme { ReaderScreen(viewModel = vm, onNavigateBack = {}) }
        }
        composeRule.waitForIdle()
        return vm
    }

    @Test
    fun `a web link opens another app only after the reader confirms`() = runTest(testDispatcher) {
        val application = shadowOf(context as Application)
        val vm = showLinkReader("vm_link_confirm")
        val link = "https://example.org/page?a=1"

        vm.onInteractiveSpanTap(BookSpanTarget(linkTarget = link))
        advanceUntilIdle()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reader_external_link_address").assertTextEquals(link)
        assertNull(application.nextStartedActivity)

        composeRule.onNodeWithTag("reader_external_link_cancel").performClick()
        advanceUntilIdle()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reader_external_link_dialog").assertDoesNotExist()
        assertNull(application.nextStartedActivity)

        vm.onInteractiveSpanTap(BookSpanTarget(linkTarget = link))
        advanceUntilIdle()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reader_external_link_open").performClick()
        advanceUntilIdle()
        composeRule.waitForIdle()
        val started = application.nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, started.action)
        assertEquals(link, started.dataString)
        composeRule.onNodeWithTag("reader_external_link_dialog").assertDoesNotExist()
    }

    @Test
    fun `web, mail and phone links ask first and other schemes are ignored`() = runTest(testDispatcher) {
        val vm = showLinkReader("vm_link_schemes")
        listOf("http://a.example", "HTTPS://a.example", "mailto:a@b.example", "tel:+123").forEach {
            vm.onInteractiveSpanTap(BookSpanTarget(linkTarget = " $it "))
            assertEquals(it, vm.uiState.value.pendingExternalLink)
            vm.dismissExternalLink()
        }
        listOf("javascript:alert(1)", "file:///sdcard/a.txt", "intent://x#Intent;end", "missing.xhtml").forEach {
            vm.onInteractiveSpanTap(BookSpanTarget(linkTarget = it))
            assertNull(it, vm.uiState.value.pendingExternalLink)
        }
    }

    @Test
    fun `a web link marked as a footnote still asks to open`() = runTest(testDispatcher) {
        val vm = showLinkReader("vm_link_sup")
        val link = "https://example.org/x"

        vm.onInteractiveSpanTap(BookSpanTarget(linkTarget = link, footnoteRefId = link))

        assertEquals(link, vm.uiState.value.pendingExternalLink)
        assertNull(vm.uiState.value.activeFootnote)
    }

    @Test
    fun `the confirmation shows characters that could disguise an address`() {
        assertEquals("https://a.example/\\u202Egpj", visibleLinkAddress("https://a.example/\u202Egpj"))
        assertEquals("https://a.example/كتاب", visibleLinkAddress("https://a.example/كتاب"))
    }

    @Test
    fun `a message appears when no app can open the link`() = runTest(testDispatcher) {
        shadowOf(context as Application).checkActivities(true)
        val vm = showLinkReader("vm_link_no_app")

        vm.onInteractiveSpanTap(BookSpanTarget(linkTarget = "tel:+123"))
        advanceUntilIdle()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reader_external_link_open").performClick()
        advanceUntilIdle()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Couldn't open a browser or app for this link.").assertIsDisplayed()
    }
}
