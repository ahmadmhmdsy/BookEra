package app.bookera.engines.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import app.bookera.core.contracts.BookFormat
import app.bookera.core.contracts.BookMetadata
import app.bookera.core.contracts.BookSource
import app.bookera.core.contracts.DocumentEngine
import app.bookera.core.contracts.LayoutKind
import app.bookera.core.contracts.Locator
import app.bookera.core.contracts.OpenedDocument
import app.bookera.core.contracts.TocEntry
import app.bookera.data.scan.BookFormatDetector
import app.bookera.domain.reader.PagedPageRenderer
import app.bookera.domain.reader.ReaderTextUtils
import app.bookera.engines.common.BookCorruptedException
import app.bookera.engines.common.BookFileUnavailableException
import app.bookera.engines.common.BookOpenException
import app.bookera.engines.common.BookSourceOpener
import app.bookera.engines.common.EngineCloseScope
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class PdfDocumentEngine(
    private val appContext: Context
) : DocumentEngine {

    companion object {
        private const val TARGET_RENDER_HEIGHT_PX = 600
        private const val MAX_RENDER_WIDTH_PX = 900
        private const val MAX_PAGE_WIDTH_PX = 1440
    }

    override val formats: Set<BookFormat> = setOf(BookFormat.PDF)

    override suspend fun readMetadata(source: BookSource): BookMetadata = withContext(Dispatchers.IO) {
        val title = BookFormatDetector.titleFromDisplayName(source.displayName)
        val coverBytes = renderFirstPageCover(source)
        BookMetadata(
            title = title,
            author = null,
            series = null,
            seriesIndex = null,
            language = null,
            coverBytes = coverBytes
        )
    }

    override suspend fun open(source: BookSource): OpenedDocument = withContext(Dispatchers.IO) {
        if (!BookSourceOpener.isSourceAccessible(appContext, source)) {
            throw BookFileUnavailableException("PDF file is unavailable: ${source.displayName}")
        }
        val pfd = BookSourceOpener.openFileDescriptor(appContext, source)
            ?: throw BookFileUnavailableException("Cannot open PDF file descriptor: ${source.uri}")
        try {
            val renderer = PdfRenderer(pfd)
            if (renderer.pageCount <= 0) {
                runCatching { renderer.close() }
                runCatching { pfd.close() }
                throw BookCorruptedException("PDF contains no readable pages: ${source.displayName}")
            }
            PdfOpenedDocument(
                appContext = appContext,
                source = source,
                fileHash = source.fileHash,
                title = BookFormatDetector.titleFromDisplayName(source.displayName),
                descriptor = pfd,
                renderer = renderer
            )
        } catch (t: BookOpenException) {
            throw t
        } catch (t: Throwable) {
            runCatching { pfd.close() }
            throw BookCorruptedException("Cannot open PDF renderer for ${source.displayName}: ${t.message}", t)
        }
    }

    private fun renderFirstPageCover(source: BookSource): ByteArray? {
        val pfd = BookSourceOpener.openFileDescriptor(appContext, source) ?: return null
        return runCatching {
            pfd.use { descriptor ->
                PdfRenderer(descriptor).use { renderer ->
                    if (renderer.pageCount <= 0) return@use null
                    renderer.openPage(0).use { page ->
                        val rawWidth = page.width.coerceAtLeast(1)
                        val rawHeight = page.height.coerceAtLeast(1)
                        val heightScale = TARGET_RENDER_HEIGHT_PX.toFloat() / rawHeight.toFloat()
                        val widthScale = MAX_RENDER_WIDTH_PX.toFloat() / rawWidth.toFloat()
                        val scale = minOf(heightScale, widthScale)

                        val targetWidth = (rawWidth * scale).roundToInt().coerceAtLeast(1)
                        val targetHeight = (rawHeight * scale).roundToInt().coerceAtLeast(1)

                        val bitmap = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
                        try {
                            Canvas(bitmap).drawColor(Color.WHITE)
                            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            val out = ByteArrayOutputStream()
                            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                            out.toByteArray()
                        } finally {
                            bitmap.recycle()
                        }
                    }
                }
            }
        }.getOrNull()
    }

    private class PdfOpenedDocument(
        private val appContext: Context,
        private val source: BookSource,
        private val fileHash: String,
        private val title: String,
        private val descriptor: ParcelFileDescriptor,
        private val renderer: PdfRenderer
    ) : OpenedDocument, PagedPageRenderer {

        private val mutex = Mutex()
        private val closed = AtomicBoolean(false)

        override val layoutKind: LayoutKind = LayoutKind.PAGED
        override val units: Int = renderer.pageCount.coerceAtLeast(0)
        override val toc: List<TocEntry> = (0 until units).map { pageIdx ->
            val prog = if (units > 1) pageIdx.toDouble() / (units - 1).toDouble() else 0.0
            TocEntry(
                title = "${pageIdx + 1}",
                locator = Locator(
                    fileHash = fileHash,
                    page = pageIdx,
                    totalProgression = prog
                ),
                level = 0
            )
        }

        override suspend fun unitText(index: Int): String =
            if (index in 0 until units) "$title (${index + 1}/$units)" else ""

        override suspend fun renderPage(index: Int, maxWidthPx: Int): Bitmap? =
            renderPage(index, maxWidthPx, (maxWidthPx * 1.8f).roundToInt())

        override suspend fun renderPage(index: Int, maxWidthPx: Int, maxHeightPx: Int): Bitmap? =
            withContext(Dispatchers.IO) {
                if (closed.get() || index !in 0 until units) return@withContext null
                if (!BookSourceOpener.isSourceAccessible(appContext, source)) {
                    throw BookFileUnavailableException("PDF file disappeared while open: ${source.displayName}")
                }
                mutex.withLock {
                    if (closed.get()) return@withLock null
                    val rendered = runCatching {
                        renderer.openPage(index).use { page ->
                            val rawWidth = page.width.coerceAtLeast(1)
                            val rawHeight = page.height.coerceAtLeast(1)
                            val cappedWidth = maxWidthPx.coerceIn(64, MAX_PAGE_WIDTH_PX)
                            val cappedHeight = maxHeightPx.coerceIn(64, 2400)
                            val widthScale = cappedWidth.toFloat() / rawWidth.toFloat()
                            val heightScale = cappedHeight.toFloat() / rawHeight.toFloat()
                            val scale = if (cappedWidth < 320) {
                                minOf(widthScale, heightScale)
                            } else {
                                maxOf(widthScale, minOf(widthScale * 1.5f, heightScale))
                                    .coerceAtMost(widthScale)
                            }
                            val targetWidth = (rawWidth * scale).roundToInt().coerceAtLeast(1)
                            val targetHeight = (rawHeight * scale).roundToInt().coerceIn(1, 2400)

                            val bitmap = Bitmap.createBitmap(
                                targetWidth,
                                targetHeight,
                                Bitmap.Config.ARGB_8888
                            )
                            Canvas(bitmap).drawColor(Color.WHITE)
                            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            bitmap
                        }
                    }
                    rendered.getOrElse { err ->
                        if (!BookSourceOpener.isSourceAccessible(appContext, source)) {
                            throw BookFileUnavailableException("PDF file disappeared while open: ${source.displayName}", err)
                        }
                        throw BookCorruptedException("PDF page ${index + 1} is unreadable", err)
                    }
                }
            }

        override suspend fun renderThumbnail(index: Int, maxWidthPx: Int, maxHeightPx: Int): Bitmap? =
            renderPage(index, maxWidthPx.coerceIn(64, 220), maxHeightPx.coerceIn(64, 320))

        override suspend fun pageAspectRatio(index: Int): Float? =
            withContext(Dispatchers.IO) {
                if (closed.get() || index !in 0 until units) return@withContext null
                mutex.withLock {
                    if (closed.get()) return@withLock null
                    runCatching {
                        renderer.openPage(index).use { page ->
                            val w = page.width.coerceAtLeast(1).toFloat()
                            val h = page.height.coerceAtLeast(1).toFloat()
                            w / h
                        }
                    }.getOrNull()
                }
            }

        override suspend fun search(query: String): List<Locator> = emptyList()

        override fun resolve(locator: Locator): Locator =
            ReaderTextUtils.resolveLocator(
                locator = locator,
                unitsCount = units,
                layoutKind = layoutKind,
                hrefToIndex = { null },
                unitTextProvider = { "" }
            )

        override fun close() {
            if (closed.compareAndSet(false, true)) {
                EngineCloseScope.launch {
                    mutex.withLock {
                        runCatching { renderer.close() }
                        runCatching { descriptor.close() }
                    }
                }
            }
        }
    }
}
