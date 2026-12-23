package app.bookera.ui.screens.reader

import android.graphics.Bitmap
import app.bookera.core.contracts.LayoutKind
import app.bookera.core.contracts.OpenedDocument
import app.bookera.domain.reader.PageText
import app.bookera.domain.reader.PageTextProvider
import app.bookera.domain.reader.PagedPageRenderer
import app.bookera.engines.common.BookFileUnavailableException
import java.io.IOException
import kotlin.math.abs
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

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
    var pagedDecodeViewportWidthPx: Int = 0
    var pagedDecodeViewportHeightPx: Int = 0

    private val decodeTurn = Mutex()

    /**
     * Decodes one page at a time. A page that was left far behind while it waited is skipped (null),
     * so the page on screen doesn't wait for every page passed on the way. So is a picture for a
     * screen size that has changed since: the new size asks for its own.
     */
    suspend fun decodePage(renderer: PagedPageRenderer, index: Int, widthPx: Int, heightPx: Int): Bitmap? =
        decodeTurn.withLock {
            val current = (session.uiState.value.contentState as? ReaderContentState.Ready)?.currentUnitIndex
            when {
                !isCurrentSize(widthPx, heightPx) -> null
                current != null && abs(current - index) > ReaderViewModel.MAX_PAGED_DECODED_PAGES -> null
                pagedDecodeViewportWidthPx == widthPx && pagedDecodeViewportHeightPx == heightPx &&
                    pagedBitmapLru.containsKey(index) -> pagedBitmapLru[index]
                else -> renderer.renderPage(index, maxWidthPx = widthPx, maxHeightPx = heightPx)
                    ?.takeIf { isCurrentSize(widthPx, heightPx) }
            }
        }

    private fun isCurrentSize(widthPx: Int, heightPx: Int): Boolean =
        session.viewportMetrics.widthPx.coerceAtLeast(320) == widthPx &&
            session.viewportMetrics.heightPx.coerceAtLeast(320) == heightPx

    fun requestPagedPageIfNeeded(pageIndex: Int, prefetchNeighbors: Boolean = false) {
        val doc = session.openedDocument ?: return
        if (doc.layoutKind != LayoutKind.PAGED) return
        val renderer = doc as? PagedPageRenderer ?: return
        val clamped = pageIndex.coerceIn(0, doc.units - 1)
        val targetW = session.viewportMetrics.widthPx.coerceAtLeast(320)
        val targetH = session.viewportMetrics.heightPx.coerceAtLeast(320)
        val viewportMatches = pagedDecodeViewportWidthPx == targetW && pagedDecodeViewportHeightPx == targetH

        if (viewportMatches && pagedBitmapLru.containsKey(clamped)) {
            if (prefetchNeighbors) {
                prefetchPagedNeighbors(doc, renderer, clamped, targetW, targetH)
            }
            return
        }
        if (!inFlightPageDecodes.add(clamped)) return
        if (!viewportMatches) {
            pagedBitmapLru.clear()
            pagedDecodeViewportWidthPx = targetW
            pagedDecodeViewportHeightPx = targetH
        }

        session.scope.launch {
            try {
                val decoded = runCatching {
                    decodePage(renderer, clamped, targetW, targetH)
                }.getOrElse { err ->
                    if (session.openedDocument === doc) {
                        onReadFailure(err)
                    }
                    return@launch
                }
                if (decoded != null && session.openedDocument === doc) {
                    pagedBitmapLru[clamped] = decoded
                    pagedAspectRatios.putIfAbsent(
                        clamped,
                        decoded.width.toFloat() / decoded.height.coerceAtLeast(1).toFloat()
                    )
                    syncPagedCachesToUiState()
                }
                if (prefetchNeighbors && session.openedDocument === doc) {
                    prefetchPagedNeighbors(doc, renderer, clamped, targetW, targetH)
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
                val ratio = renderer.pageAspectRatio(clamped)
                if (ratio != null && ratio > 0f && session.openedDocument === doc) {
                    pagedAspectRatios[clamped] = ratio
                    syncPagedCachesToUiState()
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
                    pagedAspectRatios.putIfAbsent(
                        clamped,
                        thumb.width.toFloat() / thumb.height.coerceAtLeast(1).toFloat()
                    )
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
        centerIndex: Int,
        targetW: Int,
        targetH: Int
    ) {
        if (!isCurrentSize(targetW, targetH)) return
        pagedPrefetchJob?.cancel()
        val candidates = listOf(centerIndex + 1, centerIndex - 1)
            .filter { it in 0 until doc.units && !pagedBitmapLru.containsKey(it) }
        if (candidates.isEmpty()) return

        pagedPrefetchJob = session.scope.launch {
            for (neighborIdx in candidates) {
                if (session.openedDocument !== doc) break
                val latestReady = session.uiState.value.contentState as? ReaderContentState.Ready
                if (latestReady != null && latestReady.currentUnitIndex != centerIndex) break
                val decoded = runCatching {
                    decodePage(renderer, neighborIdx, targetW, targetH)
                }.getOrElse { err ->
                    if (err is BookFileUnavailableException && session.openedDocument === doc) {
                        onReadFailure(err)
                    }
                    null
                }
                if (decoded != null && session.openedDocument === doc) {
                    pagedBitmapLru[neighborIdx] = decoded
                    // Re-touch centerIndex so it remains MRU in the 3-page LRU cache
                    pagedBitmapLru[centerIndex]
                    pagedAspectRatios.putIfAbsent(
                        neighborIdx,
                        decoded.width.toFloat() / decoded.height.coerceAtLeast(1).toFloat()
                    )
                    syncPagedCachesToUiState()
                }
            }
        }
    }

    private fun syncPagedCachesToUiState() {
        session.uiState.update { state ->
            val ready = state.contentState as? ReaderContentState.Ready ?: return@update state
            if (ready.layoutKind != LayoutKind.PAGED) return@update state
            val activeBitmap = pagedBitmapLru[ready.currentUnitIndex] ?: ready.pageBitmap
            state.copy(
                contentState = ready.copy(
                    pageBitmap = activeBitmap,
                    pagedBitmaps = pagedBitmapLru.toMap(),
                    pagedAspectRatios = pagedAspectRatios.toMap(),
                    pagedThumbnails = pagedThumbnailLru.toMap(),
                    pagedTexts = pagedTextLru.toMap()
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
        pagedDecodeViewportWidthPx = 0
        pagedDecodeViewportHeightPx = 0
    }

    private companion object {
        const val MAX_PAGED_THUMBNAILS = 96
        const val MAX_PAGE_TEXTS = 8
    }
}
