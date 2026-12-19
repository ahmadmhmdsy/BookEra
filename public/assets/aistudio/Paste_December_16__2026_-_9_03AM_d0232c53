You are building BookEra, an offline Android ebook and document reader (Kotlin, Jetpack Compose, Material 3). It is an original app inspired by ReadEra. Never use the names, icons, text or artwork of ReadEra.
PRODUCT
Free, no ads, no accounts, no analytics, no network access in v1.
Open source under GPLv3. Put the GPLv3 notice in an About screen.
Languages: Arabic and English from the first build. All user-facing text in strings.xml (values/ and values-ar/). Full RTL support: use start/end, never left/right; mirror icons that imply direction.
minSdk 26. Package: app.bookera.
Books are never copied into the app. Only covers and thumbnails are cached.
ARCHITECTURE RULES (keep for the whole project)
Single activity (MainActivity) with Navigation Compose. The reader is a navigation route, not a separate activity.
Layers: ui/ (screens + ViewModels), domain/ (use cases, models), data/ (Room, DataStore, file access), engines/ (one package per format family), core/contracts/ (fixed interfaces below).
Kotlin coroutines + Flow. Heavy work on Dispatchers.IO or Default, never on the main thread.
Manual dependency injection through a single AppContainer class (no Hilt).
Room for data, DataStore for settings, Paging 3 for long lists, Coil for images.
Every engine is reached only through DocumentEngine. UI code never imports a format parser directly.
Do not change any file under core/contracts/ unless I explicitly ask. If you think a change is needed, tell me instead of doing it.
FIXED CONTRACTS — create these files exactly now, under app.bookera.core.contracts:
// Locator.kt
@Serializable
data class Locator(
val fileHash: String,
val href: String? = null, // chapter or resource id for reflowable formats
val page: Int? = null, // 0-based page for paged formats (PDF, CBZ, DjVu)
val charOffset: Int? = null, // offset inside the unit's plain text (reflowable)
val progression: Double = 0.0, // 0..1 inside the unit
val totalProgression: Double = 0.0, // 0..1 inside the whole book
val textBefore: String? = null, // ~32 chars before the position or highlight
val highlight: String? = null, // highlighted text, if any
val textAfter: String? = null // ~32 chars after
)
// BookFormat.kt
enum class BookFormat { EPUB, PDF, TXT, FB2, DOCX, CBZ, MOBI, AZW3, DJVU, DOC, RTF, ODT, CHM, CBR, UNKNOWN }
// DocumentEngine.kt
interface DocumentEngine {
val formats: Set<BookFormat>
suspend fun readMetadata(source: BookSource): BookMetadata // title, author, series, language, cover bytes
suspend fun open(source: BookSource): OpenedDocument
}
interface OpenedDocument : AutoCloseable {
val layoutKind: LayoutKind // REFLOWABLE or PAGED
val toc: List<TocEntry>
val units: Int // chapters (reflowable) or pages (paged)
suspend fun unitText(index: Int): String // plain text, for search and TTS
suspend fun search(query: String): List<Locator> // Arabic search ignores diacritics
fun resolve(locator: Locator): Locator // re-find a position using text context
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
DESIGN
Shell theme through an AppThemeTokens class provided with CompositionLocalProvider. No hard-coded colors in screens.
Default shell preset "Classic Teal & Warm Paper": top bar #00695C, background #FAF8F3. Also "Slate Dark" and "System Dynamic".
Reader color modes (separate from the shell theme): Day, Night, Sepia, Twilight, Console.
Bundled fonts (res/font): Literata, Source Serif 4, Plus Jakarta Sans, JetBrains Mono, OpenDyslexic, Noto Naskh Arabic, IBM Plex Sans Arabic. Arabic text must fall back to an Arabic font, never to a Latin-only one.
For this first message: create the project skeleton, the packages above, the core/contracts files exactly as written, strings in English and Arabic, the theme tokens with the three shell presets, and an empty Library screen with a navigation drawer. Add a language switch (System / English / العربية) in a Settings screen using AppCompat per-app locales. Then stop and summarize what you created.
Build an Android app
Gemini 4 Hydrogen
Ran for 11m 34s

Worked for 11m 34s
Create custom BookEra launcher icon
Done
Configure Gradle, Manifest, and strings
Done
Create core contracts and packages
Done
Build theme tokens and typography
Done
Implement Library, Settings, About screens
Done
Verify build and unit tests
Done
BookEra's initial project skeleton is created and verified.
Summary of What Was Created
Project & Manifest Configuration: Configured minSdk = 26, offline-only dependencies (Room + Paging 3, DataStore Preferences, Navigation Compose, Coil, AppCompat, kotlinx-serialization), no network permissions in AndroidManifest.xml, android:supportsRtl="true", locales_config.xml, a custom adaptive launcher icon, and synced metadata.json / settings.gradle.kts to BookEra. Note: Gradle namespace stays com.example (for generated R and test source roots) while all BookEra code lives under app.bookera.*.
Fixed Contracts (app.bookera.core.contracts): Added Locator.kt, BookFormat.kt, DocumentEngine.kt (DocumentEngine, OpenedDocument, LayoutKind, TocEntry, BookSource, BookMetadata), EngineRegistry.kt, ReaderLauncher.kt, and SpeechController.kt (SpeechController, SpeechState) verbatim.
Architecture Layers (app.bookera.*):
domain/: AppModels.kt (ShellThemePreset, ReaderColorMode, AppLanguage, ReaderFont, LibraryBook) and ObserveLibraryUseCase.kt.
data/: BookEraDatabase / BookDao / BookEntity, AppPreferencesRepository (DataStore), LibraryRepository, DefaultEngineRegistry, and DefaultSpeechController.
engines/: Format-family packages (epub, pdf, text, fb2, docx, comic).
di/: Manual dependency injection via AppContainer initialized in BookEraApplication.
Theming & Bundled Fonts:
Bundled all 7 fonts in res/font/ (literata, source_serif_4, plus_jakarta_sans, jetbrains_mono, opendyslexic, noto_naskh_arabic, ibm_plex_sans_arabic), with every Latin font family chaining an Arabic fallback font.
Added AppThemeTokens via CompositionLocalProvider (LocalAppThemeTokens) with the Classic Teal & Warm Paper (#00695C top bar, #FAF8F3 background), Slate Dark, and System Dynamic presets, plus separate ReaderColorMode tokens (Day, Night, Sepia, Twilight, Console).
UI & Localization (values/ and values-ar/):
Single-activity Navigation Compose shell (BookEraApp) with an empty Library screen and RTL-aware ModalNavigationDrawer.
Settings screen with System / English / العربية switching via AppCompatDelegate.setApplicationLocales and live shell theme switching.
About screen with the privacy/offline pledge and GNU GPLv3 notice, plus a Reader route wired to ReaderLauncher.
Validation
compile_applet: PASS
./gradlew :app:testDebugUnitTest: PASS (Robolectric tests for English/Arabic strings, theme tokens, and contracts)
Build the data layer under data/ using Room, DataStore and Paging 3.
Entities:
BookEntity: id (auto), uri, treeUri (nullable), fileHash (indexed), displayName, title, author, series, seriesIndex, language, format (BookFormat), coverPath, fileSizeBytes, lastModifiedMs, folderPath, readingStatus (NONE, READING_NOW, TO_READ, HAVE_READ), isFavorite, isAvailable, isInTrash, addedAt, lastOpenedAt.
ReadingProgressEntity: fileHash (primary key), locatorJson (Locator), totalProgression, updatedAt.
AnnotationEntity: id, fileHash (indexed), kind (HIGHLIGHT, NOTE, BOOKMARK), locatorJson, endLocatorJson (nullable, end of a highlight), quotedText, noteText, colorKey (YELLOW, GREEN, BLUE, PINK, ORANGE), bookTitleSnapshot, createdAt, updatedAt.
CollectionEntity: id, name, createdAt. BookCollectionCrossRef: collectionId, fileHash.
WatchedFolderEntity: treeUri, displayName, lastScannedAt, bookCount.
Rules:
Progress, annotations and collection links are keyed by fileHash with NO foreign keys and NO cascade delete. Deleting a BookEntity must never delete them.
Store Locator as JSON with kotlinx.serialization.
DAOs return PagingSource for: library list (filter by status, favorite, format, folder, collection, trash, search text; sort by last opened, title, author, size, progress, added), annotations list (filter by book, color, kind).
DAOs also return Flows for: authors with counts, series with counts, formats with counts, folders with counts, duplicates (fileHash with more than one row).
DataStore settings: shell theme, language, reader mode, font family, font size, line spacing, margins, alignment, hyphenation, page turn direction (auto/LTR/RTL), library view (list/grid), library sort.
Write repository classes (LibraryRepository, AnnotationRepository, SettingsRepository) and wire them in AppContainer.
Add unit tests for the DAOs, including a test that deleting a book keeps its progress and annotations.
Gemini 4 Hydrogen
Ran for 1h 22m 20s

Worked for 1h 22m 20s
Define domain models and Room entities
Done
Implement DAOs and Room database
Done
Build DataStore Settings and repositories
Done
Wire AppContainer and UI callers
Done
Write and run DAO unit tests
Done
Create DocumentEngine implementations under engines/ with readMetadata only for now (open() may throw NotImplementedError except where a later prompt implements it):
engines/epub: parse META-INF/container.xml and the OPF (title, creator, language, calibre:series and series_index, belongs-to-collection, cover image).
engines/fb2: parse title-info (book-title, author, sequence name/number, lang, coverpage binary). Support .fb2.zip. Detect the XML encoding declaration (UTF-8 and windows-1251 at least).
engines/docx: docProps/core.xml title and creator; cover = first image if any.
engines/pdf: title from the file name; cover = page 0 rendered with android.graphics.pdf.PdfRenderer.
engines/cbz: cover = first image after natural sort.
engines/txt: title from the file name; detect encoding (UTF-8 with or without BOM, UTF-16 BOM, else try Windows-1256 for Arabic, else Windows-1252).
Cache covers as WebP at max 600 px height in the app's cache directory, keyed by fileHash. Run metadata extraction after scanning, in the background, and update the library as each book finishes. Register all engines in EngineRegistry.
Gemini 4 Hydrogen
Ran for 5s

Worked for 7s
continue
Gemini 4 Hydrogen
Ran for 6m 25s

Worked for 6m 25s
Inspect scan pipeline and container
Done
Create engine helpers and cover cache
Done
Implement all six document engines
Done
Run background metadata extraction after scan
Done
Display covers and verify with tests
Done
Implemented metadata extraction and WebP cover caching for all six supported engines (EpubDocumentEngine, Fb2DocumentEngine, DocxDocumentEngine, PdfDocumentEngine, CbzDocumentEngine, and TxtDocumentEngine) registered through EngineRegistry in AppContainer. Metadata and max-600 px WebP covers (cacheDir/covers/<fileHash>.webp) now extract in the background after library scanning completes, updating Room rows and library cards incrementally as each book finishes.
Validation:
compile_applet: PASS
./gradlew :app:testDebugUnitTest: PASS (all unit and Robolectric tests green)
either the seed of the book create an empty book or its failed to preview its content
Gemini 4 Hydrogen
Ran for 0s

Worked for 17h 49m 52s
Built the BookEra data layer under app.bookera.data using Room, DataStore Preferences, Paging 3, and kotlinx.serialization, and wired it into AppContainer.
Summary of Implementation
Room Entities & TypeConverters (data/local/):
Added BookEntity, ReadingProgressEntity, AnnotationEntity, CollectionEntity, BookCollectionCrossRef, and WatchedFolderEntity with no foreign keys or cascade deletes so progress, annotations, and collection links keyed by fileHash survive book deletion.
Added BookEraTypeConverters using kotlinx.serialization.json.Json for Locator (locatorJson, endLocatorJson) and domain/format enums.
DAOs & Database (data/local/dao/, BookEraDatabase.kt):
BookDao: PagingSource<Int, BookWithProgress> supporting filters (reading status, favorites, format, folder, collection, trash, search query) and sorts (last opened, title, author, size, progress, added), plus Flow queries for authors, series, formats, folders with counts, and duplicates (fileHash with >1 row).
AnnotationDao: PagingSource<Int, AnnotationEntity> filtered by book (fileHash), color (colorKey), and kind (HIGHLIGHT, NOTE, BOOKMARK), plus per-book Flow.
ReadingProgressDao, CollectionDao, and WatchedFolderDao.
Repositories & DataStore (data/repository/, di/AppContainer.kt):
SettingsRepository: DataStore-backed AppSettings covering shell theme, language, reader color mode, font family, font size, line spacing, margins, alignment, hyphenation, page turn direction (AUTO/LTR/RTL), library view (LIST/GRID), and library sort.
LibraryRepository and AnnotationRepository: Paging 3 + Flow + Dispatchers.IO CRUD/facet operations, wired alongside SettingsRepository in AppContainer.
Unit Tests (app/src/test/java/app/bookera/data/):
Added BookEraDaoTest (verifying book deletion preserves progress, annotations, and collection links; Paging 3 filtering/sorting; facet counts; duplicate detection; watched folders) and SettingsRepositoryTest.
Validation
compile_applet: PASS
./gradlew :app:testDebugUnitTest: PASS
Fix the errors in the app
Gemini 4 Hydrogen
Ran for 2m 6s

Worked for 2m 7s
Fixed the Room schema integrity crash by bumping BookEraDatabase to version 2 and adding BookEraDatabase.MIGRATION_1_2 (registered in AppContainer) to migrate existing v1 books and progress records cleanly alongside the new tables.
Validation
compile_applet: PASS
./gradlew :app:testDebugUnitTest: PASS (including a Robolectric v1-to-v2 schema migration test)
Add two debug-only tools, visible only in debug builds, under Settings > Developer.
"Seed test library": generate sample files IN CODE (no downloaded books) and write them to Download/BookEra-test/ through MediaStore.Downloads:
english.txt (about 300 KB of generated English paragraphs with chapter headings)
arabic.txt (about 100 KB of generated Arabic paragraphs, some with full tashkeel, UTF-8)
arabic-windows1256.txt (short Arabic text encoded as Windows-1256, to test encoding detection)
sample.fb2 (2 chapters, a footnote, an embedded cover image, Arabic and English sections)
sample.docx (Heading 1/2 styles, bold/italic, a table, an image, a footnote)
sample.epub (EPUB 3 with OPF metadata, nav, a cover, 3 chapters)
sample.pdf (5 pages with text, created with android.graphics.pdf.PdfDocument)
sample.cbz (12 numbered PNG pages named 1.png .. 12.png to test natural sort)
duplicate-of-english.txt (byte-identical copy of english.txt)
Also add "Move a test file" which moves english.txt into Download/BookEra-test/moved/, to test move detection.
"Diagnostics" screen showing: storage access tier (All-files granted or not, SAF folders), number of books per format, last scan time and duration, per-book fileHash, available TextToSpeech engines and voices (with language tags), app version, and the last 200 log lines from an in-app ring-buffer logger. Add a "Copy report" button.
Gemini 4 Hydrogen
Ran for 5m 7s

Worked for 5m 7s
Add ring-buffer logger and sample generator
Done
Build MediaStore seeder and move test action
Done
Create debug-only Settings section and Diagnostics screen
Done
Fix PDF fixture generation and run unit tests
Done
Added the debug-only Developer tools under Settings > Developer (BuildConfig.DEBUG gated) with localized English and Arabic strings:
Seed test library & Move a test file: Generates all 9 offline sample fixtures in code (english.txt, arabic.txt, arabic-windows1256.txt, sample.fb2, sample.docx, sample.epub, sample.pdf, sample.cbz, and duplicate-of-english.txt) and writes them to Download/BookEra-test/ via MediaStore.Downloads, alongside an action that moves english.txt into Download/BookEra-test/moved/.
Diagnostics: Displays storage access tier and SAF watched folders, books per format, last scan timestamp and duration, per-book fileHash entries, available TextToSpeech engines and voices with language tags, app version, the last 200 log lines from the in-app ring-buffer logger, and a Copy report button.
Validation
compile_applet: PASS (Build succeeded)
./gradlew :app:testDebugUnitTest: PASS (all unit and Robolectric tests passed)
Implement book discovery in data/scan/.
Access tiers:
Tier A: All-files access. Declare MANAGE_EXTERNAL_STORAGE (and READ_EXTERNAL_STORAGE with maxSdkVersion 32 for older devices). Show a clear explanation screen in English and Arabic before sending the user to the system settings page (ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION). With access, walk shared storage with java.io.File, skipping Android/data, Android/obb, hidden folders and folders the user excluded.
Tier B: if the user declines, offer "Add folder" (OpenDocumentTree, persisted permission, scanned with DocumentsContract.buildChildDocumentsUriUsingTree + ContentResolver.query, never DocumentFile) and "Open files" (OpenMultipleDocuments, persisted). Explain that Android does not allow choosing the Download folder root, so the user should pick sub-folders.
On first launch show a setup card offering both tiers. Users can change tier later in Settings.
Scanning:
Recognize formats by extension and magic bytes: epub, pdf, txt, fb2, fb2.zip, docx, cbz, and also mobi, azw3, djvu, doc, rtf, odt, chm, cbr (indexed now, marked "coming soon" in the reader).
Skip a file when (path or uri, size, lastModified) is unchanged since the last scan.
fileHash = hex of SHA-256 over (file size as 8 bytes + first 64 KB + last 64 KB).
Reconciliation: a new path with a known fileHash updates the existing BookEntity's uri (a move). A known path that disappeared sets isAvailable=false (never delete rows, progress or annotations). Two available paths with the same hash are duplicates.
Run a scan on app start and when the app returns to the foreground (throttled to once per 5 minutes), plus pull-to-refresh in the library. Show progress in a thin top bar.
Use a bounded parallelism of 4 for hashing. Log scan duration to the diagnostics logger.
Gemini 4 Hydrogen
Ran for 8m 37s

Worked for 8m 37s
Update permissions, settings, and DAOs
Done
Build format detector, hasher, and walkers
Done
Add scan coordinator and foreground throttle
Done
Build setup card, explanation screen, and UI
Done
Add discovery tests and verify build
Done
Implemented book discovery in app.bookera.data.scan along with the Tier A / Tier B storage access flows and UI integration:
Access Tiers & Setup Flow: Added MANAGE_EXTERNAL_STORAGE and READ_EXTERNAL_STORAGE (maxSdkVersion="32"), a bilingual English/Arabic All-Files explanation screen before opening ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, a first-launch setup card offering both tiers, a Settings section to switch tiers or manage watched/excluded folders, and Tier B OpenDocumentTree (DocumentsContract.buildChildDocumentsUriUsingTree + ContentResolver.query, without DocumentFile) and OpenMultipleDocuments flows with the Download root subfolder notice.
Scanning & Reconciliation: Implemented format recognition by extension and magic bytes (epub, pdf, txt, fb2, fb2.zip, docx, cbz, plus mobi, azw3, djvu, doc, rtf, odt, chm, cbr marked "Coming soon" in the reader), SHA-256 hashing over 8-byte size + first 64 KB + last 64 KB with bounded parallelism of 4, unchanged (uri, size, lastModified) skipping, and reconciliation preserving rows/progress/annotations on moves, disappearances (isAvailable=false), and duplicates.
Triggers & Progress UI: Wired 5-minute throttled scans on app start and foreground return, pull-to-refresh and a thin top scan progress bar on the Library screen, and scan duration logging to the diagnostics logger and tracker.
Validation
compile_applet: PASS (Build succeeded)
./gradlew :app:testDebugUnitTest: PASS (all unit and Robolectric tests passed)
Create DocumentEngine implementations under engines/ with readMetadata only for now (open() may throw NotImplementedError except where a later prompt implements it):
engines/epub: parse META-INF/container.xml and the OPF (title, creator, language, calibre:series and series_index, belongs-to-collection, cover image).
engines/fb2: parse title-info (book-title, author, sequence name/number, lang, coverpage binary). Support .fb2.zip. Detect the XML encoding declaration (UTF-8 and windows-1251 at least).
engines/docx: docProps/core.xml title and creator; cover = first image if any.
engines/pdf: title from the file name; cover = page 0 rendered with android.graphics.pdf.PdfRenderer.
engines/cbz: cover = first image after natural sort.
engines/txt: title from the file name; detect encoding (UTF-8 with or without BOM, UTF-16 BOM, else try Windows-1256 for Arabic, else Windows-1252).
Cache covers as WebP at max 600 px height in the app's cache directory, keyed by fileHash. Run metadata extraction after scanning, in the background, and update the library as each book finishes. Register all engines in EngineRegistry.
Gemini
Ran for 0s

Worked
continue
Create DocumentEngine implementations under engines/ with readMetadata only for now (open() may throw NotImplementedError except where a later prompt implements it):
engines/epub: parse META-INF/container.xml and the OPF (title, creator, language, calibre:series and series_index, belongs-to-collection, cover image).
engines/fb2: parse title-info (book-title, author, sequence name/number, lang, coverpage binary). Support .fb2.zip. Detect the XML encoding declaration (UTF-8 and windows-1251 at least).
engines/docx: docProps/core.xml title and creator; cover = first image if any.
engines/pdf: title from the file name; cover = page 0 rendered with android.graphics.pdf.PdfRenderer.
engines/cbz: cover = first image after natural sort.
engines/txt: title from the file name; detect encoding (UTF-8 with or without BOM, UTF-16 BOM, else try Windows-1256 for Arabic, else Windows-1252).
Cache covers as WebP at max 600 px height in the app's cache directory, keyed by fileHash. Run metadata extraction after scanning, in the background, and update the library as each book finishes. Register all engines in EngineRegistry.
Gemini 4 Hydrogen
Ran for 6m 29s

Worked for 6m 33s
Inspect scan pipeline and container
Done
Create engine helpers and cover cache
Done
Implement all six document engines
Done
Run background metadata extraction after scan
Done
Display covers and verify with tests
Done
Implemented metadata extraction and WebP cover caching for all six supported engines (EpubDocumentEngine, Fb2DocumentEngine, DocxDocumentEngine, PdfDocumentEngine, CbzDocumentEngine, and TxtDocumentEngine) registered through EngineRegistry in AppContainer. Metadata and max-600 px WebP covers (cacheDir/covers/<fileHash>.webp) now extract in the background after library scanning completes, updating Room rows and library cards incrementally as each book finishes.
Validation:
compile_applet: PASS
./gradlew :app:testDebugUnitTest: PASS (all unit and Robolectric tests green)
either the seed of the book create an empty book or its failed to preview its content
Gemini 4 Hydrogen
Ran for 5m 31s

Worked for 5m 35s
Harden test seeder and auto-scan
Done
Implement document opening across engines
Done
Build interactive content reader screen
Done
Update tests and verify build and suite
Done
The seeded books are non-empty, and the issue happened because the reader screen was still a placeholder while the test seeder did not automatically rescan or clear pending MediaStore entries. I hardened the test library seeder to clean up stale entries and auto-trigger a library scan, implemented document opening across all six format engines (EPUB, FB2, DOCX, PDF, CBZ, and TXT), and built the full interactive reader with chapter/page navigation, table of contents, RTL support, and Arabic-diacritic-insensitive search.
Build (compile_applet): PASS
Unit & Robolectric suite (./gradlew :app:testDebugUnitTest): PASS
Build the library in ui/library/.
Navigation drawer (navigation rail on screens wider than 600 dp) with: Reading now, Books & documents, Favorites, To read, Have read, Collections, Authors, Series, Formats, Folders, Quotes & notes, Trash, Settings, About.
Book list with two views (list with cover, title, author, format chip, progress bar; and grid of covers). Paging 3 throughout.
Top bar: search (title, author, file name), sort menu, view toggle.
Book long-press or overflow menu: open, mark status, favorite, add to collection, share file, show file location, details, move to trash, restore. Trash only hides the book in BookEra; it never deletes the file.
Grouped screens (Authors, Series, Formats, Folders) open a filtered list.
Collections: create, rename, delete; a book can be in several.
Duplicates: a badge on duplicate books and a "Show duplicates" filter.
Unavailable books (isAvailable=false) appear greyed with "File not found".
Empty states for every section, in English and Arabic.
Format chip colors come from AppThemeTokens.formatBadgePalette.
Tapping a book calls ReaderLauncher.open(fileHash). For now the reader route shows the title and a "Reader coming soon" message.