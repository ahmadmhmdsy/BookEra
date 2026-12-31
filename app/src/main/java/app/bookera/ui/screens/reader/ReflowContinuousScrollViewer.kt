package app.bookera.ui.screens.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.bookera.R
import app.bookera.domain.model.BookAnnotation
import app.bookera.reader.reflow.BookSpanTarget
import app.bookera.reader.reflow.PaginatedUnit
import app.bookera.reader.reflow.ReflowPageHitTester
import app.bookera.ui.theme.ReaderColorTokens
import kotlin.math.abs
import kotlinx.coroutines.flow.distinctUntilChanged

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
    var viewportWidthPx by remember { mutableIntStateOf(0) }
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
    val controlsDescription = stringResource(R.string.reader_a11y_show_controls)
    val selectTextDescription = stringResource(R.string.reader_a11y_select_text)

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
                    viewportWidthPx = size.width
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
                val pageDescription = rememberReflowPageDescription(
                    page = page,
                    pageNumber = page.pageIndex + 1,
                    pageCount = pages.size
                )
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
                        .semantics {
                            contentDescription = pageDescription
                            onClick(label = controlsDescription) {
                                if (latestSelection != null) {
                                    latestOnClearSelection()
                                } else {
                                    latestOnToggleBars()
                                }
                                true
                            }
                            onLongClick(label = selectTextDescription) {
                                // TalkBack has no pointer coordinates: choose the word nearest the
                                // middle of this page's visible content.
                                val charOffset = ReflowSelectionHelper.findUnitOffsetAt(
                                    page = page,
                                    tapX = viewportWidthPx / 2f,
                                    tapY = topOriginPx + (contentBottomPx - topOriginPx) / 2f,
                                    maxVerticalDistancePx = Float.MAX_VALUE
                                ) ?: return@onLongClick false
                                latestOnLongPressCharOffset(charOffset)
                                true
                            }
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
