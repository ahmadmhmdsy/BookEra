package app.bookera.ui.screens.reader

import app.bookera.core.contracts.Locator
import app.bookera.data.repository.AnnotationRepository
import app.bookera.domain.model.AnnotationColorKey
import app.bookera.domain.model.AnnotationKind
import app.bookera.domain.model.BookAnnotation
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Text selection and highlights on the pages of a paged book that has real text (PDF). */
internal class ReaderPagedTextActions(
    private val session: ReaderSession,
    private val annotationRepository: AnnotationRepository,
    private val pages: ReaderPagedCache,
    private val annotations: ReaderAnnotationActions
) {

    /** Selects the word at a point given as fractions of the page. Does nothing on empty paper. */
    fun onLongPressPage(pageIndex: Int, x: Float, y: Float) {
        session.scope.launch {
            val text = pages.loadPageText(pageIndex) ?: return@launch
            val offset = text.charAt(x, y) ?: return@launch
            val (start, end) = ReflowSelectionHelper.expandWordRangeAt(text.text, offset) ?: return@launch
            select(text.text, TextRangeSelection(pageIndex, start, end))
        }
    }

    /** The handles never pass each other, so at least one character stays selected. */
    fun moveSelectionHandle(isStartHandle: Boolean, offset: Int) {
        val selection = session.uiState.value.activeSelection ?: return
        val text = pages.pagedTextLru[selection.unitIndex]?.text ?: return
        val start = selection.normalizedStart
        val end = selection.normalizedEnd
        val moved = if (isStartHandle) {
            selection.copy(startOffset = offset.coerceIn(0, end - 1), endOffset = end)
        } else {
            selection.copy(startOffset = start, endOffset = offset.coerceIn(start + 1, text.length))
        }
        if (moved != selection) select(text, moved)
    }

    fun saveHighlight(colorKey: AnnotationColorKey, noteText: String?) {
        val book = session.activeBook ?: return
        val doc = session.openedDocument ?: return
        val selection = session.uiState.value.activeSelection ?: return
        session.scope.launch {
            val pageText = pages.loadPageText(selection.unitIndex) ?: return@launch
            val text = pageText.text
            val start = selection.normalizedStart.coerceIn(0, text.length)
            val end = selection.normalizedEnd.coerceIn(start, text.length)
            if (end <= start) return@launch

            val selected = text.substring(start, end)
            fun locatorAt(offset: Int) = doc.resolve(
                Locator(
                    fileHash = book.fileHash,
                    page = selection.unitIndex,
                    charOffset = offset,
                    progression = offset.toDouble() / text.length,
                    textBefore = text.substring((start - CONTEXT_CHARS).coerceAtLeast(0), start),
                    highlight = selected,
                    textAfter = text.substring(end, (end + CONTEXT_CHARS).coerceAtMost(text.length))
                )
            )
            val note = noteText?.trim()?.takeIf { it.isNotEmpty() }
            annotationRepository.saveAnnotation(
                BookAnnotation(
                    fileHash = book.fileHash,
                    kind = if (note != null) AnnotationKind.NOTE else AnnotationKind.HIGHLIGHT,
                    locator = locatorAt(start),
                    endLocator = locatorAt(end),
                    quotedText = selected,
                    noteText = note,
                    colorKey = colorKey,
                    isOrphaned = false,
                    bookTitleSnapshot = book.title,
                    rects = pageText.rectsFor(start, end)
                )
            )
            annotations.clearSelection()
        }
    }

    private fun select(text: String, selection: TextRangeSelection) {
        session.uiState.update {
            it.copy(
                activeSelection = selection,
                selectedText = text.substring(selection.normalizedStart, selection.normalizedEnd),
                showNoteDialogForSelection = false
            )
        }
    }

    private companion object {
        const val CONTEXT_CHARS = 50
    }
}
