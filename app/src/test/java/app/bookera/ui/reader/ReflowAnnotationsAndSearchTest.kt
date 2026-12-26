package app.bookera.ui.reader

import android.content.Context
import android.graphics.Typeface
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onChild
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.bookera.core.contracts.BookFormat
import app.bookera.core.contracts.Locator
import app.bookera.data.local.BookEraDatabase
import app.bookera.data.repository.AnnotationRepository
import app.bookera.data.repository.DefaultEngineRegistry
import app.bookera.data.repository.LibraryRepository
import app.bookera.data.repository.SettingsRepository
import app.bookera.domain.model.AnnotationColorKey
import app.bookera.domain.model.AnnotationKind
import app.bookera.domain.model.BookAnnotation
import app.bookera.domain.model.LibraryBook
import app.bookera.domain.reader.ArabicTashkeelSearchFixture
import app.bookera.domain.reader.ReaderTextUtils
import app.bookera.engines.text.TxtDocumentEngine
import app.bookera.reader.reflow.ReflowPaginator
import app.bookera.testsupport.CloseAppDataRule
import app.bookera.testsupport.ComposeUiDispatcherRule
import app.bookera.testsupport.InMemoryPreferencesDataStore
import app.bookera.testsupport.TestRuleOrder
import app.bookera.testsupport.closeWhenIdle
import app.bookera.ui.screens.reader.ExternalTextActions
import app.bookera.ui.screens.reader.ReaderContentState
import app.bookera.ui.screens.reader.ReaderScreen
import app.bookera.ui.screens.reader.ReaderUiState
import app.bookera.ui.screens.reader.ReaderViewModel
import app.bookera.ui.theme.BookEraTheme
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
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
class ReflowAnnotationsAndSearchTest {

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

    private suspend fun seedTxtBook(
        file: File,
        hash: String,
        title: String,
        language: String? = "en"
    ): LibraryBook {
        val book = LibraryBook(
            uri = file.toURI().toString(),
            fileHash = hash,
            displayName = file.name,
            title = title,
            language = language,
            format = BookFormat.TXT,
            fileSizeBytes = file.length()
        )
        libraryRepository.insertBook(book)
        return book
    }

    private fun createVm(
        key: String,
        fileHash: String,
        registry: DefaultEngineRegistry
    ): ReaderViewModel {
        val factory = object : ViewModelProvider.Factory {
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
                    debounceSaveDelayMs = 1_000L
                ) as T
            }
        }
        return ViewModelProvider(viewModelStore, factory)[key, ReaderViewModel::class.java]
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
        throw AssertionError("Timed out waiting for ReaderContentState.Ready")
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
        throw AssertionError("Timed out waiting for condition")
    }

    private fun syncUi() {
        // ViewModel state is collected on Dispatchers.Main, which is the test dispatcher here.
        testDispatcher.scheduler.advanceUntilIdle()
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(500L)
        composeRule.waitForIdle()
    }

    private fun openReaderSearch() {
        // At 360dp the top bar keeps Search in the overflow menu.
        composeRule.onNodeWithTag("reader_overflow_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reader_search_button").performClick()
        syncUi()
        composeRule.onNodeWithTag("reader_search_input").assertIsDisplayed()
    }

    private fun awaitSearch(vm: ReaderViewModel, predicate: (ReaderUiState) -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000L
        while (System.currentTimeMillis() < deadline) {
            testDispatcher.scheduler.advanceUntilIdle()
            if (predicate(vm.uiState.value)) {
                composeRule.waitForIdle()
                return
            }
            Thread.sleep(15)
        }
        throw AssertionError("Timed out waiting for search state: ${vm.uiState.value}")
    }

    @Test
    fun `tashkeel toggle narrows only after submit, shows mode hints, and re-runs a submitted query`() = runTest(testDispatcher) {
        val fixtureContent = ArabicTashkeelSearchFixture.FORMS.joinToString("\n\n")
        val file = File(tempFolder.newFolder(), "tashkeel_fixture.txt").apply {
            writeText(fixtureContent, Charsets.UTF_8)
        }
        val book = seedTxtBook(file, "hash_tashkeel_ui", "بحث التشكيل", language = "ar")
        val registry = DefaultEngineRegistry(listOf(TxtDocumentEngine(context)))
        val vm = createVm("vm_tashkeel_ui", book.fileHash, registry)
        vm.updateViewport(720, 960, 2f, 2f)
        awaitReady(vm)

        composeRule.setContent {
            BookEraTheme {
                ReaderScreen(viewModel = vm, onNavigateBack = {})
            }
        }
        composeRule.waitForIdle()
        openReaderSearch()

        // Arabic content shows the toggle, off by default, with no hint until a query exists.
        composeRule.onNodeWithTag("reader_search_tashkeel_toggle").assertIsDisplayed()
        composeRule.onNodeWithTag("reader_search_tashkeel_toggle").assertIsOff()
        composeRule.onNodeWithTag("reader_search_tashkeel_narrow_hint").assertDoesNotExist()
        composeRule.onNodeWithTag("reader_search_tashkeel_ignored_hint").assertDoesNotExist()
        composeRule.onNodeWithTag("reader_search_no_results").assertDoesNotExist()

        // Typing an unvowelled query must not show the old false "No matches found".
        composeRule.onNodeWithTag("reader_search_input").performTextInput("كتب")
        syncUi()
        composeRule.onNodeWithTag("reader_search_no_results").assertDoesNotExist()
        composeRule.onNodeWithTag("reader_search_tashkeel_narrow_hint").assertDoesNotExist()
        composeRule.onNodeWithTag("reader_search_tashkeel_ignored_hint").assertDoesNotExist()

        // Submit in default broad mode: 9 of the 13 fixture forms match.
        composeRule.onNodeWithTag("reader_search_submit_button").performClick()
        awaitSearch(vm) { it.searchSubmittedQuery == "كتب" && !it.isSearching }
        assertEquals(9, vm.uiState.value.searchResults.size)
        composeRule.onNodeWithTag("reader_search_counter").assertTextEquals("1 / 9")

        // Turning the toggle on with an unvowelled query keeps results broad and shows the hint.
        composeRule.onNodeWithTag("reader_search_tashkeel_toggle").performClick()
        awaitSearch(vm) { it.matchTypedTashkeel && !it.isSearching }
        composeRule.onNodeWithTag("reader_search_tashkeel_toggle").assertIsOn()
        composeRule.onNodeWithTag("reader_search_tashkeel_narrow_hint").assertIsDisplayed()
        composeRule.onNodeWithTag("reader_search_tashkeel_ignored_hint").assertDoesNotExist()
        assertEquals(9, vm.uiState.value.searchResults.size)

        // Replace with a vowelled query: before submit, the old results remain and no new
        // search runs; the narrow hint disappears because marks are now typed.
        composeRule.onNodeWithTag("reader_search_input").performTextReplacement("كَتَبَ")
        syncUi()
        composeRule.onNodeWithTag("reader_search_tashkeel_narrow_hint").assertDoesNotExist()
        composeRule.onNodeWithTag("reader_search_no_results").assertDoesNotExist()
        assertEquals(9, vm.uiState.value.searchResults.size)

        // Submit with typed tashkeel: only كَتَبَ, وَكَتَبَ and كَتَبَتْ match.
        composeRule.onNodeWithTag("reader_search_submit_button").performClick()
        awaitSearch(vm) {
            it.searchSubmittedQuery == "كَتَبَ" && !it.isSearching && it.searchResults.size == 3
        }
        composeRule.onNodeWithTag("reader_search_counter").assertTextEquals("1 / 3")
        composeRule.onNodeWithTag("reader_search_result_2").assertIsDisplayed()
        composeRule.onNodeWithTag("reader_search_result_3").assertDoesNotExist()

        // Turning the toggle off re-runs the submitted vowelled query in broad mode and
        // shows the hint that tashkeel is ignored.
        composeRule.onNodeWithTag("reader_search_tashkeel_toggle").performClick()
        awaitSearch(vm) {
            !it.matchTypedTashkeel && !it.isSearching && it.searchResults.size == 9 &&
                it.searchSubmittedQuery == "كَتَبَ"
        }
        composeRule.onNodeWithTag("reader_search_tashkeel_toggle").assertIsOff()
        composeRule.onNodeWithTag("reader_search_tashkeel_ignored_hint").assertIsDisplayed()
        composeRule.onNodeWithTag("reader_search_tashkeel_narrow_hint").assertDoesNotExist()
        composeRule.onNodeWithTag("reader_search_counter").assertTextEquals("1 / 9")

        // An unmatched query shows "No matches found" only after it is submitted.
        composeRule.onNodeWithTag("reader_search_input").performTextReplacement("زززز")
        syncUi()
        composeRule.onNodeWithTag("reader_search_no_results").assertDoesNotExist()
        composeRule.onNodeWithTag("reader_search_submit_button").performClick()
        awaitSearch(vm) {
            it.searchSubmittedQuery == "زززز" && !it.isSearching && it.searchResults.isEmpty()
        }
        composeRule.onNodeWithTag("reader_search_no_results").assertIsDisplayed()
    }

    @Test
    fun `tashkeel toggle appears only for Arabic content or an Arabic query`() = runTest(testDispatcher) {
        val file = File(tempFolder.newFolder(), "english_visibility.txt").apply {
            writeText("Chapter 1: Plain English\n\nA quiet English sentence for search visibility.", Charsets.UTF_8)
        }
        val book = seedTxtBook(file, "hash_tashkeel_visibility", "Plain English", language = "en")
        val registry = DefaultEngineRegistry(listOf(TxtDocumentEngine(context)))
        val vm = createVm("vm_tashkeel_visibility", book.fileHash, registry)
        vm.updateViewport(720, 960, 2f, 2f)
        awaitReady(vm)

        composeRule.setContent {
            BookEraTheme {
                ReaderScreen(viewModel = vm, onNavigateBack = {})
            }
        }
        composeRule.waitForIdle()
        openReaderSearch()
        composeRule.onNodeWithTag("reader_search_tashkeel_toggle").assertDoesNotExist()

        composeRule.onNodeWithTag("reader_search_input").performTextInput("quiet")
        syncUi()
        composeRule.onNodeWithTag("reader_search_tashkeel_toggle").assertDoesNotExist()
        composeRule.onNodeWithTag("reader_search_tashkeel_narrow_hint").assertDoesNotExist()
        composeRule.onNodeWithTag("reader_search_tashkeel_ignored_hint").assertDoesNotExist()

        // An Arabic query brings the toggle in even though the book content is English.
        composeRule.onNodeWithTag("reader_search_input").performTextReplacement("كتب")
        syncUi()
        composeRule.onNodeWithTag("reader_search_tashkeel_toggle").assertIsDisplayed()
        composeRule.onNodeWithTag("reader_search_tashkeel_toggle").assertIsOff()
    }

    @Test
    fun `word selection, handle expansion, highlight with note, edit, and delete work cleanly`() = runTest(testDispatcher) {
        val text = "Chapter 1: Craft\n\nDeep focus illuminates quiet passages in classic literature across ages."
        val file = File(tempFolder.newFolder(), "craft.txt").apply { writeText(text, Charsets.UTF_8) }
        val book = seedTxtBook(file, "hash_craft", "Craft")
        val registry = DefaultEngineRegistry(listOf(TxtDocumentEngine(context)))
        val vm = createVm("vm_select", book.fileHash, registry)
        vm.updateViewport(720, 960, 2f, 2f)
        awaitReady(vm)

        val unitText = file.readText()
        val focusIdx = unitText.indexOf("focus")
        vm.onLongPressAtCharOffset(focusIdx + 1)
        assertEquals("focus", vm.uiState.value.selectedText)

        // Drag end handle to include "illuminates"
        val endIdx = unitText.indexOf("illuminates") + "illuminates".length
        vm.updateSelectionHandle(isStartHandle = false, newUnitOffset = endIdx)
        assertEquals("focus illuminates", vm.uiState.value.selectedText)

        // Save highlight with note in GREEN
        vm.saveHighlightFromSelection(colorKey = AnnotationColorKey.GREEN, noteText = "Key theme")
        val saved = awaitCondition {
            vm.uiState.value.quotesAndNotes.firstOrNull()
        }
        assertEquals(AnnotationKind.NOTE, saved.kind)
        assertEquals(AnnotationColorKey.GREEN, saved.colorKey)
        assertEquals("focus illuminates", saved.quotedText)
        assertEquals("Key theme", saved.noteText)
        assertFalse(saved.isOrphaned)
        assertTrue((saved.locator.textBefore?.length ?: 0) <= 50)
        assertEquals(1, vm.uiState.value.currentUnitHighlights.size)

        // Edit color & clear note -> becomes HIGHLIGHT
        vm.updateAnnotationColor(saved.id, AnnotationColorKey.ORANGE)
        val recolored = awaitCondition {
            vm.uiState.value.quotesAndNotes.firstOrNull { it.colorKey == AnnotationColorKey.ORANGE }
        }
        vm.updateAnnotationNote(recolored.id, null)
        val clearedNote = awaitCondition {
            vm.uiState.value.quotesAndNotes.firstOrNull { it.kind == AnnotationKind.HIGHLIGHT && it.noteText == null }
        }
        assertEquals(AnnotationColorKey.ORANGE, clearedNote.colorKey)

        // Delete annotation
        vm.deleteAnnotationById(clearedNote.id)
        awaitCondition {
            if (vm.uiState.value.quotesAndNotes.isEmpty()) Unit else null
        }
        assertTrue(vm.uiState.value.currentUnitHighlights.isEmpty())
    }

    @Test
    fun `re-anchoring updates shifted highlight offset and marks missing highlight as orphaned with UI badge`() = runTest(testDispatcher) {
        val originalText = "Chapter 1: Revisions\n\nPrefix context before target phrase, and here is the unforgettable golden sentence followed by trailing context."
        val file = File(tempFolder.newFolder(), "reanchor.txt").apply { writeText(originalText, Charsets.UTF_8) }
        val book = seedTxtBook(file, "hash_reanchor", "Revisions")

        val phrase = "unforgettable golden sentence"
        val origStart = originalText.indexOf(phrase)
        val origEnd = origStart + phrase.length
        val before = originalText.substring((origStart - 50).coerceAtLeast(0), origStart)
        val after = originalText.substring(origEnd, (origEnd + 50).coerceAtMost(originalText.length))

        val shiftedAnnId = annotationRepository.saveAnnotation(
            BookAnnotation(
                fileHash = book.fileHash,
                kind = AnnotationKind.HIGHLIGHT,
                locator = Locator(
                    fileHash = book.fileHash,
                    href = "unit_0",
                    charOffset = origStart,
                    textBefore = before,
                    highlight = phrase,
                    textAfter = after
                ),
                endLocator = Locator(fileHash = book.fileHash, href = "unit_0", charOffset = origEnd),
                quotedText = phrase,
                colorKey = AnnotationColorKey.YELLOW,
                bookTitleSnapshot = book.title
            )
        )
        val missingAnnId = annotationRepository.saveAnnotation(
            BookAnnotation(
                fileHash = book.fileHash,
                kind = AnnotationKind.NOTE,
                locator = Locator(
                    fileHash = book.fileHash,
                    href = "unit_0",
                    charOffset = 30,
                    textBefore = "old text ",
                    highlight = "completely deleted passage",
                    textAfter = " gone forever"
                ),
                quotedText = "completely deleted passage",
                noteText = "My old note",
                colorKey = AnnotationColorKey.PINK,
                bookTitleSnapshot = book.title
            )
        )

        // Modify the file on disk: insert an extra paragraph before the sentence
        val insertedText = "Chapter 1: Revisions\n\nNewly inserted editorial prologue that pushes offsets forward.\n\nPrefix context before target phrase, and here is the unforgettable golden sentence followed by trailing context."
        file.writeText(insertedText, Charsets.UTF_8)
        val expectedNewStart = insertedText.indexOf(phrase)
        assertTrue(expectedNewStart > origStart)

        val registry = DefaultEngineRegistry(listOf(TxtDocumentEngine(context)))
        val vm = createVm("vm_reanchor", book.fileHash, registry)
        vm.updateViewport(720, 960, 2f, 2f)
        awaitReady(vm)

        val reanchored = awaitCondition {
            annotationRepository.getAnnotationsForBook(book.fileHash)
                .firstOrNull { it.id == shiftedAnnId && it.locator.charOffset == expectedNewStart }
        }
        assertFalse(reanchored.isOrphaned)
        assertEquals(expectedNewStart + phrase.length, reanchored.endLocator?.charOffset)

        val orphaned = awaitCondition {
            annotationRepository.getAnnotationsForBook(book.fileHash)
                .firstOrNull { it.id == missingAnnId && it.isOrphaned }
        }
        assertTrue(orphaned.isOrphaned)

        composeRule.setContent {
            BookEraTheme {
                ReaderScreen(viewModel = vm, onNavigateBack = {})
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reader_overflow_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reader_toc_button").performClick()
        composeRule.waitUntil(5_000L) {
            composeRule.onAllNodes(androidx.compose.ui.test.hasTestTag("contents_tab_quotes"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("contents_tab_quotes").performClick()
        composeRule.waitUntil(5_000L) {
            composeRule.onAllNodes(
                androidx.compose.ui.test.hasTestTag("quote_orphaned_badge_$missingAnnId"),
                useUnmergedTree = true
            ).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("quote_orphaned_badge_$missingAnnId", useUnmergedTree = true)
            .assertIsDisplayed()
    }

    @Test
    fun `a search result shows the text around the match on one line`() = runTest(testDispatcher) {
        val file = File(tempFolder.newFolder(), "preview.txt").apply {
            writeText("The first paragraph ends.\n\nMany shelves of books.\n\nThe last paragraph.", Charsets.UTF_8)
        }
        val book = seedTxtBook(file, "hash_preview", "Preview", language = "en")
        val vm = createVm("vm_preview", book.fileHash, DefaultEngineRegistry(listOf(TxtDocumentEngine(context))))
        vm.updateViewport(720, 960, 2f, 2f)
        awaitReady(vm)
        composeRule.setContent {
            BookEraTheme {
                ReaderScreen(viewModel = vm, onNavigateBack = {})
            }
        }
        composeRule.waitForIdle()
        openReaderSearch()
        composeRule.onNodeWithTag("reader_search_input").performTextInput("shelves")
        syncUi()
        composeRule.onNodeWithTag("reader_search_submit_button").performClick()
        awaitSearch(vm) { it.searchSubmittedQuery == "shelves" && !it.isSearching }

        composeRule.onNodeWithTag("reader_search_result_0", useUnmergedTree = true).onChild()
            .assertTextEquals("…The first paragraph ends. Many shelves of books. The last paragraph.…")
    }

    @Test
    fun `arabic search ignores diacritics and tatweel and normalizes alef yaa taa marbuta with next and prev navigation`() = runTest(testDispatcher) {
        val arabicContent = """
            الفصل الأول: البداية

            ذَهَبَ الطَّالِبُ إِلَى المَـكْتَبَةِ وَقَرَأَ كِتَابًا عَنِ الحَضَارَةِ الإِسْلَامِيَّةِ.

            الفصل الثاني: الخاتمة

            عَادَ الطالب الى المكتبه وكتب مقالةً في نهاية اليوم.
        """.trimIndent()
        val file = File(tempFolder.newFolder(), "arabic_search.txt").apply { writeText(arabicContent, Charsets.UTF_8) }
        val book = seedTxtBook(file, "hash_ar_search", "البحث العربي", language = "ar")
        val registry = DefaultEngineRegistry(listOf(TxtDocumentEngine(context)))
        val vm = createVm("vm_ar_search", book.fileHash, registry)
        vm.updateViewport(720, 960, 2f, 2f)
        awaitReady(vm)

        // Query uses plain alef (ا), plain yaa (ي), haa (ه) instead of ة, and no tashkeel/tatweel
        val normalized = ReaderTextUtils.normalizeArabicForSearch("الـمَكتَبَة")
        assertEquals("المكتبه", normalized)

        vm.toggleSearch(true)
        vm.updateSearchQuery("الى المكتبه")
        vm.executeSearch()

        val foundState = awaitCondition {
            vm.uiState.value.takeIf { !it.isSearching && it.searchResults.isNotEmpty() }
        }
        assertEquals(2, foundState.searchResults.size)
        assertEquals(0, foundState.activeSearchResultIndex)

        vm.nextSearchMatch()
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(1, vm.uiState.value.activeSearchResultIndex)

        vm.previousSearchMatch()
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(0, vm.uiState.value.activeSearchResultIndex)
    }

    @Test
    fun `bookmark corner ribbon toggles bookmark and appears in bookmarks tab`() = runTest(testDispatcher) {
        val file = File(tempFolder.newFolder(), "bookmarks.txt").apply {
            writeText("Chapter 1\n\nFirst page sentence for bookmark ribbon verification.", Charsets.UTF_8)
        }
        val book = seedTxtBook(file, "hash_bm", "Bookmarks Book")
        val registry = DefaultEngineRegistry(listOf(TxtDocumentEngine(context)))
        val vm = createVm("vm_bm", book.fileHash, registry)
        vm.updateViewport(720, 960, 2f, 2f)
        awaitReady(vm)

        composeRule.setContent {
            BookEraTheme {
                ReaderScreen(viewModel = vm, onNavigateBack = {})
            }
        }
        composeRule.waitForIdle()

        assertFalse(vm.uiState.value.isCurrentPositionBookmarked)
        composeRule.onNodeWithTag("reader_bookmark_corner_tap").performClick()

        awaitCondition {
            if (vm.uiState.value.isCurrentPositionBookmarked && vm.uiState.value.bookmarks.size == 1) Unit else null
        }
        composeRule.waitUntil(5_000L) {
            composeRule.onAllNodes(
                androidx.compose.ui.test.hasTestTag("reader_bookmark_ribbon"),
                useUnmergedTree = true
            ).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("reader_bookmark_ribbon", useUnmergedTree = true).assertIsDisplayed()

        // Tap again to remove bookmark
        composeRule.onNodeWithTag("reader_bookmark_corner_tap").performClick()
        awaitCondition {
            if (!vm.uiState.value.isCurrentPositionBookmarked && vm.uiState.value.bookmarks.isEmpty()) Unit else null
        }
    }

    @Test
    fun `formatAnnotationsForShare groups quotes and notes cleanly by book`() {
        val items = listOf(
            BookAnnotation(
                id = 1,
                fileHash = "h1",
                kind = AnnotationKind.HIGHLIGHT,
                locator = Locator("h1", href = "ch1"),
                quotedText = "First quote",
                noteText = "Thought 1",
                colorKey = AnnotationColorKey.YELLOW,
                bookTitleSnapshot = "Alpha Book"
            ),
            BookAnnotation(
                id = 2,
                fileHash = "h2",
                kind = AnnotationKind.NOTE,
                locator = Locator("h2", href = "ch2"),
                quotedText = "Second quote",
                colorKey = AnnotationColorKey.BLUE,
                bookTitleSnapshot = "Beta Book"
            )
        )
        val formatted = ExternalTextActions.formatAnnotationsForShare(items)
        assertTrue(formatted.contains("Alpha Book"))
        assertTrue(formatted.contains("\"First quote\""))
        assertTrue(formatted.contains("Thought 1"))
        assertTrue(formatted.contains("Beta Book"))
        assertTrue(formatted.contains("\"Second quote\""))
        assertNotNull(formatted)
    }
}
