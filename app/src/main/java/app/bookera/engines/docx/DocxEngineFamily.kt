package app.bookera.engines.docx

import app.bookera.core.contracts.BookFormat

object DocxEngineFamily {
    val supportedFormats: Set<BookFormat> = setOf(BookFormat.DOCX, BookFormat.ODT)
}
