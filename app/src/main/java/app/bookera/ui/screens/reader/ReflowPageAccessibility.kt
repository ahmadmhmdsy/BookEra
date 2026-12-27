package app.bookera.ui.screens.reader

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import app.bookera.R
import app.bookera.reader.reflow.PageElement
import app.bookera.reader.reflow.ReflowPage

/**
 * Plain text of the visible part of a reflow page, for accessibility and tests.
 *
 * A page is drawn on a canvas, so without this the page has no readable content for TalkBack.
 * Text slices contribute only the lines placed on this page (not the whole StaticLayout), image
 * elements contribute their alt text, and separators contribute nothing. Images without alt text
 * are skipped rather than guessed at.
 */
internal fun ReflowPage.accessibleText(): String {
    val parts = buildList {
        for (element in elements) {
            when (element) {
                is PageElement.TextSlice -> {
                    val layout = element.layout
                    val text = layout.text
                    val lineCount = layout.lineCount
                    if (lineCount <= 0 || text.isEmpty()) continue
                    val firstLine = element.firstLine.coerceIn(0, lineCount - 1)
                    val lastLine = element.lastLine.coerceIn(firstLine, lineCount - 1)
                    val start = layout.getLineStart(firstLine).coerceIn(0, text.length)
                    val end = layout.getLineEnd(lastLine).coerceIn(start, text.length)
                    if (end > start) {
                        add(text.subSequence(start, end).toString().trim())
                    }
                }
                is PageElement.ImageElement -> {
                    element.alt?.trim()?.takeIf { it.isNotEmpty() }?.let(::add)
                }
                is PageElement.SeparatorElement -> Unit
            }
        }
    }
    return parts.filter { it.isNotEmpty() }.joinToString("\n")
}

/**
 * The spoken label for one reflow page: "Page X of Y." followed by the page's visible text, or
 * just the page number for a page that has no readable text (for example an image-only page).
 */
@Composable
internal fun rememberReflowPageDescription(
    page: ReflowPage?,
    pageNumber: Int,
    pageCount: Int
): String {
    if (page == null) return ""
    val text = remember(page) { page.accessibleText() }
    return if (text.isBlank()) {
        stringResource(R.string.reader_a11y_page_number, pageNumber, pageCount)
    } else {
        stringResource(R.string.reader_a11y_page_with_text, pageNumber, pageCount, text)
    }
}
