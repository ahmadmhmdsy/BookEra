package app.bookera.ui.screens.reader

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.bookera.core.contracts.Locator
import app.bookera.domain.model.BookAnnotation
import app.bookera.domain.model.PageRect
import app.bookera.domain.reader.PageRegion
import app.bookera.domain.reader.PageText
import app.bookera.ui.theme.LocalAppThemeTokens

private val InactiveMatchColor = Color(255, 213, 79, 95)
private val ActiveMatchColor = Color(255, 138, 0, 175)
private const val SELECTION_ALPHA = 0.33f
private const val HIGHLIGHT_ALPHA = 94

/** What is drawn over the pages of a paged book that has text, and what touching it does. */
@Immutable
data class PagedTextLayer(
    val highlights: List<BookAnnotation>,
    val searchResults: List<Locator>,
    val activeMatch: Locator?,
    /** Changes when the reader is sent to [activeMatch]. */
    val matchJumpCount: Int,
    val selection: TextRangeSelection?,
    val onRequestText: (pageIndex: Int) -> Unit,
    /** Places are fractions of the page. */
    val onLongPress: (pageIndex: Int, x: Float, y: Float) -> Unit,
    val onMoveHandle: (isStart: Boolean, offset: Int) -> Unit,
    val onHighlightTap: (BookAnnotation) -> Unit,
    val onClearSelection: () -> Unit,
    /** Where the selection stands on the screen, handles included, in pixels of the root. */
    val onSelectionPlaced: (topPx: Float, bottomPx: Float) -> Unit = { _, _ -> }
)

/** Must cover exactly the picture of the page. [zoom] keeps handles and lines the same size on screen. */
@Composable
internal fun PagedTextOverlay(
    pageIndex: Int,
    text: PageText?,
    layer: PagedTextLayer,
    zoom: () -> Float,
    /** A page only sees its own fingers, and a pinch may span two pages. */
    isPinching: () -> Boolean,
    modifier: Modifier = Modifier,
    /** The part of the page that is on screen; the overlay still covers the whole picture. */
    region: PageRegion = PageRegion.WHOLE,
    testTag: String = "paged_text_overlay_$pageIndex"
) {
    val accent = LocalAppThemeTokens.current.primary
    val highlights = remember(layer.highlights, pageIndex) {
        layer.highlights.filter { it.locator.page == pageIndex && it.rects.isNotEmpty() }
    }
    val matches = remember(layer.searchResults, pageIndex) {
        layer.searchResults.filter { it.page == pageIndex }
    }
    val selection = layer.selection?.takeIf { it.unitIndex == pageIndex }
    val matchRects = remember(text, matches) {
        matches.map { match -> match to text?.rectsFor(match).orEmpty() }
    }
    val selectionRects = remember(text, selection) {
        if (text == null || selection == null) {
            emptyList()
        } else {
            text.rectsFor(selection.normalizedStart, selection.normalizedEnd)
        }
    }

    val needsText = matches.isNotEmpty() || selection != null
    LaunchedEffect(pageIndex, needsText) {
        if (needsText) layer.onRequestText(pageIndex)
    }

    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null, neverEqualPolicy()) }
    val handleSpace = with(LocalDensity.current) { (HandleRadius * 2).toPx() }
    LaunchedEffect(coordinates, selectionRects, region) {
        val placed = coordinates?.takeIf { it.isAttached } ?: return@LaunchedEffect
        if (selectionRects.isEmpty()) return@LaunchedEffect
        val top = selectionRects.minOf { it.top }
        val bottom = selectionRects.maxOf { it.bottom }
        // A half that does not show the selection must not move the toolbar.
        if (bottom <= region.top || top >= region.bottom) return@LaunchedEffect
        val visibleTop = maxOf(top, region.top) * placed.size.height
        val visibleBottom = minOf(bottom, region.bottom) * placed.size.height
        layer.onSelectionPlaced(
            placed.localToRoot(Offset(0f, visibleTop)).y,
            placed.localToRoot(Offset(0f, visibleBottom)).y + handleSpace
        )
    }

    val latestLayer by rememberUpdatedState(layer)
    val latestText by rememberUpdatedState(text)
    val latestSelection by rememberUpdatedState(selection)
    val latestHighlights by rememberUpdatedState(highlights)

    Canvas(
        modifier = modifier
            .testTag(testTag)
            .onGloballyPositioned { coordinates = it }
            .pointerInput(pageIndex) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (down.isConsumed) return@awaitEachGesture
                    val touchedHandle = latestText?.let { pageText ->
                        latestSelection?.let { nearestHandle(pageText, it, down.position, size, HandleReach.toPx() / zoom()) }
                    }
                    if (touchedHandle != null) {
                        down.consume()
                        dragHandle(down, touchedHandle) { isStart, x, y ->
                            latestText?.caretAt(x, y)?.let { latestLayer.onMoveHandle(isStart, it) }
                        }
                        return@awaitEachGesture
                    }

                    var tap: PointerInputChange? = null
                    val ended = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                        tap = awaitTap(down, viewConfiguration.touchSlop / zoom())
                        true
                    }
                    val x = down.position.x / size.width
                    val y = down.position.y / size.height
                    if (ended == null && isPinching()) return@awaitEachGesture
                    if (ended == null) {
                        latestLayer.onLongPress(pageIndex, x, y)
                        // Nobody else may take the rest of this touch for a tap or a swipe.
                        consumeUntilUp()
                    } else if (tap != null && latestSelection == null) {
                        val touched = latestHighlights.lastOrNull { it.rects.any { rect -> rect.contains(x, y) } }
                        if (touched != null) {
                            tap?.consume()
                            latestLayer.onHighlightTap(touched)
                        }
                    }
                }
            }
    ) {
        val line = 1.5.dp.toPx() / zoom()
        for (highlight in highlights) {
            val fill = Color(highlight.colorKey.toHighlightFillArgb(alpha = HIGHLIGHT_ALPHA))
            for (rect in highlight.rects) {
                drawPageRect(rect, fill)
                if (!highlight.noteText.isNullOrBlank()) {
                    drawLine(
                        color = highlight.colorKey.toDisplayColor(),
                        start = Offset(rect.left * size.width, rect.bottom * size.height),
                        end = Offset(rect.right * size.width, rect.bottom * size.height),
                        strokeWidth = line
                    )
                }
            }
        }
        for ((match, rects) in matchRects) {
            val color = if (match == layer.activeMatch) ActiveMatchColor else InactiveMatchColor
            rects.forEach { drawPageRect(it, color) }
        }
        selectionRects.forEach { drawPageRect(it, accent.copy(alpha = SELECTION_ALPHA)) }
        if (text != null && selection != null) {
            for (isStart in listOf(true, false)) {
                val handle = text.handleLine(selection, isStart) ?: continue
                val radius = HandleRadius.toPx() / zoom()
                val x = handle.left * size.width
                val bottom = handle.bottom * size.height
                drawLine(accent, Offset(x, handle.top * size.height), Offset(x, bottom), strokeWidth = line)
                drawCircle(accent, radius, Offset(x, bottom + radius))
            }
        }
    }
}

/** Where a search match stands on its page. */
internal fun PageText.rectsFor(match: Locator): List<PageRect> {
    val start = match.charOffset ?: return emptyList()
    return rectsFor(start, start + match.highlight.orEmpty().length)
}

private fun PageText.handleLine(selection: TextRangeSelection, isStart: Boolean): PageRect? =
    handleLine(selection.normalizedStart, selection.normalizedEnd, atStart = isStart)

private fun DrawScope.drawPageRect(rect: PageRect, color: Color) {
    val height = (rect.bottom - rect.top) * size.height
    drawRoundRect(
        color = color,
        topLeft = Offset(rect.left * size.width, rect.top * size.height),
        size = Size((rect.right - rect.left) * size.width, height),
        cornerRadius = CornerRadius(height * 0.15f)
    )
}

private val HandleRadius = 8.dp
private val HandleReach = 24.dp

/** [line] is where the handle stood when it was touched. */
private class TouchedHandle(val isStart: Boolean, val line: PageRect)

private fun nearestHandle(
    text: PageText,
    selection: TextRangeSelection,
    position: Offset,
    size: IntSize,
    reach: Float
): TouchedHandle? = listOf(false, true)
    .mapNotNull { isStart -> text.handleLine(selection, isStart)?.let { TouchedHandle(isStart, it) } }
    .map { handle ->
        // The dot hangs below the line, so the lower end is the one people aim for.
        val nearest = Offset(
            handle.line.left * size.width,
            position.y.coerceIn(handle.line.top * size.height, handle.line.bottom * size.height + reach / 2f)
        )
        handle to (position - nearest).getDistance()
    }
    .filter { (_, distance) -> distance <= reach }
    .minByOrNull { (_, distance) -> distance }
    ?.first

/** Keeps the distance between finger and text, so the handle does not jump when it is touched. */
private suspend fun AwaitPointerEventScope.dragHandle(
    down: PointerInputChange,
    handle: TouchedHandle,
    onMove: (isStart: Boolean, x: Float, y: Float) -> Unit
) {
    val start = Offset(
        handle.line.left * size.width,
        (handle.line.top + handle.line.bottom) / 2f * size.height
    )
    while (true) {
        val event = awaitPointerEvent()
        event.changes.forEach { it.consume() }
        val change = event.changes.firstOrNull { it.id == down.id } ?: return
        if (!change.pressed) return consumeUntilUp(event.changes.any { it.pressed })
        val target = start + (change.position - down.position)
        onMove(handle.isStart, target.x / size.width, target.y / size.height)
    }
}

/** The release that ends a tap, or null when the touch became something else. */
private suspend fun AwaitPointerEventScope.awaitTap(
    down: PointerInputChange,
    slop: Float
): PointerInputChange? {
    while (true) {
        val change = awaitPointerEvent().changes.singleOrNull() ?: return null
        if (change.changedToUp()) return change
        val moved = (change.position - down.position).getDistance() > slop
        if (!change.pressed || change.isConsumed || moved) return null
    }
}

private suspend fun AwaitPointerEventScope.consumeUntilUp(pressed: Boolean = true) {
    var stillPressed = pressed
    while (stillPressed) {
        val event = awaitPointerEvent()
        event.changes.forEach { it.consume() }
        stillPressed = event.changes.any { it.pressed }
    }
}
