# Contracts — BookEra

Frozen. Package `app.bookera.core.contracts`. Never change without the user's approval.

```kotlin
// Locator.kt
@Serializable
data class Locator(
    val fileHash: String,
    val href: String? = null,        // chapter or resource id for reflowable formats
    val page: Int? = null,           // 0-based page for paged formats (PDF, CBZ, DjVu)
    val charOffset: Int? = null,     // offset inside the unit's plain text (reflowable)
    val progression: Double = 0.0,   // 0..1 inside the unit
    val totalProgression: Double = 0.0, // 0..1 inside the whole book
    val textBefore: String? = null,  // ~32 chars before the position or highlight
    val highlight: String? = null,   // highlighted text, if any
    val textAfter: String? = null    // ~32 chars after
)

// BookFormat.kt
enum class BookFormat { EPUB, PDF, TXT, FB2, DOCX, CBZ, MOBI, AZW3, DJVU, DOC, RTF, ODT, CHM, CBR, UNKNOWN }

// DocumentEngine.kt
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

// EngineRegistry.kt
interface EngineRegistry { fun engineFor(format: BookFormat): DocumentEngine? }

// ReaderLauncher.kt — today: navigate to the in-app reader route. Later: a separate activity per book.
interface ReaderLauncher { fun open(fileHash: String, at: Locator? = null) }

// SpeechController.kt — today: TextToSpeech inside the app. Later: a media playback service.
interface SpeechController {
    val state: StateFlow<SpeechState>
    fun speak(fileHash: String, from: Locator)
    fun pause(); fun resume(); fun stop()
    fun next(); fun previous()
}
data class SpeechState(val isSpeaking: Boolean = false, val current: Locator? = null, val error: String? = null)
```
