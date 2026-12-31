package app.bookera.ui.screens.reader

import app.bookera.core.contracts.LayoutKind
import app.bookera.data.repository.LibraryRepository
import app.bookera.domain.reader.MarginDetector
import app.bookera.domain.reader.PageMargins
import app.bookera.domain.reader.PagedPageRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Crop, two-page split and automatic margin detection for paged books. */
internal class ReaderPageViewActions(
    private val session: ReaderSession,
    private val loader: ReaderDocumentLoader,
    private val libraryRepository: LibraryRepository
) {

    private var detectJob: Job? = null

    /** Sliders update the shown part at once; the page is drawn again when the finger is lifted. */
    fun setMargins(margins: PageMargins) {
        val doc = session.openedDocument ?: return
        if (doc.layoutKind != LayoutKind.PAGED) return
        val next = margins.coerced()
        if (next == session.pageView.margins) return
        // A hand-set crop wins over an automatic one still being measured.
        cancelDetection()
        session.pageView = session.pageView.copy(margins = next)
        loader.refreshPageViewState()
    }

    fun finishMargins() {
        val doc = session.openedDocument ?: return
        if (doc.layoutKind != LayoutKind.PAGED) return
        cancelDetection()
        persist()
        loader.redrawCurrentPage()
    }

    fun setSplitSpreads(enabled: Boolean) {
        val doc = session.openedDocument ?: return
        if (doc.layoutKind != LayoutKind.PAGED) return
        if (enabled == session.pageView.splitSpreads) return
        cancelDetection()
        session.pageView = session.pageView.copy(splitSpreads = enabled)
        persist()
        loader.refreshPageViewState()
        loader.refreshSpreadScan()
        loader.redrawCurrentPage()
    }

    fun resetMargins() {
        val doc = session.openedDocument ?: return
        if (doc.layoutKind != LayoutKind.PAGED) return
        if (session.pageView.margins == PageMargins.NONE) return
        cancelDetection()
        session.pageView = session.pageView.copy(margins = PageMargins.NONE)
        persist()
        loader.refreshPageViewState()
        loader.redrawCurrentPage()
    }

    /** Looks at a few small pictures of the book and cuts the empty paper around the text. */
    fun detectMargins() {
        val doc = session.openedDocument ?: return
        if (doc.layoutKind != LayoutKind.PAGED) return
        val renderer = doc as? PagedPageRenderer ?: return
        if (detectJob?.isActive == true) return
        detectJob = session.scope.launch {
            val detected = withContext(Dispatchers.Default) {
                val samples = MarginDetector.samplePages(doc.units)
                val found = ArrayList<PageMargins>()
                for (index in samples) {
                    if (session.openedDocument !== doc) break
                    val thumb = runCatching { renderer.renderThumbnail(index, 160, 240) }.getOrNull()
                        ?: continue
                    val width = thumb.width
                    val height = thumb.height
                    val pixels = IntArray(width * height)
                    thumb.getPixels(pixels, 0, width, 0, 0, width, height)
                    thumb.recycle()
                    MarginDetector.marginsOf(pixels, width, height)?.let { found += it }
                }
                MarginDetector.combine(found)
            }
            if (session.openedDocument !== doc) return@launch
            session.pageView = session.pageView.copy(margins = detected)
            persist()
            loader.refreshPageViewState()
            loader.redrawCurrentPage()
        }
    }

    private fun cancelDetection() {
        detectJob?.cancel()
        detectJob = null
    }

    private fun persist() {
        val book = session.activeBook ?: return
        libraryRepository.savePageViewAsync(book.fileHash, session.pageView)
    }

    fun close() {
        cancelDetection()
    }
}
