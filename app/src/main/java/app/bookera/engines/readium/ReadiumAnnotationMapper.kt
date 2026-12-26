package app.bookera.engines.readium

import app.bookera.core.contracts.Locator
import app.bookera.domain.model.AnnotationColorKey
import app.bookera.domain.model.AnnotationKind
import app.bookera.domain.model.BookAnnotation
import app.bookera.domain.reader.ReaderTextUtils
import kotlin.math.abs
import org.readium.r2.shared.publication.Locator as ReadiumLocator

/**
 * A selection captured from Readium, ready to be shown in the toolbar or saved as a highlight.
 * [startLocator] carries BookEra's href with the fragment, Readium's text context trimmed to the
 * same ~32 characters the built-in reader keeps, and the trimmed quote.
 */
internal data class ReadiumSelectionDraft(
    val selectionLocator: ReadiumLocator,
    val startLocator: Locator,
    val endLocator: Locator,
    val selectedText: String
)

/**
 * Converts Readium selections, bookmarks and locators into BookEra annotations. Readium exposes
 * only one locator for a text selection, so the paired end locator is an end anchor: its
 * textBefore ends with the selected passage while the quote itself is not repeated. The start
 * locator remains the canonical position for jumping and decoration anchoring.
 */
internal object ReadiumAnnotationMapper {

    const val TEXT_CONTEXT_LENGTH = 32
    const val BOOKMARK_SNIPPET_LENGTH = 96
    const val BOOKMARK_PROGRESSION_TOLERANCE = 0.01
    private val whitespace = Regex("\\s+")

    fun selectionDraft(selectionLocator: ReadiumLocator, fileHash: String): ReadiumSelectionDraft? {
        val rawHighlight = selectionLocator.text.highlight?.takeIf { it.isNotBlank() } ?: return null
        val selectedText = rawHighlight.trim()
        if (selectedText.isEmpty()) return null
        val start = ReadiumLocatorMapper.toBookEraLocator(selectionLocator, fileHash).copy(
            textBefore = selectionLocator.text.before?.takeLast(TEXT_CONTEXT_LENGTH),
            highlight = selectedText,
            textAfter = selectionLocator.text.after?.take(TEXT_CONTEXT_LENGTH)
        )
        return ReadiumSelectionDraft(
            selectionLocator = selectionLocator,
            startLocator = start,
            endLocator = endLocatorFor(start, selectedText),
            selectedText = selectedText
        )
    }

    fun endLocatorFor(start: Locator, selectedText: String): Locator = start.copy(
        textBefore = (start.textBefore.orEmpty() + selectedText).takeLast(TEXT_CONTEXT_LENGTH),
        highlight = null,
        textAfter = start.textAfter
    )

    fun annotationFromSelection(
        draft: ReadiumSelectionDraft,
        fileHash: String,
        bookTitle: String,
        colorKey: AnnotationColorKey,
        noteText: String? = null,
        now: Long = System.currentTimeMillis()
    ): BookAnnotation {
        val cleanedNote = noteText?.trim()?.takeIf { it.isNotEmpty() }
        return BookAnnotation(
            fileHash = fileHash,
            kind = if (cleanedNote != null) AnnotationKind.NOTE else AnnotationKind.HIGHLIGHT,
            locator = draft.startLocator.copy(fileHash = fileHash),
            endLocator = draft.endLocator.copy(fileHash = fileHash),
            quotedText = draft.selectedText,
            noteText = cleanedNote,
            colorKey = colorKey,
            bookTitleSnapshot = bookTitle,
            isOrphaned = false,
            createdAt = now,
            updatedAt = now
        )
    }

    /** Builds a bookmark at the current position using a short readable snippet as its label. */
    fun bookmarkFromLocator(
        fileHash: String,
        bookTitle: String,
        locator: Locator,
        chapterTitle: String?,
        now: Long = System.currentTimeMillis()
    ): BookAnnotation = BookAnnotation(
        fileHash = fileHash,
        kind = AnnotationKind.BOOKMARK,
        locator = locator.copy(fileHash = fileHash),
        quotedText = bookmarkSnippet(locator, chapterTitle, bookTitle),
        bookTitleSnapshot = bookTitle,
        createdAt = now,
        updatedAt = now
    )

    fun bookmarkSnippet(locator: Locator, chapterTitle: String?, bookTitle: String): String {
        val excerpt = listOfNotNull(locator.highlight, locator.textAfter, locator.textBefore)
            .firstOrNull { it.isNotBlank() }
            ?.replace(whitespace, " ")
            ?.trim()
            ?.take(BOOKMARK_SNIPPET_LENGTH)
            ?.takeIf { it.isNotEmpty() }
        return excerpt
            ?: chapterTitle?.trim()?.takeIf { it.isNotEmpty() }
            ?: bookTitle.trim()
    }

    fun findBookmarkAt(current: Locator, bookmarks: List<BookAnnotation>): BookAnnotation? =
        bookmarks.firstOrNull { bookmark ->
            bookmark.kind == AnnotationKind.BOOKMARK &&
                isSameBookmarkPosition(bookmark.locator, current)
        }

    /** True when two positions are in the same resource and within the bookmark tolerance. */
    fun isSameBookmarkPosition(first: Locator, second: Locator): Boolean {
        val firstHref = first.href?.substringBefore('#')
        val secondHref = second.href?.substringBefore('#')
        if (firstHref == null || secondHref == null || firstHref != secondHref) return false
        return abs(first.progression - second.progression) <= BOOKMARK_PROGRESSION_TOLERANCE
    }

    fun bookmarksOf(annotations: List<BookAnnotation>): List<BookAnnotation> =
        annotations.filter { it.kind == AnnotationKind.BOOKMARK }

    fun quotesAndNotesOf(annotations: List<BookAnnotation>): List<BookAnnotation> =
        annotations.filter { it.kind == AnnotationKind.HIGHLIGHT || it.kind == AnnotationKind.NOTE }

    /**
     * Collapses whitespace so a probe matches Readium's extracted text, which normalizes runs of
     * whitespace, while keeping the full quote so partially deleted passages still count as
     * unfindable.
     */
    fun quoteProbe(quotedText: String?): String? =
        quotedText?.replace(whitespace, " ")?.trim()?.takeIf { it.isNotEmpty() }

    fun normalizeForMatch(text: String): String =
        ReaderTextUtils.normalizeArabicForSearch(text)
            .lowercase()
            .replace(whitespace, " ")
            .trim()

    /** Checks whether any Readium search result in the same resource carries the annotation's quote. */
    fun searchConfirmsQuote(annotation: BookAnnotation, results: List<Locator>): Boolean {
        val annotationHref = annotation.locator.href?.substringBefore('#') ?: return false
        val probe = normalizeForMatch(annotation.quotedText.orEmpty())
        if (probe.isEmpty()) return false
        return results.any { result ->
            result.href?.substringBefore('#') == annotationHref &&
                normalizeForMatch(result.highlight.orEmpty()) == probe
        }
    }

}
