package app.bookera.engines.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Point
import android.graphics.PointF
import android.graphics.RectF
import android.os.ParcelFileDescriptor
import android.util.Size
import app.bookera.domain.model.PageRect
import app.bookera.domain.reader.PageText
import app.bookera.domain.reader.PageTextBuilder
import io.legere.pdfiumandroid.PdfDocument
import io.legere.pdfiumandroid.PdfPage
import io.legere.pdfiumandroid.PdfiumCore
import io.legere.pdfiumandroid.api.Bookmark
import io.legere.pdfiumandroid.api.Config
import io.legere.pdfiumandroid.api.PdfPasswordException
import java.io.IOException

/** One entry of the outline stored in a PDF. [page] is negative when the entry has no target page. */
internal data class PdfOutlineItem(
    val title: String,
    val page: Int,
    val children: List<PdfOutlineItem> = emptyList()
)

/** The few PDF operations BookEra needs. Not thread safe: callers use one lock per file. */
internal interface PdfFile : AutoCloseable {
    val pageCount: Int

    fun outline(): List<PdfOutlineItem>

    /** Page shape in any unit, or null when the page cannot be read. */
    fun pageSize(index: Int): Size?

    /** Draws the whole page over all of [target]. Throws when the page cannot be read. */
    fun drawPage(index: Int, target: Bitmap)

    /** The page's characters in reading order. Empty for a scan. Throws when the page cannot be read. */
    fun pageText(index: Int): PageText
}

internal class PdfPasswordRequiredException(cause: Throwable? = null) :
    IOException("The PDF needs a password", cause)

/** PDFium itself could not start, so this says nothing about the file. */
internal class PdfLibraryException(cause: Throwable) :
    IllegalStateException("The PDF library could not be loaded", cause)

internal fun interface PdfFileOpener {
    /**
     * Takes ownership of [descriptor]: it is closed with the file, or at once when opening fails.
     * Throws [PdfPasswordRequiredException] when [password] is missing or wrong, and
     * [PdfLibraryException] when no PDF can be opened at all.
     */
    fun open(descriptor: ParcelFileDescriptor, password: String?): PdfFile
}

/** Opens files with PDFium. The native library is loaded by the first PDF, not when the app starts. */
internal class PdfiumFileOpener(private val appContext: Context) : PdfFileOpener {

    private val core by lazy {
        PdfiumCore(appContext, Config(pageRetentionCount = RETAINED_PAGES))
    }

    override fun open(descriptor: ParcelFileDescriptor, password: String?): PdfFile =
        try {
            val library = runCatching { core }.getOrElse { throw PdfLibraryException(it) }
            val document = library.newDocument(descriptor, password)
            runCatching { PdfiumFile(document) }.getOrElse { err ->
                runCatching { document.close() }
                throw err
            }
        } catch (t: Throwable) {
            runCatching { descriptor.close() }
            throw if (t is PdfPasswordException) PdfPasswordRequiredException(t) else t
        }

    private companion object {
        const val RETAINED_PAGES = 1
    }
}

/** Closing the document also closes its file descriptor. */
private class PdfiumFile(private val document: PdfDocument) : PdfFile {

    override val pageCount: Int = document.getPageCount()

    override fun outline(): List<PdfOutlineItem> = document.getTableOfContents().map(::toItem)

    override fun pageSize(index: Int): Size? {
        val size = document.getPageSize(index, SIZE_DPI)
        return if (size.width > 0 && size.height > 0) Size(size.width, size.height) else null
    }

    override fun drawPage(index: Int, target: Bitmap) {
        openPage(index).use {
            it.renderPageBitmap(
                bitmap = target,
                startX = 0,
                startY = 0,
                drawSizeX = target.width,
                drawSizeY = target.height,
                renderAnnot = true
            )
        }
    }

    override fun pageText(index: Int): PageText {
        val size = pageSize(index) ?: throw IOException("PDF page ${index + 1} has no size")
        val builder = PageTextBuilder(aspectRatio = size.width.toFloat() / size.height)
        openPage(index).use { page ->
            val place = PagePlacement(page)
            page.openTextPage().use { text ->
                for (i in 0 until text.textPageCountChars()) {
                    val char = text.textPageGetUnicode(i)
                    builder.add(char, text.textPageGetCharBox(i)?.let(place::toFractions))
                }
            }
        }
        return builder.build()
    }

    private fun openPage(index: Int): PdfPage =
        document.openPage(index) ?: throw IOException("PDF page ${index + 1} cannot be read")

    override fun close() = document.close()

    private fun toItem(bookmark: Bookmark): PdfOutlineItem = PdfOutlineItem(
        title = bookmark.title.orEmpty(),
        page = bookmark.pageIdx.toInt(),
        children = bookmark.children.map(::toItem)
    )

    private companion object {
        const val SIZE_DPI = 144
    }
}

/**
 * Turns places on the paper (points, upwards from the bottom) into fractions of the picture that
 * [PdfFile.drawPage] draws. PDFium answers for three points, which covers turned and cropped pages.
 */
private class PagePlacement(page: PdfPage) {
    private val origin = page.toPicture(0.0, 0.0)
    private val alongX = page.toPicture(SPAN, 0.0)
    private val alongY = page.toPicture(0.0, SPAN)

    fun toFractions(box: RectF): PageRect {
        val a = toFraction(box.left, box.top)
        val b = toFraction(box.right, box.bottom)
        return PageRect(
            left = minOf(a.x, b.x),
            top = minOf(a.y, b.y),
            right = maxOf(a.x, b.x),
            bottom = maxOf(a.y, b.y)
        )
    }

    private fun toFraction(x: Float, y: Float): PointF {
        val dx = x / SPAN
        val dy = y / SPAN
        return PointF(
            ((origin.x + dx * (alongX.x - origin.x) + dy * (alongY.x - origin.x)) / PICTURE_SIZE).toFloat(),
            ((origin.y + dx * (alongX.y - origin.y) + dy * (alongY.y - origin.y)) / PICTURE_SIZE).toFloat()
        )
    }

    private fun PdfPage.toPicture(x: Double, y: Double): Point =
        mapPageCoordsToDevice(0, 0, PICTURE_SIZE, PICTURE_SIZE, 0, x, y)

    private companion object {
        const val SPAN = 1000.0
        const val PICTURE_SIZE = 1_000_000
    }
}
