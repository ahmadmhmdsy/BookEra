package app.bookera.engines.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.util.Size
import app.bookera.core.contracts.BookFormat
import app.bookera.core.contracts.BookMetadata
import app.bookera.core.contracts.BookSource
import app.bookera.core.contracts.DocumentEngine
import app.bookera.core.contracts.LayoutKind
import app.bookera.core.contracts.Locator
import app.bookera.core.contracts.OpenedDocument
import app.bookera.core.contracts.TocEntry
import app.bookera.data.scan.BookFormatDetector
import app.bookera.domain.reader.PageText
import app.bookera.domain.reader.PageTextProvider
import app.bookera.domain.reader.PagedPageRenderer
import app.bookera.domain.reader.PasswordAwareEngine
import app.bookera.domain.reader.ReaderTextUtils
import app.bookera.domain.reader.SearchOptionsAware
import app.bookera.domain.reader.TextSearchOptions
import app.bookera.engines.common.BookCorruptedException
import app.bookera.engines.common.BookFileUnavailableException
import app.bookera.engines.common.BookPasswordException
import app.bookera.engines.common.BookSourceOpener
import app.bookera.engines.common.EngineCloseScope
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private const val TARGET_RENDER_HEIGHT_PX = 600
private const val MAX_RENDER_WIDTH_PX = 900
private const val MAX_PAGE_WIDTH_PX = 1440
private const val MAX_PAGE_PIXELS = 1440 * 2400
private const val MAX_PAGE_SIDE_PX = 4096

class PdfDocumentEngine internal constructor(
    private val appContext: Context,
    private val fileOpener: PdfFileOpener
) : DocumentEngine, PasswordAwareEngine {

    constructor(appContext: Context) : this(appContext, PdfiumFileOpener(appContext))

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

    override suspend fun open(source: BookSource): OpenedDocument = openFile(source, password = null)

    override suspend fun open(source: BookSource, password: String): OpenedDocument =
        openFile(source, password)

    private suspend fun openFile(source: BookSource, password: String?): OpenedDocument {
        // Opening cannot be interrupted, so a cancelled open may still produce a file to close.
        var openedFile: PdfFile? = null
        try {
            return withContext(Dispatchers.IO) { openBlocking(source, password) { openedFile = it } }
        } catch (t: Throwable) {
            openedFile?.let { file ->
                EngineCloseScope.launch { runCatching { file.close() } }
            }
            throw t
        }
    }

    private fun openBlocking(
        source: BookSource,
        password: String?,
        onFileOpened: (PdfFile) -> Unit
    ): OpenedDocument {
        if (!BookSourceOpener.isSourceAccessible(appContext, source)) {
            throw BookFileUnavailableException("PDF file is unavailable: ${source.displayName}")
        }
        val descriptor = BookSourceOpener.openFileDescriptor(appContext, source)
            ?: throw BookFileUnavailableException("Cannot open PDF file descriptor: ${source.uri}")
        val file = try {
            fileOpener.open(descriptor, password)
        } catch (e: PdfPasswordRequiredException) {
            throw BookPasswordException(wrongPassword = password != null, cause = e)
        } catch (e: PdfLibraryException) {
            throw e
        } catch (e: Exception) {
            throw BookCorruptedException("Cannot open PDF ${source.displayName}: ${e.message}", e)
        }
        onFileOpened(file)
        if (file.pageCount <= 0) {
            throw BookCorruptedException("PDF contains no readable pages: ${source.displayName}")
        }
        return PdfOpenedDocument(
            appContext = appContext,
            source = source,
            file = file,
            outline = runCatching { file.outline() }.getOrDefault(emptyList())
        )
    }

    private fun renderFirstPageCover(source: BookSource): ByteArray? = runCatching {
        val descriptor = BookSourceOpener.openFileDescriptor(appContext, source) ?: return null
        fileOpener.open(descriptor, null).use { file ->
            if (file.pageCount <= 0) return@use null
            val size = file.pageSize(0) ?: return@use null
            val scale = minOf(
                TARGET_RENDER_HEIGHT_PX.toFloat() / size.height,
                MAX_RENDER_WIDTH_PX.toFloat() / size.width
            )
            val bitmap = file.drawScaled(0, size, scale)
            try {
                ByteArrayOutputStream().also {
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                }.toByteArray()
            } finally {
                bitmap.recycle()
            }
        }
    }.getOrNull()

    private class PdfOpenedDocument(
        private val appContext: Context,
        private val source: BookSource,
        private val file: PdfFile,
        outline: List<PdfOutlineItem>
    ) : OpenedDocument, PagedPageRenderer, PageTextProvider, SearchOptionsAware {

        private val mutex = Mutex()
        private val closed = AtomicBoolean(false)

        override val layoutKind: LayoutKind = LayoutKind.PAGED
        override val units: Int = file.pageCount
        override val toc: List<TocEntry> = buildList { addOutline(outline, level = 0) }
            .ifEmpty { (0 until units).map { page -> tocEntry("${page + 1}", page, level = 0) } }

        private fun MutableList<TocEntry>.addOutline(items: List<PdfOutlineItem>, level: Int) {
            for (item in items) {
                val hasPage = item.page in 0 until units
                if (hasPage) {
                    add(tocEntry(item.title.trim().ifEmpty { "${item.page + 1}" }, item.page, level))
                }
                addOutline(item.children, if (hasPage) level + 1 else level)
            }
        }

        private fun tocEntry(title: String, page: Int, level: Int) = TocEntry(
            title = title,
            locator = Locator(
                fileHash = source.fileHash,
                page = page,
                totalProgression = if (units > 1) page.toDouble() / (units - 1).toDouble() else 0.0
            ),
            level = level
        )

        override suspend fun unitText(index: Int): String =
            pageText(index)?.text.orEmpty()

        override suspend fun pageText(index: Int): PageText? =
            withContext(Dispatchers.IO) {
                if (closed.get() || index !in 0 until units) return@withContext null
                mutex.withLock {
                    if (closed.get()) return@withLock null
                    runCatching { file.pageText(index) }.getOrNull()?.takeIf { it.text.isNotBlank() }
                }
            }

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
                        val size = checkNotNull(file.pageSize(index)) { "The page has no size" }
                        file.drawScaled(index, size, pageScale(size, maxWidthPx, maxHeightPx))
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
                    runCatching { file.pageSize(index) }.getOrNull()
                        ?.let { it.width.toFloat() / it.height.toFloat() }
                }
            }

        override suspend fun search(query: String): List<Locator> = search(query, TextSearchOptions())

        override suspend fun search(query: String, options: TextSearchOptions): List<Locator> =
            ReaderTextUtils.searchUnits(
                fileHash = source.fileHash,
                unitsCount = units,
                layoutKind = layoutKind,
                unitHref = { null },
                unitTextProvider = ::unitText,
                query = query,
                options = options
            )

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
                        runCatching { file.close() }
                    }
                }
            }
        }
    }
}

/** Thumbnails fit inside the box. Pages fill the width, but no page may use too many pixels. */
private fun pageScale(size: Size, maxWidthPx: Int, maxHeightPx: Int): Float {
    val width = maxWidthPx.coerceIn(64, MAX_PAGE_WIDTH_PX)
    val widthScale = width.toFloat() / size.width
    if (width < 320) return minOf(widthScale, maxHeightPx.coerceAtLeast(64).toFloat() / size.height)
    return minOf(
        widthScale,
        MAX_PAGE_SIDE_PX.toFloat() / size.height,
        sqrt(MAX_PAGE_PIXELS.toFloat() / (size.width.toFloat() * size.height.toFloat()))
    )
}

private fun PdfFile.drawScaled(index: Int, size: Size, scale: Float): Bitmap {
    val bitmap = Bitmap.createBitmap(
        (size.width * scale).roundToInt().coerceAtLeast(1),
        (size.height * scale).roundToInt().coerceAtLeast(1),
        Bitmap.Config.ARGB_8888
    )
    try {
        Canvas(bitmap).drawColor(Color.WHITE)
        drawPage(index, bitmap)
        return bitmap
    } catch (t: Throwable) {
        bitmap.recycle()
        throw t
    }
}
