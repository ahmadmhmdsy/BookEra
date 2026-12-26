package app.bookera.ui.screens.reader

import app.bookera.core.contracts.LayoutKind
import app.bookera.core.contracts.Locator
import app.bookera.core.contracts.OpenedDocument
import app.bookera.data.repository.AnnotationRepository
import app.bookera.domain.model.AnnotationColorKey
import app.bookera.domain.model.AnnotationKind
import app.bookera.domain.model.BookAnnotation
import app.bookera.domain.reader.PagedPageRenderer
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Text selection, highlights, notes and bookmarks. */
internal class ReaderAnnotationActions(
    private val session: ReaderSession,
    private val annotationRepository: AnnotationRepository,
    private val anchors: ReaderAnchors,
    private val navigator: ReaderNavigator,
    private val loader: ReaderDocumentLoader
) {

    fun observeAnnotations() {
        session.scope.launch {
            annotationRepository.observeAnnotationsForBook(session.fileHash)
                .collect { all ->
                    val bookmarks = all.filter { it.kind == AnnotationKind.BOOKMARK }
                    val quotes = all.filter {
                        it.kind == AnnotationKind.HIGHLIGHT || it.kind == AnnotationKind.NOTE
                    }
                    session.uiState.update { state ->
                        val ready = state.contentState as? ReaderContentState.Ready
                        val refreshedEditing = state.editingAnnotation?.let { editing ->
                            all.firstOrNull { it.id == editing.id }
                        }
                        state.copy(
                            bookmarks = bookmarks,
                            quotesAndNotes = quotes,
                            currentUnitHighlights = anchors.computeHighlightsForUnit(ready, quotes),
                            editingAnnotation = refreshedEditing,
                            isCurrentPositionBookmarked = anchors.isBookmarkedOnCurrentPage(
                                ready = ready,
                                bookmarks = bookmarks
                            )
                        )
                    }
                }
        }
    }

    fun onLongPressAtCharOffset(charOffset: Int) {
        val ready = session.uiState.value.contentState as? ReaderContentState.Ready ?: return
        if (ready.layoutKind != LayoutKind.REFLOWABLE || session.currentUnitPlainText.isEmpty()) return
        val range = ReflowSelectionHelper.expandWordRangeAt(session.currentUnitPlainText, charOffset) ?: return
        val (start, end) = range
        session.uiState.update {
            it.copy(
                activeSelection = TextRangeSelection(
                    unitIndex = ready.currentUnitIndex,
                    startOffset = start,
                    endOffset = end
                ),
                selectedText = session.currentUnitPlainText.substring(start, end),
                showNoteDialogForSelection = false
            )
        }
    }

    fun updateSelectionHandle(isStartHandle: Boolean, newUnitOffset: Int) {
        val selection = session.uiState.value.activeSelection ?: return
        val ready = session.uiState.value.contentState as? ReaderContentState.Ready ?: return
        if (selection.unitIndex != ready.currentUnitIndex || session.currentUnitPlainText.isEmpty()) return
        val maxLen = session.currentUnitPlainText.length
        val clamped = newUnitOffset.coerceIn(0, maxLen)
        val rawStart = if (isStartHandle) clamped else selection.startOffset
        val rawEnd = if (isStartHandle) selection.endOffset else clamped
        val normStart = minOf(rawStart, rawEnd).coerceIn(0, maxLen)
        val normEnd = maxOf(rawStart, rawEnd).coerceIn(0, maxLen)
        if (normEnd <= normStart) return
        session.uiState.update {
            it.copy(
                activeSelection = TextRangeSelection(
                    unitIndex = selection.unitIndex,
                    startOffset = normStart,
                    endOffset = normEnd
                ),
                selectedText = session.currentUnitPlainText.substring(normStart, normEnd)
            )
        }
    }

    fun onCrossPageSelectionEdge(isStartHandle: Boolean, goNextPage: Boolean) {
        val selection = session.uiState.value.activeSelection ?: return
        val ready = session.uiState.value.contentState as? ReaderContentState.Ready ?: return
        val paginated = ready.paginatedUnit ?: return
        if (selection.unitIndex != ready.currentUnitIndex) return

        val targetPageIdx = if (goNextPage) {
            (ready.currentPageInUnit + 1).takeIf { it < paginated.pageCount }
        } else {
            (ready.currentPageInUnit - 1).takeIf { it >= 0 }
        } ?: return

        val targetPage = paginated.pages.getOrNull(targetPageIdx) ?: return
        navigator.goToPageInUnit(targetPageIdx)

        val edgeOffset = if (goNextPage) {
            targetPage.startCharOffset.coerceAtLeast(selection.startOffset + 1)
        } else {
            targetPage.endCharOffset.coerceAtMost(selection.endOffset - 1)
        }
        updateSelectionHandle(isStartHandle = isStartHandle, newUnitOffset = edgeOffset)
    }

    fun clearSelection() {
        session.uiState.update {
            it.copy(
                activeSelection = null,
                selectedText = "",
                showNoteDialogForSelection = false
            )
        }
    }

    fun showSelectionNoteDialog() {
        if (session.uiState.value.activeSelection?.isValid == true) {
            session.uiState.update { it.copy(showNoteDialogForSelection = true) }
        }
    }

    fun dismissSelectionNoteDialog() {
        session.uiState.update { it.copy(showNoteDialogForSelection = false) }
    }

    fun saveHighlightFromSelection(
        colorKey: AnnotationColorKey,
        noteText: String? = null
    ) {
        val book = session.activeBook ?: return
        val doc = session.openedDocument ?: return
        val ready = session.uiState.value.contentState as? ReaderContentState.Ready ?: return
        val selection = session.uiState.value.activeSelection ?: return
        if (!selection.isValid || selection.unitIndex != ready.currentUnitIndex) return

        val unitText = session.currentUnitPlainText
        val start = selection.normalizedStart.coerceIn(0, unitText.length)
        val end = selection.normalizedEnd.coerceIn(start, unitText.length)
        if (end <= start) return

        val selected = unitText.substring(start, end)
        val beforeStart = (start - 50).coerceAtLeast(0)
        val afterEnd = (end + 50).coerceAtMost(unitText.length)
        val textBefore = unitText.substring(beforeStart, start)
        val textAfter = unitText.substring(end, afterEnd)
        val href = session.currentUnitHref ?: session.tocHrefForUnit(doc, ready.currentUnitIndex)

        val startProg = if (unitText.isNotEmpty()) {
            (start.toDouble() / unitText.length.toDouble()).coerceIn(0.0, 1.0)
        } else {
            0.0
        }
        val endProg = if (unitText.isNotEmpty()) {
            (end.toDouble() / unitText.length.toDouble()).coerceIn(0.0, 1.0)
        } else {
            0.0
        }

        val startLocator = Locator(
            fileHash = book.fileHash,
            href = href,
            charOffset = start,
            progression = startProg,
            totalProgression = session.computeTotalProgression(ready.currentUnitIndex, startProg),
            textBefore = textBefore,
            highlight = selected,
            textAfter = textAfter
        )
        val endLocator = Locator(
            fileHash = book.fileHash,
            href = href,
            charOffset = end,
            progression = endProg,
            totalProgression = session.computeTotalProgression(ready.currentUnitIndex, endProg),
            textBefore = textBefore,
            highlight = selected,
            textAfter = textAfter
        )
        val trimmedNote = noteText?.trim()?.takeIf { it.isNotEmpty() }
        val kind = if (trimmedNote != null) AnnotationKind.NOTE else AnnotationKind.HIGHLIGHT

        session.scope.launch {
            annotationRepository.saveAnnotation(
                BookAnnotation(
                    fileHash = book.fileHash,
                    kind = kind,
                    locator = startLocator,
                    endLocator = endLocator,
                    quotedText = selected,
                    noteText = trimmedNote,
                    colorKey = colorKey,
                    isOrphaned = false,
                    bookTitleSnapshot = book.title
                )
            )
            clearSelection()
        }
    }

    fun openEditAnnotation(annotation: BookAnnotation) {
        session.uiState.update {
            it.copy(
                editingAnnotation = annotation,
                activeSelection = null,
                selectedText = "",
                showNoteDialogForSelection = false
            )
        }
    }

    fun dismissEditAnnotation() {
        session.uiState.update { it.copy(editingAnnotation = null) }
    }

    fun updateAnnotationColor(annotationId: Long, colorKey: AnnotationColorKey) {
        val target = session.uiState.value.quotesAndNotes.firstOrNull { it.id == annotationId }
            ?: session.uiState.value.editingAnnotation?.takeIf { it.id == annotationId }
            ?: return
        val updated = target.copy(
            colorKey = colorKey,
            updatedAt = System.currentTimeMillis()
        )
        session.scope.launch {
            annotationRepository.updateAnnotation(updated)
        }
    }

    fun updateAnnotationNote(annotationId: Long, noteText: String?) {
        val target = session.uiState.value.quotesAndNotes.firstOrNull { it.id == annotationId }
            ?: session.uiState.value.editingAnnotation?.takeIf { it.id == annotationId }
            ?: return
        val cleaned = noteText?.trim()?.takeIf { it.isNotEmpty() }
        val nextKind = when {
            cleaned != null -> AnnotationKind.NOTE
            target.kind == AnnotationKind.NOTE -> AnnotationKind.HIGHLIGHT
            else -> target.kind
        }
        val updated = target.copy(
            kind = nextKind,
            noteText = cleaned,
            updatedAt = System.currentTimeMillis()
        )
        session.scope.launch {
            annotationRepository.updateAnnotation(updated)
        }
    }

    fun deleteAnnotationById(annotationId: Long) {
        if (session.uiState.value.editingAnnotation?.id == annotationId) {
            session.uiState.update { it.copy(editingAnnotation = null) }
        }
        session.scope.launch {
            annotationRepository.deleteAnnotation(annotationId)
        }
    }

    fun jumpToAnnotation(annotation: BookAnnotation) {
        val doc = session.openedDocument ?: return
        val idx = session.resolveUnitIndex(doc, annotation.locator)
        val resolvedOffset = annotation.locator.charOffset ?: 0
        val renderer = doc as? PagedPageRenderer
        if (doc.layoutKind == LayoutKind.PAGED && session.pageView.splitSpreads && renderer != null) {
            // A highlight on a spread needs the page's shape before its half can be told.
            session.scope.launch {
                loader.pages.ensureAspectRatio(renderer, idx)
                if (session.openedDocument !== doc) return@launch
                navigateToAnnotation(doc, idx, annotation, resolvedOffset)
            }
        } else {
            navigateToAnnotation(doc, idx, annotation, resolvedOffset)
        }
    }

    private fun navigateToAnnotation(
        doc: OpenedDocument,
        idx: Int,
        annotation: BookAnnotation,
        resolvedOffset: Int
    ) {
        val ready = session.uiState.value.contentState as? ReaderContentState.Ready
        val slots = session.pageSlotsFor(doc.units)
        val targetHalf = if (doc.layoutKind == LayoutKind.PAGED && slots.isSplit(idx)) {
            // A highlight has rects; a bookmark saved on a half carries it in its progression.
            annotation.rects.firstOrNull()?.let { rect ->
                slots.halfShowing(idx, rect, ready?.isRtlPageTurn ?: false)
            } ?: session.halfIn(annotation.locator)
        } else {
            0
        }
        navigator.navigateWithHistory(
            annotation.locator.copy(
                href = annotation.locator.href ?: session.tocHrefForUnit(doc, idx),
                charOffset = resolvedOffset
            ),
            targetHalf
        )
    }

    fun jumpToBookmark(bookmark: BookAnnotation) {
        jumpToAnnotation(bookmark)
    }

    fun toggleBookmarkAtCurrentPosition() {
        val book = session.activeBook ?: return
        val ready = session.uiState.value.contentState as? ReaderContentState.Ready ?: return
        val existing = anchors.findBookmarkOnCurrentPage(ready, session.uiState.value.bookmarks)
        session.scope.launch {
            if (existing != null) {
                annotationRepository.deleteAnnotation(existing.id)
            } else {
                val locator = session.buildCurrentLocator(ready) ?: return@launch
                val snippet = buildBookmarkSnippet(ready, locator)
                annotationRepository.saveAnnotation(
                    BookAnnotation(
                        fileHash = book.fileHash,
                        kind = AnnotationKind.BOOKMARK,
                        locator = locator,
                        quotedText = snippet,
                        bookTitleSnapshot = book.title
                    )
                )
            }
        }
    }

    fun deleteBookmark(annotationId: Long) {
        deleteAnnotationById(annotationId)
    }

    private fun buildBookmarkSnippet(ready: ReaderContentState.Ready, locator: Locator): String {
        val text = session.currentUnitPlainText
        if (text.isEmpty()) return ready.unitTitle ?: session.uiState.value.bookTitle
        val start = (locator.charOffset ?: 0).coerceIn(0, text.length)
        val end = (start + 96).coerceAtMost(text.length)
        val excerpt = text.substring(start, end).replace(Regex("""\s+"""), " ").trim()
        return excerpt.ifEmpty { ready.unitTitle ?: session.uiState.value.bookTitle }
    }
}
