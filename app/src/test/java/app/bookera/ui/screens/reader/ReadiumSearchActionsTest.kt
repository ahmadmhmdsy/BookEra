package app.bookera.ui.screens.reader

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.bookera.core.contracts.Locator
import app.bookera.data.debug.SampleDocumentGenerator
import app.bookera.domain.model.BookAnnotation
import app.bookera.engines.readium.ReadiumBook
import app.bookera.engines.readium.ReadiumPublicationLoader
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.readium.r2.shared.ExperimentalReadiumApi
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalReadiumApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReadiumSearchActionsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var book: ReadiumBook
    private lateinit var scope: CoroutineScope
    private lateinit var state: MutableStateFlow<ReadiumReaderUiState>
    private val navigated = mutableListOf<Locator>()
    private lateinit var actions: ReadiumSearchActions

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val file = File(tempFolder.newFolder(), "arabic.epub").apply {
            writeBytes(SampleDocumentGenerator.generateArabicEpubBytes())
        }
        book = runBlocking {
            ReadiumPublicationLoader(context)
                .open(file.toURI().toString(), "hash-ar", "Fallback", null, emptyList(), generation = 1)
                .getOrThrow()
        }
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        state = MutableStateFlow(ReadiumReaderUiState(book = book))
        actions = ReadiumSearchActions(
            scope = scope,
            uiState = state,
            publicationProvider = { book.publication },
            fileHash = "hash-ar",
            navigate = { locator -> navigated.add(locator) }
        )
    }

    @After
    fun tearDown() {
        scope.cancel()
        book.close()
    }

    private fun awaitState(
        timeoutMs: Long = 20_000,
        predicate: (ReadiumReaderUiState) -> Boolean
    ): ReadiumReaderUiState = try {
        runBlocking { withTimeout(timeoutMs) { state.first(predicate) } }
    } catch (err: kotlinx.coroutines.TimeoutCancellationException) {
        throw AssertionError("Timed out; current state=" + state.value, err)
    }

    @Test
    fun `broad Arabic search returns both plain and vowelled occurrences with mapped context`() {
        actions.toggleSearch(true)
        actions.updateSearchQuery("  الكتب  ")
        actions.executeSearch()
        val result = awaitState { it.searchSubmittedQuery == "الكتب" && !it.isSearching }

        assertTrue(result.isSearchVisible)
        assertEquals("الكتب", result.searchQuery.trim())
        assertEquals(2, result.searchResults.size)
        assertEquals(0, result.activeSearchResultIndex)
        assertEquals(setOf("الكتب", "الْكُتُبِ"), result.searchResults.map { it.highlight }.toSet())
        assertTrue(result.searchResults.all { it.fileHash == "hash-ar" })
        assertTrue(result.searchResults.all { it.href?.substringBefore('#') == "OEBPS/chapter1.xhtml" })
        assertTrue(result.searchResults.all { it.textBefore != null || it.textAfter != null })
        assertTrue(result.searchResults.all { it.progression in 0.0..1.0 })
        assertTrue(result.searchResults.all { it.totalProgression > 0.0 })
    }

    @Test
    fun `typed tashkeel toggle re-runs a submitted query, and untrimmed query is submitted trimmed`() {
        actions.toggleSearch(true)
        // A vowelled query in broad mode still finds both the vowelled and plain occurrences.
        actions.updateSearchQuery("  الْكُتُبِ  ")
        actions.executeSearch()
        val broad = awaitState {
            it.searchSubmittedQuery == "الْكُتُبِ" && !it.isSearching && it.searchResults.size == 2
        }
        assertEquals(setOf("الكتب", "الْكُتُبِ"), broad.searchResults.map { it.highlight }.toSet())

        actions.setMatchTypedTashkeel(true)
        val strict = awaitState {
            it.matchTypedTashkeel && !it.isSearching && it.searchResults.size == 1
        }
        assertEquals("الْكُتُبِ", strict.searchSubmittedQuery)
        assertEquals("الْكُتُبِ", strict.searchResults.single().highlight)

        actions.setMatchTypedTashkeel(false)
        val broadAgain = awaitState {
            !it.matchTypedTashkeel && !it.isSearching && it.searchResults.size == 2
        }
        assertEquals(2, broadAgain.searchResults.size)

        // Changing the query text without pressing Search must not trigger a new search.
        actions.updateSearchQuery("نص آخر")
        actions.setMatchTypedTashkeel(true)
        assertEquals("الْكُتُبِ", state.value.searchSubmittedQuery)
        assertEquals(2, state.value.searchResults.size)
        assertTrue(state.value.matchTypedTashkeel)

        actions.setMatchTypedTashkeel(false)
        actions.updateSearchQuery("  الكتب  ")
        actions.executeSearch()
        val trimmed = awaitState {
            it.searchSubmittedQuery == "الكتب" && !it.isSearching && it.searchResults.size == 2
        }
        assertEquals("الكتب", trimmed.searchQuery.trim())
        assertEquals(setOf("الكتب", "الْكُتُبِ"), trimmed.searchResults.map { it.highlight }.toSet())
    }

    @Test
    fun `jump, next and previous walk matches with wrapping, collapse the panel and navigate`() {
        actions.toggleSearch(true)
        actions.updateSearchQuery("الكتب")
        actions.executeSearch()
        val result = awaitState { it.searchSubmittedQuery == "الكتب" && !it.isSearching }
        assertEquals(0, result.activeSearchResultIndex)

        actions.jumpToSearchMatchAt(1)
        assertEquals(1, state.value.activeSearchResultIndex)
        assertTrue(state.value.isSearchPanelCollapsed)
        assertEquals(1, state.value.searchJumpCount)
        assertEquals(1, navigated.size)
        assertEquals(result.searchResults[1], navigated[0])
        assertEquals(result.searchResults[1].highlight, navigated[0].highlight)

        actions.nextSearchMatch()
        assertEquals(0, state.value.activeSearchResultIndex)
        assertEquals(2, state.value.searchJumpCount)
        assertEquals(result.searchResults[0], navigated[1])

        actions.nextSearchMatch()
        assertEquals(1, state.value.activeSearchResultIndex)
        assertEquals(3, state.value.searchJumpCount)

        actions.previousSearchMatch()
        assertEquals(0, state.value.activeSearchResultIndex)
        assertEquals(4, state.value.searchJumpCount)

        actions.previousSearchMatch()
        assertEquals(1, state.value.activeSearchResultIndex)
        assertEquals(5, state.value.searchJumpCount)

        actions.jumpToSearchMatchAt(99)
        assertEquals(5, state.value.searchJumpCount)
        assertEquals(5, navigated.size)

        actions.expandSearchPanel()
        assertFalse(state.value.isSearchPanelCollapsed)
        actions.jumpToSearchMatchAt(0)
        assertTrue(state.value.isSearchPanelCollapsed)
        assertEquals(6, state.value.searchJumpCount)
    }

    @Test
    fun `search selection opens search immediately and toggle off clears all search state`() {
        actions.searchSelectionInBook("  الكتب  ")
        val result = awaitState { it.searchSubmittedQuery == "الكتب" && !it.isSearching }
        assertTrue(result.isSearchVisible)
        assertFalse(result.isSearchPanelCollapsed)
        assertEquals("الكتب", result.searchQuery)
        assertEquals(2, result.searchResults.size)
        assertEquals(0, result.activeSearchResultIndex)
        assertFalse(result.isSelectionActive)
        assertEquals("", result.selectedText)
        assertFalse(result.showNoteDialogForSelection)

        actions.jumpToSearchMatchAt(0)
        assertTrue(state.value.isSearchPanelCollapsed)

        actions.toggleSearch(false)
        val closed = state.value
        assertFalse(closed.isSearchVisible)
        assertFalse(closed.isSearching)
        assertEquals("", closed.searchQuery)
        assertTrue(closed.searchResults.isEmpty())
        assertEquals(-1, closed.activeSearchResultIndex)
        assertFalse(closed.isSearchPanelCollapsed)
        assertNull(closed.searchSubmittedQuery)
    }

    @Test
    fun `empty query clears results instead of searching`() {
        actions.toggleSearch(true)
        actions.updateSearchQuery("   ")
        actions.executeSearch()
        assertFalse(state.value.isSearching)
        assertTrue(state.value.searchResults.isEmpty())
        assertNull(state.value.searchSubmittedQuery)
        assertEquals(-1, state.value.activeSearchResultIndex)
    }

    @Test
    fun `quote presence confirms normalized phrases and rejects wrong resources or missing text`() = runBlocking {
        val bookAnnotation = BookAnnotation(
            fileHash = "hash-ar",
            kind = app.bookera.domain.model.AnnotationKind.HIGHLIGHT,
            locator = Locator(
                fileHash = "hash-ar",
                href = "OEBPS/chapter1.xhtml",
                progression = 0.2
            ),
            quotedText = "الْكُتُبِ",
            bookTitleSnapshot = "Book"
        )
        assertEquals(true, actions.isQuotePresent(book.publication, bookAnnotation))

        val plain = bookAnnotation.copy(quotedText = "الكتب")
        assertEquals(true, actions.isQuotePresent(book.publication, plain))

        val phrase = bookAnnotation.copy(
            quotedText = "تبقى  الكتب\nفي مجلداتها الأصلية على الجهاز"
        )
        assertEquals(true, actions.isQuotePresent(book.publication, phrase))

        val wrongResource = bookAnnotation.copy(
            locator = bookAnnotation.locator.copy(href = "OEBPS/chapter2.xhtml")
        )
        assertEquals(false, actions.isQuotePresent(book.publication, wrongResource))

        val removed = bookAnnotation.copy(
            quotedText = "عبارة لم تعد موجودة في هذا الكتاب"
        )
        assertEquals(false, actions.isQuotePresent(book.publication, removed))

        val blank = bookAnnotation.copy(quotedText = "   ")
        assertNull(actions.isQuotePresent(book.publication, blank))
    }
}
