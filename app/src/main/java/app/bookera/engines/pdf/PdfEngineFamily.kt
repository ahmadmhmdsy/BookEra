package app.bookera.engines.pdf

import app.bookera.core.contracts.BookFormat

object PdfEngineFamily {
    val supportedFormats: Set<BookFormat> = setOf(BookFormat.PDF)
}
