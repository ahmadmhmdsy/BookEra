package app.bookera.engines.epub

import app.bookera.core.contracts.BookFormat

object EpubEngineFamily {
    val supportedFormats: Set<BookFormat> = setOf(BookFormat.EPUB)
}
