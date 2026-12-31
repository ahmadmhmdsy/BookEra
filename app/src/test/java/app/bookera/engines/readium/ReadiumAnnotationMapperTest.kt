package app.bookera.engines.readium

import app.bookera.core.contracts.Locator
import app.bookera.domain.model.AnnotationColorKey
import app.bookera.domain.model.AnnotationKind
import app.bookera.domain.model.BookAnnotation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.readium.r2.shared.publication.Locator as ReadiumLocator
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.util.mediatype.MediaType

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReadiumAnnotationMapperTest {

    private val selectionLocator = ReadiumLocator(
        href = Url("OEBPS/chapter2.xhtml")!!,
        mediaType = MediaType.XHTML,
        title = "Chapter 2",
        locations = ReadiumLocator.Locations(
            fragments = listOf("section-1"),
            progression = 0.4,
            totalProgression = 0.55
        ),
        text = ReadiumLocator.Text(
            before = "a".repeat(50) + "before",
            highlight = "  the selected words \n",
            after = "after" + "b".repeat(50)
        )
    )

    @Test
    fun `selection draft trims the quote, keeps context and builds an end anchor`() {
        val draft = ReadiumAnnotationMapper.selectionDraft(selectionLocator, "hash-1")
        assertNotNull(draft)
        draft!!
        assertEquals("the selected words", draft.selectedText)
        assertEquals("hash-1", draft.startLocator.fileHash)
        assertEquals("OEBPS/chapter2.xhtml#section-1", draft.startLocator.href)
        assertEquals(0.4, draft.startLocator.progression ?: -1.0, 0.0001)
        assertEquals(0.55, draft.startLocator.totalProgression ?: -1.0, 0.0001)
        assertEquals("the selected words", draft.startLocator.highlight)
        assertEquals(32, draft.startLocator.textBefore?.length)
        assertEquals(32, draft.startLocator.textAfter?.length)
        assertTrue(draft.startLocator.textBefore!!.endsWith("before"))

        val end = draft.endLocator
        assertTrue(end.textBefore!!.endsWith("the selected words"))
        assertNull(end.highlight)
        assertEquals(32, end.textBefore?.length)
        assertEquals(draft.startLocator.href, end.href)
        assertEquals(draft.startLocator.progression, end.progression ?: -1.0, 0.0001)
    }

    @Test
    fun `blank selection and highlight-only whitespace are rejected`() {
        val blank = selectionLocator.copy(text = selectionLocator.text.copy(highlight = "   "))
        assertNull(ReadiumAnnotationMapper.selectionDraft(blank, "hash-1"))
        val missing = selectionLocator.copy(text = selectionLocator.text.copy(highlight = null))
        assertNull(ReadiumAnnotationMapper.selectionDraft(missing, "hash-1"))
    }

    @Test
    fun `annotation from selection is a highlight without a note and a note with trimmed text`() {
        val draft = ReadiumAnnotationMapper.selectionDraft(selectionLocator, "hash-1")!!
        val highlight = ReadiumAnnotationMapper.annotationFromSelection(
            draft = draft,
            fileHash = "hash-1",
            bookTitle = "Book",
            colorKey = AnnotationColorKey.GREEN,
            noteText = "   ",
            now = 1234L
        )
        assertEquals(AnnotationKind.HIGHLIGHT, highlight.kind)
        assertNull(highlight.noteText)
        assertEquals(AnnotationColorKey.GREEN, highlight.colorKey)
        assertEquals("the selected words", highlight.quotedText)
        assertEquals(draft.startLocator.href, highlight.locator.href)
        assertEquals("the selected words", highlight.locator.highlight)
        assertEquals("hash-1", highlight.locator.fileHash)
        assertEquals("hash-1", highlight.endLocator?.fileHash)
        assertEquals("Book", highlight.bookTitleSnapshot)
        assertFalse(highlight.isOrphaned)
        assertEquals(1234L, highlight.createdAt)
        assertEquals(1234L, highlight.updatedAt)

        val note = ReadiumAnnotationMapper.annotationFromSelection(
            draft = draft,
            fileHash = "hash-1",
            bookTitle = "Book",
            colorKey = AnnotationColorKey.BLUE,
            noteText = "  my note  ",
            now = 99L
        )
        assertEquals(AnnotationKind.NOTE, note.kind)
        assertEquals("my note", note.noteText)
    }

    @Test
    fun `bookmark snippet prefers selected text then after or before, collapses whitespace and truncates`() {
        val withHighlight = Locator(
            fileHash = "h",
            href = "OEBPS/chapter1.xhtml",
            progression = 0.2,
            textBefore = "before text",
            highlight = "  highlighted   words ",
            textAfter = "after text"
        )
        assertEquals(
            "highlighted words",
            ReadiumAnnotationMapper.bookmarkSnippet(withHighlight, "Chapter 1", "Book")
        )
        val long = "word ".repeat(40)
        val truncated = ReadiumAnnotationMapper.bookmarkSnippet(
            withHighlight.copy(highlight = long),
            "Chapter 1",
            "Book"
        )
        assertEquals(96, truncated.length)
        assertFalse(truncated.contains("  "))

        val withAfter = withHighlight.copy(highlight = null, textBefore = null)
        assertEquals("after text", ReadiumAnnotationMapper.bookmarkSnippet(withAfter, "Chapter 1", "Book"))
        val withBefore = withHighlight.copy(highlight = null, textAfter = "  ")
        assertEquals("before text", ReadiumAnnotationMapper.bookmarkSnippet(withBefore, "Chapter 1", "Book"))
        val bare = withHighlight.copy(highlight = null, textBefore = null, textAfter = null)
        assertEquals("Chapter 1", ReadiumAnnotationMapper.bookmarkSnippet(bare, "Chapter 1", "Book"))
        assertEquals("Book", ReadiumAnnotationMapper.bookmarkSnippet(bare, null, "Book"))
    }

    @Test
    fun `bookmark lookup matches same resource within tolerance and ignores other resources`() {
        val locator = Locator(
            fileHash = "h",
            href = "OEBPS/chapter2.xhtml#section-1",
            progression = 0.5,
            totalProgression = 0.5
        )
        val bookmark = ReadiumAnnotationMapper.bookmarkFromLocator(
            fileHash = "h",
            bookTitle = "Book",
            locator = locator,
            chapterTitle = "Chapter 2",
            now = 7L
        )
        assertEquals(AnnotationKind.BOOKMARK, bookmark.kind)
        assertEquals("Chapter 2", bookmark.quotedText)

        assertNotNull(
            ReadiumAnnotationMapper.findBookmarkAt(
                locator.copy(href = "OEBPS/chapter2.xhtml", progression = 0.505),
                listOf(bookmark)
            )
        )
        assertNull(
            ReadiumAnnotationMapper.findBookmarkAt(
                locator.copy(progression = 0.53),
                listOf(bookmark)
            )
        )
        assertNull(
            ReadiumAnnotationMapper.findBookmarkAt(
                locator.copy(href = "OEBPS/chapter3.xhtml"),
                listOf(bookmark)
            )
        )
        val quote = ReadiumAnnotationMapper.annotationFromSelection(
            ReadiumAnnotationMapper.selectionDraft(selectionLocator, "h")!!,
            "h",
            "Book",
            AnnotationColorKey.YELLOW
        ).copy(id = 2L)
        assertNull(
            ReadiumAnnotationMapper.findBookmarkAt(
                locator,
                listOf(quote.copy(kind = AnnotationKind.HIGHLIGHT))
            )
        )
        assertEquals(listOf(bookmark), ReadiumAnnotationMapper.bookmarksOf(listOf(quote, bookmark)))
        assertEquals(listOf(quote), ReadiumAnnotationMapper.quotesAndNotesOf(listOf(quote, bookmark)))
    }

    @Test
    fun `quote probe collapses whitespace and normalization folds Arabic forms`() {
        assertEquals(
            "the selected words",
            ReadiumAnnotationMapper.quoteProbe("  the selected\n  words ")
        )
        assertNull(ReadiumAnnotationMapper.quoteProbe("   "))
        assertEquals(
            ReadiumAnnotationMapper.normalizeForMatch("الْكُتُبِ"),
            ReadiumAnnotationMapper.normalizeForMatch("الكتب")
        )
        assertEquals(
            ReadiumAnnotationMapper.normalizeForMatch("أَكَلَ"),
            ReadiumAnnotationMapper.normalizeForMatch("اكل")
        )
    }

    @Test
    fun `search confirms a quote only when the same resource carries the normalized quote`() {
        val annotation = ReadiumAnnotationMapper.annotationFromSelection(
            ReadiumAnnotationMapper.selectionDraft(selectionLocator, "hash-1")!!,
            "hash-1",
            "Book",
            AnnotationColorKey.YELLOW
        )
        val match = Locator(
            fileHash = "hash-1",
            href = "OEBPS/chapter2.xhtml#ignored-fragment",
            progression = 0.2,
            highlight = "the  selected\nwords"
        )
        assertTrue(ReadiumAnnotationMapper.searchConfirmsQuote(annotation, listOf(match)))
        assertFalse(
            ReadiumAnnotationMapper.searchConfirmsQuote(
                annotation,
                listOf(match.copy(href = "OEBPS/chapter1.xhtml"))
            )
        )
        assertFalse(
            ReadiumAnnotationMapper.searchConfirmsQuote(
                annotation,
                listOf(match.copy(highlight = "the selected"))
            )
        )
        assertFalse(ReadiumAnnotationMapper.searchConfirmsQuote(annotation, emptyList()))

        val arabic = annotation.copy(
            locator = annotation.locator.copy(href = "OEBPS/chapter1.xhtml"),
            quotedText = "الْكُتُبِ"
        )
        assertTrue(
            ReadiumAnnotationMapper.searchConfirmsQuote(
                arabic,
                listOf(match.copy(href = "OEBPS/chapter1.xhtml", highlight = "الكتب"))
            )
        )
    }

    @Test
    fun `toBookEraLocator companion maps locators without a publication instance`() {
        val mapped = ReadiumLocatorMapper.toBookEraLocator(selectionLocator, "hash-1")
        assertEquals("hash-1", mapped.fileHash)
        assertEquals("OEBPS/chapter2.xhtml#section-1", mapped.href)
        assertEquals(0.4, mapped.progression ?: -1.0, 0.0001)
        assertEquals("  the selected words \n", mapped.highlight)
    }
}
