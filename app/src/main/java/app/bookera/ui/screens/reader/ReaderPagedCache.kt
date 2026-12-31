package app.bookera.ui.screens.reader

import android.graphics.Bitmap
import app.bookera.core.contracts.LayoutKind
import app.bookera.core.contracts.OpenedDocument
import app.bookera.domain.reader.PageText
import app.bookera.domain.reader.PageTextProvider
import app.bookera.domain.reader.PagedPageRenderer
import app.bookera.domain.reader.isSpreadCandidate
import app.bookera.engines.common.BookFileUnavailableException
import java.io.IOException
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** The size a page is drawn at, chosen so the part shown on screen is at least screen-sharp. */
internal data class PagedRenderTarget(val widthPx: Int, val heightPx: Int)

/** Decodes and keeps the few page pictures, thumbnails and page shapes a paged book needs. */
internal class ReaderPagedCache(
    private val session: ReaderSession,
    private val onReadFailure: suspend (Throwable) -> Unit
) {

    private var pagedPrefetchJob: Job? = null

    val pagedBitmapLru = object : LinkedHashMap<Int, Bitmap>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, Bitmap>?): Boolean {
            return size > ReaderViewModel.MAX_PAGED_DECODED_PAGES
        }
    }
    val pagedAspectRatios = LinkedHashMap<Int, Float>()
    val pagedThumbnailLru = object : LinkedHashMap<Int, Bitmap>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, Bitmap>?): Boolean {
            return size > MAX_PAGED_THUMBNAILS
        }
    }
    val pagedTextLru = object : LinkedHashMap<Int, PageText>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, PageText>?): Boolean {
            return size > MAX_PAGE_TEXTS
        }
    }
    private val inFlightPageTexts = mutableSetOf<Int>()
    val inFlightPageDecodes = mutableSetOf<Int>()
    private val inFlightThumbDecodes = mutableSetOf<Int>()
    private val inFlightAspectRatios = mutableSetOf<Int>()

    /** The size each cached page picture was drawn at; a picture from an older size is drawn again. */
    private val decodedTargets = mutableMapOf<Int, PagedRenderTarget>()
    private var lastViewportWidthPx: Int = 0
    private var lastViewportHeightPx: Int = 0

    private val decodeTurn = Mutex()

    /**
     * Clears the page pictures when the viewport changed. A crop or split change calls
     * [clearRenderedPages] itself, because the target size depends on it as well.
     */
    fun ensureViewportCurrent() {
        val width = session.viewportMetrics.widthPx
        val height = session.viewportMetrics.heightPx
        if (lastViewportWidthPx == width && lastViewportHeightPx == height) return
        lastViewportWidthPx = width
        lastViewportHeightPx = height
        clearRenderedPages()
    }

    /** Drops every drawn page, so the next request draws at the current crop, split and viewport. */
    fun clearRenderedPages() {
        pagedPrefetchJob?.cancel()
        pagedPrefetchJob = null
        pagedBitmapLru.clear()
        decodedTargets.clear()
        inFlightPageDecodes.clear()
    }

    /** The whole page is drawn larger when only a cropped or split part of it is shown. */
    fun targetFor(pageIndex: Int): PagedRenderTarget {
        val margins = session.pageView.margins
        val split = session.pageView.splitSpreads &&
            session.pageSlotsFor(session.openedDocument?.units ?: 0).isSplit(pageIndex)
        // A split page is shown through two windows: the left half covers [left, 0.5] and the right
        // half [0.5, 1 - right]. The narrower window decides how large the shared picture must be.
        val widthFactor = if (split) {
            (0.5f - maxOf(margins.left, margins.right)).coerceAtLeast(0.02f)
        } else {
            (1f - margins.left - margins.right).coerceAtLeast(0.02f)
        }
        val heightFactor = (1f - margins.top - margins.bottom).coerceAtLeast(0.02f)
        val width = (session.viewportMetrics.widthPx.coerceAtLeast(320) / widthFactor)
            .roundToInt().coerceAtLeast(320)
        val height = (session.viewportMetrics.heightPx.coerceAtLeast(320) / heightFactor)
            .roundToInt().coerceAtLeast(320)
        return PagedRenderTarget(width, height)
    }

    /** The cached picture of a page, but only when it is at least as large as [target]. */
    fun cachedPageFor(pageIndex: Int, target: PagedRenderTarget = targetFor(pageIndex)): Bitmap? {
        val bitmap = pagedBitmapLru[pageIndex] ?: return null
        val decoded = decodedTargets[pageIndex] ?: return null
        return if (decoded.widthPx >= target.widthPx && decoded.heightPx >= target.heightPx) bitmap else null
    }

    /** True when the page is still wanted at [target]; a decode for an old size is thrown away. */
    fun isCurrentTarget(pageIndex: Int, target: PagedRenderTarget): Boolean =
        targetFor(pageIndex) == target

    /**
     * Decodes one page at a time. A page that was left far behind while it waited is skipped (null),
     * so the page on screen doesn't wait for every page passed on the way. So is a picture for a
     * size that has changed since: the new size asks for its own.
     */
    suspend fun decodePage(
        renderer: PagedPageRenderer,
        index: Int,
        target: PagedRenderTarget
    ): Bitmap? = decodeTurn.withLock {
        val current = (session.uiState.value.contentState as? ReaderContentState.Ready)?.currentUnitIndex
        when {
            !isCurrentTarget(index, target) -> null
            current != null && abs(current - index) > ReaderViewModel.MAX_PAGED_DECODED_PAGES -> null
            cachedPageFor(index, target) != null -> pagedBitmapLru[index]
            else -> renderer.renderPage(index, target.widthPx, target.heightPx)
                ?.takeIf { isCurrentTarget(index, target) }
        }
    }

    /** Asks the renderer for a page's shape without drawing it, for split or un-split decisions. */
    suspend fun ensureAspectRatio(renderer: PagedPageRenderer, index: Int): Float? {
        pagedAspectRatios[index]?.let { ratio ->
            noteAspectRatio(index, ratio)
            return ratio
        }
        val ratio = runCatching { renderer.pageAspectRatio(index) }.getOrNull()
        if (ratio != null && ratio > 0f) {
            pagedAspectRatios[index] = ratio
            noteAspectRatio(index, ratio)
            return ratio
        }
        return null
    }

    fun requestPagedPageIfNeeded(pageIndex: Int, prefetchNeighbors: Boolean = false) {
        val doc = session.openedDocument ?: return
        if (doc.layoutKind != LayoutKind.PAGED) return
        val renderer = doc as? PagedPageRenderer ?: return
        val clamped = pageIndex.coerceIn(0, doc.units - 1)
        ensureViewportCurrent()
        val target = targetFor(clamped)
        if (cachedPageFor(clamped, target) != null) {
            if (prefetchNeighbors) prefetchPagedNeighbors(doc, renderer, clamped)
            return
        }
        if (!inFlightPageDecodes.add(clamped)) return

        session.scope.launch {
            try {
                val decoded = runCatching {
                    decodePage(renderer, clamped, target)
                }.getOrElse { err ->
                    if (session.openedDocument === doc) {
                        onReadFailure(err)
                    }
                    return@launch
                }
                if (decoded != null && session.openedDocument === doc) {
                    storeDecodedPage(clamped, target, decoded)
                    syncPagedCachesToUiState()
                }
                if (prefetchNeighbors && session.openedDocument === doc) {
                    prefetchPagedNeighbors(doc, renderer, clamped)
                }
            } finally {
                inFlightPageDecodes.remove(clamped)
            }
        }
    }

    fun requestPagedAspectRatioIfNeeded(pageIndex: Int) {
        val doc = session.openedDocument ?: return
        if (doc.layoutKind != LayoutKind.PAGED) return
        val renderer = doc as? PagedPageRenderer ?: return
        val clamped = pageIndex.coerceIn(0, doc.units - 1)
        if (pagedAspectRatios.containsKey(clamped) || !inFlightAspectRatios.add(clamped)) return

        session.scope.launch {
            try {
                val ratio = ensureAspectRatio(renderer, clamped)
                if (ratio != null && session.openedDocument === doc) {
                    syncPagedCachesToUiState()
                    // A page that just turned out to be a spread needs a sharper drawing for its halves.
                    val ready = session.uiState.value.contentState as? ReaderContentState.Ready
                    if (ready != null && ready.currentUnitIndex == clamped && cachedPageFor(clamped) == null) {
                        requestPagedPageIfNeeded(clamped, prefetchNeighbors = false)
                    }
                }
            } finally {
                inFlightAspectRatios.remove(clamped)
            }
        }
    }

    fun requestPagedThumbnailIfNeeded(pageIndex: Int) {
        val doc = session.openedDocument ?: return
        if (doc.layoutKind != LayoutKind.PAGED) return
        val renderer = doc as? PagedPageRenderer ?: return
        val clamped = pageIndex.coerceIn(0, doc.units - 1)
        if (pagedThumbnailLru.containsKey(clamped) || !inFlightThumbDecodes.add(clamped)) return

        session.scope.launch {
            try {
                // A page that cannot be drawn keeps its number instead of a picture.
                val thumb = try {
                    renderer.renderThumbnail(clamped, maxWidthPx = 140, maxHeightPx = 200)
                } catch (err: BookFileUnavailableException) {
                    if (session.openedDocument === doc) onReadFailure(err)
                    null
                } catch (_: IOException) {
                    null
                }
                if (thumb != null && session.openedDocument === doc) {
                    pagedThumbnailLru[clamped] = thumb
                    if (!pagedAspectRatios.containsKey(clamped)) {
                        pagedAspectRatios[clamped] =
                            thumb.width.toFloat() / thumb.height.coerceAtLeast(1).toFloat()
                    }
                    noteAspectRatio(clamped, pagedAspectRatios.getValue(clamped))
                    syncPagedCachesToUiState()
                }
            } finally {
                inFlightThumbDecodes.remove(clamped)
            }
        }
    }

    fun requestPageTextIfNeeded(pageIndex: Int) {
        if (pagedTextLru.containsKey(pageIndex) || !inFlightPageTexts.add(pageIndex)) return
        session.scope.launch {
            try {
                loadPageText(pageIndex)
            } finally {
                inFlightPageTexts.remove(pageIndex)
            }
        }
    }

    /** Null when the page has no text (a scan or a comic) or the book was closed meanwhile. */
    suspend fun loadPageText(pageIndex: Int): PageText? {
        val doc = session.openedDocument ?: return null
        pagedTextLru[pageIndex]?.let { return it }
        val text = (doc as? PageTextProvider)?.pageText(pageIndex) ?: return null
        if (session.openedDocument !== doc) return null
        pagedTextLru[pageIndex] = text
        syncPagedCachesToUiState()
        return text
    }

    fun prefetchPagedNeighbors(
        doc: OpenedDocument,
        renderer: PagedPageRenderer,
        centerIndex: Int
    ) {
        pagedPrefetchJob?.cancel()
        pagedPrefetchJob = session.scope.launch {
            for (neighborIdx in listOf(centerIndex + 1, centerIndex - 1)) {
                if (neighborIdx !in 0 until doc.units) continue
                if (session.openedDocument !== doc) break
                val latestReady = session.uiState.value.contentState as? ReaderContentState.Ready
                if (latestReady != null && latestReady.currentUnitIndex != centerIndex) break
                if (inFlightPageDecodes.contains(neighborIdx)) continue
                if (session.pageView.splitSpreads) {
                    // Learn the page's shape first, so a spread is prefetched large enough for a half.
                    ensureAspectRatio(renderer, neighborIdx)
                }
                val target = targetFor(neighborIdx)
                if (cachedPageFor(neighborIdx, target) != null) continue
                val decoded = runCatching {
                    decodePage(renderer, neighborIdx, target)
                }.getOrElse { err ->
                    if (err is BookFileUnavailableException && session.openedDocument === doc) {
                        onReadFailure(err)
                    }
                    null
                }
                if (decoded != null && session.openedDocument === doc) {
                    storeDecodedPage(neighborIdx, target, decoded)
                    // Re-touch centerIndex so it remains MRU in the 3-page LRU cache
                    pagedBitmapLru[centerIndex]
                    syncPagedCachesToUiState()
                }
            }
        }
    }

    /** Keeps a picture the loader drew, at the size it was drawn. */
    fun storeDecodedPage(index: Int, target: PagedRenderTarget, bitmap: Bitmap) {
        pagedBitmapLru[index] = bitmap
        decodedTargets[index] = target
        noteAspectRatio(index, bitmap.width.toFloat() / bitmap.height.coerceAtLeast(1).toFloat())
    }

    private fun noteAspectRatio(index: Int, ratio: Float) {
        if (ratio <= 0f) return
        val total = session.openedDocument?.units ?: return
        if (!isSpreadCandidate(index, total)) return
        if (ratio > 1f) {
            session.widePages.add(index)
        } else {
            session.widePages.remove(index)
        }
    }

    private fun syncPagedCachesToUiState() {
        session.uiState.update { state ->
            val ready = state.contentState as? ReaderContentState.Ready ?: return@update state
            if (ready.layoutKind != LayoutKind.PAGED) return@update state
            val activeBitmap = pagedBitmapLru[ready.currentUnitIndex] ?: ready.pageBitmap
            val slots = session.pageSlotsFor(ready.totalUnits)
            val half = if (slots.isSplit(ready.currentUnitIndex)) ready.currentHalf else 0
            state.copy(
                contentState = ready.copy(
                    pageBitmap = activeBitmap,
                    pagedBitmaps = pagedBitmapLru.toMap(),
                    pagedAspectRatios = pagedAspectRatios.toMap(),
                    pagedThumbnails = pagedThumbnailLru.toMap(),
                    pagedTexts = pagedTextLru.toMap(),
                    pageView = session.pageView,
                    pageSlots = slots,
                    currentHalf = half
                )
            )
        }
    }

    fun clearPagedCaches() {
        pagedPrefetchJob?.cancel()
        pagedPrefetchJob = null
        pagedBitmapLru.clear()
        pagedAspectRatios.clear()
        pagedThumbnailLru.clear()
        pagedTextLru.clear()
        inFlightPageDecodes.clear()
        inFlightThumbDecodes.clear()
        inFlightAspectRatios.clear()
        inFlightPageTexts.clear()
        decodedTargets.clear()
        lastViewportWidthPx = 0
        lastViewportHeightPx = 0
    }

    private companion object {
        const val MAX_PAGED_THUMBNAILS = 96
        const val MAX_PAGE_TEXTS = 8
    }
}
