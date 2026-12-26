package app.bookera.ui.screens.reader

import android.content.Context
import androidx.compose.ui.graphics.toArgb
import androidx.test.core.app.ApplicationProvider
import app.bookera.core.contracts.Locator
import app.bookera.data.debug.SampleDocumentGenerator
import app.bookera.domain.model.AnnotationColorKey
import app.bookera.domain.model.AnnotationKind
import app.bookera.domain.model.BookAnnotation
import app.bookera.engines.readium.ReadiumAnnotationMapper
import app.bookera.engines.readium.ReadiumBook
import app.bookera.engines.readium.ReadiumLocatorMapper
import app.bookera.engines.readium.ReadiumPublicationLoader
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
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
import org.readium.r2.navigator.Decoration
import org.readium.r2.shared.publication.Locator as ReadiumLocator
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.util.mediatype.MediaType
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReadiumDecorationMapperTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context
    private var book: ReadiumBook? = null

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        book?.close()
    }

    private fun openSample(): ReadiumBook {
        val file = File(tempFolder.newFolder(), "sample.epub").apply {
            writeBytes(SampleDocumentGenerator.generateEpubBytes())
        }
        return runBlocking {
            ReadiumPublicationLoader(context)
                .open(file.toURI().toString(), "hash-deco", "Fallback", "Author", emptyList(), generation = 1)
                .getOrThrow()
        }.also { book = it }
    }

    private fun selectionLocator(highlight: String = "  the selected words \n"): ReadiumLocator =
        ReadiumLocator(
            href = Url("OEBPS/chapter2.xhtml")!!,
            mediaType = MediaType.XHTML,
            title = "Chapter 2",
            locations = ReadiumLocator.Locations(
                fragments = listOf("section-1"),
                progression = 0.4,
                totalProgression = 0.55,
                otherLocations = mapOf("cssSelector" to "#section-1")
            ),
            text = ReadiumLocator.Text(
                before = "before context",
                highlight = highlight,
                after = "after context"
            )
        )

    private fun annotation(
        id: Long,
        kind: AnnotationKind,
        color: AnnotationColorKey = AnnotationColorKey.YELLOW,
        note: String? = null,
        isOrphaned: Boolean = false
    ): BookAnnotation {
        val draft = ReadiumAnnotationMapper.selectionDraft(selectionLocator(), "hash-deco")!!
        return ReadiumAnnotationMapper.annotationFromSelection(
            draft = draft,
            fileHash = "hash-deco",
            bookTitle = "Book",
            colorKey = color,
            noteText = note,
            now = id
        ).copy(id = id, kind = kind, isOrphaned = isOrphaned)
    }

    @Test
    fun `highlight and note annotations map to highlight and underline decorations with stripped anchors`() {
        val loaded = openSample()
        val locatorMapper = ReadiumLocatorMapper(loaded.publication, "hash-deco")
        val mapper = ReadiumDecorationMapper(
            toReadiumLocator = { locator -> locatorMapper.toReadium(locator) },
            annotationTint = { color ->
                when (color) {
                    AnnotationColorKey.YELLOW -> 0xFFFFAA00.toInt()
                    AnnotationColorKey.BLUE -> 0xFF0000FF.toInt()
                    else -> 0
                }
            }
        )
        val highlight = annotation(id = 11L, kind = AnnotationKind.HIGHLIGHT, color = AnnotationColorKey.YELLOW)
        val note = annotation(
            id = 12L,
            kind = AnnotationKind.NOTE,
            color = AnnotationColorKey.BLUE,
            note = "a note"
        )
        val orphaned = annotation(id = 13L, kind = AnnotationKind.HIGHLIGHT, isOrphaned = true)
        val bookmark = ReadiumAnnotationMapper.bookmarkFromLocator(
            fileHash = "hash-deco",
            bookTitle = "Book",
            locator = highlight.locator,
            chapterTitle = "Chapter 2",
            now = 14L
        ).copy(id = 14L)

        val decorations = mapper.annotationDecorations(listOf(highlight, note, orphaned, bookmark))
        assertEquals(3, decorations.size)
        assertTrue(decorations.none { it.id == "ann-13" || it.id == "ann-14" })

        val highlightDecoration = decorations.single { it.id == "ann-11" }
        val highlightStyle = highlightDecoration.style as Decoration.Style.Highlight
        assertEquals(0xFFFFAA00.toInt(), highlightStyle.tint)
        assertFalse(highlightStyle.isActive)
        val highlightLocator = highlightDecoration.locator
        assertEquals("OEBPS/chapter2.xhtml", highlightLocator.href.toString())
        assertTrue(highlightLocator.locations.fragments.isEmpty())
        assertFalse(highlightLocator.locations.otherLocations.containsKey("cssSelector"))
        assertEquals("the selected words", highlightLocator.text.highlight)
        assertEquals("before context", highlightLocator.text.before)
        assertEquals("after context", highlightLocator.text.after)
        assertEquals(0.4, highlightLocator.locations.progression ?: -1.0, 0.0001)
        assertEquals(0.55, highlightLocator.locations.totalProgression ?: -1.0, 0.0001)
        // The stored annotation locator keeps its fragment for jumping; only decorations strip it.
        assertEquals("OEBPS/chapter2.xhtml#section-1", highlight.locator.href)

        val noteHighlight = decorations.single { it.id == "ann-12" }
        assertEquals(0xFF0000FF.toInt(), (noteHighlight.style as Decoration.Style.Highlight).tint)
        val underline = decorations.single { it.id == "ann-12-underline" }
        val underlineStyle = underline.style as Decoration.Style.Underline
        assertEquals(0xFF0000FF.toInt(), underlineStyle.tint)
        assertFalse(underlineStyle.isActive)
        assertEquals("the selected words", underline.locator.text.highlight)
        assertTrue(underline.locator.locations.fragments.isEmpty())
    }

    @Test
    fun `default annotation tint comes from the display color palette`() {
        val loaded = openSample()
        val locatorMapper = ReadiumLocatorMapper(loaded.publication, "hash-deco")
        val mapper = ReadiumDecorationMapper(
            toReadiumLocator = { locator -> locatorMapper.toReadium(locator) }
        )
        val highlight = annotation(id = 21L, kind = AnnotationKind.HIGHLIGHT, color = AnnotationColorKey.GREEN)
        val decoration = mapper.annotationDecorations(listOf(highlight)).single()
        val style = decoration.style as Decoration.Style.Highlight
        assertEquals(AnnotationColorKey.GREEN.toDisplayColor().toArgb(), style.tint)
    }

    @Test
    fun `search results map to underline decorations keeping result indices and active state`() {
        val loaded = openSample()
        val locatorMapper = ReadiumLocatorMapper(loaded.publication, "hash-deco")
        val mapper = ReadiumDecorationMapper(
            toReadiumLocator = { locator -> locatorMapper.toReadium(locator) }
        )
        val first = Locator(
            fileHash = "hash-deco",
            href = "OEBPS/chapter1.xhtml#section-1",
            progression = 0.1,
            totalProgression = 0.2,
            textBefore = "the",
            highlight = "Foundations",
            textAfter = "chapter"
        )
        val blank = Locator(
            fileHash = "hash-deco",
            href = "OEBPS/chapter1.xhtml",
            progression = 0.2,
            highlight = "   "
        )
        val last = Locator(
            fileHash = "hash-deco",
            href = "OEBPS/chapter2.xhtml",
            progression = 0.6,
            totalProgression = 0.7,
            textBefore = "the",
            highlight = "Arabic",
            textAfter = "script"
        )
        val tint = 0xFF2277CC.toInt()
        val decorations = mapper.searchDecorations(listOf(first, blank, last), activeIndex = 2, searchTint = tint)
        assertEquals(2, decorations.size)
        assertNotNull(decorations.firstOrNull { it.id == "search-0" })
        assertNotNull(decorations.firstOrNull { it.id == "search-2" })
        assertNull(decorations.firstOrNull { it.id == "search-1" })

        val firstDecoration = decorations.single { it.id == "search-0" }
        val firstStyle = firstDecoration.style as Decoration.Style.Underline
        assertEquals(tint, firstStyle.tint)
        assertFalse(firstStyle.isActive)
        assertEquals("OEBPS/chapter1.xhtml", firstDecoration.locator.href.toString())
        assertTrue(firstDecoration.locator.locations.fragments.isEmpty())
        assertEquals("Foundations", firstDecoration.locator.text.highlight)
        assertEquals("the", firstDecoration.locator.text.before)
        assertEquals("chapter", firstDecoration.locator.text.after)

        val activeDecoration = decorations.single { it.id == "search-2" }
        val activeStyle = activeDecoration.style as Decoration.Style.Underline
        assertTrue(activeStyle.isActive)
        assertTrue(mapper.searchDecorations(listOf(first, blank, last), activeIndex = -1, searchTint = tint).all {
            !(it.style as Decoration.Style.Underline).isActive
        })
    }

    @Test
    fun `decoration ids parse back to annotation ids and search indices`() {
        assertEquals(11L, ReadiumDecorationMapper.annotationIdFromDecorationId("ann-11"))
        assertEquals(12L, ReadiumDecorationMapper.annotationIdFromDecorationId("ann-12-underline"))
        assertEquals(-1L, ReadiumDecorationMapper.annotationIdFromDecorationId("ann--1"))
        assertNull(ReadiumDecorationMapper.annotationIdFromDecorationId("search-1"))
        assertNull(ReadiumDecorationMapper.annotationIdFromDecorationId("ann-x"))
        assertNull(ReadiumDecorationMapper.annotationIdFromDecorationId("ann-"))

        assertEquals("ann-11", ReadiumDecorationMapper.annotationDecorationId(11L))
        assertEquals("ann-11-underline", ReadiumDecorationMapper.noteUnderlineDecorationId(11L))
        assertEquals("search-4", ReadiumDecorationMapper.searchDecorationId(4))
        assertEquals(4, ReadiumDecorationMapper.searchIndexFromDecorationId("search-4"))
        assertNull(ReadiumDecorationMapper.searchIndexFromDecorationId("ann-4"))
        assertNull(ReadiumDecorationMapper.searchIndexFromDecorationId("search-x"))
    }

    @Test
    fun `annotation without a quote is skipped and bookmark-only lists produce no decorations`() {
        val loaded = openSample()
        val locatorMapper = ReadiumLocatorMapper(loaded.publication, "hash-deco")
        val mapper = ReadiumDecorationMapper(
            toReadiumLocator = { locator -> locatorMapper.toReadium(locator) }
        )
        val bookmark = annotation(id = 31L, kind = AnnotationKind.HIGHLIGHT).copy(
            quotedText = null,
            locator = Locator(fileHash = "hash-deco", href = "OEBPS/chapter1.xhtml", progression = 0.1)
        )
        assertEquals(emptyList<Decoration>(), mapper.annotationDecorations(listOf(bookmark)))
        assertTrue(
            mapper.searchDecorations(
                listOf(Locator(fileHash = "hash-deco", href = "OEBPS/chapter1.xhtml", highlight = null)),
                activeIndex = 0,
                searchTint = 1
            ).isEmpty()
        )
    }
}
