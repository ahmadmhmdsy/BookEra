package app.bookera.ui.screens.reader

import app.bookera.core.contracts.LayoutKind
import app.bookera.core.contracts.Locator
import app.bookera.core.contracts.OpenedDocument
import app.bookera.data.repository.AnnotationRepository
import app.bookera.domain.model.AnnotationKind
import app.bookera.domain.model.BookAnnotation
import app.bookera.domain.reader.ReaderTextUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Finds where bookmarks, highlights and search matches fall in the loaded chapter. */
internal class ReaderAnchors(
    private val session: ReaderSession,
    private val annotationRepository: AnnotationRepository
) {

    fun findBookmarkOnCurrentPage(
        ready: ReaderContentState.Ready?,
        bookmarks: List<BookAnnotation>
    ): BookAnnotation? {
        if (ready == null || bookmarks.isEmpty()) return null
        val doc = session.openedDocument
        val activeHref = session.currentUnitHref ?: doc?.let { session.tocHrefForUnit(it, ready.currentUnitIndex) }
        if (ready.layoutKind == LayoutKind.PAGED) {
            return bookmarks.firstOrNull { it.locator.page == ready.currentUnitIndex }
        }
        val paginated = ready.paginatedUnit
        val page = paginated?.pages?.getOrNull(ready.currentPageInUnit)
        return bookmarks.firstOrNull { bm ->
            val sameUnit = bm.locator.href == activeHref ||
                (bm.locator.href == null && doc != null && session.resolveUnitIndex(doc, bm.locator) == ready.currentUnitIndex)
            if (!sameUnit) return@firstOrNull false
            val offset = bm.locator.charOffset ?: 0
            if (page != null) {
                offset in page.startCharOffset..page.endCharOffset
            } else {
                offset == ready.currentCharOffset
            }
        }
    }

    fun isBookmarkedOnCurrentPage(
        ready: ReaderContentState.Ready?,
        bookmarks: List<BookAnnotation>
    ): Boolean = findBookmarkOnCurrentPage(ready, bookmarks) != null

    suspend fun reanchorBookAnnotations(doc: OpenedDocument, bookFileHash: String) {
        val existing = annotationRepository.getAnnotationsForBook(bookFileHash)
        if (existing.isEmpty()) return

        for (ann in existing) {
            if (ann.kind != AnnotationKind.HIGHLIGHT && ann.kind != AnnotationKind.NOTE) continue
            val targetHighlight = ann.locator.highlight?.takeIf { it.isNotEmpty() }
                ?: ann.quotedText?.takeIf { it.isNotEmpty() }
                ?: continue

            val unitIndex = session.resolveUnitIndex(doc, ann.locator)
            val unitText = withContext(Dispatchers.IO) {
                runCatching { doc.unitText(unitIndex) }.getOrDefault("")
            }
            val probeLocator = if (ann.locator.highlight.isNullOrEmpty()) {
                ann.locator.copy(highlight = targetHighlight)
            } else {
                ann.locator
            }
            val resolvedStart = withContext(Dispatchers.IO) {
                runCatching { doc.resolve(probeLocator) }.getOrDefault(probeLocator)
            }
            val isAnchored = ReaderTextUtils.isHighlightAnchored(
                unitText = unitText,
                locator = resolvedStart.copy(highlight = targetHighlight)
            )

            if (!isAnchored) {
                if (!ann.isOrphaned) {
                    annotationRepository.updateAnnotation(
                        ann.copy(
                            isOrphaned = true,
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                }
            } else {
                val resolvedStartOffset = (resolvedStart.charOffset ?: 0).coerceIn(0, unitText.length)
                val resolvedEndOffset = (resolvedStartOffset + targetHighlight.length).coerceAtMost(unitText.length)
                val endProg = if (unitText.isNotEmpty()) {
                    (resolvedEndOffset.toDouble() / unitText.length.toDouble()).coerceIn(0.0, 1.0)
                } else {
                    0.0
                }
                val newEndLocator = (ann.endLocator ?: resolvedStart).copy(
                    href = resolvedStart.href ?: ann.locator.href,
                    charOffset = resolvedEndOffset,
                    progression = endProg,
                    totalProgression = session.computeTotalProgression(unitIndex, endProg),
                    textBefore = resolvedStart.textBefore,
                    highlight = targetHighlight,
                    textAfter = resolvedStart.textAfter
                )
                val changed = ann.isOrphaned ||
                    ann.locator.charOffset != resolvedStart.charOffset ||
                    ann.endLocator?.charOffset != newEndLocator.charOffset
                if (changed) {
                    annotationRepository.updateAnnotation(
                        ann.copy(
                            locator = resolvedStart,
                            endLocator = newEndLocator,
                            isOrphaned = false,
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                }
            }
        }
    }

    fun computeHighlightsForUnit(
        ready: ReaderContentState.Ready?,
        annotations: List<BookAnnotation>
    ): List<HighlightRenderRange> {
        if (ready == null || ready.layoutKind != LayoutKind.REFLOWABLE || annotations.isEmpty()) {
            return emptyList()
        }
        val doc = session.openedDocument
        val activeHref = session.currentUnitHref ?: doc?.let { session.tocHrefForUnit(it, ready.currentUnitIndex) }
        return annotations.mapNotNull { ann ->
            if (ann.isOrphaned) return@mapNotNull null
            if (ann.kind != AnnotationKind.HIGHLIGHT && ann.kind != AnnotationKind.NOTE) return@mapNotNull null
            val sameUnit = when {
                ann.locator.href != null && activeHref != null -> ann.locator.href == activeHref
                doc != null -> session.resolveUnitIndex(doc, ann.locator) == ready.currentUnitIndex
                else -> false
            }
            if (!sameUnit) return@mapNotNull null
            val start = (ann.locator.charOffset ?: return@mapNotNull null).coerceAtLeast(0)
            val fallbackLen = ann.locator.highlight?.length ?: ann.quotedText?.length ?: 0
            val end = ann.endLocator?.charOffset ?: (start + fallbackLen)
            if (end <= start) return@mapNotNull null
            HighlightRenderRange(
                annotation = ann,
                startOffset = start,
                endOffset = end,
                colorKey = ann.colorKey,
                hasNote = !ann.noteText.isNullOrBlank()
            )
        }
    }

    fun computeSearchMatchesForUnit(
        ready: ReaderContentState.Ready?,
        results: List<Locator>,
        activeIndex: Int
    ): List<SearchRenderRange> {
        if (ready == null || ready.layoutKind != LayoutKind.REFLOWABLE || results.isEmpty()) {
            return emptyList()
        }
        val doc = session.openedDocument
        val activeHref = session.currentUnitHref ?: doc?.let { session.tocHrefForUnit(it, ready.currentUnitIndex) }
        return results.mapIndexedNotNull { idx, loc ->
            val sameUnit = when {
                loc.href != null && activeHref != null -> loc.href == activeHref
                doc != null -> session.resolveUnitIndex(doc, loc) == ready.currentUnitIndex
                else -> false
            }
            if (!sameUnit) return@mapIndexedNotNull null
            val start = loc.charOffset ?: return@mapIndexedNotNull null
            val len = loc.highlight?.length?.coerceAtLeast(1) ?: return@mapIndexedNotNull null
            SearchRenderRange(
                matchIndex = idx,
                startOffset = start,
                endOffset = start + len,
                isActive = idx == activeIndex
            )
        }
    }
}
