package app.bookera.ui.screens.reader

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.bookera.R
import app.bookera.domain.model.PageRect
import app.bookera.domain.reader.PageRegion
import app.bookera.domain.reader.PageSlot
import app.bookera.domain.reader.PageText
import app.bookera.ui.theme.LocalAppThemeTokens
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

@Composable
fun PagedImageReaderViewer(
    state: ReaderContentState.Ready,
    continuousScroll: Boolean,
    backgroundColor: Color,
    onViewportChanged: (widthPx: Int, heightPx: Int, density: Float, scaledDensity: Float) -> Unit,
    onSelectPage: (pageIndex: Int, half: Int) -> Unit,
    onContinuousPageChanged: (pageIndex: Int, half: Int) -> Unit,
    onRequestPageBitmap: (Int) -> Unit,
    onRequestAspectRatio: (Int) -> Unit,
    onTapZone: (TapZone) -> Unit,
    modifier: Modifier = Modifier,
    /** Null for books whose pages are only pictures. */
    textLayer: PagedTextLayer? = null
) {
    val tokens = LocalAppThemeTokens.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    var viewportWidthPx by remember { mutableIntStateOf(0) }
    var viewportHeightPx by remember { mutableIntStateOf(0) }

    val scaleAnim = remember { Animatable(1f) }
    val offsetXAnim = remember { Animatable(0f) }
    val offsetYAnim = remember { Animatable(0f) }

    val slots = state.pageSlots
    val totalSlots = slots.count.coerceAtLeast(1)
    val currentSlot = slots.indexOf(state.currentUnitIndex, state.currentHalf)
        .coerceIn(0, totalSlots - 1)

    val latestIsRtl by rememberUpdatedState(state.isRtlPageTurn)
    val latestOnTapZone by rememberUpdatedState(onTapZone)
    val latestTextLayer by rememberUpdatedState(textLayer)
    val latestSlots by rememberUpdatedState(slots)
    val latestCurrentSlot by rememberUpdatedState(currentSlot)

    // Read only while a touch is handled, so it is no Compose state.
    val fingersDown = remember { AtomicInteger() }

    LaunchedEffect(currentSlot, continuousScroll) {
        if (!continuousScroll) {
            // A selection belongs to the half it was made on; turning to the other half drops it.
            if (latestTextLayer?.selection != null) latestTextLayer?.onClearSelection?.invoke()
            scaleAnim.snapTo(1f)
            offsetXAnim.snapTo(0f)
            offsetYAnim.snapTo(0f)
        }
    }

    fun clampOffset(rawX: Float, rawY: Float, scale: Float): Offset {
        val vw = viewportWidthPx.toFloat().coerceAtLeast(1f)
        val vh = viewportHeightPx.toFloat().coerceAtLeast(1f)
        val maxPanX = ((vw * (scale - 1f)) / 2f).coerceAtLeast(0f)
        val maxPanY = ((vh * (scale - 1f)) / 2f).coerceAtLeast(0f)
        return Offset(
            x = rawX.coerceIn(-maxPanX, maxPanX),
            y = rawY.coerceIn(-maxPanY, maxPanY)
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(backgroundColor)
            .clipToBounds()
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
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        fingersDown.set(awaitPointerEvent(PointerEventPass.Initial).changes.count { it.pressed })
                    }
                }
            }
            .pointerInput(continuousScroll) {
                detectTapGestures(
                    onDoubleTap = { tapOffset ->
                        val vw = viewportWidthPx.toFloat().coerceAtLeast(1f)
                        val vh = viewportHeightPx.toFloat().coerceAtLeast(1f)
                        if (scaleAnim.value > 1.05f) {
                            scope.launch { scaleAnim.animateTo(1f, tween(220)) }
                            scope.launch { offsetXAnim.animateTo(0f, tween(220)) }
                            scope.launch { offsetYAnim.animateTo(0f, tween(220)) }
                        } else {
                            val targetScale = 2.5f
                            val rawPanX = (vw / 2f - tapOffset.x) * (targetScale - 1f)
                            val rawPanY = (vh / 2f - tapOffset.y) * (targetScale - 1f)
                            val clamped = clampOffset(rawPanX, rawPanY, targetScale)
                            scope.launch { scaleAnim.animateTo(targetScale, tween(220)) }
                            scope.launch { offsetXAnim.animateTo(clamped.x, tween(220)) }
                            scope.launch { offsetYAnim.animateTo(clamped.y, tween(220)) }
                        }
                    },
                    onTap = { tapOffset ->
                        val layer = latestTextLayer
                        if (layer?.selection != null) {
                            layer.onClearSelection()
                        } else if (continuousScroll || scaleAnim.value > 1.05f) {
                            latestOnTapZone(TapZone.CENTER)
                        } else {
                            val width = size.width.toFloat().coerceAtLeast(1f)
                            val fraction = tapOffset.x / width
                            val zone = when {
                                fraction < 0.30f -> TapZone.LEFT
                                fraction > 0.70f -> TapZone.RIGHT
                                else -> TapZone.CENTER
                            }
                            latestOnTapZone(zone)
                        }
                    }
                )
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var pinchUsed = false
                    // A finger that only rests on the page must not move it.
                    var panStarted = false
                    var waitingPan = Offset.Zero
                    while (true) {
                        val event = awaitPointerEvent()
                        val pressedCount = event.changes.count { it.pressed }
                        if (pressedCount == 0) break

                        val zoomChange = event.calculateZoom()
                        val panChange = event.calculatePan()

                        if (pressedCount >= 2) {
                            pinchUsed = true
                            val nextScale = (scaleAnim.value * zoomChange).coerceIn(1f, 4f)
                            val clamped = clampOffset(
                                offsetXAnim.value + panChange.x,
                                offsetYAnim.value + panChange.y,
                                nextScale
                            )
                            scope.launch {
                                scaleAnim.snapTo(nextScale)
                                offsetXAnim.snapTo(clamped.x)
                                offsetYAnim.snapTo(clamped.y)
                            }
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        } else if (!pinchUsed && scaleAnim.value > 1.02f &&
                            event.changes.none { it.isConsumed }
                        ) {
                            waitingPan += panChange
                            if (waitingPan.getDistance() > viewConfiguration.touchSlop) panStarted = true
                            if (panStarted && panChange != Offset.Zero) {
                                val clamped = clampOffset(
                                    offsetXAnim.value + panChange.x,
                                    offsetYAnim.value + panChange.y,
                                    scaleAnim.value
                                )
                                scope.launch {
                                    offsetXAnim.snapTo(clamped.x)
                                    offsetYAnim.snapTo(clamped.y)
                                }
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        }
                    }

                    if (scaleAnim.value < 1.05f &&
                        (scaleAnim.value != 1f || offsetXAnim.value != 0f || offsetYAnim.value != 0f)
                    ) {
                        scope.launch { scaleAnim.animateTo(1f, tween(150)) }
                        scope.launch { offsetXAnim.animateTo(0f, tween(150)) }
                        scope.launch { offsetYAnim.animateTo(0f, tween(150)) }
                    }
                }
            }
            .testTag("reader_paged_viewer")
    ) {
        val isZoomed = scaleAnim.value > 1.02f

        if (continuousScroll) {
            val lazyListState = rememberLazyListState(
                initialFirstVisibleItemIndex = currentSlot
            )
            val pageTracker = remember(lazyListState) { ContinuousPageTracker(lazyListState) }

            LaunchedEffect(currentSlot) {
                val target = currentSlot.coerceIn(0, totalSlots - 1)
                if (!pageTracker.wasReported(target)) pageTracker.place { showPage(target) }
            }

            LaunchedEffect(pageTracker, totalSlots) {
                snapshotFlow { lazyListState.middlePage() }
                    .filterNotNull()
                    .distinctUntilChanged()
                    .collect { slotIndex ->
                        if (slotIndex !in 0 until totalSlots) return@collect
                        if (pageTracker.isScrolledTo(slotIndex) &&
                            slotIndex != (pageTracker.lastReport ?: latestCurrentSlot)
                        ) {
                            pageTracker.reported(slotIndex)
                            val slot = latestSlots.slotAt(slotIndex)
                            onContinuousPageChanged(slot.unit, slot.half)
                        }
                    }
            }

            // Once the list rests, every report has come back, and a page chosen later is a new choice.
            LaunchedEffect(pageTracker) {
                snapshotFlow { lazyListState.isScrollInProgress }.collectLatest { scrolling ->
                    if (!scrolling) {
                        repeat(2) { withFrameNanos {} }
                        pageTracker.forgetReports()
                    }
                }
            }

            val activeMatch = textLayer?.activeMatch
            val latestTexts by rememberUpdatedState(state.pagedTexts)
            val matchJumpCount = textLayer?.matchJumpCount ?: 0
            var handledMatchJump by remember { mutableIntStateOf(matchJumpCount) }
            // Wait until the reader has moved to the slot that shows the match, then bring the match itself on screen.
            LaunchedEffect(matchJumpCount, currentSlot) {
                if (matchJumpCount == handledMatchJump) return@LaunchedEffect
                val page = activeMatch?.page ?: return@LaunchedEffect
                val text = withTimeoutOrNull(MATCH_TEXT_WAIT_MS) {
                    snapshotFlow { latestTexts[page] }.filterNotNull().first()
                }
                val rect = text?.rectsFor(activeMatch)?.firstOrNull() ?: return@LaunchedEffect
                val pageSlots = latestSlots
                val half = pageSlots.halfShowing(page, rect, latestIsRtl)
                val targetSlot = pageSlots.indexOf(page, half)
                if (targetSlot != currentSlot) {
                    val slot = pageSlots.slotAt(targetSlot)
                    onContinuousPageChanged(slot.unit, slot.half)
                    return@LaunchedEffect
                }
                val region = pageSlots.regionOf(PageSlot(page, half), latestIsRtl)
                handledMatchJump = matchJumpCount
                pageTracker.place { showOnScreen(targetSlot, rect.relativeTo(region)) }
            }

            LazyColumn(
                state = lazyListState,
                userScrollEnabled = !isZoomed,
                contentPadding = PaddingValues(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = scaleAnim.value
                        scaleY = scaleAnim.value
                        translationX = offsetXAnim.value
                        translationY = offsetYAnim.value
                    }
                    .testTag("reader_paged_continuous_list")
            ) {
                items(
                    count = totalSlots,
                    key = { index ->
                        val slot = state.pageSlots.slotAt(index)
                        "${slot.unit}_${slot.half}"
                    }
                ) { slotIndex ->
                    val pageSlots = state.pageSlots
                    val pageSlot = pageSlots.slotAt(slotIndex)
                    val unit = pageSlot.unit
                    val half = pageSlot.half
                    val isSplit = pageSlots.isSplit(unit)
                    val region = pageSlots.regionOf(pageSlot, state.isRtlPageTurn)
                    LaunchedEffect(unit, isSplit) {
                        onRequestPageBitmap(unit)
                        onRequestAspectRatio(unit)
                    }
                    val bitmap = state.pagedBitmaps[unit]
                        ?: if (unit == state.currentUnitIndex) state.pageBitmap else null
                    val pageAspect = state.pagedAspectRatios[unit]
                        ?: bitmap?.let { it.width.toFloat() / it.height.coerceAtLeast(1).toFloat() }
                        ?: 0.707f
                    val containerAspect = (pageAspect * region.width / region.height.coerceAtLeast(0.01f))
                        .coerceIn(0.05f, 3.0f)

                    PagedPageSurface(
                        bitmap = bitmap,
                        pageIndex = unit,
                        totalUnits = state.totalUnits,
                        half = half,
                        isSplit = isSplit,
                        region = region,
                        pageAspectRatio = pageAspect,
                        isLoading = state.isLoadingUnit && unit == state.currentUnitIndex,
                        fallbackColor = tokens.surface,
                        onSurfaceVariantColor = tokens.onSurfaceVariant,
                        primaryColor = tokens.primary,
                        text = state.pagedTexts[unit],
                        textLayer = textLayer,
                        zoom = { scaleAnim.value },
                        isPinching = { fingersDown.get() > 1 },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp)
                            .aspectRatio(containerAspect)
                            .testTag(
                                if (isSplit) "paged_continuous_page_${unit}_$half"
                                else "paged_continuous_page_$unit"
                            )
                    )
                }
            }
        } else {
            val pagerState = rememberPagerState(
                initialPage = currentSlot.coerceIn(0, totalSlots - 1),
                pageCount = { totalSlots }
            )

            // The page the pager and the reader last agreed on. Only a page the user swiped to is
            // reported: reporting our own scroll would undo a page turn made in the meantime.
            var lastReportedSlot by remember { mutableIntStateOf(currentSlot) }

            LaunchedEffect(currentSlot) {
                val target = currentSlot.coerceIn(0, totalSlots - 1)
                lastReportedSlot = target
                if (pagerState.currentPage != target) {
                    pagerState.scrollToPage(target)
                }
            }

            LaunchedEffect(pagerState) {
                snapshotFlow { pagerState.settledPage }
                    .distinctUntilChanged()
                    .collect { settled ->
                        if (settled != lastReportedSlot) {
                            lastReportedSlot = settled
                            val pageSlots = latestSlots
                            if (settled in 0 until pageSlots.count) {
                                val slot = pageSlots.slotAt(settled)
                                onSelectPage(slot.unit, slot.half)
                            }
                        }
                    }
            }

            HorizontalPager(
                state = pagerState,
                reverseLayout = latestIsRtl,
                userScrollEnabled = !isZoomed,
                beyondViewportPageCount = 1,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("reader_paged_horizontal_pager")
            ) { slotIndex ->
                val pageSlots = state.pageSlots
                val pageSlot = if (slotIndex in 0 until pageSlots.count) {
                    pageSlots.slotAt(slotIndex)
                } else {
                    PageSlot(0, 0)
                }
                val unit = pageSlot.unit
                val half = pageSlot.half
                val isSplit = pageSlots.isSplit(unit)
                val region = pageSlots.regionOf(pageSlot, state.isRtlPageTurn)
                LaunchedEffect(unit, isSplit) {
                    onRequestPageBitmap(unit)
                    onRequestAspectRatio(unit)
                }
                val bitmap = state.pagedBitmaps[unit]
                    ?: if (unit == state.currentUnitIndex) state.pageBitmap else null
                val pageAspect = state.pagedAspectRatios[unit]
                    ?: bitmap?.let { it.width.toFloat() / it.height.coerceAtLeast(1).toFloat() }
                    ?: 0.707f
                val applyZoomTransform = slotIndex == currentSlot

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(8.dp)
                        .graphicsLayer {
                            if (applyZoomTransform) {
                                scaleX = scaleAnim.value
                                scaleY = scaleAnim.value
                                translationX = offsetXAnim.value
                                translationY = offsetYAnim.value
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    PagedPageSurface(
                        bitmap = bitmap,
                        pageIndex = unit,
                        totalUnits = state.totalUnits,
                        half = half,
                        isSplit = isSplit,
                        region = region,
                        pageAspectRatio = pageAspect,
                        isLoading = state.isLoadingUnit && unit == state.currentUnitIndex,
                        fallbackColor = tokens.surface,
                        onSurfaceVariantColor = tokens.onSurfaceVariant,
                        primaryColor = tokens.primary,
                        text = state.pagedTexts[unit],
                        textLayer = textLayer,
                        zoom = { if (applyZoomTransform) scaleAnim.value else 1f },
                        isPinching = { fingersDown.get() > 1 },
                        modifier = Modifier
                            .fillMaxSize()
                            .let { mod ->
                                if (slotIndex == currentSlot) {
                                    mod.testTag("reader_paged_image")
                                } else {
                                    mod
                                }
                            }
                    )
                }
            }
        }
    }
}

/**
 * Tells pages the user scrolled to from pages the reader placed. Near the ends of a book with short
 * pages, a chosen page cannot reach the middle, and the page in the middle must not replace it.
 */
private class ContinuousPageTracker(private val list: LazyListState) {
    private val reports = mutableListOf<Int>()
    private var placing = 0
    private var middleAfterPlacing: Int? = null

    /** The slot the reader is on, or is about to be on. */
    val lastReport: Int? get() = reports.lastOrNull()

    fun reported(page: Int) {
        reports += page
    }

    /** During a fast scroll the reader answers late, with a page the list has already passed. */
    fun wasReported(page: Int): Boolean = page in reports

    fun forgetReports() = reports.clear()

    suspend fun place(move: suspend LazyListState.() -> Unit) {
        placing++
        reports.clear()
        try {
            list.move()
        } finally {
            placing--
            middleAfterPlacing = list.middlePage()
        }
    }

    fun isScrolledTo(page: Int): Boolean {
        if (placing > 0 || page == middleAfterPlacing) return false
        middleAfterPlacing = null
        return true
    }
}

/** The page nearest to the middle of the screen. */
private fun LazyListState.middlePage(): Int? {
    val middle = (layoutInfo.viewportStartOffset + layoutInfo.viewportEndOffset) / 2
    return layoutInfo.visibleItemsInfo.minByOrNull { abs(it.offset + it.size / 2 - middle) }?.index
}

/**
 * Puts a page in the middle, or its top at the top when it is taller than the screen, so that it is
 * also the page the reader counts as the current one.
 */
private suspend fun LazyListState.showPage(page: Int) {
    if (layoutInfo.visibleItemsInfo.none { it.index == page }) scrollToItem(page)
    val item = layoutInfo.visibleItemsInfo.firstOrNull { it.index == page } ?: return
    val viewport = layoutInfo.viewportEndOffset - layoutInfo.viewportStartOffset
    val top = ((viewport - item.size) / 2).coerceAtLeast(0) + layoutInfo.viewportStartOffset
    scrollBy((item.offset - top).toFloat())
}

/** Scrolls only when the place is not already between the bars. */
private suspend fun LazyListState.showOnScreen(slot: Int, rect: PageRect) {
    if (layoutInfo.visibleItemsInfo.none { it.index == slot }) scrollToItem(slot)
    val item = layoutInfo.visibleItemsInfo.firstOrNull { it.index == slot } ?: return
    val viewport = layoutInfo.viewportEndOffset - layoutInfo.viewportStartOffset
    val top = item.offset + rect.top * item.size - layoutInfo.viewportStartOffset
    if (top !in viewport * 0.15f..viewport * 0.75f) scrollBy(top - viewport * 0.35f)
}

/** A rectangle of the page as a rectangle of the region that is shown. */
private fun PageRect.relativeTo(region: PageRegion): PageRect {
    val width = region.width.coerceAtLeast(0.0001f)
    val height = region.height.coerceAtLeast(0.0001f)
    return PageRect(
        left = ((left - region.left) / width).coerceIn(0f, 1f),
        top = ((top - region.top) / height).coerceIn(0f, 1f),
        right = ((right - region.left) / width).coerceIn(0f, 1f),
        bottom = ((bottom - region.top) / height).coerceIn(0f, 1f)
    )
}

private const val MATCH_TEXT_WAIT_MS = 3_000L

@Composable
private fun PagedPageSurface(
    bitmap: Bitmap?,
    pageIndex: Int,
    totalUnits: Int,
    half: Int,
    isSplit: Boolean,
    region: PageRegion,
    pageAspectRatio: Float,
    isLoading: Boolean,
    fallbackColor: Color,
    onSurfaceVariantColor: Color,
    primaryColor: Color,
    text: PageText?,
    textLayer: PagedTextLayer?,
    zoom: () -> Float,
    isPinching: () -> Boolean,
    modifier: Modifier = Modifier
) {
    val containerAspect = (pageAspectRatio * region.width / region.height.coerceAtLeast(0.01f))
        .coerceIn(0.05f, 3.0f)
    val overlayTag = if (isSplit) {
        "paged_text_overlay_${pageIndex}_$half"
    } else {
        "paged_text_overlay_$pageIndex"
    }
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = fallbackColor,
        tonalElevation = 1.dp,
        modifier = modifier
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            when {
                bitmap != null -> {
                    // The whole page is drawn, and only [region] of it shows through the window.
                    Box(
                        modifier = Modifier
                            .aspectRatio(containerAspect)
                            .clipToBounds()
                    ) {
                        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                            val fullWidth = maxWidth / region.width.coerceAtLeast(0.01f)
                            val fullHeight = maxHeight / region.height.coerceAtLeast(0.01f)
                            // A child that is larger than its parent is centered, which would show
                            // the middle of the page. Align the whole page to the start and shift it
                            // by hand so that exactly [region] shows through the window.
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .wrapContentSize(Alignment.TopStart, unbounded = true)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .offset(
                                            x = fullWidth * -region.left,
                                            y = fullHeight * -region.top
                                        )
                                        .requiredSize(fullWidth, fullHeight)
                                ) {
                                    Image(
                                        bitmap = bitmap.asImageBitmap(),
                                        contentDescription = stringResource(
                                            R.string.reader_page_counter,
                                            pageIndex + 1,
                                            totalUnits
                                        ),
                                        contentScale = ContentScale.FillBounds,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    if (textLayer != null) {
                                        PagedTextOverlay(
                                            pageIndex = pageIndex,
                                            text = text,
                                            layer = textLayer,
                                            zoom = zoom,
                                            isPinching = isPinching,
                                            region = region,
                                            testTag = overlayTag,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                isLoading -> {
                    CircularProgressIndicator(color = primaryColor)
                }
                else -> {
                    Text(
                        text = stringResource(
                            R.string.reader_page_counter,
                            pageIndex + 1,
                            totalUnits
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = onSurfaceVariantColor,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@Composable
fun PagedThumbnailStrip(
    totalUnits: Int,
    currentUnitIndex: Int,
    isRtl: Boolean,
    thumbnails: Map<Int, Bitmap>,
    onRequestThumbnail: (Int) -> Unit,
    onSelectPage: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalAppThemeTokens.current
    val listState = rememberLazyListState()
    val safeTotal = totalUnits.coerceAtLeast(1)

    LaunchedEffect(currentUnitIndex) {
        if (currentUnitIndex in 0 until safeTotal) {
            val visible = listState.layoutInfo.visibleItemsInfo.any { it.index == currentUnitIndex }
            if (!visible) {
                listState.animateScrollToItem(currentUnitIndex)
            }
        }
    }

    LazyRow(
        state = listState,
        reverseLayout = isRtl,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("reader_thumbnail_strip")
    ) {
        items(
            count = safeTotal,
            key = { it }
        ) { index ->
            val thumb = thumbnails[index]
            val isMissing = thumb == null
            LaunchedEffect(index, isMissing) {
                if (isMissing) onRequestThumbnail(index)
            }
            val selected = index == currentUnitIndex
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onSelectPage(index) }
                    .padding(2.dp)
                    .testTag("paged_thumbnail_$index")
            ) {
                Box(
                    modifier = Modifier
                        .width(42.dp)
                        .height(58.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(tokens.surfaceVariant.copy(alpha = 0.55f))
                        .border(
                            width = if (selected) 2.dp else 1.dp,
                            color = if (selected) tokens.primary else tokens.outline.copy(alpha = 0.45f),
                            shape = RoundedCornerShape(6.dp)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (thumb != null) {
                        Image(
                            bitmap = thumb.asImageBitmap(),
                            contentDescription = stringResource(R.string.reader_thumbnail_strip_desc, index + 1),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Text(
                            text = "${index + 1}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) tokens.primary else tokens.onSurfaceVariant
                        )
                    }
                }
                Text(
                    text = "${index + 1}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (selected) tokens.primary else tokens.onSurfaceVariant
                )
            }
        }
    }
}
