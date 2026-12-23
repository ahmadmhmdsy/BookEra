package app.bookera.engines.pdf

import android.graphics.Bitmap
import android.graphics.Color
import android.os.ParcelFileDescriptor
import android.util.Size
import app.bookera.domain.model.PageRect
import app.bookera.domain.reader.PageText
import app.bookera.domain.reader.PageTextBuilder
import app.bookera.domain.reader.ReaderTextUtils
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

/** Stands in for PDFium, whose native library only exists for Android. */
internal class FakePdfFile(
    private val pages: List<Size?>,
    private val outline: List<PdfOutlineItem> = emptyList(),
    /** Text by page; a page that is missing here is a scan. */
    private val texts: Map<Int, String> = emptyMap()
) : PdfFile {
    val closeCount = AtomicInteger()

    override val pageCount: Int = pages.size

    override fun outline(): List<PdfOutlineItem> = outline

    override fun pageSize(index: Int): Size? = pages[index]

    override fun drawPage(index: Int, target: Bitmap) = target.eraseColor(Color.BLUE)

    /** Sets the letters in lines of ten characters, each a tenth of the page wide; Arabic from the right. */
    override fun pageText(index: Int): PageText {
        val builder = PageTextBuilder(aspectRatio = 1f)
        val pageText = texts[index].orEmpty()
        val rtl = ReaderTextUtils.containsPredominantlyArabic(pageText)
        pageText.forEachIndexed { i, char ->
            val left = (if (rtl) 9 - i % 10 else i % 10) / 10f
            val top = FIRST_LINE + (i / 10) / 10f
            builder.add(char, PageRect(left, top, left + 0.1f, top + 0.05f))
        }
        return builder.build()
    }

    override fun close() {
        closeCount.incrementAndGet()
    }

    companion object {
        /** Top of the first line of text, clear of the reader's top bar. */
        const val FIRST_LINE = 0.3f
    }
}

internal class FakePdfOpener(
    private val file: PdfFile,
    private val password: String? = null
) : PdfFileOpener {
    override fun open(descriptor: ParcelFileDescriptor, password: String?): PdfFile {
        descriptor.close()
        if (this.password != null && this.password != password) throw PdfPasswordRequiredException()
        return file
    }
}

internal val failingPdfOpener = PdfFileOpener { descriptor, _ ->
    descriptor.close()
    throw IOException("not a PDF")
}
