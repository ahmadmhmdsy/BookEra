package app.bookera.ui.screens.reader

import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.bookera.domain.model.BookAnnotation
import app.bookera.reader.reflow.BookSpanTarget
import app.bookera.reader.reflow.PageElement
import app.bookera.reader.reflow.PaginatedUnit
import app.bookera.reader.reflow.ReflowPage
import app.bookera.reader.reflow.ReflowPageHitTester
import app.bookera.ui.theme.ReaderColorTokens
import com.example.R
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

@Composable
fun ReflowPagedCanvasViewer(
    paginatedUnit: PaginatedUnit?,
    currentPageInUnit: Int,
    isRtlPageTurn: Boolean,
    colorTokens: ReaderColorTokens,
    highlights: List<HighlightRenderRange> = emptyList(),
    searchMatches: List<SearchRenderRange> = emptyList(),
    activeSelection: TextRangeSelection? = null,
    spokenSentenceRange: TextRangeSelection? = null,
    onViewportChanged: (widthPx: Int, heightPx: Int, density: Float, scaledDensity: Float) -> Unit,
    onTapZone: (TapZone) -> Unit,
    onNextPage: () -> Unit,
    onPreviousPage: () -> Unit,
    onInteractiveSpanTap: (BookSpanTarget) -> Unit = {},
    onHighlightTap: (BookAnnotation) -> Unit = {},
    onLongPressCharOffset: (Int) -> Unit = {},
    onDragSelectionHandle: (isStartHandle: Boolean, newUnitOffset: Int) -> Unit = { _, _ -> },
    onCrossPageSelectionEdge: (isStartHandle: Boolean, goNextPage: Boolean) -> Unit = { _, _ -> },
    onClearSelection: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val tapHitSlopPx = with(density) { 18.dp.toPx() }
    val handleHitRadiusPx = with(density) { 30.dp.toPx() }
    val verticalEdgeZonePx = with(density) { 34.dp.toPx() }
    val horizontalEdgeZonePx = with(density) { 18.dp.toPx() }
    var viewportWidthPx by remember { mutableIntStateOf(0) }
    var viewportHeightPx by remember { mutableIntStateOf(0) }
    val dragOffsetPx = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()

    val pages = paginatedUnit?.pages.orEmpty()
    val currentPage = pages.getOrNull(currentPageInUnit)
    val prevPage = pages.getOrNull(currentPageInUnit - 1)
    val nextPage = pages.getOrNull(currentPageInUnit + 1)

    val latestRtlTurn by rememberUpdatedState(isRtlPageTurn)
    val latestOnTapZone by rememberUpdatedState(onTapZone)
    val latestOnNextPage by rememberUpdatedState(onNextPage)
    val latestOnPrevPage by rememberUpdatedState(onPreviousPage)
    val latestOnInteractiveSpanTap by rememberUpdatedState(onInteractiveSpanTap)
    val latestOnHighlightTap by rememberUpdatedState(onHighlightTap)
    val latestOnLongPressCharOffset by rememberUpdatedState(onLongPressCharOffset)
    val latestOnDragSelectionHandle by rememberUpdatedState(onDragSelectionHandle)
    val latestOnCrossPageEdge by rememberUpdatedState(onCrossPageSelectionEdge)
    val latestOnClearSelection by rememberUpdatedState(onClearSelection)
    val latestCurrentPageObj by rememberUpdatedState(currentPage)
    val latestPageCount by rememberUpdatedState(paginatedUnit?.pageCount ?: 1)
    val latestCurrentPage by rememberUpdatedState(currentPageInUnit)
    val latestHighlights by rememberUpdatedState(highlights)
    val latestSelection by rememberUpdatedState(activeSelection)

    var lastCrossPageTurnAt by remember { mutableLongStateOf(0L) }

    // Smooth slide-in settling whenever page changes
    LaunchedEffect(paginatedUnit?.unitId, currentPageInUnit) {
        if (dragOffsetPx.value != 0f) {
            dragOffsetPx.animateTo(0f, animationSpec = tween(durationMillis = 180))
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colorTokens.background)
            .onSizeChanged { size ->
                if (size.width > 0 && size.height > 0) {
                    viewportWidthPx = size.width
                    viewportHeightPx = size.height
                    onViewportChanged(
                        size.width,
                        size.height,
                        density.density,
                        density.density * density.fontScale
                    )
                }
            }
            .pointerInput(tapHitSlopPx) {
                detectTapGestures(
                    onLongPress = { offset ->
                        val activePage = latestCurrentPageObj ?: return@detectTapGestures
                        val charOffset = ReflowSelectionHelper.findUnitOffsetAt(
                            page = activePage,
                            tapX = offset.x,
                            tapY = offset.y,
                            maxVerticalDistancePx = tapHitSlopPx * 2f
                        )
                        if (charOffset != null) {
                            latestOnLongPressCharOffset(charOffset)
                        }
                    },
                    onTap = { offset ->
                        if (latestSelection != null) {
                            latestOnClearSelection()
                            return@detectTapGestures
                        }

                        val activePage = latestCurrentPageObj
                        if (activePage != null) {
                            val hitSpan = ReflowPageHitTester.findInteractiveTargetAt(
                                page = activePage,
                                tapX = offset.x,
                                tapY = offset.y,
                                hitSlopPx = tapHitSlopPx
                            )
                            if (hitSpan != null) {
                                latestOnInteractiveSpanTap(hitSpan)
                                return@detectTapGestures
                            }

                            val hitAnnotation = ReflowSelectionHelper.findAnnotationAt(
                                page = activePage,
                                highlights = latestHighlights,
                                tapX = offset.x,
                                tapY = offset.y,
                                slopPx = 8f
                            )
                            if (hitAnnotation != null) {
                                latestOnHighlightTap(hitAnnotation)
                                return@detectTapGestures
                            }
                        }

                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val zone = when {
                            offset.x < w / 3f -> TapZone.LEFT
                            offset.x > (w * 2f) / 3f -> TapZone.RIGHT
                            else -> TapZone.CENTER
                        }
                        when (zone) {
                            TapZone.CENTER -> latestOnTapZone(TapZone.CENTER)
                            TapZone.LEFT -> {
                                val goingNext = latestRtlTurn
                                val shift = if (viewportWidthPx > 0) viewportWidthPx * 0.14f else 0f
                                scope.launch {
                                    if (shift > 0f) {
                                        dragOffsetPx.snapTo(-shift)
                                    }
                                    if (goingNext) latestOnNextPage() else latestOnPrevPage()
                                    dragOffsetPx.animateTo(0f, animationSpec = tween(durationMillis = 180))
                                }
                            }
                            TapZone.RIGHT -> {
                                val goingNext = !latestRtlTurn
                                val shift = if (viewportWidthPx > 0) viewportWidthPx * 0.14f else 0f
                                scope.launch {
                                    if (shift > 0f) {
                                        dragOffsetPx.snapTo(shift)
                                    }
                                    if (goingNext) latestOnNextPage() else latestOnPrevPage()
                                    dragOffsetPx.animateTo(0f, animationSpec = tween(durationMillis = 180))
                                }
                            }
                        }
                    }
                )
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        val width = viewportWidthPx.toFloat().coerceAtLeast(1f)
                        val offset = dragOffsetPx.value
                        val threshold = width * 0.18f
                        scope.launch {
                            when {
                                offset < -threshold -> {
                                    val goNext = !latestRtlTurn
                                    if ((goNext && latestCurrentPage < latestPageCount - 1) ||
                                        (!goNext && latestCurrentPage > 0)
                                    ) {
                                        dragOffsetPx.animateTo(-width, tween(durationMillis = 150))
                                        if (goNext) latestOnNextPage() else latestOnPrevPage()
                                        dragOffsetPx.snapTo(0f)
                                    } else {
                                        if (goNext) latestOnNextPage() else latestOnPrevPage()
                                        dragOffsetPx.animateTo(0f, tween(durationMillis = 150))
                                    }
                                }
                                offset > threshold -> {
                                    val goNext = latestRtlTurn
                                    if ((goNext && latestCurrentPage < latestPageCount - 1) ||
                                        (!goNext && latestCurrentPage > 0)
                                    ) {
                                        dragOffsetPx.animateTo(width, tween(durationMillis = 150))
                                        if (goNext) latestOnNextPage() else latestOnPrevPage()
                                        dragOffsetPx.snapTo(0f)
                                    } else {
                                        if (goNext) latestOnNextPage() else latestOnPrevPage()
                                        dragOffsetPx.animateTo(0f, tween(durationMillis = 150))
                                    }
                                }
                                else -> {
                                    dragOffsetPx.animateTo(0f, tween(durationMillis = 150))
                                }
                            }
                        }
                    },
                    onDragCancel = {
                        scope.launch { dragOffsetPx.animateTo(0f, tween(durationMillis = 150)) }
                    },
                    onHorizontalDrag = { _, dragAmount ->
                        scope.launch {
                            val width = viewportWidthPx.toFloat().coerceAtLeast(1f)
                            val nextVal = (dragOffsetPx.value + dragAmount).coerceIn(-width, width)
                            dragOffsetPx.snapTo(nextVal)
                        }
                    }
                )
            }
            .testTag("reader_reflow_paged_canvas")
    ) {
        val currentOffset = dragOffsetPx.value
        val widthFloat = viewportWidthPx.toFloat()

        // Draw adjacent incoming page during swipe/slide
        if (widthFloat > 0f && abs(currentOffset) > 0.5f) {
            val neighborPage = if (currentOffset < 0f) {
                if (isRtlPageTurn) prevPage else nextPage
            } else {
                if (isRtlPageTurn) nextPage else prevPage
            }
            if (neighborPage != null) {
                val neighborTranslateX = if (currentOffset < 0f) {
                    widthFloat + currentOffset
                } else {
                    currentOffset - widthFloat
                }
                ReflowPageCanvas(
                    page = neighborPage,
                    colorTokens = colorTokens,
                    highlights = highlights,
                    searchMatches = searchMatches,
                    activeSelection = activeSelection,
                    spokenSentenceRange = spokenSentenceRange,
                    translateX = neighborTranslateX,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        if (currentPage != null) {
            ReflowPageCanvas(
                page = currentPage,
                colorTokens = colorTokens,
                highlights = highlights,
                searchMatches = searchMatches,
                activeSelection = activeSelection,
                spokenSentenceRange = spokenSentenceRange,
                translateX = currentOffset,
                modifier = Modifier.fillMaxSize()
            )
        }

        // Front overlay intercepts handle drags cleanly before page swipe gestures
        if (activeSelection != null && currentPage != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(handleHitRadiusPx) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val sel = latestSelection ?: return@awaitEachGesture
                            val activePage = latestCurrentPageObj ?: return@awaitEachGesture
                            val (startHandle, endHandle) = ReflowSelectionHelper.computeSelectionHandles(
                                page = activePage,
                                rangeStart = sel.normalizedStart,
                                rangeEnd = sel.normalizedEnd
                            )
                            val nearStart = ReflowSelectionHelper.isNearHandle(
                                handle = startHandle,
                                tapX = down.position.x,
                                tapY = down.position.y,
                                hitRadiusPx = handleHitRadiusPx
                            )
                            val nearEnd = ReflowSelectionHelper.isNearHandle(
                                handle = endHandle,
                                tapX = down.position.x,
                                tapY = down.position.y,
                                hitRadiusPx = handleHitRadiusPx
                            )
                            if (!nearStart && !nearEnd) {
                                return@awaitEachGesture
                            }

                            var draggingStart = when {
                                nearStart && !nearEnd -> true
                                nearEnd && !nearStart -> false
                                else -> {
                                    val dStart = startHandle?.let {
                                        abs(down.position.x - it.anchorX) + abs(down.position.y - it.lineTopY)
                                    } ?: Float.MAX_VALUE
                                    val dEnd = endHandle?.let {
                                        abs(down.position.x - it.anchorX) + abs(down.position.y - it.lineBottomY)
                                    } ?: Float.MAX_VALUE
                                    dStart <= dEnd
                                }
                            }
                            down.consume()
                            val activePointerId = down.id

                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == activePointerId } ?: break
                                if (!change.pressed) {
                                    change.consume()
                                    break
                                }
                                change.consume()

                                val x = change.position.x
                                val y = change.position.y
                                val currentActivePage = latestCurrentPageObj ?: continue
                                val vw = size.width.toFloat().coerceAtLeast(1f)
                                val vh = size.height.toFloat().coerceAtLeast(1f)

                                val nextEdgeTurn: Boolean? = when {
                                    y < verticalEdgeZonePx -> false
                                    y > vh - verticalEdgeZonePx -> true
                                    !latestRtlTurn && x < horizontalEdgeZonePx -> false
                                    !latestRtlTurn && x > vw - horizontalEdgeZonePx -> true
                                    latestRtlTurn && x > vw - horizontalEdgeZonePx -> false
                                    latestRtlTurn && x < horizontalEdgeZonePx -> true
                                    else -> null
                                }

                                val now = SystemClock.uptimeMillis()
                                if (nextEdgeTurn != null && now - lastCrossPageTurnAt > 520L) {
                                    lastCrossPageTurnAt = now
                                    latestOnCrossPageEdge(draggingStart, nextEdgeTurn)
                                }

                                val offset = ReflowSelectionHelper.findUnitOffsetAt(
                                    page = currentActivePage,
                                    tapX = x,
                                    tapY = y
                                )
                                if (offset != null) {
                                    val currentSel = latestSelection
                                    if (currentSel != null) {
                                        // If dragged past the opposite anchor, swap handle role naturally
                                        val otherBound = if (draggingStart) currentSel.endOffset else currentSel.startOffset
                                        if (offset != otherBound) {
                                            latestOnDragSelectionHandle(draggingStart, offset)
                                            if (draggingStart && offset > otherBound) {
                                                draggingStart = false
                                            } else if (!draggingStart && offset < otherBound) {
                                                draggingStart = true
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    .testTag("reader_selection_handle_overlay")
            )
        }
    }
}

@Composable
fun ReflowContinuousScrollViewer(
    paginatedUnit: PaginatedUnit?,
    currentPageInUnit: Int,
    currentUnitIndex: Int,
    totalUnits: Int,
    colorTokens: ReaderColorTokens,
    highlights: List<HighlightRenderRange> = emptyList(),
    searchMatches: List<SearchRenderRange> = emptyList(),
    activeSelection: TextRangeSelection? = null,
    spokenSentenceRange: TextRangeSelection? = null,
    onViewportChanged: (widthPx: Int, heightPx: Int, density: Float, scaledDensity: Float) -> Unit,
    onCharOffsetChanged: (Int) -> Unit,
    onToggleBars: () -> Unit,
    onPreviousUnit: () -> Unit,
    onNextUnit: () -> Unit,
    onInteractiveSpanTap: (BookSpanTarget) -> Unit = {},
    onHighlightTap: (BookAnnotation) -> Unit = {},
    onLongPressCharOffset: (Int) -> Unit = {},
    onDragSelectionHandle: (isStartHandle: Boolean, newUnitOffset: Int) -> Unit = { _, _ -> },
    onClearSelection: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val tapHitSlopPx = with(density) { 18.dp.toPx() }
    val handleHitRadiusPx = with(density) { 30.dp.toPx() }
    val pages = paginatedUnit?.pages.orEmpty()
    val initialIndex = if (pages.isNotEmpty()) {
        currentPageInUnit.coerceIn(0, pages.lastIndex)
    } else {
        0
    }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = initialIndex)
    var isProgrammaticScroll by remember { mutableStateOf(false) }
    var hasCompletedInitialSync by remember(paginatedUnit?.unitId) { mutableStateOf(false) }
    val latestCurrentPage by rememberUpdatedState(currentPageInUnit)
    val latestOnInteractiveSpanTap by rememberUpdatedState(onInteractiveSpanTap)
    val latestOnHighlightTap by rememberUpdatedState(onHighlightTap)
    val latestOnLongPressCharOffset by rememberUpdatedState(onLongPressCharOffset)
    val latestOnDragSelectionHandle by rememberUpdatedState(onDragSelectionHandle)
    val latestOnClearSelection by rememberUpdatedState(onClearSelection)
    val latestOnToggleBars by rememberUpdatedState(onToggleBars)
    val latestHighlights by rememberUpdatedState(highlights)
    val latestSelection by rememberUpdatedState(activeSelection)

    LaunchedEffect(paginatedUnit?.unitId, currentPageInUnit) {
        if (pages.isNotEmpty() && currentPageInUnit in pages.indices) {
            if (listState.firstVisibleItemIndex != currentPageInUnit && !listState.isScrollInProgress) {
                isProgrammaticScroll = true
                try {
                    listState.scrollToItem(currentPageInUnit)
                } finally {
                    hasCompletedInitialSync = true
                    isProgrammaticScroll = false
                }
            } else {
                hasCompletedInitialSync = true
            }
        }
    }

    LaunchedEffect(paginatedUnit) {
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { visibleIdx ->
                if (isProgrammaticScroll) return@collect
                if (!hasCompletedInitialSync && visibleIdx != latestCurrentPage && !listState.isScrollInProgress) {
                    return@collect
                }
                val page = paginatedUnit?.pages?.getOrNull(visibleIdx) ?: return@collect
                onCharOffsetChanged(page.startCharOffset)
            }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colorTokens.background)
            .onSizeChanged { size ->
                if (size.width > 0 && size.height > 0) {
                    onViewportChanged(
                        size.width,
                        size.height,
                        density.density,
                        density.density * density.fontScale
                    )
                }
            }
            .testTag("reader_reflow_continuous_scroll")
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures {
                        if (latestSelection != null) {
                            latestOnClearSelection()
                        } else {
                            latestOnToggleBars()
                        }
                    }
                },
            contentPadding = PaddingValues(vertical = 8.dp)
        ) {
            items(
                items = pages,
                key = { "${paginatedUnit?.unitId}_${it.pageIndex}" }
            ) { page ->
                val contentBottomPx = (page.elements.maxOfOrNull { it.topPx + it.heightPx } ?: 120f)
                val topOriginPx = (page.elements.minOfOrNull { it.topPx } ?: 0f)
                val heightDp = with(density) {
                    (contentBottomPx - topOriginPx + 24f).coerceAtLeast(48f).toDp()
                }
                ReflowPageCanvas(
                    page = page,
                    colorTokens = colorTokens,
                    highlights = highlights,
                    searchMatches = searchMatches,
                    activeSelection = activeSelection,
                    spokenSentenceRange = spokenSentenceRange,
                    translateX = 0f,
                    verticalOriginOffsetPx = topOriginPx,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(heightDp)
                        .pointerInput(page.pageIndex, topOriginPx, handleHitRadiusPx) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val sel = latestSelection ?: return@awaitEachGesture
                                val (startHandle, endHandle) = ReflowSelectionHelper.computeSelectionHandles(
                                    page = page,
                                    rangeStart = sel.normalizedStart,
                                    rangeEnd = sel.normalizedEnd
                                )
                                val pageTapY = down.position.y + topOriginPx
                                val nearStart = ReflowSelectionHelper.isNearHandle(
                                    handle = startHandle,
                                    tapX = down.position.x,
                                    tapY = pageTapY,
                                    hitRadiusPx = handleHitRadiusPx
                                )
                                val nearEnd = ReflowSelectionHelper.isNearHandle(
                                    handle = endHandle,
                                    tapX = down.position.x,
                                    tapY = pageTapY,
                                    hitRadiusPx = handleHitRadiusPx
                                )
                                if (!nearStart && !nearEnd) return@awaitEachGesture

                                var draggingStart = when {
                                    nearStart && !nearEnd -> true
                                    nearEnd && !nearStart -> false
                                    else -> {
                                        val dStart = startHandle?.let {
                                            abs(down.position.x - it.anchorX) + abs(pageTapY - it.lineTopY)
                                        } ?: Float.MAX_VALUE
                                        val dEnd = endHandle?.let {
                                            abs(down.position.x - it.anchorX) + abs(pageTapY - it.lineBottomY)
                                        } ?: Float.MAX_VALUE
                                        dStart <= dEnd
                                    }
                                }
                                down.consume()
                                val activePointerId = down.id

                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == activePointerId } ?: break
                                    if (!change.pressed) {
                                        change.consume()
                                        break
                                    }
                                    change.consume()
                                    val offset = ReflowSelectionHelper.findUnitOffsetAt(
                                        page = page,
                                        tapX = change.position.x,
                                        tapY = change.position.y + topOriginPx
                                    )
                                    if (offset != null) {
                                        val currentSel = latestSelection
                                        if (currentSel != null) {
                                            val otherBound = if (draggingStart) {
                                                currentSel.endOffset
                                            } else {
                                                currentSel.startOffset
                                            }
                                            if (offset != otherBound) {
                                                latestOnDragSelectionHandle(draggingStart, offset)
                                                if (draggingStart && offset > otherBound) {
                                                    draggingStart = false
                                                } else if (!draggingStart && offset < otherBound) {
                                                    draggingStart = true
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        .pointerInput(page.pageIndex, topOriginPx, tapHitSlopPx) {
                            detectTapGestures(
                                onLongPress = { offset ->
                                    val charOffset = ReflowSelectionHelper.findUnitOffsetAt(
                                        page = page,
                                        tapX = offset.x,
                                        tapY = offset.y + topOriginPx,
                                        maxVerticalDistancePx = tapHitSlopPx * 2f
                                    )
                                    if (charOffset != null) {
                                        latestOnLongPressCharOffset(charOffset)
                                    }
                                },
                                onTap = { offset ->
                                    if (latestSelection != null) {
                                        latestOnClearSelection()
                                        return@detectTapGestures
                                    }
                                    val hit = ReflowPageHitTester.findInteractiveTargetAt(
                                        page = page,
                                        tapX = offset.x,
                                        tapY = offset.y + topOriginPx,
                                        hitSlopPx = tapHitSlopPx
                                    )
                                    if (hit != null) {
                                        latestOnInteractiveSpanTap(hit)
                                        return@detectTapGestures
                                    }
                                    val hitHighlight = ReflowSelectionHelper.findAnnotationAt(
                                        page = page,
                                        highlights = latestHighlights,
                                        tapX = offset.x,
                                        tapY = offset.y + topOriginPx,
                                        slopPx = 8f
                                    )
                                    if (hitHighlight != null) {
                                        latestOnHighlightTap(hitHighlight)
                                    } else {
                                        latestOnToggleBars()
                                    }
                                }
                            )
                        }
                )
            }

            if (totalUnits > 1) {
                item(key = "chapter_footer_$currentUnitIndex") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = onPreviousUnit,
                            enabled = currentUnitIndex > 0,
                            modifier = Modifier.testTag("reader_scroll_prev_chapter")
                        ) {
                            Text(stringResource(R.string.reader_previous), color = colorTokens.accent)
                        }
                        OutlinedButton(
                            onClick = onNextUnit,
                            enabled = currentUnitIndex < totalUnits - 1,
                            modifier = Modifier.testTag("reader_scroll_next_chapter")
                        ) {
                            Text(stringResource(R.string.reader_next), color = colorTokens.accent)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReflowPageCanvas(
    page: ReflowPage,
    colorTokens: ReaderColorTokens,
    highlights: List<HighlightRenderRange>,
    searchMatches: List<SearchRenderRange>,
    activeSelection: TextRangeSelection?,
    spokenSentenceRange: TextRangeSelection?,
    translateX: Float,
    verticalOriginOffsetPx: Float = 0f,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val cornerRadiusPx = with(density) { 4.dp.toPx() }
    val handleRadiusPx = with(density) { 7.dp.toPx() }
    val handleStrokePx = with(density) { 2.2.dp.toPx() }

    val linePaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeWidth = 2f
        }
    }
    val highlightPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    val noteUnderlinePaint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    val searchPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    val spokenPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    val spokenUnderlinePaint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    val selectionPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    val handlePaint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }

    val accentArgb = colorTokens.accent.toArgb()
    val selectionFillArgb = android.graphics.Color.argb(
        84,
        android.graphics.Color.red(accentArgb),
        android.graphics.Color.green(accentArgb),
        android.graphics.Color.blue(accentArgb)
    )
    val spokenFillArgb = android.graphics.Color.argb(
        56,
        android.graphics.Color.red(accentArgb),
        android.graphics.Color.green(accentArgb),
        android.graphics.Color.blue(accentArgb)
    )
    val spokenLineArgb = android.graphics.Color.argb(
        175,
        android.graphics.Color.red(accentArgb),
        android.graphics.Color.green(accentArgb),
        android.graphics.Color.blue(accentArgb)
    )
    val inactiveSearchArgb = android.graphics.Color.argb(95, 255, 213, 79)
    val activeSearchArgb = android.graphics.Color.argb(175, 255, 138, 0)

    Canvas(modifier = modifier.background(colorTokens.background)) {
        drawIntoCanvas { canvas ->
            val nativeCanvas = canvas.nativeCanvas
            nativeCanvas.save()
            if (translateX != 0f || verticalOriginOffsetPx != 0f) {
                nativeCanvas.translate(translateX, -verticalOriginOffsetPx)
            }

            // 1. Draw rounded-rectangle highlights behind text
            for (highlight in highlights) {
                if (highlight.endOffset <= page.startCharOffset ||
                    highlight.startOffset >= page.endCharOffset
                ) continue
                highlightPaint.color = highlight.colorKey.toHighlightFillArgb(alpha = 94)
                val rects = ReflowSelectionHelper.computeRangeRects(
                    page = page,
                    rangeStart = highlight.startOffset,
                    rangeEnd = highlight.endOffset
                )
                for (rect in rects) {
                    nativeCanvas.drawRoundRect(rect, cornerRadiusPx, cornerRadiusPx, highlightPaint)
                    if (highlight.hasNote) {
                        val baseColor = highlight.colorKey.toDisplayColor().toArgb()
                        noteUnderlinePaint.color = baseColor
                        noteUnderlinePaint.strokeWidth = 3f
                        nativeCanvas.drawLine(
                            rect.left + cornerRadiusPx * 0.5f,
                            rect.bottom,
                            rect.right - cornerRadiusPx * 0.5f,
                            rect.bottom,
                            noteUnderlinePaint
                        )
                    }
                }
            }

            // 2. Draw search match highlights behind text
            for (match in searchMatches) {
                if (match.endOffset <= page.startCharOffset ||
                    match.startOffset >= page.endCharOffset
                ) continue
                searchPaint.color = if (match.isActive) activeSearchArgb else inactiveSearchArgb
                val rects = ReflowSelectionHelper.computeRangeRects(
                    page = page,
                    rangeStart = match.startOffset,
                    rangeEnd = match.endOffset
                )
                for (rect in rects) {
                    nativeCanvas.drawRoundRect(rect, cornerRadiusPx, cornerRadiusPx, searchPaint)
                }
            }

            // 3. Draw spoken sentence highlight behind text
            if (spokenSentenceRange != null &&
                spokenSentenceRange.isValid &&
                spokenSentenceRange.normalizedEnd > page.startCharOffset &&
                spokenSentenceRange.normalizedStart < page.endCharOffset
            ) {
                spokenPaint.color = spokenFillArgb
                spokenUnderlinePaint.color = spokenLineArgb
                spokenUnderlinePaint.strokeWidth = 2.5f
                val rects = ReflowSelectionHelper.computeRangeRects(
                    page = page,
                    rangeStart = spokenSentenceRange.normalizedStart,
                    rangeEnd = spokenSentenceRange.normalizedEnd
                )
                for (rect in rects) {
                    nativeCanvas.drawRoundRect(rect, cornerRadiusPx, cornerRadiusPx, spokenPaint)
                    nativeCanvas.drawLine(
                        rect.left + cornerRadiusPx * 0.5f,
                        rect.bottom,
                        rect.right - cornerRadiusPx * 0.5f,
                        rect.bottom,
                        spokenUnderlinePaint
                    )
                }
            }

            // 4. Draw active selection highlight behind text
            if (activeSelection != null && activeSelection.isValid) {
                selectionPaint.color = selectionFillArgb
                val rects = ReflowSelectionHelper.computeRangeRects(
                    page = page,
                    rangeStart = activeSelection.normalizedStart,
                    rangeEnd = activeSelection.normalizedEnd
                )
                for (rect in rects) {
                    nativeCanvas.drawRoundRect(rect, cornerRadiusPx, cornerRadiusPx, selectionPaint)
                }
            }

            // 4. Draw text & page elements on top
            for (element in page.elements) {
                when (element) {
                    is PageElement.TextSlice -> {
                        val layout = element.layout
                        val clipTop = layout.getLineTop(element.firstLine).toFloat()
                        val clipBottom = layout.getLineBottom(element.lastLine).toFloat()
                        nativeCanvas.save()
                        nativeCanvas.translate(element.leftPx, element.topPx - clipTop)
                        nativeCanvas.clipRect(0f, clipTop, layout.width.toFloat(), clipBottom)
                        layout.draw(nativeCanvas)
                        nativeCanvas.restore()
                    }
                    is PageElement.ImageElement -> {
                        val bmp = element.bitmap
                        if (bmp != null) {
                            drawImage(
                                image = bmp.asImageBitmap(),
                                dstOffset = IntOffset(element.leftPx.roundToInt(), element.topPx.roundToInt()),
                                dstSize = IntSize(
                                    element.widthPx.roundToInt().coerceAtLeast(1),
                                    element.heightPx.roundToInt().coerceAtLeast(1)
                                )
                            )
                        } else if (element.fallbackLayout != null) {
                            nativeCanvas.save()
                            nativeCanvas.translate(element.leftPx, element.topPx)
                            element.fallbackLayout.draw(nativeCanvas)
                            nativeCanvas.restore()
                        }
                    }
                    is PageElement.SeparatorElement -> {
                        linePaint.color = element.color
                        val y = element.topPx + element.heightPx / 2f
                        nativeCanvas.drawRoundRect(
                            RectF(element.leftPx, y - 1f, element.leftPx + element.widthPx, y + 1f),
                            2f,
                            2f,
                            linePaint
                        )
                    }
                }
            }

            // 5. Draw selection drag handles on top of text
            if (activeSelection != null && activeSelection.isValid) {
                val (startHandle, endHandle) = ReflowSelectionHelper.computeSelectionHandles(
                    page = page,
                    rangeStart = activeSelection.normalizedStart,
                    rangeEnd = activeSelection.normalizedEnd
                )
                handlePaint.color = accentArgb
                handlePaint.strokeWidth = handleStrokePx
                startHandle?.let { h ->
                    nativeCanvas.drawLine(h.anchorX, h.lineTopY, h.anchorX, h.lineBottomY, handlePaint)
                    nativeCanvas.drawCircle(
                        h.anchorX,
                        h.lineTopY - handleRadiusPx * 0.75f,
                        handleRadiusPx,
                        handlePaint
                    )
                }
                endHandle?.let { h ->
                    nativeCanvas.drawLine(h.anchorX, h.lineTopY, h.anchorX, h.lineBottomY, handlePaint)
                    nativeCanvas.drawCircle(
                        h.anchorX,
                        h.lineBottomY + handleRadiusPx * 0.75f,
                        handleRadiusPx,
                        handlePaint
                    )
                }
            }

            nativeCanvas.restore()
        }
    }
}
