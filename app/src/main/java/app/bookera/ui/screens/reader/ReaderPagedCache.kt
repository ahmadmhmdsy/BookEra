package app.bookera.ui.screens.reader

import android.graphics.Bitmap
import app.bookera.core.contracts.LayoutKind
import app.bookera.core.contracts.OpenedDocument
import app.bookera.domain.reader.PagedPageRenderer
import app.bookera.engines.common.BookFileUnavailableException
import java.io.IOException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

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
    val inFlightPageDecodes = mutableSetOf<Int>()
    private val inFlightThumbDecodes = mutableSetOf<Int>()
    private val inFlightAspectRatios = mutableSetOf<Int>()
    var pagedDecodeViewportWidthPx: Int = 0
    var pagedDecodeViewportHeightPx: Int = 0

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

        session.scope.launch {
            try {
                if (!viewportMatches) {
                    pagedBitmapLru.clear()
                    pagedDecodeViewportWidthPx = targetW
                    pagedDecodeViewportHeightPx = targetH
                }
                val decoded = runCatching {
                    renderer.renderPage(clamped, maxWidthPx = targetW, maxHeightPx = targetH)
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

    fun prefetchPagedNeighbors(
        doc: OpenedDocument,
        renderer: PagedPageRenderer,
        centerIndex: Int,
        targetW: Int,
        targetH: Int
    ) {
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
                    renderer.renderPage(neighborIdx, maxWidthPx = targetW, maxHeightPx = targetH)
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
                    pagedThumbnails = pagedThumbnailLru.toMap()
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
        inFlightPageDecodes.clear()
        inFlightThumbDecodes.clear()
        inFlightAspectRatios.clear()
        pagedDecodeViewportWidthPx = 0
        pagedDecodeViewportHeightPx = 0
    }

    private companion object {
        const val MAX_PAGED_THUMBNAILS = 96
    }
}
