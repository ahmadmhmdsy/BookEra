package app.bookera.engines.text

import app.bookera.core.contracts.BookFormat

object TextEngineFamily {
    val supportedFormats: Set<BookFormat> = setOf(BookFormat.TXT, BookFormat.RTF)
}
