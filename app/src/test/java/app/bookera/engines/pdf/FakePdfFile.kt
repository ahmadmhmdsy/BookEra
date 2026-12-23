package app.bookera.engines.pdf

import android.graphics.Bitmap
import android.graphics.Color
import android.os.ParcelFileDescriptor
import android.util.Size
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

/** Stands in for PDFium, whose native library only exists for Android. */
internal class FakePdfFile(
    private val pages: List<Size?>,
    private val outline: List<PdfOutlineItem> = emptyList()
) : PdfFile {
    val closeCount = AtomicInteger()

    override val pageCount: Int = pages.size

    override fun outline(): List<PdfOutlineItem> = outline

    override fun pageSize(index: Int): Size? = pages[index]

    override fun drawPage(index: Int, target: Bitmap) = target.eraseColor(Color.BLUE)

    override fun close() {
        closeCount.incrementAndGet()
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
