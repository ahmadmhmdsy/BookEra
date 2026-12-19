package app.bookera.engines.comic

import app.bookera.core.contracts.BookFormat

object ComicEngineFamily {
    val supportedFormats: Set<BookFormat> = setOf(BookFormat.CBZ, BookFormat.CBR)
}
