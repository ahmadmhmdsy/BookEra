package app.bookera.core.contracts

interface DocumentEngine {
    val formats: Set<BookFormat>
    suspend fun readMetadata(source: BookSource): BookMetadata      // title, author, series, language, cover bytes
    suspend fun open(source: BookSource): OpenedDocument
}
interface OpenedDocument : AutoCloseable {
    val layoutKind: LayoutKind                                   // REFLOWABLE or PAGED
    val toc: List<TocEntry>
    val units: Int                                               // chapters (reflowable) or pages (paged)
    suspend fun unitText(index: Int): String                     // plain text, for search and TTS
    suspend fun search(query: String): List<Locator>             // Arabic search ignores diacritics
    fun resolve(locator: Locator): Locator                       // re-find a position using text context
}
enum class LayoutKind { REFLOWABLE, PAGED }
data class TocEntry(val title: String, val locator: Locator, val level: Int)
data class BookSource(val uri: String, val fileHash: String, val format: BookFormat, val displayName: String)
data class BookMetadata(val title: String?, val author: String?, val series: String?, val seriesIndex: Float?, val language: String?, val coverBytes: ByteArray?)
