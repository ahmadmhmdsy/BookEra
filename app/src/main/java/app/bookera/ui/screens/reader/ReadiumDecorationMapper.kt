package app.bookera.ui.screens.reader

import androidx.compose.ui.graphics.toArgb
import app.bookera.core.contracts.Locator
import app.bookera.domain.model.AnnotationColorKey
import app.bookera.domain.model.AnnotationKind
import app.bookera.domain.model.BookAnnotation
import org.readium.r2.navigator.Decoration
import org.readium.r2.shared.publication.Locator as ReadiumLocator

/**
 * Maps BookEra annotations and search results to Readium decorations.
 *
 * Readium draws quote-based decorations with TextQuoteAnchor, so the locator handed to the
 * navigator must contain the quote in text.highlight and must not carry the annotation's element
 * fragments/cssSelector: those are for jumping back to the element, not for drawing a text range.
 * The annotation's own locator keeps its fragments; only the decoration copy is stripped.
 */
internal class ReadiumDecorationMapper(
    private val toReadiumLocator: (Locator) -> ReadiumLocator?,
    private val annotationTint: (AnnotationColorKey) -> Int = { it.toDisplayColor().toArgb() }
) {

    fun annotationDecorations(annotations: List<BookAnnotation>): List<Decoration> = buildList {
        annotations.forEach { annotation ->
            if (annotation.kind == AnnotationKind.BOOKMARK || annotation.isOrphaned) return@forEach
            val quote = (annotation.quotedText ?: annotation.locator.highlight)
                ?.takeIf { it.isNotBlank() }
                ?: return@forEach
            val locator = anchoredLocator(annotation.locator, quote) ?: return@forEach
            val tint = annotationTint(annotation.colorKey)
            add(
                Decoration(
                    id = annotationDecorationId(annotation.id),
                    locator = locator,
                    style = Decoration.Style.Highlight(tint = tint)
                )
            )
            if (annotation.kind == AnnotationKind.NOTE) {
                add(
                    Decoration(
                        id = noteUnderlineDecorationId(annotation.id),
                        locator = locator,
                        style = Decoration.Style.Underline(tint = tint, isActive = false)
                    )
                )
            }
        }
    }

    fun searchDecorations(
        results: List<Locator>,
        activeIndex: Int,
        searchTint: Int
    ): List<Decoration> = results.mapIndexedNotNull { index, locator ->
        val quote = locator.highlight?.takeIf { it.isNotBlank() } ?: return@mapIndexedNotNull null
        val anchored = anchoredLocator(locator, quote) ?: return@mapIndexedNotNull null
        Decoration(
            id = searchDecorationId(index),
            locator = anchored,
            style = Decoration.Style.Underline(
                tint = searchTint,
                isActive = index == activeIndex
            )
        )
    }

    /**
     * One decoration per annotation plus one underline for a note, and one underline per search
     * match. The locator's text context comes from the stored locator; fragments and any
     * cssSelector are only used by range-from-element navigation and are removed.
     */
    private fun anchoredLocator(locator: Locator, quote: String): ReadiumLocator? {
        val mapped = toReadiumLocator(locator.copy(highlight = quote)) ?: return null
        return mapped.copy(
            locations = mapped.locations.copy(
                fragments = emptyList(),
                otherLocations = mapped.locations.otherLocations - CSS_SELECTOR_KEY
            ),
            text = ReadiumLocator.Text(
                before = locator.textBefore,
                highlight = quote,
                after = locator.textAfter
            )
        )
    }

    companion object {
        const val ANNOTATION_GROUP = "annotations"
        const val SEARCH_GROUP = "search"
        private const val CSS_SELECTOR_KEY = "cssSelector"
        private const val ANNOTATION_ID_PREFIX = "ann-"
        private const val NOTE_UNDERLINE_SUFFIX = "-underline"
        private const val SEARCH_ID_PREFIX = "search-"

        fun annotationDecorationId(annotationId: Long): String =
            "$ANNOTATION_ID_PREFIX$annotationId"

        fun noteUnderlineDecorationId(annotationId: Long): String =
            "$ANNOTATION_ID_PREFIX$annotationId$NOTE_UNDERLINE_SUFFIX"

        fun annotationIdFromDecorationId(decorationId: String): Long? {
            if (!decorationId.startsWith(ANNOTATION_ID_PREFIX)) return null
            val raw = decorationId
                .removePrefix(ANNOTATION_ID_PREFIX)
                .removeSuffix(NOTE_UNDERLINE_SUFFIX)
            return raw.toLongOrNull()
        }

        fun searchDecorationId(index: Int): String = "$SEARCH_ID_PREFIX$index"

        fun searchIndexFromDecorationId(decorationId: String): Int? {
            if (!decorationId.startsWith(SEARCH_ID_PREFIX)) return null
            return decorationId.removePrefix(SEARCH_ID_PREFIX).toIntOrNull()
        }
    }
}
